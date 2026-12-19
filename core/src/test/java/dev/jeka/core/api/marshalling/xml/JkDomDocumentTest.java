package dev.jeka.core.api.marshalling.xml;

import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.internal.utils.PathUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

class JkDomDocumentTest {

    @Test
    @Disabled
    void print() {
        DomDocument doc = DomDocument.parse(JkDomDocumentTest.class.getResourceAsStream("sample.xml"));
        doc.root()
                .child("component")
                    .child("modules")
                            .add("module").attr("filepath", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa").attr("fileurl", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb").make();
        System.out.println(doc.toXml());
        doc.print(System.out);
    }

    @Test
    void modifyAndSave() {
        DomDocument doc = DomDocument.parse(JkDomDocumentTest.class.getResourceAsStream("sample.xml"));
        Path temp = PathUtils.createTempFile("jktest", ".xml");
        doc.root().child("component/version").text("2")
                        .getDoc().save(temp);
        Assertions.assertEquals("2", DomDocument.parse(temp).root().child("component/version").text());
    }

}