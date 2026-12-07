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

package dev.jeka.core.api.file;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsString;

import java.nio.charset.StandardCharsets;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Copies resource files to a target folder (generally the class folder), optionally replacing tokens
 * on the way (interpolation). A token is any string, typically formatted as <code>${tokenName}</code>.<br/>
 * Each set of token values can be restricted to the files matching a given path matcher.
 *
 * @author Jerome Angibaud
 */
public final class JkResourceProcessor {

    private final List<JkInterpolator> interpolators = new LinkedList<>();

    // Charset for interpolation
    private Charset interpolationCharset = StandardCharsets.UTF_8;

    private JkResourceProcessor() {

    }

    /**
     * Applies the specified consumer to this object.
     */
    public JkResourceProcessor apply(Consumer<JkResourceProcessor> consumer) {
        consumer.accept(this);
        return this;
    }

    /**
     * Creates a resource processor with no interpolation.
     */
    public static JkResourceProcessor of() {
        return new JkResourceProcessor();
    }

    /**
     * Adds the specified interpolators to this resource processor.
     */
    public JkResourceProcessor addInterpolators(Iterable<JkInterpolator> interpolators) {
        JkUtilsIterable.addAllWithoutDuplicate(this.interpolators, interpolators);
        return this;
    }

    /**
     * @see #addInterpolators(Iterable)
     */
    public JkResourceProcessor addInterpolators(JkInterpolator ... interpolators) {
        return addInterpolators(Arrays.asList(interpolators));
    }

    /**
     * Adds an interpolation of the specified token values, applied to the files matching the specified matcher.
     * The matcher is tested against paths relative to the resource root.
     */
    public JkResourceProcessor addInterpolator(PathMatcher pathMatcher, Map<String, String> keyValues) {
        return addInterpolators(JkInterpolator.of(pathMatcher, keyValues));
    }

    /**
     * Same as {@link #addInterpolator(PathMatcher, Map)}, the files being selected by the specified glob pattern.
     */
    public JkResourceProcessor addInterpolator(String acceptPattern, Map<String, String> keyValues) {
        return addInterpolator(JkPathMatcher.of(true, acceptPattern), keyValues);
    }

    /**
     * Same as {@link #addInterpolator(PathMatcher, Map)}, applied to all files.
     */
    public JkResourceProcessor addInterpolator(Map<String, String> keyValues) {
        return addInterpolator(JkPathMatcher.ACCEPT_ALL,  keyValues);
    }

    /**
     * Same as {@link #addInterpolator(String, Map)}, the token values being given as
     * <code>key1, value1, key2, value2, ...</code>.
     */
    public JkResourceProcessor addInterpolator(String acceptPattern, String... keyValues) {
        return addInterpolator(acceptPattern, JkUtilsIterable.mapOfAny((Object[]) keyValues));
    }

    /**
     * Adds an interpolation of the specified token values, applied to all files.
     * @param keyValues A sequence of keys and values, as <code>key1, value1, key2, value2, ...</code>
     */
    public JkResourceProcessor addInterpolation(String... keyValues) {
        return addInterpolator(JkPathMatcher.ACCEPT_ALL, JkUtilsIterable.mapOfAny((Object[]) keyValues));
    }

    /**
     * Returns the charset used to read and write the interpolated files.
     */
    public Charset getInterpolationCharset() {
        return interpolationCharset;
    }

    /**
     * Sets the charset used to read and write the interpolated files. Files with no token to replace are
     * copied as is.
     */
    public JkResourceProcessor setInterpolationCharset(Charset interpolationCharset) {
        JkUtilsAssert.argument(interpolationCharset != null, "interpolation charset cannot be null.");
        this.interpolationCharset = interpolationCharset;
        return this;
    }

    /**
     * Same as {@link #generate(JkPathTreeSet, Path)}, for a single resource directory.
     */
    public void generate(Path resourceDir, Path outputDir) {
        generate(JkPathTreeSet.ofRoots(resourceDir), outputDir);
    }

    /**
     * Processes the resources: copies the files of the specified trees to the output directory, keeping their
     * relative paths and replacing the tokens defined by the interpolators.
     */
    public void generate(JkPathTreeSet resourceTrees, Path outputDir) {
        Path relativeOutputDir = JkUtilsPath.relativizeFromWorkingDir(outputDir);
        boolean hasResourceFiles  = resourceTrees.count(1, false) > 0;
        if (!hasResourceFiles) {
            JkLog.verbose("No resources to process");
            return;
        }
        JkLog.verbose("Copy resource files to %s", relativeOutputDir);
        for (final JkPathTree resourceTree : resourceTrees.toList()) {
            final AtomicInteger count = new AtomicInteger(0);
            if (!resourceTree.exists()) {
                continue;
            }
            resourceTree.stream().forEach(path -> {
                final Path relativePath = resourceTree.getRoot().relativize(path);
                final Path out = outputDir.resolve(relativePath);
                final Map<String, String> data = JkInterpolator.of(relativePath.toString(),
                        interpolators);
                if (Files.isDirectory(path)) {
                    JkUtilsPath.createDirectories(out);
                } else {
                    JkPathFile.of(path).copyReplacingTokens(out, data, interpolationCharset);
                    count.incrementAndGet();
                }
            });
            JkLog.verbose("%s processed", JkUtilsString.pluralize(count.get(), "file"));
        }
    }

    /**
     * Defines token values to interpolate (replacing each key with its value), and the files to apply them to.
     * Keys are generally formatted as <code>${keyName}</code> but can be of any form.
     */
    public static class JkInterpolator {

        private final Map<String, String> keyValues;

        private final PathMatcher matcher;

        private JkInterpolator(PathMatcher matcher, Map<String, String> keyValues) {
            super();
            this.keyValues = keyValues;
            this.matcher = matcher;
        }

        /**
         * Creates an interpolator replacing the specified keys with their values, in the files matched by the
         * specified matcher.
         */
        public static JkInterpolator of(PathMatcher pathMatcher, Map<String, String> keyValues) {
            return new JkInterpolator(pathMatcher, keyValues);
        }

        /**
         * Creates an interpolator replacing the specified keys with their values, in all files.
         */
        public static JkInterpolator of(Map<String, String> keyValues) {
            return of(JkPathMatcher.of(), keyValues);
        }

        /**
         * Creates an interpolator replacing nothing, in all files.
         */
        public static JkInterpolator of() {

            return of(JkPathMatcher.of(), Collections.emptyMap());
        }

        /**
         * Returns a copy of this {@link JkInterpolator} but adding key values to interpolate.
         */
        public JkInterpolator and(String key, String value, String... others) {
            final Map<String, String> map = JkUtilsIterable.mapOf(key, value, (Object[]) others);
            map.putAll(keyValues);
            return new JkInterpolator(this.matcher, map);
        }

        private static Map<String, String> of(String path,
                                              Iterable<JkInterpolator> interpolators) {
            final Map<String, String> result = new HashMap<>();
            for (final JkInterpolator interpolator : interpolators) {
                if (interpolator.matcher.matches(Paths.get(path))) {
                    result.putAll(interpolator.keyValues);
                }
            }
            return result;
        }

    }

}
