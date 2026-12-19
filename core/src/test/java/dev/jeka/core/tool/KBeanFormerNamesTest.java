package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class KBeanFormerNamesTest {

    private static final String RENAMED = RenamedKBean.class.getName();

    private static final String OTHER = FormerNameHolderKBean.class.getName();

    private static final ClassLoader LOADER = KBeanFormerNamesTest.class.getClassLoader();

    @Test
    void findClassName_currentName() {
        assertEquals(Optional.of(RENAMED), KBeanFormerNames.findClassName(List.of(OTHER, RENAMED), "renamed", LOADER));
    }

    @Test
    void findClassName_formerName() {
        assertEquals(Optional.of(RENAMED), KBeanFormerNames.findClassName(List.of(OTHER, RENAMED), "oldName", LOADER));
        assertEquals(Optional.of(RENAMED),
                KBeanFormerNames.findClassName(List.of(OTHER, RENAMED), "olderName", LOADER));
    }

    @Test
    void findClassName_currentNameWinsOverFormerName() {
        // FormerNameHolderKBean declares 'renamed' as a former name: the KBean currently named so wins
        assertEquals(Optional.of(RENAMED), KBeanFormerNames.findClassName(List.of(OTHER, RENAMED), "renamed", LOADER));
    }

    @Test
    void findClassName_unknownName() {
        assertEquals(Optional.empty(), KBeanFormerNames.findClassName(List.of(OTHER, RENAMED), "unknown", LOADER));
        assertEquals(Optional.empty(), KBeanFormerNames.findClassName(List.of(OTHER, RENAMED), "", LOADER));
        assertEquals(Optional.empty(), KBeanFormerNames.findClassName(List.of("not.a.Clazz"), "unknown", LOADER));
    }

    @Test
    void of_readsAnnotation() {
        assertEquals(List.of("oldName", "olderName"), KBeanFormerNames.of(RenamedKBean.class));
        assertEquals(List.of(), KBeanFormerNames.of(KBean.class));
    }

    @Test
    void propertiesWithFormerName_areReadAsFieldValues() {
        JkProperties props = JkProperties.ofMap(Map.of("@oldName.size", "3", "@renamed.color", "red"));
        List<String> propNames = BeanUtils.extractKBeanPropertyNamesFromProps(RenamedKBean.class, props);
        assertTrue(propNames.containsAll(List.of("size", "color")), propNames.toString());
    }

    @Test
    void defaultKBean_formerName() {
        JkProperties props = JkProperties.ofMap(Map.of(JkConstants.KBEAN_DEFAULT_PROP, "oldName"));
        assertEquals(RENAMED, DefaultKBeanResolver.get(false, props, List.of(OTHER, RENAMED), List.of()));
    }

}

@JkFormerNames({"oldName", "olderName"})
class RenamedKBean extends KBean {

    public int size;

    public String color;

}

@JkFormerNames("renamed")
class FormerNameHolderKBean extends KBean {
}
