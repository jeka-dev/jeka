package dev.jeka.core.internal.depmanagement.engine;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ProfileActivationTest {

    private static final String OS_NAME = System.getProperty("os.name").toLowerCase(Locale.ROOT);

    private static final boolean UNIX = ":".equals(System.getProperty("path.separator"));

    @Test
    void isActive_osFamily_matchesCurrentOs() throws Exception {
        assertEquals(OS_NAME.contains("windows"), isActive("<os><family>windows</family></os>"));
        assertEquals(!OS_NAME.contains("windows"), isActive("<os><family>!windows</family></os>"));
        assertEquals(OS_NAME.contains("mac"), isActive("<os><family>mac</family></os>"));
        assertEquals(UNIX, isActive("<os><family>unix</family></os>"));
        assertEquals(!UNIX && !OS_NAME.contains("windows"), isActive("<os><family>dos</family></os>"));
        assertEquals(OS_NAME.contains("linux"), isActive("<os><family>linux</family></os>"));
    }

    @Test
    void isActive_osNameAndArch_matchCurrentOs() throws Exception {
        String arch = System.getProperty("os.arch").toLowerCase(Locale.ROOT);
        assertEquals(true, isActive("<os><name>" + OS_NAME + "</name><arch>" + arch + "</arch></os>"));
        assertFalse(isActive("<os><name>no-such-os</name></os>"));
    }

    @Test
    void isActive_fileCondition_isNotActive() throws Exception {
        assertFalse(isActive("<file><exists>pom.xml</exists></file>"));
    }

    @Test
    void isActive_malformedJdkRange_isNotActive() throws Exception {
        // commons-parent-58 declares <jdk>[9</jdk>: Maven ignores such a profile instead of failing
        assertFalse(isActive("<jdk>[9</jdk>"));
    }

    private static boolean isActive(String content) throws Exception {
        String xml = "<activation>" + content + "</activation>";
        Element activation = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
        return ProfileActivation.isActive(activation);
    }

}
