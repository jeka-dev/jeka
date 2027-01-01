package dev.jeka.core.api.depmanagement.resolution;

import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.resolution.JkResolvedDependencyNode.JkModuleNodeInfo;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class JkModuleNodeInfoTest {

    private final JkModuleNodeInfo info = JkModuleNodeInfo.of(JkModuleId.of("com.acme", "lib-jvm"), JkVersion.of("1.0"),
            Set.of("compile"), Set.of("compile"), JkVersion.of("1.0"), List.of());

    @Test
    void withVariant_isDisplayedAndWrittenInXml() throws Exception {
        JkModuleNodeInfo replaced = info.withVariant("Android variant: lib-android");

        assertEquals("Android variant: lib-android", replaced.getVariant());
        assertEquals("com.acme:lib-jvm:1.0 [Android variant: lib-android]", replaced.asString());
        assertEquals("Android variant: lib-android", toXml(replaced).getAttribute("variant"));
    }

    @Test
    void withoutVariant_nothingIsAdded() throws Exception {
        assertNull(info.getVariant());
        assertEquals("com.acme:lib-jvm:1.0", info.asString());
        assertFalse(toXml(info).hasAttribute("variant"));
    }

    private static Element toXml(JkModuleNodeInfo info) throws Exception {
        return JkResolvedDependencyNode.ofModuleDep(info, List.of()).toDomElement(
                DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument(), false);
    }

}
