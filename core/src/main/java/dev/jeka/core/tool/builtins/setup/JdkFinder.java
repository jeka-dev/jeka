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

import dev.jeka.core.api.system.JkLog;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds the JDKs installed on the machine: usual install locations of each OS, tool folders (SDKMAN, asdf, mise,
 * jabba, IntelliJ's <i>~/.jdks</i>), <code>JAVA_HOME</code> and IntelliJ's JDK table.
 */
class JdkFinder {

    enum Os { MAC, LINUX, WINDOWS }

    /**
     * A JDK found on the machine.
     *
     * @param home The real path of the JDK home.
     */
    record Jdk(Path home, int major, String version, String vendor) {

        String description() {
            return vendor.isEmpty() ? version : vendor + " " + version;
        }
    }

    private static final Pattern VERSION_OUTPUT = Pattern.compile("version \"([^\"]+)\"");

    private final Os os;

    private final Path userHome;

    private final Map<String, String> env;

    private final Path excludedDir;

    private final Path systemRoot;

    /**
     * @param excludedDir JDKs under this directory are not returned (JeKa's own JDK cache). May be <code>null</code>.
     * @param systemRoot The root of the system folders of macOS and Linux (<code>/</code>, another folder in tests).
     */
    JdkFinder(Os os, Path userHome, Map<String, String> env, Path excludedDir, Path systemRoot) {
        this.os = os;
        this.userHome = userHome;
        this.env = env;
        this.excludedDir = excludedDir == null ? null : realPath(excludedDir);
        this.systemRoot = systemRoot;
    }

    static Os currentOs() {
        String name = System.getProperty("os.name", "").toLowerCase();
        if (name.contains("win")) {
            return Os.WINDOWS;
        }
        return name.contains("mac") || name.contains("darwin") ? Os.MAC : Os.LINUX;
    }

    /**
     * Returns the JDKs found in the usual locations and in the specified extra folders, each listed once, in the
     * order they were found.
     */
    List<Jdk> find(List<Path> extraDirs) {
        Map<Path, Jdk> result = new LinkedHashMap<>();
        List<Path> candidates = new ArrayList<>();
        for (Path dir : extraDirs) {
            candidates.add(dir);
            candidates.addAll(children(dir));
        }
        for (Path container : containerDirs()) {
            candidates.addAll(children(container));
        }
        String javaHome = env.get("JAVA_HOME");
        if (javaHome != null && !javaHome.isBlank()) {
            candidates.add(Paths.get(javaHome));
        }
        candidates.addAll(intellijJdkHomes());
        for (Path candidate : candidates) {
            inspect(candidate).ifPresent(jdk -> {
                if (excludedDir == null || !jdk.home.startsWith(excludedDir)) {
                    result.putIfAbsent(jdk.home, jdk);
                }
            });
        }
        return new ArrayList<>(result.values());
    }

    // Folders whose sub-folders are JDKs
    List<Path> containerDirs() {
        List<Path> result = new ArrayList<>();
        switch (os) {
            case MAC -> {
                result.add(systemRoot.resolve("Library/Java/JavaVirtualMachines"));
                result.add(userHome.resolve("Library/Java/JavaVirtualMachines"));
            }
            case LINUX -> {
                result.add(systemRoot.resolve("usr/lib/jvm"));
                result.add(systemRoot.resolve("usr/java"));
                result.add(systemRoot.resolve("opt"));
            }
            case WINDOWS -> {
                // Vendor folders: Java, Eclipse Adoptium, Zulu, Microsoft, Amazon Corretto...
                Path programFiles = Paths.get(env.getOrDefault("ProgramFiles", "C:\\Program Files"));
                result.addAll(children(programFiles));
            }
        }
        result.add(envDir("SDKMAN_DIR", ".sdkman").resolve("candidates/java"));
        result.add(envDir("ASDF_DATA_DIR", ".asdf").resolve("installs/java"));
        Path miseData;
        if (env.containsKey("MISE_DATA_DIR")) {
            miseData = Paths.get(env.get("MISE_DATA_DIR"));
        } else {
            miseData = (os == Os.WINDOWS ? localAppData() : xdgDataHome()).resolve("mise");
        }
        result.add(miseData.resolve("installs/java"));
        result.add(envDir("JABBA_HOME", ".jabba").resolve("jdk"));
        result.add(userHome.resolve(".jdks"));
        return result;
    }

    /**
     * Returns the JDK whose home is the specified folder, or, on macOS, its <i>Contents/Home</i> sub-folder.
     * A folder without <i>bin/java</i> and <i>bin/javac</i> (a JRE) is not a JDK.
     */
    Optional<Jdk> inspect(Path dir) {
        if (!Files.isDirectory(dir)) {
            return Optional.empty();
        }
        Path home = dir;
        Path macHome = dir.resolve("Contents/Home");
        if (!isJdkHome(home) && Files.isDirectory(macHome)) {
            home = macHome;
        }
        if (!isJdkHome(home)) {
            return Optional.empty();
        }
        Path realHome = realPath(home);
        Properties release = readRelease(realHome);
        String version = unquote(release.getProperty("JAVA_VERSION"));
        String vendor = vendorName(unquote(release.getProperty("IMPLEMENTOR")));
        if (version.isEmpty()) {
            version = versionFromJavaCommand(realHome);
        }
        int major = majorVersion(version);
        if (major <= 0) {
            JkLog.verbose("Version of the JDK %s not found: skipped.", realHome);
            return Optional.empty();
        }
        return Optional.of(new Jdk(realHome, major, version, vendor));
    }

    /**
     * Returns the JDK homes listed in IntelliJ's JDK table, of the most recent version of IntelliJ Ultimate and
     * IntelliJ Community found.
     */
    List<Path> intellijJdkHomes() {
        Path jetbrainsDir = switch (os) {
            case MAC -> userHome.resolve("Library/Application Support/JetBrains");
            case WINDOWS -> appData().resolve("JetBrains");
            case LINUX -> xdgConfigHome().resolve("JetBrains");
        };
        List<Path> result = new ArrayList<>();
        for (String product : List.of("IntelliJIdea", "IdeaIC")) {
            children(jetbrainsDir).stream()
                    .filter(dir -> dir.getFileName().toString().matches(product + "\\d.*"))
                    .max(Comparator.comparing(dir -> dir.getFileName().toString().substring(product.length()),
                            JdkFinder::compareVersions))
                    .map(dir -> dir.resolve("options/jdk.table.xml"))
                    .filter(Files::isRegularFile)
                    .ifPresent(file -> result.addAll(readJdkTable(file, userHome)));
        }
        return result;
    }

    /**
     * Returns the home paths of the Java SDKs of an IntelliJ <i>jdk.table.xml</i> file.
     */
    static List<Path> readJdkTable(Path file, Path userHome) {
        List<Path> result = new ArrayList<>();
        try (InputStream is = Files.newInputStream(file)) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            Document document = factory.newDocumentBuilder().parse(is);
            NodeList jdks = document.getElementsByTagName("jdk");
            for (int i = 0; i < jdks.getLength(); i++) {
                Element jdk = (Element) jdks.item(i);
                String path = javaSdkHome(jdk, userHome);
                if (path != null) {
                    result.add(Paths.get(path));
                }
            }
        } catch (Exception e) {
            JkLog.warn("Could not read IntelliJ JDK table %s: %s", file, e.getMessage());
        }
        return result;
    }

    // The home of a Java SDK entry, or null if the entry is not a Java SDK or uses IntelliJ macros we can't resolve
    private static String javaSdkHome(Element jdk, Path userHome) {
        String type = childValue(jdk, "type");
        String homePath = childValue(jdk, "homePath");
        if (!"JavaSDK".equals(type) || homePath == null || homePath.isBlank()) {
            return null;
        }
        String path = homePath.replace("$USER_HOME$", userHome.toString());
        return path.contains("$") ? null : path;
    }

    // Major version from a version such as 1.8.0_392, 17.0.13, 21-ea or 25
    static int majorVersion(String version) {
        Matcher matcher = Pattern.compile("^(\\d+)(?:\\.(\\d+))?").matcher(version == null ? "" : version.trim());
        if (!matcher.find()) {
            return -1;
        }
        int first = Integer.parseInt(matcher.group(1));
        if (first == 1 && matcher.group(2) != null) {
            return Integer.parseInt(matcher.group(2));
        }
        return first;
    }

    // Compares the numbers of two versions, one by one
    static int compareVersions(String v1, String v2) {
        String[] parts1 = v1.split("\\D+");
        String[] parts2 = v2.split("\\D+");
        for (int i = 0; i < Math.max(parts1.length, parts2.length); i++) {
            long n1 = i < parts1.length && !parts1[i].isEmpty() ? Long.parseLong(parts1[i]) : 0;
            long n2 = i < parts2.length && !parts2[i].isEmpty() ? Long.parseLong(parts2[i]) : 0;
            if (n1 != n2) {
                return Long.compare(n1, n2);
            }
        }
        return 0;
    }

    static String vendorName(String implementor) {
        String lower = implementor.toLowerCase();
        if (lower.contains("adoptium")) return "Temurin";
        if (lower.contains("azul")) return "Zulu";
        if (lower.contains("amazon")) return "Corretto";
        if (lower.contains("bellsoft")) return "Liberica";
        if (lower.contains("graalvm")) return "GraalVM";
        if (lower.contains("jetbrains")) return "JBR";
        if (lower.contains("sap")) return "SapMachine";
        if (lower.contains("microsoft")) return "Microsoft";
        if (lower.contains("oracle")) return "Oracle";
        return implementor;
    }

    private boolean isJdkHome(Path dir) {
        String ext = os == Os.WINDOWS ? ".exe" : "";
        Path bin = dir.resolve("bin");
        return Files.isRegularFile(bin.resolve("java" + ext)) && Files.isRegularFile(bin.resolve("javac" + ext));
    }

    private static Properties readRelease(Path home) {
        Properties properties = new Properties();
        Path file = home.resolve("release");
        if (Files.isRegularFile(file)) {
            try (InputStream is = Files.newInputStream(file)) {
                properties.load(is);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return properties;
    }

    private String versionFromJavaCommand(Path home) {
        Path java = home.resolve("bin").resolve(os == Os.WINDOWS ? "java.exe" : "java");
        try {
            Process process = new ProcessBuilder(java.toString(), "-version").redirectErrorStream(true).start();
            byte[] output = process.getInputStream().readAllBytes();
            if (!process.waitFor(20, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return "";
            }
            Matcher matcher = VERSION_OUTPUT.matcher(new String(output, StandardCharsets.UTF_8));
            return matcher.find() ? matcher.group(1) : "";
        } catch (IOException e) {
            JkLog.verbose("Could not run %s: %s", java, e.getMessage());
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
    }

    private static String unquote(String value) {
        if (value == null) {
            return "";
        }
        String result = value.trim();
        if (result.length() >= 2 && result.startsWith("\"") && result.endsWith("\"")) {
            result = result.substring(1, result.length() - 1);
        }
        return result;
    }

    private static String childValue(Element parent, String tag) {
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i) instanceof Element element && tag.equals(element.getTagName())) {
                return element.getAttribute("value");
            }
        }
        return null;
    }

    private static List<Path> children(Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(Files::isDirectory).sorted().toList();
        } catch (IOException | SecurityException e) {
            JkLog.verbose("Could not list %s: %s", dir, e.getMessage());
            return List.of();
        }
    }

    private static Path realPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }

    private Path envDir(String envVar, String defaultDirInHome) {
        String value = env.get(envVar);
        return value != null && !value.isBlank() ? Paths.get(value) : userHome.resolve(defaultDirInHome);
    }

    private Path xdgDataHome() {
        String value = env.get("XDG_DATA_HOME");
        return value != null && !value.isBlank() ? Paths.get(value) : userHome.resolve(".local/share");
    }

    private Path xdgConfigHome() {
        String value = env.get("XDG_CONFIG_HOME");
        return value != null && !value.isBlank() ? Paths.get(value) : userHome.resolve(".config");
    }

    private Path appData() {
        String value = env.get("APPDATA");
        return value != null && !value.isBlank() ? Paths.get(value) : userHome.resolve("AppData/Roaming");
    }

    private Path localAppData() {
        String value = env.get("LOCALAPPDATA");
        return value != null && !value.isBlank() ? Paths.get(value) : userHome.resolve("AppData/Local");
    }

}
