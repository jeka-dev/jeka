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

package dev.jeka.core.api.java;

import dev.jeka.core.api.depmanagement.JkRepoProperties;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.file.JkPathMatcher;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsZip;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.StandardCopyOption;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Utilities class to produce Jar files.
 */
public final class JkJarPacker {

    /**
     * Filter to exclude signature files from fat jar (aka uber jar).
     */
    public static final JkPathMatcher EXCLUDE_SIGNATURE_MATCHER =
            JkPathMatcher.of(false, "meta-inf/*.rsa", "meta-inf/*.dsa", "meta-inf/*.sf");

    private static final String MULTI_RELEASE = "Multi-Release";

    private final JkPathTreeSet classtrees;

    private final JkManifest manifest;

    private final JkPathTreeSet extraFiles;

    private JkJarPacker(JkPathTreeSet classTrees, JkManifest manifest, JkPathTreeSet extraFiles) {
        this.classtrees = classTrees;
        this.manifest = manifest;
        this.extraFiles = extraFiles;
    }

    public static JkJarPacker of(JkPathTreeSet classTrees) {
        JkUtilsAssert.argument(!classTrees.toList().isEmpty(), "Nothing to create jar from : " + classTrees);
        return new JkJarPacker(classTrees, null, null);
    }

    public static JkJarPacker of(JkPathTree classTree) {
        return of(classTree.toSet());
    }

    public static JkJarPacker of(Path classDir) {
        return of(JkPathTreeSet.ofRoots(classDir));
    }

    public JkJarPacker withManifest(JkManifest manifest) {
        return new JkJarPacker(this.classtrees, manifest, this.extraFiles);
    }

    public JkJarPacker withExtraFiles(JkPathTreeSet extraFiles) {
        return new JkJarPacker(this.classtrees, this.manifest, extraFiles);
    }

    /**
     * Creates a jar file including extra files and manifest.
     * @param resultFile Result file
     */
    public void makeJar(Path resultFile) {
        JkPathTreeSet treeSet = extraFiles == null ? JkPathTreeSet.ofEmpty() : extraFiles;

        // zipTo() appends to an existing archive, which would keep entries of deleted files
        JkUtilsPath.deleteIfExists(resultFile);
        JkManifest effectiveManifest = effectiveManifest();
        if (effectiveManifest == null || effectiveManifest.isEmpty()) {
            classtrees.and(treeSet).zipTo(resultFile);
            return;
        }

        // Don't write the manifest in the class dir, as it would be reused by the next fat jar
        Path manifestDir = JkUtilsPath.createTempDirectory("jk-manifest-");
        effectiveManifest.writeToStandardLocation(manifestDir);
        JkPathTreeSet.ofRoots(manifestDir)
                .and(classtrees.andMatcher(JkPathMatcher.of(false, JkManifest.STANDARD_LOCATION)))
                .and(treeSet)
                .zipTo(resultFile);
        JkPathTree.of(manifestDir).deleteRoot();
    }

    /**
     * Creates a fat jar file according specified parameters. Fat jar file including the content of other jars.
     * The result jar does not contain other jars as zip entry but content of the other jars is merged with the content
     * of original jar.
     * @param resultFile Result file
     * @param extraEntries List of other jars or class dirs to merge with the original jar
     * @param filter Only files matching this filter will be included in the resulting fat jar, either it comes from
     *               dependencies or not.
     */
    public void makeFatJar(Path resultFile, Iterable<Path> extraEntries, PathMatcher filter) {
        Path originalJar = JkUtilsPath.createTempFile("jk-jar-original", ".jar");
        JkUtilsPath.deleteFile(originalJar);
        classtrees.andMatcher(filter).andMatcher(EXCLUDE_SIGNATURE_MATCHER)
                .andMatcher(JkPathMatcher.of(false, JkManifest.STANDARD_LOCATION))
                .zipTo(originalJar);
        JkJarWriter jarWriter = JkJarWriter.of(resultFile);

        // Written first, so that the manifests of the dependencies are ignored
        JkManifest effectiveManifest = withMultiRelease(effectiveManifest(), extraEntries);
        if (effectiveManifest != null && !effectiveManifest.isEmpty()) {
            jarWriter.writeManifest(effectiveManifest.getManifest());
        }
        jarWriter.writeEntries(JkUtilsZip.jarFile(originalJar));
        for (Path extraEntry : extraEntries) {
            if (Files.isDirectory(extraEntry)) {
                jarWriter.writeEntries(extraEntry, EXCLUDE_SIGNATURE_MATCHER);
            } else {
                try (JarFile jarFile = JkUtilsZip.jarFile(extraEntry)) {
                    jarWriter.writeEntries(jarFile);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }
        jarWriter.close();

        // On Windows, this may happen that the deletion fails cause another process is using it
        JkUtilsPath.deleteIfExistsSafely(originalJar);
    }

    /*
     * Adds 'Multi-Release: true' if a merged jar declares it, so that the JVM uses their classes of
     * META-INF/versions/<n>/. A 'Multi-Release' attribute set by the project prevails.
     */
    private static JkManifest withMultiRelease(JkManifest manifest, Iterable<Path> mergedEntries) {
        if (manifest != null && manifest.getMainAttribute(MULTI_RELEASE) != null) {
            return manifest;
        }
        boolean multiRelease = false;
        for (Path entry : mergedEntries) {
            if (!Files.isDirectory(entry) && isMultiRelease(entry)) {
                multiRelease = true;
                break;
            }
        }
        if (!multiRelease) {
            return manifest;
        }
        JkManifest result = JkManifest.of();
        if (manifest != null) {
            result.merge(manifest.getManifest());  // Don't modify the manifest of this packer
        }
        return result.addMainAttribute(MULTI_RELEASE, "true");
    }

    private static boolean isMultiRelease(Path jar) {
        try (JarFile jarFile = new JarFile(jar.toFile(), false)) {
            Manifest jarManifest = jarFile.getManifest();
            return jarManifest != null
                    && "true".equalsIgnoreCase(jarManifest.getMainAttributes().getValue(MULTI_RELEASE));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /*
     * The generated manifest prevails over a META-INF/MANIFEST.MF found in the class trees, whose other attributes
     * are kept. Returns null if there is none of them.
     */
    private JkManifest effectiveManifest() {
        Path resourceManifest = classtrees.toList().stream()
                .map(tree -> tree.getRoot().resolve(JkManifest.STANDARD_LOCATION))
                .filter(Files::isRegularFile)
                .findFirst().orElse(null);
        if (resourceManifest == null) {
            return manifest;
        }
        JkManifest result = JkManifest.of().loadFromFile(resourceManifest);
        if (manifest != null && !manifest.isEmpty()) {
            result.merge(manifest.getManifest());
        }
        return result;
    }

    public static void makeFatJar(Iterable<Path> jarOrDirs, Path outputJar) {
        JkJarWriter jarWriter = JkJarWriter.of(outputJar);
        for (Path entry : jarOrDirs) {
            if (Files.isDirectory(entry)) {
                jarWriter.writeEntries(entry, EXCLUDE_SIGNATURE_MATCHER);
            } else {
                try (JarFile jarFile = JkUtilsZip.jarFile(entry)) {
                    jarWriter.writeEntries(jarFile);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        }
        jarWriter.close();
    }

    public static void makeShadeJar(Path originalJar, Iterable<Path> extraJars, Path outputJar) {
        JkRepoSet repos = JkRepoProperties.of(JkProperties.ofStandardProperties()).getDownloadRepos();
        makeShadeJar(repos, originalJar, extraJars, outputJar);
    }

    public static void makeShadeJar(JkRepoSet repos, Path originalJar, Iterable<Path> extraJars, Path outputJar) {
        makeShadeJar(JkInternalJarShader.of(repos), originalJar, extraJars, outputJar);
    }

    // non-private for testing
    static void makeShadeJar(JkInternalJarShader jarShader, Path originalJar, Iterable<Path> extraJars, Path outputJar) {

        // Write in a temp file first, so that a failure leaves neither a partial nor a stale jar at the final location
        JkUtilsPath.deleteIfExists(outputJar);
        // Not created by createTempFile(), which would restrict the jar permissions to the owner
        JkUtilsPath.createDirectories(outputJar.toAbsolutePath().getParent());
        Path tempJar = outputJar.resolveSibling(outputJar.getFileName() + ".tmp");
        try {
            jarShader.shade(originalJar,
                            JkUtilsIterable.setOf(JkUtilsPath.disambiguate(extraJars)),
                            tempJar);
            JkUtilsPath.move(tempJar, outputJar, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            JkUtilsPath.deleteIfExistsSafely(tempJar);
        }
    }

}
