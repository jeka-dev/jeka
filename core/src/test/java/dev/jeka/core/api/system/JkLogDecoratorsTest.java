package dev.jeka.core.api.system;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class JkLogDecoratorsTest {

    // Each decorator handles every kind of event, nested tasks included
    @Test
    void decorators_handleAllEventTypes() {
        for (JkLog.Style style : JkLog.Style.values()) {
            logAllEventTypes(style);
        }
    }

    private static void logAllEventTypes(JkLog.Style style) {
        JkLog.JkState.save();
        JkLog.Verbosity verbosity = JkLog.getVerbosity();
        try {
            JkLog.setDecorator(style);
            JkLog.setVerbosity(JkLog.Verbosity.DEBUG);
            assertDoesNotThrow(() -> {
                JkLog.startTask("outer");
                JkLog.info("info message");
                JkLog.startTask("inner");
                JkLog.verbose("verbose message");
                JkLog.debug("debug message");
                JkLog.warn("warn message");
                JkLog.error("error message");
                System.out.println("raw output");
                JkLog.endTask();
                JkLog.endTask("done");
            });
        } finally {
            JkLog.setVerbosity(verbosity);
            JkLog.JkState.restore();
        }
    }

}
