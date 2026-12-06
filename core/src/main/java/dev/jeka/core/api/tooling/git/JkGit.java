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
import dev.jeka.core.api.system.JkAbstractProcess;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProcResult;
import dev.jeka.core.api.system.JkPrompt;
import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.tool.JkException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * A utility class for executing Git commands within a specific directory.
 * This class extends JkAbstractProcess to facilitate the execution of process commands.
 */
public final class JkGit extends JkAbstractProcess<JkGit> {

    private static final String REFS_TAGS = "refs/tags/";

    private static final String PEELED_SUFFIX = "^{}";

    private static final String REFS_HEADS= "refs/heads/";

    private static final String REV_PARSE = "rev-parse";

    // For tests: notified of each git process started through this class.
    static final AtomicReference<Consumer<JkGit>> EXEC_OBSERVER = new AtomicReference<>();

    // True for the commands known to only read the local repository. Not copied by copy().
    private boolean readOnly;

    private JkGit() {
        this.addParams("git");
    }

    private JkGit(JkGit other) {
        super(other);
        this.readOnly = false;  // a copy may be given any command
    }

    /**
     * Creates a new JkGit instance pointing on the specified working directory.
     */
    public static JkGit of(Path dir) {
        return new JkGit().setWorkingDir(dir);
    }

    /**
     * Creates a new JkGit instance pointing on the specified working directory.
     */
    public static JkGit of(String dir) {
        return of(Paths.get(dir));
    }

    /**
     * Creates a new instance of JkGit pointing on the current working directory.
     */
    public static JkGit of() {
        return of("");
    }

    /**
     * Executes the specified <code>git</code> command with the specified arguments.
     */
    public static void exec(Object ...args) {
        String[] commands = Arrays.stream(args).map(Object::toString).toArray(String[]::new);
        JkGit.of().execCmd(commands);
    }

    /**
     * Returns the current branch name.
     */
    public String getCurrentBranch() {
        String branch = query("branch", "--show-current")
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .execAndCheck()
                .getStdoutAsString()
                .replace("\n", "");
        if (JkUtilsString.isBlank(branch)) {
            return null;
        }
        return branch;
    }

    /**
     * Retrieves the URL of the "origin" remote for the Git repository.
     *
     * @return The URL of the "origin" remote as a string.
     */
    public String getRemoteUrl() {
        return this.copy()
                .setCollectStdout(true)
                .setLogWithJekaDecorator(false)
                .addParams("remote", "get-url", "origin").exec().getStdoutAsMultiline().getFirst();
    }

    public boolean isOnGitRepo() {
        if (!hasDotGitDirOrInParent(this.getWorkingDir().toAbsolutePath().normalize())) {
            return false;
        }
        JkProcResult result = query(REV_PARSE, "--is-inside-work-tree")
                .setCollectStdout(true)
                .setLogWithJekaDecorator(false)
                .setFailOnError(false)
                .exec();
        if (result.getExitCode() != 0) {
            return false;
        }
        String resultStr = result.getStdoutAsString();
        JkLog.debug("%s>git  rev-parse --is-inside-work-tree  -> '%s'", this.getWorkingDir(), result);
        return "true".equals(resultStr.replace("\n", ""));
    }

    private boolean hasDotGitDirOrInParent(Path dir) {
        if (Files.exists(dir.resolve(".git"))) {
            JkLog.debug("Found .git dir in %s", dir);
            return true;
        }
        JkLog.debug("No .git dir found in %s", dir);
        if (dir.getParent() == null) {
            return false;
        }
        return hasDotGitDirOrInParent(dir.getParent());
    }

    /**
     * Checks if the local branch is in sync with the remote branch.
     */
    public boolean isSyncWithRemote() {
        String local = copy().addParams(REV_PARSE, "@").setCollectStdout(true).execAndCheck().getStdoutAsString();
        String remote = copy().addParams(REV_PARSE, "@{u}").setCollectStdout(true).execAndCheck().getStdoutAsString();
        return local.equals(remote);
    }

    /**
     * Checks if the workspace is dirty by executing the 'git diff --quiet HEAD' command
     * and checking its exit code. Untracked files are not taken in account.
     *
     * @return true if the workspace is dirty, false otherwise.
     */
    public boolean isWorkspaceDirty() {
        // Same answer as a non-empty 'git diff HEAD --stat', without computing the diff of each file.
        int exitCode = query("diff", "--quiet", "HEAD")
                .setLogWithJekaDecorator(false)
                .setFailOnError(false)
                .exec()
                .getExitCode();
        if (exitCode == 0 || exitCode == 1) {
            return exitCode == 1;
        }
        throw new IllegalStateException("'git diff --quiet HEAD' has returned with error code " + exitCode
                + " in " + getWorkingDir());
    }

    /**
     * Returns the current commit of the Git repository.
     */
    public String getCurrentCommit() {
        String commit = query(REV_PARSE, "HEAD")
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .execAndCheck()
                .getStdoutAsString()
                .replace("\n", "");
        return commit.isEmpty() ? null : commit;
    }

    /**
     * Returns a list of tags associated with the current commit.
     */
    public List<String> getTagsOnCurrentCommit() {
        return query("tag", "-l", "--points-at", "HEAD")
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .execAndCheck()
                .getStdoutAsMultiline()
                .stream()
                    .filter(tag -> !tag.isEmpty())
                    .collect(Collectors.toList());
    }

    /**
     * Returns the last commit message as a list of strings.
     * Each line of the message is represented as a separate element in the list.
     */
    public List<String> getLastCommitMessageMultiLine() {
        return query("log", "--oneline", "--format=%B", "-n 1", "HEAD")
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .execAndCheck()
                .getStdoutAsMultiline();
    }

    /**
     * Returns the last commit message.
     */
    public String getLastCommitMessage() {
        return String.join("\n", getLastCommitMessageMultiLine());
    }

    /**
     * Extracts information from the last commit message title.
     * <p>
     * This method splits the commit message in separated words, then looks for the fist word starting
     * with the specified prefix. The returned suffix is the word found minus the prefix.
     * <p>
     * For example, if the title is 'Release:0.9.5.RC1 : Rework Dependencies', then
     * invoking this method with 'Release:' argument will return '0.9.5.RC1'.
     * <p>
     * This method returns <code>null</code> if no such prefix found.
     */
    public String extractSuffixFromLastCommitMessage(String prefix) {
        List<String> messageLines = getLastCommitMessageMultiLine();
        if (messageLines.isEmpty()) {
            return null;
        }
        String[] words = messageLines.getFirst().split(" ");
        for (String word : words) {
            if (word.startsWith(prefix)) {
                return word.substring(prefix.length());
            }
        }
        return null;
    }

    /**
     * Puts a tag at the HEAD of the current branch and pushes it to the remote repository.
     */
    public JkGit tagAndPush(String name) {
        tag(name);
        copy().addParams("push", "origin", name).execAndCheck();
        return this;
    }

    /**
     * Adds a tag at the HEAD of the current branch.
     */
    public JkGit tag(String tagName) {
        copy().addParams("tag", tagName).execAndCheck();
        return this;
    }

    /**
     * Returns version according the last commit message.
     * <p>
     * If the commit message contains a word
     * starting with the specified prefix keyword then the substring following this suffix will be
     * returned.
     * <p>
     * If no such prefix found, then a version formatted as [branch]-SNAPSHOT will be returned, or
     * [short commit hash]-SNAPSHOT if there is no current branch (detached HEAD).
     */
    public String getVersionFromCommitMessage(String prefixKeyword) {
        String afterSuffix = extractSuffixFromLastCommitMessage(prefixKeyword);
        if (afterSuffix != null) {
            return afterSuffix;
        }
        try {
            return getSnapshotVersion();
        } catch (IllegalStateException e) {
            JkLog.warn(e.getMessage());
            return JkVersion.UNSPECIFIED.getValue();
        }
    }

    /**
     * Returns version according the tags found on current commit.
     * <p>
     * If the current commit has a tag starting by <code>prefix</code> and the workspace is not dirty,
     * then the version is this tag name on the current commit.
     * <p>
     * If there is many tags starting with <code>prefix</code> on the current commit, only the last one in alphabetical order is
     * taken in account.
     * <p>
     * If no tag starting with <code>prefix</code> is present on the current commit or the workspace is dirty (not checked
     * on detached HEAD),
     * the version will value <i>[branch]-SNAPSHOT</i> ("/" replaced by "-"), or <i>[short commit hash]-SNAPSHOT</i> if there is no current
     * branch (detached HEAD).
     * <p>
     * If <code>prefix</code> is empty, any tag will match.
     */
    public String getVersionFromTag(String prefix) {
        return versionFromTag(prefix, getTagsOnCurrentCommit(), getCurrentBranch(), this::isWorkspaceDirty,
                this::getShortCommit);
    }

    // The values are passed, so that they can come from this object or from a GitState
    static String versionFromTag(String prefix, List<String> tagsOnCurrentCommit, String branch,
                                 BooleanSupplier dirty, Supplier<String> shortCommit) {
        List<String> tags = tagsOnCurrentCommit.stream()
                .filter(tag -> tag.startsWith(prefix))
                .toList();
        if (branch == null) {   // detached HEAD, as on CI: the workspace state is not checked
            JkLog.verbose("Git detached HEAD. Infer version from the tags on current commit.");
            return tags.isEmpty() ? snapshotVersion(null, shortCommit) : tags.getLast().substring(prefix.length());
        }
        if (tags.isEmpty() || dirty.getAsBoolean()) {
            return snapshotVersionOfBranch(branch);
        } else {
            return tags.getLast().substring(prefix.length());
        }
    }

    // There is no current branch on detached HEAD (e.g. pull request builds on CI).
    String getSnapshotVersion() {
        return snapshotVersion(getCurrentBranch(), this::getShortCommit);
    }

    static String snapshotVersion(String branch, Supplier<String> shortCommit) {
        return branch == null ? shortCommit.get() + JkVersion.SNAPSHOT_SUFIX : snapshotVersionOfBranch(branch);
    }

    // '/' of branch names as 'feat/x' would create sub-directories in repositories and output dirs
    private static String snapshotVersionOfBranch(String branch) {
        return branch.replace('/', '-') + JkVersion.SNAPSHOT_SUFIX;
    }

    String getShortCommit() {
        String commit = query(REV_PARSE, "--short", "HEAD")
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .execAndCheck()
                .getStdoutAsString()
                .replace("\n", "");
        JkUtilsAssert.state(!JkUtilsString.isBlank(commit), "Cannot find current Git commit in %s", getWorkingDir());
        return commit;
    }

    /**
     * Returns version according the tags found on current commit.
     *
     * @see #getVersionFromTag(String)
     */
    public String getVersionFromTag() {
        return getVersionFromTag("");
    }

    /**
     * Returns the JkVersion extracted from the tags of the current commit.
     *
     * @see #getVersionFromTag(String)
     */
    public JkVersion getJkVersionFromTag() {
        return JkVersion.of(getVersionFromTag());
    }

    /**
     * Returns the distinct last commit messages since last tag in the current branch.
     */
    public List<String> getCommitMessagesSinceLastTag() {
        String latestTag = getLatestTag();
        JkUtilsAssert.state(latestTag != null, "Latest tag not found");
        List<String> rawResults = copy()
                .addParams("log", "--oneline", getLatestTag() + "..HEAD")
                .setCollectStdout(true)
                .execAndCheck()
                .getStdoutAsMultiline();
        List<String> result = new LinkedList<>();
        for (String line : rawResults) {
            String cleaned = JkUtilsString.substringAfterFirst(line, " "); // remove commit hash
            if (cleaned.startsWith("(")) {
                cleaned = JkUtilsString.substringAfterFirst(cleaned, ") ");
            }
            result.add(cleaned);
        }
        return result.stream().distinct().collect(Collectors.toList());
    }

    /**
     * Returns the latest tag in the Git repository, or <code>null</code> if no tag is reachable from HEAD.
     */
    public String getLatestTag() {
        JkProcResult result = copy().addParams("describe", "--tags", "--abbrev=0")
                .setCollectStdout(true)
                .setCollectStderr(true)
                .setFailOnError(false)
                .exec();
        if (result.getExitCode() != 0) {
            String error = result.getStderrAsString();
            if (error.contains("No names found") || error.contains("No tags can describe")) {
                return null;
            }
            throw new IllegalStateException("Cannot get the latest Git tag: " + error.trim());
        }
        List<String> tags = result.getStdoutAsMultiline();
        return tags.isEmpty() ? null : tags.getFirst();
    }

    /**
     * Tags the remote repository with a new tag.
     * <p>
     * This method performs the following steps:
     * <ul>
     * <li> Prints the existing tags on the origin.
     * <li> Checks if the Git workspace is dirty. If it is, it prints an error message and returns.
     * <li> Checks if the current tracking branch is aligned with the remote branch. If it is not, it prints an error message and returns.
     * <li> Prompts the user to enter a new tag.
     * <li> Tags the current commit with the new tag and pushes the tag to the remote repository.
     * </ul>
     *
     * Note: It is necessary to have a clean Git workspace and a tracking branch aligned with the remote branch
     *       in order to tag the remote repository.
     */
    public void tagRemote() {
        JkLog.info("Existing tags on origin :");
        this.copy().setLogWithJekaDecorator(true).addParams("ls-remote", "--tag", "--sort=creatordate", "origin").execAndCheck();
        if (this.isWorkspaceDirty()) {
            JkLog.info("Git workspace is dirty. Please clean your Git workspace and retry");
            return;
        }
        if (!this.isSyncWithRemote()) {
            JkLog.info("The current tracking branch is not aligned with the remote. Please update/push and retry.");
            return;
        }
        JkLog.info("You are about to tag commit : " + this.getCurrentCommit());
        final String newTag = JkPrompt.ask("Enter new tag : ");
        this.setLogCommand(true).tagAndPush(newTag);
    }

    /**
     * Executes a Git diff command between the specified commits and returns a list of files changed.
     *
     * @param commitFrom The starting commit of the diff.
     * @param commitTo The ending commit of the diff. This can value <i>HEAD</i>.
     * @return A FileList instance containing the list of files changed between the two commits.
     */
    public FileList diiff(String commitFrom, String commitTo) {
        List<String> rawResults = copy()
                .addParams("--no-pager", "diff", "--name-only", commitFrom, commitTo)
                .setCollectStdout(true)
                .execAndCheck()
                .getStdoutAsMultiline();
        return new FileList(rawResults);
    }

    /**
     * Retrieves the commit hash associated with a specified tag from a remote Git repository.
     * If the tag is blank, the HEAD reference is used instead.
     *
     * @param tag The tag name whose associated commit is to be fetched.
     *            If blank, the HEAD reference will be used.
     * @return The commit hash associated with the given tag, or null if no commit is found.
     */
    public String getRemoteTagCommit(String repoUrl, String tag) {
        String tagRef = JkUtilsString.isBlank(tag) ? "HEAD" : "refs/tags/" + tag;
        JkGit git = this.copy()
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .addParams("ls-remote", repoUrl, tagRef);
        if (!JkUtilsString.isBlank(tag)) {
            git.addParams(tagRef + PEELED_SUFFIX);
        }
        List<String> lines = git.exec().getStdoutAsMultiline().stream()
                .filter(line -> !JkUtilsString.isBlank(line))
                .collect(Collectors.toList());
        if (lines.isEmpty()) {
            return null;
        }
        return peeled(lines.stream().map(Tag::ofGitCmdlineResult).collect(Collectors.toList()))
                .getFirst().commitHash;
    }

    /**
     * Retrieves a list of tags from a remote Git repository.
     */
    public List<String> getRemoteTagAsStrings(String repoUrl) {
        return getRemoteTags(repoUrl).stream().map(Tag::getName).collect(Collectors.toList());
    }

    /**
     * Retrieves a list of tags from a remote Git repository.
     *
     * @param repoUrl The URL of the remote Git repository to fetch tags from.
     * @return A list of Tag objects representing the tags available in the remote Git repository.
     */
    public List<Tag> getRemoteTags(String repoUrl) {
        List<Tag> result = copy()
                .setCollectStdout(true)
                .setLogWithJekaDecorator(false)
                .addParams("ls-remote", "--tags", repoUrl).exec().getStdoutAsMultiline().stream()
                .map(Tag::ofGitCmdlineResult)
                .collect(Collectors.toList());
        if (result.size() == 1 && JkUtilsString.isBlank(result.getFirst().name)) {
            return Collections.emptyList();
        }
        return peeled(result);
    }

    // An annotated tag 'X' is listed with the hash of the tag object, then as 'X^{}' with the hash of its commit.
    // Returns each tag once, with the hash of its commit.
    private static List<Tag> peeled(List<Tag> tags) {
        Map<String, String> peeledCommits = new HashMap<>();
        tags.stream()
                .filter(tag -> tag.name.endsWith(PEELED_SUFFIX))
                .forEach(tag -> peeledCommits.put(
                        JkUtilsString.substringBeforeLast(tag.name, PEELED_SUFFIX), tag.commitHash));
        return tags.stream()
                .filter(tag -> !tag.name.endsWith(PEELED_SUFFIX))
                .map(tag -> new Tag(tag.name, peeledCommits.getOrDefault(tag.name, tag.commitHash)))
                .collect(Collectors.toList());
    }

    /**
     * Retrieves the default branch of a remote Git repository specified by its URL.
     * This method uses the 'git ls-remote --symref' command to identify the default branch.
     * If no default branch is found, or the repository URL is invalid, this method returns null.
     */
    public String getRemoteDefaultBranch(String repoUrl) {
        List<String> lines = copy()
                .setCollectStdout(true)
                .setLogWithJekaDecorator(false)
                .addParams("ls-remote", "--symref", repoUrl).exec().getStdoutAsMultiline();
        if (lines.isEmpty() || !lines.getFirst().contains(REFS_HEADS)) {
            JkLog.debug("No default branch found in  %s. Returns null.", repoUrl);
            return null;
        }
        String partial = JkUtilsString.substringAfterFirst(lines.getFirst().replace("\t", " "), REFS_HEADS);
        return JkUtilsString.substringBeforeFirst(partial, " ");

    }

    @Override
    public JkGit copy() {
        return new JkGit(this);
    }

    /**
     * Any command that may change the repository discards the Git state shared by
     * {@link JkVersionFromGit#ofShared(Path, String)}, so that it is read again.
     */
    @Override
    public JkProcResult exec() {
        Consumer<JkGit> observer = EXEC_OBSERVER.get();
        if (observer != null) {
            observer.accept(this);
        }
        try {
            return super.exec();
        } finally {
            if (!readOnly) {
                GitState.clearShared();
            }
        }
    }

    /**
     * Returns the commit HEAD points at, or <code>null</code> if there is none: no Git repository,
     * or no commit yet.
     */
    String findHeadCommit() {
        JkProcResult result = query(REV_PARSE, "--verify", "--quiet", "HEAD")
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .setFailOnError(false)
                .exec();
        if (result.getExitCode() != 0) {
            return null;
        }
        String commit = result.getStdoutAsString().replace("\n", "").trim();
        return commit.isEmpty() ? null : commit;
    }

    // A copy of this object, for a command that only reads the local repository
    private JkGit query(String... params) {
        JkGit git = copy().addParams(params);
        git.readOnly = true;
        return git;
    }


    private JkProcResult execAndCheck() {
        JkProcResult procResult = exec();
        if (procResult.getExitCode() != 0) {
            if (!copy().isOnGitRepo()) {
                throw new JkException("Cannot find a Git repository from " + this.getWorkingDir());
            }
        }
        return procResult;
    }

    public static class FileList {

        private final List<String> files;

        private FileList(List<String> files) {
            this.files = files;
        }

        public List<String> get() {
            return Collections.unmodifiableList(files);
        }

        public boolean hasFileStartingWith(String prefix) {
            return files.stream().anyMatch(file -> file.startsWith(prefix));
        }
    }

    public static class Tag {

        private final String commitHash;

        private final String name;

        private Tag(String name, String commitHash) {
            this.commitHash = commitHash;
            this.name = name;
        }

        public static Tag of(String rawName, String commitHash) {
            return new Tag(rawName, commitHash);
        }

        public static Tag ofGitCmdlineResult(String rawNResult) {
            String withoutTab = rawNResult.replace("\t", " ").trim();
            String commit = JkUtilsString.substringBeforeFirst(withoutTab, " ");
            String rawTag = JkUtilsString.substringAfterLast(withoutTab, " ");
            String name = JkUtilsString.substringAfterFirst(rawTag, REFS_TAGS);
            return new Tag(name, commit);
        }

        /**
         * Compares {@link Tag} objects by their version names.
         * Extracts version names from tag's presentable names using {@link Tag#getName()},
         * converts them to {@link JkVersion} with {@link JkVersion#of(String)},
         * and compares using {@link JkVersion#compareTo(JkVersion)}.
         */
        public static final Comparator<Tag> VERSION_NAMING_COMPARATOR = new Comparator<Tag>() {

            @Override
            public int compare(Tag o1, Tag o2) {
                return JkVersion.of(o1.getName()).compareTo(JkVersion.of(o2.getName()));
            }
        };

        public String getCommitHash() {
            return commitHash;
        }

        public String getName() {
            return name;
        }

        @Override
        public String toString() {
            return getName();
        }

    }

}
