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

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.resolution.JkModuleDepProblem;
import dev.jeka.core.api.depmanagement.resolution.JkResolutionParameters;
import dev.jeka.core.api.depmanagement.resolution.JkResolutionParameters.JkConflictResolver;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode.JkModuleNodeInfo;
import dev.jeka.core.api.system.JkLog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/**
 * Collects the dependency graph as Maven does, except for version conflicts, which are resolved according
 * to the {@link JkConflictResolver}:
 * <ul>
 *     <li>each module appears once in the tree, at its nearest position, with its selected version,</li>
 *     <li>test, provided and optional dependencies of dependencies are not transitive,</li>
 *     <li>scopes are derived along the path, and a winner takes the widest scope of all its occurrences,</li>
 *     <li>the version provider of the resolved dependency set overrides the versions of transitive dependencies,
 *     as the <code>dependencyManagement</code> section of a Maven project does.</li>
 * </ul>
 * Conflicts are detected on groupId, artifactId, extension and classifier, as in Maven, except that the main
 * artifact of type <i>aar</i> conflicts with the main artifact of type <i>jar</i>: a module declared without type
 * resolves to its aar when its packaging is <i>aar</i>.
 */
final class GraphBuilder {

    private static final String COMPILE = "compile";
    private static final String RUNTIME = "runtime";
    private static final String PROVIDED = "provided";
    private static final String TEST = "test";
    private static final List<String> SCOPES_BY_WIDTH = List.of(COMPILE, RUNTIME, PROVIDED, TEST);
    private static final String DEFAULT_CONF = "default";
    private static final int MAX_RELOCATIONS = 5;
    private static final int DOWNLOAD_THREADS = 8;
    private static final int MAX_SELECTION_ROUNDS = 30;

    private final RepoClient repoClient;

    private final PomLoader pomLoader;

    private final JkVersionProvider versionProvider;

    private final Set<JkDependencyExclusion> globalExclusions;

    private final JkConflictResolver conflictResolver;

    // Maven behavior: the nearest version wins, and the first declared at equal depth. The conflict resolver
    // is then ignored. Not selectable from the public API: used to compare resolved trees with Maven ones.
    private final boolean nearestWins;

    // Kotlin platforms whose module is resolved for a Kotlin Multiplatform root module, in order of preference
    private final List<String> kotlinPlatforms;

    // Packagings whose artifact is fetched before the jar, for a module declared without type
    private final List<String> preferredPackagings;

    // Platform modules of each Kotlin Multiplatform root module, keyed by coordinate
    private final Map<String, Optional<GradleModuleMetadata.Content>> gradleMetadataCache = new HashMap<>();

    private final Map<String, Set<String>> versionListCache = new HashMap<>();

    // State of the current collection round

    private List<JkModuleDepProblem> problems;

    private Map<String, Node> selected;

    private List<Node> bfsOrder;

    // All occurrences of each module met in the graph, keyed as Node#key()
    private Map<String, List<Node>> occurrences;

    // Versions required by the dependency constraints of the Gradle module metadata, keyed by 'groupId:artifactId'.
    // Gradle applies them to the whole graph, as androidx.activity:activity:1.11.0 requires activity-ktx 1.11.0,
    // whose classes it now contains.
    private Map<String, Set<String>> gradleConstraints;

    // Versions selected by the previous round, keyed as Node#key()
    private Map<String, String> selection = new HashMap<>();

    private static final class Node {
        Node parent;
        String groupId;
        String artifactId;
        String classifier;   // null for the main artifact
        String extension;
        String declaredVersion;
        VersionConstraint constraint;  // parsed from declaredVersion
        String requestedVersion;  // the concrete version the declaration leads to, before conflict resolution
        String version;           // the selected version
        String declaredScope;  // the scope declared in the parent POM, or the scope of the direct dependency
        String scope;          // effective scope
        boolean direct;
        boolean exported;      // a direct dependency exported by a local project: its version is not forced
        boolean compileOnly;   // a direct ancestor has JkTransitivity.COMPILE
        boolean transitive;
        boolean pomPackaging;
        String packaging;      // the packaging declared in the POM, null if the POM is not read
        boolean gradleMetadata;  // the POM says the module is published with a Gradle module metadata file
        boolean platformRedirected;  // a Kotlin Multiplatform root module, replaced by the module of a platform
        String variant;        // the module replacing this one and its platform, to display, null if not redirected
        String rootQualifier;  // qualifier of the direct dependency this node comes from, possibly null
        List<PomDependency.Exclusion> exclusions = List.of();
        final List<Node> children = new ArrayList<>();
        final List<Node> losers = new ArrayList<>();  // conflicting occurrences of this winner
        final List<Path> files = new ArrayList<>();

        String key() {
            return groupId + ":" + artifactId + ":" + conflictExtension() + ":" + (classifier == null ? "" : classifier);
        }

        // A main artifact declared without type resolves to the aar of an Android library (see
        // packagingExtension): declared with type 'aar' or not, it is the same artifact, in one version.
        private String conflictExtension() {
            return classifier == null && "aar".equals(extension) ? "jar" : extension;
        }

        ArtifactRef artifactRef() {
            return new ArtifactRef(groupId, artifactId, version, classifier, extension);
        }

        JkCoordinate coordinate() {
            return JkCoordinate.of(groupId, artifactId, version == null ? declaredVersion : version);
        }

        @Override
        public String toString() {
            return groupId + ":" + artifactId + ":" + version + (classifier == null ? "" : ":" + classifier);
        }
    }

    GraphBuilder(RepoClient repoClient, PomLoader pomLoader, JkQualifiedDependencySet dependencies,
                 JkConflictResolver conflictResolver, boolean nearestWins, List<String> kotlinPlatforms,
                 List<String> preferredPackagings) {
        this.preferredPackagings = preferredPackagings;
        this.repoClient = repoClient;
        this.kotlinPlatforms = kotlinPlatforms;
        this.pomLoader = pomLoader;
        this.conflictResolver = conflictResolver == null ? JkConflictResolver.DEFAULT : conflictResolver;
        this.nearestWins = nearestWins;
        this.versionProvider = dependencies.getVersionProvider();
        this.globalExclusions = dependencies.getGlobalExclusions();
    }

    JkResolveResult resolve(JkCoordinate rootCoordinate, JkQualifiedDependencySet dependencies) {

        // Collect the graph with the selected versions, until the selection is stable
        List<Node> roots;
        Set<String> incompatibleKeys = new LinkedHashSet<>();
        int round = 0;
        while (true) {
            roots = collectRound(dependencies);
            if (!isIterative()) {
                break;
            }
            incompatibleKeys.clear();
            Map<String, String> newSelection = selectVersions(incompatibleKeys);
            if (newSelection.equals(selection)) {
                break;
            }
            if (++round >= MAX_SELECTION_ROUNDS) {
                JkLog.warn("Version selection does not converge after %s rounds. Keep the last one.", round);
                break;
            }
            selection = newSelection;
        }
        JkLog.verbose("Dependency graph collected in %s round(s).", round + 1);
        if (!nearestWins && conflictResolver == JkConflictResolver.STRICT) {
            reportStrictConflicts();
        }
        incompatibleKeys.forEach(this::reportIncompatibleConflict);

        computeEffectiveScopes();
        downloadArtifacts();
        List<JkResolvedDependencyNode> children = mergeArtifactsOfSameModule(roots).stream()
                .map(GraphBuilder::toTree).toList();
        JkResolvedDependencyNode tree = rootCoordinate == null
                ? JkResolvedDependencyNode.ofRoot(new ArrayList<>(children))
                : JkResolvedDependencyNode.ofModuleDep(JkModuleNodeInfo.ofRoot(rootCoordinate),
                        new ArrayList<>(children));
        JkResolveResult.JkErrorReport errorReport = problems.isEmpty()
                ? JkResolveResult.JkErrorReport.allFine()
                : JkResolveResult.JkErrorReport.failure(new ArrayList<>(problems));
        return JkResolveResult.of(tree, errorReport);
    }

    // ------------------------------- Graph collection --------------------------------------------------

    private List<Node> collectRound(JkQualifiedDependencySet dependencies) {
        problems = Collections.synchronizedList(new ArrayList<>());
        selected = new HashMap<>();
        bfsOrder = new ArrayList<>();
        occurrences = new LinkedHashMap<>();
        gradleConstraints = new HashMap<>();
        List<Node> roots = directNodes(dependencies);
        collect(roots);
        return roots;
    }

    // Records an occurrence of the module and sets its selected version.
    private void register(Node node) {
        occurrences.computeIfAbsent(node.key(), key -> new ArrayList<>()).add(node);
        String selectedVersion = isIterative() ? selection.get(node.key()) : null;
        node.version = selectedVersion != null ? selectedVersion : node.requestedVersion;
    }

    private static JkTransitivity transitivityOf(JkCoordinateDependency dependency) {
        JkTransitivity transitivity = dependency.getTransitivity();
        if (transitivity != null) {
            return transitivity;
        }
        return dependency.getCoordinate().isTransitiveByDefault() ? JkTransitivity.RUNTIME : JkTransitivity.NONE;
    }

    private static List<PomDependency.Exclusion> exclusionsOf(JkCoordinateDependency dependency) {
        return dependency.getExclusions().stream()
                .map(exclusion -> new PomDependency.Exclusion(exclusion.getModuleId().getGroup(),
                        exclusion.getModuleId().getName()))
                .toList();
    }

    private List<Node> directNodes(JkQualifiedDependencySet dependencies) {
        List<Node> result = new ArrayList<>();
        for (JkQualifiedDependency qualifiedDependency : dependencies.getEntries()) {
            if (!(qualifiedDependency.getDependency() instanceof JkCoordinateDependency dependency)) {
                continue;
            }
            JkCoordinate coordinate = dependency.getCoordinate();
            JkCoordinate.JkArtifactSpecification spec = coordinate.getArtifactSpecification();
            JkTransitivity transitivity = transitivityOf(dependency);
            List<PomDependency.Exclusion> exclusions = exclusionsOf(dependency);
            String type = spec.getType() == null ? "jar" : spec.getType();
            for (String classifier : spec.getClassifiers()) {
                Node node = directNode(coordinate, type, classifier, qualifiedDependency.getQualifier(),
                        transitivity, exclusions);
                node.exported = dependency.isExported();
                if (selected.containsKey(node.key())) {
                    JkLog.verbose("Dependency %s declared twice. Keep the first declaration.", node);
                } else if (selectVersion(node, null)) {
                    register(node);
                    selected.put(node.key(), node);
                    result.add(node);
                }
            }
        }
        return result;
    }

    private Node directNode(JkCoordinate coordinate, String type, String classifier, String qualifier,
                            JkTransitivity transitivity, List<PomDependency.Exclusion> exclusions) {
        Node node = new Node();
        node.groupId = coordinate.getModuleId().getGroup();
        node.artifactId = coordinate.getModuleId().getName();
        String[] extensionAndClassifier = ArtifactTypes.extensionAndClassifier(type, classifier);
        node.extension = extensionAndClassifier[0];
        node.classifier = extensionAndClassifier[1];
        node.declaredVersion = coordinate.getVersion().getValue();
        node.direct = true;
        node.rootQualifier = qualifier;
        node.declaredScope = scopeOfQualifier(node.rootQualifier);
        node.scope = node.declaredScope;
        node.transitive = transitivity != JkTransitivity.NONE;
        node.compileOnly = transitivity == JkTransitivity.COMPILE;
        node.exclusions = exclusions;
        return node;
    }

    // Each queued node has its POM fetched in the background, so that POMs are downloaded in parallel while the
    // traversal stays sequential, and thus deterministic.
    private void collect(List<Node> roots) {
        Deque<Node> queue = new ArrayDeque<>(roots);
        roots.forEach(this::prefetchPom);
        while (!queue.isEmpty()) {
            Node node = queue.poll();
            bfsOrder.add(node);
            EffectivePom pom = pomOf(node);
            recordGradleConstraints(node, pom);
            if (pom == null || !node.transitive) {
                continue;
            }
            for (PomDependency dep : dependenciesOf(node, pom)) {
                Node child = childNode(node, dep, pom);
                if (child != null && selectVersion(child, pom) && addChild(node, child)) {
                    queue.add(child);
                    prefetchPom(child);
                }
            }
        }
    }

    // Registers the child, and adds it to the node unless the module is already in the tree, nearer: then the child
    // loses against it. Returns true if the child was added.
    private boolean addChild(Node node, Node child) {
        register(child);
        Node winner = selected.get(child.key());
        if (winner != null) {
            winner.losers.add(child);
            return false;
        }
        selected.put(child.key(), child);
        node.children.add(child);
        return true;
    }

    // For a Kotlin Multiplatform root module, the module of the preferred Kotlin platform, given by the Gradle module
    // metadata, as its only dependency: as in Gradle, the variant of the root module points to it, and neither the
    // artifact of the root module (see downloadArtifact) nor the dependencies of its POM, listed for the other
    // platforms, are used. The POM of androidx.compose.runtime:runtime-annotation depends on runtime-annotation-jvm,
    // for Maven users; the one of androidx.room:room-runtime on atomicfu, that its Android module doesn't need.
    private List<PomDependency> dependenciesOf(Node node, EffectivePom pom) {
        if (!pom.gradleMetadata()) {
            return pom.dependencies();
        }
        GradleModuleMetadata.Content platformModules = metadataOfOtherPlatform(node);
        if (platformModules == null) {
            platformModules = gradleMetadata(node);
        }
        if (platformModules == null || platformModules.selected() == null
                || isSameArtifact(platformModules.selected(), node)) {
            return pom.dependencies();
        }
        node.platformRedirected = true;
        ArtifactRef platformModule = platformModules.selected();
        String selectedKey = platformModule.groupId() + ":" + platformModule.artifactId();
        node.variant = platformLabel(platformModules.platform()) + " variant: "
                + (platformModule.groupId().equals(node.groupId) ? platformModule.artifactId() : selectedKey);
        for (PomDependency dep : pom.dependencies()) {
            if (!(dep.groupId() + ":" + dep.artifactId()).equals(selectedKey)) {
                JkLog.verbose("%s: dependency on %s:%s left out, as only the module of the preferred Kotlin "
                        + "platform, %s, is used", node, dep.groupId(), dep.artifactId(), selectedKey);
            }
        }
        // The POM declaration of the selected module, if any, keeps its scope and exclusions
        return pom.dependencies().stream()
                .filter(dep -> (dep.groupId() + ":" + dep.artifactId()).equals(selectedKey))
                .findFirst()
                .map(List::of)
                .orElseGet(() -> {
                    JkLog.verbose("%s points to %s:%s in its Gradle module metadata", node, selectedKey,
                            platformModule.version());
                    return List.of(new PomDependency(platformModule.groupId(), platformModule.artifactId(),
                            platformModule.version(), null, null, COMPILE, null, List.of()));
                });
    }

    private static String platformLabel(String platform) {
        if (JkResolutionParameters.KOTLIN_PLATFORM_ANDROID.equals(platform)) {
            return "Android";
        }
        return JkResolutionParameters.KOTLIN_PLATFORM_JVM.equals(platform) ? "JVM" : platform;
    }

    // For the module of a Kotlin platform that is not the preferred one, the metadata of its root module: it is then
    // replaced as the root module would be. POMs name the module of a platform where the Gradle module metadata names
    // the root module: when a library has no Android module, the POM of its JVM one leads to the JVM modules of
    // libraries that have an Android one, as androidx.datastore:datastore-core-jvm. Both would hold the same classes.
    // A module declared directly is kept: this is the choice of the user.
    private GradleModuleMetadata.Content metadataOfOtherPlatform(Node node) {
        GradleModuleMetadata.Content own = gradleMetadata(node);
        if (node.direct || own == null || own.root() == null) {
            return null;
        }
        ArtifactRef root = own.root();
        GradleModuleMetadata.Content rootMetadata = gradleMetadata(root.groupId(), root.artifactId(), root.version());
        String module = node.groupId + ":" + node.artifactId;
        return rootMetadata != null && rootMetadata.selected() != null && rootMetadata.all().contains(module)
                && !rootMetadata.preferred().contains(module) ? rootMetadata : null;
    }

    private GradleModuleMetadata.Content gradleMetadata(Node node) {
        return gradleMetadata(node.groupId, node.artifactId, node.version);
    }

    private GradleModuleMetadata.Content gradleMetadata(String groupId, String artifactId, String version) {
        String key = groupId + ":" + artifactId + ":" + version;
        return gradleMetadataCache.computeIfAbsent(key,
                k -> Optional.ofNullable(readGradleMetadata(groupId, artifactId, version))).orElse(null);
    }

    private GradleModuleMetadata.Content readGradleMetadata(String groupId, String artifactId, String version) {
        RepoClient.Fetch fetch = repoClient.fetch(new ArtifactRef(groupId, artifactId, version, null, "module"));
        if (!fetch.found()) {
            return null;
        }
        try {
            return GradleModuleMetadata.read(Files.readString(fetch.file()), kotlinPlatforms);
        } catch (IOException | RuntimeException e) {
            JkLog.warn("Cannot read the Gradle module metadata of %s:%s:%s: %s", groupId, artifactId, version,
                    e.getMessage());
            return null;
        }
    }

    // Read from the Gradle module metadata, not from the <dependencyManagement> of the POM: projects built with Maven
    // also publish one, and their <dependencyManagement> may manage their own test dependencies.
    private void recordGradleConstraints(Node node, EffectivePom pom) {
        if (pom == null || !pom.gradleMetadata()) {
            return;
        }
        GradleModuleMetadata.Content metadata = gradleMetadata(node);
        if (metadata == null) {
            return;
        }
        metadata.constraints().forEach((module, version) -> {
            if (isConcrete(version)) {
                gradleConstraints.computeIfAbsent(module, key -> new LinkedHashSet<>()).add(version);
            }
        });
    }

    // Ranges and dynamic versions don't pin a version. Gradle also writes ranges as '[2.17.1, 3[', which Maven
    // syntax rejects.
    private static boolean isConcrete(String version) {
        try {
            return !VersionConstraint.parse(version).isDynamic();
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    // The versions required by Gradle constraints for the module of these nodes
    private Set<String> constrainedVersions(List<Node> nodes) {
        Node first = nodes.getFirst();
        return gradleConstraints.getOrDefault(first.groupId + ":" + first.artifactId, Set.of());
    }

    private void prefetchPom(Node node) {
        pomLoader.prefetch(node.groupId, node.artifactId, node.version);
    }

    // Returns null if the dependency is not part of the graph
    private Node childNode(Node parent, PomDependency dep, EffectivePom parentPom) {
        String scope = dep.effectiveScope();
        if (!COMPILE.equals(scope) && !RUNTIME.equals(scope)) {
            return null;  // test, provided, system and import dependencies are not transitive
        }
        if (dep.isOptional()) {
            return null;
        }
        if (parent.compileOnly && RUNTIME.equals(scope)) {
            return null;
        }
        if (dep.groupId() == null || dep.artifactId() == null) {
            JkLog.warn("Ignore dependency %s declared in %s:%s:%s, as it lacks a groupId or an artifactId.", dep,
                    parentPom.groupId(), parentPom.artifactId(), parentPom.version());
            return null;
        }
        if (isExcluded(parent.exclusions, dep.groupId(), dep.artifactId())) {
            return null;
        }
        Node child = new Node();
        child.parent = parent;
        child.groupId = dep.groupId();
        child.artifactId = dep.artifactId();
        String[] extensionAndClassifier = ArtifactTypes.extensionAndClassifier(dep.effectiveType(), dep.classifier());
        child.extension = extensionAndClassifier[0];
        child.classifier = extensionAndClassifier[1];
        JkVersion managedVersion = versionProvider.getVersionOfOrUnspecified(
                JkModuleId.of(dep.groupId(), dep.artifactId()));
        child.declaredVersion = managedVersion.isUnspecified() ? dep.version() : managedVersion.getValue();
        child.declaredScope = scope;
        child.scope = deriveScope(parent.scope, scope);
        child.rootQualifier = parent.rootQualifier;
        child.compileOnly = parent.compileOnly;
        child.transitive = true;
        if (dep.exclusions().isEmpty()) {
            child.exclusions = parent.exclusions;
        } else {
            List<PomDependency.Exclusion> exclusions = new ArrayList<>(parent.exclusions);
            exclusions.addAll(dep.exclusions());
            child.exclusions = exclusions;
        }
        return child;
    }

    private boolean isExcluded(List<PomDependency.Exclusion> exclusions, String groupId, String artifactId) {
        for (PomDependency.Exclusion exclusion : exclusions) {
            if (exclusion.matches(groupId, artifactId)) {
                return true;
            }
        }
        for (JkDependencyExclusion exclusion : globalExclusions) {
            JkModuleId moduleId = exclusion.getModuleId();
            if (new PomDependency.Exclusion(moduleId.getGroup(), moduleId.getName()).matches(groupId, artifactId)) {
                return true;
            }
        }
        return false;
    }

    // Selects the concrete version of the node. Returns false, and records a problem, if it fails.
    private boolean selectVersion(Node node, EffectivePom declaringPom) {
        String declared = node.declaredVersion;
        if (declared == null || declared.isBlank() || JkVersion.UNSPECIFIED.getValue().equals(declared)) {
            String origin = declaringPom == null ? "" : " declared in " + declaringPom.groupId() + ":"
                    + declaringPom.artifactId() + ":" + declaringPom.version();
            addProblem(node.coordinate(), "No version specified for " + node.groupId + ":" + node.artifactId
                    + origin);
            return false;
        }
        VersionConstraint constraint;
        try {
            constraint = VersionConstraint.parse(declared);
        } catch (IllegalArgumentException e) {
            addProblem(node.coordinate(), e.getMessage());
            return false;
        }
        node.constraint = constraint;
        if (!constraint.isDynamic()) {
            node.requestedVersion = declared;
            return true;
        }
        Set<String> versions = availableVersions(node.groupId, node.artifactId);
        Optional<String> version = constraint.select(versions);
        if (version.isEmpty()) {
            addProblem(node.coordinate(), "No version matching " + declared + " found for "
                    + node.groupId + ":" + node.artifactId + " among " + versions);
            return false;
        }
        node.requestedVersion = version.get();
        return true;
    }

    private Set<String> availableVersions(String groupId, String artifactId) {
        return versionListCache.computeIfAbsent(groupId + ":" + artifactId,
                key -> repoClient.listVersions(groupId, artifactId));
    }

    // ------------------------------- Conflict resolution --------------------------------------------------

    // The selected versions may differ from the nearest ones: the graph is collected again after selecting
    private boolean isIterative() {
        return !nearestWins && conflictResolver != JkConflictResolver.STRICT;
    }

    private Map<String, String> selectVersions(Set<String> incompatibleKeys) {
        Map<String, String> result = new HashMap<>();
        occurrences.forEach((key, nodes) -> {
            String version = switch (conflictResolver) {
                // As with a latest-revision conflict manager, direct versions being forced. The dependencies of
                // a local project dependency are transitive ones: their versions are not forced.
                case DEFAULT -> nodes.stream()
                        .filter(node -> node.direct && !node.exported && !node.constraint.isDynamic())
                        .map(node -> node.requestedVersion)
                        .findFirst()
                        .orElseGet(() -> greatest(nodes, constrainedVersions(nodes)));
                case LATEST_COMPATIBLE -> latestCompatible(nodes).orElseGet(() -> {
                    incompatibleKeys.add(key);
                    return greatest(nodes, constrainedVersions(nodes));
                });
                case STRICT -> throw new IllegalStateException("STRICT does not select versions");
            };
            result.put(key, version);
        });
        return result;
    }

    private static String greatest(List<Node> nodes, Set<String> constrainedVersions) {
        Set<String> versions = new HashSet<>(constrainedVersions);
        nodes.forEach(node -> versions.add(node.requestedVersion));
        return versions.stream().max(JkVersion.VERSION_COMPARATOR).orElseThrow();
    }

    // The greatest version satisfying all constraints, among the requested ones and the available ones.
    private Optional<String> latestCompatible(List<Node> nodes) {
        Set<String> pool = new HashSet<>(constrainedVersions(nodes));
        nodes.forEach(node -> pool.add(node.requestedVersion));
        if (nodes.stream().anyMatch(node -> node.constraint.isDynamic())) {
            Node first = nodes.getFirst();
            pool.addAll(availableVersions(first.groupId, first.artifactId));
        }
        return pool.stream()
                .filter(version -> nodes.stream().allMatch(node -> node.constraint.matches(version)))
                .max(JkVersion.VERSION_COMPARATOR);
    }

    private void reportStrictConflicts() {
        occurrences.forEach((key, nodes) -> {
            if (nodes.stream().map(node -> node.requestedVersion).distinct().count() > 1) {
                addProblem(nodes.getFirst().coordinate(), "Version conflict (STRICT conflict resolver): "
                        + describeOccurrences(nodes));
            }
        });
    }

    private void reportIncompatibleConflict(String key) {
        List<Node> nodes = occurrences.get(key);
        if (nodes != null) {
            addProblem(nodes.getFirst().coordinate(), "No version satisfies all constraints "
                    + "(LATEST_COMPATIBLE conflict resolver): " + describeOccurrences(nodes));
        }
    }

    private static String describeOccurrences(List<Node> nodes) {
        StringBuilder sb = new StringBuilder();
        Node first = nodes.getFirst();
        sb.append(first.groupId).append(":").append(first.artifactId).append(" is required with:");
        for (Node node : nodes) {
            sb.append(System.lineSeparator()).append("    ").append(node.declaredVersion);
            if (!node.declaredVersion.equals(node.requestedVersion)) {
                sb.append(" (-> ").append(node.requestedVersion).append(")");
            }
            sb.append(node.parent == null ? " as direct dependency" : path(node));
        }
        return sb.toString();
    }

    // Returns null if the POM is missing: the node then has no dependencies, as in Maven.
    // Returns null if the POM can't be loaded
    private EffectivePom loadPom(Node node) {
        try {
            return pomLoader.load(node.groupId, node.artifactId, node.version);
        } catch (PomLoader.PomNotFoundException e) {
            if (node.parent == null && !node.transitive) {
                return null;  // a non-transitive direct dependency does not need its POM
            }
            JkLog.warn("The POM for %s is missing, no dependency information available. %s", node,
                    JkLog.isVerbose() ? e.getMessage() : "");
            return null;
        } catch (RuntimeException e) {
            addProblem(node.coordinate(), "Invalid POM: " + e.getMessage());
            return null;
        }
    }

    private static boolean isSameArtifact(ArtifactRef ref, Node node) {
        return ref.groupId().equals(node.groupId) && ref.artifactId().equals(node.artifactId)
                && ref.version().equals(node.version);
    }

    private EffectivePom pomOf(Node node) {
        for (int i = 0; i <= MAX_RELOCATIONS; i++) {
            EffectivePom pom = loadPom(node);
            if (pom == null) {
                return null;
            }
            ArtifactRef relocation = pom.relocation();
            if (relocation == null || isSameArtifact(relocation, node)) {
                node.pomPackaging = "pom".equals(pom.packaging());
                node.packaging = pom.packaging();
                node.gradleMetadata = pom.gradleMetadata();
                return pom;
            }
            JkLog.verbose("%s is relocated to %s:%s:%s", node, relocation.groupId(), relocation.artifactId(),
                    relocation.version());
            node.groupId = relocation.groupId();
            node.artifactId = relocation.artifactId();
            node.version = relocation.version();
        }
        addProblem(node.coordinate(), "Too many relocations");
        return null;
    }

    // ------------------------------- Scopes --------------------------------------------------

    private void computeEffectiveScopes() {
        boolean changed = true;
        int iterations = 0;
        while (changed && iterations++ < 20) {
            changed = false;
            for (Node node : bfsOrder) {
                if (node.direct) {
                    continue;
                }
                String scope = deriveScope(node.parent.scope, node.declaredScope);
                for (Node loser : node.losers) {
                    scope = widest(scope, deriveScope(loser.parent.scope, loser.declaredScope));
                }
                if (!scope.equals(node.scope)) {
                    node.scope = scope;
                    changed = true;
                }
            }
        }
    }

    private static String deriveScope(String parentScope, String declaredScope) {
        if (COMPILE.equals(parentScope)) {
            return declaredScope;
        }
        return parentScope;
    }

    private static String widest(String scope, String other) {
        return SCOPES_BY_WIDTH.indexOf(scope) <= SCOPES_BY_WIDTH.indexOf(other) ? scope : other;
    }

    private static String scopeOfQualifier(String qualifier) {
        if (qualifier == null) {
            return COMPILE;
        }
        String left = qualifier.split("->")[0];
        Set<String> items = new HashSet<>();
        for (String item : left.split(",")) {
            items.add(item.trim().toLowerCase(Locale.ROOT));
        }
        for (String scope : SCOPES_BY_WIDTH) {
            if (items.contains(scope)) {
                return scope;
            }
        }
        return COMPILE;
    }

    // ------------------------------- Artifacts --------------------------------------------------

    private void downloadArtifacts() {
        List<Node> nodes = bfsOrder.stream().filter(node -> !"pom".equals(node.extension)).toList();
        if (nodes.isEmpty()) {
            return;
        }
        try (ExecutorService executor = Executors.newFixedThreadPool(Math.min(DOWNLOAD_THREADS, nodes.size()),
                runnable -> {
                    Thread thread = new Thread(runnable, "jeka-artifact-download");
                    thread.setDaemon(true);
                    return thread;
                })) {
            List<Future<?>> futures = new ArrayList<>();
            for (Node node : nodes) {
                futures.add(executor.submit(() -> downloadArtifact(node)));
            }
            try {
                for (Future<?> future : futures) {
                    future.get();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();  // Stops the other downloads, before close() waits for them
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while downloading artifacts", e);
            } catch (ExecutionException e) {
                executor.shutdownNow();
                throw new IllegalStateException(e.getCause().getMessage(), e.getCause());
            }
        }
    }

    private void downloadArtifact(Node node) {
        // Its code, if any, is in the module of the platform, its dependency: the main artifact of the root module
        // holds the metadata of the platforms, or nothing as androidx.graphics:graphics-shapes (an empty aar)
        if (node.platformRedirected && node.classifier == null) {
            JkLog.verbose("%s: artifact left out, replaced by the module of the preferred Kotlin platform.", node);
            return;
        }
        // As Gradle does for an Android project: the aar of a library publishing both a jar and an aar
        String packagingExtension = packagingExtension(node);
        boolean packagingPreferred = packagingExtension != null
                && preferredPackagings.contains(node.packaging.trim());
        if (packagingPreferred) {
            RepoClient.Fetch packagingFetch = repoClient.fetch(new ArtifactRef(node.groupId, node.artifactId,
                    node.version, null, packagingExtension));
            if (packagingFetch.found()) {
                node.files.add(packagingFetch.file());
                return;
            }
        }
        RepoClient.Fetch fetch = repoClient.fetch(node.artifactRef());
        if (fetch.found()) {
            node.files.add(fetch.file());
            return;
        }

        // Modules having 'pom' packaging do not provide a jar
        if (node.pomPackaging && node.classifier == null && "jar".equals(node.extension)) {
            return;
        }

        // As Gradle does, falls back on the packaging for the main artifact of a module declared without type,
        // e.g. an Android library ('aar' packaging) required by a POM which doesn't declare its type
        if (packagingExtension != null && !packagingPreferred) {
            RepoClient.Fetch packagingFetch = repoClient.fetch(new ArtifactRef(node.groupId, node.artifactId,
                    node.version, null, packagingExtension));
            if (packagingFetch.found()) {
                node.files.add(packagingFetch.file());
                return;
            }
        }
        // The root module of a Kotlin Multiplatform library may have no artifact: its code is in the module of
        // each platform, resolved as its dependency (see dependenciesOf)
        if (node.gradleMetadata && node.classifier == null) {
            JkLog.verbose("%s has no artifact: its POM says it is published with Gradle module metadata.", node);
            return;
        }
        addProblem(node.coordinate(), "Artifact " + node.artifactRef() + " not found" + path(node)
                + ". Tried:\n" + fetch.failureReport());
    }

    // The extension of the main artifact given by the packaging, when it differs from 'jar'
    private static String packagingExtension(Node node) {
        if (node.classifier != null || !"jar".equals(node.extension) || node.packaging == null
                || node.packaging.isBlank()) {
            return null;
        }
        String extension = ArtifactTypes.extensionAndClassifier(node.packaging.trim(), null)[0];
        return "jar".equals(extension) || "pom".equals(extension) ? null : extension;
    }

    private static String path(Node node) {
        if (node.parent == null) {
            return "";
        }
        List<String> path = new ArrayList<>();
        for (Node current = node.parent; current != null; current = current.parent) {
            path.add(current.toString());
        }
        return " (required by " + String.join(" <- ", path) + ")";
    }

    private void addProblem(JkCoordinate coordinate, String text) {
        problems.add(JkModuleDepProblem.of(coordinate, text));
    }

    // ------------------------------- Result tree --------------------------------------------------

    // Artifacts of a same module declared directly (e.g. distinct classifiers) make a single node
    private static List<Node> mergeArtifactsOfSameModule(List<Node> roots) {
        Map<String, Node> byModule = new LinkedHashMap<>();
        for (Node root : roots) {
            Node first = byModule.putIfAbsent(root.groupId + ":" + root.artifactId + ":" + root.version, root);
            if (first != null) {
                first.files.addAll(root.files);
                first.children.addAll(root.children);
            }
        }
        return new ArrayList<>(byModule.values());
    }

    private static JkResolvedDependencyNode toTree(Node node) {
        String conf = node.rootQualifier == null ? DEFAULT_CONF : node.scope;
        JkModuleNodeInfo info = JkModuleNodeInfo.of(
                JkModuleId.of(node.groupId, node.artifactId),
                JkVersion.of(node.declaredVersion),
                declaredConfigurations(node),
                Collections.singleton(conf),
                JkVersion.of(node.version),
                node.files).withVariant(node.variant);
        List<JkResolvedDependencyNode> children = node.children.stream().map(GraphBuilder::toTree).toList();
        return JkResolvedDependencyNode.ofModuleDep(info, new ArrayList<>(children));
    }

    // The configurations of the root qualifier that need this node: a 'compile, runtime' dependency is needed by
    // both, while its runtime dependencies are only needed by 'runtime'.
    private static Set<String> declaredConfigurations(Node node) {
        if (node.rootQualifier == null) {
            return Collections.singleton(DEFAULT_CONF);
        }
        int scopeWidth = SCOPES_BY_WIDTH.indexOf(node.scope);
        Set<String> result = new LinkedHashSet<>();
        for (String item : node.rootQualifier.split("->")[0].split(",")) {
            String conf = item.trim().toLowerCase(Locale.ROOT);
            if (SCOPES_BY_WIDTH.indexOf(conf) >= scopeWidth) {
                result.add(conf);
            }
        }
        return result.isEmpty() ? Collections.singleton(node.scope) : result;
    }

}
