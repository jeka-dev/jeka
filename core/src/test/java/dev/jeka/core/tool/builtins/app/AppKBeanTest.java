package dev.jeka.core.tool.builtins.app;

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.tool.KBeanTestLoader;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Path;

class AppKBeanTest {

    @Test
    void ask_withClosedInput_failsWithClearMessage() {
        assertFailsWithoutTerminal(() -> AppKBean.ask("Add? [N,y]:"));
    }

    @Test
    void ask_withAnswer_returnsIt() {
        withInput("y\n", () -> Assertions.assertEquals("y", AppKBean.ask("Add? [N,y]:")));
    }

    @Test
    void updateAndUninstall_noNameAnsweredWithUnknownApp_fail(@TempDir Path tempDir) throws Exception {
        AppKBean appKBean = KBeanTestLoader.load(tempDir.toRealPath(), AppKBean.class);
        appKBean.name = null;
        withInput("no-such-app-for-jeka-test\n", () -> assertUnknownApp(appKBean::update));
        withInput("no-such-app-for-jeka-test\n", () -> assertUnknownApp(appKBean::uninstall));
    }

    @Test
    void uninstall_unknownAppWithForce_doesNotFail(@TempDir Path tempDir) throws Exception {
        AppKBean appKBean = KBeanTestLoader.load(tempDir.toRealPath(), AppKBean.class);
        appKBean.name = "no-such-app-for-jeka-test";
        appKBean.force = true;
        Assertions.assertDoesNotThrow(appKBean::uninstall);
    }

    @Test
    void splitTagFragment_ok() {
        String url = "https://github.com/jeka-dev/demo-cowsay";
        Assertions.assertArrayEquals(new String[] {url, null}, AppKBean.splitTagFragment(" " + url + " ", null));
        Assertions.assertArrayEquals(new String[] {url, "0.0.9"}, AppKBean.splitTagFragment(url, "0.0.9"));
        Assertions.assertArrayEquals(new String[] {url, "0.0.9"}, AppKBean.splitTagFragment(url + "#0.0.9", null));
        Assertions.assertArrayEquals(new String[] {url, "0.0.9"}, AppKBean.splitTagFragment(url + "#0.0.9", " 0.0.9"));
        Assertions.assertArrayEquals(new String[] {url, "1.0"}, AppKBean.splitTagFragment(url + "#", "1.0"));
        Assertions.assertArrayEquals(new String[] {"cowsay@my-catalog", "0.0.9"},
                AppKBean.splitTagFragment("cowsay@my-catalog#0.0.9", ""));
    }

    @Test
    void install_fragmentDifferingFromTag_failsBeforeGit(@TempDir Path tempDir) throws Exception {
        AppKBean appKBean = KBeanTestLoader.load(tempDir.toRealPath(), AppKBean.class);
        appKBean.repo = "https://github.com/jeka-dev/demo-cowsay#0.0.9";
        appKBean.tag = "0.0.8";
        JkException e = Assertions.assertThrows(JkException.class, appKBean::install);
        Assertions.assertTrue(e.getMessage().contains("set the tag only once"), e.getMessage());
    }

    @Test
    void splitTagFragment_conflictingTag_fails() {
        JkException e = Assertions.assertThrows(JkException.class,
                () -> AppKBean.splitTagFragment("https://github.com/jeka-dev/demo-cowsay#0.0.9", "0.0.8"));
        Assertions.assertTrue(e.getMessage().contains("'#0.0.9' while 'tag' is '0.0.8'"), e.getMessage());
    }

    private static void assertUnknownApp(Executable executable) {
        JkException e = Assertions.assertThrows(JkException.class, executable);
        Assertions.assertTrue(e.getMessage().contains("No app named 'no-such-app-for-jeka-test'"), e.getMessage());
    }

    @Test
    void repoAndTagFromOption_ok() {
        TagBucket tagBucket = TagBucket.ofValues(java.util.List.of("1.0", "1.1"));

        Assertions.assertEquals("1.0",
                AppKBean.repoAndTagFromOption(" 1.0 ", "https://x/y.git", tagBucket, "main").tag);
        Assertions.assertNull(AppKBean.repoAndTagFromOption("@", "https://x/y.git", tagBucket, "main").tag);
        JkException e = Assertions.assertThrows(JkException.class,
                () -> AppKBean.repoAndTagFromOption("2.0", "https://x/y.git", tagBucket, "main"));
        Assertions.assertTrue(e.getMessage().contains("1.1"), e.getMessage());
    }

    @Test
    void repoAndTagFromOption_commit_needsFullHash() {
        TagBucket tagBucket = TagBucket.ofValues(java.util.List.of("1.0"));
        String commit = "5cde11fc5304e9100ed8bc017d0ff2a201b7b0c3";

        Assertions.assertTrue(AppKBean.repoAndTagFromOption(commit, "https://x/y.git", tagBucket, "main").isCommit());

        JkException e = Assertions.assertThrows(JkException.class,
                () -> AppKBean.repoAndTagFromOption("5cde11f", "https://x/y.git", tagBucket, "main"));
        Assertions.assertTrue(e.getMessage().contains("full hash"), e.getMessage());
    }

    private static void withInput(String input, Runnable runnable) {
        InputStream originalIn = System.in;
        System.setIn(new ByteArrayInputStream(input.getBytes()));
        try {
            runnable.run();
        } finally {
            System.setIn(originalIn);
        }
    }

    @Test
    void catalog_unknownName_doesNotFail(@TempDir Path tempDir) throws Exception {
        AppKBean appKBean = KBeanTestLoader.load(tempDir.toRealPath(), AppKBean.class);
        appKBean.name = "no-such-catalog-for-jeka-test";
        Assertions.assertDoesNotThrow(appKBean::catalog);
    }

    @Test
    void catalog_noName_listsCatalogs(@TempDir Path tempDir) throws Exception {
        AppKBean appKBean = KBeanTestLoader.load(tempDir.toRealPath(), AppKBean.class);
        appKBean.name = null;
        Assertions.assertDoesNotThrow(appKBean::catalog);
    }

    @Test
    void catalog_declaredByProperty_listsItsApps(@TempDir Path tempDir) throws Exception {
        Path catalogFile = tempDir.resolve("jeka-catalog.properties");
        java.nio.file.Files.writeString(catalogFile, """
                app.cowsay.repo=https://github.com/jeka-dev/demo-cowsay
                app.cowsay.desc=Says things
                app.cowsay.type=CLI
                """);
        String prop = "jeka.catalog.jk-test-catalog.repo";
        System.setProperty(prop, catalogFile.toUri().toString());
        try {
            AppKBean appKBean = KBeanTestLoader.load(tempDir.toRealPath(), AppKBean.class);
            appKBean.name = "jk-test-catalog";
            Assertions.assertDoesNotThrow(appKBean::catalog);
            Assertions.assertNotNull(Catalogs.findApp("cowsay@jk-test-catalog"));
            Assertions.assertNull(Catalogs.findApp("no-such-app@jk-test-catalog"));
        } finally {
            System.clearProperty(prop);
        }
    }

    @Test
    void install_noRepo_doesNothing(@TempDir Path tempDir) throws Exception {
        AppKBean appKBean = KBeanTestLoader.load(tempDir.toRealPath(), AppKBean.class);
        appKBean.repo = " ";
        Assertions.assertDoesNotThrow(appKBean::install);
    }

    private static void assertFailsWithoutTerminal(Executable executable) {
        InputStream originalIn = System.in;
        System.setIn(new ByteArrayInputStream(new byte[0]));
        try {
            JkException e = Assertions.assertThrows(JkException.class, executable);
            Assertions.assertTrue(e.getMessage().contains("interactive terminal"), e.getMessage());
        } finally {
            System.setIn(originalIn);
        }
    }

}
