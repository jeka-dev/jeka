/*
 * Copyright 2014-2025  the original author or authors.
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
import dev.jeka.core.api.utils.JkUtilsXml;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Computes effective POMs: merges the content of the parent POMs into a POM, then interpolates its
 * properties. Imported BOMs are not handled here (see {@link JkPom#toVersionProvider(JkRepoSet)}).
 * <p>
 * Properties, managed dependencies and repositories of the parents are added only when the child does not
 * declare them already; dependencies of the parents are always added.
 * <p>
 * POM files are fetched from the repositories passed at construction. Effective POMs of released versions are
 * cached, per coordinate, for the life of the JVM: a released POM is the same in every repository. Snapshot POMs
 * are not cached.
 */
class PomResolver {

    private static final String PARENT = "parent";
    private static final String GROUP_ID = "groupId";
    private static final String ARTIFACT_ID = "artifactId";
    private static final String VERSION = "version";
    private static final String PROPERTIES = "properties";
    private static final String DEPENDENCIES = "dependencies";
    private static final String DEPENDENCY = "dependency";
    private static final String DEPENDENCY_MANAGEMENT = "dependencyManagement";
    private static final String REPOSITORIES = "repositories";

    private static final Map<JkCoordinate, Document> RESOLVED_POMS = new ConcurrentHashMap<>();

    private final JkRepoSet repos;

    /**
     * Creates a resolver fetching POM files from the specified repositories.
     */
    public PomResolver(JkRepoSet repoSet) {
        this.repos = repoSet;
    }

    // Returns the cached effective POM of the specified coordinate, fetching and resolving it if needed.
    Document effectivePom(JkCoordinate coordinate) {
        Document resolvedPom = RESOLVED_POMS.get(coordinate);
        if (resolvedPom != null) {
            return resolvedPom;
        }
        Path pomFile = JkCoordinateFileProxy.of(repos, coordinate.withClassifierAndType("", "pom")).get();
        Document document = JkDomDocument.parse(pomFile).getW3cDocument();
        resolve(document);
        if (!coordinate.getVersion().isSnapshot()) {
            RESOLVED_POMS.put(coordinate, document);
        }

        return document;
    }

    // resolve to effective pom
    void resolve(Document pom) {
        mergeParents(pom);
        Map<String, String> properties = getPropertiesFromDom(pom);
        interpolateElement(pom.getDocumentElement(), properties);
    }

    // Merges the content of the parent POMs, from the farthest to the nearest. Interpolation is done afterward,
    // so that properties of the child override those of the parents.
    private void mergeParents(Document pom) {
        Document parentPom = getParentPom(pom);
        if (parentPom != null) {
            mergeParents(parentPom);
            mergeProperties(pom, parentPom);
            mergeDependencies(pom, parentPom);
            mergeDependencyManagement(pom, parentPom);
            mergeRepositories(pom, parentPom);
        }
    }

    // Returns the parent POM as declared, without the content of its own parents.
    private Document getParentPom(Document pom) {
        JkCoordinate parentCoordinate = getParentCoordinate(pom);
        if (parentCoordinate == null) {
            return null;
        }

        // Resolve parent pom
        JkCoordinateFileProxy coordinateFileProxy = JkCoordinateFileProxy.of(repos, parentCoordinate.withType("pom"));
        try {
            return JkDomDocument.parse(coordinateFileProxy.get()).getW3cDocument();
        } catch (IllegalStateException e) {
            try {
                return JkDomDocument.parse(coordinateFileProxy.get()).getW3cDocument();
            } catch (IllegalStateException e2) {
                throw new IllegalStateException("Cannot find parent " + parentCoordinate + " of pom\n"
                        + JkDomDocument.of(pom).toXml(), e);
            }
        }
    }

    private static JkCoordinate getParentCoordinate(Document pom) {
        Element parentEl = JkUtilsXml.directChild(projectEl(pom), PARENT);
        if (parentEl == null) {
            return null;
        }
        String groupId = JkUtilsXml.directChildText(parentEl, GROUP_ID);
        String artifactId = JkUtilsXml.directChildText(parentEl, ARTIFACT_ID);
        String version = JkUtilsXml.directChildText(parentEl, VERSION);
        return JkCoordinate.of(groupId, artifactId, version);
    }

    private static Element projectEl(Document pom) {
        return pom.getDocumentElement();
    }

    private static void mergeProperties(Document pom, Document parentPom) {
        Element root = pom.getDocumentElement();
        Element propertiesEl = JkUtilsXml.directChild(root, PROPERTIES);
        if (propertiesEl == null) {
            propertiesEl = pom.createElement(PROPERTIES);
            root.appendChild(propertiesEl);
        }

        Element parentPropertiesEl = JkUtilsXml.directChild(parentPom.getDocumentElement(), PROPERTIES);
        if (parentPropertiesEl != null) {
            NodeList parentPropertyNodes = parentPropertiesEl.getChildNodes();
            for (int i = 0; i < parentPropertyNodes.getLength(); i++) {
                Node node = parentPropertyNodes.item(i);
                if (node instanceof Element) {
                    Element parentPropertyEl = (Element) node;
                    String tagName = parentPropertyEl.getTagName();

                    // Only add if not already present (child overrides parent)
                    Element existingProperty = JkUtilsXml.directChild(propertiesEl, tagName);
                    if (existingProperty == null) {
                        Element importedProperty = (Element) pom.importNode(parentPropertyEl, true);
                        propertiesEl.appendChild(importedProperty);
                    }
                }
            }
        }
    }

    private void mergeDependencies(Document pom, Document parentPom) {
        Element dependenciesEl = JkUtilsXml.directChild(pom.getDocumentElement(), DEPENDENCIES);
        Element parentDependenciesEl = JkUtilsXml.directChild(parentPom.getDocumentElement(), DEPENDENCIES);

        if (parentDependenciesEl != null) {
            if (dependenciesEl == null) {
                dependenciesEl = pom.createElement(DEPENDENCIES);
                pom.getDocumentElement().appendChild(dependenciesEl);
            }

            NodeList parentDependencyNodes = parentDependenciesEl.getChildNodes();
            for (int i = 0; i < parentDependencyNodes.getLength(); i++) {
                Node node = parentDependencyNodes.item(i);
                if (node instanceof Element) {
                    Element parentDependencyEl = (Element) node;
                    if (DEPENDENCY.equals(parentDependencyEl.getTagName())) {
                        Element importedDependency = (Element) pom.importNode(parentDependencyEl, true);
                        dependenciesEl.appendChild(importedDependency);
                    }
                }
            }
        }
    }

    private static void mergeDependencyManagement(Document pom, Document parentPom) {
        Element dependencyManagementEl = JkUtilsXml.directChild(pom.getDocumentElement(), DEPENDENCY_MANAGEMENT);
        Element parentDependencyManagementEl = JkUtilsXml.directChild(parentPom.getDocumentElement(),
                DEPENDENCY_MANAGEMENT);

        if (parentDependencyManagementEl != null) {
            if (dependencyManagementEl == null) {
                dependencyManagementEl = pom.createElement(DEPENDENCY_MANAGEMENT);
                pom.getDocumentElement().appendChild(dependencyManagementEl);
            }

            Element dependenciesEl = JkUtilsXml.directChild(dependencyManagementEl, DEPENDENCIES);
            if (dependenciesEl == null) {
                dependenciesEl = pom.createElement(DEPENDENCIES);
                dependencyManagementEl.appendChild(dependenciesEl);
            }

            Element parentDependenciesEl = JkUtilsXml.directChild(parentDependencyManagementEl, DEPENDENCIES);
            if (parentDependenciesEl != null) {
                NodeList parentDependencyNodes = parentDependenciesEl.getChildNodes();
                for (int i = 0; i < parentDependencyNodes.getLength(); i++) {
                    Node node = parentDependencyNodes.item(i);
                    if (node instanceof Element) {
                        Element parentDependencyEl = (Element) node;
                        if (DEPENDENCY.equals(parentDependencyEl.getTagName())) {
                            String groupId = JkUtilsXml.directChildText(parentDependencyEl, GROUP_ID);
                            String artifactId = JkUtilsXml.directChildText(parentDependencyEl, ARTIFACT_ID);

                            // Check if dependency management already exists (child overrides parent)
                            if (!dependencyManagementExists(dependenciesEl, groupId, artifactId)) {
                                Element importedDependency = (Element) pom.importNode(parentDependencyEl, true);
                                dependenciesEl.appendChild(importedDependency);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void mergeRepositories(Document pom, Document parentPom) {
        Element repositoriesEl = JkUtilsXml.directChild(pom.getDocumentElement(), REPOSITORIES);
        Element parentRepositoriesEl = JkUtilsXml.directChild(parentPom.getDocumentElement(), REPOSITORIES);

        if (parentRepositoriesEl != null) {
            if (repositoriesEl == null) {
                repositoriesEl = pom.createElement(REPOSITORIES);
                pom.getDocumentElement().appendChild(repositoriesEl);
            }

            NodeList parentRepositoryNodes = parentRepositoriesEl.getChildNodes();
            for (int i = 0; i < parentRepositoryNodes.getLength(); i++) {
                Node node = parentRepositoryNodes.item(i);
                if (node instanceof Element) {
                    Element parentRepositoryEl = (Element) node;
                    if ("repository".equals(parentRepositoryEl.getTagName())) {
                        String id = JkUtilsXml.directChildText(parentRepositoryEl, "id");

                        // Check if repository already exists (child overrides parent)
                        if (!repositoryExists(repositoriesEl, id)) {
                            Element importedRepository = (Element) pom.importNode(parentRepositoryEl, true);
                            repositoriesEl.appendChild(importedRepository);
                        }
                    }
                }
            }
        }
    }

    private static boolean repositoryExists(Element repositoriesEl, String id) {
        NodeList repositoryNodes = repositoriesEl.getChildNodes();
        for (int i = 0; i < repositoryNodes.getLength(); i++) {
            Node node = repositoryNodes.item(i);
            if (node instanceof Element) {
                Element repositoryEl = (Element) node;
                if ("repository".equals(repositoryEl.getTagName())) {
                    String existingId = JkUtilsXml.directChildText(repositoryEl, "id");
                    if (Objects.equals(id, existingId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean dependencyManagementExists(Element dependenciesEl, String groupId, String artifactId) {
        NodeList dependencyNodes = dependenciesEl.getChildNodes();
        for (int i = 0; i < dependencyNodes.getLength(); i++) {
            Node node = dependencyNodes.item(i);
            if (node instanceof Element) {
                Element dependencyEl = (Element) node;
                if (DEPENDENCY.equals(dependencyEl.getTagName())) {
                    String existingGroupId = JkUtilsXml.directChildText(dependencyEl, GROUP_ID);
                    String existingArtifactId = JkUtilsXml.directChildText(dependencyEl, ARTIFACT_ID);
                    if (Objects.equals(groupId, existingGroupId) && Objects.equals(artifactId, existingArtifactId)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }


    private Map<String, String> getPropertiesFromDom(Document document) {
        final Map<String, String> result = new HashMap<>();

        Element rootElement = document.getDocumentElement();
        Element propertiesEl = JkUtilsXml.directChild(rootElement, PROPERTIES);

        if (propertiesEl != null) {
            final NodeList nodeList = propertiesEl.getChildNodes();
            for (int i = 0; i < nodeList.getLength(); i++) {
                final Node node = nodeList.item(i);
                if (node instanceof Element) {
                    final Element element = (Element) node;
                    result.put(element.getTagName(), element.getTextContent());
                }
            }
        }

        // Add built-in Maven properties
        String projectVersion = getVersionFromDom(document);
        if (projectVersion != null) {
            result.put("project.version", projectVersion);
        }

        String groupId = getGroupIdFromDom(document);
        if (groupId != null) {
            result.put("project.groupId", groupId);
        }

        String artifactId = getArtifactIdFromDom(document);
        if (artifactId != null) {
            result.put("project.artifactId", artifactId);
        }
        return result;
    }

    private static void interpolateElement(Element element, Map<String, String> properties) {

        // Interpolate text content
        if (hasOnlyTextContent(element)) {
            String textContent = element.getTextContent();
            if (textContent != null && !textContent.trim().isEmpty()) {
                String interpolatedText = interpolateText(textContent, properties);
                if (!textContent.equals(interpolatedText)) {
                    element.setTextContent(interpolatedText);
                }
            }
        }

        // Interpolate attributes
        if (element.hasAttributes()) {
            for (int i = 0; i < element.getAttributes().getLength(); i++) {
                Node attribute = element.getAttributes().item(i);
                String attributeValue = attribute.getNodeValue();
                if (attributeValue != null) {
                    String interpolatedValue = interpolateText(attributeValue, properties);
                    if (!attributeValue.equals(interpolatedValue)) {
                       attribute.setTextContent(interpolatedValue);
                    }
                }
            }
        }

        // Recursively interpolate child elements
        NodeList childNodes = element.getChildNodes();
        for (int i = 0; i < childNodes.getLength(); i++) {
            Node node = childNodes.item(i);
            if (node instanceof Element) {
                interpolateElement((Element) node, properties);
            }
        }
    }

    private static String interpolateText(String text, Map<String, String> properties) {
        if (text == null || text.isEmpty()) {
            return text;
        }

        String result = text;
        int maxIterations = 10; // Prevent infinite loops
        boolean changed = true;

        for (int iteration = 0; iteration < maxIterations && changed; iteration++) {
            changed = false;
            for (Map.Entry<String, String> entry : properties.entrySet()) {
                String placeholder = "${" + entry.getKey() + "}";
                if (result.contains(placeholder)) {
                    String value = entry.getValue();
                    if (value != null) {
                        result = result.replace(placeholder, value);
                        changed = true;
                    }
                }
            }
        }

        return result;
    }

    private static String getVersionFromDom(Document document) {
        Element rootElement = document.getDocumentElement();
        String version = JkUtilsXml.directChildText(rootElement, VERSION);
        if (version != null) {
            return version;
        }

        // Check parent version
        Element parentEl = JkUtilsXml.directChild(rootElement, PARENT);
        if (parentEl != null) {
            return JkUtilsXml.directChildText(parentEl, VERSION);
        }

        return null;
    }

    private static String getGroupIdFromDom(Document document) {
        Element rootElement = document.getDocumentElement();
        String groupId = JkUtilsXml.directChildText(rootElement, GROUP_ID);
        if (groupId != null) {
            return groupId;
        }

        // Check parent groupId
        Element parentEl = JkUtilsXml.directChild(rootElement, PARENT);
        if (parentEl != null) {
            return JkUtilsXml.directChildText(parentEl, GROUP_ID);
        }

        return null;
    }

    private static String getArtifactIdFromDom(Document document) {
        Element rootElement = document.getDocumentElement();
        return JkUtilsXml.directChildText(rootElement, ARTIFACT_ID);
    }

    private static boolean hasChildElements(Element element) {
        NodeList childNodes = element.getChildNodes();
        for (int i = 0; i < childNodes.getLength(); i++) {
            Node node = childNodes.item(i);
            if (node instanceof Element) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasOnlyTextContent(Element element) {
        NodeList childNodes = element.getChildNodes();
        for (int i = 0; i < childNodes.getLength(); i++) {
            Node node = childNodes.item(i);
            if (node instanceof Element) {
                return false; // Found a child element
            }
        }
        return hasTextContent(element);
    }

    private static boolean hasTextContent(Element element) {
        String textContent = element.getTextContent();
        return textContent != null && !textContent.trim().isEmpty();
    }




}
