package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.Test;

import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyNamesTest {

    @Test
    void jekaInjectClasspathProp_failsNamingReplacement() {
        JkProperties props = JkProperties.ofMap(Map.of("jeka.inject.classpath", "foo:bar:1.0"));
        JkException e = assertThrows(JkException.class,
                () -> Engine.fullDependencies(Paths.get(""), props, new ParsedSourceInfo()));
        assertTrue(e.getMessage().contains("'jeka.classpath'"), e.getMessage());
    }

    @Test
    void jekaDefaultKBeanProp_failsNamingReplacement() {
        JkProperties props = JkProperties.ofMap(Map.of("jeka.default.kbean", "project"));
        JkException e = assertThrows(JkException.class,
                () -> DefaultKBeanResolver.get(false, props, List.of(), List.of()));
        assertTrue(e.getMessage().contains("'jeka.kbean.default'"), e.getMessage());
    }

}
