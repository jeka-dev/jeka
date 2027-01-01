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

package dev.jeka.core.api.depmanagement.resolution;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.system.JkAnsi;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.IterableUtils;
import dev.jeka.core.internal.utils.PathUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.io.File;
import java.io.Serializable;
import java.nio.file.Path;
import java.util.*;

/**
 * A node of a resolved dependency tree. A node stands either for a module or for files (file or computed
 * dependency). The root node stands for the resolved module itself, possibly anonymous.
 *
 * @author Jerome Angibaud
 */
public class JkResolvedDependencyNode {

    private static final String INDENT = "    ";

    private final JkNodeInfo nodeInfo;

    private final List<JkResolvedDependencyNode> children;

    private final JkVersionProvider resolvedVersions;

    private JkResolvedDependencyNode(JkNodeInfo nodeInfo, List<JkResolvedDependencyNode> children) {
        this.nodeInfo = nodeInfo;
        this.children = children;
        this.resolvedVersions = compute(nodeInfo, children);
    }

    /**
     * Returns an empty instance of tree.
     */
    static JkResolvedDependencyNode ofEmpty(JkNodeInfo nodeInfo) {
        return new JkResolvedDependencyNode(nodeInfo, new LinkedList<>());
    }

    /**
     * Creates a node for the specified module, having the specified children.
     */
    public static JkResolvedDependencyNode ofModuleDep(JkModuleNodeInfo moduleNodeInfo, List<JkResolvedDependencyNode> children) {
        return new JkResolvedDependencyNode(moduleNodeInfo, Collections.unmodifiableList(children));
    }

    /**
     * Creates an anonymous root node having the specified children.
     */
    public static JkResolvedDependencyNode ofRoot(List<JkResolvedDependencyNode> children) {
        return ofModuleDep(JkModuleNodeInfo.ofAnonymousRoot(), children);
    }

    /**
     * Creates a node for the specified file dependency, declared in the specified configurations.
     */
    public static JkResolvedDependencyNode ofFileDep(JkFileDependency dependency, Set<String> configurations) {
        final JkNodeInfo moduleInfo = JkFileNodeInfo.of(configurations, dependency);
        return new JkResolvedDependencyNode(moduleInfo, Collections.unmodifiableList(new LinkedList<>()));
    }

    /**
     * Creates a node from the specified file node information.
     */
    public static JkResolvedDependencyNode ofFileDep(JkFileNodeInfo fileNodeInfo) {
        return new JkResolvedDependencyNode(fileNodeInfo, Collections.emptyList());
    }

    JkResolvedDependencyNode mergeNonModules(List<JkQualifiedDependency> qualifiedDependencies) {
        final List<JkResolvedDependencyNode> result = new LinkedList<>();
        final Set<JkFileDependency> addedFileDeps = new HashSet<>();
        for (final JkResolvedDependencyNode node : this.children) {
                    if (node.isModuleNode()) {
                        addFileDepsToTree(qualifiedDependencies, result, addedFileDeps, node.getModuleId());
                result.add(node);
            }
        }
        addFileDepsToTree(qualifiedDependencies, result, addedFileDeps, null);
        return new JkResolvedDependencyNode(this.nodeInfo,result);
    }

    /**
     * Returns all files resulting from this dependency node (this node itself plus all its descendants), without
     * duplicates.
     */
    public List<Path> getResolvedFiles() {
        final List<Path> list = new LinkedList<>();
        IterableUtils.addAllWithoutDuplicate(list, this.nodeInfo.getFiles());
        for (final JkResolvedDependencyNode child : children) {
            IterableUtils.addAllWithoutDuplicate(list, child.getResolvedFiles());
        }
        return list;
    }

    /**
     * Returns <code>true</code> if this node stands for a module dependency, <code>false</code> if
     * it stands for a file dependency.
     */
    public boolean isModuleNode() {
        return this.nodeInfo instanceof JkModuleNodeInfo;
    }

    /**
     * Returns the module information of this node.
     *
     * @throws IllegalStateException if this node is not a module node.
     */
    public JkModuleNodeInfo getModuleNodeInfo() {
        AssertUtils.state(this.isModuleNode(), "JkResolvedDependencyNode can only be used on module nodes");
        return (JkModuleNodeInfo) this.nodeInfo;
    }

    /**
     * Returns the module information of this node. Same as {@link #getModuleNodeInfo()}.
     *
     * @throws IllegalStateException if this node is not a module node.
     */
    public JkModuleNodeInfo getModuleInfo() {
        if (this.nodeInfo instanceof JkModuleNodeInfo) {
            return (JkModuleNodeInfo) this.nodeInfo;
        }
        throw new IllegalStateException("The current node is type of " + this.nodeInfo.getClass().getName()
                + " (for " + this.nodeInfo + "), so is not a module dependency as expected. Caller must check if type is correct before calling this method.");
    }

    /**
     * Returns information relative to this dependency node.
     */
    public JkNodeInfo getNodeInfo() {
        return this.nodeInfo;
    }

    /**
     * Returns the children nodes for this node in the tree structure.
     */
    public List<JkResolvedDependencyNode> getChildren() {
        return children;
    }

    /**
     * Returns <code>true</code> if this node or one of its descendants stands for the specified module.
     * Evicted nodes are not taken into account.
     */
    public boolean contains(JkModuleId moduleId) {
        if (this.isModuleNode() && moduleId.equals(this.getModuleInfo().getModuleId()) && !this.getModuleInfo().isEvicted()) {
            return true;
        }
        for (final JkResolvedDependencyNode child : this.children) {
            final boolean contains = child.contains(moduleId);
            if (contains) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the resolved versions of this node and all its descendants. The root and evicted nodes are not
     * taken into account.
     */
    public JkVersionProvider getResolvedVersions() {
        return this.resolvedVersions;
    }

    /**
     * Returns the coordinates of the descendant modules of this node, evicted ones excluded.
     */
    public Set<JkCoordinate> getDescendantModuleCoordinates() {
        return resolvedModules(true);
    }

    private Set<JkCoordinate> resolvedModules(boolean root) {
        final Set<JkCoordinate> result = new HashSet<>();
        if (!root && this.isModuleNode() && !this.getModuleInfo().isEvicted()) {
            result.add(this.getModuleInfo().jkModuleId.toCoordinate(this.getModuleInfo().resolvedVersion.getValue()));
        }
        for (final JkResolvedDependencyNode child : this.children) {
            result.addAll(child.resolvedModules(false));
        }
        return result;
    }

    /**
     * Returns the children of this node standing for the specified module. Children that are not module nodes
     * are ignored.
     */
    public List<JkResolvedDependencyNode> getChildren(JkModuleId jkModuleId) {
        final List<JkResolvedDependencyNode> result = new LinkedList<>();
        for (final JkResolvedDependencyNode child : getChildren()) {
            if (child.isModuleNode() && child.getModuleInfo().getModuleId().equals(jkModuleId)) {

                result.add(child);
            }
        }
        return result;
    }

    /**
     * Returns the first child of this node standing for the specified module, or an empty optional if none.
     */
    public Optional<JkResolvedDependencyNode> findChild(JkModuleId jkModuleId) {
        return Optional.ofNullable(findChildOrNull(jkModuleId));
    }

    private JkResolvedDependencyNode findChildOrNull(JkModuleId jkModuleId) {
        for (final JkResolvedDependencyNode node : children) {
            if (node.isModuleNode() && node.getModuleId().equals(jkModuleId)) {

                return node;
            }
        }
        return null;
    }

    /**
     * Returns a merge of this node with the specified one. The children of the merged node are the children of
     * this node plus those of the other node that are not module nodes already present among them.
     */
    public JkResolvedDependencyNode withMerging(JkResolvedDependencyNode other) {
        final List<JkResolvedDependencyNode> resultChildren = new LinkedList<>(this.children);
        for (final JkResolvedDependencyNode otherNodeChild : other.children) {
            if (!otherNodeChild.isModuleNode() || !directChildrenContains(otherNodeChild.getModuleInfo().getModuleId())) {
                resultChildren.add(otherNodeChild);
            }
        }
        return new JkResolvedDependencyNode(this.nodeInfo, resultChildren);
    }

    private static void addFileDepsToTree(List<JkQualifiedDependency> qualifiedDependencies, List<JkResolvedDependencyNode> result,
                                          Set<JkFileDependency> addedFileDeps, JkModuleId jkModuleId) {
        for (final JkQualifiedDependency qualifiedDependency : depsUntilLast(qualifiedDependencies, jkModuleId)) {
            final JkFileDependency fileDep = (JkFileDependency) qualifiedDependency.getDependency();
            if (!addedFileDeps.contains(fileDep)) {
                String qualifier = qualifiedDependency.getQualifier();
                Set<String> configurations = qualifier == null ? Collections.emptySet() : Collections.singleton(qualifier);
                final JkResolvedDependencyNode fileNode = JkResolvedDependencyNode.ofFileDep(fileDep, configurations);
                addedFileDeps.add(fileDep);
                result.add(fileNode);
            }
        }
    }

    /**
     * Returns all descendant nodes of this one, depth first.
     */
    public List<JkResolvedDependencyNode> toFlattenList() {
        final List<JkResolvedDependencyNode> result = new LinkedList<>();
        for (final JkResolvedDependencyNode child : this.getChildren()) {
            result.add(child);
            result.addAll(child.toFlattenList());
        }
        return result;
    }

    /**
     * Returns the first node, among this one and its descendants (depth first), standing for the specified module.
     * Returns an empty optional if none.
     */
    public Optional<JkResolvedDependencyNode> findFirst(JkModuleId jkModuleId) {
        return Optional.ofNullable(findFirstOrNull(jkModuleId));
    }

    private JkResolvedDependencyNode findFirstOrNull(JkModuleId jkModuleId) {
        if (this.isModuleNode() && jkModuleId.equals(this.getModuleId())) {
            return this;
        }
        for (final JkResolvedDependencyNode child : this.toFlattenList()) {
            if (child.isModuleNode() && jkModuleId.equals(child.getModuleId())) {
                return child;
            }
        }
        return null;
    }

    private boolean directChildrenContains(JkModuleId jkModuleId) {
        for (final JkResolvedDependencyNode dependencyNode : this.children) {
            if (dependencyNode.isModuleNode() && dependencyNode.getModuleId().equals(jkModuleId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the lines of a textual representation of this dependency tree. Modules already expanded elsewhere
     * in the tree are not expanded again.
     */
    public List<String> toStrings() {
        if (this.nodeInfo == null || this.isModuleNode()) {
            return this.toStrings(false, -1, new HashSet<>(), new HashSet<>());
        }
        return Collections.singletonList(this.nodeInfo.toString());
    }

    private List<String> toStrings(boolean showRoot, int indentLevel, Set<JkModuleId> extendedModules,
                                   Set<JkModuleId> selectedModules) {
        final List<String> result = new LinkedList<>();
        if (showRoot) {
            String label = nodeInfo.asString();
            if (isModuleNode() && selectedModules.contains(getModuleId())) {
                label = JkAnsi.of().a(JkAnsi.Attribute.INTENSITY_FAINT).a(label).reset().toString();
            }
            result.add(INDENT.repeat(indentLevel) + label);
        }
        if (isModuleNode() && nodeInfo != null && !getModuleInfo().isUnselected()) {
            selectedModules.add(getModuleInfo().getModuleId());
        }
        if (this.nodeInfo == null || (this.isModuleNode() && !extendedModules.contains(this.getModuleId()))) {
            if (this.nodeInfo != null) {
                extendedModules.add(this.getModuleId());
            }
            for (final JkResolvedDependencyNode child : children) {
                result.addAll(child.toStrings(true, indentLevel+1, extendedModules, selectedModules));
            }
        }
        return result;
    }

    /**
     * Returns an XML representation of this node and its descendants.
     *
     * @param root <code>true</code> if this node is to be represented as the root element.
     */
    public Element toDomElement(Document document, boolean root) {
        Element element;
        if (root) {
            element = document.createElement("rootDependency");
        } else {
            element = document.createElement("dependency");
            if (nodeInfo instanceof JkModuleNodeInfo) {
                JkModuleNodeInfo moduleNodeInfo = (JkModuleNodeInfo) nodeInfo;
                element.setAttribute("moduleId", moduleNodeInfo.jkModuleId.toString());
                element.setAttribute("resolvedVersion", moduleNodeInfo.resolvedVersion.getValue());
                if (moduleNodeInfo.isEvicted()) {
                    element.setAttribute("evicted", "true");
                }
                if (moduleNodeInfo.variant != null) {
                    element.setAttribute("variant", moduleNodeInfo.variant);
                }
                element.setAttribute("declaredVersion", moduleNodeInfo.declaredVersion.getValue());
                element.setAttribute("configurations", String.join(",", moduleNodeInfo.declaredConfigurations));
            }
        }
        for (JkResolvedDependencyNode childNode : children) {
            Element childElement = childNode.toDomElement(document, false);
            element.appendChild(childElement);
        }
        return element;
    }

    /**
     * Returns a complete representation string of the tree.
     */
    public String toStringTree() {
        final StringBuilder builder = new StringBuilder();
        for (final String line: toStrings()) {
            builder.append(line).append("\n");
        }
        return builder.toString();
    }

    private JkModuleId getModuleId() {
        return getModuleInfo().getModuleId();
    }

    @Override
    public String toString() {
        return this.getNodeInfo().toString();
    }

    /**
     * Information about a node of the dependency tree.
     */
    public interface JkNodeInfo extends Serializable {

        /**
         * Returns the files of this node.
         */
        List<Path> getFiles();

        /**
         * Returns the configurations this node is declared in.
         */
        Set<String> getDeclaredConfigurations();

        /**
         * Returns a human-readable description of this node.
         */
        String asString();

    }

    /**
     * Information about a module node: declared and resolved versions, configurations and artifact files.
     */
    public static final class JkModuleNodeInfo implements Serializable, JkNodeInfo {

        private static final long serialVersionUID = 1L;

        private final JkModuleId jkModuleId;
        private final JkVersion declaredVersion;
        private final Set<String> declaredConfigurations;  // the left conf mapping side in the caller dependency description
        private final Set<String> rootConfigurations; // configurations fetching this node to baseTree
        private final JkVersion resolvedVersion;
        private final List<File> artifacts; // Path is not serializable
        private final boolean treeRoot;
        private String variant;  // set by withVariant only

        JkModuleNodeInfo(JkModuleId jkModuleId, JkVersion declaredVersion, Set<String> declaredConfigurations,
                         Set<String> rootConfigurations, JkVersion resolvedVersion, List<Path> artifacts) {
            this(jkModuleId, declaredVersion, declaredConfigurations, rootConfigurations, resolvedVersion, artifacts, false);
        }

        JkModuleNodeInfo(JkModuleId jkModuleId, JkVersion declaredVersion, Set<String> declaredConfigurations,
                         Set<String> rootConfigurations, JkVersion resolvedVersion, List<Path> artifacts, boolean treeRoot) {
            this.jkModuleId = jkModuleId;
            this.declaredVersion = declaredVersion;
            this.declaredConfigurations = declaredConfigurations;
            this.rootConfigurations = rootConfigurations;
            this.resolvedVersion = resolvedVersion;
            this.artifacts = Collections.unmodifiableList(new LinkedList<>(PathUtils.toFiles(artifacts)));
            this.treeRoot = treeRoot;
        }

        static JkModuleNodeInfo ofAnonymousRoot() {
            return new JkModuleNodeInfo(JkModuleId.of("anonymousGroup:anonymousName"),
                    JkVersion.UNSPECIFIED,
                    new HashSet<>(), new HashSet<>(), JkVersion.UNSPECIFIED, new LinkedList<>(), true);
        }

        /**
         * Creates the information of a root node standing for the specified module.
         */
        public static JkModuleNodeInfo ofRoot(JkCoordinate versionedCoordinate) {
            return new JkModuleNodeInfo(versionedCoordinate.getModuleId(), versionedCoordinate.getVersion(),
                    new HashSet<>(), new HashSet<>(), versionedCoordinate.getVersion(), new LinkedList<>(), true);
        }

        /**
         * Creates the information of a module node.
         *
         * @param declaredConfigurations The configurations on the left side of the configuration mapping of the
         *                               dependency declaring this module.
         * @param rootConfigurations The root configurations fetching this module.
         * @param resolvedVersion The resolved version, or <code>null</code> if the module is evicted.
         */
        public static JkModuleNodeInfo of(JkModuleId moduleId, JkVersion declaredVersion,
                                          Set<String> declaredConfigurations,
                                          Set<String> rootConfigurations,
                                          JkVersion resolvedVersion,
                                          List<Path> artifacts) {
            return new JkModuleNodeInfo(moduleId, declaredVersion, declaredConfigurations, rootConfigurations,
                    resolvedVersion, artifacts);
        }

        /**
         * Returns a copy of this information, for a Kotlin Multiplatform module replaced by the one of a platform.
         *
         * @param variant The platform and the module used instead, as <i>Android variant: okhttp-android</i>, or
         *                <code>null</code> if this module is not replaced.
         */
        public JkModuleNodeInfo withVariant(String variant) {
            JkModuleNodeInfo result = new JkModuleNodeInfo(jkModuleId, declaredVersion, declaredConfigurations,
                    rootConfigurations, resolvedVersion, getFiles(), treeRoot);
            result.variant = variant;
            return result;
        }

        /**
         * Returns the platform and the module used instead of this Kotlin Multiplatform module, as
         * <i>Android variant: okhttp-android</i>, or <code>null</code> if this module is not replaced.
         */
        public String getVariant() {
            return variant;
        }

        /**
         * Returns the module id.
         */
        public JkModuleId getModuleId() {
            return jkModuleId;
        }

        /**
         * Returns the coordinate of the module with its resolved version.
         */
        public JkCoordinate getResolvedCoordinate() {
            return jkModuleId.toCoordinate(resolvedVersion.getValue());
        }

        /**
         * Returns the version declared for this module.
         */
        public JkVersion getDeclaredVersion() {
            return declaredVersion;
        }

        @Override
        public Set<String> getDeclaredConfigurations() {
            return declaredConfigurations;
        }

        /**
         * Returns the root configurations fetching this module.
         */
        public Set<String> getRootConfigurations() {
            return rootConfigurations;
        }

        /**
         * Returns the resolved version, or <code>null</code> if the module is evicted.
         */
        public JkVersion getResolvedVersion() {
            return resolvedVersion;
        }

        /**
         * Returns <code>true</code> if the resolved version differs from the declared one, or if the module is evicted.
         */
        public boolean isUnselected() {
            return resolvedVersion == null || !resolvedVersion.equals(declaredVersion);
        }

        @Override
        public String asString() {
            if (treeRoot) {
                return "Root";
            }
            final String resolvedVersionName = isEvicted() ? "(evicted)" : resolvedVersion.getValue();
            final String declaredVersionLabel = getDeclaredVersion().getValue().equals(resolvedVersionName)
                    ? "" : " (declared as " + getDeclaredVersion() + ")";
            String module = jkModuleId + ":" + resolvedVersion;
            if (!declaredConfigurations.equals(Collections.singleton("default"))) {
                module = module + declaredVersionLabel;
            }
            if (variant != null) {
                module = module + " [" + variant + "]";
            }
            if (isUnselected()) {
                module = JkAnsi.of().fgBright(JkAnsi.Color.BLACK).a(module).reset().toString();
            }
            return module;
        }

        @Override
        public String toString() {
            return asString();
        }

        /**
         * Returns <code>true</code> if this module has been evicted from the resolution (no resolved version).
         */
        public boolean isEvicted() {
            return resolvedVersion == null;
        }

        @Override
        public List<Path> getFiles() {
            return PathUtils.toPaths(artifacts);
        }

    }

    private static List<JkQualifiedDependency> depsUntilLast(List<JkQualifiedDependency> qualifiedDependencies,
                                                             JkModuleId to) {
        final List<JkQualifiedDependency> result = new LinkedList<>();
        final List<JkQualifiedDependency> partialResult = new LinkedList<>();
        for (final JkQualifiedDependency qualifiedDependency : qualifiedDependencies) {
            JkDependency dependency = qualifiedDependency.getDependency();
            if (dependency instanceof JkCoordinateDependency) {
                final JkCoordinateDependency coordinateDependency = (JkCoordinateDependency) dependency;
                final JkModuleId jkModuleId = coordinateDependency.getCoordinate().getModuleId();
                if (jkModuleId.equals(to)) {
                    result.addAll(partialResult);
                    partialResult.clear();
                }
            } else {
                partialResult.add(qualifiedDependency);
            }
        }
        if (to == null) {
            result.addAll(partialResult);
        }
        return result;
    }

    private static JkVersionProvider compute(JkNodeInfo nodeInfo, List<JkResolvedDependencyNode> children) {
        JkVersionProvider result = JkVersionProvider.of();
        if (nodeInfo instanceof JkModuleNodeInfo) {
            final JkModuleNodeInfo moduleNodeInfo = (JkModuleNodeInfo) nodeInfo;
            if (!moduleNodeInfo.treeRoot && !moduleNodeInfo.isEvicted()) {
                result = result.and(moduleNodeInfo.jkModuleId, moduleNodeInfo.resolvedVersion);
            }
        }
        for (final JkResolvedDependencyNode child : children) {
            result = result.and(compute(child.getNodeInfo(), child.getChildren()));
        }
        return result;
    }

    /**
     * Information about a file node.
     */
    public static final class JkFileNodeInfo implements Serializable, JkNodeInfo {

        private static final long serialVersionUID = 1L;

        /**
         * Creates the information of a node standing for the specified file dependency. For a computed dependency,
         * the files are computed if missing.
         */
        public static JkFileNodeInfo of(Set<String> configurations, JkFileDependency dependency) {
            if (dependency instanceof JkComputedDependency) {
                final JkComputedDependency computedDependency = (JkComputedDependency) dependency;
                return new JkFileNodeInfo(computedDependency.getFiles(), configurations, computedDependency);
            }
            return new JkFileNodeInfo(dependency.getFiles() ,configurations, null);
        }

        // for serialization, we need to use File class instead of Path
        private final List<File> files;

        private final Set<String> configurations;

        private final transient JkComputedDependency computationOrigin;

        private JkFileNodeInfo(List<Path> files, Set<String> configurations, JkComputedDependency origin) {
            this.files = Collections.unmodifiableList(new LinkedList<>(PathUtils.toFiles(files)));
            this.configurations = Collections.unmodifiableSet(new HashSet<>(configurations));
            this.computationOrigin = origin;
        }

        /**
         * Returns <code>true</code> if this node comes from a computed dependency.
         */
        public boolean isComputed() {
            return computationOrigin != null;
        }

        /**
         * Returns the computed dependency this node comes from, or <code>null</code> if it does not come from one.
         */
        public JkComputedDependency computationOrigin() {
            return computationOrigin;
        }

        @Override
        public List<Path> getFiles() {
            return PathUtils.toPaths(files);
        }

        @Override
        public Set<String> getDeclaredConfigurations() {
            return configurations;
        }

        @Override
        public String toString() {
            return asString();
        }

        /**
         * Returns the files of this node, flagged as computed if they come from a computed dependency.
         */
        public String asString() {
            return files + (isComputed() ? " (computed)" : "");
        }
    }

}
