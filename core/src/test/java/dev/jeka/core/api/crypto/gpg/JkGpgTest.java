package dev.jeka.core.api.crypto.gpg;

import dev.jeka.core.api.utils.JkUtilsIO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

// Files are signed in a temp dir: signing a resource in place writes its signature into the test class dir.
@SuppressWarnings("javadoc")
class JkGpgTest {

    @TempDir
    Path tempDir;

    @Test
    void testSignWithRing() throws Exception {
        final Path secringFile = resource("secring.gpg");
        final JkGpgSigner pgp = JkGpgSigner.ofSecretRing(secringFile, "jerkar", "");
        final Path sampleFile = sampleFileCopy();
        Path signature = pgp.sign(sampleFile);
        Assertions.assertTrue(Files.exists(signature));
        Assertions.assertTrue(JkGpgVerifier.of(resource("pubring.gpg")).verify(sampleFile, signature));
    }

    @Test
    void testWithRingUsingBadPassword() throws Exception {
        Path secringFile = resource("secring.gpg");
        JkGpgSigner signer = JkGpgSigner.ofSecretRing(secringFile, "badPassword", "");
        Path sampleFile = sampleFileCopy();
        Path signatureFile = tempDir.resolve("signature-fake.asc");
        Assertions.assertThrows(RuntimeException.class, () -> signer.sign(sampleFile, signatureFile));
    }

    @Test
    void testSignWithAsciiKey() throws Exception {
        String asciiKey = JkUtilsIO.readAsString(this.getClass().getResourceAsStream("jeka-unit-test-key.asc"));
        String passphrase = "toto";
        final JkGpgSigner pgp = JkGpgSigner.ofAsciiKey(asciiKey, passphrase);
        Path signature = pgp.sign(sampleFileCopy());
        Assertions.assertTrue(Files.size(signature) > 0);
    }

    private Path sampleFileCopy() throws Exception {
        return Files.copy(resource("sampleFileToSign.txt"), tempDir.resolve("sampleFileToSign.txt"));
    }

    private static Path resource(String name) throws Exception {
        return Paths.get(JkGpgTest.class.getResource(name).toURI());
    }

}
