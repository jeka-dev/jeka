package dev.jeka.core.api.depmanagement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkRepoCredentialsAndVersionsTest {

    // Values already set are kept, missing ones are taken from the merged credentials
    @Test
    void mergeCredential_completesMissingValues() {
        JkRepo repo = JkRepo.of("https://example.invalid/repo")
                .setCredentials(JkRepo.JkRepoCredentials.of("user", null, null));
        repo.mergeCredential(JkRepo.JkRepoCredentials.of("other", "pwd", "realm"));
        assertEquals("user", repo.getCredentials().getUserName());
        assertEquals("pwd", repo.getCredentials().getPassword());
        assertEquals("realm", repo.getCredentials().getRealm());
    }

    @Test
    void versionProvider_toJavaCode() {
        String code = JkVersionProvider.of("org.example:lib", "1.2").toJavaCode(4);
        assertTrue(code.contains(".and(\"org.example:lib\", \"1.2\")"), code);
    }

}
