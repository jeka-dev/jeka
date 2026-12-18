package dev.jeka.core.api.crypto.gpg;

import dev.jeka.core.internal.crypto.gpg.GpgVerifier;
import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.nio.file.Paths;
import java.nio.charset.StandardCharsets;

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
        Assertions.assertTrue(GpgVerifier.of(resource("pubring.gpg")).verify(sampleFile, signature));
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
        String asciiKey = new String(this.getClass().getResourceAsStream("jeka-unit-test-key.asc").readAllBytes(),
                StandardCharsets.UTF_8);
        String passphrase = "toto";
        final JkGpgSigner pgp = JkGpgSigner.ofAsciiKey(asciiKey, passphrase);
        Path signature = pgp.sign(sampleFileCopy());
        Assertions.assertTrue(Files.size(signature) > 0);
    }

    // The key and passphrase may come from property files, not only from system properties and the environment
    @Test
    void testSignWithKeyFromProperties() throws Exception {
        String asciiKey = new String(this.getClass().getResourceAsStream("jeka-unit-test-key.asc").readAllBytes(),
                StandardCharsets.UTF_8);
        JkProperties properties = JkProperties.ofMap("jeka.local.properties",
                Map.of("jeka.gpg.secret-key", asciiKey, "jeka.gpg.passphrase", "toto"));
        Path signature = JkGpgSigner.ofProperties(properties).sign(sampleFileCopy());
        Assertions.assertTrue(Files.size(signature) > 0);
    }

    private Path sampleFileCopy() throws Exception {
        return Files.copy(resource("sampleFileToSign.txt"), tempDir.resolve("sampleFileToSign.txt"));
    }

    private static Path resource(String name) throws Exception {
        return Paths.get(JkGpgTest.class.getResource(name).toURI());
    }

}
