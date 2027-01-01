/*
 * Copyright 2014-2026  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.jeka.core.internal.depmanagement.engine;

import dev.jeka.core.api.depmanagement.resolution.JkResolutionParameters;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads the parts of a Gradle module metadata file (<i>.module</i>) that Maven POMs miss: the module of each Kotlin
 * platform that a Kotlin Multiplatform root module points to, with <code>available-at</code>, and the dependency
 * constraints of the runtime variant.
 */
final class GradleModuleMetadata {

    private static final String JVM_ENVIRONMENT_ATTRIBUTE = "org.gradle.jvm.environment";

    private static final String PLATFORM_ATTRIBUTE = "org.jetbrains.kotlin.platform.type";

    private static final String USAGE_ATTRIBUTE = "org.gradle.usage";

    private static final String CATEGORY_ATTRIBUTE = "org.gradle.category";

    private static final String VARIANTS = "variants";

    private static final String AVAILABLE_AT = "available-at";

    private static final String GROUP = "group";

    private static final String MODULE = "module";

    private static final String VERSION = "version";

    private GradleModuleMetadata() {
    }

    /**
     * What JeKa reads from a Gradle module metadata file.
     *
     * @param selected    The module of the first preferred platform that a Kotlin Multiplatform root module points to,
     *                    or null if there is none.
     * @param all         'groupId:artifactId' of all the modules it points to, for all platforms.
     * @param constraints The versions required by the dependency constraints of the runtime variant, and by the root
     *                    module that the module of a Kotlin platform belongs to, keyed by 'groupId:artifactId'.
     * @param preferred   'groupId:artifactId' of all the modules it points to for the platform of the selected one.
     * @param root        The root module that the module of a Kotlin platform belongs to, or null.
     * @param platform    The Kotlin platform of the selected module, or null if there is none.
     */
    record Content(ArtifactRef selected, Set<String> all, Map<String, String> constraints, Set<String> preferred,
                   ArtifactRef root, String platform) {
    }

    static Content read(String json, List<String> platforms) {
        Object root = new JsonParser(json).parse();
        Set<String> all = modules(root, null);
        Map<String, String> constraints = constraints(root);
        ArtifactRef rootComponent = rootComponent(root);
        if (rootComponent != null) {
            constraints.putIfAbsent(rootComponent.groupId() + ":" + rootComponent.artifactId(),
                    rootComponent.version());
        }
        String platform = platforms.stream()
                .filter(candidate -> !modules(root, candidate).isEmpty())
                .findFirst().orElse(null);
        Set<String> preferred = platform == null ? Set.of() : modules(root, platform);
        return new Content(platformModule(root, platforms), all, constraints, preferred, rootComponent, platform);
    }

    // 'groupId:artifactId' of the modules that the variants point to, for the specified platform, or all if null
    private static Set<String> modules(Object root, String platform) {
        Set<String> result = new LinkedHashSet<>();
        if (root instanceof Map<?, ?> rootMap && rootMap.get(VARIANTS) instanceof List<?> variants) {
            for (Object variant : variants) {
                if (variant instanceof Map<?, ?> variantMap
                        && variantMap.get(AVAILABLE_AT) instanceof Map<?, ?> availableAt
                        && availableAt.get(GROUP) instanceof String group
                        && availableAt.get(MODULE) instanceof String module
                        && (platform == null || variantMap.get("attributes") instanceof Map<?, ?> attributes
                                && platform.equals(platform(attributes)))) {
                    result.add(group + ":" + module);
                }
            }
        }
        return result;
    }

    /*
     * The module of a Kotlin platform names its root module in 'component', with a 'url': Gradle then resolves the
     * root module in the same version, so that an older occurrence of the root module elsewhere in the graph is
     * raised to it, as androidx.annotation:annotation:1.1.0 by annotation-jvm:1.9.1. Without it, the code of both
     * versions ends in the classpath.
     */
    private static ArtifactRef rootComponent(Object root) {
        if (root instanceof Map<?, ?> rootMap
                && rootMap.get("component") instanceof Map<?, ?> component
                && component.get("url") instanceof String
                && component.get(GROUP) instanceof String group
                && component.get(MODULE) instanceof String module
                && component.get(VERSION) instanceof String version
                && !version.isBlank()) {
            return ArtifactRef.pom(group, module, version.trim());
        }
        return null;
    }

    /**
     * The versions required by the dependency constraints of the runtime library variant, as Gradle applies them to
     * the whole graph. A Maven POM has no equivalent: its <code>&lt;dependencyManagement&gt;</code> may also manage the
     * build's own test dependencies, as the parent of jackson-databind imports junit-bom.
     */
    private static Map<String, String> constraints(Object root) {
        Map<String, String> result = new LinkedHashMap<>();
        Map<?, ?> best = runtimeLibraryVariant(root);
        if (best == null || !(best.get("dependencyConstraints") instanceof List<?> constraints)) {
            return result;
        }
        for (Object constraint : constraints) {
            if (constraint instanceof Map<?, ?> constraintMap
                    && constraintMap.get(GROUP) instanceof String group
                    && constraintMap.get(MODULE) instanceof String module
                    && constraintMap.get(VERSION) instanceof Map<?, ?> version) {
                String required = requiredVersion(version);
                if (required != null && !required.isBlank()) {
                    result.put(group + ":" + module, required.trim());
                }
            }
        }
        return result;
    }

    // The best runtime library variant held by this module (not 'available-at' another one), or null
    private static Map<?, ?> runtimeLibraryVariant(Object root) {
        if (!(root instanceof Map<?, ?> rootMap) || !(rootMap.get(VARIANTS) instanceof List<?> variants)) {
            return null;
        }
        Map<?, ?> best = null;
        int bestScore = -1;
        for (Object variant : variants) {
            if (variant instanceof Map<?, ?> variantMap
                    && !(variantMap.get(AVAILABLE_AT) instanceof Map<?, ?>)
                    && variantMap.get("attributes") instanceof Map<?, ?> attributes
                    && "java-runtime".equals(attributes.get(USAGE_ATTRIBUTE))
                    && isLibrary(attributes)) {
                int score = score(variantMap, attributes);
                if (score > bestScore) {
                    best = variantMap;
                    bestScore = score;
                }
            }
        }
        return best;
    }

    private static String requiredVersion(Map<?, ?> version) {
        if (version.get("strictly") instanceof String strictly) {
            return strictly;
        }
        return version.get("requires") instanceof String requires ? requires : null;
    }

    // The sources and javadoc variants also have the 'java-runtime' usage
    private static boolean isLibrary(Map<?, ?> attributes) {
        Object category = attributes.get(CATEGORY_ATTRIBUTE);
        return category == null || "library".equals(category);
    }

    /**
     * Returns the module holding the runtime artifacts of the first of the specified Kotlin platforms that the
     * metadata points to, or <code>null</code> if it points to none.
     */
    static ArtifactRef platformModule(String json, List<String> platforms) {
        return platformModule(new JsonParser(json).parse(), platforms);
    }

    private static ArtifactRef platformModule(Object root, List<String> platforms) {
        if (!(root instanceof Map<?, ?> rootMap) || !(rootMap.get(VARIANTS) instanceof List<?> variants)) {
            return null;
        }
        for (String platform : platforms) {
            Map<?, ?> best = platformVariant(variants, platform);
            if (best != null) {
                Map<?, ?> availableAt = (Map<?, ?>) best.get(AVAILABLE_AT);
                Object group = availableAt.get(GROUP);
                Object module = availableAt.get(MODULE);
                Object version = availableAt.get(VERSION);
                if (group instanceof String && module instanceof String && version instanceof String) {
                    return ArtifactRef.pom((String) group, (String) module, (String) version);
                }
            }
        }
        return null;
    }

    // The Android variants of some libraries have the 'jvm' platform, as their JVM ones: only the environment tells them
    // apart
    private static Object platform(Map<?, ?> attributes) {
        Object platform = attributes.get(PLATFORM_ATTRIBUTE);
        return JkResolutionParameters.KOTLIN_PLATFORM_JVM.equals(platform)
                && "android".equals(attributes.get(JVM_ENVIRONMENT_ATTRIBUTE))
                ? JkResolutionParameters.KOTLIN_PLATFORM_ANDROID : platform;
    }

    // The best variant of the specified platform, held by another module ('available-at'), or null
    private static Map<?, ?> platformVariant(List<?> variants, String platform) {
        Map<?, ?> best = null;
        int bestScore = -1;
        for (Object variant : variants) {
            if (variant instanceof Map<?, ?> variantMap
                    && variantMap.get(AVAILABLE_AT) instanceof Map<?, ?>
                    && variantMap.get("attributes") instanceof Map<?, ?> attributes
                    && platform.equals(platform(attributes))) {
                int score = score(variantMap, attributes);
                if (score > bestScore) {
                    best = variantMap;
                    bestScore = score;
                }
            }
        }
        return best;
    }

    // Runtime variants first, and release ones before debug ones for Android
    private static int score(Map<?, ?> variant, Map<?, ?> attributes) {
        int score = 0;
        if ("java-runtime".equals(attributes.get(USAGE_ATTRIBUTE))) {
            score += 2;
        }
        Object name = variant.get("name");
        if (name instanceof String nameText && !nameText.toLowerCase(Locale.ROOT).contains("debug")) {
            score += 1;
        }
        return score;
    }

    /**
     * A minimal JSON parser, giving maps, lists, strings, numbers (as strings), booleans and nulls.
     */
    static final class JsonParser {

        private final String text;

        private int pos;

        JsonParser(String text) {
            this.text = text;
        }

        Object parse() {
            Object result = value();
            skipWhitespace();
            if (pos != text.length()) {
                throw error("Unexpected content");
            }
            return result;
        }

        private Object value() {
            skipWhitespace();
            if (pos >= text.length()) {
                throw error("Unexpected end");
            }
            char c = text.charAt(pos);
            switch (c) {
                case '{':
                    return object();
                case '[':
                    return array();
                case '"':
                    return string();
                case 't':
                    return literal("true", Boolean.TRUE);
                case 'f':
                    return literal("false", Boolean.FALSE);
                case 'n':
                    return literal("null", null);
                default:
                    return number();
            }
        }

        private Map<String, Object> object() {
            Map<String, Object> result = new LinkedHashMap<>();
            pos++;
            skipWhitespace();
            if (peek() == '}') {
                pos++;
                return result;
            }
            while (true) {
                skipWhitespace();
                String key = string();
                skipWhitespace();
                expect(':');
                result.put(key, value());
                skipWhitespace();
                if (peek() == ',') {
                    pos++;
                } else {
                    expect('}');
                    return result;
                }
            }
        }

        private List<Object> array() {
            List<Object> result = new ArrayList<>();
            pos++;
            skipWhitespace();
            if (peek() == ']') {
                pos++;
                return result;
            }
            while (true) {
                result.add(value());
                skipWhitespace();
                if (peek() == ',') {
                    pos++;
                } else {
                    expect(']');
                    return result;
                }
            }
        }

        private String string() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < text.length()) {
                char c = text.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                } else if (pos < text.length()) {
                    appendEscaped(sb, text.charAt(pos++));
                }
            }
            throw error("Unterminated string");
        }

        private void appendEscaped(StringBuilder sb, char escaped) {
            switch (escaped) {
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'u' -> {
                    if (pos + 4 > text.length()) {
                        throw error("Invalid unicode escape");
                    }
                    sb.append((char) Integer.parseInt(text.substring(pos, pos + 4), 16));
                    pos += 4;
                }
                default -> sb.append(escaped);
            }
        }

        private String number() {
            int start = pos;
            while (pos < text.length() && "+-0123456789.eE".indexOf(text.charAt(pos)) >= 0) {
                pos++;
            }
            if (start == pos) {
                throw error("Unexpected character '" + text.charAt(pos) + "'");
            }
            return text.substring(start, pos);
        }

        private Object literal(String literal, Object value) {
            if (!text.startsWith(literal, pos)) {
                throw error("Unexpected character '" + text.charAt(pos) + "'");
            }
            pos += literal.length();
            return value;
        }

        private void expect(char c) {
            if (peek() != c) {
                throw error("Expected '" + c + "'");
            }
            pos++;
        }

        private char peek() {
            return pos < text.length() ? text.charAt(pos) : '\0';
        }

        private void skipWhitespace() {
            while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
                pos++;
            }
        }

        private IllegalArgumentException error(String message) {
            return new IllegalArgumentException(message + " at position " + pos + " of the JSON document.");
        }
    }

}
