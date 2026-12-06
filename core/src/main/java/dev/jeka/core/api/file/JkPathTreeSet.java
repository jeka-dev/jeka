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
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsSystem;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * An immutable, ordered set of {@link JkPathTree}s, standing for several directory trees or zip file trees.
 * Most operations of {@link JkPathTree} are available here and apply to every tree of the set.
 * <p>
 * Path matchers generally rely on <a href="https://fossil-scm.org/home/doc/tip/www/globs.md">glob patterns</a>.
 */
public final class JkPathTreeSet {

    private final List<JkPathTree> pathTrees;

    private JkPathTreeSet(List<JkPathTree> dirs) {
        if (dirs == null) {
            throw new IllegalArgumentException("dirs can't be null.");
        }
        this.pathTrees = Collections.unmodifiableList(dirs);
    }

    /**
     * Creates a {@link JkPathTreeSet} from an iterable of {@link JkPathTree}.
     */
    public static JkPathTreeSet of(Iterable<JkPathTree> dirs) {
        return new JkPathTreeSet(JkUtilsIterable.listOf(dirs));
    }

    /**
     * Creates an empty {@link JkPathTreeSet}.
     */
    public static JkPathTreeSet ofEmpty() {
        return new JkPathTreeSet(Collections.emptyList());
    }

    /**
     * Creates a {@link JkPathTreeSet} from the specified {@link JkPathTree}s.
     */
    public static JkPathTreeSet of(JkPathTree... trees) {
        return new JkPathTreeSet(Arrays.asList(trees));
    }

    /**
     * Creates a {@link JkPathTreeSet} made of one unfiltered tree per specified folder.
     */
    public static JkPathTreeSet ofRoots(Path... folders) {
        final List<JkPathTree> dirs = new ArrayList<>(folders.length);
        for (final Path folder : folders) {
            dirs.add(JkPathTree.of(folder));
        }
        return new JkPathTreeSet(dirs);
    }

    /**
     * Same as {@link #ofRoots(Path...)}, specifying the folders as strings.
     */
    public static JkPathTreeSet ofRoots(String folder, String... folders) {
        return ofRoots(JkUtilsIterable.listOf1orMore(folder, folders).stream()
                .map(Paths::get).toArray(Path[]::new));
    }

    /**
     * Same as {@link #ofRoots(Path...)}, specifying the folders as a list.
     */
    public static JkPathTreeSet ofRoots(List<Path> paths) {
        return ofRoots(paths.toArray(new Path[0]));
    }

    // -------------------------- additional elements in set ----------------------------------

    /**
     * Returns a {@link JkPathTreeSet} made of the trees of this set followed by the specified trees.
     */
    public JkPathTreeSet and(JkPathTree... trees) {
        final List<JkPathTree> list = new LinkedList<>(this.pathTrees);
        list.addAll(Arrays.asList(trees));
        return new JkPathTreeSet(list);
    }

    /**
     * Returns a {@link JkPathTreeSet} made of the trees of this set followed by one unfiltered tree per
     * specified folder.
     */
    public JkPathTreeSet and(Path... folders) {
        final List<JkPathTree> dirs = new ArrayList<>(folders.length);
        for (final Path folder : folders) {
            dirs.add(JkPathTree.of(folder));
        }
        return this.and(dirs.toArray(new JkPathTree[folders.length]));
    }

    /**
     * Returns a {@link JkPathTreeSet} made of the trees of this set followed by the trees of the specified sets.
     */
    public JkPathTreeSet and(JkPathTreeSet... otherDirSets) {
        final List<JkPathTree> list = new LinkedList<>(this.pathTrees);
        for (final JkPathTreeSet otherDirSet : otherDirSets) {
            list.addAll(otherDirSet.pathTrees);
        }
        return new JkPathTreeSet(list);
    }

    // ------------------------ additional filters -------------------------------------------

    /**
     * Returns a copy of this set where the filter of each tree is combined (logical AND) with the specified matcher.
     */
    public JkPathTreeSet andMatcher(PathMatcher matcher) {
        final List<JkPathTree> list = new LinkedList<>();
        for (final JkPathTree tree : this.pathTrees) {
            list.add(tree.andMatcher(matcher));
        }
        return new JkPathTreeSet(list);
    }

    // ------------------------- Replacing filter ----------------------------------

    /**
     * Returns a copy of this set where the filter of each tree is replaced by the specified matcher.
     */
    public JkPathTreeSet withMatcher(PathMatcher matcher) {
        final List<JkPathTree> list = new LinkedList<>();
        for (final JkPathTree tree : this.pathTrees) {
            list.add(JkPathTree.of(tree.getRoot()).withMatcher(JkPathMatcher.of(matcher)));
        }
        return new JkPathTreeSet(list);
    }

    // ---------------------------- iterate over files -----------------------------------

    /**
     * Returns the files of all the trees of this set, in tree order. Directories are excluded.
     */
    public List<Path> getFiles() {
        final LinkedList<Path> result = new LinkedList<>();
        for (final JkPathTree dirView : this.pathTrees) {
            if (dirView.exists()) {
                result.addAll(dirView.getFiles());
            }
        }
        return result;
    }

    /**
     * Same as {@link #getFiles()}, but each path is relative to the root of its tree.
     */
    public List<Path> getRelativeFiles() {
        final LinkedList<Path> result = new LinkedList<>();
        for (final JkPathTree dir : this.pathTrees) {
            if (dir.exists()) {
                dir.getFiles().forEach(file -> result.add(dir.getRoot().relativize(file)));
            }
        }
        return result;
    }

    /**
     * Returns the existing files located at the specified path, relative to the root of each tree.
     * The tree filters are not applied.
     */
    public List<Path> getExistingFiles(String relativePath) {
        List<Path> result = new LinkedList<>();
        for (JkPathTree pathTree : this.pathTrees) {
            Path candidate = pathTree.get(relativePath);
            if (Files.exists(candidate)) {
                result.add(candidate);
            }
        }
        return result;
    }

    // ----------------------- write out ---------------------------------------------

    /**
     * Zips the content of all the trees of this set into the specified zip file.
     * @see JkPathTree#zipTo(Path)
     */
    public JkPathTreeSet zipTo(Path dir) {
        this.pathTrees.forEach(tree -> tree.zipTo(dir));
        return this;
    }

    /**
     * Copies the files of all the trees of this set to the specified directory.
     * @see JkPathTree#copyTo(Path, CopyOption...)
     */
    public JkPathTreeSet copyTo(Path dir, CopyOption... copyOptions) {
        this.pathTrees.forEach(tree -> tree.copyTo(dir, copyOptions));
        return this;
    }


    // -------------------------------------- iterates over trees ----------------------

    /**
     * Returns the {@link JkPathTree}s of this {@link JkPathTreeSet}.
     */
    public List<JkPathTree> toList() {
        return pathTrees;
    }

    /**
     * Returns the root of each tree of this set: a directory, or an entry within a zip file.
     */
    public List<Path> getRootDirsOrZipFiles() {
        final List<Path> result = new LinkedList<>();
        for (final JkPathTree tree : pathTrees) {
            result.add(tree.getRoot());
        }
        return result;
    }

    // ------------------ Misc -----------------------------------------

    /**
     * Returns <code>true</code> if no tree of this set has an existing root.
     */
    public boolean hasNoExistingRoot() {
        for (final JkPathTree tree : pathTrees) {
            if (tree.exists()) {
                return false;
            }
        }
        return true;
    }

    /**
     * @see JkPathTree#resolvedTo(Path)
     */
    public JkPathTreeSet resolvedTo(Path newRoot) {
        List<JkPathTree> trees = new LinkedList<>();
        this.toList().forEach(tree -> trees.add(tree.resolvedTo(newRoot)));
        return JkPathTreeSet.of(trees);
    }

    /**
     * Counts the files of all the trees, up to the specified max.
     * @see JkPathTree#count(int, boolean)
     */
    public int count(int max, boolean includeFolder) {
        int result = 0;
        for (final JkPathTree dirView : pathTrees) {
            result += dirView.count(max - result, includeFolder);
        }
        return result;
    }

    /**
     * Returns <code>true</code> if at least one tree of this set contains a file (directories excluded).
     */
    public boolean containFiles() {
        return count(1, false) > 0;
    }

    /**
     * Returns a set where the trees having the same root are merged into a single tree, whose filter accepts
     * what any of the merged filters accepts (logical OR).
     */
    public JkPathTreeSet mergeDuplicateRoots() {
        List<JkPathTree> result = new ArrayList<>();
        for (JkPathTree tree : pathTrees) {
            Path root = tree.getRoot();
            boolean found = false;
            for (int i = 0; i < result.size(); i++) {
                JkPathTree resultTree = result.get(i);
                if (root.equals(resultTree.getRoot())) {
                    result.remove(i);
                    found = true;
                    JkPathMatcher pathMatcher = resultTree.getMatcher().or(tree.getMatcher());
                    resultTree = resultTree.withMatcher(pathMatcher);
                    result.add(i, resultTree);
                    break;
                }
            }
            if (!found) {
                result.add(tree);
            }
        }
        return JkPathTreeSet.of(result);
    }

    @Override
    public String toString() {
        return this.pathTrees.toString();
    }

    @Override
    public int hashCode() {
        final int prime = 31;
        int result = 1;
        result = prime * result + ((pathTrees == null) ? 0 : pathTrees.hashCode());
        return result;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (obj == null) {
            return false;
        }
        if (getClass() != obj.getClass()) {
            return false;
        }
        final JkPathTreeSet other = (JkPathTreeSet) obj;
        if (pathTrees == null) {
            return other.pathTrees == null;
        } else return pathTrees.equals(other.pathTrees);
    }

    /**
     * Same as {@link JkPathTree#watch(long, AtomicBoolean, Consumer)}, watching all the trees of this set.
     */
    public void watch(long millis, AtomicBoolean run, Consumer<List<JkAbstractPathTree.FileChange>> fileChangeConsumer)  {
        try(WatchService watchService = FileSystems.getDefault().newWatchService()) {
            List<WatchKey> watchKeys = this.pathTrees.stream()
                    .filter(tree -> Files.isDirectory(tree.getRoot()))
                    .flatMap(tree -> tree.getWatchKeys(watchService).stream())
                    .collect(Collectors.toCollection(LinkedList::new));
            while (run.get()) {
                JkUtilsSystem.sleep(millis);
                List<JkAbstractPathTree.FileChange> fileChanges = this.pathTrees.stream()
                        .flatMap(tree -> tree.getFileChanges(watchService, watchKeys).stream())
                        .collect(Collectors.toList());
                if (!fileChanges.isEmpty()) {
                    JkLog.verbose("File change detected : %s", fileChanges);
                    fileChangeConsumer.accept(fileChanges);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Same as {@link #watch(long, AtomicBoolean, Consumer)} but running the specified runnable on file changes.
     */
    public void watch(long millis, AtomicBoolean run, Runnable runnable) {
        watch(millis, run, cf -> runnable.run());
    }

    /**
     * Same as {@link #watch(long, AtomicBoolean, Runnable)} but running indefinitely.
     */
    public void watch(long millis, Runnable runnable) {
        watch(millis, new AtomicBoolean(true), cf -> runnable.run());
    }

    /**
     * Computes the checksum of the files of these trees, as {@link JkPathTree#checksum(String)} does for one tree,
     * in the order of the trees. Use it to skip work when its inputs, spread over several dirs, are unchanged.
     *
     * @param algorithm algorithm used to produce checksum, such as MD5 or SHA-256.
     * @return the checksum, encoded in Base64.
     * @see JkPathTree#checksum(String)
     */
    public String checksum(String algorithm) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance(algorithm);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
        this.pathTrees.forEach(pathTree -> {
            pathTree.updateDigest(digest);
            digest.update((byte) 1);   // separates the trees
        });
        return Base64.getEncoder().encodeToString(digest.digest());
    }
}
