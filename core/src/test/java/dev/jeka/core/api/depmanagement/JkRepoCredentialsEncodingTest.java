package dev.jeka.core.api.depmanagement;

import org.junit.jupiter.api.Test;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkRepoCredentialsEncodingTest {

    @Test
    void toAuthorizationHeader_missingPassword_encodesAnEmptyOne() {
        String header = JkRepo.JkRepoCredentials.of("user", null).toAuthorizationHeader();

        assertEquals("Basic " + base64("user:"), header);
    }

    @Test
    void toAuthorizationHeader_missingUser_encodesAnEmptyOne() {
        String header = JkRepo.JkRepoCredentials.of(null, "secret").toAuthorizationHeader();

        assertEquals("Basic " + base64(":secret"), header);
    }

    @Test
    void toAuthorizationHeader_noUserNorPassword_isNull() {
        assertNull(JkRepo.JkRepoCredentials.of(null, null).toAuthorizationHeader());
    }

    @Test
    void encodedBase64_missingValues_areEncodedEmpty() {
        assertEquals(base64("user:"), JkRepo.JkRepoCredentials.of("user", null).encodedBase64());
        assertEquals(base64(":"), JkRepo.JkRepoCredentials.of(null, null).encodedBase64());
    }

    @Test
    void isInsecure_plainHttp_onlyForOtherMachines() throws Exception {
        assertTrue(JkRepo.isInsecure(new URL("http://repo.example.com/maven")));
        assertTrue(JkRepo.isInsecure(new URL("http://REPO.EXAMPLE.COM/maven")));
        assertFalse(JkRepo.isInsecure(new URL("http://localhost:8081/maven")));
        assertFalse(JkRepo.isInsecure(new URL("http://127.0.0.1/maven")));
        assertFalse(JkRepo.isInsecure(new URL("https://repo.example.com/maven")));
    }

    private static String base64(String text) {
        return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

}
