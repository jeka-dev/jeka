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

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Supplier;

/**
 * Provides a view on the files and sub-folders of a directory. A
 * <code>JkPathTree</code> may have include/exclude filters to select the files it contains.<br/>
 * The files <i>contained</i> in a {@link JkPathTree} are all the files of its root directory
 * and subdirectories that match its filter.
 * <p>
 * Path matchers generally rely on <a href="https://fossil-scm.org/home/doc/tip/www/globs.md">glob patterns</a>.
 *
 * @author Jerome Angibaud
 * <p>
 * Immutable: a value object, whose <code>with…</code> and <code>and…</code> methods return a new instance
 * (see {@linkplain dev.jeka.core.api the rule of the API}).
 */
public class JkPathTree extends JkAbstractPathTree<JkPathTree> {

    /**
     * Creates a tree with the specified root directory and filter.
     */
    protected JkPathTree(Path rootDir, JkPathMatcher matcher) {
        super(() -> rootDir, matcher);
    }

    /**
     * Creates a {@link JkPathTree} having the specified root directory and no filter.
     */
    public static JkPathTree of(Path rootDir) {
        return new JkPathTree(rootDir, JkPathMatcher.ACCEPT_ALL);
    }

    /**
     * Same as {@link #of(Path)}, specifying the root dir as a string.
     */
    public static JkPathTree of(String rootDir) {
        return of(Paths.get(rootDir));
    }

    @Override
    protected JkPathTree newInstance(Supplier<Path> pathSupplier, JkPathMatcher pathMatcher) {
        return new JkPathTree(pathSupplier.get(), pathMatcher);
    }

    @Override
    protected JkPathTree withRoot(Path newRoot) {
        return newInstance(() -> newRoot, this.getMatcher());
    }

    /**
     * Returns a {@link JkPathTreeSet} containing this tree as its single
     * element.
     */
    public JkPathTreeSet toSet() {
        return JkPathTreeSet.of(this);
    }


}
