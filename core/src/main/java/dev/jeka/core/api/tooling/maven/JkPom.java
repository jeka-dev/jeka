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

package dev.jeka.core.api.tooling.maven;

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.marshalling.xml.JkDomDocument;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsObject;
import dev.jeka.core.api.utils.JkUtilsXml;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.*;

import static dev.jeka.core.api.depmanagement.JkQualifiedDependencySet.*;

/**
 * Wraps a POM file (ideally an effective POM) and provides methods to extract information from it.
 *
 * @author Jerome Angibaud
 */
public final class JkPom {

    private static final String DEPENDENCIES = "dependencies";
    private static final String PARENT = "parent";
    private static final String ARTIFACT_ID = "artifactId";
    private static final String GROUP_ID = "groupId";
    private static final String VERSION = "version";

    private static final List<String> KNOWN_SCOPE = List.of(
            COMPILE_SCOPE,
            RUNTIME_SCOPE,
            PROVIDED_SCOPE,
            TEST_SCOPE,
            IMPORT_SCOPE);

    private final Document pomDoc;

    private JkPom(Document pomDoc) {
        super();
        this.pomDoc = pomDoc;
    }

    /**
     * Creates a {@link JkPom} from a POM file, ideally an effective POM.
     */
    public static JkPom of(Path file) {
        final Document document = JkUtilsXml.documentFrom(file);
        return new JkPom(document);
    }

    static JkPom of(InputStream is) {
        final Document document = JkDomDocument.parse(is).getW3cDocument();
        return new JkPom(document);
    }

    /**
     * Creates the effective POM of the specified Maven coordinate: the POM is downloaded with its parents,
     * merged with them, then interpolated. Imported BOMs are handled by {@link #toVersionProvider(JkRepoSet)}.
     *
     * @param coordinate The Maven coordinate of the module.
     * @param repoSet The repositories to download the POMs from.
     */
    public static JkPom ofEffectivePom(JkCoordinate coordinate, JkRepoSet repoSet) {
        JkCoordinateFileProxy.of(repoSet, coordinate).get();  // downloads the POM
        Document pomDoc = new PomResolver(repoSet).effectivePom(coordinate);
        return new JkPom(pomDoc);
    }

    private Element propertiesEl() {
        return JkUtilsXml.directChild(projectEl(), "properties");
    }

    private Element dependenciesElement() {
        return JkUtilsXml.directChild(projectEl(), DEPENDENCIES);
    }

    private Element dependencyManagementEl() {
        return JkUtilsXml.directChild(projectEl(), "dependencyManagement");
    }

    private Element repositoriesEl() {
        return JkUtilsXml.directChild(projectEl(), "repositories");
    }

    private Element projectEl() {
        return pomDoc.getDocumentElement();
    }

    /**
     * Returns the groupId declared in this POM, or <code>null</code> if it is inherited from the parent.
     */
    public String getGroupId() {
        return JkUtilsXml.directChildText(projectEl(), GROUP_ID);
    }

    /**
     * Returns the groupId of the parent, or <code>null</code> if this POM has no parent.
     */
    public String getParentGroupId() {
        Element parentEl = JkUtilsXml.directChild(projectEl(), PARENT);
        if (parentEl != null) {
            return JkUtilsXml.directChildText(parentEl, GROUP_ID);
        }
        return null;
    }

    /**
     * Returns the artifactId of this POM.
     */
    public String getArtifactId() {
        return JkUtilsXml.directChildText(projectEl(), ARTIFACT_ID);
    }

    /**
     * Returns the version declared in this POM, or <code>null</code> if it is inherited from the parent.
     */
    public String getVersion() {
        return JkUtilsXml.directChildText(projectEl(), VERSION);
    }

    /**
     * Returns the version of the parent, or <code>null</code> if this POM has no parent.
     */
    public String getParentVersion() {
        Element parentEl = JkUtilsXml.directChild(projectEl(), PARENT);
        if (parentEl != null) {
            return JkUtilsXml.directChildText(parentEl, VERSION);
        }
        return null;
    }

    /**
     * Returns the dependencies declared in this POM, qualified with their Maven scope. Property placeholders are
     * not interpolated: use an effective POM for this.
     */
    public JkQualifiedDependencySet getDependencies() {
        Element dependenciesEl = dependenciesElement();
        if (dependenciesEl == null) {
            return JkQualifiedDependencySet.of();
        }
        return dependencies(dependenciesEl, getProperties());
    }


    /**
     * The dependencies declared in the dependencyManagement section of this POM, without any resolution.
     */
    List<JkCoordinateDependency> getManagedDependencies() {
        Element dependencyManagementEl = dependencyManagementEl();
        if (dependencyManagementEl == null) {
            return List.of();
        }
        Element dependenciesEl = JkUtilsXml.directChild(dependencyManagementEl, DEPENDENCIES);
        if (dependenciesEl == null) {
            return List.of();
        }
        return dependencies(dependenciesEl, getProperties()).getCoordinateDependencies();
    }

    /**
     * The paths of the dependencies having 'system' scope.
     */
    List<String> getSystemPaths() {
        Element dependenciesEl = dependenciesElement();
        if (dependenciesEl == null) {
            return List.of();
        }
        return JkUtilsXml.directChildren(dependenciesEl, "dependency").stream()
                .map(dependencyEl -> JkUtilsXml.directChildText(dependencyEl, "systemPath"))
                .filter(Objects::nonNull)
                .map(String::trim)
                .toList();
    }

    /**
     * Returns the path, relative to the POM directory, where the parent POM may be located, or <code>null</code>
     * if this POM has no parent or if the parent must not be looked up in the file system.
     */
    String getParentRelativePath() {
        Element parentEl = JkUtilsXml.directChild(projectEl(), PARENT);
        if (parentEl == null) {
            return null;
        }
        String relativePath = JkUtilsXml.directChildText(parentEl, "relativePath");
        if (relativePath == null) {
            return "../pom.xml";
        }
        return relativePath.isBlank() ? null : relativePath.trim();
    }

    /**
     * The artifactId of the parent, or <code>null</code> if this POM has no parent.
     */
    String getParentArtifactId() {
        Element parentEl = JkUtilsXml.directChild(projectEl(), PARENT);
        return parentEl == null ? null : JkUtilsXml.directChildText(parentEl, ARTIFACT_ID);
    }

    /**
     * Returns the versions managed in the <code>dependencyManagement</code> section of this POM, as a
     * {@link JkVersionProvider}. Returns an empty provider if there is no such section.
     * Dependencies of type "pom" and scope "import" are imported BOMs: their managed versions are added,
     * unless this POM or a previously imported BOM already manages the same module.
     * <p>
     * Use this method on an effective POM (see {@link #toEffectivePom(JkRepoSet)}) to get full resolution.
     *
     * @param repos The repositories to download the imported BOMs from.
     */
    public JkVersionProvider toVersionProvider(JkRepoSet repos) {
        return toVersionProvider(repos, new HashSet<>());
    }

    private JkVersionProvider toVersionProvider(JkRepoSet repos, Set<JkCoordinate> resolvedCoordinates) {
        final List<JkCoordinate> coordinates = new LinkedList<>();
        Element dependencyManagementEl = dependencyManagementEl();
        if (dependencyManagementEl == null) {
            return JkVersionProvider.of();
        }
        final Element dependenciesEl = JkUtilsXml.directChild(dependencyManagementEl,
                DEPENDENCIES);
        if (dependenciesEl == null) {
            return JkVersionProvider.of();
        }
        final JkQualifiedDependencySet scopedDependencies = dependencies(dependenciesEl, getProperties());

        // As in Maven, only dependencies of type 'pom' and scope 'import' are imported BOMs.
        List<JkCoordinate> importedBoms = new LinkedList<>();
        for (final JkQualifiedDependency qualifiedDependency : scopedDependencies.getEntries()) {
            if (!(qualifiedDependency.getDependency() instanceof JkCoordinateDependency)) {
                continue;
            }
            JkCoordinate coordinate = ((JkCoordinateDependency) qualifiedDependency.getDependency()).getCoordinate();
            if ("pom".equals(coordinate.getArtifactSpecification().getType())
                    && IMPORT_SCOPE.equals(qualifiedDependency.getQualifier())) {
                importedBoms.add(coordinate);
            } else {
                coordinates.add(coordinate);
            }
        }

        // Import recursively boms. As in Maven, versions declared in this POM win over imported ones,
        // and the first imported BOM wins over the next ones.
        Set<JkModuleId> managedModules = new HashSet<>();
        coordinates.forEach(coordinate -> managedModules.add(coordinate.getModuleId()));
        importedBoms.forEach(pomCoordinate ->
                importBom(pomCoordinate.withType("pom"), repos, resolvedCoordinates, managedModules, coordinates));
        return JkVersionProvider.of(coordinates);
    }

    // Adds to coordinates the versions of the BOM for the modules not managed yet
    private static void importBom(JkCoordinate pomCoordinate, JkRepoSet repos, Set<JkCoordinate> resolvedCoordinates,
                                  Set<JkModuleId> managedModules, List<JkCoordinate> coordinates) {
        if (!resolvedCoordinates.add(pomCoordinate)) {
            return;
        }
        JkLog.debug("Resolving bom: " + pomCoordinate);
        JkPom resolvedImportedBom = new JkPom(new PomResolver(repos).effectivePom(pomCoordinate));
        for (JkCoordinate coordinate : resolvedImportedBom.toVersionProvider(repos, resolvedCoordinates).toList()) {
            if (managedModules.add(coordinate.getModuleId())) {
                coordinates.add(coordinate);
            }
        }
    }

    /**
     * Returns the properties declared in the <code>properties</code> section of this POM.
     */
    public Map<String, String> getProperties() {
        final Map<String, String> result = new HashMap<>();
        if (propertiesEl() != null) {
            final NodeList nodeList = propertiesEl().getChildNodes();
            for (int i = 0; i < nodeList.getLength(); i++) {
                final Node node = nodeList.item(i);
                if (node instanceof Element) {
                    final Element element = (Element) node;
                    result.put(element.getTagName(), element.getTextContent());
                }
            }
        }
        return result;
    }



    /**
     * Returns the exclusions declared on the dependencies of the <code>dependencyManagement</code> section of
     * this POM.
     */
    public DependencyExclusions getDependencyExclusion() {
        DependencyExclusions result = DependencyExclusions.of();
        Element dependencyManagementEl = dependencyManagementEl();
        if (dependencyManagementEl == null) {
            return result;
        }
        final Element dependenciesEl = JkUtilsXml.directChild(dependencyManagementEl, DEPENDENCIES);
        if (dependenciesEl == null) {
            return result;
        }
        final JkQualifiedDependencySet scopedDependencies = dependencies(dependenciesEl, getProperties());
        for (final JkCoordinateDependency coordinateDependency : scopedDependencies.getCoordinateDependencies()) {
            if (!coordinateDependency.getExclusions().isEmpty()) {
                result = result.and(coordinateDependency.getCoordinate().getModuleId(),
                        coordinateDependency.getExclusions());
            }
        }
        return result;
    }

    /**
     * Returns the repositories declared in the <code>repositories</code> section of this POM.
     */
    public JkRepoSet getRepos() {
        final List<String> urls = new LinkedList<>();
        if (repositoriesEl() == null) {
            return JkRepoSet.of();
        }
        for (final Element repositoryEl : JkUtilsXml.directChildren(repositoriesEl(), "repository")) {
            urls.add(JkUtilsXml.directChildText(repositoryEl, "url"));
        }
        return JkRepoSet.of(JkUtilsIterable.arrayOf(urls, String.class));
    }

    /**
     * Returns the effective form of this POM. The POM of the same coordinate is fetched from the specified
     * repositories and resolved; if it cannot be found, this POM itself is resolved (merged with its parents,
     * then interpolated).
     *
     * @param repos The repositories to download the POMs from.
     */
    public JkPom toEffectivePom(JkRepoSet repos) {
        JkCoordinate coordinate = getCoordinate();
        Document effectivePom;
        try {
            effectivePom = new PomResolver(repos).effectivePom(coordinate);
        } catch (final IllegalStateException e) {
            JkLog.debug("POM not found for " + coordinate);
            effectivePom = (Document) pomDoc.cloneNode(true);
            new PomResolver(repos).resolve(effectivePom);
        }
        return new JkPom(effectivePom);
    }

    /**
     * Returns a deep copy of the DOM document of this POM.
     */
    public Document toDocument() {
        return (Document) pomDoc.cloneNode(true);
    }

    private JkQualifiedDependencySet dependencies(Element dependenciesEl, Map<String, String> props) {
        List<JkQualifiedDependency> scopedDependencies = new LinkedList<>();
        for (final Element dependencyEl : JkUtilsXml.directChildren(dependenciesEl, "dependency")) {
            scopedDependencies.add(scopedDep(dependencyEl, props));
        }
        return JkQualifiedDependencySet.of(scopedDependencies);
    }

    private JkQualifiedDependency scopedDep(Element mvnDependency, Map<String, String> props) {
        final String groupId = JkUtilsXml.directChildText(mvnDependency, GROUP_ID);
        final String artifactId = JkUtilsXml.directChildText(mvnDependency, ARTIFACT_ID);
        final String version = JkUtilsXml.directChildText(mvnDependency, VERSION);
        JkCoordinate coordinate = JkCoordinate.of(groupId, artifactId, version);
        final String type = JkUtilsXml.directChildText(mvnDependency, "type");
        final String classifier = JkUtilsXml.directChildText(mvnDependency, "classifier");
        if (type != null || classifier != null) {
            coordinate = coordinate.withClassifierAndType(classifier, type);
        }
        JkCoordinateDependency coordinateDependency = JkCoordinateDependency.of(coordinate);
        final Element exclusionsEl = JkUtilsXml.directChild(mvnDependency, "exclusions");
        if (exclusionsEl != null) {
            for (final Element exclusionElement : JkUtilsXml.directChildren(exclusionsEl,
                    "exclusion")) {
                coordinateDependency = coordinateDependency.andExclusions(jkDepExclude(exclusionElement));
            }
        }
        String scope = JkUtilsXml.directChildText(mvnDependency, "scope");
        scope = JkUtilsObject.firstNonNull(scope, COMPILE_SCOPE);
        String realScope = toScope(scope);
        return JkQualifiedDependency.of(realScope, coordinateDependency);
    }

    private JkDependencyExclusion jkDepExclude(Element exclusionEl) {
        final String groupId = JkUtilsXml.directChildText(exclusionEl, GROUP_ID);
        final String artifactId = JkUtilsXml.directChildText(exclusionEl, ARTIFACT_ID);
        return JkDependencyExclusion.of(groupId, artifactId);

    }

    static String toScope(String candidate)  {
        if (candidate == null) {
            return null;
        }
        String normalized = candidate.trim().toLowerCase();
        if (KNOWN_SCOPE.contains(normalized)) {
            return candidate;
        }
        return null;
    }

    private JkCoordinate getCoordinate() {
        JkCoordinate parentCoordinate = getParentCoordinate();
        String groupId = Optional.ofNullable(getGroupId())
                .orElseGet(() -> parentCoordinate.getModuleId().getGroup());
        String artifactId = getArtifactId();
        String versionId = Optional.ofNullable(getVersion())
                .orElseGet(() -> parentCoordinate.getVersion().toString());
        return JkCoordinate.of(groupId, artifactId, versionId);
    }

    private JkCoordinate getParentCoordinate() {
        Element parentEl = JkUtilsXml.directChild(projectEl(), PARENT);
        if (parentEl == null) {
            return null;
        }
        String groupId = JkUtilsXml.directChildText(parentEl, GROUP_ID);
        String artifactId = JkUtilsXml.directChildText(parentEl, ARTIFACT_ID);
        String version = JkUtilsXml.directChildText(parentEl, VERSION);
        return JkCoordinate.of(groupId, artifactId, version);
    }

}
