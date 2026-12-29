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

package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Builds the properties of a base directory from system properties, environment variables,
 * the <code>jeka.local.properties</code> file of the build root, <code>jeka.properties</code> files and the global
 * properties file.
 */
class PropertiesHandler {

    // The properties are read several times per run: the warning on an ignored local file is logged once
    private static final Set<Path> WARNED_IGNORED_LOCAL_FILES = ConcurrentHashMap.newKeySet();

    private PropertiesHandler() {
        // Not meant to be instantiated
    }

    static JkProperties constructRunbaseProperties(Path baseDir) {
        JkProperties result = JkProperties.ofSysPropsThenEnv()
                    .withFallback(readJekaPropertiesRecursively(PathUtils.relativizeFromWorkingDir(baseDir)));
        return result.withFallback(globalProperties());
    }

    /**
     * Returns the properties used to interpret the command line and to set up engines and runbases.
     * Admin KBeans are agnostic to the current dir, so jeka.properties files are ignored for them.
     */
    static JkProperties constructProperties(Path baseDir, boolean adminMode) {
        return adminMode ? JkProperties.ofStandardProperties() : constructRunbaseProperties(baseDir);
    }

    /**
     * Reads the properties from <code>baseDir/jeka.properties</code> and from the <code>jeka.properties</code> files
     * of its ancestor directories, as long as each parent directory has one, then from the
     * <code>jeka.local.properties</code> file of the root of the build, which takes precedence over them.
     * The result does not include system, environment and global properties, but values can reference them
     * using '${xxx}'.
     * <p>
     * Each file is resolved against its own parent chain, so that a child can't alter references declared in a parent.
     */
    static JkProperties readJekaPropertiesRecursively(Path baseDir) {
        Path dir = baseDir.toAbsolutePath().normalize();
        JkProperties localProps = readLocalProperties(dir);
        return localProps.withFallback(readJekaPropertiesRecursively(dir, true, localProps));
    }

    /**
     * Returns the root of the build containing the specified directory: the topmost directory of the chain of
     * <code>jeka.properties</code> files, or the directory itself when its parent has none.
     */
    static Path buildRoot(Path baseDir) {
        Path result = baseDir.toAbsolutePath().normalize();
        Path parent = result.getParent();
        while (!isDeclaredRoot(result) && parent != null && Files.exists(parent.resolve(JkLocator.PROPERTIES_FILE))) {
            result = parent;
            parent = result.getParent();
        }
        return result;
    }

    // The jeka.local.properties file of the build root. Its values can reference system properties, environment
    // variables, its own properties and global properties.
    private static JkProperties readLocalProperties(Path baseDir) {
        Path root = buildRoot(baseDir);
        if (!root.equals(baseDir) && JkLog.isVerbose()
                && Files.exists(baseDir.resolve(JkConstants.LOCAL_PROPERTIES_FILE))
                && WARNED_IGNORED_LOCAL_FILES.add(baseDir)) {
            JkLog.warn("%s ignored: only the one of the build root (%s) is read.",
                    baseDir.resolve(JkConstants.LOCAL_PROPERTIES_FILE), root);
        }
        Path file = root.resolve(JkConstants.LOCAL_PROPERTIES_FILE);
        if (!Files.exists(file)) {
            return JkProperties.of();
        }
        Map<String, String> rawProps = readRawProps(file);
        rawProps = root.equals(baseDir) ? mergeUnderscore(rawProps) : withoutUnderscoreProps(rawProps);
        rawProps = resolvePlus(rawProps, JkProperties.of());
        return interpolate(file, rawProps, JkProperties.of(), JkProperties.of());
    }

    private static JkProperties readJekaPropertiesRecursively(Path baseDir, boolean origin, JkProperties localProps) {
        Path file = baseDir.resolve(JkLocator.PROPERTIES_FILE);
        Map<String, String> rawProps = Files.exists(file) ? readRawProps(file) : new HashMap<>();
        boolean declaredRoot = isDeclaredRoot(rawProps);
        rawProps = origin ? mergeUnderscore(rawProps) : withoutUnderscoreProps(rawProps);

        // Stop if this dir is declared as a build root (jeka.root=true), or if parent dir has no jeka.properties file
        JkProperties parentProps = JkProperties.of();
        Path parentDir = baseDir.getParent();
        if (!declaredRoot && parentDir != null && Files.exists(parentDir.resolve(JkLocator.PROPERTIES_FILE))) {
            parentProps = readJekaPropertiesRecursively(parentDir, false, localProps);
        }
        rawProps = resolvePlus(rawProps, parentProps);  // with no parent, '+my.prop' is read as 'my.prop'
        return interpolate(file, rawProps, localProps, parentProps).withFallback(parentProps);
    }

    // References are resolved from system properties, environment variables, 'overrides' (the local properties),
    // the file's own properties, its parents', then global properties.
    private static JkProperties interpolate(Path file, Map<String, String> rawProps, JkProperties overrides,
                                            JkProperties parentProps) {
        if (rawProps.isEmpty()) {
            return JkProperties.of();
        }
        String source = JkProperties.ofFile(file).getSource();
        JkProperties context = JkProperties.ofSysPropsThenEnv()
                .withFallback(overrides)
                .withFallback(JkProperties.ofMap(source, rawProps))
                .withFallback(parentProps)
                .withFallback(globalProperties());
        Map<String, String> result = new HashMap<>();
        rawProps.forEach((key, value) -> result.put(key, StringUtils.interpolate(value, token -> {
            String tokenValue = StringUtils.resolveReference(token, context::get);
            if (tokenValue == null) {
                throw new IllegalArgumentException(String.format(
                        "Property '%s' references '${%s}' which is not defined (from %s).", key, token, source));
            }
            return tokenValue;
        })));
        return JkProperties.ofMap(source, result);
    }

    private static JkProperties globalProperties() {
        Path globalPropertiesFile = JkLocator.getGlobalPropertiesFile();
        return Files.exists(globalPropertiesFile) ? JkProperties.ofFile(globalPropertiesFile) : JkProperties.of();
    }

    // True if the jeka.properties file of the directory declares 'jeka.root=true'.
    private static boolean isDeclaredRoot(Path dir) {
        Path file = dir.resolve(JkLocator.PROPERTIES_FILE);
        return Files.exists(file) && isDeclaredRoot(readRawProps(file));
    }

    // Read in the file itself, with or without '_': the property is never inherited.
    private static boolean isDeclaredRoot(Map<String, String> rawProps) {
        String value = rawProps.getOrDefault(JkConstants.JEKA_ROOT_PROP, rawProps.get("_" + JkConstants.JEKA_ROOT_PROP));
        return value != null && "true".equalsIgnoreCase(value.trim());
    }

    private static Map<String, String> readRawProps(Path file) {
        Properties properties = new Properties();
        try (InputStream is = Files.newInputStream(file)) {
            properties.load(is);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, String> result = new HashMap<>();
        properties.stringPropertyNames().forEach(name -> result.put(name, properties.getProperty(name)));
        return result;
    }

    private static Map<String, String> mergeUnderscore(Map<String, String> props) {
        Map<String, String> result = withoutUnderscoreProps(props);
        props.forEach((key, value) -> {
            if (key.startsWith("_") && !key.substring(1).trim().isEmpty()) {
                result.put(key.substring(1), value);
            }
        });
        return result;
    }

    private static Map<String, String> withoutUnderscoreProps(Map<String, String> props) {
        Map<String, String> result = new HashMap<>();
        props.forEach((key, value) -> {
            if (!key.startsWith("_")) {
                result.put(key, value);
            }
        });
        return result;
    }

    private static Map<String, String> resolvePlus(Map<String, String> props, JkProperties parentProps) {
        Map<String, String> result = new HashMap<>();
        props.forEach((key, value) -> {
            if (!key.startsWith("+")) {
                result.putIfAbsent(key, value);
            } else {
                String propName = key.substring(1);
                String parentValue = parentProps.get(propName);
                result.put(propName, StringUtils.isBlank(parentValue) ? value : parentValue + " " + value);
            }
        });
        return result;
    }
}
