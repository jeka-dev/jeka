/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.api.depmanagement.publication;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.artifact.JkArtifactId;
import dev.jeka.core.api.depmanagement.publication.JkMavenMetadata.Versioning.JkSnapshot;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.utils.JkUtilsThrowable;
import dev.jeka.core.api.utils.JkUtilsXml;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedList;
import java.util.List;

/**
 * Object representation of the <i>maven-metadata.xml</i> files found in Maven
 * repositories. At module level, they list the published versions; at version level, they describe the
 * timestamped snapshots published for a snapshot version.
 * 
 * @author Jerome Angibaud
 */
public final class JkMavenMetadata {

    private static final String SNAPSHOT_VERSIONS = "snapshotVersions";
    private static final String VERSION = "version";
    private static final String VERSIONS = "versions";

    /**
     * Creates the metadata of a snapshot version, with a first snapshot having the specified timestamp and build
     * number 0.
     */
    public static JkMavenMetadata of(JkCoordinate coordinate, String timestamp) {
        final JkMavenMetadata metadata = new JkMavenMetadata();
        metadata.groupId = coordinate.getModuleId().getGroup();
        metadata.artifactId = coordinate.getModuleId().getName();
        metadata.modelVersion = "1.1.0";
        metadata.version = coordinate.getVersion().getValue();
        metadata.versioning = new Versioning();
        metadata.versioning.snapshot = new JkSnapshot(timestamp, 0);
        return metadata;
    }

    /**
     * Creates empty module-level metadata for the specified module.
     */
    public static JkMavenMetadata of(JkModuleId jkModuleId) {
        final JkMavenMetadata metadata = new JkMavenMetadata();
        metadata.groupId = jkModuleId.getGroup();
        metadata.artifactId = jkModuleId.getName();
        metadata.modelVersion = "1.1.0";
        return metadata;
    }

    /**
     * Parses metadata from the specified XML stream.
     */
    public static JkMavenMetadata of(InputStream inputStream) {
        try {
            final DocumentBuilder dBuilder = JkUtilsXml.secureDocumentBuilder();
            Document doc;
            doc = dBuilder.parse(inputStream);
            doc.getDocumentElement().normalize();
            final Element metadata = (org.w3c.dom.Element) doc.getElementsByTagName("metadata")
                    .item(0);
            final String modelVersion = metadata.getAttribute("modelVersion");
            final JkMavenMetadata result = new JkMavenMetadata();
            result.modelVersion = modelVersion;
            result.groupId = subValue(metadata, "groupId");
            result.artifactId = subValue(metadata, "artifactId");
            result.version = subValue(metadata, VERSION);
            final Element versioningEl = (Element) metadata.getElementsByTagName("versioning")
                    .item(0);
            result.versioning = new Versioning(versioningEl);
            return result;
        } catch (final Exception e) {
            throw new RuntimeException(e);
        }
    }

    private String modelVersion;

    private String groupId;

    private String artifactId;

    private String version;

    private Versioning versioning = new Versioning();

    private JkMavenMetadata() {

    }

    /**
     * Starts a new snapshot with the specified timestamp and the next build number, clearing the snapshot versions.
     */
    public void updateSnapshot(String timestamp) {
        if (versioning == null) {
            this.versioning = new Versioning();
        }
        final int buildNumber = this.versioning.currentBuildNumber() + 1;
        this.versioning.snapshot = new JkSnapshot(timestamp, buildNumber);
        this.versioning.lastUpdate = timestamp.replace(".", "");
        this.versioning.snapshotVersions.clear();
    }

    /**
     * Returns the current snapshot, or <code>null</code> if none.
     */
    public JkSnapshot currentSnapshot() {
        return this.versioning.snapshot;
    }

    void setFirstCurrentSnapshot(String timestamp) {
        this.versioning.snapshot = new Versioning.JkSnapshot(timestamp, 1);
    }

    /**
     * Adds a snapshot version entry for an artifact of the current snapshot.
     *
     * @param classifier The artifact classifier; the empty string stands for the main artifact.
     */
    public void addSnapshotVersion(String extension, String classifier) {
        final Versioning.SnapshotVersion snapshotVersion = new Versioning.SnapshotVersion();
        snapshotVersion.classifier = JkArtifactId.MAIN_ARTIFACT_CLASSIFIER.equals(classifier) ? null : classifier;
        snapshotVersion.extension = extension;
        snapshotVersion.updated = this.versioning.lastUpdate;
        final String releaseVersion = this.version.replace("-SNAPSHOT", "");
        final JkSnapshot snapshot = this.versioning.snapshot;
        snapshotVersion.value = releaseVersion + "-" + snapshot.timestamp + "-" + snapshot.buildNumber;
        this.versioning.snapshotVersions.add(snapshotVersion);
    }

    /**
     * Returns the build number of the current snapshot, or 0 if none.
     */
    public int currentBuildNumber() {
        return this.versioning.currentBuildNumber();
    }

    /**
     * Adds the specified version, if absent, to the module-level versions, and sets it as <i>latest</i> (and as
     * <i>release</i> if it is not a snapshot). The last update is set to the specified timestamp.
     *
     * @see <a href="https://support.sonatype.com/entries/23778606-Why-are-the-latest-and-release-tags-in-maven-metadata-xml-not-being-updated-after-deploying-artifact">Sonatype support</a>
     */
    public void addVersion(String version, String timestamp) {
        if (!versioning.versions.contains(version)) {
            this.versioning.versions.add(version);
            this.versioning.versions.sort(Comparator.comparing(JkVersion::of));

            versioning.latest = version; // 'latest' field is intended only for
            // maven-plugins
            if (!version.endsWith("-SNAPSHOT")) {
                this.versioning.release = version;
            }
        }
        this.versioning.lastUpdate = timestamp;
    }

    /**
     * Writes this metadata as XML to the specified stream.
     */
    public void output(OutputStream outputStream) {
        try {
            final XMLStreamWriter writer = XMLOutputFactory.newInstance().createXMLStreamWriter(
                    outputStream, "UTF-8");
            write(writer);
        } catch (final Exception e) {
            throw JkUtilsThrowable.unchecked(e);
        }
    }

    private void write(XMLStreamWriter writer) throws XMLStreamException {
        writer.writeStartElement("metadata");
        writer.writeAttribute("modelVersion", modelVersion);
        ln(writer);
        indent(writer, 2);
        writeElement(writer, "groupId", groupId);
        ln(writer);
        indent(writer, 2);
        writeElement(writer, "artifactId", artifactId);
        ln(writer);
        indent(writer, 2);
        if (version != null) {
            writeElement(writer, VERSION, version);
            ln(writer);
            indent(writer, 2);
        }
        this.versioning.write(writer);
        ln(writer);
        writer.writeEndElement();
    }

    /**
     * The <i>versioning</i> element of the metadata.
     */
    public static class Versioning {

        private Versioning() {
        }

        private Versioning(Element element) {
            final NodeList snapNodeList = element.getElementsByTagName("snapshot");
            if (snapNodeList.getLength() > 0) {
                this.snapshot = new JkSnapshot((Element) snapNodeList.item(0));
            }
            this.snapshotVersions = new LinkedList<>();

            final NodeList versionsNodeList = element.getElementsByTagName(VERSIONS);
            if (versionsNodeList.getLength() > 0) {
                final Element versionsEl = (Element) element.getElementsByTagName(VERSIONS).item(0);
                final NodeList nodeList = versionsEl.getElementsByTagName(VERSION);
                for (int i = 0; i < nodeList.getLength(); i++) {
                    final Element versionEl = (Element) nodeList.item(i);
                    this.versions.add(versionEl.getTextContent());
                }
            }

            final NodeList snapshotVersionsNodeList = element
                    .getElementsByTagName(SNAPSHOT_VERSIONS);
            if (snapshotVersionsNodeList.getLength() > 0) {
                final Element snapshotVersionsEl = (Element) element.getElementsByTagName(
                        SNAPSHOT_VERSIONS).item(0);
                final NodeList nodeList = snapshotVersionsEl.getElementsByTagName("snapshotVersion");
                for (int i = 0; i < nodeList.getLength(); i++) {
                    final Element snapshotVersionEl = (Element) nodeList.item(i);
                    this.snapshotVersions.add(new SnapshotVersion(snapshotVersionEl));
                }
            }
            this.latest = subValue(element, "latest");
            this.release = subValue(element, "release");
            this.lastUpdate = subValue(element, "lastUpdate");
        }

        private JkSnapshot snapshot;

        private String latest;

        private String release;

        private List<SnapshotVersion> snapshotVersions = new LinkedList<>();

        private String lastUpdate;

        private final List<String> versions = new LinkedList<>();

        private int currentBuildNumber() {
            if (snapshot == null) {
                return 0;
            }
            return snapshot.buildNumber;
        }

        private void write(XMLStreamWriter writer) throws XMLStreamException {
            writer.writeStartElement("versioning");
            if (latest != null) {
                ln(writer);
                indent(writer, 4);
                writeElement(writer, "latest", latest);
            }
            if (snapshot != null) {
                ln(writer);
                indent(writer, 4);
                snapshot.write(writer);
            }
            if (release != null) {
                ln(writer);
                indent(writer, 4);
                writeElement(writer, "release", release);
            }
            ln(writer);
            indent(writer, 4);
            if (!versions.isEmpty()) {
                writer.writeStartElement(VERSIONS);
                for (final String version : this.versions) {
                    ln(writer);
                    indent(writer, 6);
                    writeElement(writer, VERSION, version);
                }
                ln(writer);
                indent(writer, 4);
                writer.writeEndElement();

            }
            if (!snapshotVersions.isEmpty()) {
                writer.writeStartElement(SNAPSHOT_VERSIONS);
                for (final SnapshotVersion snapshotVersion : this.snapshotVersions) {
                    ln(writer);
                    indent(writer, 6);
                    snapshotVersion.write(writer);
                }
                ln(writer);
                indent(writer, 4);
                writer.writeEndElement();
            }
            ln(writer);
            indent(writer, 4);
            writeElement(writer, "lastUpdate", lastUpdate);
            ln(writer);
            indent(writer, 2);
            writer.writeEndElement();
        }

        /**
         * A snapshot: its timestamp and build number.
         */
        public static class JkSnapshot {
            /** The snapshot timestamp, as <i>yyyyMMdd.HHmmss</i>. */
            public final String timestamp;
            /** The snapshot build number. */
            public final int buildNumber;

            JkSnapshot(String timestamp, int buildNumber) {
                this.buildNumber = buildNumber;
                this.timestamp = timestamp;
            }

            JkSnapshot(Element element) {
                this.buildNumber = Integer.parseInt(subValue(element, "buildNumber"));
                this.timestamp = subValue(element, "timestamp");
            }

            void write(XMLStreamWriter writer) throws XMLStreamException {
                writer.writeStartElement("snapshot");
                ln(writer);
                indent(writer, 6);
                writeElement(writer, "timestamp", timestamp);
                ln(writer);
                indent(writer, 6);
                writeElement(writer, "buildNumber", Integer.toString(buildNumber));
                ln(writer);
                indent(writer, 4);
                writer.writeEndElement();
            }

        }

        private static class SnapshotVersion {
            String classifier;
            String extension;
            String value;
            String updated;

            private SnapshotVersion() {

            }

            SnapshotVersion(Element element) {
                this.classifier = subValue(element, "classifier");
                String extensionValue = subValue(element, "extension");

                // JeKa wrote 'getExtension' from 2025-03 to 2026-11: still read it from repositories
                this.extension = extensionValue != null ? extensionValue : subValue(element, "getExtension");
                this.updated = subValue(element, "updated");
                this.value = subValue(element, "value");
            }

            void write(XMLStreamWriter writer) throws XMLStreamException {
                writer.writeStartElement("snapshotVersion");
                if (classifier != null) {
                    ln(writer);
                    indent(writer, 8);
                    writeElement(writer, "classifier", classifier);
                }
                ln(writer);
                indent(writer, 8);
                writeElement(writer, "extension", extension);
                ln(writer);
                indent(writer, 8);
                writeElement(writer, "updated", updated);
                ln(writer);
                indent(writer, 8);
                writeElement(writer, "value", value);
                ln(writer);
                indent(writer, 6);
                writer.writeEndElement();
            }

        }

    }

    private static String subValue(Element el, String subTag) {
        final NodeList nodeList = el.getChildNodes();
        for (int i = 0; i < nodeList.getLength(); i++) {
            final Node node = nodeList.item(i);
            if (node instanceof Element) {
                final Element element = (Element) node;
                if (element.getNodeName().equals(subTag)) {
                    return element.getTextContent();
                }
            }
        }
        return null;
    }

    private static void writeElement(XMLStreamWriter writer, String name, String value)
            throws XMLStreamException {
        writer.writeStartElement(name);
        writer.writeCharacters(value);
        writer.writeEndElement();
    }

    private static void ln(XMLStreamWriter writer) throws XMLStreamException {
        writer.writeCharacters("\n");
    }

    private static void indent(XMLStreamWriter writer, int deep) throws XMLStreamException {
        writer.writeCharacters(JkUtilsString.repeat(" ", deep));
    }

    /**
     * Returns the last update timestamp.
     */
    public String lastUpdateTimestamp() {
        return this.versioning.lastUpdate;
    }

}
