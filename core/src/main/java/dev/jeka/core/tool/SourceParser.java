/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.JkDependency;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class SourceParser {

    private static final String STRING_LITERAL = "\"([^\"]*)\"";

    // '@JkDep("value")', '@JkDep(value = "value")' or '@JkCompileOption({"a", "b"})', possibly fully qualified,
    // for the annotations read before compilation
    private static final Pattern ANNOTATION = Pattern.compile("@(?:dev\\.jeka\\.core\\.tool\\.)?("
            + Stream.of(JkDep.class, JkInjectClasspath.class,
                    JkInjectRunbase.class, JkInjectCompileOption.class, JkCompileOption.class)
            .map(Class::getSimpleName)
            .collect(Collectors.joining("|"))
            + ")\\(\\s*(?:value\\s*=\\s*)?(?:" + STRING_LITERAL
            + "|\\{\\s*((?:\"[^\"]*\"\\s*(?:,\\s*\"[^\"]*\"\\s*)*,?)?)\\s*})");

    private static final Pattern STRING_LITERAL_PATTERN = Pattern.compile(STRING_LITERAL);


    private final JkPathTree sources;

    private final Path baseDir;

    private SourceParser(Path baseDir, JkPathTree sources) {
        this.sources = sources;
        this.baseDir = baseDir;
    }

    static SourceParser of(Path baseDir, JkPathTree sources) {
        return new SourceParser(baseDir, sources);
    }

    static SourceParser of(Path baseDir) {
        JkPathTree sources = JkPathTree.of(baseDir.resolve(JkConstants.JEKA_SRC_DIR))
               .andMatcher(Engine.JAVA_OR_KOTLIN_SOURCE_MATCHER);
        return of(baseDir,sources);
    }

    ParsedSourceInfo parse() {
        return sources.stream()
                .map(path -> parse(path, baseDir))
                .reduce(new ParsedSourceInfo(), ParsedSourceInfo::merge);
    }

    // non-private for testing purpose
    static ParsedSourceInfo parse(Path file, Path baseDir) {
        ParsedSourceInfo result = new ParsedSourceInfo();
        boolean privateFile = isInPrivateFolder(file, baseDir);
        JkUtilsPath.lines(file, StandardCharsets.UTF_8).forEach(line -> augment(result, line, baseDir, privateFile));
        return result;
    }

    private static boolean isInPrivateFolder(Path file, Path baseDir) {
        Path jekaSrc = baseDir.resolve(JkConstants.JEKA_SRC_DIR);
        if (!file.startsWith(jekaSrc)) {  // Make testable in Junit
            return false;
        }
        Path relativeToJekaSrc = jekaSrc.relativize(file);
        Path relativeRoot = relativeToJekaSrc.subpath(0, 1);
        return relativeRoot.toString().startsWith("_");
    }

    private static void augment(ParsedSourceInfo info, String rawLine, Path baseDir, boolean privateFolder) {
        String line = rawLine.trim();

        // Handle JBang notation
        if (rawLine.startsWith("//DEPS ")) {
            String value = JkUtilsString.substringAfterFirst(line, "//DEPS").trim();
            info.addDep(!privateFolder, JkDependency.of(baseDir, value));
            return;
        }
        if (!line.startsWith("@")) {
            return;
        }

        // A line may hold several annotations, e.g. '@JkDep("a:b:1") @JkDep("c:d:2")'
        Matcher matcher = ANNOTATION.matcher(line);
        while (matcher.find()) {
            String annotationName = matcher.group(1);
            if (matcher.group(2) != null) {
                handleAnnotation(info, annotationName, matcher.group(2), baseDir, privateFolder);
            } else {
                handleArrayAnnotation(info, annotationName, matcher.group(3), baseDir, privateFolder);
            }
        }
    }

    // Each element of '{"--release", "17"}' is one value, not split on spaces
    private static void handleArrayAnnotation(ParsedSourceInfo info, String annotationName, String elements,
                                              Path baseDir, boolean privateFolder) {
        Matcher matcher = STRING_LITERAL_PATTERN.matcher(elements);
        while (matcher.find()) {
            String value = matcher.group(1);
            if (isCompileOption(annotationName)) {
                info.compileOptions.add(value);
            } else {
                handleAnnotation(info, annotationName, value, baseDir, privateFolder);
            }
        }
    }

    private static boolean isCompileOption(String annotationName) {
        return annotationName.equals(JkCompileOption.class.getSimpleName())
                || annotationName.equals(JkInjectCompileOption.class.getSimpleName());
    }

    private static void handleAnnotation(ParsedSourceInfo info, String annotationName, String value, Path baseDir,
                                         boolean privateFolder) {
        if (annotationName.equals(JkDep.class.getSimpleName())
                || annotationName.equals(JkInjectClasspath.class.getSimpleName())) {
            info.addDep(!privateFolder, JkDependency.of(baseDir, value));
        } else if (annotationName.equals(JkInjectRunbase.class.getSimpleName())) {
            if (!JkUtilsString.isBlank(value) && !".".equals(value)) {
                info.importedBaseDirs.add(baseDir.resolve(value));
            }
        } else {  // JkCompileOption or JkInjectCompileOption
            info.compileOptions.addAll(Arrays.asList(JkUtilsString.parseCommandline(value)));
        }
    }

}
