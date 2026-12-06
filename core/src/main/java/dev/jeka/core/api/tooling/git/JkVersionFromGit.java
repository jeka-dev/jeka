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

import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkLog;

import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Infers the version of a project from Git.
 * The version is computed from the current branch, the tags on the current commit and the workspace state.
 */
public class JkVersionFromGit  {

    private final String versionTagPrefix;

    private final Path baseDir;

    // null when the state is the one shared for the repository
    private final GitState ownState;

    private transient String cachedVersion;

    private JkVersionFromGit(Path baseDir, String versionTagPrefix, boolean shared) {
        this.baseDir = baseDir;
        this.versionTagPrefix = versionTagPrefix;
        this.ownState = shared ? null : GitState.of(baseDir);
    }

    /**
     * Creates a version calculator for the Git repository holding the specified dir.
     *
     * @param versionTagPrefix The prefix of the tags holding a version, e.g. "v" for "v1.2.0". Use an empty string
     *                         for no prefix.
     */
    public static JkVersionFromGit of(Path baseDir, String versionTagPrefix) {
        return new JkVersionFromGit(baseDir, versionTagPrefix, false);
    }

    /**
     * Same as {@link #of(Path, String)}, but the Git state (commit, branch, tags, dirtiness) is read only once
     * per repository, then shared by all the instances created by this method: the ones of the other base
     * directories of a multi-module build give the same answers, without starting <code>git</code> again.
     * <p>
     * The shared state lasts for one build: it is discarded when a build starts (<code>Main.exec</code>), and
     * after any command run through {@link JkGit} that may change a repository (commit, tag, checkout...).
     * It does not see the changes made by other means while the build is running: call
     * {@link #clearSharedState()} after them, or use {@link #of(Path, String)}.
     */
    public static JkVersionFromGit ofShared(Path baseDir, String versionTagPrefix) {
        return new JkVersionFromGit(baseDir, versionTagPrefix, true);
    }

    /**
     * Discards the Git state shared by the instances created with {@link #ofShared(Path, String)}: it is read
     * again from the repository at the next use.
     */
    public static void clearSharedState() {
        GitState.clearShared();
    }

    /**
     * Same as {@link #of(Path, String)}, for the working dir.
     */
    public static JkVersionFromGit of(String versionTagPrefix) {
        return of(Paths.get(""), versionTagPrefix);
    }

    /**
     * Same as {@link #of(Path, String)}, for the working dir and without tag prefix.
     */
    public static JkVersionFromGit of() {
        return of("");
    }

    /**
     * Returns the prefix of the tags holding a version.
     */
    public String getVersionTagPrefix() {
        return versionTagPrefix;
    }

    /**
     * Returns the dir in which Git is queried.
     */
    public Path getBaseDir() {
        return baseDir;
    }

    /**
     * Returns the version inferred from Git: a snapshot version if the workspace is dirty, otherwise the version
     * given by the tags on the current commit (see {@link JkGit#getVersionFromTag(String)}).
     * The result is cached.
     *
     * @throws IllegalStateException if there is no Git repository or no commit yet.
     */
    public String getVersion() {
        if (cachedVersion != null) {
            return cachedVersion;
        }
        GitState state = state(baseDir);
        headCommit(state, baseDir);  // fails if there is no commit
        boolean dirty = state.isDirty();
        if (dirty) {
            JkLog.verbose("Git workspace is dirty. Use SNAPSHOT for version.");
            cachedVersion = state.snapshotVersion();
        } else {
            cachedVersion =  state.versionFromTag(versionTagPrefix);
        }
        JkLog.verbose("Version inferred from Git : %s", cachedVersion);
        return cachedVersion;
    }

    /**
     * Same as {@link #getVersion()}, but returns a {@link JkVersion}.
     */
    public JkVersion getVersionAsJkVersion() {
        return JkVersion.of(getVersion());
    }

    /**
     * Configures the specified buildable to use the version inferred from Git, unless it already has a version,
     * and adds the <code>Git-commit</code> and <code>Git-branch</code> attributes to its manifest.
     */
    public void handleVersioning(JkBuildable.Supplier buildableSupplier) {
        JkBuildable buildable = buildableSupplier.asBuildable();
        if (buildable.getVersion().isUnspecified()) {
            buildable.setVersionSupplier(this::getVersionAsJkVersion);
        }
        GitState state = state(buildable.getBaseDir());
        String headCommit = headCommit(state, buildable.getBaseDir());
        String commit = state.isDirty() ?  "dirty-" + headCommit : headCommit;
        String branch = state.branch();  // null on detached HEAD
        buildable.getManifestCustomizers().append(manifest -> {
            manifest.addMainAttribute("Git-commit", commit);
            if (branch != null) {
                manifest.addMainAttribute("Git-branch", branch);
            }
        });
    }

    /**
     * Same as {@link #handleVersioning(JkBuildable.Supplier)}, on an instance created with
     * {@link #ofShared(Path, String)} for the base dir of the buildable.
     */
    public static void handleVersioning(JkBuildable.Supplier buildableSupplier, String prefix) {
        JkVersionFromGit.ofShared(buildableSupplier.asBuildable().getBaseDir(), prefix)
                .handleVersioning(buildableSupplier);;

    }

    // The shared state is not kept: it is replaced when the repository may have changed.
    private GitState state(Path dir) {
        if (ownState == null) {
            return GitState.ofShared(dir);
        }
        boolean sameDir = dir.toAbsolutePath().normalize().equals(baseDir.toAbsolutePath().normalize());
        return sameDir ? ownState : GitState.of(dir);
    }

    // Otherwise, Git commands referencing HEAD fail with a bare error code
    private static String headCommit(GitState state, Path dir) {
        String result = state.headCommit();
        if (result == null) {
            throw new IllegalStateException(String.format("Git versioning needs a Git repository with at least one commit in %s. "
                    + "Commit, or disable Git versioning.", dir.toAbsolutePath().normalize()));
        }
        return result;
    }

}
