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

package dev.jeka.core.api.marshalling.xml;

import dev.jeka.core.internal.utils.XmlUtils;
import org.w3c.dom.DOMConfiguration;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.bootstrap.DOMImplementationRegistry;
import org.w3c.dom.ls.DOMImplementationLS;
import org.w3c.dom.ls.LSOutput;
import org.w3c.dom.ls.LSSerializer;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.function.Consumer;

/**
 * Wrapper around a w3c {@link Document}, offering a parent-chaining fluent interface.<p>
 * Borrowed from <a href="https://github.com/djeang/vincer-dom">VincerDom</a>.
 *
 * @author Jerome Angibaud
 */
public final class JkDomDocument {

    private final Document w3cDocument;

    private JkDomDocument(Document w3cDocument) {
        this.w3cDocument = w3cDocument;
    }

    /**
     * Creates a {@link JkDomDocument} wrapping the specified w3c document.
     */
    public static JkDomDocument of(Document w3cDocument) {
        return new JkDomDocument(w3cDocument);
    }

    /**
     * Creates a document with a root element of the specified name.
     */
    public static JkDomDocument of(String rootName) {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        final DocumentBuilder builder;
        try {
            builder = dbf.newDocumentBuilder();
        } catch (ParserConfigurationException e) {
            throw new RuntimeException(e);
        }
        Document doc = builder.newDocument();
        Element element = doc.createElement(rootName);
        doc.appendChild(element);
        return new JkDomDocument(doc);
    }

    /**
     * Creates a {@link JkDomDocument} by parsing the content of the specified input stream with the specified
     * document builder.
     */
    public static JkDomDocument parse(InputStream inputStream, DocumentBuilder documentBuilder) {
        Document doc;
        try {
            doc = documentBuilder.parse(inputStream);
        } catch (SAXException e) {
            throw new RuntimeException(e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new JkDomDocument(doc);
    }


    /**
     * Same as {@link #parse(InputStream, DocumentBuilder)} but using a secure default {@link DocumentBuilder}
     * (external entities disabled).
     */
    public static JkDomDocument parse(InputStream inputStream) {
        return parse(inputStream, XmlUtils.secureDocumentBuilder());
    }

    /**
     * Creates a {@link JkDomDocument} by parsing the specified XML string.
     */
    public static JkDomDocument parse(String xml) {
        return parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Creates a {@link JkDomDocument} from the specified xml file.
     */
    public static JkDomDocument parse(Path file) {
        try (InputStream is = Files.newInputStream(file)) {
            return parse(is);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns the underlying w3c {@link Document}.
     */
    public Document getW3cDocument() {
        return w3cDocument;
    }

    /**
     * Returns the root element of this document.
     */
    public JkDomElement root() {
        Element root = w3cDocument.getDocumentElement();
        return JkDomElement.of(null, root);
    }

    /**
     * Writes this document as pretty-printed XML, with an XML declaration, to the specified stream.
     */
    public void print(OutputStream out) {
        print(out, dom -> {});
    }

    /**
     * Saves this document as XML to the specified file, replacing its content.
     */
    public void save(Path file) {
        try (OutputStream os = Files.newOutputStream(file,
                StandardOpenOption.WRITE,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING)) {

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            print(baos);
            // remove the trailing br
            String xml = new String(baos.toByteArray(), StandardCharsets.UTF_8).trim();
            os.write(xml.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Same as {@link #print(OutputStream)}, but lets the caller modify the configuration of the serializer
     * through the specified consumer.
     */
    public void print(OutputStream out, Consumer<DOMConfiguration> domConfigurationConfigurer) {
        final DOMImplementationRegistry registry;
        try {
            registry = DOMImplementationRegistry.newInstance();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        final DOMImplementationLS impl = (DOMImplementationLS) registry.getDOMImplementation("LS");
        final LSSerializer writer = impl.createLSSerializer();
        LSOutput lsOutput = impl.createLSOutput();
        lsOutput.setByteStream(out);

        writer.getDomConfig().setParameter("format-pretty-print", Boolean.TRUE);
        writer.getDomConfig().setParameter("xml-declaration", true);
        domConfigurationConfigurer.accept(writer.getDomConfig());
        writer.write(w3cDocument, lsOutput);
    }

    /**
     * Returns this document as a pretty-printed XML string.
     */
    public String toXml() {
        ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
        print(outputStream);
        return new String(outputStream.toByteArray(), StandardCharsets.UTF_8);
    }

}
