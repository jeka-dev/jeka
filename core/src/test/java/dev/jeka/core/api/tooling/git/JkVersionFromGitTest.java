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

package dev.jeka.core.api.tooling.git;

import dev.jeka.core.api.java.JkManifest;
import dev.jeka.core.api.project.JkProject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;

import static org.junit.jupiter.api.Assertions.*;

class JkVersionFromGitTest {

    @AfterEach
    void removeObserver() {
        JkGit.EXEC_OBSERVER.set(null);
    }

    // ------------------------- number of git processes -------------------------

    @Test
    void shared_twoBasesOfSameRepo_gitStateReadOnce(@TempDir Path dir) throws Exception {
        initRepoWithOneCommit(dir);
        Path child = Files.createDirectories(dir.resolve("child"));
        List<String> commands = observeGitCommands(dir);

        // What ProjectKBean and MavenKBean do for a base, when Git versioning is on
        JkProject rootProject = JkProject.of().setBaseDir(dir);
        JkVersionFromGit.ofShared(rootProject.getBaseDir(), "").handleVersioning(rootProject);
        String rootVersion = rootProject.getVersion().getValue();
        String rootPublishedVersion = JkVersionFromGit.ofShared(dir, "").getVersion().getValue();
        rootProject.pack.getManifest();
        int afterFirstBase = commands.size();

        // HEAD commit, dirtiness, branch, tags on HEAD
        assertTrue(afterFirstBase <= 4, "git processes for the first base: " + commands);
        assertEquals(1, commands.stream().filter(command -> command.contains("diff")).count(), commands.toString());

        JkProject childProject = JkProject.of().setBaseDir(child);
        JkVersionFromGit.ofShared(childProject.getBaseDir(), "").handleVersioning(childProject);
        String childVersion = childProject.getVersion().getValue();
        String childPublishedVersion = JkVersionFromGit.ofShared(child, "").getVersion().getValue();
        childProject.pack.getManifest();

        assertEquals(afterFirstBase, commands.size(), "A second base of the same repo starts git again: " + commands);
        assertEquals("main-SNAPSHOT", rootVersion);
        assertEquals(rootVersion, rootPublishedVersion);
        assertEquals(rootVersion, childVersion);
        assertEquals(rootVersion, childPublishedVersion);
        assertEquals(rootProject.pack.getManifest().getMainAttribute("Git-commit"),
                childProject.pack.getManifest().getMainAttribute("Git-commit"));
    }

    @Test
    void notShared_versionAndManifest_gitStateReadOncePerInstance(@TempDir Path dir) throws Exception {
        initRepoWithOneCommit(dir);
        git(dir, "tag 1.0");
        List<String> commands = observeGitCommands(dir);

        JkVersionFromGit versionFromGit = JkVersionFromGit.of(dir, "");
        JkProject project = JkProject.of().setBaseDir(dir);
        versionFromGit.handleVersioning(project);
        assertEquals("1.0", project.getVersion().getValue());
        assertEquals("1.0", versionFromGit.getVersion().getValue());
        project.pack.getManifest();

        assertTrue(commands.size() <= 4, "git processes: " + commands);

        // Another instance reads the repository again
        git(dir, "tag 2.0");
        assertEquals("2.0", JkVersionFromGit.of(dir, "").getVersion().getValue());
        assertTrue(commands.size() > 4, commands.toString());
    }

    // ------------------------- shared state is not stale -------------------------

    @Test
    void shared_repoChangedThroughJkGit_stateReadAgain(@TempDir Path dir) throws Exception {
        initRepoWithOneCommit(dir);
        JkGit git = JkGit.of(dir).setLogWithJekaDecorator(false);
        assertEquals("main-SNAPSHOT", JkVersionFromGit.ofShared(dir, "").getVersion().getValue());
        String firstCommit = manifestOf(dir, true).getMainAttribute("Git-commit");

        git.tag("1.0");
        assertEquals("1.0", JkVersionFromGit.ofShared(dir, "").getVersion().getValue());

        Files.write(dir.resolve("file.txt"), "b".getBytes());
        git.execCmd("commit", "-q", "-a", "-m", "second");
        assertEquals("main-SNAPSHOT", JkVersionFromGit.ofShared(dir, "").getVersion().getValue());
        String secondCommit = manifestOf(dir, true).getMainAttribute("Git-commit");
        assertNotEquals(firstCommit, secondCommit);
        assertEquals(git.getCurrentCommit(), secondCommit);

        git.execCmd("checkout", "-q", "-b", "feat/x");
        assertEquals("feat-x-SNAPSHOT", JkVersionFromGit.ofShared(dir, "").getVersion().getValue());
        assertEquals("feat/x", manifestOf(dir, true).getMainAttribute("Git-branch"));
    }

    @Test
    void shared_noCommitThenCommit_errorNotKept(@TempDir Path dir) throws Exception {
        git(dir, "init -q");
        assertThrows(IllegalStateException.class, () -> JkVersionFromGit.ofShared(dir, "").getVersion().getValue());

        initRepoWithOneCommit(dir);  // by other means than JkGit
        assertEquals("main-SNAPSHOT", JkVersionFromGit.ofShared(dir, "").getVersion().getValue());
    }

    // ------------------------- same results, shared or not -------------------------

    @Test
    void notShared_sameResultsInEachRepoState(@TempDir Path dir) throws Exception {
        checkResultsInEachRepoState(dir, false);
    }

    @Test
    void shared_sameResultsInEachRepoState(@TempDir Path dir) throws Exception {
        checkResultsInEachRepoState(dir, true);
    }

    private void checkResultsInEachRepoState(Path dir, boolean shared) throws Exception {
        BiFunction<Path, String, String> version = (baseDir, prefix) -> {
            GitState.clearShared();   // the repository is changed below by other means than JkGit
            return shared ? JkVersionFromGit.ofShared(baseDir, prefix).getVersion().getValue()
                    : JkVersionFromGit.of(baseDir, prefix).getVersion().getValue();
        };
        initRepoWithOneCommit(dir);
        Path file = dir.resolve("file.txt");
        Path child = Files.createDirectories(dir.resolve("child"));
        String commit = JkGit.of(dir).getCurrentCommit();

        // On a branch, no tag
        assertEquals("main-SNAPSHOT", version.apply(dir, ""));
        assertEquals(commit, manifestOf(dir, shared).getMainAttribute("Git-commit"));
        assertEquals("main", manifestOf(dir, shared).getMainAttribute("Git-branch"));

        // Tag on HEAD, with and without prefix
        git(dir, "tag v1.0");
        assertEquals("v1.0", version.apply(dir, ""));
        assertEquals("1.0", version.apply(dir, "v"));
        assertEquals("main-SNAPSHOT", version.apply(dir, "release-"));

        // A base in a subdirectory of the repository
        assertEquals("1.0", version.apply(child, "v"));
        assertEquals(commit, manifestOf(child, shared).getMainAttribute("Git-commit"));
        assertEquals("main", manifestOf(child, shared).getMainAttribute("Git-branch"));

        // Untracked files don't make the workspace dirty
        Files.write(child.resolve("untracked.txt"), "a".getBytes());
        assertEquals("1.0", version.apply(dir, "v"));
        assertEquals(commit, manifestOf(dir, shared).getMainAttribute("Git-commit"));

        // Dirty: a tracked file modified, seen from the subdirectory too
        Files.write(file, "b".getBytes());
        assertEquals("main-SNAPSHOT", version.apply(dir, "v"));
        assertEquals("main-SNAPSHOT", version.apply(child, "v"));
        assertEquals("dirty-" + commit, manifestOf(dir, shared).getMainAttribute("Git-commit"));
        assertEquals("dirty-" + commit, manifestOf(child, shared).getMainAttribute("Git-commit"));

        // Dirty: staged
        git(dir, "add file.txt");
        assertEquals("main-SNAPSHOT", version.apply(dir, "v"));
        assertEquals("dirty-" + commit, manifestOf(dir, shared).getMainAttribute("Git-commit"));
        git(dir, "reset -q --hard");
        assertEquals("1.0", version.apply(dir, "v"));

        // Detached HEAD with a tag
        git(dir, "checkout -q --detach");
        assertEquals("1.0", version.apply(dir, "v"));
        assertEquals(commit, manifestOf(dir, shared).getMainAttribute("Git-commit"));
        assertFalse(manifestOf(dir, shared).asString().contains("Git-branch"));

        // Detached HEAD, dirty
        Files.write(file, "c".getBytes());
        String detachedDirtyVersion = version.apply(dir, "v");
        assertTrue(detachedDirtyVersion.endsWith("-SNAPSHOT"), detachedDirtyVersion);
        assertTrue(commit.startsWith(detachedDirtyVersion.replace("-SNAPSHOT", "")), detachedDirtyVersion);
        assertEquals("dirty-" + commit, manifestOf(dir, shared).getMainAttribute("Git-commit"));
        git(dir, "reset -q --hard");

        // Detached HEAD without tag
        git(dir, "tag -d v1.0");
        assertEquals(detachedDirtyVersion, version.apply(dir, "v"));
    }

    @Test
    void noRepository_explicitError(@TempDir Path dir) {
        // Meaningful only if the temp dir is not itself inside a Git repository
        org.junit.jupiter.api.Assumptions.assumeFalse(JkGit.of(dir).isOnGitRepo());
        for (boolean shared : new boolean[] {false, true}) {
            Exception e = assertThrows(IllegalStateException.class,
                    () -> (shared ? JkVersionFromGit.ofShared(dir, "") : JkVersionFromGit.of(dir, "")).getVersion().getValue());
            assertTrue(e.getMessage().contains("at least one commit"), e.getMessage());
            assertTrue(e.getMessage().contains(dir.toAbsolutePath().normalize().toString()), e.getMessage());
            JkProject project = JkProject.of().setBaseDir(dir);
            assertThrows(IllegalStateException.class, () -> {
                if (shared) {
                    JkVersionFromGit.ofShared(project.getBaseDir(), "").handleVersioning(project);
                } else {
                    JkVersionFromGit.of(dir, "").handleVersioning(project);
                }
            });
        }
    }

    // ------------------------- dirtiness -------------------------

    // Same answers as the former 'git diff HEAD --stat'
    @Test
    void isWorkspaceDirty(@TempDir Path dir) throws Exception {
        initRepoWithOneCommit(dir);
        Path file = dir.resolve("file.txt");
        JkGit git = JkGit.of(dir);
        assertFalse(git.isWorkspaceDirty(), "clean");

        Files.write(dir.resolve("untracked.txt"), "a".getBytes());
        assertFalse(git.isWorkspaceDirty(), "untracked file");

        Files.write(file, "a".getBytes());  // same content, new timestamp
        assertFalse(git.isWorkspaceDirty(), "file rewritten with the same content");

        Files.write(file, "b".getBytes());
        assertTrue(git.isWorkspaceDirty(), "modified");
        assertTrue(JkGit.of(Files.createDirectories(dir.resolve("child"))).isWorkspaceDirty(), "from a subdirectory");

        git(dir, "add file.txt");
        assertTrue(git.isWorkspaceDirty(), "staged");

        Files.write(file, "a".getBytes());
        assertFalse(git.isWorkspaceDirty(), "staged, then back to the content of HEAD in the working tree");
        git(dir, "reset -q --hard");

        git(dir, "add untracked.txt");
        assertTrue(git.isWorkspaceDirty(), "new file staged");
        git(dir, "reset -q");

        Files.delete(file);
        assertTrue(git.isWorkspaceDirty(), "deleted");
    }

    @Test
    void isWorkspaceDirty_noCommit_fails(@TempDir Path dir) throws Exception {
        git(dir, "init -q");
        assertThrows(IllegalStateException.class, () -> JkGit.of(dir).isWorkspaceDirty());
    }

    // ------------------------- helpers -------------------------

    private static JkManifest manifestOf(Path baseDir, boolean shared) {
        JkProject project = JkProject.of().setBaseDir(baseDir);
        if (shared) {
            GitState.clearShared();   // the repository is changed in tests by other means than JkGit
            JkVersionFromGit.ofShared(project.getBaseDir(), "").handleVersioning(project);
        } else {
            JkVersionFromGit.of(baseDir, "").handleVersioning(project);
        }
        return project.pack.getManifest();
    }

    // Records the git commands started through JkGit under the specified dir
    private static List<String> observeGitCommands(Path dir) throws Exception {
        Path realDir = dir.toRealPath();
        List<String> commands = new CopyOnWriteArrayList<>();
        JkGit.EXEC_OBSERVER.set(git -> {
            Path workingDir = git.getWorkingDir().toAbsolutePath().normalize();
            if (workingDir.startsWith(dir.toAbsolutePath().normalize()) || workingDir.startsWith(realDir)) {
                commands.add(String.join(" ", git.getParams()));
            }
        });
        return commands;
    }

    private static void initRepoWithOneCommit(Path dir) throws Exception {
        if (!Files.exists(dir.resolve(".git"))) {
            git(dir, "init -q");
        }
        for (String args : new String[] {"symbolic-ref HEAD refs/heads/main", "config user.email a@b.c",
                "config user.name a", "config commit.gpgsign false", "config tag.gpgsign false"}) {
            git(dir, args);
        }
        Files.write(dir.resolve("file.txt"), "a".getBytes());
        git(dir, "add .");
        git(dir, "commit -q -m first");
    }

    private static void git(Path dir, String args) throws Exception {
        List<String> command = new ArrayList<>(List.of("git"));
        command.addAll(List.of(args.split(" ")));
        assertEquals(0, new ProcessBuilder(command).directory(dir.toFile())
                // stdout only holds informational messages (e.g. "Deleted tag"): errors stay visible
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start().waitFor());
    }

}
