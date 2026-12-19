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

package dev.jeka.core.internal.java.embedded.shade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Shades jars built from sources, without network: ASM comes from the test class path.
 */
class AsmJarShaderTest {

    private static final String SHADED = "app._shaded.";

    @TempDir
    Path dir;

    @Test
    void shade_relocatesBytecodeServicesAndResources() throws Exception {
        Path libClasses = compile("lib", null, Map.of(
                "lib/api/Greeter.java", """
                        package lib.api;
                        public interface Greeter { String greet(); }
                        """,
                "lib/api/Marker.java", """
                        package lib.api;
                        import java.lang.annotation.*;
                        @Retention(RetentionPolicy.RUNTIME)
                        public @interface Marker { Class<?> value(); String name() default "lib.api.Box"; }
                        """,
                "lib/api/Box.java", """
                        package lib.api;
                        public class Box<T extends Greeter> { public T content; }
                        """,
                "lib/api/Names.java", """
                        package lib.api;
                        public class Names {
                            public static String implName() { return "lib.impl.HelloGreeter"; }
                            public static String descriptor() { return "Llib/api/Box;"; }
                            public static String data() throws Exception {
                                try (var in = Names.class.getResourceAsStream("/lib/api/data.txt")) {
                                    return new String(in.readAllBytes());
                                }
                            }
                        }
                        """,
                "lib/impl/HelloGreeter.java", """
                        package lib.impl;
                        public class HelloGreeter implements lib.api.Greeter {
                            public String greet() { return "hello"; }
                        }
                        """));
        Path lib2Classes = compile("lib2", libClasses, Map.of(
                "lib/other/ByeGreeter.java", """
                        package lib.other;
                        public class ByeGreeter implements lib.api.Greeter {
                            public String greet() { return "bye"; }
                        }
                        """));
        Path appClasses = compile("app", libClasses, Map.of(
                "app/Main.java", """
                        package app;
                        import lib.api.*;
                        import java.util.*;
                        @Marker(Box.class)
                        public class Main {
                            public Box<Greeter> box;
                            public static String run() throws Exception {
                                List<String> result = new ArrayList<>();
                                for (Greeter greeter : ServiceLoader.load(Greeter.class, Main.class.getClassLoader())) {
                                    result.add(greeter.greet() + ":" + greeter.getClass().getName());
                                }
                                Collections.sort(result);
                                result.add(Class.forName(Names.implName()).getName());
                                result.add(Names.descriptor());
                                Marker marker = Main.class.getAnnotation(Marker.class);
                                result.add(marker.value().getName());
                                result.add(marker.name());
                                result.add(Main.class.getField("box").getGenericType().getTypeName());
                                result.add(Box.class.getTypeParameters()[0].getBounds()[0].getTypeName());
                                result.add(Names.data());
                                result.add(new String(Main.class.getResourceAsStream("/shared.txt").readAllBytes()));
                                return String.join(",", result);
                            }
                        }
                        """));

        Map<String, byte[]> libEntries = classEntries(libClasses);
        libEntries.put("lib/api/data.txt", bytes("data"));
        libEntries.put("shared.txt", bytes("lib"));
        libEntries.put("META-INF/services/lib.api.Greeter", bytes("# Comment\nlib.impl.HelloGreeter\n"));
        libEntries.put("module-info.class", bytes("not a class"));
        libEntries.put("META-INF/versions/11/module-info.class", bytes("not a class"));
        libEntries.put("META-INF/LIB.SF", bytes("signature"));
        libEntries.put("META-INF/versions/11/lib/api/Names.class", libEntries.get("lib/api/Names.class"));
        Path libJar = jar("lib.jar", manifest("Bundle-SymbolicName", "lib"), libEntries);

        Map<String, byte[]> lib2Entries = classEntries(lib2Classes);
        lib2Entries.put("META-INF/services/lib.api.Greeter", bytes("lib.other.ByeGreeter"));
        Path lib2Jar = jar("lib2.jar", null, lib2Entries);

        Map<String, byte[]> appEntries = classEntries(appClasses);
        appEntries.put("shared.txt", bytes("app"));
        Path appJar = jar("app.jar", manifest("Main-Class", "app.Main"), appEntries);

        Path shadedJar = dir.resolve("shaded.jar");
        AsmJarShader.of().shade(appJar, new LinkedHashSet<>(List.of(libJar, lib2Jar)), shadedJar);

        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            Set<String> entries = jarFile.stream().map(JarEntry::getName).collect(Collectors.toSet());
            assertTrue(entries.contains("app/Main.class"));
            assertTrue(entries.contains("app/_shaded/lib/api/Box.class"));
            assertTrue(entries.contains("app/_shaded/lib/api/data.txt"));
            assertTrue(entries.contains("META-INF/versions/11/app/_shaded/lib/api/Names.class"));
            assertTrue(entries.contains("META-INF/services/app._shaded.lib.api.Greeter"));
            assertTrue(entries.contains("app/_shaded/lib/"), "Directory entries are missing");
            List<String> unexpected = entries.stream()
                    .filter(entry -> entry.startsWith("lib/") || entry.contains("/lib/api/")
                            && !entry.contains("app/_shaded/lib/")
                            || entry.endsWith("module-info.class") || entry.endsWith(".SF"))
                    .collect(Collectors.toList());
            assertEquals(List.of(), unexpected);
            String versioned = new String(jarFile.getInputStream(
                    jarFile.getEntry("META-INF/versions/11/app/_shaded/lib/api/Names.class")).readAllBytes(),
                    StandardCharsets.ISO_8859_1);
            assertTrue(versioned.contains("app._shaded.lib.impl.HelloGreeter"), "Versioned class is not relocated");

            Attributes attributes = jarFile.getManifest().getMainAttributes();
            assertEquals("app.Main", attributes.getValue("Main-Class"));
            assertNull(attributes.getValue("Bundle-SymbolicName"));
        }

        try (JarInputStream in = new JarInputStream(Files.newInputStream(shadedJar))) {
            assertNotNull(in.getManifest(), "Manifest is not readable as a stream");
        }

        try (URLClassLoader classLoader = new URLClassLoader(new URL[] {shadedJar.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            Object result = classLoader.loadClass("app.Main").getMethod("run").invoke(null);
            assertEquals(String.join(",",
                    "bye:" + SHADED + "lib.other.ByeGreeter",
                    "hello:" + SHADED + "lib.impl.HelloGreeter",
                    SHADED + "lib.impl.HelloGreeter",
                    "Lapp/_shaded/lib/api/Box;",
                    SHADED + "lib.api.Box",
                    SHADED + "lib.api.Box",
                    SHADED + "lib.api.Box<" + SHADED + "lib.api.Greeter>",
                    SHADED + "lib.api.Greeter",
                    "data",
                    "app"), result);
        }
    }

    @Test
    void shade_classWithoutDependencyReference_keptAsIs() throws Exception {
        Path libClasses = compile("lib", null, Map.of(
                "lib/Lib.java", "package lib; public class Lib { }"));
        Path appClasses = compile("app", null, Map.of(
                "app/Main.java", "package app; public class Main { String s = \"x\"; }"));
        Path libJar = jar("lib.jar", null, classEntries(libClasses));
        Path appJar = jar("app.jar", manifest("Main-Class", "app.Main"), classEntries(appClasses));
        Path shadedJar = dir.resolve("shaded.jar");

        AsmJarShader.of().shade(appJar, Set.of(libJar), shadedJar);

        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            byte[] main = jarFile.getInputStream(jarFile.getEntry("app/Main.class")).readAllBytes();
            assertArrayEquals(Files.readAllBytes(appClasses.resolve("app/Main.class")), main);
            assertNotNull(jarFile.getEntry("app/_shaded/lib/Lib.class"));
        }
    }

    @Test
    void shade_keepsOnlyTheKBeanDeclarationOfTheApplication() throws Exception {
        Map<String, byte[]> libEntries = classEntries(compile("lib", null, Map.of(
                "lib/Lib.java", "package lib; public class Lib { }")));
        libEntries.put("META-INF/jeka-kbeans", bytes("lib.LibKBean\n"));
        Map<String, byte[]> appEntries = classEntries(compile("app", null, Map.of(
                "app/Main.java", "package app; public class Main { }")));
        appEntries.put("META-INF/jeka-kbeans", bytes("app.AppKBean\n"));
        Path libJar = jar("lib.jar", null, libEntries);
        Path appJar = jar("app.jar", manifest("Main-Class", "app.Main"), appEntries);
        Path shadedJar = dir.resolve("shaded.jar");

        AsmJarShader.of().shade(appJar, Set.of(libJar), shadedJar);

        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            assertEquals("app.AppKBean\n", new String(jarFile.getInputStream(
                    jarFile.getEntry("META-INF/jeka-kbeans")).readAllBytes(), StandardCharsets.UTF_8));
            assertNull(jarFile.getEntry("app/_shaded/META-INF/jeka-kbeans"));
        }
    }

    @Test
    void shade_noKBeanDeclarationInApplication_noneTakenFromDependencies() throws Exception {
        Map<String, byte[]> libEntries = classEntries(compile("lib", null, Map.of(
                "lib/Lib.java", "package lib; public class Lib { }")));
        libEntries.put("META-INF/jeka-kbeans", bytes("lib.LibKBean\n"));
        Path libJar = jar("lib.jar", null, libEntries);
        Path appJar = jar("app.jar", manifest("Main-Class", "app.Main"), classEntries(compile("app", null, Map.of(
                "app/Main.java", "package app; public class Main { }"))));
        Path shadedJar = dir.resolve("shaded.jar");

        AsmJarShader.of().shade(appJar, Set.of(libJar), shadedJar);

        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            assertTrue(jarFile.stream().noneMatch(entry -> entry.getName().endsWith("jeka-kbeans")));
        }
    }

    @Test
    void shade_multiReleaseDependency_versionedClassesUsed() throws Exception {
        Path shadedJar = shadeMultiRelease(manifest("Main-Class", "app.Main"));

        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            assertEquals("true", jarFile.getManifest().getMainAttributes().getValue("Multi-Release"));
        }
        try (URLClassLoader classLoader = new URLClassLoader(new URL[] {shadedJar.toUri().toURL()},
                ClassLoader.getPlatformClassLoader())) {
            assertEquals("11", classLoader.loadClass("app.Main").getMethod("run").invoke(null));
        }
    }

    @Test
    void shade_multiReleaseDependency_applicationAttributePrevails() throws Exception {
        Manifest appManifest = manifest("Main-Class", "app.Main");
        appManifest.getMainAttributes().putValue("Multi-Release", "false");
        Path shadedJar = shadeMultiRelease(appManifest);

        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            assertEquals("false", jarFile.getManifest().getMainAttributes().getValue("Multi-Release"));
        }
    }

    @Test
    void shade_noMultiReleaseDependency_noAttribute() throws Exception {
        Path libJar = jar("lib.jar", null, classEntries(compile("lib", null, Map.of(
                "lib/Lib.java", "package lib; public class Lib { }"))));
        Path appJar = jar("app.jar", manifest("Main-Class", "app.Main"), classEntries(compile("app", null, Map.of(
                "app/Main.java", "package app; public class Main { }"))));
        Path shadedJar = dir.resolve("shaded.jar");

        AsmJarShader.of().shade(appJar, Set.of(libJar), shadedJar);

        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            assertNull(jarFile.getManifest().getMainAttributes().getValue("Multi-Release"));
        }
    }

    // The dependency returns "base", or "11" from its class of META-INF/versions/11/
    private Path shadeMultiRelease(Manifest appManifest) throws Exception {
        Path baseClasses = compile("lib", null, Map.of(
                "lib/Version.java", "package lib; public class Version { public static String get() { return \"base\"; } }"));
        Path versionedClasses = compile("lib11", null, Map.of(
                "lib/Version.java", "package lib; public class Version { public static String get() { return \"11\"; } }"));
        Path appClasses = compile("app", baseClasses, Map.of(
                "app/Main.java", "package app; public class Main { public static String run() { return lib.Version.get(); } }"));
        Map<String, byte[]> libEntries = classEntries(baseClasses);
        libEntries.put("META-INF/versions/11/lib/Version.class",
                Files.readAllBytes(versionedClasses.resolve("lib/Version.class")));
        Path libJar = jar("lib.jar", manifest("Multi-Release", "true"), libEntries);
        Path appJar = jar("app.jar", appManifest, classEntries(appClasses));
        Path shadedJar = dir.resolve("shaded.jar");
        AsmJarShader.of().shade(appJar, Set.of(libJar), shadedJar);
        return shadedJar;
    }

    // Unbuffered, each header field and each deflated chunk of each entry is a write system call
    @Test
    void shade_manyEntries_reachesTheOutputInFewWrites_withSameContent() throws Exception {
        Path libClasses = compile("lib", null, Map.of(
                "lib/Version.java", "package lib; public class Version { public static String get() { return \"v\"; } }"));
        Path appClasses = compile("app", libClasses, Map.of(
                "app/Main.java", "package app; public class Main { public static String run() { return lib.Version.get(); } }"));
        Random random = new Random(42);
        Map<String, byte[]> resources = new TreeMap<>();
        for (int i = 0; i < 300; i++) {
            byte[] content = new byte[i == 0 ? 300_000 : 700];   // the first is larger than the buffer
            random.nextBytes(content);
            resources.put("lib/res/r" + i + ".bin", content);
        }
        Map<String, byte[]> libEntries = classEntries(libClasses);
        libEntries.putAll(resources);
        Path libJar = jar("lib.jar", null, libEntries);
        Path appJar = jar("app.jar", manifest("Main-Class", "app.Main"), classEntries(appClasses));
        int[] writes = new int[1];
        boolean[] closed = new boolean[1];
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        OutputStream output = new OutputStream() {

            @Override
            public void write(int b) {
                writes[0]++;
                bytes.write(b);
            }

            @Override
            public void write(byte[] b, int off, int len) {
                writes[0]++;
                bytes.write(b, off, len);
            }

            @Override
            public void close() {
                closed[0] = true;
            }
        };

        Relocation relocation = new Relocation(AsmJarShader.relocationPrefix(appJar),
                ShadedPackages.ofJars(appJar, List.of(libJar)));
        AsmJarShader.write(relocation, manifest("Main-Class", "app.Main"), List.of(appJar, libJar), output);

        assertTrue(closed[0], "The output is closed");
        Path shadedJar = Files.write(dir.resolve("shaded.jar"), bytes.toByteArray());
        try (JarFile jarFile = new JarFile(shadedJar.toFile())) {
            assertEquals("app.Main", jarFile.getManifest().getMainAttributes().getValue("Main-Class"));
            for (Map.Entry<String, byte[]> resource : resources.entrySet()) {
                JarEntry entry = jarFile.getJarEntry("app/_shaded/" + resource.getKey());
                assertNotNull(entry, resource.getKey());
                assertArrayEquals(resource.getValue(), jarFile.getInputStream(entry).readAllBytes(), resource.getKey());
            }
        }
        try (URLClassLoader loader = new URLClassLoader(new URL[] {shadedJar.toUri().toURL()}, null)) {
            assertEquals("v", loader.loadClass("app.Main").getMethod("run").invoke(null));
        }
        assertTrue(bytes.size() > 500_000, "Jar size: " + bytes.size());
        assertTrue(writes[0] < 75, writes[0] + " writes reached the output, for " + bytes.size() + " bytes");
    }

    @Test
    void relocationPrefix_shallowestApplicationPackage() throws Exception {
        Path jar = jar("app.jar", null, Map.of(
                "module-info.class", bytes(""),
                "META-INF/versions/11/a/B.class", bytes(""),
                "org/example/sub/Other.class", bytes(""),
                "org/example/Main.class", bytes("")));
        assertEquals("org/example/_shaded/", AsmJarShader.relocationPrefix(jar));
    }

    @Test
    void relocationPrefix_defaultPackage() throws Exception {
        Path jar = jar("app.jar", null, Map.of("Main.class", bytes("")));
        assertEquals("_shaded/", AsmJarShader.relocationPrefix(jar));
    }

    private Path compile(String name, Path classpath, Map<String, String> sources) throws IOException {
        Path sourceDir = dir.resolve("src-" + name);
        List<String> args = new ArrayList<>();
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = sourceDir.resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue());
            args.add(file.toString());
        }
        Path classDir = dir.resolve("classes-" + name);
        Files.createDirectories(classDir);
        args.addAll(0, List.of("-d", classDir.toString()));
        if (classpath != null) {
            args.addAll(0, List.of("-cp", classpath.toString()));
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, args.toArray(new String[0])), "Compilation failed");
        return classDir;
    }

    private static Map<String, byte[]> classEntries(Path classDir) throws IOException {
        Map<String, byte[]> result = new TreeMap<>();
        try (Stream<Path> files = Files.walk(classDir)) {
            for (Path file : files.filter(Files::isRegularFile).collect(Collectors.toList())) {
                result.put(classDir.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
            }
        }
        return result;
    }

    private Path jar(String name, Manifest manifest, Map<String, byte[]> entries) throws IOException {
        Path jar = dir.resolve(name);
        try (JarOutputStream out = manifest == null ? new JarOutputStream(Files.newOutputStream(jar))
                : new JarOutputStream(Files.newOutputStream(jar), manifest)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new JarEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return jar;
    }

    private static Manifest manifest(String key, String value) {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue(key, value);
        return manifest;
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

}
