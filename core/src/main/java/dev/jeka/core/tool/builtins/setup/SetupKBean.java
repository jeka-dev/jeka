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

package dev.jeka.core.tool.builtins.setup;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.scaffold.JkScaffold;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.system.JkPrompt;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.utils.JkUtilsSystem;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.tool.KBean;

import java.awt.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

@JkDoc("Global configuration of JeKa: edits global.properties, imports the installed JDKs and the Maven " +
        "settings, adds command shorthands, and updates the jeka scripts of a project.")
@JkDocUrl("https://jeka-dev.github.io/jeka/reference/kbeans-setup/")
public class SetupKBean extends KBean {

    private static final PropFile GLOBAL_PROP_FILE = new PropFile(JkLocator.getGlobalPropertiesFile());

    @JkDoc("Argument for the 'addShorthand' method, formatted as '[shorthand-name]=[shorthand content]'.")
    public String content;

    @JkDoc("For 'importJdks': an extra folder to explore, one level deep. When absent, JeKa asks for one in an " +
            "interactive terminal.")
    public String dir;

    @JkDoc("For the import methods: the items to import without asking, as 'all', 'none', or numbers of the " +
            "list such as '1,2b'.")
    public String select;

    @JkDoc("For the import methods: imports everything without asking, as 'select=all'.")
    public boolean all;

    @JkDoc("For 'importMavenSettings': the settings.xml file to read. Default: ~/.m2/settings.xml, and the " +
            "global settings of the Maven installation when found. When set, only this file is read.")
    public String file;

    @JkDoc("Opens a file explorer window in the JeKa user home directory.")
    public void openHomeDir() throws IOException {
        Desktop.getDesktop().open(JkLocator.getJekaUserHomeDir().toFile());
    }

    @JkDoc("Edits the global.properties file.")
    public void editGlobalProps() throws IOException {
        JkPathFile.of(GLOBAL_PROP_FILE.path).createIfNotExist();
        if (!GraphicsEnvironment.isHeadless()) {
            if (JkUtilsSystem.IS_WINDOWS) {
                JkProcess.of("notepad", GLOBAL_PROP_FILE.path.toString()).exec();
            } else {
                Desktop.getDesktop().edit(GLOBAL_PROP_FILE.path.toFile());
            }
        } else if (!JkUtilsSystem.IS_WINDOWS) {
            JkProcess.of("nano", GLOBAL_PROP_FILE.path.toString())
                    .setInheritIO(true)
                    .exec();
        }
    }

    @JkDoc("Adds a shorthand to the global properties file.\n" +
            "Provide it as 'content=[shorthand-name]=[shorthand content]'.\n" +
            "E.g. `jeka setup: addShorthand content=\"build=project: pack sonarqube: run\"`.")
    public void addShorthand() {
        if (JkUtilsString.isBlank(content) || !content.contains("=")) {
            JkLog.info("You must specify the shorthand using 'content=[shorthand-name]=[shorthand content].");
        } else {
            String name = JkUtilsString.substringBeforeFirst(content, "=").trim();
            String value = JkUtilsString.substringAfterFirst(content, "=").trim();
            String propName = "jeka.cmd." + name;
            GLOBAL_PROP_FILE.insertProp(propName, value);
        }
    }

    @JkDoc("Finds the JDKs installed on the machine (usual locations, SDKMAN, asdf, mise, jabba, ~/.jdks, " +
            "JAVA_HOME, IntelliJ's JDK table) and declares the chosen ones in global.properties, as " +
            "'jeka.jdk.<version>=<path>'.\n" +
            "Without interactive terminal, it lists them and writes nothing unless 'select' or 'all' is given.")
    public void importJdks() {
        Function<String, String> prompt = JkUtilsSystem.CONSOLE == null ? null : JkPrompt::ask;
        List<Path> extraDirs = new ArrayList<>();
        String extraDir = dir;
        if (JkUtilsString.isBlank(extraDir) && prompt != null && selection() == null) {
            extraDir = prompt.apply("Add a folder to explore? (empty to skip): ");
        }
        if (!JkUtilsString.isBlank(extraDir)) {
            Path path = Paths.get(extraDir.trim());
            if (!Files.isDirectory(path)) {
                JkLog.warn("Folder %s not found: ignored.", path);
            } else {
                extraDirs.add(path);
            }
        }
        JdkFinder finder = new JdkFinder(JdkFinder.currentOs(), Paths.get(System.getProperty("user.home")),
                System.getenv(), JkLocator.getCacheDir().resolve("jdks"), Paths.get("/"));
        JdkImport.run(finder, GLOBAL_PROP_FILE.path, extraDirs, selection(), prompt);
    }

    @JkDoc("Imports the repositories and mirrors of Maven's settings.xml into global.properties, as named " +
            "repositories ('jeka.repos.<name>'), and sets 'jeka.repos.download'.\n" +
            "Credentials are never written: they are replaced by references to environment variables, " +
            "whose definitions JeKa prints (and copies to the clipboard on request).\n" +
            "Without interactive terminal, it lists them and writes nothing unless 'select' or 'all' is given.")
    public void importMavenSettings() throws Exception {
        List<Path> files = new ArrayList<>();
        if (!JkUtilsString.isBlank(file)) {
            files.add(Paths.get(file.trim()));
        } else {
            files.add(Paths.get(System.getProperty("user.home"), ".m2", "settings.xml"));
            mavenHome().map(home -> home.resolve("conf/settings.xml")).ifPresent(files::add);
        }
        List<Path> existing = files.stream().filter(Files::isRegularFile).toList();
        if (existing.isEmpty()) {
            JkLog.info("No Maven settings found at %s.", files.get(0));
            return;
        }
        Function<String, String> prompt = JkUtilsSystem.CONSOLE == null ? null : JkPrompt::ask;
        MavenSettingsImport.run(MavenSettings.read(existing), existing, GLOBAL_PROP_FILE.path, selection(), prompt,
                Clipboard::copy, JkUtilsSystem.IS_WINDOWS);
    }

    // From MAVEN_HOME, M2_HOME, or the 'mvn' found in PATH
    private static Optional<Path> mavenHome() {
        for (String envVar : List.of("MAVEN_HOME", "M2_HOME")) {
            String value = System.getenv(envVar);
            if (!JkUtilsString.isBlank(value)) {
                return Optional.of(Paths.get(value));
            }
        }
        String path = System.getenv("PATH");
        if (path == null) {
            return Optional.empty();
        }
        for (String dir : path.split(java.io.File.pathSeparator)) {
            if (dir.isBlank()) {
                continue;
            }
            Path mvn = Paths.get(dir).resolve(JkUtilsSystem.IS_WINDOWS ? "mvn.cmd" : "mvn");
            if (Files.isRegularFile(mvn)) {
                try {
                    Path home = mvn.toRealPath().getParent().getParent();
                    if (Files.isDirectory(home.resolve("conf"))) {
                        return Optional.of(home);
                    }
                } catch (IOException e) {
                    // not this one
                }
            }
        }
        return Optional.empty();
    }

    private String selection() {
        return all ? "all" : JkUtilsString.isBlank(select) ? null : select;
    }

    @JkDoc("Creates or updates jeka.ps1 and jeka bash scripts in the current directory.\n" +
            "The scripts need 'jeka.version' in jeka.properties to download and run JeKa: this method doesn't " +
            "write it.")
    public void updateLocalScripts() {
        JkScaffold.createShellScripts(getBaseDir());
    }

}
