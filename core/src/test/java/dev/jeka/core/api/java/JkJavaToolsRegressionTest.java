package dev.jeka.core.api.java;

import dev.jeka.core.api.file.JkPathTreeSet;
import dev.jeka.core.api.system.JkProcess;
import dev.jeka.core.internal.utils.JdkUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

class JkJavaToolsRegressionTest {

    @Test
    void setReleaseVersion_usesDoubleDashOption() {
        JkJavaCompileSpec spec = JkJavaCompileSpec.of().setReleaseVersion("17");
        assertTrue(spec.getOptions().contains("--release"), spec.getOptions().toString());
        assertEquals("17", spec.getReleaseVersion());
        assertEquals("17", JkJavaCompileSpec.of().addOptions("--release", "17").getReleaseVersion());
    }

    @Test
    void javadocAddOptions_keepsRepeatedOptions() {
        JkJavadocProcessor processor = JkJavadocProcessor.of().addOptions("-tag", "a", "-tag", "b");
        assertEquals(List.of("-tag", "a", "-tag", "b"), processor.getOptions());
    }

    @Test
    void manifestMerge_otherHasNewSection_isAdded() {
        Manifest other = new Manifest();
        Attributes section = new Attributes();
        section.putValue("Key", "value");
        other.getEntries().put("my/section", section);

        JkManifest manifest = JkManifest.of().merge(other);

        assertEquals("value", manifest.getManifest().getAttributes("my/section").getValue("Key"));
    }

    @Test
    void forkedCompile_runTwice_doesNotAccumulateOptions(@TempDir Path dir) throws Exception {
        Path src = Files.createDirectories(dir.resolve("src"));
        Files.writeString(src.resolve("A.java"), "public class A {}");
        Path javac = JdkUtils.javaHome().resolve("bin").resolve(
                System.getProperty("os.name").toLowerCase().contains("win") ? "javac.exe" : "javac");
        JkProcess process = JkProcess.of(javac.toString());
        JkJavaCompilerToolChain toolChain = JkJavaCompilerToolChain.of().setJavacProcess(process);
        JkJavaCompileSpec spec = JkJavaCompileSpec.of()
                .setSources(JkPathTreeSet.ofRoots(src))
                .setOutputDir(dir.resolve("classes"));
        List<String> specOptions = new ArrayList<>(spec.getOptions());
        List<String> processParams = new ArrayList<>(process.getParams());

        assertEquals(JkJavaCompilerToolChain.Status.SUCCESS, toolChain.compile(JkJavaVersion.ofCurrent(), spec));
        assertEquals(JkJavaCompilerToolChain.Status.SUCCESS, toolChain.compile(JkJavaVersion.ofCurrent(), spec));

        assertEquals(specOptions, spec.getOptions());
        assertEquals(processParams, process.getParams());
    }
}
