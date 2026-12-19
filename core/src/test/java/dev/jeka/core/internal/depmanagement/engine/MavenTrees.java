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

import dev.jeka.core.api.depmanagement.JkQualifiedDependencySet;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.depmanagement.resolution.JkResolveResult;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Dependency trees recorded with <code>mvn dependency:tree</code>, used by {@link MavenTreeComparisonIT} to check
 * that the native engine resolves as Maven does.
 * <p>
 * Each file of <code>maven-trees/</code> holds one tree, in the format <code>group:artifact:version:scope</code>
 * with Maven's indentation. Its top-level entries are the dependencies to resolve.
 * <p>
 * A tree that depends on the platform, through POM profiles activated by the OS, is recorded once per platform:
 * <code>name@linux-x86_64.txt</code>, <code>name@windows-x86_64.txt</code>... A set without a tree for the current
 * platform is skipped.
 * <p>
 * The <code>main</code> method records trees with the Maven found on the PATH. Run it from the <code>core</code>
 * directory, with the test classpath:
 * <ul>
 *     <li>no argument: records again every tree of all platforms or of the current one, from its top-level
 *     entries;</li>
 *     <li><code>name group:artifact:version...</code>: records a new tree, <code>maven-trees/name.txt</code>.
 *     Use <code>name@platform</code>, the current platform, for a tree depending on the platform.</li>
 * </ul>
 */
final class MavenTrees {

    static final Path SOURCE_DIR = Paths.get("src/test/java/dev/jeka/core/internal/depmanagement/engine/maven-trees");

    private static final String HEADER_PREFIX = "#";

    private static final String PLATFORM_SEPARATOR = "@";

    private MavenTrees() {
    }

    /**
     * A dependency set to compare, with the tree recorded for the current platform, or <code>null</code> if there
     * is none.
     */
    record TreeCase(String name, Path file) {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            for (Path file : list(SOURCE_DIR)) {
                String platform = platformOf(file);
                if (platform == null || platform.equals(currentPlatform())) {
                    recordTree(file, directDependencies(read(file)));
                } else {
                    System.out.println("Skipped " + file + ": it must be recorded on " + platform);
                }
            }
        } else {
            String fileName = args[0];
            if (fileName.contains(PLATFORM_SEPARATOR)
                    && !fileName.endsWith(PLATFORM_SEPARATOR + currentPlatform())) {
                throw new IllegalArgumentException(fileName + " cannot be recorded on " + currentPlatform());
            }
            recordTree(SOURCE_DIR.resolve(fileName + ".txt"), List.of(args).subList(1, args.length));
        }
    }

    static List<Path> list(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(file -> file.toString().endsWith(".txt")).sorted().toList();
        }
    }

    /**
     * Returns one case per dependency set, with the tree of the current platform: its platform-specific tree if
     * any, otherwise its tree for all platforms.
     */
    static List<TreeCase> casesForCurrentPlatform(Path dir) throws IOException {
        Map<String, Path> generic = new TreeMap<>();
        Map<String, Path> forCurrentPlatform = new TreeMap<>();
        Set<String> names = new TreeSet<>();
        for (Path file : list(dir)) {
            String baseName = file.getFileName().toString().replaceFirst("\\.txt$", "");
            String name = baseName.split(PLATFORM_SEPARATOR)[0];
            names.add(name);
            String platform = platformOf(file);
            if (platform == null) {
                generic.put(name, file);
            } else if (platform.equals(currentPlatform())) {
                forCurrentPlatform.put(name, file);
            }
        }
        return names.stream()
                .map(name -> new TreeCase(name, forCurrentPlatform.getOrDefault(name, generic.get(name))))
                .toList();
    }

    /**
     * Returns the platform of a platform-specific tree file, or <code>null</code> for a tree of all platforms.
     */
    static String platformOf(Path file) {
        String baseName = file.getFileName().toString().replaceFirst("\\.txt$", "");
        int index = baseName.indexOf(PLATFORM_SEPARATOR);
        return index < 0 ? null : baseName.substring(index + 1);
    }

    /**
     * Returns the current platform, as <code>os-arch</code>: <code>linux-x86_64</code>,
     * <code>windows-x86_64</code>, <code>mac-aarch64</code>...
     */
    static String currentPlatform() {
        String osName = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String os = osName.contains("win") ? "windows"
                : osName.contains("mac") || osName.contains("darwin") ? "mac"
                : osName.contains("linux") ? "linux"
                : osName.replaceAll("\\W", "");
        String archName = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        String arch = switch (archName) {
            case "amd64", "x86_64", "x64" -> "x86_64";
            case "aarch64", "arm64" -> "aarch64";
            default -> archName.replaceAll("\\W", "");
        };
        return os + "-" + arch;
    }

    /**
     * Returns the lines of the tree, without the header.
     */
    static List<String> read(Path file) throws IOException {
        return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                .filter(line -> !line.isBlank() && !line.startsWith(HEADER_PREFIX))
                .toList();
    }

    /**
     * Returns the top-level dependencies of the tree, as <code>group:artifact:version</code>.
     */
    static List<String> directDependencies(List<String> treeLines) {
        return treeLines.stream()
                .filter(line -> line.startsWith("+- ") || line.startsWith("\\- "))
                .map(line -> line.substring(3))
                .map(entry -> entry.substring(0, entry.lastIndexOf(':')))
                .toList();
    }

    /**
     * Resolves the dependencies from Maven Central with the native engine in Maven mode (nearest wins), and
     * returns the tree in the format of the recorded ones.
     */
    static List<String> nativeTree(List<String> dependencies) {
        JkQualifiedDependencySet deps = JkQualifiedDependencySet.of();
        for (String dependency : dependencies) {
            deps = deps.and("compile", dependency);
        }
        JkResolveResult result = NativeDependencyResolver.of(JkRepo.ofMavenCentral().toSet())
                .resolveAsMaven(null, deps);
        if (result.getErrorReport().hasErrors()) {
            throw new IllegalStateException("Resolution of " + dependencies + " failed:\n"
                    + result.getErrorReport());
        }
        List<String> lines = new ArrayList<>();
        appendNodes(result.getDependencyTree().getChildren(), "", lines);
        return lines;
    }

    private static void appendNodes(List<JkResolvedDependencyNode> nodes, String indent, List<String> lines) {
        for (int i = 0; i < nodes.size(); i++) {
            JkResolvedDependencyNode node = nodes.get(i);
            boolean last = i == nodes.size() - 1;
            JkResolvedDependencyNode.JkModuleNodeInfo info = node.getModuleInfo();
            lines.add(indent + (last ? "\\- " : "+- ") + info.getModuleId() + ":" + info.getResolvedVersion()
                    + ":" + info.getRootConfigurations().iterator().next());
            appendNodes(node.getChildren(), indent + (last ? "   " : "|  "), lines);
        }
    }

    private static void recordTree(Path file, List<String> dependencies) throws IOException, InterruptedException {
        Path projectDir = Files.createTempDirectory("jeka-maven-tree");
        StringBuilder pom = new StringBuilder("""
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>dev.jeka.test</groupId>
                  <artifactId>maven-tree</artifactId>
                  <version>1</version>
                  <dependencies>
                """);
        for (String dependency : dependencies) {
            String[] items = dependency.split(":");
            pom.append("    <dependency><groupId>").append(items[0]).append("</groupId><artifactId>")
                    .append(items[1]).append("</artifactId><version>").append(items[2])
                    .append("</version></dependency>\n");
        }
        pom.append("  </dependencies>\n</project>\n");
        Files.writeString(projectDir.resolve("pom.xml"), pom);
        Path treeFile = projectDir.resolve("tree.txt");
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        List<String> command = new ArrayList<>(windows ? List.of("cmd", "/c", "mvn") : List.of("mvn"));
        command.addAll(List.of("-B", "-q", "dependency:tree", "-DoutputFile=" + treeFile));
        Process process = new ProcessBuilder(command).directory(projectDir.toFile()).inheritIO().start();
        if (process.waitFor() != 0) {
            throw new IllegalStateException("Maven failed on " + projectDir);
        }
        List<String> lines = new ArrayList<>();
        lines.add(HEADER_PREFIX + " Recorded with " + mavenVersion(windows) + ": mvn dependency:tree");
        if (platformOf(file) != null) {
            lines.add(HEADER_PREFIX + " Platform: " + platformOf(file)
                    + " (POM profiles activated by the OS change this tree)");
        }
        lines.add(HEADER_PREFIX + " To record again, run MavenTrees#main");
        Files.readAllLines(treeFile).stream().skip(1).map(MavenTrees::toTreeLine).forEach(lines::add);
        Files.writeString(file, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
        System.out.println("Recorded " + file);
    }

    // '+- org.slf4j:slf4j-api:jar:2.0.16:compile (optional)' -> '+- org.slf4j:slf4j-api:2.0.16:compile'
    private static String toTreeLine(String mavenLine) {
        int start = 0;
        while (start < mavenLine.length() && "|+\\- ".indexOf(mavenLine.charAt(start)) >= 0) {
            start++;
        }
        String[] items = mavenLine.substring(start).split(" ")[0].split(":");
        String version = items[items.length == 6 ? 4 : 3];  // group:artifact:type[:classifier]:version:scope
        return mavenLine.substring(0, start) + items[0] + ":" + items[1] + ":" + version + ":"
                + items[items.length - 1];
    }

    private static String mavenVersion(boolean windows) throws IOException, InterruptedException {
        List<String> command = windows ? List.of("cmd", "/c", "mvn", "-v") : List.of("mvn", "-v");
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String firstLine = new String(process.getInputStream().readAllBytes()).lines().findFirst().orElse("Maven");
        process.waitFor();
        return firstLine.replaceAll(" \\(.*", "").trim();
    }

}
