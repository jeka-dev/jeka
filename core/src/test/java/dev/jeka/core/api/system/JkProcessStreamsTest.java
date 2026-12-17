package dev.jeka.core.api.system;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class JkProcessStreamsTest {

    // Writes 200 KB on stdout and on stderr: more than the pipe buffers
    private static Path bigOutputProgram(Path dir) throws Exception {
        Path source = dir.resolve("BigOutput.java");
        Files.writeString(source, """
                public class BigOutput {
                    public static void main(String[] args) {
                        String line = "x".repeat(99);
                        for (int i = 0; i < 2000; i++) {
                            System.out.println(line);
                            System.err.println(line);
                        }
                        System.out.println("out-end");
                        System.err.println("err-end");
                    }
                }
                """);
        return source;
    }

    private static JkProcess java(Path source) {
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        return JkProcess.of(java, source.toString()).setLogCommand(false);
    }

    // Neither displayed nor collected: the output is discarded, the process does not block on full pipes
    @Test
    void exec_outputNotReadNorDisplayed_doesNotBlock(@TempDir Path tempDir) throws Exception {
        Path source = bigOutputProgram(tempDir);
        JkProcResult result = assertTimeoutPreemptively(Duration.ofSeconds(60), () ->
                java(source).setLogWithJekaDecorator(false).exec());
        assertEquals(0, result.getExitCode());
    }

    @Test
    void exec_collected_readsBothStreams(@TempDir Path tempDir) throws Exception {
        Path source = bigOutputProgram(tempDir);
        JkProcResult result = assertTimeoutPreemptively(Duration.ofSeconds(60), () ->
                java(source).setLogWithJekaDecorator(false).setCollectStdout(true).setCollectStderr(true).exec());
        assertTrue(result.getStdoutAsString().contains("out-end"));
        assertTrue(result.getStderrAsString().contains("err-end"));
    }

    // With the error stream redirected, stderr is part of the collected stdout
    @Test
    void exec_redirectErrorStream_collectsBothInStdout(@TempDir Path tempDir) throws Exception {
        Path source = bigOutputProgram(tempDir);
        JkProcResult result = assertTimeoutPreemptively(Duration.ofSeconds(60), () ->
                java(source).setLogWithJekaDecorator(false).setRedirectErrorStream(true).setCollectStdout(true).exec());
        String stdout = result.getStdoutAsString();
        assertTrue(stdout.contains("out-end") && stdout.contains("err-end"));
    }

}
