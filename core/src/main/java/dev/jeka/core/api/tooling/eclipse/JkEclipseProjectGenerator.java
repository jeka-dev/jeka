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

package dev.jeka.core.api.tooling.eclipse;

import dev.jeka.core.api.utils.JkUtilsIterable;
import dev.jeka.core.api.utils.JkUtilsPath;
import dev.jeka.core.api.utils.JkUtilsThrowable;
import dev.jeka.core.api.utils.JkUtilsXml;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.stream.FactoryConfigurationError;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * In-memory model of an Eclipse <code>.project</code> file, able to write it.
 */
public final class JkEclipseProjectGenerator {

    private static final String NEW_LINE_2_TABS = "\n\t\t";

    private static JkEclipseProjectGenerator of(Path dotProjectFile) {
        final Document document = getDotProjectAsDom(dotProjectFile);
        return from(document);
    }

    /**
     * Creates a model of a project with the specified name and the Java nature.
     */
    public static JkEclipseProjectGenerator ofJavaNature(String name) {
        return new JkEclipseProjectGenerator(name, JkUtilsIterable.setOf("org.eclipse.jdt.core.javanature"));
    }

    /**
     * Creates a model of a project with the specified name and no nature.
     */
    public static JkEclipseProjectGenerator ofSimpleNature(String name) {
        return new JkEclipseProjectGenerator(name, new HashSet<>());
    }

    static Map<String, Path> findProjectPath(Path parent) {
        final Map<String, Path> map = new HashMap<>();
        for (final Path file : JkUtilsPath.listDirectChildren(parent)) {
            final Path dotProject = file.resolve(".project");
            if (!Files.exists(dotProject)) {
                continue;
            }
            final JkEclipseProjectGenerator project = JkEclipseProjectGenerator.of(dotProject);
            map.put(project.name, file);
        }
        return map;
    }

    final String name;

    final Set<String> natures;

    boolean hasJavaNature() {
        return natures.contains("org.eclipse.jdt.core.javanature");
    }

    /**
     * Writes this model to the specified <code>.project</code> file, replacing its content.
     */
    public void writeTo(Path dotProjectFile) {
        try {
            writeToFile(dotProjectFile);
        } catch (FactoryConfigurationError | XMLStreamException e) {
            throw new RuntimeException(e);
        }
    }

    private void writeToFile(Path dotProjectFile) throws XMLStreamException, FactoryConfigurationError {
        try(OutputStream fos = Files.newOutputStream(dotProjectFile)) {
            final XMLStreamWriter writer = XMLOutputFactory.newInstance().createXMLStreamWriter(fos,
                    "UTF-8");
            writer.writeStartDocument("UTF-8", "1.0");
            writer.writeCharacters("\n");
            writer.writeStartElement("projectDescription");
            writer.writeCharacters("\n\t");
            writer.writeStartElement("name");
            writer.writeCharacters(name);
            writer.writeEndElement();
            writer.writeCharacters("\n\t");
            writer.writeEmptyElement("comment");
            writer.writeCharacters("\n\t");
            writer.writeEmptyElement("projects");
            writer.writeCharacters("\n\t");
            writer.writeStartElement("buildSpec");
            writer.writeCharacters(NEW_LINE_2_TABS);
            writer.writeStartElement("buildCommand");
            writer.writeCharacters("\n\t\t\t");
            writer.writeStartElement("name");
            writer.writeCharacters("org.eclipse.jdt.core.javabuilder");
            writer.writeEndElement();
            writer.writeCharacters("\n\t\t\t");
            writer.writeEmptyElement("arguments");
            writer.writeCharacters(NEW_LINE_2_TABS);
            writer.writeEndElement();
            writer.writeCharacters("\n\t");
            writer.writeEndElement();
            writer.writeCharacters("\n\t");
            writer.writeStartElement("natures");
            for (final String nature : natures) {
                writer.writeCharacters(NEW_LINE_2_TABS);
                writer.writeStartElement("nature");
                writer.writeCharacters(nature);
                writer.writeEndElement();
            }
            writer.writeCharacters("\n\t");
            writer.writeEndElement();
            writer.writeCharacters("\n");
            writer.writeEndElement();

            writer.flush();
            writer.close();
        } catch (IOException e) {
            throw JkUtilsThrowable.unchecked(e);
        }
    }

    private JkEclipseProjectGenerator(String name, Set<String> natures) {
        this.name = name;
        this.natures = Collections.unmodifiableSet(natures);
    }

    private static JkEclipseProjectGenerator from(Document document) {
        final NodeList nodeList = document.getElementsByTagName("name");
        final Node node = nodeList.item(0);
        final String name = node.getTextContent();
        final Set<String> natures = new HashSet<>();
        final NodeList natureNodes = document.getElementsByTagName("nature");
        for (int i = 0; i < natureNodes.getLength(); i++) {
            natures.add(natureNodes.item(i).getTextContent());
        }
        return new JkEclipseProjectGenerator(name, natures);
    }

    private static Document getDotProjectAsDom(Path dotProjectFile) {
        if (!Files.exists(dotProjectFile)) {
            throw new IllegalStateException(dotProjectFile + " file not found.");
        }
        try {
            final DocumentBuilder dBuilder = JkUtilsXml.secureDocumentBuilder();
            Document doc;
            doc = dBuilder.parse(dotProjectFile.toFile());
            doc.getDocumentElement().normalize();
            return doc;
        } catch (final Exception e) {
            throw new RuntimeException("Error while parsing .classpath file : ", e);
        }
    }

}
