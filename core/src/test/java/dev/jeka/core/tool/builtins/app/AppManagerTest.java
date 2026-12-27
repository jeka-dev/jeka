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

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.tooling.git.JkGit;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.tool.KBeanTestLoader;
import dev.jeka.core.tool.builtins.project.BundleKBean;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

class AppManagerTest {

    @TempDir
    Path tempDir;

    private Path appDir;

    private Path buildDir;

    private AppManager appManager;

    @BeforeEach
    void setUp() throws Exception {
        appDir = Files.createDirectories(tempDir.resolve("apps"));
        buildDir = Files.createDirectories(tempDir.resolve("repo/jeka-output"));
        appManager = new AppManager(appDir, Files.createDirectories(tempDir.resolve("git-apps")));
    }

    @Test
    void installExecutable_native_installsSharedLibrariesWithExecutable() throws Exception {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path executable = nativeBuild();

        appManager.installExecutable("zapp", executable, RuntimeMode.NATIVE);

        Path link = appDir.resolve("zapp");
        Assertions.assertTrue(Files.isSymbolicLink(link));
        Assertions.assertEquals(Paths.get(".zapp", "zapp"), Files.readSymbolicLink(link));
        Assertions.assertEquals("native executable", Files.readString(link));

        // The executable loads them from its own directory
        Assertions.assertTrue(Files.exists(appDir.resolve(".zapp/libjava.dylib")));
        Assertions.assertTrue(Files.exists(appDir.resolve(".zapp/libawt.so")));
        Assertions.assertFalse(Files.exists(appDir.resolve(".zapp/zapp.jar")));

        Assertions.assertEquals(List.of("zapp"), appManager.installedAppNames());
        Assertions.assertTrue(appManager.isNative("zapp"));
        Assertions.assertEquals(RuntimeMode.NATIVE, appManager.guessRuntimeMode("zapp"));
    }

    @Test
    void uninstall_native_removesLinkAndDirectory() throws Exception {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        appManager.installExecutable("zapp", nativeBuild(), RuntimeMode.NATIVE);
        Path otherApp = Files.writeString(appDir.resolve("other"), AppBuilder.SHE_BANG + "\n");

        Assertions.assertTrue(appManager.uninstall("zapp"));

        Assertions.assertFalse(Files.exists(appDir.resolve("zapp"), java.nio.file.LinkOption.NOFOLLOW_LINKS));
        Assertions.assertFalse(Files.exists(appDir.resolve(".zapp")));
        Assertions.assertTrue(Files.exists(otherApp));
        Assertions.assertEquals(List.of("other"), appManager.installedAppNames());
        Assertions.assertFalse(appManager.uninstall("zapp"));
    }

    // Native apps installed by JeKa versions before the native app directories are a single file
    @Test
    void legacyNativeFile_isListedAsNativeAndReplacedByUpdate() throws Exception {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path legacyFile = Files.write(appDir.resolve("zapp"), new byte[20 * 1024]);

        Assertions.assertEquals(List.of("zapp"), appManager.installedAppNames());
        Assertions.assertTrue(appManager.isNative("zapp"));

        appManager.installExecutable("zapp", nativeBuild(), RuntimeMode.NATIVE);
        Assertions.assertTrue(Files.isSymbolicLink(legacyFile));
        Assertions.assertEquals("native executable", Files.readString(legacyFile));
        Assertions.assertEquals(List.of("zapp"), appManager.installedAppNames());
    }

    @Test
    void uninstall_legacyNativeFile_removesIt() throws Exception {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Files.write(appDir.resolve("zapp"), new byte[20 * 1024]);

        Assertions.assertTrue(appManager.uninstall("zapp"));
        Assertions.assertEquals(List.of(), appManager.installedAppNames());
    }

    @Test
    void installExecutable_jvmOverNative_removesNativeDirectory() throws Exception {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        appManager.installExecutable("zapp", nativeBuild(), RuntimeMode.NATIVE);
        Path shellFile = Files.writeString(buildDir.resolve("zapp.sh"), AppBuilder.SHE_BANG + "\njeka -p\n");

        appManager.installExecutable("zapp", shellFile, RuntimeMode.JVM);

        Path appFile = appDir.resolve("zapp");
        Assertions.assertFalse(Files.isSymbolicLink(appFile));
        Assertions.assertTrue(Files.readString(appFile).startsWith(AppBuilder.SHE_BANG));
        Assertions.assertFalse(Files.exists(appDir.resolve(".zapp")));
        Assertions.assertFalse(appManager.isNative("zapp"));
        Assertions.assertEquals(RuntimeMode.JVM, appManager.guessRuntimeMode("zapp"));
        Assertions.assertEquals(List.of("zapp"), appManager.installedAppNames());
    }

    @Test
    void guessRuntimeMode_bundleBuiltInAppRepo_isBundle() throws Exception {
        Files.createDirectories(tempDir.resolve("git-apps/zapp").resolve(JkLocator.OUTPUT_PATH)
                .resolve(BundleKBean.JPACKAGE_TEMP_DIR_NAME));
        Assertions.assertEquals(RuntimeMode.BUNDLE, appManager.guessRuntimeMode("zapp"));
    }

    @Test
    void installedAppNames_hiddenFile_isNotListed() throws Exception {


        // e.g. written by macOS Finder when the apps dir is opened
        Files.writeString(appDir.resolve(".DS_Store"), "");
        Files.writeString(appDir.resolve("zapp"), "#!/bin/sh");
        Assertions.assertEquals(List.of("zapp"), appManager.installedAppNames());
    }

    @Test
    void installedAppNames_windowsLauncher_isListedByName() throws Exception {
        Files.writeString(appDir.resolve("zapp.cmd"), AppManager.windowsLauncher("zapp"));
        Files.createDirectories(appDir.resolve(".zapp"));
        Files.writeString(appDir.resolve("other.bat"), "@echo off");
        Assertions.assertEquals(List.of("other", "zapp"), appManager.installedAppNames().stream().sorted().toList());
    }

    @Test
    void uninstall_windowsFiles_removesThem() throws Exception {
        for (String name : List.of("zapp.cmd", "zapp.exe", "zapp.bat")) {
            Files.createFile(appDir.resolve(name));
        }
        Files.createFile(Files.createDirectories(appDir.resolve(".zapp")).resolve("zapp.exe"));

        Assertions.assertTrue(appManager.uninstall("zapp"));
        try (var children = Files.list(appDir)) {
            Assertions.assertEquals(List.of(), children.toList());
        }
    }

    @Test
    void windowsLauncher_runsExecutableOfAppDirectoryWithArguments() {
        Assertions.assertEquals("@\"%~dp0.zapp\\zapp.exe\" %*\r\n", AppManager.windowsLauncher("zapp"));
    }

    // As native-image writes it: the executable, and the shared libraries it needs, e.g. for AWT
    @Test
    void getAppVersionsForRepo_native_isListedAsNative() throws Exception {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        appManager.installExecutable("zapp", nativeBuild(), RuntimeMode.NATIVE);
        Path repoDir = Files.createDirectories(tempDir.resolve("git-apps/zapp"));
        String repoUrl = "https://example.invalid/zapp.git";
        JkGit git = JkGit.of(repoDir);
        git.execCmd("init", "-q");
        git.execCmd("remote", "add", "origin", repoUrl);
        git.execCmd("-c", "user.name=test", "-c", "user.email=test@example.invalid",
                "commit", "-q", "--allow-empty", "-m", "init");
        git.execCmd("tag", "1.0.0");

        List<AppManager.AppVersion> versions = appManager.getAppVersionsForRepo(repoUrl);

        Assertions.assertEquals(1, versions.size());
        Assertions.assertEquals("zapp", versions.getFirst().appName);
        Assertions.assertEquals("1.0.0", versions.getFirst().version);
        Assertions.assertTrue(versions.getFirst().isNative);
    }

    @Test
    void createSymbolicLink_existingFile_fails() throws Exception {
        Assumptions.assumeFalse(SystemUtils.IS_WINDOWS);
        Path link = Files.writeString(appDir.resolve("zapp"), "existing");

        Assertions.assertThrows(java.io.UncheckedIOException.class,
                () -> AppManager.createSymbolicLink(link, Paths.get(".zapp", "zapp")));
    }

    private Path nativeBuild() throws Exception {
        Path executable = Files.writeString(buildDir.resolve("zapp"), "native executable");
        executable.toFile().setExecutable(true);
        for (String name : List.of("libjava.dylib", "libawt.so", "zapp.jar")) {
            Files.createFile(buildDir.resolve(name));
        }
        return executable;
    }

    @Test
    void randomName_canPickTheLastName() {
        Set<String> names = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            names.add(AppManager.randomName());
        }
        Assertions.assertTrue(names.contains("summit"), names.toString());
    }

    @Test
    void deleteFormerClone_fileUsedOnWindows_namesIt(@TempDir Path dir) throws Exception {
        Assumptions.assumeTrue(SystemUtils.IS_WINDOWS, "Other systems delete the files in use");
        Path clone = Files.createDirectories(dir.resolve("clone"));
        Path used = Files.createFile(clone.resolve("used.txt"));
        try (RandomAccessFile ignored = new RandomAccessFile(used.toFile(), "rw")) {
            JkException e = Assertions.assertThrows(JkException.class, () -> AppManager.deleteFormerClone(clone));
            Assertions.assertTrue(e.getMessage().contains("used.txt"), e.getMessage());
        }

        AppManager.deleteFormerClone(clone);

        Assertions.assertEquals(0, clone.toFile().list().length);
    }

    @Test
    void deleteFormerClone_currentDirOfAProgram_canCloneAgain() throws Exception {
        Path remote = Files.createDirectories(tempDir.resolve("remote"));
        git(remote, "init", "--quiet");
        commit(remote, "first");
        Path clone = Files.createDirectories(tempDir.resolve("clone"));
        Files.writeString(clone.resolve("former.txt"), "former");
        ProcessBuilder program = SystemUtils.IS_WINDOWS ?
                new ProcessBuilder("ping", "-n", "60", "127.0.0.1") : new ProcessBuilder("sleep", "60");
        Process process = program.directory(clone.toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            AppManager.deleteFormerClone(clone);
            AppManager.cloneRepo(new RepoAndTag(remote.toUri().toString(), null), clone);
        } finally {
            process.destroyForcibly().waitFor();
        }

        Assertions.assertFalse(Files.exists(clone.resolve("former.txt")));
        Assertions.assertTrue(Files.exists(clone.resolve(".git")));
    }

    @Test
    void deleteFormerClone_none_doesNothing(@TempDir Path dir) {
        Assertions.assertDoesNotThrow(() -> AppManager.deleteFormerClone(dir.resolve("clone")));
    }

    @Test
    void cloneRepo_commit_isPinned() throws Exception {
        Path remote = Files.createDirectories(tempDir.resolve("remote"));
        git(remote, "init", "--quiet");
        String first = commit(remote, "first");
        commit(remote, "second");
        String url = remote.toUri().toString();
        Files.writeString(appDir.resolve("zapp"), AppBuilder.SHE_BANG + "\n");
        Path clone = Files.createDirectories(tempDir.resolve("git-apps/zapp"));

        AppManager.cloneRepo(new RepoAndTag(url, first), clone);

        Assertions.assertEquals("first", Files.readString(clone.resolve("file.txt")));
        Assertions.assertEquals(first, appManager.findPinnedCommit("zapp").orElse(null));
        AppInfo appInfo = appManager.getAppInfo("zapp");
        Assertions.assertEquals(first.substring(0, 7), appInfo.repoAndTag.tag);
        Assertions.assertEquals("pinned to this commit", appInfo.updateInfo);
        Assertions.assertEquals(1, appManager.getAppVersionsForRepo(JkGit.of(clone).getRemoteUrl()).size());
    }

    @Test
    void update_pinnedApp_keepsItsCommit() throws Exception {
        Path remote = Files.createDirectories(tempDir.resolve("remote"));
        git(remote, "init", "--quiet");
        String first = commit(remote, "first");
        Files.writeString(appDir.resolve("zapp"), AppBuilder.SHE_BANG + "\n");
        Path clone = Files.createDirectories(tempDir.resolve("git-apps/zapp"));
        AppManager.cloneRepo(new RepoAndTag(remote.toUri().toString(), first), clone);
        commit(remote, "second");
        AppKBean appKBean = KBeanTestLoader.load(Files.createDirectories(tempDir.resolve("base")).toRealPath(), AppKBean.class);
        appKBean.setAppManager(appManager);
        appKBean.name = "zapp";

        appKBean.update();

        Assertions.assertEquals(first, JkGit.of(clone).getCurrentCommit());
    }

    @Test
    void cloneRepo_noTag_isNotPinned() throws Exception {
        Path remote = Files.createDirectories(tempDir.resolve("remote"));
        git(remote, "init", "--quiet");
        commit(remote, "first");
        Path clone = Files.createDirectories(tempDir.resolve("git-apps/zapp"));

        AppManager.cloneRepo(new RepoAndTag(remote.toUri().toString(), null), clone);

        Assertions.assertTrue(appManager.findPinnedCommit("zapp").isEmpty());
    }

    private static String commit(Path repo, String content) throws Exception {
        Files.writeString(repo.resolve("file.txt"), content);
        git(repo, "add", "-A");
        git(repo, "-c", "user.name=test", "-c", "user.email=test@test", "-c", "commit.gpgsign=false", "commit", "--quiet", "-m", content);
        return JkGit.of(repo).getCurrentCommit();
    }

    private static void git(Path repo, String... params) {
        JkGit.of(repo).addParams(params).exec();
    }

}
