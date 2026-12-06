package dev.jeka.core.api.system;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkPropertiesColumnTextTest {

    @Test
    void toColumnText_showsSourcesAndMasksSecrets() {
        Map<String, String> global = new TreeMap<>(Map.of("my.password", "secret-value"));
        Map<String, String> local = new TreeMap<>(Map.of("my.long", "x".repeat(200)));
        String localSource = Paths.get("local.properties").toAbsolutePath().toString();
        JkProperties props = JkProperties.ofMap(localSource, local)
                .withFallback(JkProperties.ofMap("/home/me/.jeka/global.properties", global));

        String text = props.toColumnText(30, 50, true).toString();
        assertTrue(text.contains("global.properties"), text);
        assertTrue(text.contains("local.properties"), text);
        assertTrue(text.contains("***"), text);
        assertFalse(text.contains("secret-value"), text);
        assertFalse(text.contains("x".repeat(60)), text);          // truncated
    }

}
