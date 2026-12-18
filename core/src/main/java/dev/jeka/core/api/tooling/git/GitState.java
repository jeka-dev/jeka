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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What Git versioning needs to know of a repository: HEAD commit, current branch, tags on HEAD and
 * workspace dirtiness. Each value is read once, by its own <code>git</code> process, the first time it is asked.
 * <p>
 * The instances returned by {@link #ofShared(Path)} are shared by all the base directories of a same repository,
 * as the answers are the same for all of them. They are discarded when a build starts, and each time a command
 * that may change a repository is run through {@link JkGit}.
 */
final class GitState {

    // Keyed by repository root
    private static final Map<Path, GitState> SHARED = new ConcurrentHashMap<>();

    private final JkGit git;

    private String headCommit;

    private boolean branchRead;

    private String branch;

    private Boolean dirty;

    private List<String> tags;

    private String shortCommit;

    private GitState(Path dir) {
        this.git = JkGit.of(dir);
    }

    /**
     * Returns a state read from the specified dir, that nobody else uses.
     */
    static GitState of(Path dir) {
        return new GitState(dir);
    }

    /**
     * Returns the state shared for the repository holding the specified dir.
     */
    static GitState ofShared(Path dir) {
        Path root = findRepoRoot(dir.toAbsolutePath().normalize());
        if (root == null) {
            return of(dir);   // No repository: nothing to share. Reading it gives the usual errors.
        }
        return SHARED.computeIfAbsent(root, GitState::new);
    }

    static void clearShared() {
        SHARED.clear();
    }

    // Git looks for the repository the same way, unless told otherwise by environment variables.
    private static Path findRepoRoot(Path dir) {
        for (Path current = dir; current != null; current = current.getParent()) {
            if (Files.exists(current.resolve(".git"))) {
                return current;
            }
        }
        return null;
    }

    /**
     * Returns the commit HEAD points at, or <code>null</code> if there is no Git repository, or no commit yet.
     * This last answer is not kept.
     */
    synchronized String headCommit() {
        if (headCommit == null) {
            headCommit = git.findHeadCommit();
        }
        return headCommit;
    }

    /**
     * Returns the current branch, <code>null</code> on detached HEAD.
     */
    synchronized String branch() {
        if (!branchRead) {
            branch = git.findCurrentBranch().orElse(null);
            branchRead = true;
        }
        return branch;
    }

    synchronized boolean isDirty() {
        if (dirty == null) {
            dirty = git.isWorkspaceDirty();
        }
        return dirty;
    }

    synchronized List<String> tagsOnHead() {
        if (tags == null) {
            tags = git.getTagsOnCurrentCommit();
        }
        return tags;
    }

    private synchronized String shortCommit() {
        if (shortCommit == null) {
            shortCommit = git.getShortCommit();
        }
        return shortCommit;
    }

    /**
     * @see JkGit#getSnapshotVersion()
     */
    String snapshotVersion() {
        return JkGit.snapshotVersion(branch(), this::shortCommit);
    }

    /**
     * @see JkGit#getVersionFromTag(String)
     */
    String versionFromTag(String prefix) {
        return JkGit.versionFromTag(prefix, tagsOnHead(), branch(), this::isDirty, this::shortCommit);
    }

}
