package dev.jeka.core.api.crypto.gpg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class JkGpgSignerFactoryTest {

    @Test
    void ofSecretRingAndDefaultGnuPg_createSigners(@TempDir Path tempDir) {
        assertNotNull(JkGpgSigner.ofSecretRing(tempDir.resolve("secring.gpg"), "passphrase"));
        assertNotNull(JkGpgSigner.ofDefaultGnuPg("passphrase", ""));
    }

    // Without key, the signer is created anyway, and fails only when signing
    @Test
    void ofStandardProperties_withoutKey_createsSigner() {
        assertNotNull(JkGpgSigner.ofStandardProperties());
    }

}
