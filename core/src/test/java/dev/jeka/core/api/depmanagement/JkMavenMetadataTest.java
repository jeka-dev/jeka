package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.depmanagement.publication.JkMavenMetadata;
import org.junit.jupiter.api.Test;


import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.UnsupportedEncodingException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SuppressWarnings("javadoc")
class JkMavenMetadataTest {

    @Test
   void testupdateSnapshot() throws UnsupportedEncodingException {
        final JkMavenMetadata mavenMetadata = JkMavenMetadata.of(JkCoordinate.of("dev.jeka:core:0.1-SNAPSHOT"), "11111111.222222");
        mavenMetadata.updateSnapshot("20151023145532");
        mavenMetadata.addSnapshotVersion("jar", "source");
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        mavenMetadata.output(outputStream);
        final String string = outputStream.toString("UTF-8");
        final ByteArrayInputStream inputStream = new ByteArrayInputStream(string.getBytes());
        final JkMavenMetadata readData = JkMavenMetadata.of(inputStream);
        outputStream = new ByteArrayOutputStream();
        readData.output(outputStream);
        final String string2 = outputStream.toString("UTF-8");
        System.out.println(string2);
        assertEquals(string, string2);

    }

    @Test
    void snapshotVersion_writtenWithMavenExtensionElement() {
        JkMavenMetadata metadata = JkMavenMetadata.of(JkCoordinate.of("dev.jeka:core:0.1-SNAPSHOT"),
                "20151023.145532");
        metadata.updateSnapshot("20151023.145532");
        metadata.addSnapshotVersion("jar", "sources");

        String xml = output(metadata);

        assertTrue(xml.contains("<extension>jar</extension>"), xml);
        assertFalse(xml.contains("getExtension"), xml);
    }

    @Test
    void snapshotVersion_legacyGetExtensionElement_isRead() {
        String legacy = "<metadata modelVersion=\"1.1.0\"><groupId>dev.jeka</groupId><artifactId>core</artifactId>"
                + "<version>0.1-SNAPSHOT</version><versioning><snapshot><timestamp>20151023.145532</timestamp>"
                + "<buildNumber>1</buildNumber></snapshot><snapshotVersions><snapshotVersion>"
                + "<getExtension>jar</getExtension><updated>20151023145532</updated>"
                + "<value>0.1-20151023.145532-1</value></snapshotVersion></snapshotVersions>"
                + "<lastUpdate>20151023145532</lastUpdate></versioning></metadata>";

        JkMavenMetadata metadata = JkMavenMetadata.of(new ByteArrayInputStream(legacy.getBytes(
                java.nio.charset.StandardCharsets.UTF_8)));

        assertTrue(output(metadata).contains("<extension>jar</extension>"), output(metadata));
    }

    private static String output(JkMavenMetadata metadata) {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        metadata.output(outputStream);
        return outputStream.toString(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void testAddRelease() throws UnsupportedEncodingException {
        final JkMavenMetadata mavenMetadata = JkMavenMetadata.of(JkModuleId.of("dev.jeka", "core"));
        mavenMetadata.addVersion("1.3.2", "20151023145532");
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        mavenMetadata.output(outputStream);
        final String string = outputStream.toString("UTF-8");
        final ByteArrayInputStream inputStream = new ByteArrayInputStream(string.getBytes());
        final JkMavenMetadata readData = JkMavenMetadata.of(inputStream);
        outputStream = new ByteArrayOutputStream();
        readData.output(outputStream);
        final String string2 = outputStream.toString("UTF-8");
        System.out.println(string2);
        assertEquals(string, string2);
    }

    @Test
    void testAddSnapshot() throws UnsupportedEncodingException {
        final JkMavenMetadata mavenMetadata = JkMavenMetadata.of(JkModuleId.of("dev.jeka", "core"));
        mavenMetadata.addVersion("1.3.2-SNAPSHOT", "20151023145532");
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        mavenMetadata.output(outputStream);
        final String string = outputStream.toString("UTF-8");
        final ByteArrayInputStream inputStream = new ByteArrayInputStream(string.getBytes());
        final JkMavenMetadata readData = JkMavenMetadata.of(inputStream);
        outputStream = new ByteArrayOutputStream();
        readData.output(outputStream);
        final String string2 = outputStream.toString("UTF-8");
        System.out.println(string2);
        assertEquals(string, string2);
    }

}
