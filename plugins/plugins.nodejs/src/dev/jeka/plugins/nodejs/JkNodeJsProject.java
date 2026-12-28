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

package dev.jeka.plugins.nodejs;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.project.JkProject;
import dev.jeka.core.api.project.JkProjectPackaging;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.api.system.JkException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/**
 * A JavaScript application built with Node.js: a directory with build commands, test commands, and an action
 * packing its build output, as copying it into the resources of a Java project.
 */
public class JkNodeJsProject {

    private static final String TEST_TASK_NAME = "test-js";

    private static final String PACK_TASK_NAME = "pack-js";

    private static final String COPY_TASK_NAME = "copy-js-build";

    private final JkNodeJs nodeJs;;

    private Path baseJsDir;

    // relative to baseJsDir
    private String buildDir;

    private List<String> buildCommands = Collections.emptyList();

    private List<String> testCommands = Collections.emptyList();

    private Consumer<Path> packAction;

    private JkNodeJsProject(JkNodeJs nodeJs, Path baseJsDir, String buildDir, List<String> buildCommands) {
        this.nodeJs = nodeJs.setWorkingDir(baseJsDir);
        this.baseJsDir = baseJsDir;
        this.buildDir = buildDir;
        this.buildCommands = buildCommands;
    }

    /**
     * Creates a {@link JkNodeJsProject}. The working directory of the specified {@link JkNodeJs} is set to
     * <code>baseJsDir</code>.
     *
     * @param nodeJs the Node.js distribution running the commands
     * @param baseJsDir the root directory of the JavaScript application
     * @param buildDir the directory of the build output, relative to <code>baseJsDir</code>
     * @param buildCommands the npm or npx command lines building the application
     */
    public static JkNodeJsProject of(JkNodeJs nodeJs, Path baseJsDir, String buildDir, List<String> buildCommands) {
        return new JkNodeJsProject(nodeJs, baseJsDir, buildDir, buildCommands);
    }

    /**
     * Same as {@link #of(JkNodeJs, Path, String, List)} but without build commands.
     */
    public static JkNodeJsProject of(JkNodeJs nodeJs, Path baseJsDir, String buildDir) {
        return of(nodeJs, baseJsDir, buildDir, Collections.emptyList());
    }

    /** Returns the Node.js distribution running the commands. */
    public JkNodeJs getNodeJs() {
        return nodeJs;
    }

    /** Returns the npm or npx command lines building the application. */
    public List<String> getBuildCommands() {
        return buildCommands;
    }

    /** Returns the npm or npx command lines testing the application. */
    public List<String> getTestCommands() {
        return testCommands;
    }

    /** Returns the action run by {@link #pack()} on the build directory, or <code>null</code> if none is set. */
    public Consumer<Path> getPackAction() {
        return packAction;
    }

    /**
     * Runs the build commands.
     *
     * @throws JkException if no build command is defined.
     */
    public JkNodeJsProject build() {
        if (buildCommands.isEmpty()) {
            throw new JkException("No build command found for JS project %s. Add at least one to proceed.", baseJsDir);
        }
        if (!JkLog.isVerbose()) {
            JkLog.info("Building JS project with Node.js. This may take some time. Please be patient.");
            JkLog.info("Use the `--verbose` option to show progress. NodeJS build started at %s.",
                    LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        }
        buildCommands.forEach(nodeJs::exec);
        return this;
    }

    /**
     * Runs the test commands. Does nothing if no test command is defined.
     */
    public JkNodeJsProject test() {
        if (testCommands.isEmpty()) {
            JkLog.info("No test commands found for the JS project. Skipping tests.");
            return this;
        }
        if (!JkLog.isVerbose()) {
            JkLog.info("Running JS project test with Node.js. This may take some time. Please be patient.");
            JkLog.info("Use the `--verbose` option to show progress. NodeJS tests started at %s.",
                    LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
        }
        testCommands.forEach(nodeJs::exec);
        return this;
    }

    /**
     * Runs the pack action on the build directory. Does nothing if no pack action is defined.
     */
    public JkNodeJsProject pack() {
        if (packAction == null) {
            JkLog.verbose("No packaging action defined for node.js project.");
            return this;
        }
        JkLog.verbose("Packaging NodeJs build.");
        packAction.accept(getBuildDir());
        return this;
    }

    /**
     * Sets the npm or npx command lines run by {@link #build()}, replacing the previous ones.
     */
    public JkNodeJsProject setBuildCommands(String... buildCommands) {
        this.buildCommands = Arrays.asList(buildCommands);
        return this;
    }

    /**
     * Sets the npm or npx command lines run by {@link #test()}, replacing the previous ones.
     */
    public JkNodeJsProject setTestCommands(String... testCommands) {
        this.testCommands = Arrays.asList(testCommands);
        return this;
    }

    /**
     * Sets the action run by {@link #pack()}. It receives the build directory.
     */
    public JkNodeJsProject setPackAction(Consumer<Path> packAction) {
        this.packAction = packAction;
        return this;
    }

    /**
     * Sets a pack action copying the content of the build directory into the class directory of the specified
     * project, so it is packed in the jar as resources. The files copied by the previous run of this action are
     * removed first, so that the files the new build no longer produces are not packed.
     *
     * @param project the project whose class directory receives the files
     * @param relPath the target directory, relative to the class directory (e.g. <code>static</code>)
     */
    public JkNodeJsProject setCopyToResourcesPackAction(JkProject project, String relPath) {
        List<Path> copiedFiles = new ArrayList<>();
        Consumer<Path> action = buildDir -> {
            Path target = project.compilation.layout.resolveClassDir().resolve(relPath);
            copiedFiles.forEach(PathUtils::deleteIfExists);
            copiedFiles.clear();
            JkPathTree buildTree = JkPathTree.of(buildDir);
            buildTree.getFiles().forEach(file -> copiedFiles.add(target.resolve(buildDir.relativize(file).toString())));
            buildTree.copyTo(target, StandardCopyOption.REPLACE_EXISTING);
            JkLog.info("%s dir copied to %s", PathUtils.relativizeFromWorkingDir(buildDir), target);
        };
        return setPackAction(action);
    }

    /**
     * Registers this Node.js project in the specified project: the tests run after the Java tests, and the build
     * then the pack action run before the jar is created. Without build command, only the pack action runs.
     * <p>
     * As the compilation empties the class directory, the pack action also runs after it when the build directory
     * exists, without building again: so a compilation not followed by <code>pack</code> (e.g. for a native
     * executable) keeps the JS build output.
     */
     JkNodeJsProject registerIn(JkProject project) {
         project.test.postActions.remove(TEST_TASK_NAME);
         project.pack.actions.remove(PACK_TASK_NAME);
         project.compilation.postCompileActions.remove(COPY_TASK_NAME);

         project.test.postActions.append(TEST_TASK_NAME, this::test);
         project.compilation.postCompileActions.append(COPY_TASK_NAME, this::packIfBuilt);
         project.pack.actions.insertBefore(PACK_TASK_NAME, JkProjectPackaging.CREATE_JAR_ACTION, () -> {
             if (!buildCommands.isEmpty()) {
                 this.build();
             }
             this.pack();
         });
         return this;
    }

    private void packIfBuilt() {
        if (Files.isDirectory(getBuildDir())) {
            pack();
        } else {
            JkLog.verbose("JS build dir %s not found: nothing to pack.", getBuildDir());
        }
    }

    /**
     * Returns the root directory of the JavaScript application.
     */
    public Path getBaseJsDir() {
        return baseJsDir;
    }

    /**
     * Sets the root directory of the JavaScript application. It also becomes the working directory of the
     * commands.
     */
    public JkNodeJsProject setBaseJsDir(Path baseJsDir) {
        this.baseJsDir = baseJsDir;
        this.nodeJs.setWorkingDir(baseJsDir);
        return this;
    }

    /**
     * Sets the directory of the build output, relative to the root directory of the JavaScript application.
     */
    public JkNodeJsProject setBuildDir(String buildDir) {
        this.buildDir = buildDir;
        return this;
    }

    /**
     * Returns the directory of the build output.
     */
    public Path getBuildDir() {
        return baseJsDir.resolve(buildDir);
    }
}
