package e2e;

import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkProcResult;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 'jeka --llms' prints the guide for AI agents shipped in the distribution, with no network access (#677).
 */
class LlmsGuideTest {

    private final JekaCmdLineExecutor executor = new JekaCmdLineExecutor();

    @Test
    void llms_offline_printsSummaryPagesAndFullGuide() throws Exception {
        Path baseDir = Files.createTempDirectory("jk-llms");

        String help = run(baseDir, "--help", 0);
        Assertions.assertTrue(help.contains("jeka --llms"), help);

        String version = run(baseDir, "--version", 0);
        Assertions.assertTrue(version.contains("jeka --llms"), version);

        String summary = run(baseDir, "--llms", 0);
        Assertions.assertTrue(summary.contains("How to read this guide"), summary);
        Assertions.assertTrue(summary.contains("`reference/kbeans-project`"), summary);
        Assertions.assertFalse(summary.contains("jeka-llms-page"), "Summary only");

        // Agents read the whole summary before anything else
        Assertions.assertTrue(summary.length() < 9_000, "Summary of " + summary.length() + " characters");
        String topics = run(baseDir, "--llms topics", 0);
        Assertions.assertTrue(topics.contains("- `reference/kbeans-project` ("), "Describes the topics: " + topics);

        String page = run(baseDir, "--llms kbeans-project", 0);
        Assertions.assertTrue(page.contains("reference/kbeans-project"), page);
        Assertions.assertTrue(page.contains("jeka project: --doc"), "Points to the KBean doc: " + page);
        Assertions.assertFalse(page.contains("raw.githubusercontent.com"), "No link to the web sources");

        String full = run(baseDir, "--llms-full", 0);
        Assertions.assertTrue(full.contains("jeka-llms-page: index"), "Home page");
        Assertions.assertTrue(full.contains("jeka-llms-page: reference/kbeans-project"));
        Assertions.assertTrue(full.length() > summary.length() * 5, "Whole docs");

        String unknown = run(baseDir, "--llms no-such-topic", 1);
        Assertions.assertTrue(unknown.contains("Unknown topic"), unknown);

        JkPathTree.of(baseDir).deleteRoot();
    }

    // The guide must first tell how to create a project, with commands that work
    @Test
    void llms_startsWithScaffold_commandsWork() throws Exception {
        Path baseDir = Files.createTempDirectory("jk-llms-start");
        String summary = run(baseDir, "--llms", 0);

        int start = summary.indexOf("\n## ");
        Assertions.assertTrue(summary.startsWith("\n## Start here\n", start), "First section: " + summary);
        String section = summary.substring(start, summary.indexOf("\n## ", start + 1));
        List<String> commands = section.lines().filter(line -> line.startsWith("jeka "))
                .map(line -> line.substring("jeka ".length()).replaceFirst("\\s+#.*", "")).toList();
        Assertions.assertEquals(List.of("-cp=dev.jeka:springboot-plugin springboot: project: scaffold "
                        + "scaffold.kind=EMPTY scaffold.javaVersion=21 moduleId=org.acme:shop",
                "project: scaffold scaffold.javaVersion=21 moduleId=org.acme:shop", "project: build --clean", "project: runJar"), commands);

        String output = "";
        for (String command : commands.subList(1, commands.size())) {  // Spring Boot: see the tests of its plugin
            JkProcResult result = executor.prepareJeka(false, baseDir, command)
                    .setFailOnError(false).setCollectStdout(true).setCollectStderr(true).exec();
            String commandOutput = result.getStdoutAsString() + result.getStderrAsString();
            Assertions.assertEquals(0, result.getExitCode(), command + ":\n" + commandOutput);
            output += commandOutput;
        }
        Assertions.assertTrue(output.contains("jeka.project.deps") && output.contains("src/main/java/app/Main.java"),
                "Lists the created files: " + output);
        Assertions.assertTrue(output.contains("jeka.kbean.default=project") && output.contains("[compile]"),
                "Displays the files to change: " + output);
        Assertions.assertTrue(output.contains("jeka.java.version=21") && output.contains("@project.moduleId=org.acme:shop"),
                "Uses the options: " + output);
        Assertions.assertTrue(Files.exists(baseDir.resolve("jeka-output/org.acme.shop.jar")), output);
        JkPathTree.of(baseDir).deleteRoot();
    }

    // Runs with the proxies pointing to a closed port: any network access fails
    private String run(Path baseDir, String cmdLine, int expectedExitCode) {
        JkProcResult result = executor.prepareJeka(false, baseDir, cmdLine)
                .addEnv("HTTPS_PROXY", "http://127.0.0.1:9")
                .addEnv("HTTP_PROXY", "http://127.0.0.1:9")
                .addEnv("https_proxy", "http://127.0.0.1:9")
                .addEnv("http_proxy", "http://127.0.0.1:9")
                .setFailOnError(false)
                .setCollectStdout(true)
                .setCollectStderr(true)
                .exec();
        String output = result.getStdoutAsString() + result.getStderrAsString();
        Assertions.assertEquals(expectedExitCode, result.getExitCode(), cmdLine + ":\n" + output);
        return output;
    }

}
