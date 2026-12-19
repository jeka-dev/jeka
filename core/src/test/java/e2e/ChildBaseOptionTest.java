package e2e;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkProcResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

class ChildBaseOptionTest {

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @Test
    void childBase_unknownOrDeclared() throws Exception {
        Path baseDir = Files.createTempDirectory("jk-child-base");
        Files.writeString(baseDir.resolve("jeka.properties"), "_jeka.child-bases=mods/a\n");
        Files.createDirectories(baseDir.resolve("mods/a"));
        Files.writeString(baseDir.resolve("mods/a/jeka.properties"), "");

        // Unknown child base: fails, unless --force
        JkProcResult unknown = run(baseDir, "-cb=mods/b jekasrc: info");
        Assertions.assertNotEquals(0, unknown.getExitCode());
        String output = unknown.getStdoutAsString() + unknown.getStderrAsString();
        Assertions.assertTrue(output.contains("No child base found at location mods/b"), output);
        Assertions.assertEquals(0, run(baseDir, "-cb=mods/b jekasrc: info --force").getExitCode());

        // Declared child base, whatever the separator
        Assertions.assertEquals(0, run(baseDir, "-cb=mods/a jekasrc: info").getExitCode());
        Assertions.assertEquals(0, run(baseDir, "-cb=mods/a/ jekasrc: info").getExitCode());
        Assertions.assertEquals(0, run(baseDir, "-cb=mods\\a jekasrc: info").getExitCode());

        // KBean existing only in the child
        Files.createDirectories(baseDir.resolve("mods/a/jeka-src"));
        Files.writeString(baseDir.resolve("mods/a/jeka-src/ChildOnly.java"),
                "public class ChildOnly extends dev.jeka.core.tool.KBean {\n"
                + "  public void hi() { System.out.println(\"hi from \" + getBaseDir().getFileName()); }\n"
                + "}\n");
        JkProcResult childOnly = run(baseDir, "-cb=mods/a childOnly: hi");
        String childOnlyOutput = childOnly.getStdoutAsString() + childOnly.getStderrAsString();
        Assertions.assertEquals(0, childOnly.getExitCode(), childOnlyOutput);
        Assertions.assertTrue(childOnlyOutput.contains("hi from a"), childOnlyOutput);
        // Field value given on the command line, for a KBean of the child
        Files.writeString(baseDir.resolve("mods/a/jeka-src/Greeter.java"),
                "public class Greeter extends dev.jeka.core.tool.KBean {\n"
                + "  public String name = \"nobody\";\n"
                + "  public void greet() { System.out.println(\"greeting \" + name); }\n"
                + "}\n");
        JkProcResult withValue = run(baseDir, "-cb=mods/a greeter: greet name=Bob");
        String withValueOutput = withValue.getStdoutAsString() + withValue.getStderrAsString();
        Assertions.assertEquals(0, withValue.getExitCode(), withValueOutput);
        Assertions.assertTrue(withValueOutput.contains("greeting Bob"), withValueOutput);
        JkPathTree.of(baseDir).deleteRoot();
    }

    // A KBean class named as one of the parent's can't be loaded in the child: said, instead of running nothing
    @Test
    void childBase_kbeanClassNamedAsParentOne_reported() throws Exception {
        Path baseDir = Files.createTempDirectory("jk-child-base-clash");
        Files.writeString(baseDir.resolve("jeka.properties"), "_jeka.child-bases=mods/a\n");
        Files.createDirectories(baseDir.resolve("mods/a/jeka-src"));
        Files.writeString(baseDir.resolve("mods/a/jeka.properties"), "");
        Files.createDirectories(baseDir.resolve("jeka-src"));
        String kbean = "public class Show extends dev.jeka.core.tool.KBean {\n"
                + "  public void show() { System.out.println(\"show from \" + getBaseDir().getFileName()); }\n"
                + "}\n";
        Files.writeString(baseDir.resolve("jeka-src/Show.java"), kbean);
        Files.writeString(baseDir.resolve("mods/a/jeka-src/Show.java"), kbean);

        JkProcResult selected = run(baseDir, "-cb=mods/a show: show");
        String selectedOutput = selected.getStdoutAsString() + selected.getStderrAsString();
        Assertions.assertNotEquals(0, selected.getExitCode(), selectedOutput);
        Assertions.assertTrue(selectedOutput.contains("KBean class Show is defined in the jeka-src of both"),
                selectedOutput);

        JkProcResult fromRoot = run(baseDir, "show: show");
        String fromRootOutput = fromRoot.getStdoutAsString() + fromRoot.getStderrAsString();
        Assertions.assertEquals(0, fromRoot.getExitCode(), fromRootOutput);
        Assertions.assertTrue(fromRootOutput.contains("KBean class Show is defined in the jeka-src of both"),
                fromRootOutput);
        JkPathTree.of(baseDir).deleteRoot();
    }

    private JkProcResult run(Path baseDir, String cmdLine) {
        return executor.prepareJeka(false, baseDir, cmdLine)
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
    }

}
