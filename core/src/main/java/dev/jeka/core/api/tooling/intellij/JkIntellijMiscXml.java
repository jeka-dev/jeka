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

package dev.jeka.core.api.tooling.intellij;

import dev.jeka.core.api.java.JkJavaVersion;
import dev.jeka.core.api.marshalling.xml.JkDomDocument;
import dev.jeka.core.api.marshalling.xml.JkDomElement;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads and updates the <code>.idea/misc.xml</code> file of an IntelliJ IDEA project, which holds the project
 * JDK and language level.
 */
public class JkIntellijMiscXml {

    private final Path miscXmlPath;

    private static final String PROJECT_ROOT_MANAGER= "ProjectRootManager";

    private JkIntellijMiscXml(Path miscXmlPath) {
        this.miscXmlPath = miscXmlPath;
    }

    /**
     * Creates an instance for the <code>.idea/misc.xml</code> file of the specified project dir. The file may not
     * exist.
     */
    public static JkIntellijMiscXml ofBaseDir(Path baseDir) {
        return new JkIntellijMiscXml(baseDir.resolve(".idea").resolve("misc.xml"));
    }

    /**
     * Looks for an <code>.idea/misc.xml</code> file in the specified dir, then in its ancestors.
     * Returns <code>null</code> if none is found, or if the search reaches a dir containing a
     * <code>workspace.xml</code> file before.
     */
    public static JkIntellijMiscXml find(Path baseDir) {
        JkIntellijMiscXml candidate = JkIntellijMiscXml.ofBaseDir(baseDir);
        if (Files.exists(candidate.miscXmlPath)) {
            return candidate;
        }
        if (Files.exists(baseDir.resolve("workspace.xml"))) {
            JkLog.warn("No misc.xml found at " + baseDir);
            return null;
        }
        if (baseDir.getParent() == null) {
            return null;
        }
        return find(baseDir.getParent());
    }

    /**
     * Returns <code>true</code> if the <code>misc.xml</code> file exists.
     */
    public boolean exists() {
        return Files.exists(miscXmlPath);
    }

    /**
     * Sets the project JDK and language level in the <code>misc.xml</code> file, and saves it.
     * Updates the <code>ProjectRootManager</code> component, if present.
     *
     * @param jdkName The JDK name, as known by IntelliJ.
     * @param languageLevel The language level, e.g. "JDK_21".
     */
    public void setJdk(String jdkName, String languageLevel) {
        JkDomDocument xmlDoc = JkDomDocument.parse(miscXmlPath);
        xmlDoc.root().children("component").stream()
                .filter(el -> PROJECT_ROOT_MANAGER.equals(el.attr("name")))
                .findFirst()
                .ifPresent(el -> {
                    el.attr("default", "true");
                    el.attr("languageLevel", languageLevel);
                    el.attr("project-jdk-name", jdkName);
                    el.attr("project-jdk-type", "JavaSDK");
                });
        xmlDoc.save(miscXmlPath);
    }

    /**
     * Guesses the Java version of the project, from the project JDK name or, failing that, from the language
     * level. Returns <code>null</code> if the file cannot be parsed or the version cannot be guessed.
     */
    public JkJavaVersion guessProjectJavaVersion() {
        JkDomDocument xmlDoc;
        try {
            xmlDoc = JkDomDocument.parse(miscXmlPath);
        } catch (RuntimeException e) {
            return null;
        }

        JkDomElement el = xmlDoc.root().xPath("/project/component[@name='ProjectRootManager']").stream()
                .findFirst().orElse(null);

        if (el == null) {
            return null;
        }
        String projectJdkName = el.attr("project-jdk-name");
        String languageLevel = el.attr("languageLevel");

        JkJavaVersion result = Utils.guessFromJProjectJdkName(projectJdkName);
        if (result == null) {
            result = guessFromJLevelLanguage(languageLevel);
        }
        return result;
    }

    /**
     * Returns the path of the <code>misc.xml</code> file.
     */
    public Path getPath() {
        return miscXmlPath;
    }

    private static JkJavaVersion guessFromJLevelLanguage(String languageLevel) {
        if (languageLevel == null) {
            return null;
        }
        String digits = StringUtils.substringAfterLast("JDK_", languageLevel);
        if ("1.8".equals(digits)) {
            return JkJavaVersion.V8;
        }
        try {
            int value = Integer.parseInt(digits);
            if (value > 8 ) {
                return JkJavaVersion.of(digits);
            }
            return null;
        } catch (NumberFormatException e) {
            return null;
        }
    }



}
