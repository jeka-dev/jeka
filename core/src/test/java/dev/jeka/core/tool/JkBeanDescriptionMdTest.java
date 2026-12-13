package dev.jeka.core.tool;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkBeanDescriptionMdTest {

    @Test
    void toMdContent_preInitializer_listsPreInitializedKBeans() {
        String body = JkBeanDescription.of(PicocliHelpTest.PreInitKBean.class, false).toMdContent().body;
        assertTrue(body.contains("pre-initializes the following KBeans"), body);
        assertTrue(body.contains("|-------|-------------|"), body);
    }

    @Test
    void toMdContent_postInitializer_listsPostInitializedKBeans() {
        String body = JkBeanDescription.of(PicocliHelpTest.UndocumentedPostInitKBean.class, false).toMdContent().body;
        assertTrue(body.contains("post-initializes the following KBeans"), body);
        assertFalse(body.contains("Undocumented."), body);  // A hook without @JkDoc shows no description
    }

}
