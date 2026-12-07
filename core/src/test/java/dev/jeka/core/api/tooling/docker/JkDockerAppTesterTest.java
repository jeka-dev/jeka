package dev.jeka.core.api.tooling.docker;

import dev.jeka.core.api.system.JkLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class JkDockerAppTesterTest {

    // Images of this test only, so that cleaning them can't remove other images
    private static final String PREFIX = "jk-test-dockerapptester-";

    private final JkDocker docker = JkDocker.of();

    @BeforeEach
    void setUp() {
        assumeTrue(docker.isPresent(), "Docker is not available");
        removeContainersAndImages();
    }

    @AfterEach
    void tearDown() {
        if (docker.isPresent()) {
            removeContainersAndImages();
        }
    }

    // Also removes the containers, in case the tester leaves one: an image can't be removed while a container uses it
    private void removeContainersAndImages() {
        List<String> containerIds = docker.copy()
                .addParams("ps", "-aq", "--filter", "name=^" + PREFIX)
                .setInheritIO(false).setLogWithJekaDecorator(false).setCollectStdout(true)
                .exec().getStdoutAsMultiline();
        containerIds.stream().filter(id -> !id.isBlank()).forEach(id -> docker.copy().addParams("rm", "-f", id)
                .setInheritIO(false).setLogWithJekaDecorator(false).exec());
        docker.removeImagesStartingWith(PREFIX);
    }

    @Test
    void run_appStoppedAfterTests_noErrorLogged() {
        List<String> testedUrls = new ArrayList<>();
        JkDockerAppTester tester = JkDockerAppTester.of(httpServerBuild(), testedUrls::add)
                .setImageName(PREFIX + "http");

        String log = logOf(tester);

        assertEquals(1, testedUrls.size(), log);
        assertTrue(log.contains("Application stopped"), log);
        assertFalse(log.contains("Process exited with error code"),
                "Removing the container should not be logged as an error:\n" + log);
        assertFalse(docker.hasLocalImage(PREFIX + "http"), "The image should be removed");
    }

    @Test
    void run_containerFailsAtStart_failureReported() {
        JkDockerBuild build = JkDockerBuild.of()
                .setBaseImage("alpine:latest")
                .setNonRootUserCreationMode(JkDockerBuild.NonRootMode.NEVER);
        build.dockerfileTemplate.addEntrypoint("sh", "-c", "exit 3");
        JkDockerAppTester tester = JkDockerAppTester.of(build, url -> fail("No test should run"))
                .setImageName(PREFIX + "failing");

        RuntimeException e = assertThrows(RuntimeException.class, () -> logOf(tester));

        assertTrue(e.getMessage().contains("error code 3"), e.getMessage());
        assertTrue(containerIdsOf(PREFIX + "failing-").isEmpty(), "The stopped container should be removed");
        assertFalse(docker.hasLocalImage(PREFIX + "failing"), "The image should be removed");
    }

    private List<String> containerIdsOf(String namePrefix) {
        return docker.copy()
                .addParams("ps", "-aq", "--filter", "name=^" + namePrefix)
                .setInheritIO(false).setLogWithJekaDecorator(false).setCollectStdout(true)
                .exec().getStdoutAsMultiline().stream().filter(id -> !id.isBlank()).toList();
    }

    // A container answering 200 to any request on port 8080, using only the busybox tools of Alpine
    private static JkDockerBuild httpServerBuild() {
        JkDockerBuild build = JkDockerBuild.of()
                .setBaseImage("alpine:latest")
                .setNonRootUserCreationMode(JkDockerBuild.NonRootMode.NEVER);
        build.dockerfileTemplate.addEntrypoint("sh", "-c",
                "while true; do printf 'HTTP/1.0 200 OK\\r\\nContent-Length: 2\\r\\n\\r\\nok' | nc -l -p 8080; done");
        return build;
    }

    private static String logOf(Runnable runnable) {
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        // Run alone, the test JVM has the no-op decorator of JkLog, which logs nothing even when redirected
        JkLog.JkState.save();
        PrintStream systemOut = System.out;
        PrintStream systemErr = System.err;
        JkLog.setDecorator(JkLog.Style.INDENT);
        PrintStream initialOut = JkLog.getOutPrintStream();
        PrintStream initialErr = JkLog.getErrPrintStream();
        PrintStream stream = new PrintStream(log, true, StandardCharsets.UTF_8);
        JkLog.redirect(stream, stream);
        try {
            runnable.run();
        } finally {
            JkLog.redirect(initialOut, initialErr);
            JkLog.JkState.restore();
            System.setOut(systemOut);
            System.setErr(systemErr);
        }
        return log.toString(StandardCharsets.UTF_8);
    }

}
