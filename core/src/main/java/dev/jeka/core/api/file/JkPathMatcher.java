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

import dev.jeka.core.internal.utils.AssertUtils;

import java.nio.file.*;
import java.util.Arrays;
import java.util.Iterator;
import java.util.function.Predicate;

/**
 * An immutable {@link PathMatcher} carrying a human-readable label, that can be combined with other matchers
 * using <code>and</code>, <code>or</code> and <code>negate</code>.
 * <p>
 * Matchers are typically built from <a href="https://fossil-scm.org/home/doc/tip/www/globs.md">glob patterns</a>:
 * <ul>
 *   <li><code>JkPathMatcher.of()</code>: matches all paths.</li>
 *   <li><code>JkPathMatcher.of(boolean positive, FileSystem fileSystem, Iterable&lt;String&gt; globPatterns)</code>:
 *       includes (<code>positive</code> = <code>true</code>) or excludes (<code>positive</code> = <code>false</code>)
 *       the paths matching the glob patterns.</li>
 *   <li><code>JkPathMatcher.of(boolean positive, String... globPatterns)</code>: same as above,
 *       using the default file system.</li>
 * </ul>
 *
 * Example:
 * <pre>{@code
 * // Accepts the paths ending with ".java", in any folder ('**' crosses folder boundaries, '*' does not)
 * JkPathMatcher matcher = JkPathMatcher.of(true, "**.java");
 *
 * boolean isMatched = matcher.matches(Paths.get("src/main/MyClass.java"));  // true
 * }</pre>
 */
public final class JkPathMatcher implements PathMatcher {

    private static final String ALL_LABEL_PREFIX = "all && ";

    /**
     * A matcher accepting all paths.
     */
    public static final JkPathMatcher ACCEPT_ALL = JkPathMatcher.of();

    // --------------------- Factory methods ------------------------------------------------

    /**
     * Creates an instance wrapping the specified {@link PathMatcher}.
     */
    public static JkPathMatcher of(PathMatcher matcher) {
        return new JkPathMatcher(matcher, "?");
    }

    /**
     * Creates a matcher accepting all paths.
     */
    public static JkPathMatcher of() {
        return new JkPathMatcher(path -> true, "all");
    }

    /**
     * Creates a matcher rejecting directories.
     */
    public static JkPathMatcher ofNoDirectory(LinkOption...linkOptions) {
        return new JkPathMatcher(path -> {
            if (path.toString().equals("")) {  // In zip, Files.isDirectory(Paths.get("")) throws an Exception.
                return false;
            }
            return !Files.isDirectory(path, linkOptions);
            }, "No directories");
    }

    /**
     * @see #of(boolean, FileSystem, Iterable)
     */
    public static JkPathMatcher of(boolean positive, FileSystem fileSystem, String ... globPattern) {
        return of(positive, fileSystem, Arrays.asList(globPattern));
    }

    /**
     * Shorthand for <code>of(true, patterns)</code>.
     */
    public static JkPathMatcher of(String ... globPatterns) {
        return of(true, globPatterns);
    }

    /**
     * @see #of(boolean, FileSystem, Iterable)
     */
    public static JkPathMatcher of(boolean positive, String ... globPattern) {
        return of(positive, FileSystems.getDefault(), Arrays.asList(globPattern));
    }

    /**
     * Creates a matcher accepting or rejecting the paths that match at least one of the specified glob patterns.
     * An empty pattern list gives a matcher accepting all paths.
     * @param positive If <code>true</code>, the matcher accepts paths matching at least one of the specified patterns.
     *                 If <code>false</code>, it accepts paths matching none of the specified patterns.
     * @param fileSystem The file system providing the glob syntax (e.g. a zip file system).
     */
    public static JkPathMatcher of(boolean positive, FileSystem fileSystem, Iterable<String> globPatterns) {
        Iterator<String> it = globPatterns.iterator();
        if (!it.hasNext()) {
            return JkPathMatcher.of();
        }
        String pattern = it.next();
        PathMatcher result = path -> positive == globMatcher(fileSystem, pattern).matches(path);
        while (it.hasNext()) {
            String itPattern = it.next();
            if (positive) {
                result = new OrMatcher(result, globMatcher(fileSystem, itPattern));
            } else {
                result = new AndMatcher(result, path -> !globMatcher(fileSystem, itPattern).matches(path));
            }
        }
        String name = positive ? "in" : "out";
        return new JkPathMatcher(result, name + globPatterns);
    }

    // ---------------------------- fields and constructors

    private final PathMatcher matcher;

    private final String label;

    private JkPathMatcher(PathMatcher matcher, String label) {
        this.matcher = matcher;
        this.label = label;
    }

    @Override
    public String toString() {
        if (label.startsWith(ALL_LABEL_PREFIX)) {
            return label.substring(ALL_LABEL_PREFIX.length());
        }
        return label;
    }

    /**
     * Returns this matcher as a {@link Predicate}.
     */
    public Predicate<Path> toPredicate() {
        return matcher::matches;
    }
    // ------------------------- check methods ---------------------------

    @Override
    public boolean matches(Path path) {
        return matcher.matches(path);
    }

    // ---------------------------- adders ---------------------------------------

    /**
     * Returns a matcher accepting the paths accepted by both this matcher and the specified one.
     */
    public JkPathMatcher and(PathMatcher other) {
        if (this == ACCEPT_ALL) {
            if (other == ACCEPT_ALL.matcher || other == ACCEPT_ALL) {
                return ACCEPT_ALL;
            }
            return new JkPathMatcher(other, other.toString());
        }
        if (other == ACCEPT_ALL.matcher || other ==ACCEPT_ALL) {
            return this;
        }
        return new JkPathMatcher(new AndMatcher(this.matcher, other),
                this.label + " && " + other.toString());
    }

    /**
     * Returns a matcher accepting the paths accepted by this matcher or by the specified one.
     */
    public JkPathMatcher or(PathMatcher other) {
        AssertUtils.argument(other != null, "Combined path matcher cannot be null");
        if (this == ACCEPT_ALL || other == ACCEPT_ALL || other == ACCEPT_ALL.matcher) {
            return ACCEPT_ALL;
        }
        return new JkPathMatcher(new OrMatcher(this.matcher, other),
                this.label + " || " + other);
    }

    /**
     * Returns a matcher combining (logical AND) this matcher with the matcher created by
     * {@link #of(boolean, FileSystem, String...)}.
     */
    public JkPathMatcher and(boolean positive, FileSystem fileSystem, String ...patterns) {
        return this.and(JkPathMatcher.of(positive, fileSystem, patterns));
    }

    /**
     * Same as {@link #and(boolean, FileSystem, String...)}, using the default file system.
     */
    public JkPathMatcher and(boolean positive, String ...patterns) {
        return this.and(positive, FileSystems.getDefault(), patterns);
    }

    // --------------------------------------------- matcher

    private static PathMatcher globMatcher(FileSystem fileSystem, String pattern) {
        return fileSystem.getPathMatcher("glob:" + pattern);
    }

    private static class AndMatcher implements PathMatcher {

        private final PathMatcher pathMatcher1;
        private final PathMatcher pathMatcher2;

        public AndMatcher(PathMatcher pathMatcher1, PathMatcher pathMatcher2) {
            this.pathMatcher1 = pathMatcher1;
            this.pathMatcher2 = pathMatcher2;
        }

        @Override
        public boolean matches(Path path) {
            return pathMatcher1.matches(path) && pathMatcher2.matches(path);
        }
    }

    private static class OrMatcher implements PathMatcher {

        private final PathMatcher pathMatcher1;
        private final PathMatcher pathMatcher2;

        public OrMatcher(PathMatcher pathMatcher1, PathMatcher pathMatcher2) {
            this.pathMatcher1 = pathMatcher1;
            this.pathMatcher2 = pathMatcher2;
        }

        @Override
        public boolean matches(Path path) {
            return pathMatcher1.matches(path) || pathMatcher2.matches(path);
        }
    }

    // ------------------------------------- Other

    /**
     * Returns a matcher accepting the paths this matcher rejects, and the reverse.
     */
    public JkPathMatcher negate() {
        PathMatcher reversedMatcher = path -> !this.matcher.matches(path);
        return new JkPathMatcher(reversedMatcher, "Reverse of " + this.label);
    }

}
