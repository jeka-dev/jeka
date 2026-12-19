package dev.jeka.core.tool.builtins.tooling.maven;

import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.api.system.JkException;
import dev.jeka.core.tool.KBeanTestLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;


import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class MavenKBeanTest {

    @TempDir
    Path tempDir;

    @Test
    void getPublication_developerWithoutEmail_accepted() throws Exception {
        Path dir = tempDir.toRealPath();
        write(dir.resolve("jeka.properties"), "@maven=on\n@maven.pub.moduleId=org.example:a\n"
                + "@maven.pub.version=1.0\n@maven.pub.metadata.developers=alice,bob:bob@example.org\n");
        MavenKBean mavenKBean = KBeanTestLoader.load(dir, MavenKBean.class);

        var developers = mavenKBean.getPublication().pomMetadata.getDevelopers();
        assertEquals("alice", developers.get(0).getName());
        assertEquals("", developers.get(0).getEmail());
        assertEquals("bob@example.org", developers.get(1).getEmail());
    }

    @Test
    void getPublication_parentBomWithChildPublicationModuleId_listsIt() throws Exception {
        Path dir = tempDir.toRealPath();
        write(dir.resolve("jeka.properties"), "_jeka.child-bases=a\n@maven=on\n@maven.pub.version=1.0\n"
                + "_@maven.pub.parentBom=true\n_@maven.pub.moduleId=org.example:bom\n");
        write(dir.resolve("a/jeka.properties"), "@project=on\n@maven.pub.moduleId=org.example:a\n");
        MavenKBean mavenKBean = KBeanTestLoader.load(dir, MavenKBean.class);

        Map<JkModuleId, JkVersion> managed = mavenKBean.getPublication().getManagedDependencies();
        assertEquals(JkVersion.of("1.0"), managed.get(JkModuleId.of("org.example:a")), managed.toString());
    }

    @Test
    void getPublication_parentBomWithChildWithoutModuleId_explicitError() throws Exception {
        Path dir = tempDir.toRealPath();
        write(dir.resolve("jeka.properties"), "_jeka.child-bases=a\n@maven=on\n@maven.pub.version=1.0\n"
                + "_@maven.pub.parentBom=true\n_@maven.pub.moduleId=org.example:bom\n");
        write(dir.resolve("a/jeka.properties"), "@project=on\n");
        MavenKBean mavenKBean = KBeanTestLoader.load(dir, MavenKBean.class);

        JkException e = assertThrows(JkException.class, mavenKBean::getPublication);
        assertTrue(e.getMessage().contains("@maven.pub.moduleId"), e.getMessage());
    }

    // A fake 'mvnw' writes the jar of version 1.1 in target/
    @Test
    void wrapPackage_jarOfPreviousVersionInOutput_removed() throws Exception {
        assumeFalse(SystemUtils.IS_WINDOWS, "The fake mvnw is a shell script");
        Path dir = tempDir.toRealPath();
        writeFakeMvnw(dir, "mkdir -p target && echo new > target/app-1.1.jar");
        write(dir.resolve("jeka-output/app-1.0.jar"), "old");
        MavenKBean mavenKBean = KBeanTestLoader.load(dir, MavenKBean.class);

        mavenKBean.wrapPackage();

        assertFalse(Files.exists(dir.resolve("jeka-output/app-1.0.jar")), "jar of the previous version kept");
        assertEquals("new\n", Files.readString(dir.resolve("jeka-output/app-1.1.jar")));
    }

    @Test
    void wrapPackage_nothingProduced_failsAndKeepsOutput() throws Exception {
        assumeFalse(SystemUtils.IS_WINDOWS, "The fake mvnw is a shell script");
        Path dir = tempDir.toRealPath();
        writeFakeMvnw(dir, "exit 0");
        write(dir.resolve("jeka-output/app-1.0.jar"), "old");
        MavenKBean mavenKBean = KBeanTestLoader.load(dir, MavenKBean.class);

        assertThrows(IllegalStateException.class, mavenKBean::wrapPackage);
        assertTrue(Files.exists(dir.resolve("jeka-output/app-1.0.jar")), "output emptied although nothing was built");
    }

    private static void writeFakeMvnw(Path dir, String script) throws Exception {
        Path mvnw = dir.resolve("mvnw");
        write(mvnw, "#!/bin/sh\n" + script + "\n");
        assertTrue(mvnw.toFile().setExecutable(true));
        write(dir.resolve("pom.xml"), "<project/>");
    }

    private static void write(Path file, String content) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
    }

}
