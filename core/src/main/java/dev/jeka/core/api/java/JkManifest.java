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


import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.file.JkZipTree;
import dev.jeka.core.api.system.JkInfo;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.ThrowableUtils;

import java.time.ZoneId;
import java.io.*;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.Attributes.Name;
import java.util.jar.Manifest;


/**
 * Wrapper around a {@link Manifest}, providing methods to read, fill, merge and write jar manifests.
 *
 * @author Jerome Angibaud
 * <p>
 * Mutable: a build-structure object, configured in place with its <code>set…</code> and <code>add…</code> methods,
 * which return this object (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public final class JkManifest{

    /**
     * The standard path of the manifest file, relative to the archive root.
     */
    public static final String STANDARD_LOCATION = "META-INF/MANIFEST.MF";

    /**
     * Attribute name for the JDK that was running while building this manifest.
     */
    public static final String BUILD_JDK = "Build-Jdk";

    /**
     * Attribute name for the time this manifest was built.
     */
    public static final String BUILD_TIME = "Build-Time";

    /**
     * Attribute name for the software that has created this manifest. Normally "JeKa" followed by its
     * version.
     */
    public static final String CREATED_BY = "Created-By";

    /**
     * Attribute name for the user who has created this manifest. Normally the value of the
     * <code>user.name</code> property.
     */
    private static final String BUILT_BY = "Built-By";

    /**
     * Attribute name for the title of the implementation.
     */
    public static final String IMPLEMENTATION_TITLE = "Implementation-Title";

    /**
     * Attribute name for the version of the implementation.
     */
    public static final String IMPLEMENTATION_VERSION = "Implementation-Version";

    /**
     * Attribute name for the vendor of the implementation.
     */
    public static final String IMPLEMENTATION_VENDOR = "Implementation-Vendor";

    private Manifest manifest;

    private JkManifest() {
        this.manifest = new Manifest();
        this.manifest.getMainAttributes().putValue(Name.MANIFEST_VERSION.toString(), "1.0");
    }

    /**
     * Creates a JkManifest holding only the <code>Manifest-Version</code> attribute.
     */
    public static JkManifest of() {
        return new JkManifest();
    }

    /**
     * Returns the underlying JDK {@link Manifest} object.
     */
    public Manifest getManifest() {
        return manifest;
    }

    /**
     * Replaces the underlying {@link Manifest} with the specified one.
     */
    public JkManifest set(Manifest manifest) {
        this.manifest = manifest;
        return this;
    }

    /**
     * Creates a {@link JkManifest} read from the manifest file at the specified path.
     */
    public static JkManifest ofFile(Path file) {
        return of().set(read(file));
    }

    /**
     * Creates a {@link JkManifest} read from the manifest of the specified jar.
     *
     * @throws IllegalArgumentException if the jar has no manifest.
     */
    public static JkManifest ofJar(Path jar) {
        try (JkZipTree jarTree = JkZipTree.of(jar)) {
            Path manifestFile = jarTree.get(STANDARD_LOCATION);
            if (!Files.exists(manifestFile)) {
                throw new IllegalArgumentException("File " + jar + " does not contains " + STANDARD_LOCATION + " entry.");
            }
            return ofFile(manifestFile);
        }
    }

    /**
     * Creates a {@link JkManifest} read from the specified input stream.
     */
    public static JkManifest ofInputStream(InputStream inputStream) {
        return of().set(read(inputStream));
    }

    /**
     * Creates a {@link JkManifest} read from the manifest of the jar the specified class belongs to.
     * If the class is not in a jar, the first manifest found by the class loader of the class is used.
     */
    public static JkManifest ofClass(Class<?> clazz) {
        String className = clazz.getSimpleName() + ".class";
        String classPath = clazz.getResource(className).toString();
        if (!classPath.startsWith("jar")) {
            return ofInputStream(clazz.getClassLoader().getResourceAsStream(STANDARD_LOCATION));
        }
        String manifestPath = classPath.substring(0, classPath.lastIndexOf("!") + 1) + "/" + STANDARD_LOCATION;
        try {
            return ofInputStream(new URL(manifestPath).openStream());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Adds the specified attribute to the main section, replacing any previous value.
     */
    public JkManifest addMainAttribute(Name key, String value) {
        this.manifest.getMainAttributes().putValue(key.toString(), value);
        return this;
    }

    /**
     * @see #addMainAttribute(Name, String)
     */
    public JkManifest addMainAttribute(String key, String value) {
        this.manifest.getMainAttributes().putValue(key, value);
        return this;
    }

    /**
     * Adds the 'Main-Class' attribute to this manifest. Does nothing if the value is <code>null</code>.
     */
    public JkManifest addMainClass(String value) {
        if (value != null) {
            addMainAttribute(Name.MAIN_CLASS, value);
        }
        return this;
    }

    /**
     * Adds the <i>Implementation-*</i> attributes: title and vendor from the module id, if not <code>null</code>,
     * and version, if specified.
     */
    public JkManifest addImplementationInfo(JkModuleId moduleId, JkVersion version) {
        if (moduleId != null) {
            this.addMainAttribute(JkManifest.IMPLEMENTATION_TITLE, moduleId.getName());
            this.addMainAttribute(JkManifest.IMPLEMENTATION_VENDOR, moduleId.getGroup());
        }
        if (!version.isUnspecified()) {
            this.addMainAttribute(JkManifest.IMPLEMENTATION_VERSION, version.getValue());
        }
        return this;
    }

    /**
     * Adds build information: {@link #CREATED_BY}, <code>Built-By</code>, {@link #BUILD_JDK}
     * and {@link #BUILD_TIME}.
     */
    public JkManifest addBuildInfo() {
        return this
                .addMainAttribute(CREATED_BY, "JeKa " + JkInfo.getJekaVersion())
                .addMainAttribute(BUILT_BY, System.getProperty("user.name"))
                .addMainAttribute(BUILD_JDK, System.getProperty("java.vendor") + " " + System.getProperty("java.version"))
                .addMainAttribute(BUILD_TIME, ZonedDateTime.now(ZoneId.systemDefault()).toString());
    }

    /**
     * Returns the value of the main attribute having the specified name.
     */
    public String getMainAttribute(String key) {
        return this.getManifest().getMainAttributes().getValue(key);
    }

    /**
     * Returns the value of the main attribute having the specified name.
     */
    public String getMainAttribute(Name name) {
        return this.getManifest().getMainAttributes().getValue(name);
    }

    /**
     * Adds the attributes of the specified manifest to this one. When an attribute exists in both, the value of the
     * specified manifest prevails.
     */
    public JkManifest merge(Manifest other) {
        final Map<String, Attributes> otherEntryAttributes = other.getEntries();
        for (final Map.Entry<String, Attributes> otherEntry : otherEntryAttributes.entrySet()) {
            final Attributes otherAttributes = otherEntry.getValue();
            final Attributes attributes = this.manifest.getEntries()
                    .computeIfAbsent(otherEntry.getKey(), key -> new Attributes());
            merge(attributes, otherAttributes);

        }
        merge(this.manifest.getMainAttributes(), other.getMainAttributes());
        return this;
    }

    /**
     * Writes this manifest at the standard place (META-INF/MANIFEST.MF) of the
     * specified directory.
     */
    public void writeToStandardLocation(Path classDir) {
        writeTo(classDir.resolve(STANDARD_LOCATION));
    }

    private static void merge(Attributes attributes, Attributes others) {
        for (final Map.Entry<?, ?> entry : others.entrySet()) {
            attributes.putValue(entry.getKey().toString(), entry.getValue().toString());
        }
    }

    private static Manifest read(Path file) {
        AssertUtils.argument(Files.exists(file), "%s", file.normalize() + " not found.");
        AssertUtils.argument(Files.isRegularFile(file), "%s", file.normalize() + " is directory : need file.");
        final Manifest manifest = new Manifest();
        try (InputStream is = Files.newInputStream(file)){
            manifest.read(is);
            return manifest;
        } catch (final IOException e) {
            throw ThrowableUtils.unchecked(e);
        }
    }

    private static Manifest read(InputStream inputStream) {
        final Manifest manifest = new Manifest();
        try {
            manifest.read(inputStream);
            return manifest;
        } catch (final IOException e) {
            throw ThrowableUtils.unchecked(e);
        }
    }

    /**
     * Writes this manifest to the specified file, creating it if needed.
     */
    public void writeTo(Path file) {
        PathUtils.createFileSafely(file);
        try (OutputStream outputStream = Files.newOutputStream(file)) {
            manifest.write(outputStream);
        } catch (final IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Returns this manifest as it would be written to a file.
     */
    public String asString() {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            manifest.write(baos);
            return baos.toString("UTF-8");
        } catch (final IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Same as {@link #asString()}, without the trailing empty line.
     */
    public String asTrimmedString() {
        String manifestText = asString();
        int lastBr = manifestText.lastIndexOf("\n");
        if (lastBr != -1) {
            manifestText = manifestText.substring(0, lastBr-1);
        }
        return manifestText;
    }

    /**
     * Returns <code>true</code> if this manifest has no entry or has only
     * "Manifest-Version" entry.
     */
    public boolean isEmpty() {
        final Attributes mainAttributes = manifest.getMainAttributes();
        if (mainAttributes.size() > 1) {
            return false;
        }
        if (mainAttributes.size() == 1
                && !mainAttributes.containsKey(Attributes.Name.MANIFEST_VERSION)) {
            return false;
        }
        return manifest.getEntries().size() == 0;
    }

}
