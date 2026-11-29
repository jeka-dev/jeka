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

package dev.jeka.core.api.depmanagement.engine;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.resolution.JkModuleDepProblem;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode.JkModuleNodeInfo;
import dev.jeka.core.api.system.JkLog;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/**
 * Collects the dependency graph as Maven does:
 * <ul>
 *     <li>the nearest version wins, and the first declared wins at equal depth,</li>
 *     <li>test, provided and optional dependencies of dependencies are not transitive,</li>
 *     <li>scopes are derived along the path, and a winner takes the widest scope of all its occurrences,</li>
 *     <li>the version provider of the resolved dependency set overrides the versions of transitive dependencies,
 *     as the <code>dependencyManagement</code> section of a Maven project does.</li>
 * </ul>
 * Conflicts are detected on groupId, artifactId, extension and classifier, as in Maven.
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

    private final RepoClient repoClient;

    private final PomLoader pomLoader;

    private final JkVersionProvider versionProvider;

    private final Set<JkDependencyExclusion> globalExclusions;

    private final List<JkModuleDepProblem> problems = Collections.synchronizedList(new ArrayList<>());

    private final Map<String, Node> selected = new HashMap<>();

    private final List<Node> bfsOrder = new ArrayList<>();

    private final Map<String, Set<String>> versionListCache = new HashMap<>();

    private static final class Node {
        Node parent;
        String groupId;
        String artifactId;
        String classifier;   // null for the main artifact
        String extension;
        String declaredVersion;
        String version;
        String declaredScope;  // the scope declared in the parent POM, or the scope of the direct dependency
        String scope;          // effective scope
        boolean direct;
        boolean compileOnly;   // a direct ancestor has JkTransitivity.COMPILE
        boolean transitive;
        boolean pomPackaging;
        String rootQualifier;  // qualifier of the direct dependency this node comes from, possibly null
        List<PomDependency.Exclusion> exclusions = List.of();
        final List<Node> children = new ArrayList<>();
        final List<Node> losers = new ArrayList<>();  // conflicting occurrences of this winner
        final List<Path> files = new ArrayList<>();

        String key() {
            return groupId + ":" + artifactId + ":" + extension + ":" + (classifier == null ? "" : classifier);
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

    GraphBuilder(RepoClient repoClient, PomLoader pomLoader, JkQualifiedDependencySet dependencies) {
        this.repoClient = repoClient;
        this.pomLoader = pomLoader;
        this.versionProvider = dependencies.getVersionProvider();
        this.globalExclusions = dependencies.getGlobalExclusions();
    }

    JkResolveResult resolve(JkCoordinate rootCoordinate, JkQualifiedDependencySet dependencies) {
        List<Node> roots = directNodes(dependencies);
        collect(roots);
        computeEffectiveScopes();
        downloadArtifacts();
        List<JkResolvedDependencyNode> children = roots.stream().map(GraphBuilder::toTree).toList();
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

    private List<Node> directNodes(JkQualifiedDependencySet dependencies) {
        List<Node> result = new ArrayList<>();
        for (JkQualifiedDependency qualifiedDependency : dependencies.getEntries()) {
            if (!(qualifiedDependency.getDependency() instanceof JkCoordinateDependency dependency)) {
                continue;
            }
            JkCoordinate coordinate = dependency.getCoordinate();
            JkCoordinate.JkArtifactSpecification spec = coordinate.getArtifactSpecification();
            JkTransitivity transitivity = dependency.getTransitivity();
            if (transitivity == null) {
                transitivity = coordinate.isTransitiveByDefault() ? JkTransitivity.RUNTIME : JkTransitivity.NONE;
            }
            List<PomDependency.Exclusion> exclusions = dependency.getExclusions().stream()
                    .map(exclusion -> new PomDependency.Exclusion(exclusion.getModuleId().getGroup(),
                            exclusion.getModuleId().getName()))
                    .toList();
            String type = spec.getType() == null ? "jar" : spec.getType();
            for (String classifier : spec.getClassifiers()) {
                Node node = new Node();
                node.groupId = coordinate.getModuleId().getGroup();
                node.artifactId = coordinate.getModuleId().getName();
                String[] extensionAndClassifier = ArtifactTypes.extensionAndClassifier(type, classifier);
                node.extension = extensionAndClassifier[0];
                node.classifier = extensionAndClassifier[1];
                node.declaredVersion = coordinate.getVersion().getValue();
                node.direct = true;
                node.rootQualifier = qualifiedDependency.getQualifier();
                node.declaredScope = scopeOfQualifier(node.rootQualifier);
                node.scope = node.declaredScope;
                node.transitive = transitivity != JkTransitivity.NONE;
                node.compileOnly = transitivity == JkTransitivity.COMPILE;
                node.exclusions = exclusions;
                Node existing = selected.get(node.key());
                if (existing != null) {
                    JkLog.verbose("Dependency %s declared twice. Keep the first declaration.", node);
                    continue;
                }
                if (!selectVersion(node, null)) {
                    continue;
                }
                selected.put(node.key(), node);
                result.add(node);
            }
        }
        return result;
    }

    private void collect(List<Node> roots) {
        Deque<Node> queue = new ArrayDeque<>(roots);
        while (!queue.isEmpty()) {
            Node node = queue.poll();
            bfsOrder.add(node);
            EffectivePom pom = pomOf(node);
            if (pom == null || !node.transitive) {
                continue;
            }
            for (PomDependency dep : pom.dependencies()) {
                Node child = childNode(node, dep, pom);
                if (child == null) {
                    continue;
                }
                Node winner = selected.get(child.key());
                if (winner != null) {
                    winner.losers.add(child);
                    continue;
                }
                if (!selectVersion(child, pom)) {
                    continue;
                }
                selected.put(child.key(), child);
                node.children.add(child);
                queue.add(child);
            }
        }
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
        if (!constraint.isDynamic()) {
            node.version = declared;
            return true;
        }
        Set<String> versions = versionListCache.computeIfAbsent(node.groupId + ":" + node.artifactId,
                key -> repoClient.listVersions(node.groupId, node.artifactId));
        Optional<String> version = constraint.select(versions);
        if (version.isEmpty()) {
            addProblem(node.coordinate(), "No version matching " + declared + " found for "
                    + node.groupId + ":" + node.artifactId + " among " + versions);
            return false;
        }
        node.version = version.get();
        return true;
    }

    // Returns null if the POM is missing: the node then has no dependencies, as in Maven.
    private EffectivePom pomOf(Node node) {
        for (int i = 0; i <= MAX_RELOCATIONS; i++) {
            EffectivePom pom;
            try {
                pom = pomLoader.load(node.groupId, node.artifactId, node.version);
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
            ArtifactRef relocation = pom.relocation();
            if (relocation == null || (relocation.groupId().equals(node.groupId)
                    && relocation.artifactId().equals(node.artifactId)
                    && relocation.version().equals(node.version))) {
                node.pomPackaging = "pom".equals(pom.packaging());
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
        ExecutorService executor = Executors.newFixedThreadPool(Math.min(DOWNLOAD_THREADS, nodes.size()),
                runnable -> {
                    Thread thread = new Thread(runnable, "jeka-artifact-download");
                    thread.setDaemon(true);
                    return thread;
                });
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Node node : nodes) {
                futures.add(executor.submit(() -> downloadArtifact(node)));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while downloading artifacts", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause().getMessage(), e.getCause());
        } finally {
            executor.shutdownNow();
        }
    }

    private void downloadArtifact(Node node) {
        RepoClient.Fetch fetch = repoClient.fetch(node.artifactRef());
        if (fetch.found()) {
            node.files.add(fetch.file());
            return;
        }

        // Modules having 'pom' packaging do not provide a jar
        if (node.pomPackaging && node.classifier == null && "jar".equals(node.extension)) {
            return;
        }
        addProblem(node.coordinate(), "Artifact " + node.artifactRef() + " not found" + path(node)
                + ". Tried:\n" + fetch.failureReport());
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

    private static JkResolvedDependencyNode toTree(Node node) {
        String conf = node.rootQualifier == null ? DEFAULT_CONF : node.scope;
        JkModuleNodeInfo info = JkModuleNodeInfo.of(
                JkModuleId.of(node.groupId, node.artifactId),
                JkVersion.of(node.declaredVersion),
                Collections.singleton(conf),
                Collections.singleton(conf),
                JkVersion.of(node.version),
                node.files);
        List<JkResolvedDependencyNode> children = node.children.stream().map(GraphBuilder::toTree).toList();
        return JkResolvedDependencyNode.ofModuleDep(info, new ArrayList<>(children));
    }

}
