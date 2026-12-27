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

package dev.jeka.core.internal.tooling.intellij;

import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.internal.marshalling.xml.DomElement;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;
import org.w3c.dom.Element;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Reads and updates the <code>.idea/modules.xml</code> file of an IntelliJ project, which lists the modules
 * (.iml files) of the project.
 */
public class IntellijModulesXml {

    private static final String COMPONENT = "component";
    private static final String PROJECT_DIR_PREFIX = "$PROJECT_DIR$/";
    private static final String MODULES = "modules";
    private static final String MODULE = "module";
    private static final String FILEPATH = "filepath";

    private static final String MODULES_XML_PATH = ".idea/modules.xml";

    private final Path projectBaseDir;

    private final Path modulesXmlFile;

    private IntellijModulesXml(Path projectBaseDir) {
        this.projectBaseDir = projectBaseDir.toAbsolutePath().normalize();
        this.modulesXmlFile = projectBaseDir.resolve(MODULES_XML_PATH);
    }

    /**
     * Creates an instance for the <code>.idea/modules.xml</code> file of the specified project dir.
     */
    public static IntellijModulesXml of(Path baseDir) {
        return new IntellijModulesXml(baseDir);
    }

    /**
     * Creates an empty <code>modules.xml</code> file if it does not exist or cannot be parsed.
     */
    public IntellijModulesXml createIfAbsentOrInvalid() {
        if (!Files.exists(modulesXmlFile)) {
            JkLog.verbose("Re-creating modules.xml file at " + modulesXmlFile);
            createEmpty();
        } else {
            try {
                DomDocument.parse(modulesXmlFile);
            } catch (RuntimeException e) {
                JkLog.warn("%s not readable. Recreate it from scratch.", modulesXmlFile);
                createEmpty();
            }
        }
        return this;
    }

    public static IntellijModulesXml find(Path moduleBaseDir) {
        // Normalized: otherwise the parents of 'a/../b' would go back through 'a'
        moduleBaseDir = moduleBaseDir.toAbsolutePath().normalize();
        if (Files.exists(moduleBaseDir.resolve(MODULES_XML_PATH))) {
            return of(moduleBaseDir);
        }
        if (Files.exists(moduleBaseDir.resolve(".idea/workspace.xml"))) {
            JkLog.warn("No modules.xml file in filesystem hierarchy.");
            return null;
        }
        if (moduleBaseDir.getRoot().equals(moduleBaseDir.getParent())) {
            JkLog.warn("No modules.xml file in filesystem hierarchy starting from  " + moduleBaseDir);
            return null;
        }
        return find(moduleBaseDir.getParent());
    }

    /**
     * Adds the specified .iml file to the modules, if it is not already listed. An entry written with '\\' by a former
     * version of JeKa on Windows is replaced.
     *
     * @param imlFile The .iml file, absolute or relative to the project dir.
     */
    public void addImlIfNeeded(Path imlFile) {
        String filePath = PROJECT_DIR_PREFIX + relativePath(imlFile);
        List<String> sameFile = getModules().stream()
                .map(module -> module.filePath)
                .filter(path -> filePath.equals(withSlashes(path)))
                .toList();
        if (sameFile.equals(List.of(filePath))) {
            return;
        }
        Path moduleXmlPath = projectBaseDir.resolve(MODULES_XML_PATH);
        PathUtils.createFileSafely(moduleXmlPath);
        DomDocument doc = DomDocument.parse(moduleXmlPath);
        removeEntries(doc, filePath);
        Element element = doc.getW3cDocument().createElement(MODULE);
        element.setAttribute(FILEPATH, filePath);
        element.setAttribute("fileurl", "file://" + filePath);
        doc.root().get(COMPONENT).get(MODULES).getW3cElement().appendChild(element);
        doc.save(moduleXmlPath);
    }

    /**
     * Removes the specified .iml file from the modules, if it is listed.
     *
     * @param imlFile The .iml file, absolute or relative to the project dir.
     */
    public void removeIfNeeded(Path imlFile) {
        String filePath = PROJECT_DIR_PREFIX + relativePath(imlFile);
        boolean present = getModules().stream()
                .anyMatch(module -> filePath.equals(withSlashes(module.filePath)));
        if (present) {
            Path moduleXmlPath = projectBaseDir.resolve(MODULES_XML_PATH);
            DomDocument doc = DomDocument.parse(moduleXmlPath);
            removeEntries(doc, filePath);
            PathUtils.deleteQuietly(moduleXmlPath, true);
            doc.save(moduleXmlPath);
        }
    }

    private static void removeEntries(DomDocument doc, String filePath) {
        doc.root().get(COMPONENT).get(MODULES).children(MODULE).stream()
                .filter(child -> filePath.equals(withSlashes(child.attr(FILEPATH))))
                .forEach(DomElement::remove);
    }

    private String relativePath(Path imlFile) {
        Path relative = imlFile.isAbsolute() ? projectBaseDir.relativize(imlFile) : imlFile;
        return withSlashes(relative.toString());
    }

    // IntelliJ writes the paths of its files with '/' on every OS
    private static String withSlashes(String path) {
        return path.replace('\\', '/');
    }

    public String findModuleName(Path modulePath) {
        return getModules().stream()
                .filter(module -> modulePath.toAbsolutePath().normalize().equals(module.getModulePath()))
                .map(Module::getModuleName)
                .findFirst().orElse(null);
    }

    private void createEmpty() {
        DomDocument domDocument = DomDocument.of("project");
        domDocument.root().make().attr("version", "4")
                .get(COMPONENT).make().attr("name", "ProjectModuleManager")
                    .get(MODULES).make();
        PathUtils.createDirectories(modulesXmlFile.getParent());
        domDocument.save(modulesXmlFile);
    }

    private class Module {

        private final String filePath;

        private Module(String filePath) {
            this.filePath = filePath;
        }

        Path getModulePath() {
            String resolvedImlPath = withSlashes(filePath).replace("$PROJECT_DIR$", projectBaseDir.toString());
            Path imlPath = Paths.get(resolvedImlPath);
            Path candidate = imlPath.getParent();
            if (".idea".equals(candidate.getFileName().toString())) {
                candidate = candidate.getParent();
            }
            return candidate;
        }

        String getModuleName() {
            return StringUtils.substringBeforeLast(Paths.get(withSlashes(filePath)).getFileName().toString(), ".iml");
        }
    }

    private List<Module> getModules() {
        return filePaths(projectBaseDir).stream()
                .map(Module::new)
                .collect(Collectors.toList());
    }

    private static List<String> filePaths(Path projectBaseDir) {
        Path modulesXmlPath = projectBaseDir.resolve(MODULES_XML_PATH);
        if (!Files.exists(modulesXmlPath)) {
            JkLog.warn("Modules xml file does not exist: " + modulesXmlPath);
            return Collections.emptyList();
        }
        DomDocument doc;
        try {
            doc = DomDocument.parse(modulesXmlPath);
        }  catch (RuntimeException e) {
            JkLog.warn("Modules xml file is not valid, return empty.");
            return Collections.emptyList();
        }

        return doc.root().get(COMPONENT).get(MODULES).children(MODULE).stream()
                .map(el -> el.attr(FILEPATH))
                .collect(Collectors.toList());
    }

    /**
     * Updates the modification time of the <code>modules.xml</code> file, so that IntelliJ reloads it.
     */
    public void touch() {
        PathUtils.touch(modulesXmlFile);
    }

}
