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

package dev.jeka.plugins.openapi;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Keeps the last generation of each generator in <code>.jeka-work/openapi/[generator]</code>, to restore it instead of
 * launching the generator when its inputs are unchanged: the content of the spec, the options, and the versions of
 * the CLI and of this plugin.
 * <p>
 * Used only when all the inputs are known. Otherwise (spec at a URL or split in several files, option referring to
 * another file...), {@link #keyOf} returns empty and the generator must run.
 */
final class GenerationCache {

    // The options whose value is the whole input. Any other one (e.g. '--config', '--template-dir', '--output', or an
    // option this plugin doesn't know) disables the cache.
    private static final Set<String> CACHEABLE_OPTIONS = Set.of(
            "-g", "--generator-name", "-i", "--input-spec",
            "--api-package", "--model-package", "--invoker-package", "--package-name",
            "--api-name-suffix", "--model-name-prefix", "--model-name-suffix",
            "--group-id", "--artifact-id", "--artifact-version", "--library",
            "-p", "--additional-properties", "--global-property",
            "--type-mappings", "--import-mappings", "--schema-mappings", "--name-mappings", "--model-name-mappings",
            "--parameter-name-mappings", "--operation-id-name-mappings", "--enum-name-mappings",
            "--inline-schema-name-mappings", "--inline-schema-options", "--reserved-words-mappings",
            "--openapi-normalizer", "--language-specific-primitives", "--instantiation-types", "--server-variables",
            "--skip-validate-spec", "--strict-spec", "--skip-operation-example", "--remove-operation-id-prefix",
            "--legacy-discriminator-behavior", "--generate-alias-as-model", "--http-user-agent", "--release-note",
            "--openapi-generator-ignore-list", "-v", "--verbose");

    private static final Pattern REF = Pattern.compile("\\$ref[\"']?\\s*:\\s*[\"']?([^\"'\\s,}]*)");

    // Another way to refer to a file, as in the mapping of a discriminator
    private static final Pattern FILE_NAME = Pattern.compile("\\.(ya?ml|json)(?=[#\"'\\s]|$)", Pattern.CASE_INSENSITIVE);

    private static final String KEY_FILE = "key.txt";

    private static final String SOURCES_DIR = "sources";

    private final Path cacheDir;

    private GenerationCache(Path cacheDir) {
        this.cacheDir = cacheDir;
    }

    static GenerationCache of(JkProject project) {
        return of(project.getBaseDir().resolve(JkLocator.JEKA_WORK_PATH).resolve("openapi"));
    }

    static GenerationCache of(Path cacheDir) {
        return new GenerationCache(cacheDir);
    }

    /**
     * Returns the key identifying the result of the specified 'generate' command, or empty if some of its inputs
     * can't be known, so that the result must not be cached.
     *
     * @param args the arguments of the CLI, without the output directory
     * @param postProcessing whatever changes what the plugin does with the generated files
     */
    static Optional<String> keyOf(List<String> args, String cliVersion, String postProcessing) {
        if (args.isEmpty() || !args.get(0).equals("generate")) {
            return Optional.empty();
        }
        List<String> parts = new ArrayList<>(List.of(pluginChecksum(), cliVersion, postProcessing));
        String spec = null;
        for (int i = 1; i < args.size(); i++) {
            String arg = args.get(i);
            if (!arg.startsWith("-")) {
                if (refersToFile(arg)) {
                    return Optional.empty();
                }
                parts.add(arg);
                continue;
            }
            int equalIndex = arg.indexOf('=');
            String option = equalIndex < 0 ? arg : arg.substring(0, equalIndex);
            if (!CACHEABLE_OPTIONS.contains(option)) {
                return Optional.empty();
            }
            if (option.equals("-i") || option.equals(JkOpenapiGenerateBuilder.INPUT_SPEC)) {
                boolean valueInNextArg = equalIndex < 0;
                if (spec != null || (valueInNextArg && i + 1 == args.size())) {
                    return Optional.empty();
                }
                spec = valueInNextArg ? args.get(++i) : arg.substring(equalIndex + 1);
            } else if (equalIndex >= 0 && refersToFile(arg.substring(equalIndex + 1))) {
                return Optional.empty();
            } else {
                parts.add(arg);
            }
        }
        Optional<String> specContent = spec == null ? Optional.empty() : selfContainedSpec(spec);
        return specContent.map(content -> {
            parts.add(content);
            return sha256(parts);
        });
    }

    /**
     * Puts in <code>outputDir</code> the files of the specified generator: those of its last generation if it had the
     * same key, otherwise those that <code>generation</code> writes in the directory it receives.
     * <p>
     * The generators of a project share the output directory: only the files of this one are replaced or deleted.
     */
    void restoreOrGenerate(String generatorName, String key, Path outputDir, Consumer<Path> generation) {
        String generatorId = generatorName.replaceAll("[^A-Za-z0-9._-]", "_");
        Path entry = cacheDir.resolve(generatorId);
        Path keyFile = entry.resolve(KEY_FILE);
        Path sources = entry.resolve(SOURCES_DIR);
        try {
            if (Files.isRegularFile(keyFile) && Files.readString(keyFile).equals(key) && Files.isDirectory(sources)) {
                JkLog.info("OpenApi spec and options are unchanged: sources restored from " + entry);
            } else {
                Path newSources = entry.resolve("new");
                deleteDir(newSources);  // may be left by a killed build
                Files.createDirectories(newSources);
                try {
                    generation.accept(newSources);
                    deleteFormerFiles(generatorId, newSources, outputDir);

                    // The key is written last: an interrupted build leaves no entry that looks complete
                    Files.deleteIfExists(keyFile);
                    deleteDir(sources);
                    Files.move(newSources, sources);
                    Files.writeString(keyFile, key);
                } finally {
                    deleteDir(newSources);
                }
            }
            copyChangedFiles(sources, outputDir);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Deletes from the output the files of the last generation that the new one doesn't have, e.g. those of a schema
    // removed from the spec, except if another generator writes them too.
    private void deleteFormerFiles(String generatorId, Path newSources, Path outputDir) throws IOException {
        Set<Path> formerFiles = new HashSet<>(filesOf(cacheDir.resolve(generatorId).resolve(SOURCES_DIR)));
        filesOf(newSources).forEach(formerFiles::remove);
        if (formerFiles.isEmpty()) {
            return;
        }
        try (Stream<Path> entries = Files.list(cacheDir)) {
            for (Path other : entries.toList()) {
                if (!other.getFileName().toString().equals(generatorId)) {
                    filesOf(other.resolve(SOURCES_DIR)).forEach(formerFiles::remove);
                }
            }
        }
        for (Path file : formerFiles) {
            Files.deleteIfExists(outputDir.resolve(file));
        }
    }

    // Files already there with the same content are left untouched
    private static void copyChangedFiles(Path from, Path to) throws IOException {
        Files.createDirectories(to);
        for (Path file : filesOf(from)) {
            Path source = from.resolve(file);
            Path target = to.resolve(file);
            if (!Files.isRegularFile(target) || Files.mismatch(source, target) != -1) {
                Files.createDirectories(target.getParent());
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static List<Path> filesOf(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).map(dir::relativize).toList();
        }
    }

    private static void deleteDir(Path dir) {
        if (Files.exists(dir)) {
            JkPathTree.of(dir).deleteRoot();
        }
    }

    // The content of the spec, or empty if it is not a local file, or if it refers to other files
    private static Optional<String> selfContainedSpec(String location) {
        try {
            Path file = Path.of(location);
            if (!Files.isRegularFile(file)) {
                return Optional.empty();
            }
            String content = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);  // never fails
            Matcher ref = REF.matcher(content);
            while (ref.find()) {
                if (!ref.group(1).startsWith("#")) {
                    return Optional.empty();
                }
            }
            return FILE_NAME.matcher(content).find() ? Optional.empty() : Optional.of(content);
        } catch (InvalidPathException e) {  // e.g. a URL on Windows
            return Optional.empty();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // True if a value, as 'a', 'key=a' or 'key1=a,key2=b', holds the path of a file, or of a template directory
    private static boolean refersToFile(String value) {
        for (String item : value.split(",")) {
            String key = item.substring(0, Math.max(0, item.indexOf('='))).trim();
            String itemValue = item.substring(item.indexOf('=') + 1).trim();
            if (key.equals("templateDir")) {
                return true;
            }
            try {
                if (!itemValue.isEmpty() && Files.isRegularFile(Path.of(itemValue))) {
                    return true;
                }
            } catch (InvalidPathException e) {
                // not a path
            }
        }
        return false;
    }

    // The content rather than the version, which doesn't change between two builds of a SNAPSHOT
    private static String pluginChecksum() {
        try {
            Path location = Path.of(GenerationCache.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            return Files.isDirectory(location) ? JkPathTree.of(location).checksum("SHA-256")
                    : JkPathFile.of(location).checksum("SHA-256");
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    static String sha256(List<String> parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String part : parts) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                digest.update((bytes.length + ":").getBytes(StandardCharsets.UTF_8));  // ["ab"] is not ["a", "b"]
                digest.update(bytes);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

}
