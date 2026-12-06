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

package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.java.JkJavaProcess;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsPath;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * A dependency on computed resources: a {@link JkFileDependency} on files that might not
 * exist at build time and have to be generated. Instances of this class generate the missing files. <p>
 *
 * Computed dependencies are created from the expected files and a {@link Runnable} that
 * generates them when one is missing. <p>
 *
 * This simple mechanism is quite powerful, as the runnable can be anything, such as a Maven or an Ant build
 * of another project, a JeKa build of another project, ... <p>
 *
 * This is the way to create multi-project (and multi-technology) builds.
 */
public class JkComputedDependency implements JkFileDependency {

    protected final Runnable runnable;

    protected final Iterable<Path> files;

    private final Path ideProjectDir; // Helps to generate ide metadata

    /**
     * Constructs a computed dependency on the specified files and the specified {@link Runnable} to run for
     * generating them.
     */
    protected JkComputedDependency(Runnable runnable, Path ideProjectBaseDir, Iterable<Path> files)  {
        super();
        this.runnable = runnable;
        this.files = files;
        this.ideProjectDir = ideProjectBaseDir;
    }

    /**
     * Creates a computed dependency on the specified files and the {@link JkProcess} to run for
     * generating them.
     */
    public static JkComputedDependency of(final JkProcess process, Path... files) {
        final List<Path> fileSet = JkUtilsIterable.listWithoutDuplicateOf(Arrays.asList(files));
        final Runnable runnable = new Runnable() {

            @Override
            public void run() {
                process.exec();
            }

            @Override
            public String toString() {
                return process.toString();
            }
        };
        return new JkComputedDependency(runnable, null, fileSet);
    }


    /**
     * Creates a computed dependency on the specified files and the {@link Runnable} to run for
     * generating them.
     */
    public static JkComputedDependency of(Runnable runnable, Path... files) {
        final List<Path> fileSet = JkUtilsIterable.listWithoutDuplicateOf(Arrays.asList(files));
        return new JkComputedDependency(runnable, null, fileSet);
    }

    /**
     * Same as {@link #of(Path, JkJavaProcess)} but for several files.
     */
    public static JkComputedDependency of(Iterable<Path> files, final JkJavaProcess process) {
        final List<Path> fileSet = JkUtilsIterable.listWithoutDuplicateOf(JkUtilsPath.disambiguate(files));
        final Runnable runnable = () -> process.exec();
        return new JkComputedDependency(runnable, null, fileSet);
    }

    /**
     * Creates a computed dependency on the specified file and the Java process to run for
     * generating it.
     */
    public static JkComputedDependency of(Path file, final JkJavaProcess process) {
        return of(JkUtilsIterable.setOf(file), process);
    }



    /**
     * Returns <code>true</code> if at least one of the files is missing or one of the directories is empty.
     */
    public final boolean hasMissingFilesOrEmptyDirs() {
        return !getMissingFilesOrEmptyDirs().isEmpty();
    }

    /**
     * Returns the missing files and empty directories of this dependency.
     */
    public final Set<Path> getMissingFilesOrEmptyDirs() {
        final Set<Path> fileSet = new LinkedHashSet<>();
        for (final Path file : this.files) {
            if (!Files.exists(file)
                    || (Files.isDirectory(file) && JkPathTree.of(file).count(0, true) == 0)) {
                fileSet.add(file);
            }
        }
        return fileSet;
    }

    @Override
    public List<Path> getFiles() {
        if (this.hasMissingFilesOrEmptyDirs()) {
            JkLog.verboseStartTask("build-dependency (%s)", this);
            runnable.run();
            JkLog.verboseEndTask();
        }
        final Set<Path> missingFiles = this.getMissingFilesOrEmptyDirs();
        if (!missingFiles.isEmpty()) {
            throw new IllegalStateException(this + " didn't generate " + missingFiles);
        }
        final List<Path> result = new LinkedList<>();
        files.forEach(result::add);
        return result;
    }

    /**
     * Returns the base directory of the project producing this dependency, if it can be represented as a project
     * dependency in an IDE, or <code>null</code> otherwise.
     */
    public Path getIdeProjectDir() {
        return ideProjectDir;
    }

    @Override
    public JkComputedDependency withIdeProjectDir(Path path) {
        return new JkComputedDependency(runnable, path, files);
    }

    @Override
    public String toString() {
        return this.runnable.toString();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final JkComputedDependency that = (JkComputedDependency) o;
        return files.equals(that.files);
    }

    @Override
    public int hashCode() {
        return files.hashCode();
    }

}
