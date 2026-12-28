package dev.jeka.core.api.system;

import java.io.PrintStream;

/**
 * Gives tests of other packages access to the package-private members of {@link JkLog}.
 */
public final class JkLogTestAccess {

    private JkLogTestAccess() {
        // Not meant to be instantiated
    }

    /**
     * Runs the specified action with its logs, not verbose, written to the specified stream, then restores the state
     * of JkLog.
     */
    public static void withOutput(PrintStream stream, Runnable action) {
        PrintStream out = System.out;
        PrintStream err = System.err;
        JkLog.JkState.save();
        try {
            JkLog.setVerbosity(JkLog.Verbosity.INFO);  // the CI runs the tests with --verbose
            JkLog.setDecorator(new JkIndentLogDecorator());
            JkLog.redirect(stream, stream);
            action.run();
        } finally {
            JkLog.JkState.restore();
            System.setOut(out);
            System.setErr(err);
        }
    }
}
