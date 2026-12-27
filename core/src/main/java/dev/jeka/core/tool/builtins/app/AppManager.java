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

package dev.jeka.core.tool.builtins.app;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.tooling.git.JkGit;
import dev.jeka.core.internal.utils.*;
import dev.jeka.core.tool.builtins.project.BundleKBean;

import java.awt.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.LinkOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Installs, updates and uninstalls apps built from Git repositories. Repositories are cloned in the JeKa cache,
 * and the built executables or launchers are placed in the apps directory.
 */
class AppManager {

    final Path appDir;

    private final Path repoCacheDir;

    enum UpdateStatus {
        OUTDATED, UP_TO_DATE, TAG_DELETED
    }

    AppManager(Path appDir, Path repoCacheDir) {
        this.appDir = appDir;
        this.repoCacheDir = repoCacheDir;
    }

    static AppManager of() {
        Path appDir = JkLocator.getJekaUserHomeDir().resolve("apps").normalize();
        if (!SystemUtils.getSystemPath().toList().contains(appDir)) {
            JkLog.warn("%s is not in the system PATH.", appDir);
            JkLog.warn("Apps will be installed directly in the Jeka distribution: %s.", JkLocator.getJekaHomeDir());
            JkLog.warn("This can cause issues when switching between multiple Jeka distributions (e.g., SDKMAN!).");
            JkLog.warn("Consider adding %s to your PATH environment variable.", appDir);
            appDir = JkLocator.getJekaHomeDir();
        } else {
            PathUtils.createDirectories(appDir);
        }
        return new AppManager(
                appDir,
                JkLocator.getCacheDir().resolve("git").resolve("apps"));
    }

    void install(String appName, RepoAndTag repoAndTag, RuntimeMode runtimeMode) {
        Path repoDir = repoDir(appName);
        JkLog.info("Cloning to %s...", repoDir);
        deleteFormerClone(repoDir);
        PathUtils.createDirectories(repoDir);
        cloneRepo(repoAndTag, repoDir);

        JkLog.info("Build app...");
        buildAndInstall(appName, repoDir, runtimeMode);
    }

    // non-private for testing
    @SuppressWarnings("java:S1192")  // The words of the git commands are clearer than constants
    static void cloneRepo(RepoAndTag repoAndTag, Path repoDir) {
        if (repoAndTag.isCommit()) {  // 'git clone' accepts branches and tags only
            git(repoDir, "init", "--quiet");
            git(repoDir, "remote", "add", "origin", repoAndTag.repoUrl);
            git(repoDir, "fetch", "--quiet", "--no-tags", "--depth", "1", "origin", repoAndTag.tag);
            git(repoDir, "-c", "advice.detachedHead=false", "checkout", "--quiet", "FETCH_HEAD");
            return;
        }
        JkGit.of(repoDir)
            .addParams("clone", "--quiet", "-c", "advice.detachedHead=false", "--depth", "1")
            .addParamsIf(repoAndTag.hasTag(), "--branch", repoAndTag.tag)
            .addParams(repoAndTag.repoUrl, repoDir.toString())
            .exec();
    }

    private static void git(Path repoDir, String... params) {
        JkGit.of(repoDir).addParams(params).exec();
    }

    /**
     * Returns the commit the app is pinned to, or empty if it has been installed from a tag or a branch.
     */
    Optional<String> findPinnedCommit(String appName) {
        return findPinnedCommit(repoDir(appName));
    }

    private Optional<String> findPinnedCommit(Path repoDir) {
        JkGit git = JkGit.of(repoDir);
        boolean pinned = getTag(repoDir).isEmpty() && git.findCurrentBranch().isEmpty();
        return pinned ? Optional.of(git.getCurrentCommit()) : Optional.empty();
    }

    // The version shown to the user
    private String versionLabel(Path repoDir) {
        return getTag(repoDir).map(GitTag::toString)
                .or(() -> findPinnedCommit(repoDir).map(commit -> commit.substring(0, 7)))
                .orElseGet(() -> "<" + JkGit.of(repoDir).findCurrentBranch().orElse(null) + ">");
    }

    // The directory itself stays: git clones into an empty one, and Windows doesn't delete the current directory of a
    // program (terminal, IDE, Gradle daemon...).
    // non-private for testing
    static void deleteFormerClone(Path repoDir) {
        try {
            JkPathTree.of(repoDir).deleteContent();
        } catch (UncheckedIOException e) {
            throw new JkException("Cannot delete the former clone %s: %s%nClose the programs that use it (terminal, IDE, " +
                    "Gradle daemon...), then try again.", repoDir, e.getCause().getMessage());
        }
    }

    void updateWithTag(String appName, String tag) {
        Path appFile = findAppFile(appName);
        if (!Files.exists(appFile)) {
            JkLog.info("App %s not found. Nothing to update.", appFile);
            return;
        }
        Path repoDir = repoDir(appName);
        JkGit git = JkGit.of(repoDir);
        git.execCmd("fetch", "--tags");
        git.execCmd("pull");
        git.execCmd("checkout", tag);

        RuntimeMode runtimeMode = guessRuntimeMode(appName);
        JkLog.info("Re-building the app...");
        buildAndInstall(appName, repoDir, runtimeMode);
    }

    void updateToLastCommit(String appName) {
        Path appFile = findAppFile(appName);
        if (!Files.exists(appFile)) {
            JkLog.info("App %s not found. Nothing to update.", appFile);
            return;
        }
        Path repoDir = repoDir(appName);
        JkGit git = JkGit.of(repoDir);
        JkLog.startTask("update-git-repo");
        String branch = git.findCurrentBranch()
                .orElseThrow(() -> new IllegalStateException("Cannot update " + repoDir + ": no current branch."));
        git.execCmd("fetch", "origin", branch);
        git.execCmd("merge", "--ff-only", "origin/" + branch);

        JkLog.info("Re-building the app...");

        RuntimeMode runtimeMode = guessRuntimeMode(appName);
        buildAndInstall(appName, repoDir, runtimeMode);

        JkLog.endTask();
    }

    boolean uninstall(String appName) {
        boolean found = deleteInstalledFiles(appName);
        if (!found) {
            JkLog.info("[INFO] App %s not found in %s. No executable to remove.", appName, appDir);
        }
        Path repoDir = repoDir(appName);
        if (!Files.exists(repoDir)) {
            JkLog.verbose("APP repo %s not found. No repository to remove.", repoDir);
        } else {
            found = true;
            JkLog.verbose("Delete repo directory %s.", repoDir);
            PathUtils.deleteQuietly(repoDir, true);
        }
        return found;
    }

    AppInfo getAppInfo(String appName) {
        Path repoDir = repoDir(appName);
        boolean isNative = isNative(appName);

        JkLog.debug("Resolve app %s git local repo to: %s", appName, repoDir);
        JkGit git = JkGit.of(repoDir);
        if (!Files.exists(repoDir) || !git.isOnGitRepo())  {
            return AppInfo.ofRepoMissing(appName, isNative);
        }
        String remoteRepoUrl = git.getRemoteUrl();

        Optional<GitTag> optionalTag = getTag(repoDir);
        boolean isVersion = optionalTag.map(GitTag::isVersion).orElse(false);
        String status;
        try {
            if (findPinnedCommit(repoDir).isPresent()) {
                status = "pinned to this commit";
            } else if (isVersion) {
                TagBucket tagBucket = getRemoteTagBucketFromGitUrl(remoteRepoUrl);
                if (tagBucket.isLatestVersion(optionalTag.get().value)) {
                    status = "up-to-date";
                } else {
                    status = "outdated -> " + tagBucket.getHighestVersion();
                }
            } else {
                UpdateStatus updateStatus = getTagCommitStatus(appName, optionalTag.orElse(null));
                if (updateStatus.equals(UpdateStatus.UP_TO_DATE)) {
                    status = "up-to-date";
                } else if (updateStatus.equals(UpdateStatus.TAG_DELETED)) {
                    status = "Unknown: tag-deleted";
                } else {
                    status = "outdated: new-commits";
                }
            }
        } catch (RuntimeException e) {
            JkLog.warn("Failed to get info from remote repo %s.", remoteRepoUrl);
            status = "?";
        }
        RepoAndTag repoAndTag = new RepoAndTag(remoteRepoUrl, versionLabel(repoDir));
        return AppInfo.of(appName, repoAndTag, isNative, status);
    }

    Optional<GitTag> getCurrentTag(String appName) {
        Path repoDir = repoDir(appName);
        return getTag(repoDir);
    }

    List<String> getRemoteTags(String appName) {
        Path repoDir = repoDir(appName);
        JkGit git = JkGit.of(repoDir);
        String remoteUrl = git.getRemoteUrl();
        return git.getRemoteTagNames(remoteUrl);
    }

    TagBucket getRemoteTagBucketFromGitUrl(String remoteUrl) {
        List<JkGit.Tag> tags = JkGit.of().getRemoteTags(remoteUrl);
        return TagBucket.of(tags);
    }

    TagBucket getRemoteTagBucketFromAppName(String appName) {
        Path repoDir = repoDir(appName);
        JkGit git = JkGit.of(repoDir);
        String remoteRepoUrl = git.getRemoteUrl();
        return getRemoteTagBucketFromGitUrl(remoteRepoUrl);
    }

    List<String> installedAppNames() {
        return PathUtils.listDirectChildren(appDir).stream()
                .filter(Files::isRegularFile)
                .filter(path -> !path.getFileName().toString().startsWith("."))  // e.g. .DS_Store
                .filter(path -> !path.toString().endsWith(".jar"))
                .filter(path -> !path.toString().endsWith(".ps1"))
                .filter(path -> !systemFiles().contains(path.getFileName().toString()))
                .filter(path -> !path.getFileName().toString().equals("LICENSE"))
                .map(path -> path.getFileName().toString())
                .map(fileName -> fileName.endsWith(".bat") || fileName.endsWith(".cmd") ?
                        StringUtils.substringBeforeLast(fileName, ".") : fileName)
                .collect(Collectors.toList());
    }

    String suggestName(String originalName) {
        String candidate = originalName;
        if (systemFiles().contains(originalName)) {
            candidate = randomName();
        }
        int i = 1;
        while (installedAppNames().contains(candidate)) {
            if (candidate.contains(originalName)) {
                candidate = randomName();
            }
            i++;
            if (i > 30) {
                candidate = randomName() + "-" + ThreadLocalRandom.current().nextInt(999999999);
                break;
            }
        }
        return candidate;
    }

    String getRemoteDefaultBranch(String remoteUrl) {
        return JkGit.of().findRemoteDefaultBranch(remoteUrl).orElse(null);
    }

    List<AppVersion> getAppVersionsForRepo(String repoUrl) {
        List<AppVersion> result = new ArrayList<>();
        for (String appName : installedAppNames()) {
            Path repoDir = repoDir(appName);
            JkGit git = JkGit.of(repoDir);
            PathUtils.createDirectories(repoDir);
            if (git.isOnGitRepo()) {
                String remoteRepoUrl = git.getRemoteUrl();
                if (Objects.equals(remoteRepoUrl, repoUrl)) {
                    boolean isNative = isNative(appName);
                    result.add(new AppVersion(appName, versionLabel(repoDir), isNative));
                }
            }
        }
        return result;
    }

    /**
     * Tells whether the local clone of the app is up to date with its remote repository.
     *
     * @param gitTag The tag the app has been installed from. Can be <code>null</code>: the latest commit of the
     *               remote repository is then compared.
     */
    UpdateStatus getTagCommitStatus(String appName, GitTag gitTag) {
        Path repoDir = repoDir(appName);
        JkGit git = JkGit.of(repoDir);
        String remoteRepo = git.getRemoteUrl();
        String tagValue =  Optional.ofNullable(gitTag).map(GitTag::toString).orElse(null);
        String remoteTagCommit = git.findRemoteTagCommit(remoteRepo, tagValue).orElse(null);
        if (gitTag != null && remoteTagCommit == null) {
            JkLog.warn("Found tag %s on current commit of repo %s no longer exist in remote repo %s.",
                    gitTag, repoDir, remoteRepo);
            return UpdateStatus.TAG_DELETED;
        }
        String localTagCommit = git.getCurrentCommit();
        if (Objects.equals(localTagCommit, remoteTagCommit)) {
            return UpdateStatus.UP_TO_DATE;
        }
        return UpdateStatus.OUTDATED;
    }

    static boolean isAppNameValid(String name) {
        return name.matches("[a-zA-Z0-9\\-]+");
    }

    private void buildAndInstall(String appName, Path repoDir, RuntimeMode runtimeMode) {
        Path artefact;
        try {
            RuntimeMode effectiveRuntimeMode = runtimeMode;
            if (isBundle(repoDir) && runtimeMode == RuntimeMode.JVM) {
                effectiveRuntimeMode = RuntimeMode.BUNDLE;
            }
            artefact = AppBuilder.build(repoDir, effectiveRuntimeMode);
        } catch (RuntimeException e) {
            JkGit git = JkGit.of(repoDir);
            String remoteRepoUrl = git.getRemoteUrl();
            Optional<GitTag> optionalGitTag = getTag(repoDir);
            String tagExpression = optionalGitTag.map(gitTag -> "with tag " + gitTag).orElse("HEAD");
            JkLog.error("Error building '%s' app from repo %s %s.", appName, remoteRepoUrl, tagExpression);
            JkLog.error("The version fetched may have errors. Try a different tag to install or update.");
            throw e;
        }

        if (runtimeMode == RuntimeMode.BUNDLE) {
            if (SystemUtils.IS_MACOS || SystemUtils.IS_WINDOWS) {
                try {
                    JkLog.info("Opening the folder where the application is installed...");
                    Desktop.getDesktop().open(artefact.toFile());
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            } else {
                throw new IllegalStateException("Unsupported OS for bundling");
            }
        } else {
            installExecutable(appName, artefact, runtimeMode);
        }
    }

    // non-private for testing
    void installExecutable(String appName, Path artefact, RuntimeMode runtimeMode) {

        // Removes the files of a previous install, whatever its runtime mode and layout
        deleteInstalledFiles(appName);
        if (runtimeMode == RuntimeMode.NATIVE) {
            installNative(appName, artefact);
        } else {
            String fileName = SystemUtils.IS_WINDOWS ? appName + ".bat" : appName;
            PathUtils.move(artefact, appDir.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // The executable loads the shared libraries that native-image wrote besides it (e.g. for AWT) from its own
    // directory. So each native app has its own directory, holding them, and the apps dir only exposes the
    // executable: by a symlink on Unix, by a .cmd launcher on Windows.
    private void installNative(String appName, Path executable) {
        Path nativeAppDir = nativeAppDir(appName);
        PathUtils.createDirectories(nativeAppDir);
        for (Path sharedLibrary : AppBuilder.findSharedLibraries(executable.getParent())) {
            PathUtils.move(sharedLibrary, nativeAppDir.resolve(sharedLibrary.getFileName()),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        String executableName = SystemUtils.IS_WINDOWS ? appName + ".exe" : appName;
        PathUtils.move(executable, nativeAppDir.resolve(executableName), StandardCopyOption.REPLACE_EXISTING);
        if (SystemUtils.IS_WINDOWS) {
            JkPathFile.of(appDir.resolve(appName + ".cmd")).write(windowsLauncher(appName));
        } else {
            createSymbolicLink(appDir.resolve(appName), appDir.relativize(nativeAppDir.resolve(executableName)));
        }
    }

    // non-private for testing
    static void createSymbolicLink(Path link, Path target) {
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create symbolic link " + link, e);
        }
    }

    // non-private for testing
    static String windowsLauncher(String appName) {
        return "@\"%~dp0." + appName + "\\" + appName + ".exe\" %*\r\n";
    }

    // Returns true if any file was found
    private boolean deleteInstalledFiles(String appName) {
        boolean found = false;
        for (Path path : List.of(appDir.resolve(appName), appDir.resolve(appName + ".bat"),
                appDir.resolve(appName + ".cmd"), appDir.resolve(appName + ".exe"), nativeAppDir(appName))) {
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                JkLog.verbose("Delete app file %s.", path);
                PathUtils.deleteQuietly(path, false);
                found = true;
            }
        }
        return found;
    }

    private Path nativeAppDir(String appName) {
        return appDir.resolve("." + appName);
    }

    private Optional<GitTag> getTag(Path repoDir) {
        List<String> currentTags = JkGit.of(repoDir).getTagsOnCurrentCommit();
        if (currentTags.isEmpty()) {
            JkLog.debug("No repo tags found on local repo %s.", repoDir);
            return Optional.empty();
        }
        return Optional.of(new GitTag(currentTags.getFirst()));
    }

    private Path repoDir(String appName) {
        return repoCacheDir.resolve(appName);
    }

    static String randomName() {
        String[] randomName = {
                "apollo", "nova", "eclipse", "atlas", "orion",
                "zephyr", "aquila", "nimbus", "lumen", "horizon",
                "solace", "phoenix", "cosmos", "aurora", "vortex",
                "pulse", "echo", "galaxy", "falcon", "summit"
        };
        return randomName[ThreadLocalRandom.current().nextInt(randomName.length)];
    }

    private static List<String> systemFiles() {
        return List.of("jeka", "jeka.bat", "jeka-update");
    }

    private Path findAppFile(String appName) {
        String fileName = appName;
        if (SystemUtils.IS_WINDOWS) {
            fileName = appName + ".cmd";
            if (!Files.exists(appDir.resolve(fileName))) {
                fileName = appName + ".exe";
            }
            if (!Files.exists(appDir.resolve(fileName))) {
                fileName = appName + ".bat";
            }
        }
        return appDir.resolve(fileName);
    }

    // non-private for testing
    RuntimeMode guessRuntimeMode(String appName) {
        RuntimeMode runtimeMode;
        if (isBundle(repoDir(appName))) {
            runtimeMode = RuntimeMode.BUNDLE;
        }  else if (isNative(appName)) {
            runtimeMode = RuntimeMode.NATIVE;
        } else {
            runtimeMode = RuntimeMode.JVM;
        }
        return runtimeMode;
    }

    // non-private for testing
    boolean isNative(String appName) {
        if (Files.isDirectory(nativeAppDir(appName))) {
            return true;
        }

        // Single file installed by JeKa versions before the native app directories
        Path appFile = findAppFile(appName);
        if (SystemUtils.IS_WINDOWS) {
            return appFile.toString().endsWith(".exe");
        }
        long size = PathUtils.size(appFile);
        if (size > 1024 * 10) { // if it's that large, it cannot be a shell script
            return true;
        }
        String content = JkPathFile.of(appFile).readAsString();
        return !content.trim().startsWith(AppBuilder.SHE_BANG);
    }

    private static boolean isBundle(Path repoDir) {
        return Files.exists(repoDir.resolve(JkLocator.OUTPUT_PATH).resolve(BundleKBean.JPACKAGE_TEMP_DIR_NAME));

    }

    static class AppVersion {

        final String appName;

        final String version;

        final boolean isNative;

        /**
         * Creates a version of an app.
         */
        public AppVersion(String appName, String version, boolean isNative) {
            this.appName = appName;
            this.version = version;
            this.isNative = isNative;
        }

        @Override
        public String toString() {
            return appName + " " + version + (isNative ? "  native" : " jvm");
        }
    }



}
