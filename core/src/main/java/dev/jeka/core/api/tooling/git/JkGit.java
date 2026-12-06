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
 * Process running the <code>git</code> command in a given working dir, with methods for common queries
 * (branch, commit, tags, versions) and operations (tag, push).
 */
public final class JkGit extends JkAbstractProcess<JkGit> {

    private static final String LS_REMOTE = "ls-remote";
    private static final String ORIGIN = "origin";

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
     * Creates a Git process running in the specified working dir.
     */
    public static JkGit of(Path dir) {
        return new JkGit().setWorkingDir(dir);
    }

    /**
     * Creates a Git process running in the specified working dir.
     */
    public static JkGit of(String dir) {
        return of(Paths.get(dir));
    }

    /**
     * Creates a Git process running in the current working dir.
     */
    public static JkGit of() {
        return of("");
    }

    /**
     * Executes <code>git</code> with the specified arguments in the current working dir. Each argument is
     * converted with {@link Object#toString()}.
     */
    public static void exec(Object ...args) {
        String[] commands = Arrays.stream(args).map(Object::toString).toArray(String[]::new);
        JkGit.of().execCmd(commands);
    }

    /**
     * Returns the current branch name, or <code>null</code> on detached HEAD.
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
     * Returns the URL of the "origin" remote.
     */
    public String getRemoteUrl() {
        return this.copy()
                .setCollectStdout(true)
                .setLogWithJekaDecorator(false)
                .addParams("remote", "get-url", ORIGIN).exec().getStdoutAsMultiline().getFirst();
    }

    /**
     * Returns <code>true</code> if the working dir is inside the work tree of a Git repository.
     */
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
     * Returns <code>true</code> if HEAD points at the same commit as its upstream branch.
     */
    public boolean isSyncWithRemote() {
        String local = copy().addParams(REV_PARSE, "@").setCollectStdout(true).execAndCheck().getStdoutAsString();
        String remote = copy().addParams(REV_PARSE, "@{u}").setCollectStdout(true).execAndCheck().getStdoutAsString();
        return local.equals(remote);
    }

    /**
     * Returns <code>true</code> if the workspace has uncommitted changes on tracked files, staged or not,
     * as told by <code>git diff --quiet HEAD</code>. Untracked files are not taken into account.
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
     * Returns the full hash of the commit HEAD points at.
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
     * Returns the tags on the current commit, in alphabetical order.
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
     * This method splits the first line of the commit message into words, then looks for the first word starting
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
     * Puts a tag on HEAD and pushes it to the "origin" remote.
     */
    public JkGit tagAndPush(String name) {
        tag(name);
        copy().addParams("push", ORIGIN, name).execAndCheck();
        return this;
    }

    /**
     * Puts a lightweight tag on HEAD.
     */
    public JkGit tag(String tagName) {
        copy().addParams("tag", tagName).execAndCheck();
        return this;
    }

    /**
     * Returns a version inferred from the last commit message.
     * <p>
     * If the title of the commit message contains a word starting with the specified prefix keyword, the
     * rest of this word is returned (see {@link #extractSuffixFromLastCommitMessage(String)}).
     * <p>
     * Otherwise, a version formatted as [branch]-SNAPSHOT is returned, or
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
     * Returns a version inferred from the tags on the current commit.
     * <p>
     * If the current commit has a tag starting with <code>prefix</code> and the workspace is not dirty,
     * the version is this tag name, without the prefix.
     * <p>
     * If there are several tags starting with <code>prefix</code> on the current commit, only the last one in
     * alphabetical order is taken into account.
     * <p>
     * If no tag starting with <code>prefix</code> is present on the current commit, or if the workspace is dirty
     * (not checked on detached HEAD), the version is <i>[branch]-SNAPSHOT</i> ("/" replaced by "-"), or
     * <i>[short commit hash]-SNAPSHOT</i> if there is no current branch (detached HEAD).
     * <p>
     * If <code>prefix</code> is empty, any tag matches.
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
     * Same as {@link #getVersionFromTag(String)}, without tag prefix.
     */
    public String getVersionFromTag() {
        return getVersionFromTag("");
    }

    /**
     * Same as {@link #getVersionFromTag()}, but returns a {@link JkVersion}.
     */
    public JkVersion getJkVersionFromTag() {
        return JkVersion.of(getVersionFromTag());
    }

    /**
     * Returns the titles of the commits made since the latest tag reachable from HEAD, without duplicates,
     * most recent first.
     *
     * @throws IllegalStateException if no tag is reachable from HEAD.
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
     * Returns the most recent tag reachable from HEAD, or <code>null</code> if there is none.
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
     * Interactively tags the current commit and pushes the tag to the "origin" remote.
     * <p>
     * This method performs the following steps:
     * <ul>
     * <li> Prints the existing tags on origin.</li>
     * <li> Checks if the Git workspace is dirty. If it is, it prints a message and returns.</li>
     * <li> Checks if the current branch is aligned with its upstream branch. If it is not, it prints a message
     *      and returns.</li>
     * <li> Prompts the user to enter a new tag.</li>
     * <li> Tags the current commit with the new tag and pushes the tag to origin.</li>
     * </ul>
     */
    public void tagRemote() {
        JkLog.info("Existing tags on origin :");
        this.copy().setLogWithJekaDecorator(true).addParams(LS_REMOTE, "--tag", "--sort=creatordate", ORIGIN).execAndCheck();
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
     * Returns the files changed between the specified commits, as given by <code>git diff --name-only</code>.
     *
     * @param commitFrom The starting commit of the diff.
     * @param commitTo The ending commit of the diff. It can be <i>HEAD</i>.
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
     * Returns the hash of the commit a tag of a remote Git repository points at. For an annotated tag, this is
     * the commit, not the tag object.
     *
     * @param repoUrl The URL of the remote repository.
     * @param tag The tag name. If blank, the remote HEAD is used instead.
     * @return The commit hash, or <code>null</code> if the tag is not found.
     */
    public String getRemoteTagCommit(String repoUrl, String tag) {
        String tagRef = JkUtilsString.isBlank(tag) ? "HEAD" : REFS_TAGS + tag;
        JkGit git = this.copy()
                .setLogWithJekaDecorator(false)
                .setCollectStdout(true)
                .addParams(LS_REMOTE, repoUrl, tagRef);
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
     * Returns the names of the tags of a remote Git repository.
     */
    public List<String> getRemoteTagAsStrings(String repoUrl) {
        return getRemoteTags(repoUrl).stream().map(Tag::getName).collect(Collectors.toList());
    }

    /**
     * Returns the tags of a remote Git repository, each with the hash of the commit it points at.
     *
     * @param repoUrl The URL of the remote Git repository.
     */
    public List<Tag> getRemoteTags(String repoUrl) {
        List<Tag> result = copy()
                .setCollectStdout(true)
                .setLogWithJekaDecorator(false)
                .addParams(LS_REMOTE, "--tags", repoUrl).exec().getStdoutAsMultiline().stream()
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
     * Returns the default branch of a remote Git repository, as told by <code>git ls-remote --symref</code>,
     * or <code>null</code> if none is found.
     */
    public String getRemoteDefaultBranch(String repoUrl) {
        List<String> lines = copy()
                .setCollectStdout(true)
                .setLogWithJekaDecorator(false)
                .addParams(LS_REMOTE, "--symref", repoUrl).exec().getStdoutAsMultiline();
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

    /**
     * A list of file paths, relative to the repository root, as returned by a Git command.
     */
    public static class FileList {

        private final List<String> files;

        private FileList(List<String> files) {
            this.files = files;
        }

        /**
         * Returns the file paths, as an unmodifiable list.
         */
        public List<String> get() {
            return Collections.unmodifiableList(files);
        }

        /**
         * Returns <code>true</code> if a file path starts with the specified prefix.
         */
        public boolean hasFileStartingWith(String prefix) {
            return files.stream().anyMatch(file -> file.startsWith(prefix));
        }
    }

    /**
     * A Git tag, with the hash of the commit it points at.
     */
    public static class Tag {

        private final String commitHash;

        private final String name;

        private Tag(String name, String commitHash) {
            this.commitHash = commitHash;
            this.name = name;
        }

        /**
         * Creates a tag.
         */
        public static Tag of(String rawName, String commitHash) {
            return new Tag(rawName, commitHash);
        }

        /**
         * Creates a tag from a line printed by <code>git ls-remote</code>, as
         * "&lt;hash&gt; refs/tags/&lt;name&gt;".
         */
        public static Tag ofGitCmdlineResult(String rawNResult) {
            String withoutTab = rawNResult.replace("\t", " ").trim();
            String commit = JkUtilsString.substringBeforeFirst(withoutTab, " ");
            String rawTag = JkUtilsString.substringAfterLast(withoutTab, " ");
            String name = JkUtilsString.substringAfterFirst(rawTag, REFS_TAGS);
            return new Tag(name, commit);
        }

        /**
         * Compares tags by their names, read as versions with {@link JkVersion#of(String)}.
         */
        public static final Comparator<Tag> VERSION_NAMING_COMPARATOR = new Comparator<Tag>() {

            @Override
            public int compare(Tag o1, Tag o2) {
                return JkVersion.of(o1.getName()).compareTo(JkVersion.of(o2.getName()));
            }
        };

        /**
         * Returns the hash of the commit this tag points at.
         */
        public String getCommitHash() {
            return commitHash;
        }

        /**
         * Returns the name of this tag.
         */
        public String getName() {
            return name;
        }

        @Override
        public String toString() {
            return getName();
        }

    }

}
