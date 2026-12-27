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

import dev.jeka.core.internal.system.Prompt;
import dev.jeka.core.internal.system.BusyIndicator;
import dev.jeka.core.api.system.*;
import dev.jeka.core.api.text.JkColumnText;
import dev.jeka.core.api.tooling.git.JkGit;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.tool.JkDoc;
import dev.jeka.core.tool.JkDocUrl;
import dev.jeka.core.api.system.JkException;
import dev.jeka.core.tool.KBean;

import java.util.List;
import java.util.Optional;

@JkDoc("""
        Provides a way to install, update, or remove applications from the user PATH.

        Applications are installed from a Git repository and built by the client before installation.

        Runtime modes:
        - JVM: Runs on a Jeka-managed JDK, installed in ~/.jeka/apps
        - NATIVE: Compiled as a native executable
        - BUNDLE: Runs with a tailored JRE bundled with the app, which JeKa opens for you to install. macOS and Windows only.""")
@JkDocUrl("https://jeka-dev.github.io/jeka/reference/kbeans-app/")
public class AppKBean extends KBean {

    private static final String LAST_COMMIT_WILL_BE_INSTALLED = "Last commit from branch %s will be installed.";
    private static final String VERSION_WILL_BE_INSTALLED = "Version %s will be installed.";
    private static final String ENTER_KEY = "<ENTER>";

    private static final PropFile GLOBAL_PROP_FILE = new PropFile(JkLocator.getGlobalPropertiesFile());

    private AppManager appManager =  AppManager.of();

    private static final String COLUMN_SEPARATOR = SystemUtils.IS_WINDOWS ? " | " : " │ ";

    @JkDoc("Git Remote repository URL of the app to install.")
    public String repo;

    @JkDoc("Specifies the name of the app to install, update or uninstall.")
    public String name;

    @JkDoc("Git tag to install, the full hash of a commit, or '@' for the last commit of the default branch. " +
            "When set, no version is asked.")
    public String tag;

    @JkDoc("If true, 'uninstall' does not fail when no app has the specified name.")
    public boolean force;

    @JkDoc("Short description of the app provided by the application author.")
    public String description;

    @JkDoc("Specifies the url to trust.")
    public String url;

    @JkDoc("""
            Runtime mode for app installation:
            - JVM (default): Runs on a Jeka-managed JDK, installed in ~/.jeka/apps (on your PATH)
            - NATIVE: Compiled as a native executable, installed in ~/.jeka/apps (on your PATH)
            - BUNDLE: Bundled with a tailored JRE. JeKa opens the folder holding the bundle (a .dmg on macOS),
              for you to install it. macOS and Windows only.
            """)
    public RuntimeMode runtime = RuntimeMode.JVM;

    @JkDoc("""
            Builds and installs the app to make it available in PATH.
            Use `repo=[Git URL]` to set the source repository.
            Use `runtime=JVM|NATIVE|BUNDLE` to specify the runtime mode.""")
    public void install() {
        String gitUrl = this.repo;
        if (StringUtils.isBlank(gitUrl)) {
            JkLog.info("You must specify the git url using 'repo=[Git URL]'.");
            return;
        }
        String[] repoAndTagOption = splitTagFragment(this.repo, this.tag);
        String remoteUrl = repoAndTagOption[0];
        tag = repoAndTagOption[1];
        String suggestedAppName = name;
        boolean shouldAskAppName = StringUtils.isBlank(name);
        if (!remoteUrl.contains(":")) {

            // referencing catalog app
            if (remoteUrl.contains("@")) {
                suggestedAppName = StringUtils.substringBeforeFirst(remoteUrl, "@");
                shouldAskAppName = false;
                Catalog.AppInfo appInfo = Catalogs.findApp(remoteUrl);
                if (appInfo == null) {
                    JkLog.error("No app or catalog found for: " + remoteUrl);
                    return;
                }
                remoteUrl = appInfo.repo;
            } else {
                remoteUrl = Catalog.GITHUB_URL + remoteUrl;
            }
        }
        if (!confirmIfAlreadyInstalled(remoteUrl)) {
            JkLog.info("Installation aborted by user.");
            return;
        }
        if (StringUtils.isBlank(suggestedAppName)) {
            suggestedAppName = appNameFromRepo(remoteUrl);
        }

        // Ask for tag/version
        BusyIndicator.start(JkLog.getOutPrintStream(), "Fetching info from Git");
        String branch = appManager.getRemoteDefaultBranch(remoteUrl);
        JkLog.debug("Use default branch: %s", JkAnsi.colorize(JkAnsi.Color.MAGENTA, branch));
        TagBucket tagBucket = appManager.getRemoteTagBucketFromGitUrl(remoteUrl);
        BusyIndicator.stop();

        boolean allowed = checkSecurityFlow(remoteUrl);
        if (!allowed) {
            JkLog.info("Installation aborted by user.");
            return;
        }
        final RepoAndTag repoAndTag = chooseRepoAndTag(remoteUrl, tagBucket, branch);

        suggestedAppName = chooseAppName(suggestedAppName, shouldAskAppName);
        String appName = suggestedAppName;


        // Install built app in target folder

        appManager.install(appName, repoAndTag, runtime);

        if (!RuntimeMode.BUNDLE.equals(runtime)) {
            JkLog.info("App has been installed in %s.", appManager.appDir);
            JkLog.info("Run with: %s", JkAnsi.colorize(JkAnsi.Color.YELLOW, suggestedAppName));
        }
    }

    // Returns false if the repository is already installed and the user does not want another version
    boolean confirmIfAlreadyInstalled(String remoteUrl) {
        List<AppManager.AppVersion> installedAppsForRepo = appManager.getAppVersionsForRepo(remoteUrl);
        if (installedAppsForRepo.isEmpty() || !StringUtils.isBlank(tag)) {
            return true;
        }
        JkLog.info("This repository has been already installed for following app/versions:");
        installedAppsForRepo.forEach(System.out::println);
        String response = ask("Do you want to install another version? %s:", JkAnsi.colorize(JkAnsi.Color.YELLOW, "[N,y]")).trim();
        return response.equalsIgnoreCase("y");
    }

    static String appNameFromRepo(String remoteUrl) {
        String result = StringUtils.substringAfterLast(remoteUrl, "/").toLowerCase();
        if (result.endsWith(".git")) {
            result = StringUtils.substringBeforeLast(result, ".git");
        }
        return result;
    }

    RepoAndTag chooseRepoAndTag(String remoteUrl, TagBucket tagBucket, String branch) {

        // Tag set from options
        if (!StringUtils.isBlank(tag)) {
            return repoAndTagFromOption(tag, remoteUrl, tagBucket, branch);
        }

        // No tag available
        if (tagBucket.tags.isEmpty()) {
            JkLog.info("No tags found in remote Git repository. Last commit from branch <%s> will be installed.",
                    JkAnsi.colorize(JkAnsi.Color.MAGENTA, branch));
            return new RepoAndTag(remoteUrl, null);
        }

        // 1 tag available
        if (tagBucket.tags.size() == 1) {
            String singleTag = tagBucket.tags.getFirst().getName();
            JkLog.info("Found one tag '%s' in the remote Git repository.", JkAnsi.colorize(JkAnsi.Color.MAGENTA, singleTag));
            String response = ask("Do you want to install the tag '%s' or last commit on branch %s:? " +
                    "[%s = last commit, %s = '%s' tag]:",
                    JkAnsi.colorize(JkAnsi.Color.MAGENTA, singleTag),
                    JkAnsi.colorize(JkAnsi.Color.MAGENTA, branch),
                    JkAnsi.colorize(JkAnsi.Color.YELLOW, "@"),
                    JkAnsi.colorize(JkAnsi.Color.YELLOW, ENTER_KEY),
                    JkAnsi.colorize(JkAnsi.Color.MAGENTA, singleTag));
            if ("@".equals(response)) {
                JkLog.info(LAST_COMMIT_WILL_BE_INSTALLED, JkAnsi.colorize(JkAnsi.Color.MAGENTA, branch));
                return new RepoAndTag(remoteUrl, null);
            }
            JkLog.info(VERSION_WILL_BE_INSTALLED, JkAnsi.colorize(JkAnsi.Color.MAGENTA, singleTag));
            return new RepoAndTag(remoteUrl, singleTag);
        }

        // many tags available
        JkLog.info("List of available tags:");
        tagBucket.tags.forEach(System.out::println);
        return new RepoAndTag(remoteUrl, askTag(tagBucket, branch));
    }

    // Returns the chosen tag, or an empty string for the last commit
    String askTag(TagBucket tagBucket, String branch) {
        String highest = tagBucket.getHighestVersion();
        while (true) {
            String response = ask("Enter the version to install [%s = last commit /" +
                    " %s = '%s' tag]:",
                            JkAnsi.colorize(JkAnsi.Color.YELLOW, "@"),
                            JkAnsi.colorize(JkAnsi.Color.YELLOW, ENTER_KEY),
                            JkAnsi.colorize(JkAnsi.Color.MAGENTA, highest)
                    ).trim();
            if (StringUtils.isBlank(response)) {
                JkLog.info(VERSION_WILL_BE_INSTALLED, JkAnsi.colorize(JkAnsi.Color.MAGENTA, highest));
                return highest;
            }
            if (response.equalsIgnoreCase("@")) {
                JkLog.info(LAST_COMMIT_WILL_BE_INSTALLED, JkAnsi.colorize(JkAnsi.Color.MAGENTA, branch));
                return "";
            }
            if (tagBucket.hasTag(response)) {
                JkLog.info(VERSION_WILL_BE_INSTALLED, JkAnsi.colorize(JkAnsi.Color.MAGENTA, response));
                return response;
            }
            JkLog.info("The tag '%s' is not on the list. Please, choose one from the list.",
                    JkAnsi.colorize(JkAnsi.Color.MAGENTA, response));
        }
    }

    String chooseAppName(String suggestedAppName, boolean shouldAskAppName) {
        if (runtime == RuntimeMode.BUNDLE) {
            return suggestedAppName;
        }
        boolean nameOk = !shouldAskAppName && (name == null || !systemFiles().contains(name));
        return nameOk ? suggestedAppName : askAppName(suggestedAppName);
    }

    String askAppName(String suggestedAppName) {
        boolean retry = false;
        while (true) {
            String response;
            if (appManager.installedAppNames().contains(suggestedAppName)) {
                if (!retry) {
                    JkLog.info("An application named '%s' is already installed.", JkAnsi.colorize(JkAnsi.Color.YELLOW, suggestedAppName));
                }
                response = ask("Choose a new name for the application:").trim();
            } else {
                String suggestName = appManager.suggestName(suggestedAppName);
                response = ask("Choose a name for this application. Press %s to select '%s':",
                                JkAnsi.colorize(JkAnsi.Color.YELLOW, ENTER_KEY),
                                JkAnsi.colorize(JkAnsi.Color.YELLOW, suggestName))
                        .trim();
                if (response.isEmpty()) {
                    response = suggestName;
                }
            }
            retry = true;
            if (isAppNameAccepted(response)) {
                return response;
            }
        }
    }

    // Explains why the name is not accepted, if so
    boolean isAppNameAccepted(String appName) {
        if (!AppManager.isAppNameValid(appName)) {
            JkLog.info("Sorry, application name should only contain alphanumeric characters or '-'.");
            return false;
        }
        if (appName.length() > 32) {
            JkLog.info("Sorry, application name should contain between 0 and 32 characters.");
            return false;
        }
        if (systemFiles().contains(appName)) {
            JkLog.info("Sorry, application name should not be a jeka system name as %s.",
                    JkAnsi.colorize(JkAnsi.Color.YELLOW, systemFiles().toString()));
            return false;
        }
        if (appManager.installedAppNames().contains(appName)) {
            JkLog.info("Sorry, the application name `%s` is already used by another app", JkAnsi.colorize(JkAnsi.Color.YELLOW, appName));
            JkLog.info("Installed programs are:");
            appManager.installedAppNames().forEach(JkLog::debug);
            return false;
        }
        return true;
    }

    @JkDoc("Updates an app from the given name.\n" +
            "Use `name=[app-name]` to specify the app name.")
    public void update() {
        final String appName;
        if (StringUtils.isBlank(name)) {
            list();
            appName = ask("Which app do you want to update?:").trim();
        } else {
            appName = name.trim();
        }
        if (!appManager.installedAppNames().contains(appName)) {
            throw new JkException("No app named '%s' found. Installed apps: %s", appName,
                    appManager.installedAppNames());
        }
        Optional<String> pinnedCommit = appManager.findPinnedCommit(appName);
        if (pinnedCommit.isPresent()) {
            JkLog.info("App %s is pinned to commit %s: it is not updated. To change its version, uninstall it, then install " +
                    "it again.", appName, pinnedCommit.get());
            return;
        }
        Optional<GitTag> optionalGitTag = appManager.getCurrentTag(appName);
        boolean updated;

        boolean isVersion = optionalGitTag.map(GitTag::isVersion).orElse(false);
        if (isVersion) {
            updated = updateToNewerTag(appName, optionalGitTag.get().value);

        // Tag is not a version (as 'latest', 'dev',....) or there is no tag (last commit)
        // We keep the same tag, but update its content
        } else {
            updated = updateTagContentWorkflow(appName, optionalGitTag.orElse(null));
        }

        if (updated) {
            JkLog.info("App %s has been updated.", JkAnsi.colorize(JkAnsi.Color.YELLOW, appName));
        }
    }

    @JkDoc("Uninstalls an app from the user's PATH.\n" +
            "Use `name=[app-name]` to specify the app.")
    public void uninstall() {
        final String appName;
        if (StringUtils.isBlank(name)) {
            list();
            appName = ask("Which app do you want to uninstall?:").trim();
        } else {
            appName = name.trim();
        }
        boolean found = appManager.uninstall(appName);
        if (!found) {
            String message = String.format("No app named '%s' found. Installed apps: %s", appName,
                    appManager.installedAppNames());
            if (!force) {
                throw new JkException(message + ". Use 'force=true' to ignore it.");
            }
            JkLog.warn(message);
        } else {
            JkLog.info("Application %s uninstalled.", JkAnsi.colorize(JkAnsi.Color.YELLOW, appName));
        }
    }

    @JkDoc("Lists installed Jeka commands in the user's PATH.")
    public void list() {
        List<String> installedAppNames = appManager.installedAppNames();
        if (installedAppNames.isEmpty()) {
            JkLog.info("No installed app found.");
            return;
        }
        JkColumnText text = JkColumnText.ofSingle(4, 55)  // appName
                .addColumn(15, 70)  // repo url
                .addColumn(3, 10)   // tag
                .addColumn(8, 32)       // update status
                .addColumn(4, 8)       // native
                .setSeparator(JkAnsi.colorize(JkAnsi.Color.YELLOW, COLUMN_SEPARATOR));

        BusyIndicator.start(JkLog.getOutPrintStream(),"Querying Git repos...");
        text.add(  // Can't use ansi color in table, cause ansi chars  will be truncated.
                "APP NAME",
                "REPO",
                "VERSION",
                "STATUS",
                "RUNTIME");
        for (String appName : installedAppNames) {
            AppInfo appInfo = appManager.getAppInfo(appName);
            String update = appInfo.updateInfo;
            String repoUrl = appInfo.isRepoMissing ? "!!Missing"
                    : appInfo.repoAndTag.repoUrl;
            String appTag = appInfo.isRepoMissing ? "" : appInfo.repoAndTag.tag;
            text.add(appName, repoUrl, appTag, update, appInfo.isNative ? "native" : "jvm");
        }
        BusyIndicator.stop();
        JkLog.info(JkAnsi.colorize(JkAnsi.Color.MAGENTA, "Installed apps:"));
        JkLog.info(text.toString());
        String msg = " Bundled applications are not listed here since they are installed outside of JeKa's management.";
        JkLog.info(JkAnsi.colorize(JkAnsi.Color.YELLOW, "*") + JkAnsi.of().a(JkAnsi.Attribute.INTENSITY_FAINT).a(msg).reset().toString());
    }

    @JkDoc("""
            Adds permanently the url to the trusted list.
            The urls starting with the specified prefix will be automatically trusted.
            Use 'url=my.host/my.path/' to specify the prefix.""")
    public void trustUrl() {
        SecurityChecker.addTrustedUrl(url);
    }



    @JkDoc("Lists application catalogs, or the apps of a catalog with 'name=<catalog>'.")
    public void catalog() {
        if (StringUtils.isBlank(name)) {
            Catalogs.print();
            JkLog.info("Run: %s to list apps of a given catalog.",
                    JkAnsi.colorize(JkAnsi.Color.YELLOW, "jeka app: catalog name=<catalogName>"));
        } else {
            Catalog catalog = Catalogs.getCatalog(name);
            if (catalog == null) {
                JkLog.error("Catalog not found: " + JkAnsi.colorize(JkAnsi.Color.MAGENTA, name));
                return;
            }
            JkLog.info("Apps referenced in catalog %s:", JkAnsi.colorize(JkAnsi.Color.MAGENTA, name));
            JkLog.info("");
            catalog.print(name);
        }
    }

    @JkDoc("""
            Shows the details of an app of a catalog: description, repository, and the commands to run or install it.
            Use 'repo=<app>@<catalog>', as for 'install'.""")
    public void info() {
        String error = Catalogs.printApp(repo);
        if (error != null) {
            JkLog.error(error);
        }
    }

    private static List<String> systemFiles() {
        return  List.of("jeka", "jeka.bat", "jeka-update");
    }

    private boolean checkSecurityFlow(String gitUrl) {
        if (SecurityChecker.isAllowed(gitUrl)) {
            return true;
        }
        String sanitizedUrl = SecurityChecker.parseGitUrl(gitUrl);
        String urlPath = sanitizedUrl;
        if (!sanitizedUrl.endsWith("/")) {
            urlPath += "/";
        }

        JkLog.info("Host/path '%s' is not in present in the trusted list.", JkAnsi.colorize(JkAnsi.Color.MAGENTA, urlPath), GLOBAL_PROP_FILE);
        String response = ask("Add? %s:", JkAnsi.colorize(JkAnsi.Color.YELLOW, "[N,y]")).trim();
        if ("y".equalsIgnoreCase(response)) {
            SecurityChecker.addTrustedUrl(gitUrl);
            return true;
        }
        return false;
    }

    /**
     * @param gitTag Maybe null
     */
    boolean updateTagContentWorkflow(String appName, GitTag gitTag) {
        if (gitTag == null) {
            JkLog.info("Updating content to last commit.");
        } else {
            JkLog.info("Updating content for tag '%s'.", JkAnsi.colorize(JkAnsi.Color.MAGENTA, gitTag.value));
        }

        AppManager.UpdateStatus status = appManager.getTagCommitStatus(appName, gitTag);
        if (status == AppManager.UpdateStatus.TAG_DELETED) {
            return updateOnDeletedTag(appName, gitTag);
        }
        if (status == AppManager.UpdateStatus.UP_TO_DATE) {
            if (gitTag != null) {
                JkLog.info("Version %s is up-to-date. No action needed.", JkAnsi.colorize(JkAnsi.Color.MAGENTA, gitTag.value));
            } else {
                JkLog.info("Up-to-date. No action needed.");
            }
            return false;
        }
        if (status == AppManager.UpdateStatus.OUTDATED) {
            if (gitTag != null) {
                appManager.updateWithTag(appName, gitTag.value);
                JkLog.info("Updating tag '%s' content.", JkAnsi.colorize(JkAnsi.Color.MAGENTA, gitTag.value));
            } else {
                appManager.updateToLastCommit(appName);
            }
            return true;
        }
        return true;
    }

    // Asks the user what to do as the tag has been deleted on the remote. Returns true if the app is updated.
    boolean updateOnDeletedTag(String appName, GitTag gitTag) {
        JkLog.info("Remote tag '%s' has been deleted. Existing tags are:", gitTag.value);
        appManager.getRemoteTags(appName).forEach(JkLog::info);
        while (true) {
            String userResponse = ask("Do you want to abort (A), update on the last commit of default branch (D)," +
                    " or choose a tag (T)?").trim().toUpperCase();
            switch (userResponse) {
                case "A" -> {
                    JkLog.info("Update aborted by user.");
                    return false;
                }
                case "D" -> {
                    appManager.updateWithTag(appName, null);
                    return true;
                }
                case "T" -> {
                    String chosenTag = ask("Choose a tag from the list above:").trim();
                    appManager.updateWithTag(appName, chosenTag);
                    return true;
                }
                default -> JkLog.info("Please answer A, D or T.");
            }
        }
    }

    private boolean updateToNewerTag(String appName, String currentTag) {
        TagBucket tagBucket = appManager.getRemoteTagBucketFromAppName(appName);
        List<String> higherVersions = tagBucket.getHighestVersionsThan(currentTag);
        if (!higherVersions.isEmpty()) {
            String highestVersion = tagBucket.getHighestVersion();
            String response = ask("Found the latest version %s. Update now? [n/Y]", highestVersion).trim();
            if (response.equalsIgnoreCase("n")) {
                JkLog.info("Update aborted by user.", currentTag);
                return false;
            } else {
                JkLog.info("Updating version %s...", highestVersion);
                appManager.updateWithTag(appName, highestVersion);
                return true;
            }
        }
        JkLog.info("No new version available.");
        return false;
    }

    // Non-private for testing
    // For tests
    void setAppManager(AppManager appManager) {
        this.appManager = appManager;
    }

    static RepoAndTag repoAndTagFromOption(String tagOption, String remoteUrl, TagBucket tagBucket, String branch) {
        String requestedTag = tagOption.trim();
        if ("@".equals(requestedTag)) {
            JkLog.info(LAST_COMMIT_WILL_BE_INSTALLED, JkAnsi.colorize(JkAnsi.Color.MAGENTA, branch));
            return new RepoAndTag(remoteUrl, null);
        }
        if (RepoAndTag.isCommit(requestedTag)) {
            JkLog.info("Commit %s will be installed.", JkAnsi.colorize(JkAnsi.Color.MAGENTA, requestedTag));
            return new RepoAndTag(remoteUrl, requestedTag);
        }
        if (!tagBucket.hasTag(requestedTag)) {
            if (requestedTag.matches("[0-9a-fA-F]{7,39}")) {
                throw new JkException("No tag '%s' found in %s. If it is a commit, give its full hash (40 characters).",
                        requestedTag, remoteUrl);
            }
            throw new JkException("No tag '%s' found in %s. Available tags: %s", requestedTag, remoteUrl,
                    tagBucket.tags.stream().map(JkGit.Tag::getName).toList());
        }
        JkLog.info(VERSION_WILL_BE_INSTALLED, JkAnsi.colorize(JkAnsi.Color.MAGENTA, requestedTag));
        return new RepoAndTag(remoteUrl, requestedTag);
    }

    // 'repo=<url>#<tag>' is the same as 'repo=<url> tag=<tag>', as with 'jeka -r <url>#<tag>'.
    // Git rejects the fragment with a bare error, so it is removed from the URL. Non-private for testing.
    static String[] splitTagFragment(String repo, String tagOption) {
        String remoteUrl = repo.trim();
        if (!remoteUrl.contains("#")) {
            return new String[] {remoteUrl, tagOption};
        }
        String fragment = StringUtils.substringAfterLast(remoteUrl, "#").trim();
        remoteUrl = StringUtils.substringBeforeLast(remoteUrl, "#").trim();
        if (fragment.isEmpty()) {
            return new String[] {remoteUrl, tagOption};
        }
        if (!StringUtils.isBlank(tagOption) && !tagOption.trim().equals(fragment)) {
            throw new JkException("'repo' ends with '#%s' while 'tag' is '%s': set the tag only once.",
                    fragment, tagOption.trim());
        }
        return new String[] {remoteUrl, fragment};
    }

    // Prompt returns null when the input is closed, as when no terminal is attached. Non-private for testing.
    static String ask(String prompt, Object... items) {
        String response = Prompt.ask(prompt, items);
        if (response == null) {
            System.out.println();
            throw new JkException("No answer can be read: the 'app' commands need an interactive terminal.");
        }
        return response;
    }

}
