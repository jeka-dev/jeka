package dev.jeka.core.api.testing;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.NetUtils;
import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.api.system.JkException;

/**
 * Template class to test an application that must be started first, typically for end-to-end tests.
 * <p>
 * Subclasses implement:
 * <ul>
 *     <li>starting and stopping the application and its environment</li>
 *     <li>checking that the application is ready</li>
 *     <li>running the tests</li>
 * </ul>
 * The {@link #run()} method then orchestrates the whole execution: it starts the application, waits until
 * it is ready, runs the tests and stops the application.
 */
public abstract class JkApplicationTester implements Runnable {

    /**
     * Maximum time, in milliseconds, to wait for the application to be ready.
     */
    protected int startTimeout = 15*1000;

    /**
     * Delay, in milliseconds, between two readiness checks.
     */
    protected int reAttemptDelay = 1000;

    private volatile Throwable appStartFailure;

    /**
     * Starts the application in a separate thread, waits until it is ready, runs the tests and then stops the
     * application gracefully.
     *
     * @throws IllegalStateException if the application is not ready before {@link #startTimeout}.
     */
    public final void run() {
        init();
        JkLog.info("Starting the application...");
        Thread thread = new Thread(this::doStart);
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
        checkUntilReady();
        JkLog.info("Application started");

        try {
            executeTests();
        } finally {
            JkLog.verbose("Stopping the application...");
            try {
                stopGracefully();
                JkLog.info("Application stopped");
            } catch (Exception e) {
                JkLog.warn("Error while stopping the application:", e.getMessage());
                if (JkLog.isVerbose()) {
                    e.printStackTrace(JkLog.getErrPrintStream());
                }
            }

        }
    }

    /**
     * Prepares what is needed to start and stop the application, such as its base URL or port.
     * Does nothing by default.
     */
    protected void init() {

    }

    /**
     * Starts the application and its environment. This method is invoked in a separate thread and may block.
     * The application is terminated by {@link #stopGracefully()} or {@link #stopForcefully()}.
     */
    protected abstract void startApp();

    /**
     * Returns <code>true</code> if the application is ready to be tested.
     */
    protected abstract boolean isApplicationReady();

    /**
     * Executes the tests on the running application.
     * It is expected to throw an exception (e.g. {@link IllegalStateException}) if tests fail.
     */
    protected abstract void executeTests();

    /**
     * Stops the application and its environment, once the tests are done. Does nothing by default.
     */
    protected void stopGracefully() {
    }

    /**
     * Stops the application when it is not ready before the timeout, or when its start failed, to release what
     * the start left. Calls {@link #stopGracefully()} by default.
     */
    protected void stopForcefully() {
        stopGracefully();
    }

    /**
     * Returns a free port of the dynamic port range (49152-65535).
     */
    protected final int findFreePort() {
        return NetUtils.findFreePort(49152, 65535);
    }

    private void doStart() {
        try {
            startApp();
        } catch (Throwable t) {
            this.appStartFailure = t;
        }
    }

    private void checkUntilReady() {
        long start = System.currentTimeMillis();
        JkLog.verbose("Checking if the application is started...");
        while ( (System.currentTimeMillis() - start) < startTimeout ) {
            if (appStartFailure != null) {
                // Releases what the start left, as a stopped Docker container
                try {
                    stopForcefully();
                } catch (RuntimeException e) {
                    JkLog.verbose("Error while cleaning after the failed start: %s", e.getMessage());
                }
                throw new JkException("Application start failed: " + appStartFailure.getMessage());
            }
            JkLog.verbose("Pinging application...");
            if (isApplicationReady()) {
                return;
            }
            Thread.yield();
            JkLog.verbose("Not yet ready.");
            SystemUtils.sleep(reAttemptDelay);
        }

        // The application did not start on time
        try {
            stopForcefully();
        } catch (RuntimeException e) {
            JkLog.warn("Error while attempting to stop application forcefully : %s", e.getMessage());
        }
        throw new IllegalStateException("Application did not get ready prior timeout of "
                + startTimeout +  " milliseconds");
    }
}
