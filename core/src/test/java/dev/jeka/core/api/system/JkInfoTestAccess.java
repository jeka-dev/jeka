package dev.jeka.core.api.system;

/**
 * Gives tests of other packages access to the package-private members of {@link JkInfo}.
 */
public final class JkInfoTestAccess {

    private JkInfoTestAccess() {
        // Not meant to be instantiated
    }

    /**
     * Overrides the JeKa version read from the manifest. Pass <code>null</code> to read it again.
     */
    public static void setVersion(String version) {
        JkInfo.setVersion(version);
    }
}
