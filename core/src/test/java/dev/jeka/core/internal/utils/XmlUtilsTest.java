package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;

import java.nio.file.Files;
import java.nio.file.Path;

class XmlUtilsTest {

    @Test
    void documentFrom_externalEntityNotResolved() throws Exception {
        Path secret = Files.createTempFile("jk-xxe-secret", ".txt");
        Files.writeString(secret, "TOP-SECRET");
        String xml = "<?xml version=\"1.0\"?>\n"
                + "<!DOCTYPE root [<!ENTITY xxe SYSTEM \"" + secret.toUri() + "\">]>\n"
                + "<root>&xxe;</root>";
        try {
            Document doc = XmlUtils.documentFrom(xml);
            Assertions.assertFalse(doc.getDocumentElement().getTextContent().contains("TOP-SECRET"));
        } catch (RuntimeException e) {
            // Rejecting the document is fine too: the secret did not leak.
        } finally {
            Files.deleteIfExists(secret);
        }
    }

    @Test
    void documentFrom_plainXmlStillParsed() {
        Document doc = XmlUtils.documentFrom("<root><a>x &amp; y</a></root>");
        Assertions.assertEquals("x & y", XmlUtils.directChild(doc.getDocumentElement(), "a").getTextContent());
    }

}
