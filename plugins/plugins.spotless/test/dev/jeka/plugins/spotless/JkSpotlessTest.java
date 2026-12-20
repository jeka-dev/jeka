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


package dev.jeka.plugins.spotless;

import dev.jeka.core.api.project.JkProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkSpotlessTest {

    private static final String UNFORMATTED = """
            package com.acme;
            import java.util.List;
            import java.util.Map;
            public class Foo {   public List<String> names( ) { return List.of(  "a" ) ; }   \s
            }""";

    private static final String FORMATTED = """
            package com.acme;
            
            public class Foo {
              public String name() {
                return "a";
              }
            }
            """;

    @TempDir
    Path baseDir;

    @Test
    void javaSources_mainAndTestJavaFiles() throws IOException {
        Path main = write("src/main/java/com/acme/Foo.java", FORMATTED);
        Path test = write("src/test/java/com/acme/FooTest.java", FORMATTED);
        write("src/main/resources/notes.txt", "not java");

        List<Path> sources = JkSpotless.javaSources(JkProject.of().setBaseDir(baseDir));

        assertEquals(2, sources.size(), sources.toString());
        assertTrue(sources.stream().anyMatch(path -> path.endsWith(baseDir.relativize(main))), sources.toString());
        assertTrue(sources.stream().anyMatch(path -> path.endsWith(baseDir.relativize(test))), sources.toString());
    }

    @Test
    void check_unformattedFile_isReportedAndUnchanged() throws IOException {
        Path dirty = write("src/main/java/com/acme/Foo.java", UNFORMATTED);
        Path clean = write("src/main/java/com/acme/Bar.java", FORMATTED.replace("Foo", "Bar"));

        List<Path> result = spotless().check(List.of(dirty, clean));

        assertEquals(List.of(dirty), result);
        assertEquals(UNFORMATTED, Files.readString(dirty));
    }

    @Test
    void apply_unformattedFile_isFormattedWithGoogleJavaFormat() throws IOException {
        Path dirty = write("src/main/java/com/acme/Foo.java", UNFORMATTED);

        List<Path> changed = spotless().apply(List.of(dirty));

        assertEquals(List.of(dirty), changed);
        String content = Files.readString(dirty);
        assertFalse(content.contains("import java.util.Map"), content);
        assertTrue(content.contains("  public List<String> names() {\n    return List.of(\"a\");\n  }"), content);
        assertTrue(spotless().check(List.of(dirty)).isEmpty(), "Formatted file is clean");
    }

    @Test
    void apply_palantirFormatter_fourSpacesIndent() throws IOException {
        Path dirty = write("src/main/java/com/acme/Foo.java", UNFORMATTED);

        spotless().setFormatter(JkSpotless.Formatter.PALANTIR).apply(List.of(dirty));

        String content = Files.readString(dirty);
        assertTrue(content.contains("    public List<String> names() {\n        return List.of(\"a\");\n    }"),
                content);
    }

    @Test
    void apply_licenseHeaderAndNoFormatter_headerAddedWhitespaceTrimmed() throws IOException {
        Path file = write("src/main/java/com/acme/Foo.java", "package com.acme;   \nclass Foo {}");

        spotless().setFormatter(JkSpotless.Formatter.NONE)
                .setLicenseHeader("/* Copyright Acme */")
                .apply(List.of(file));

        assertEquals("/* Copyright Acme */\npackage com.acme;\nclass Foo {}\n", Files.readString(file));
    }

    @Test
    void apply_importOrder_groupsSorted() throws IOException {
        Path file = write("src/main/java/com/acme/Foo.java", """
                package com.acme;
                
                import org.slf4j.Logger;
                import java.util.List;
                
                class Foo { List<Logger> loggers; }
                """);

        spotless().setFormatter(JkSpotless.Formatter.NONE)
                .setRemoveUnusedImports(false)
                .setImportOrder(List.of("java", ""))
                .apply(List.of(file));

        String content = Files.readString(file);
        assertTrue(content.indexOf("import java.util.List;") < content.indexOf("import org.slf4j.Logger;"),
                content);
    }

    @Test
    void config_defaults() {
        assertEquals("GOOGLE", spotless().toConfig().get("formatter"));
        assertEquals("PRESERVE", spotless().toConfig().get("lineEnding"));
        assertFalse(spotless().toConfig().containsKey("importOrder"));
        assertThrows(IllegalArgumentException.class, () -> JkSpotless.Formatter.valueOf("ECLIPSE"));
    }

    private JkSpotless spotless() {
        return JkSpotless.of(JkProject.of().setBaseDir(baseDir).dependencyResolver);
    }

    private Path write(String relPath, String content) throws IOException {
        Path file = baseDir.resolve(relPath);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        return file;
    }

}
