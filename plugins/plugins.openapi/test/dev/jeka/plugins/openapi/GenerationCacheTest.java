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

import dev.jeka.core.api.file.JkPathTree;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

class GenerationCacheTest {

    @TempDir
    Path dir;

    private String spec;

    private Path output;

    private GenerationCache cache;

    @BeforeEach
    void setUp() throws Exception {
        spec = spec("spec.yaml", "a: 1\n$ref: '#/components/schemas/Pet'");
        output = dir.resolve("output");
        cache = GenerationCache.of(dir.resolve("cache"));
    }

    @Test
    void keyOf_sameContentElsewhere_sameKey() throws Exception {
        String copy = spec("copy.yaml", Files.readString(Path.of(spec)));

        Assertions.assertTrue(key("-g", "java", "-i", spec).isPresent());
        Assertions.assertEquals(key("-g", "java", "-i", spec), key("-g", "java", "-i", copy));
    }

    @Test
    void keyOf_inputChanged_otherKey() throws Exception {
        Optional<String> key = key("-g", "java", "-i", spec);

        Assertions.assertNotEquals(key, key("-g", "spring", "-i", spec));
        Assertions.assertNotEquals(key, key("-g", "java", "-i", spec, "--additional-properties=library=native"));
        Assertions.assertNotEquals(key, GenerationCache.keyOf(List.of("generate", "-g", "java", "-i", spec), "2", ""));
        Assertions.assertNotEquals(key, GenerationCache.keyOf(List.of("generate", "-g", "java", "-i", spec), "1", "x"));
        Files.writeString(Path.of(spec), "a: 2");
        Assertions.assertNotEquals(key, key("-g", "java", "-i", spec));
    }

    @Test
    void keyOf_unknownInputs_empty() throws Exception {
        String config = spec("config.yaml", "library: native");

        for (List<String> args : List.of(
                List.of("-g", "java"),
                List.of("-g", "java", "-i"),
                List.of("-g", "java", "-i", "https://example.com/spec.yaml"),
                List.of("-g", "java", "-i", dir.resolve("missing.yaml").toString()),
                List.of("-g", "java", "-i", spec, "-c", config),
                List.of("-g", "java", "-i", spec, "--config=" + config),
                List.of("-g", "java", "-i", spec, "--template-dir", "templates"),
                List.of("-g", "java", "-i", spec, "--output", "src"),
                List.of("-g", "java", "-i", spec, "-osrc"),
                List.of("-g", "java", "-i", spec, "--unknown-option"),
                List.of("-g", "java", "-i", spec, "--additional-properties", "a=b,licence=" + config),
                List.of("-g", "java", "-i", spec, "--additional-properties=templateDir=templates"))) {
            Assertions.assertEquals(Optional.empty(), key(args.toArray(new String[0])), args.toString());
        }
        Assertions.assertEquals(Optional.empty(), GenerationCache.keyOf(List.of("batch", spec), "1", ""));
    }

    @Test
    void keyOf_specReferringToFiles_empty() throws Exception {
        for (String content : List.of(
                "$ref: other.yaml",
                "$ref: './other.yaml#/components/schemas/Pet'",
                "$ref: '#/a'\n$ref: \"schemas/pet\"",
                "{\"$ref\": \"other#/a\"}",
                "$ref:\n  'other'",
                "$ref: >-\n  other",
                "mapping:\n  dog: dog.yaml",
                "mapping:\n  dog: 'dog.json#/Dog'")) {
            Assertions.assertEquals(Optional.empty(), key("-g", "java", "-i", spec("other-spec.yaml", content)), content);
        }
        Assertions.assertTrue(key("-g", "java", "-i",
                spec("json.json", "{\"$ref\": \"#/a\", \"content\": {\"application/json\": {}}}")).isPresent());
    }

    @Test
    void restoreOrGenerate_sameKey_restoresWithoutGenerating() throws Exception {
        List<String> launched = new ArrayList<>();
        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));
        Files.delete(output.resolve("A.java"));

        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));

        Assertions.assertEquals(List.of("A.java"), launched);
        Assertions.assertTrue(Files.exists(output.resolve("A.java")));
    }

    @Test
    void restoreOrGenerate_otherKey_deletesOnlyItsFormerFiles() throws Exception {
        List<String> launched = new ArrayList<>();
        cache.restoreOrGenerate("a", "key1", output, files(launched, "p/A.java", "p/Old.java", "p/Shared.java"));
        cache.restoreOrGenerate("b", "key1", output, files(launched, "p/B.java", "p/Shared.java"));
        Files.writeString(output.resolve("Foreign.java"), "");

        cache.restoreOrGenerate("a", "key2", output, files(launched, "p/A.java"));

        Assertions.assertTrue(Files.exists(output.resolve("p/A.java")));
        Assertions.assertFalse(Files.exists(output.resolve("p/Old.java")));
        Assertions.assertTrue(Files.exists(output.resolve("p/B.java")));
        Assertions.assertTrue(Files.exists(output.resolve("p/Shared.java")), "written by b too");
        Assertions.assertTrue(Files.exists(output.resolve("Foreign.java")));
    }

    @Test
    void restoreOrGenerate_failure_keepsNothingNew() {
        List<String> launched = new ArrayList<>();
        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));

        Assertions.assertThrows(IllegalStateException.class, () -> cache.restoreOrGenerate("a", "key2", output, path -> {
            files(launched, "Partial.java").accept(path);
            throw new IllegalStateException("generation failed");
        }));

        Assertions.assertFalse(Files.exists(output.resolve("Partial.java")));
        cache.restoreOrGenerate("a", "key2", output, files(launched, "A2.java"));
        Assertions.assertEquals(List.of("A.java", "Partial.java", "A2.java"), launched);
    }

    @Test
    void restoreOrGenerate_backToFormerKey_generatesAgain() {
        List<String> launched = new ArrayList<>();
        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));
        cache.restoreOrGenerate("a", "key2", output, files(launched, "A2.java"));

        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));

        Assertions.assertEquals(List.of("A.java", "A2.java", "A.java"), launched);
        Assertions.assertFalse(Files.exists(output.resolve("A2.java")));
    }

    @Test
    void restoreOrGenerate_outputEdited_restoresContent() throws Exception {
        List<String> launched = new ArrayList<>();
        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));
        Files.writeString(output.resolve("A.java"), "edited");

        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));

        Assertions.assertEquals("A.java", Files.readString(output.resolve("A.java")));
        Assertions.assertEquals(1, launched.size());
    }

    @Test
    void restoreOrGenerate_outputUnchanged_notRewritten() throws Exception {
        List<String> launched = new ArrayList<>();
        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));
        FileTime old = FileTime.fromMillis(1_000_000_000_000L);
        Files.setLastModifiedTime(output.resolve("A.java"), old);

        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));

        Assertions.assertEquals(old, Files.getLastModifiedTime(output.resolve("A.java")));
    }

    @Test
    void restoreOrGenerate_incompleteEntry_generatesAgain() throws Exception {
        List<String> launched = new ArrayList<>();
        Path entry = dir.resolve("cache/a");
        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));

        JkPathTree.of(entry.resolve("sources")).deleteRoot();
        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));
        Files.delete(entry.resolve("key.txt"));
        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));

        // Left by a build killed during the generation
        Files.delete(entry.resolve("key.txt"));
        Files.createDirectories(entry.resolve("new"));
        Files.writeString(entry.resolve("new/Partial.java"), "");
        cache.restoreOrGenerate("a", "key1", output, files(launched, "A.java"));

        Assertions.assertEquals(4, launched.size());
        Assertions.assertFalse(Files.exists(output.resolve("Partial.java")));
        Assertions.assertFalse(Files.exists(entry.resolve("new")));
    }

    @Test
    void restoreOrGenerate_nothingGenerated_cachedToo() {
        List<String> launched = new ArrayList<>();
        Consumer<Path> nothing = path -> launched.add("nothing");

        cache.restoreOrGenerate("a", "key1", output, nothing);
        cache.restoreOrGenerate("a", "key1", output, nothing);

        Assertions.assertEquals(1, launched.size());
    }

    // The key of a generator in jeka.properties is free text: its entry must stay in the cache directory
    @Test
    void restoreOrGenerate_anyGeneratorName_staysInCacheDir() throws Exception {
        List<String> launched = new ArrayList<>();
        for (String name : List.of("../../out", "config-a/b", "config-my client", "config-é:*?")) {
            cache.restoreOrGenerate(name, "key1", output, files(launched, "A.java"));
            cache.restoreOrGenerate(name, "key1", output, files(launched, "A.java"));
        }

        Assertions.assertEquals(4, launched.size());
        try (Stream<Path> entries = Files.list(dir.resolve("cache"))) {
            Assertions.assertEquals(4, entries.count());
        }
    }

    @Test
    void keyOf_optionForms() throws Exception {
        Assertions.assertTrue(key("--generator-name=java", "--input-spec=" + spec).isPresent());
        Assertions.assertTrue(key("-g", "java", "-i", spec, "--skip-validate-spec", "-v").isPresent());
        // The directory of the sources is an ordinary value, even when it exists
        Assertions.assertTrue(key("-g", "java", "-i", spec, "--additional-properties", "sourceFolder=" + dir).isPresent());
        // Two specs: the CLI decides which one it takes
        Assertions.assertEquals(Optional.empty(), key("-g", "java", "-i", spec, "-i", spec));
        // Same words, cut in another way
        Assertions.assertNotEquals(key("-g", "java", "-i", spec, "--library", "ab", "c"),
                key("-g", "java", "-i", spec, "--library", "a", "bc"));
    }

    @Test
    void keyOf_specWithAnyContent() throws Exception {
        Optional<String> empty = key("-g", "java", "-i", spec("empty.yaml", ""));
        Assertions.assertTrue(empty.isPresent());

        // Not valid UTF-8, and different from another invalid content
        Path latin1 = Files.write(dir.resolve("latin1.yaml"), new byte[] {'a', ':', ' ', (byte) 0xE9});
        Path other = Files.write(dir.resolve("other-latin1.yaml"), new byte[] {'a', ':', ' ', (byte) 0xE8});
        Assertions.assertNotEquals(key("-g", "java", "-i", latin1.toString()), key("-g", "java", "-i", other.toString()));

        Assertions.assertEquals(Optional.empty(), key("-g", "java", "-i", dir.toString()), "a directory");
        Assertions.assertTrue(key("-g", "java", "-i", spec("with space.yaml", "a: 1")).isPresent());
    }

    @Test
    void cacheId_generatorsWritingOtherFiles_differ() {
        JkOpenapiGenerateBuilder builder = JkOpenapiGenerateBuilder.of("java", "spec.yaml");

        Assertions.assertEquals(builder.cacheId(), builder.copy().addAdditionalProperties("a", "b").cacheId());
        Assertions.assertNotEquals(builder.cacheId(), builder.copy().addApiAndModelPackage("other").cacheId());
        Assertions.assertNotEquals(builder.cacheId(), builder.copy().addGlobalProperties("models", "").cacheId());
    }

    private static Consumer<Path> files(List<String> launched, String... names) {
        return path -> {
            launched.add(names[0]);
            try {
                for (String name : names) {
                    Files.createDirectories(path.resolve(name).getParent());
                    Files.writeString(path.resolve(name), name);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    private static Optional<String> key(String... args) {
        List<String> all = new ArrayList<>(List.of("generate"));
        all.addAll(List.of(args));
        return GenerationCache.keyOf(all, "1", "");
    }

    private String spec(String name, String content) throws IOException {
        return Files.writeString(dir.resolve(name), content).toString();
    }

}
