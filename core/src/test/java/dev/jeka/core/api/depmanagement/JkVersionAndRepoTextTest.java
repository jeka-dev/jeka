package dev.jeka.core.api.depmanagement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkVersionAndRepoTextTest {

    @Test
    void isDynamic() {
        assertTrue(JkVersion.of("3.0-SNAPSHOT").isDynamic());
        assertTrue(JkVersion.of("1.4.+").isDynamic());
        assertFalse(JkVersion.of("1.4.0").isDynamic());
    }

    // The secret of the header is not shown
    @Test
    void repoToString_authorizationHeader_isMasked() {
        String text = JkRepo.of("https://example.invalid/repo").setHttpHeaders("Authorization", "Bearer secret").toString();
        assertTrue(text.contains("Authorization: ***"), text);
        assertFalse(text.contains("secret"), text);
    }

}
