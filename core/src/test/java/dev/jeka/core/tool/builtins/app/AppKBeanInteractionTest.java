package dev.jeka.core.tool.builtins.app;

import dev.jeka.core.tool.KBeanTestLoader;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the interactive parts of {@link AppKBean}: answers are fed through System.in, and the Git
 * operations of {@link AppManager} are replaced by a fake.
 */
class AppKBeanInteractionTest {

    @TempDir
    Path tempDir;

    private InputStream originalIn;

    private FakeAppManager appManager;

    private AppKBean appKBean;

    @BeforeEach
    void setUp() throws Exception {
        originalIn = System.in;
        Path appDir = Files.createDirectories(tempDir.resolve("apps"));
        appManager = new FakeAppManager(appDir, tempDir.resolve("cache"));
        appKBean = KBeanTestLoader.load(Files.createDirectories(tempDir.resolve("base")).toRealPath(),
                AppKBean.class);
        appKBean.setAppManager(appManager);
    }

    @AfterEach
    void tearDown() {
        System.setIn(originalIn);
    }

    private static void answer(String... lines) {
        System.setIn(new ByteArrayInputStream((String.join("\n", lines) + "\n").getBytes()));
    }

    // ------------------- name of the app

    @Test
    void appNameFromRepo_removesGitSuffix() {
        assertEquals("cowsay", AppKBean.appNameFromRepo("https://github.com/jeka-dev/CowSay.git"));
        assertEquals("cowsay", AppKBean.appNameFromRepo("https://github.com/jeka-dev/cowsay"));
    }

    @Test
    void isAppNameAccepted() throws Exception {
        Files.writeString(appManager.appDir.resolve("existing"), "");
        assertTrue(appKBean.isAppNameAccepted("my-app"));
        assertFalse(appKBean.isAppNameAccepted("my app"));                // invalid characters
        assertFalse(appKBean.isAppNameAccepted("a".repeat(33)));          // too long
        assertFalse(appKBean.isAppNameAccepted("jeka"));                  // system name
        assertFalse(appKBean.isAppNameAccepted("existing"));              // already used
    }

    @Test
    void askAppName_enterKeepsSuggestion() {
        answer("");
        assertEquals("cowsay", appKBean.askAppName("cowsay"));
    }

    @Test
    void askAppName_alreadyInstalled_asksAgainUntilValid() throws Exception {
        Files.writeString(appManager.appDir.resolve("cowsay"), "");
        answer("cowsay", "bad name", "my-cowsay");
        assertEquals("my-cowsay", appKBean.askAppName("cowsay"));
    }

    @Test
    void chooseAppName() {
        appKBean.runtime = RuntimeMode.BUNDLE;
        assertEquals("suggested", appKBean.chooseAppName("suggested", true));   // no name for bundles
        appKBean.runtime = RuntimeMode.JVM;
        appKBean.name = "given";
        assertEquals("suggested", appKBean.chooseAppName("suggested", false));  // name already chosen
        answer("asked");
        assertEquals("asked", appKBean.chooseAppName("suggested", true));
    }

    // ------------------- version to install

    @Test
    void confirmIfAlreadyInstalled() {
        assertTrue(appKBean.confirmIfAlreadyInstalled("https://x/none.git"));   // not installed

        appManager.installedVersions.add(new AppManager.AppVersion("cowsay", "1.0", false));
        answer("y");
        assertTrue(appKBean.confirmIfAlreadyInstalled("https://x/cowsay.git"));
        answer("n");
        assertFalse(appKBean.confirmIfAlreadyInstalled("https://x/cowsay.git"));
        appKBean.tag = "1.1";                                                   // a tag is asked: no question
        assertTrue(appKBean.confirmIfAlreadyInstalled("https://x/cowsay.git"));
    }

    @Test
    void chooseRepoAndTag_noTag_lastCommit() {
        RepoAndTag result = appKBean.chooseRepoAndTag("https://x/y.git", TagBucket.ofValues(List.of()), "main");
        assertNull(result.tag);
    }

    @Test
    void chooseRepoAndTag_tagOption() {
        appKBean.tag = "1.0";
        RepoAndTag result = appKBean.chooseRepoAndTag("https://x/y.git", TagBucket.ofValues(List.of("1.0")), "main");
        assertEquals("1.0", result.tag);
    }

    @Test
    void chooseRepoAndTag_singleTag() {
        TagBucket tagBucket = TagBucket.ofValues(List.of("1.0"));
        answer("");
        assertEquals("1.0", appKBean.chooseRepoAndTag("https://x/y.git", tagBucket, "main").tag);
        answer("@");
        assertNull(appKBean.chooseRepoAndTag("https://x/y.git", tagBucket, "main").tag);
    }

    @Test
    void chooseRepoAndTag_manyTags() {
        TagBucket tagBucket = TagBucket.ofValues(List.of("1.0", "2.0", "1.5"));
        answer("");
        assertEquals("2.0", appKBean.chooseRepoAndTag("https://x/y.git", tagBucket, "main").tag);
        answer("3.0", "1.5");                                                   // unknown tag, then a known one
        assertEquals("1.5", appKBean.chooseRepoAndTag("https://x/y.git", tagBucket, "main").tag);
        answer("@");
        assertEquals("", appKBean.chooseRepoAndTag("https://x/y.git", tagBucket, "main").tag);
    }

    // ------------------- update

    @Test
    void updateOnDeletedTag() {
        GitTag deletedTag = new GitTag("1.0");
        answer("A");
        assertFalse(appKBean.updateOnDeletedTag("cowsay", deletedTag));
        assertTrue(appManager.updates.isEmpty());

        answer("x", "D");                                                       // invalid answer, then D
        assertTrue(appKBean.updateOnDeletedTag("cowsay", deletedTag));
        answer("T", "2.0");
        assertTrue(appKBean.updateOnDeletedTag("cowsay", deletedTag));
        assertEquals(List.of("cowsay:null", "cowsay:2.0"), appManager.updates);
    }

    @Test
    void updateTagContentWorkflow() {
        appManager.status = AppManager.UpdateStatus.UP_TO_DATE;
        assertFalse(appKBean.updateTagContentWorkflow("cowsay", new GitTag("1.0")));
        assertFalse(appKBean.updateTagContentWorkflow("cowsay", null));

        appManager.status = AppManager.UpdateStatus.OUTDATED;
        assertTrue(appKBean.updateTagContentWorkflow("cowsay", new GitTag("1.0")));
        assertTrue(appKBean.updateTagContentWorkflow("cowsay", null));
        assertEquals(List.of("cowsay:1.0", "cowsay:last-commit"), appManager.updates);

        appManager.status = AppManager.UpdateStatus.TAG_DELETED;
        answer("A");
        assertFalse(appKBean.updateTagContentWorkflow("cowsay", new GitTag("1.0")));
    }

    private static class FakeAppManager extends AppManager {

        final List<AppVersion> installedVersions = new ArrayList<>();

        final List<String> updates = new ArrayList<>();

        UpdateStatus status;

        FakeAppManager(Path appDir, Path repoCacheDir) {
            super(appDir, repoCacheDir);
        }

        @Override
        List<AppVersion> getAppVersionsForRepo(String repoUrl) {
            return installedVersions;
        }

        @Override
        List<String> getRemoteTags(String appName) {
            return List.of("2.0");
        }

        @Override
        void updateWithTag(String appName, String tag) {
            updates.add(appName + ":" + tag);
        }

        @Override
        void updateToLastCommit(String appName) {
            updates.add(appName + ":last-commit");
        }

        @Override
        UpdateStatus getTagCommitStatus(String appName, GitTag gitTag) {
            return status;
        }
    }

}
