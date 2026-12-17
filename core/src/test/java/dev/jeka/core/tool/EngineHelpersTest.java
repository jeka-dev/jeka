package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests small helpers of the engine: post-initializer errors, KBean property validation and
 * multi-value properties.
 */
class EngineHelpersTest {

    private BehaviorSettings initialSettings;

    private JkLog.Verbosity initialVerbosity;

    @BeforeEach
    void setUp() {
        initialSettings = BehaviorSettings.INSTANCE;
        initialVerbosity = JkLog.getVerbosity();
    }

    @AfterEach
    void tearDown() {
        BehaviorSettings.INSTANCE = initialSettings;
        JkLog.setVerbosity(initialVerbosity);
    }

    private static BehaviorSettings settings(boolean force, boolean strict) {
        return new BehaviorSettings(null, false, false, force, false, null, strict, false);
    }

    // ------------------ post-initializer errors

    static class SampleKBean extends KBean {

        public final JkMultiValue<Item> items = JkMultiValue.of(Item.class);

        public String name;

        public static class Item {
            public String label;
        }
    }

    @Test
    void handleError_notForced_rethrows() {
        BehaviorSettings.INSTANCE = settings(false, false);
        assertThrows(IllegalStateException.class,
                () -> PostInitializer.handleError("init", null, new IllegalStateException("boom")));
        assertThrows(AssertionError.class,
                () -> PostInitializer.handleError("init", null, new AssertionError("boom")));
    }

    @Test
    void handleError_forced_onlyLogs() {
        BehaviorSettings.INSTANCE = settings(true, false);
        JkLog.setVerbosity(JkLog.Verbosity.VERBOSE);
        assertDoesNotThrow(() -> PostInitializer.handleError("init", null, new IllegalStateException("boom")));
    }

    // ------------------ KBean property validation

    @Test
    void validateKBeanProps_unknownKBeanOrField() {
        List<String> classNames = List.of(SampleKBean.class.getName());
        String beanName = KBean.name(SampleKBean.class);
        JkProperties unknownBean = JkProperties.ofMap("test", Map.of("@nothere.name", "x"));
        JkProperties unknownField = JkProperties.ofMap("test", Map.of("@" + beanName + ".unknown", "x"));
        JkProperties ok = JkProperties.ofMap("test", Map.of("@" + beanName + ".name", "x"));

        BehaviorSettings.INSTANCE = settings(false, false);
        assertDoesNotThrow(() -> Main.validateKBeanProps(unknownBean, classNames));
        assertDoesNotThrow(() -> Main.validateKBeanProps(unknownField, classNames));

        BehaviorSettings.INSTANCE = settings(false, true);
        assertThrows(IllegalStateException.class, () -> Main.validateKBeanProps(unknownBean, classNames));
        assertThrows(IllegalStateException.class, () -> Main.validateKBeanProps(unknownField, classNames));
        assertDoesNotThrow(() -> Main.validateKBeanProps(ok, classNames));
    }

    // ------------------ multi-value properties

    @Test
    void setValue_multiValueOfObjects_createsTheEntry() {
        SampleKBean bean = new SampleKBean();
        BeanUtils.setValue(bean, "items.first.label", "First");
        BeanUtils.setValue(bean, "items.first.label", "First again");
        assertEquals("First again", bean.items.get("first").label);
    }

    // ------------------ application class path

    // Regression: on Windows the scripts put 'jeka-boot\*' in java.class.path, which Paths.get rejects (-sk runs)
    @Test
    void classPathDirCandidates_wildcardAndInvalidEntries_skipped() {
        String sep = java.io.File.pathSeparator;
        String classPath = String.join(sep, "classes", "jeka-boot" + java.io.File.separator + "*", "lib/*", "*", "",
                "bad\u0000entry", "other-classes");

        List<Path> entries = Engine.classPathDirCandidates(classPath);

        assertEquals(List.of(Paths.get("classes"), Paths.get("other-classes")), entries);
    }

}
