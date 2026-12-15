package dev.jeka.core.api.system;

import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    // A '${X}' reference resolved by the environment is listed with its value
    @Test
    void envReference_isListed() {
        String envName = System.getenv().keySet().stream().filter(name -> name.matches("[A-Z_]+"))
                .findFirst().orElseThrow();
        JkProperties props = JkProperties.ofMap("local.properties", Map.of("my.plain", "${" + envName + "}"))
                .withFallback(JkProperties.ENVIRONMENT_VARIABLES);

        String text = props.toColumnText(30, 500, false).toString();
        assertTrue(text.contains("my.plain"), text);
        assertTrue(text.contains(System.getenv(envName)), text);
    }

    // An environment variable overriding a key written with '-' is named as its source
    @Test
    void envOverridingDashKey_sourceIsEnvironment() {
        String envName = System.getenv().keySet().stream().filter(name -> name.matches("[A-Z]+_[A-Z_]+"))
                .findFirst().orElse(null);
        org.junit.jupiter.api.Assumptions.assumeTrue(envName != null, "No environment variable with '_'");
        String dashKey = envName.toLowerCase().replace('_', '-');
        JkProperties props = JkProperties.ofSysPropsThenEnv()
                .withFallback(JkProperties.ofMap("jeka.properties", Map.of(dashKey, "from-file")));

        String text = props.toColumnText(80, 500, false).toString();
        String line = text.lines().filter(candidate -> candidate.contains(dashKey)).findFirst().orElse(text);
        assertTrue(line.contains("Environment Variables"), line);
        assertFalse(line.contains("from-file"), line);
    }

    // A long key is cut in the middle, so that its end, which tells it apart, stays visible
    @Test
    void ellipseMiddle_longKey_keepsItsEnd() {
        String key = "jeka.repos.publish.headers.Authorization";
        String result = JkProperties.ellipseMiddle(key, 27);
        assertEquals(27, result.length());
        assertTrue(result.startsWith("jeka.rep..."), result);
        assertTrue(result.endsWith("Authorization"), result);
        assertEquals("short.key", JkProperties.ellipseMiddle("short.key", 27));
    }

}
