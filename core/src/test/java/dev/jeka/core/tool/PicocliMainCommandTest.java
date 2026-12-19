package dev.jeka.core.tool;

import dev.jeka.core.tool.CommandLine.Model.CommandSpec;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PicocliMainCommandTest {

    @Test
    void programOption_hasTheNameHandledByShellScripts() {
        CommandSpec spec = CommandSpec.forAnnotatedObject(new PicocliMainCommand());

        // 'jeka' and 'jeka.ps1' only handle these names
        assertNotNull(spec.findOption("-p"));
        assertNotNull(spec.findOption("--program"));
    }

    @Test
    void logOptions_newAndFormerNames() {
        for (String[] args : new String[][] {{"--log-duration", "--log-stderr", "--log-animations=false"},
                {"--duration", "--stderr", "--animations=false"}, {"-ld", "--log-stderr", "-la", "false"}}) {
            PicocliMainCommand mainCommand = new PicocliMainCommand();
            new CommandLine(mainCommand).parseArgs(args);
            LogSettings logSettings = mainCommand.logSettings();
            assertTrue(logSettings.duration, String.join(" ", args));
            assertTrue(logSettings.logOnStderr, String.join(" ", args));
            assertEquals(Boolean.FALSE, logSettings.animation, String.join(" ", args));
        }
    }

    @Test
    void formerLogOptionNames_areHiddenFromHelp() {
        CommandSpec spec = CommandSpec.forAnnotatedObject(new PicocliMainCommand());
        assertTrue(spec.findOption("--duration").hidden());
        assertTrue(spec.findOption("--stderr").hidden());
        assertTrue(spec.findOption("--animations").hidden());
        assertFalse(spec.findOption("--log-duration").hidden());
    }
}
