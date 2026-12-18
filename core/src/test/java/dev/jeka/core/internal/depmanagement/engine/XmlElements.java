/*
 * Copyright 2014-2026  the original author or authors.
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

package dev.jeka.core.internal.depmanagement.engine;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns an XML document into one line per element holding text: its path and its text, in document order.
 * Comments and formatting are left out, so that two documents with the same content compare equal.
 */
final class XmlElements {

    private XmlElements() {
    }

    static String of(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setIgnoringComments(true);
            Document document = factory.newDocumentBuilder()
                    .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            List<String> result = new ArrayList<>();
            collect(document.getDocumentElement(), "", result);
            return String.join("\n", result);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot parse XML:\n" + xml, e);
        }
    }

    private static void collect(Element element, String parentPath, List<String> result) {
        String path = parentPath + "/" + element.getTagName();
        boolean hasChildElement = false;
        StringBuilder text = new StringBuilder();
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element childElement) {
                hasChildElement = true;
                collect(childElement, path, result);
            } else if (child.getNodeType() == Node.TEXT_NODE) {
                text.append(child.getNodeValue());
            }
        }
        if (!hasChildElement) {
            result.add(path + " = " + text.toString().trim());
        }
    }

}
