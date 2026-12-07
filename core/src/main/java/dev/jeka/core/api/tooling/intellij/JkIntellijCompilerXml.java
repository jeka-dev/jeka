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

package dev.jeka.core.api.tooling.intellij;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.marshalling.xml.JkDomDocument;
import dev.jeka.core.api.marshalling.xml.JkDomElement;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Generator of the <code>.idea/compiler.xml</code> file of an IntelliJ project, which holds the annotation
 * processor path and the additional javac options of the modules.
 */
public class JkIntellijCompilerXml {

    /**
     * Returns the path of the generated file.
     */
    public Path getFilePath() {
        return filePath;
    }

    private final Path filePath;

    private List<Path> processorPath = new ArrayList<>();

    private boolean handleProcessors = true;

    private boolean handleOptions = true;

    private boolean useVarPath = true;

    private final Map<String, List<String>> javacOptions = new HashMap<>(); // key represents module name

    private JkIntellijCompilerXml(Path filePath) {
        this.filePath = filePath;
    }

    /**
     * Creates a generator writing the specified file.
     */
    public static JkIntellijCompilerXml of(Path filePath) {
        return new JkIntellijCompilerXml(filePath);
    }

    /**
     * Creates a generator writing the <code>.idea/compiler.xml</code> file of the specified project dir.
     */
    public static JkIntellijCompilerXml ofProjectDir(Path dir) {
        return of(dir.resolve(".idea/compiler.xml"));
    }

    /**
     * Sets the additional javac options of the specified IntelliJ module.
     */
    public JkIntellijCompilerXml putJavacOptions(String moduleName, List<String> options) {
        javacOptions.put(moduleName, options);
        return this;
    }

    /**
     * Sets the annotation processor path, used by IntelliJ instead of the module classpath.
     */
    public JkIntellijCompilerXml setProcessorPath(List<Path> processorPath) {
        this.processorPath = processorPath;
        return this;
    }

    /**
     * Sets whether the annotation processor configuration is written. Default is <code>true</code>.
     */
    public JkIntellijCompilerXml handleProcessors(boolean handleProcessors) {
        this.handleProcessors = handleProcessors;
        return this;
    }

    /**
     * Sets whether the javac options are written. Default is <code>true</code>.
     */
    public JkIntellijCompilerXml handleOptions(boolean handleOptions) {
        this.handleOptions = handleOptions;
        return this;
    }

    /**
     * Sets whether paths located in the JeKa repository cache are written relative to the
     * <code>$JEKA_CACHE_DIR$</code> IntelliJ path variable. Default is <code>true</code>.
     */
    public JkIntellijCompilerXml setUseVarPath(boolean useVarPath) {
        this.useVarPath = useVarPath;
        return this;
    }

    /**
     * Writes the file, replacing the existing one.
     */
    public void updateFile() {
        JkPathFile.of(filePath).deleteIfExist();
        toXml().save(filePath);
    }

    /**
     * Returns <code>true</code> if there is a processor path or some javac options to write.
     */
    public boolean needsUpdate() {
        return !processorPath.isEmpty() || hasJavacOptions();
    }

    private JkDomDocument toXml() {
        var doc = JkDomDocument.of("project");
        doc.root().attr("version", "4");
        if (!this.processorPath.isEmpty() && handleProcessors) {
            var profileEl = doc.root()
                .add("component").attr("name", "CompilerConfiguration")
                    .add("annotationProcessing")
                        .add("profile").attr("default", "true").attr("name", "default").attr("enabled", "true");
            this.fillProcessorEl(profileEl);
        }
        if (this.hasJavacOptions() && handleOptions) {
            fillJavacSettings(doc.root());
        }
        return doc;
    }

    private void fillProcessorEl(JkDomElement profileEl) {
        var processorPathEl = profileEl.add("processorPath").attr("useClasspath", "false");
        // IntelliJ writes the paths of its files with '/' on every OS
        String cachePath = JkLocator.getCacheDir().toString().replace('\\', '/');
        if (cachePath.endsWith("/")) {
            cachePath = cachePath.substring(0, cachePath.length() - 1);
        }
        for (Path entry : processorPath) {
            JkLog.debug("Adding processor %s to compiler processor paths.", entry.getFileName());
            String processorPathEntry = entry.toString().replace('\\', '/');
            if (useVarPath) {
                processorPathEntry = processorPathEntry.replace(cachePath, "$JEKA_CACHE_DIR$");
            }
            processorPathEl.add("entry").attr("name", processorPathEntry);
        }
    }

    private void fillJavacSettings(JkDomElement parent) {
        var optionEl =
                parent.add("component").attr("name", "JavacSettings")
                            .add("option").attr("name", "ADDITIONAL_OPTIONS_OVERRIDE");
        for (Map.Entry<String, List<String>> entry : javacOptions.entrySet()) {
            List<String> moduleOptions = entry.getValue();
            if (!moduleOptions.isEmpty()) {
                var moduleEl = optionEl.add("module").attr("name", entry.getKey());
                moduleEl.attr("name", entry.getKey());
                List<String> quotedOptions = moduleOptions.stream()
                        .map(option -> option.contains(" ") ? "\"" + option + "\"" : option)
                        .toList();
                moduleEl.attr("options", String.join(" ", quotedOptions));
            }
        }
    }

    private boolean hasJavacOptions() {
        return this.javacOptions.entrySet().stream()
                .anyMatch(entry -> !entry.getValue().isEmpty());
    }
}
