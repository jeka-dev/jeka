package dev.jeka.core.internal.crypto.gpg.embedded.bc;

import dev.jeka.core.api.crypto.gpg.PgpRunner;
import dev.jeka.core.internal.utils.IOUtils;
import org.junit.jupiter.api.Test;


import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

@SuppressWarnings("javadoc")
class BcGpgDoerTest {

    @Test
    void testSignAndVerify() throws Exception {
        Path asmSignature = Files.createTempFile("jeka", ".asm");
        InputStream secring = PgpRunner.class.getResourceAsStream("secring.gpg");
        BcGpgDoer.sign(sample(), secring, "",
                IOUtils.outputStream(asmSignature.toFile(), false), "jerkar".toCharArray());
        final boolean result = BcGpgDoer.verify(sample(), IOUtils.inputStream(asmSignature.toFile()),
                PgpRunner.class.getResourceAsStream("pubring.gpg"));
        System.out.println(result);
    }

    @Test
    void createKey() throws Exception {
        String asciiKey = new String(PgpRunner.class.getResourceAsStream("jeka-unit-test-key.asc").readAllBytes(),
                StandardCharsets.UTF_8);
        BcGpgDoer.createSecretKey(asciiKey);
    }

    private static InputStream sample() {
        return PgpRunner.class.getResourceAsStream("sampleFileToSign.txt");
    }

}
