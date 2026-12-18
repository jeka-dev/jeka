package dev.jeka.core.internal.tooling.intellij;

import dev.jeka.core.api.java.JkJavaVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class IntellijReadersTest {

    @Test
    void guessFromJProjectJdkName_readsTheVersionInTheName() {
        assertNull(IntellijUtils.guessFromJProjectJdkName(null));
        assertNull(IntellijUtils.guessFromJProjectJdkName(""));
        assertNull(IntellijUtils.guessFromJProjectJdkName("no-digit"));
        assertEquals(JkJavaVersion.V8, IntellijUtils.guessFromJProjectJdkName("jdk-1.8"));
        assertEquals(JkJavaVersion.of("21"), IntellijUtils.guessFromJProjectJdkName("temurin-21"));
        assertNull(IntellijUtils.guessFromJProjectJdkName("jdk-7"));
        assertNull(IntellijUtils.guessFromJProjectJdkName("jdk-21.0.2"));
    }

    @Test
    void imlReader_readsTheJdkName(@TempDir Path dir) throws IOException {
        assertNull(IntellijImlReader.getJdkName(dir.resolve("missing.iml")));

        Path inherited = Files.writeString(dir.resolve("a.iml"), """
                <module type="JAVA_MODULE" version="4"><component name="NewModuleRootManager">
                <orderEntry type="inheritedJdk" /></component></module>""");
        assertEquals(IntellijImlReader.INHERITED_JDK, IntellijImlReader.getJdkName(inherited));

        Path specific = Files.writeString(dir.resolve("b.iml"), """
                <module type="JAVA_MODULE" version="4"><component name="NewModuleRootManager">
                <orderEntry type="jdk" jdkName="temurin-21" jdkType="JavaSDK" /></component></module>""");
        assertEquals("temurin-21", IntellijImlReader.getJdkName(specific));

        Path none = Files.writeString(dir.resolve("c.iml"), "<module><component/></module>");
        assertNull(IntellijImlReader.getJdkName(none));

        Path broken = Files.writeString(dir.resolve("d.iml"), "<module>");
        assertNull(IntellijImlReader.getJdkName(broken));
    }
}
