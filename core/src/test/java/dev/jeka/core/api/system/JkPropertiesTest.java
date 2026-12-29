package dev.jeka.core.api.system;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkPropertiesTest {

    // 'my-dash.key' must find MY_DASH_KEY, also when the environment is a fallback of other properties
    @Test
    void get_dashedNameInFallbackChain_findsUpperCaseEnvVar() {
        Optional<String> envVar = System.getenv().keySet().stream()
                .filter(name -> name.matches("[A-Z0-9]+_[A-Z0-9_]+"))
                .findFirst();
        Assumptions.assumeTrue(envVar.isPresent(), "No environment variable named as MY_VAR");
        String dashedName = envVar.get().toLowerCase().replaceFirst("_", "-");
        JkProperties props = JkProperties.ofSysPropsThenEnv().withFallback(JkProperties.ofMap("test", Map.of()));

        assertEquals(System.getenv(envVar.get()), props.get(dashedName));
        assertTrue(props.containsKey(dashedName));
    }

    @Test
    void getTrimmedNonBlank_trims() {
        Map<String, String> map = new HashMap<>();
        map.put("a", "  value  ");
        map.put("b", "   ");
        JkProperties props = JkProperties.ofMap("test", map);
        assertEquals("value", props.getTrimmedNonBlank("a"));
        assertEquals(null, props.getTrimmedNonBlank("b"));
    }

    @Test
    void get() {
        Map<String, String> map = new HashMap<>();
        map.put("foo", "fooValue");
        map.put("bar", "bar ${foo}");
        assertEquals("bar fooValue", JkProperties.ofMap("", map).get("bar"));
        map.put("bar", "bar value");
        assertEquals("bar value", JkProperties.ofMap("", map).get("bar"));
    }

    @Test
    void get_undefinedReference_fails() {
        Map<String, String> map = new HashMap<>();
        map.put("bar", "${undefined.zzz}");
        Exception e = assertThrows(IllegalArgumentException.class, () -> JkProperties.ofMap("", map).get("bar"));
        assertEquals("Property 'bar' references '${undefined.zzz}' which is not defined.", e.getMessage());
    }

    @Test
    void get_referenceWithDefault() {
        Map<String, String> map = new HashMap<>();
        map.put("jk.test.defined", "value");
        map.put("jk.test.blank", "");
        map.put("a", "${jk.test.defined:other}");
        map.put("b", "[${jk.test.zzz:}]");
        map.put("c", "${jk.test.zzz:https://example.com:8080}/${jk.test.defined}");
        map.put("d", "[${jk.test.blank:other}]");
        map.put("e", "${jk.test.zzz:${jk.test.defined}}");
        JkProperties props = JkProperties.ofMap("", map);
        assertEquals("value", props.get("a"));
        assertEquals("[]", props.get("b"));
        assertEquals("https://example.com:8080/value", props.get("c"));
        assertEquals("[]", props.get("d"));   // defined, though empty
        Exception e = assertThrows(IllegalArgumentException.class, () -> props.get("e"));
        assertEquals("Property 'e' has a reference in the default value of '${jk.test.zzz}': only a plain text is supported.",
                e.getMessage());
    }

    @Test
    void get_selfReference_failsWithClearMessage() {
        Map<String, String> map = new HashMap<>();
        map.put("jk.test.foo", "${jk.test.foo}");
        map.put("jk.test.a", "x ${jk.test.b}");
        map.put("jk.test.b", "${jk.test.a}");
        map.put("jk.test.c", "${jk.test.d} ${jk.test.d}");
        map.put("jk.test.d", "d");
        JkProperties props = JkProperties.ofMap("", map);
        Exception e = assertThrows(IllegalArgumentException.class, () -> props.get("jk.test.foo"));
        assertEquals("Property 'jk.test.foo' references itself: jk.test.foo -> jk.test.foo.", e.getMessage());
        e = assertThrows(IllegalArgumentException.class, () -> props.get("jk.test.a"));
        assertEquals("Property 'jk.test.a' references itself: jk.test.a -> jk.test.b -> jk.test.a.", e.getMessage());
        assertEquals("d d", props.get("jk.test.c"));  // referenced twice, but no cycle
    }

    @Test
    @Disabled("Only works on some macos system")
    void test_env() {
        String envValue = System.getenv("COMMAND_MODE");
        String propsDotValue = JkProperties.ofSysPropsThenEnv().get("command.mode");
        assertEquals(envValue, propsDotValue);
        String propsHyphenValue = JkProperties.ofSysPropsThenEnv().get("command-mode");
        assertEquals(envValue, propsHyphenValue);
    }

    @Test
    void sensitiveKeyPattern() {
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("@maven.repos.publish.password"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("sonar.token"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("signingKeyPassphrase"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("jeka.gpg.passphrase"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("jeka.gpg.secret-key"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("JEKA_CENTRAL_PORTAL_SIGN_KEY"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("@centralportal.signingKey"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("private_key"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("jeka.repos.publish.headers.Authorization"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("jeka.repos.gitlab.headers.Private-Token"));
        assertTrue(JkProperties.SENSITIVE_KEY_PATTERN.test("jeka.repos.company.headers.X-Api-Key"));
        assertFalse(JkProperties.SENSITIVE_KEY_PATTERN.test("jeka.gpg.public-key"));
        assertFalse(JkProperties.SENSITIVE_KEY_PATTERN.test("@project.moduleId"));
        assertFalse(JkProperties.SENSITIVE_KEY_PATTERN.test("sonar.projectKey"));
        assertFalse(JkProperties.SENSITIVE_KEY_PATTERN.test("@centralportal.username"));
    }
}
