/*
 * Copyright 2014-2026  the original author or authors.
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

package dev.jeka.core.internal.depmanagement.engine;

import dev.jeka.core.api.system.JkLog;
import org.w3c.dom.Element;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds effective POMs as Maven does: parent inheritance, profile activation, property interpolation,
 * BOM imports and injection of the dependency management into the declared dependencies.
 */
final class PomLoader {

    static final String GRADLE_METADATA_MARKER = "do_not_remove: published-with-gradle-metadata";


    private static final String GROUP_ID = "groupId";
    private static final String ARTIFACT_ID = "artifactId";
    private static final String VERSION = "version";

    private static final Pattern EXPRESSION = Pattern.compile("\\$\\{([^}]+)}");

    private static final int MAX_INTERPOLATION_DEPTH = 10;

    private static final int MAX_PARENT_DEPTH = 30;

    // Release POMs never change, so they are cached for the whole JVM
    private static final Map<String, EffectivePom> EFFECTIVE_RELEASE_CACHE = new ConcurrentHashMap<>();

    private static final Map<String, RawModel> RAW_RELEASE_CACHE = new ConcurrentHashMap<>();

    private static final int PREFETCH_THREADS = 16;

    // Loads POMs in the background, ahead of the graph traversal. Nobody waits for these tasks: a POM still
    // loading when needed is loaded again by the caller, which then waits for its download to complete.
    private static final ExecutorService PREFETCH_EXECUTOR = Executors.newFixedThreadPool(PREFETCH_THREADS,
            runnable -> {
                Thread thread = new Thread(runnable, "jeka-pom-prefetch");
                thread.setDaemon(true);
                return thread;
            });

    private final RepoClient repoClient;

    private final Map<String, EffectivePom> snapshotCache = new ConcurrentHashMap<>();

    private final Set<String> prefetched = ConcurrentHashMap.newKeySet();

    /**
     * Thrown when a POM, or one of its parents or imported BOMs, cannot be found.
     */
    static final class PomNotFoundException extends RuntimeException {

        PomNotFoundException(ArtifactRef ref, String report, ArtifactRef requester) {
            super("POM " + ref + " not found" + (requester == null ? "" : " (required by " + requester + ")")
                    + ". Tried:\n" + report);
        }
    }

    PomLoader(RepoClient repoClient) {
        this.repoClient = repoClient;
    }

    /**
     * Thread-safe.
     */
    EffectivePom load(String groupId, String artifactId, String version) {
        return load(ArtifactRef.pom(groupId, artifactId, version), new LinkedHashSet<>());
    }

    /**
     * Starts loading the specified POM in the background, so that a later {@link #load} finds it ready.
     * Failures are ignored: they are reported by the later {@link #load}.
     */
    void prefetch(String groupId, String artifactId, String version) {
        if (groupId == null || artifactId == null || version == null || version.contains("${")
                || VersionConstraint.parse(version).isDynamic()) {
            return;
        }
        String key = groupId + ":" + artifactId + ":" + version;
        if (EFFECTIVE_RELEASE_CACHE.containsKey(key) || snapshotCache.containsKey(key) || !prefetched.add(key)) {
            return;
        }
        PREFETCH_EXECUTOR.execute(() -> {
            try {
                load(groupId, artifactId, version);
            } catch (RuntimeException e) {
                // Reported when loaded for real
            }
        });
    }

    private EffectivePom load(ArtifactRef ref, Set<String> importChain) {
        String key = ref.groupId() + ":" + ref.artifactId() + ":" + ref.version();
        Map<String, EffectivePom> cache = ref.isSnapshot() ? snapshotCache : EFFECTIVE_RELEASE_CACHE;
        EffectivePom cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        if (!importChain.add(key)) {
            throw new IllegalStateException("Cycle in BOM imports: " + String.join(" -> ", importChain) + " -> " + key);
        }
        try {
            EffectivePom result = build(ref, importChain);
            cache.put(key, result);
            return result;
        } finally {
            importChain.remove(key);
        }
    }

    private EffectivePom build(ArtifactRef ref, Set<String> importChain) {

        // Merge the lineage, from the farthest parent to the POM itself
        List<RawModel> lineage = lineage(ref);
        RawModel model = lineage.getLast().copy();
        for (int i = lineage.size() - 2; i >= 0; i--) {
            model = lineage.get(i).copy().inheritFrom(model);
        }
        RawModel pom = lineage.getFirst();
        model.relocationGroupId = pom.relocationGroupId;
        model.relocationArtifactId = pom.relocationArtifactId;
        model.relocationVersion = pom.relocationVersion;
        model.hasRelocation = pom.hasRelocation;
        model.gradleMetadata = pom.gradleMetadata;

        // Interpolate
        UnaryOperator<String> interpolator = interpolator(model);
        String groupId = interpolator.apply(model.groupId);
        String artifactId = interpolator.apply(model.artifactId);
        String version = interpolator.apply(model.version);
        List<PomDependency> managed = model.managedDependencies.values().stream()
                .map(dep -> dep.interpolate(interpolator)).toList();
        List<PomDependency> dependencies = model.dependencies.values().stream()
                .map(dep -> dep.interpolate(interpolator)).toList();

        // Import BOMs. Versions managed by this POM win over imported ones, and first imported BOM wins.
        Map<String, PomDependency> managedMap = new LinkedHashMap<>();
        List<PomDependency> imports = new ArrayList<>();
        for (PomDependency dep : managed) {
            if ("import".equals(dep.scope()) && "pom".equals(dep.effectiveType())) {
                imports.add(dep);
            } else {
                managedMap.putIfAbsent(dep.managementKey(), dep);
            }
        }
        imports.forEach(bomDep -> prefetch(bomDep.groupId(), bomDep.artifactId(), bomDep.version()));
        for (PomDependency bomDep : imports) {
            ArtifactRef bomRef = ArtifactRef.pom(bomDep.groupId(), bomDep.artifactId(), bomDep.version());
            EffectivePom bom;
            try {
                bom = load(bomRef, importChain);
            } catch (PomNotFoundException e) {
                JkLog.warn("BOM %s imported by %s cannot be found. Ignored.", bomRef, ref);
                continue;
            }
            bom.managedDependencies().forEach(dep -> managedMap.putIfAbsent(dep.managementKey(), dep));
        }

        // Inject dependency management into declared dependencies
        List<PomDependency> managedDependencies = dependencies.stream()
                .map(dep -> {
                    PomDependency managedDep = managementOf(dep, managedMap);
                    return managedDep == null ? dep : dep.withManagement(managedDep);
                })
                .toList();

        ArtifactRef relocation = null;
        if (model.hasRelocation) {
            relocation = ArtifactRef.pom(
                    Objects.requireNonNullElse(interpolator.apply(model.relocationGroupId), groupId),
                    Objects.requireNonNullElse(interpolator.apply(model.relocationArtifactId), artifactId),
                    Objects.requireNonNullElse(interpolator.apply(model.relocationVersion), version));
        }
        return new EffectivePom(groupId, artifactId, version,
                Objects.requireNonNullElse(interpolator.apply(model.packaging), "jar"),
                managedDependencies, List.copyOf(managedMap.values()), relocation, model.gradleMetadata);
    }

    // The POM itself first, then its parent, grand-parent, ...
    private List<RawModel> lineage(ArtifactRef ref) {
        List<RawModel> result = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        ArtifactRef current = ref;
        ArtifactRef requester = null;
        while (current != null) {
            if (!visited.add(current.toString()) || result.size() > MAX_PARENT_DEPTH) {
                throw new IllegalStateException("Cycle in parents of POM " + ref);
            }
            RawModel model = raw(current, requester);
            result.add(model);
            requester = current;
            current = model.parentGroupId == null ? null
                    : ArtifactRef.pom(model.parentGroupId, model.parentArtifactId, model.parentVersion);
        }
        return result;
    }

    private RawModel raw(ArtifactRef ref, ArtifactRef requester) {
        String key = ref.toString();
        if (!ref.isSnapshot()) {
            RawModel cached = RAW_RELEASE_CACHE.get(key);
            if (cached != null) {
                return cached;
            }
        }
        RepoClient.Fetch fetch = repoClient.fetch(ref);
        if (!fetch.found()) {
            throw new PomNotFoundException(ref, fetch.failureReport(), requester);
        }
        RawModel result = RawModel.parse(fetch.file());
        if (!ref.isSnapshot()) {
            RAW_RELEASE_CACHE.put(key, result);
        }
        return result;
    }

    private static UnaryOperator<String> interpolator(RawModel model) {
        Map<String, String> values = new HashMap<>();
        for (String prefix : List.of("project.", "pom.", "")) {
            putIfNotNull(values, prefix + GROUP_ID, model.groupId);
            putIfNotNull(values, prefix + ARTIFACT_ID, model.artifactId);
            putIfNotNull(values, prefix + VERSION, model.version);
            putIfNotNull(values, prefix + "packaging", model.packaging);
            putIfNotNull(values, prefix + "parent.groupId", model.parentGroupId);
            putIfNotNull(values, prefix + "parent.artifactId", model.parentArtifactId);
            putIfNotNull(values, prefix + "parent.version", model.parentVersion);
        }
        Map<String, String> properties = model.properties;
        return text -> interpolate(text, name -> valueOf(name, values, properties), 0);
    }

    // The model values win for 'project.' and 'pom.' names, then the properties, the environment and system ones
    private static String valueOf(String name, Map<String, String> modelValues, Map<String, String> properties) {
        if (name.startsWith("project.") || name.startsWith("pom.")) {
            String value = modelValues.get(name);
            if (value != null) {
                return value;
            }
        }
        String value = properties.get(name);
        if (value != null) {
            return value;
        }
        if (name.startsWith("env.")) {
            return System.getenv(name.substring(4));
        }
        value = System.getProperty(name);
        return value != null ? value : modelValues.get(name);
    }

    private static String interpolate(String text, UnaryOperator<String> lookup, int depth) {
        if (text == null || !text.contains("${") || depth > MAX_INTERPOLATION_DEPTH) {
            return text;
        }
        Matcher matcher = EXPRESSION.matcher(text);
        StringBuilder sb = new StringBuilder();
        boolean changed = false;
        while (matcher.find()) {
            String value = lookup.apply(matcher.group(1));
            if (value == null) {
                matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group()));
            } else {
                changed = true;
                matcher.appendReplacement(sb, Matcher.quoteReplacement(value));
            }
        }
        matcher.appendTail(sb);
        String result = sb.toString().trim();
        return changed ? interpolate(result, lookup, depth + 1) : result;
    }

    private static void putIfNotNull(Map<String, String> map, String key, String value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    /**
     * A POM as written, with its active profiles applied.
     */
    private static final class RawModel {

        String groupId;
        String artifactId;
        String version;
        String packaging;
        String parentGroupId;
        String parentArtifactId;
        String parentVersion;
        boolean hasRelocation;
        String relocationGroupId;
        String relocationArtifactId;
        String relocationVersion;
        boolean gradleMetadata;  // the module is published with a Gradle module metadata file
        Map<String, String> properties = new LinkedHashMap<>();
        LinkedHashMap<String, PomDependency> dependencies = new LinkedHashMap<>();
        LinkedHashMap<String, PomDependency> managedDependencies = new LinkedHashMap<>();

        static RawModel parse(Path file) {
            Element project = Xml.parse(file);
            RawModel result = new RawModel();
            result.gradleMetadata = hasGradleMetadataMarker(file);
            result.groupId = Xml.text(project, GROUP_ID);
            result.artifactId = Xml.text(project, ARTIFACT_ID);
            result.version = Xml.text(project, VERSION);
            result.packaging = Xml.text(project, "packaging");
            Element parent = Xml.child(project, "parent");
            if (parent != null) {
                result.parentGroupId = Xml.text(parent, GROUP_ID);
                result.parentArtifactId = Xml.text(parent, ARTIFACT_ID);
                result.parentVersion = Xml.text(parent, VERSION);
                result.groupId = result.groupId == null ? result.parentGroupId : result.groupId;
                result.version = result.version == null ? result.parentVersion : result.version;
            }
            Element relocation = Xml.child(Xml.child(project, "distributionManagement"), "relocation");
            if (relocation != null) {
                result.hasRelocation = true;
                result.relocationGroupId = Xml.text(relocation, GROUP_ID);
                result.relocationArtifactId = Xml.text(relocation, ARTIFACT_ID);
                result.relocationVersion = Xml.text(relocation, VERSION);
            }
            result.addContent(project);
            List<Element> profiles = Xml.children(Xml.child(project, "profiles"), "profile");
            List<Element> activeProfiles = profiles.stream()
                    .filter(profile -> ProfileActivation.isActive(Xml.child(profile, "activation")))
                    .toList();
            if (activeProfiles.isEmpty()) {
                activeProfiles = profiles.stream()
                        .filter(profile -> "true".equals(Xml.text(profile, "activation", "activeByDefault")))
                        .toList();
            }
            activeProfiles.forEach(result::addContent);
            return result;
        }

        // Adds properties, dependencies and managed dependencies of a project or profile element.
        // Content added later wins.
        private void addContent(Element element) {
            for (Element property : Xml.children(Xml.child(element, "properties"), null)) {
                properties.put(property.getTagName(), property.getTextContent().trim());
            }
            for (PomDependency dep : dependencies(Xml.child(element, "dependencies"))) {
                dependencies.put(dep.managementKey(), dep);
            }
            Element management = Xml.child(element, "dependencyManagement");
            for (PomDependency dep : dependencies(Xml.child(management, "dependencies"))) {
                managedDependencies.put(dep.managementKey(), dep);
            }
        }

        private static List<PomDependency> dependencies(Element dependenciesEl) {
            List<PomDependency> result = new ArrayList<>();
            for (Element dep : Xml.children(dependenciesEl, "dependency")) {
                List<PomDependency.Exclusion> exclusions = new ArrayList<>();
                for (Element exclusion : Xml.children(Xml.child(dep, "exclusions"), "exclusion")) {
                    exclusions.add(new PomDependency.Exclusion(
                            Objects.requireNonNullElse(Xml.text(exclusion, GROUP_ID), "*"),
                            Objects.requireNonNullElse(Xml.text(exclusion, ARTIFACT_ID), "*")));
                }
                result.add(new PomDependency(Xml.text(dep, GROUP_ID), Xml.text(dep, ARTIFACT_ID),
                        Xml.text(dep, VERSION), Xml.text(dep, "type"), Xml.text(dep, "classifier"),
                        Xml.text(dep, "scope"), Xml.text(dep, "optional"), exclusions));
            }
            return result;
        }

        // Gradle writes this comment in the POMs of the modules it publishes with a module metadata file
        private static boolean hasGradleMetadataMarker(Path file) {
            try {
                return Files.readString(file).contains(GRADLE_METADATA_MARKER);
            } catch (IOException | UncheckedIOException e) {
                return false;
            }
        }

        RawModel copy() {
            RawModel result = new RawModel();
            result.groupId = groupId;
            result.artifactId = artifactId;
            result.version = version;
            result.packaging = packaging;
            result.parentGroupId = parentGroupId;
            result.parentArtifactId = parentArtifactId;
            result.parentVersion = parentVersion;
            result.gradleMetadata = gradleMetadata;
            result.properties = new LinkedHashMap<>(properties);
            result.dependencies = new LinkedHashMap<>(dependencies);
            result.managedDependencies = new LinkedHashMap<>(managedDependencies);
            return result;
        }

        // Child values win. Child dependencies come first, then the ones inherited from the parent.
        RawModel inheritFrom(RawModel parent) {
            Map<String, String> mergedProperties = new LinkedHashMap<>(parent.properties);
            mergedProperties.putAll(properties);
            properties = mergedProperties;
            parent.dependencies.forEach(dependencies::putIfAbsent);
            parent.managedDependencies.forEach(managedDependencies::putIfAbsent);
            groupId = groupId == null ? parent.groupId : groupId;
            version = version == null ? parent.version : version;
            return this;
        }
    }


    // The managed dependency of the specified one. As Gradle, which ignores the type: the POMs it publishes may
    // declare an aar dependency whose version is managed for the jar, as androidx.media3:media3-cast with the
    // Compose BOM
    private static PomDependency managementOf(PomDependency dep, Map<String, PomDependency> managedMap) {
        PomDependency result = managedMap.get(dep.managementKey());
        if (result == null && "aar".equals(dep.effectiveType())) {
            String classifier = dep.classifier() == null ? "" : dep.classifier();
            result = managedMap.get(dep.groupId() + ":" + dep.artifactId() + ":jar:" + classifier);
        }
        return result;
    }

}
