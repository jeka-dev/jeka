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

package dev.jeka.core.api.java.embedded.shade;

import dev.jeka.core.api.java.JkInternalJarShader;
import dev.jeka.core.api.java.JkManifest;
import dev.jeka.core.api.system.JkLog;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.regex.Pattern;

/**
 * Builds a shaded jar: the application jar plus the dependency jars, whose packages are relocated under
 * <code>[app root package]._shaded</code>. Class files are rewritten with ASM.
 * <p>
 * Besides, it:
 * <ul>
 *     <li>keeps the first of the entries having the same name, the application ones first,</li>
 *     <li>drops <code>module-info.class</code> files and signature files,</li>
 *     <li>drops the <code>META-INF/jeka-kbeans</code> files of the dependencies,</li>
 *     <li>merges <code>META-INF/services</code> files, relocating their names and content,</li>
 *     <li>writes the manifest of the application jar, with <code>Multi-Release: true</code> if a dependency
 *     declares it.</li>
 * </ul>
 */
public final class AsmJarShader implements JkInternalJarShader {

    private static final String MANIFEST = "META-INF/MANIFEST.MF";

    private static final String SERVICES = "META-INF/services/";

    // Only the application's is kept: a plugin can't provide the KBeans of its dependencies
    private static final String KBEAN_DECLARATION = "META-INF/jeka-kbeans";

    private static final String MULTI_RELEASE = "Multi-Release";

    private static final Pattern EXCLUDED = Pattern.compile(
            "(META-INF/versions/\\d+/)?module-info\\.class|META-INF/INDEX\\.LIST|META-INF/[^/]+\\.(SF|DSA|RSA)",
            Pattern.CASE_INSENSITIVE);

    // Without a buffer, each header field and each deflated chunk is a write system call
    private static final int OUTPUT_BUFFER_SIZE = 64 * 1024;

    private AsmJarShader() {
    }

    static AsmJarShader of() {
        return new AsmJarShader();
    }

    @Override
    public void shade(Path mainJar, Set<Path> extraJars, Path outputJar) {
        List<Path> dependencyJars = new ArrayList<>(extraJars);
        dependencyJars.remove(mainJar);
        ShadedPackages shadedPackages = ShadedPackages.ofJars(mainJar, dependencyJars);
        Relocation relocation = new Relocation(relocationPrefix(mainJar), shadedPackages);
        List<Path> jars = new ArrayList<>();
        jars.add(mainJar);
        jars.addAll(dependencyJars);
        try (OutputStream os = Files.newOutputStream(outputJar)) {
            write(relocation, manifest(mainJar, dependencyJars), jars, os);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Writes the shaded jar to the specified stream, through a buffer, and closes it.
    static void write(Relocation relocation, Manifest manifest, List<Path> jars, OutputStream output)
            throws IOException {
        try (JarOutputStream out = new JarOutputStream(new BufferedOutputStream(output, OUTPUT_BUFFER_SIZE))) {
            new Writer(out, relocation).write(manifest, jars);
        }
    }

    /*
     * Returns the path of the package receiving the relocated ones, as 'app/_shaded/': '_shaded' under the shallowest
     * package of the application.
     */
    static String relocationPrefix(Path mainJar) {
        try (JarFile jarFile = new JarFile(mainJar.toFile(), false)) {
            String rootPackage = jarFile.stream()
                    .map(JarEntry::getName)
                    .filter(name -> name.endsWith(".class"))
                    .filter(name -> !name.startsWith("META-INF/"))
                    .filter(name -> name.lastIndexOf('/') > 0)
                    .map(name -> name.substring(0, name.lastIndexOf('/')))
                    .min(Comparator.comparingInt((String pack) -> pack.split("/").length)
                            .thenComparing(Comparator.naturalOrder()))
                    .orElse("");
            return rootPackage.isEmpty() ? "_shaded/" : rootPackage + "/_shaded/";
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /*
     * The application's: the one of a dependency may hold OSGi headers.
     * 'Multi-Release: true' is added if a dependency declares it, so that the JVM uses the relocated classes of
     * META-INF/versions/<n>/. A 'Multi-Release' attribute set by the application prevails.
     */
    private static Manifest manifest(Path mainJar, List<Path> dependencyJars) {
        Manifest appManifest = readManifest(mainJar);
        if (appManifest == null) {
            throw new IllegalStateException("Cannot extract manifest from main jar " + mainJar);
        }
        JkManifest result = JkManifest.of().merge(appManifest);
        if (result.getMainAttribute(MULTI_RELEASE) == null
                && dependencyJars.stream().anyMatch(AsmJarShader::isMultiRelease)) {
            result.addMainAttribute(MULTI_RELEASE, "true");
        }
        return result.getManifest();
    }

    private static boolean isMultiRelease(Path jar) {
        Manifest manifest = readManifest(jar);
        return manifest != null && "true".equalsIgnoreCase(manifest.getMainAttributes().getValue(MULTI_RELEASE));
    }

    private static Manifest readManifest(Path jar) {
        try (JarFile jarFile = new JarFile(jar.toFile(), false)) {
            return jarFile.getManifest();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final class Writer {

        private final JarOutputStream out;

        private final Relocation relocation;

        private final Set<String> written = new HashSet<>();

        private final List<String> duplicates = new ArrayList<>();

        // Relocated service file name -> its lines
        private final Map<String, Set<String>> services = new TreeMap<>();

        Writer(JarOutputStream out, Relocation relocation) {
            this.out = out;
            this.relocation = relocation;
        }

        void write(Manifest manifest, List<Path> jars) throws IOException {
            addDirectories(MANIFEST, 0);
            putEntry(MANIFEST, 0);
            manifest.write(out);
            out.closeEntry();
            written.add(MANIFEST);

            Path mainJar = jars.get(0);
            for (Path jar : jars) {
                boolean dependencyJar = !jar.equals(mainJar);
                try (JarFile jarFile = new JarFile(jar.toFile(), false)) {
                    for (Enumeration<JarEntry> entries = jarFile.entries(); entries.hasMoreElements(); ) {
                        JarEntry entry = entries.nextElement();
                        if (dependencyJar && KBEAN_DECLARATION.equals(entry.getName())) {
                            continue;
                        }
                        if (!entry.isDirectory()) {
                            try (InputStream is = jarFile.getInputStream(entry)) {
                                addEntry(jar, entry, is);
                            }
                        }
                    }
                }
            }
            writeServices();
            if (!duplicates.isEmpty()) {
                JkLog.verbose("Shading: kept only the first of %s entries present in several jars: %s",
                        duplicates.size(), duplicates);
            }
        }

        private void addEntry(Path jar, JarEntry entry, InputStream is) throws IOException {
            String name = entry.getName();
            if (EXCLUDED.matcher(name).matches() || name.equalsIgnoreCase(MANIFEST)) {
                return;
            }
            if (isServiceFile(name)) {
                addService(name, is);
                return;
            }
            String target = relocation.relocatePath(name);
            if (written.contains(target)) {
                duplicates.add(target);
                return;
            }
            byte[] content = is.readAllBytes();
            if (name.endsWith(".class")) {
                content = relocateClass(content, jar, name);
            }
            long time = entry.getTime();
            addDirectories(target, time);
            putEntry(target, time);
            out.write(content);
            out.closeEntry();
            written.add(target);
        }

        private byte[] relocateClass(byte[] content, Path jar, String name) {
            try {
                ClassReader reader = new ClassReader(content);
                ClassWriter writer = new ClassWriter(0);
                RelocatingRemapper remapper = new RelocatingRemapper(relocation);
                reader.accept(new ClassRemapper(writer, remapper), 0);
                return remapper.changed ? writer.toByteArray() : content;
            } catch (RuntimeException e) {
                throw new IllegalStateException("Cannot relocate " + name + " of " + jar + ": " + e.getMessage(), e);
            }
        }

        private static boolean isServiceFile(String name) {
            return name.startsWith(SERVICES) && name.length() > SERVICES.length()
                    && name.indexOf('/', SERVICES.length()) < 0;
        }

        private void addService(String name, InputStream is) throws IOException {
            String service = relocation.relocateClassName(name.substring(SERVICES.length()));
            Set<String> lines = services.computeIfAbsent(SERVICES + service, key -> new LinkedHashSet<>());
            String text = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            for (String line : text.split("\\R")) {
                int commentIndex = line.indexOf('#');
                String provider = (commentIndex < 0 ? line : line.substring(0, commentIndex)).trim();
                if (!provider.isEmpty()) {
                    lines.add(relocation.relocateClassName(provider));
                }
            }
        }

        private void writeServices() throws IOException {
            for (Map.Entry<String, Set<String>> service : services.entrySet()) {
                if (service.getValue().isEmpty() || written.contains(service.getKey())) {
                    continue;
                }
                addDirectories(service.getKey(), 0);
                putEntry(service.getKey(), 0);
                out.write((String.join("\n", service.getValue()) + "\n").getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
                written.add(service.getKey());
            }
        }

        private void addDirectories(String name, long time) throws IOException {
            for (int index = name.indexOf('/'); index > 0; index = name.indexOf('/', index + 1)) {
                String directory = name.substring(0, index + 1);
                if (written.add(directory)) {
                    putEntry(directory, time);
                    out.closeEntry();
                }
            }
        }

        private void putEntry(String name, long time) throws IOException {
            JarEntry entry = new JarEntry(name);
            if (time > 0) {
                entry.setTime(time);
            }
            out.putNextEntry(entry);
        }
    }

    private static final class RelocatingRemapper extends Remapper {

        private final Relocation relocation;

        private boolean changed;

        RelocatingRemapper(Relocation relocation) {
            super(Opcodes.ASM9);
            this.relocation = relocation;
        }

        @Override
        public String map(String internalName) {
            return recordRelocation(internalName, relocation.relocatePath(internalName));
        }

        @Override
        public Object mapValue(Object value) {
            if (value instanceof String string) {
                return recordRelocation(string, relocation.relocateString(string));
            }
            return super.mapValue(value);
        }

        private String recordRelocation(String original, String relocated) {
            if (!relocated.equals(original)) {
                changed = true;
            }
            return relocated;
        }
    }

}
