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

package dev.jeka.core.internal.marshalling.xml;

import dev.jeka.core.internal.utils.StringUtils;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpression;
import javax.xml.xpath.XPathExpressionException;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Wrapper around a w3c {@link Element}, offering a parent-chaining fluent interface: the {@link #__} field
 * returns the parent, so that a tree can be written in one expression.<p>
 * The underlying element may not exist. In this case, a proxy is used in its place and write methods throw an
 * exception. The w3c element can be created afterward with the {@link #make()} method.<p>
 * Borrowed from <a href="https://github.com/djeang/vincer-dom">VincerDom</a>.
 *
 * @author Jerome Angibaud
 */
public final class DomElement {

    /**
     * The parent element, or <code>null</code> for a root element.
     */
    public final DomElement __;

    private Element w3cElement;

    private ElementProxy proxyElement;  // only used for non-existing element, so we can create it afterward.

    private DomElement(DomElement parent, Element element) {
        this.__ = parent;
        this.w3cElement = element;
    }

    private DomElement(DomElement __, DomElement parent, String name) {
        this.__ = __;
        this.proxyElement = ElementProxy.of(parent, name);
    }

    /**
     * Creates a {@link DomElement} wrapping the specified element, with no parent.
     */
    public static DomElement of(Element element) {
        return new DomElement(null, element);
    }

    /**
     * Creates a {@link DomElement} wrapping the specified element, with the specified parent.
     */
    public static DomElement of(DomElement parent, Element element) {
        return new DomElement(parent, element);
    }

    /**
     * Returns the underlying w3c element, or <code>null</code> if it does not exist.
     */
    public Element getW3cElement() {
        return w3cElement;
    }

    /**
     * Sets the specified attribute on the underlying element. Does nothing if the value is <code>null</code>.
     * @throws IllegalStateException if the underlying element does not exist.
     */
    public DomElement attr(String name, String value) {
        if (value == null) {
            return this;
        }
        assertExist();
        w3cElement.setAttribute(name, value);
        return this;
    }

    /**
     * Returns the value of the specified attribute of this element, or an empty string if it has no such
     * attribute.
     */
    public String attr(String name) {
        return w3cElement.getAttribute(name);
    }

    /**
     * Removes the attribute of the specified name from the underlying element.
     * @throws IllegalStateException if the underlying element does not exist.
     */
    public DomElement removeAttr(String name) {
        assertExist();
        w3cElement.removeAttribute(name);
        return this;
    }

    /**
     * Sets the specified text on the underlying element.
     * @throws IllegalStateException if the underlying element does not exist.
     */
    public DomElement text(String text) {
        assertExist();
        w3cElement.setTextContent(text);
        return this;
    }

    /**
     * Returns the text of the underlying element, or <code>null</code> if it does not exist.
     */
    public String text() {
        if (!exist()) {
            return null;
        }
        return w3cElement.getTextContent();
    }

    /**
     * Adds a child element of the specified name to the underlying element, and returns this new child.
     * @throws IllegalStateException if the underlying element does not exist.
     */
    public DomElement add(String name) {
        assertExist();
        Element newElement = w3cElement.getOwnerDocument().createElement(name);
        w3cElement.appendChild(newElement);
        return new DomElement(this, newElement);
    }

    /**
     * Returns the first descendant element of the underlying element having the specified name. <p>
     * If no such element exists, returns a proxy element that can be created afterward with {@link #make()}.
     * If the underlying element itself does not exist, it is created along with the returned element.
     */
    public DomElement get(String name) {
        if (!exist()) {
            return ElementProxy.of(this, name).create();
        }
        NodeList nodeList = w3cElement.getElementsByTagName(name);
        if (nodeList.getLength() > 0) {
            return new DomElement(this, (Element) nodeList.item(0));
        }
        return new DomElement(this, this, name);
    }

    /**
     * Returns an unmodifiable list of the descendant elements, at any depth, having the specified name and
     * matching the specified predicate. Returns an empty list if the underlying element does not exist.
     */
    public List<DomElement> children(String name, Predicate<DomElement> predicate) {
        if (!exist()) {
            return Collections.emptyList();
        }
        List<DomElement> result = new LinkedList<>();
        NodeList nodeList = w3cElement.getElementsByTagName(name);
        for (int i = 0; i < nodeList.getLength(); i++) {
            DomElement el = new DomElement(this, (Element) nodeList.item(i));
            if (predicate.test(el)) {
                result.add(el);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns an unmodifiable list of the descendant elements, at any depth, having the specified name.
     * Returns an empty list if the underlying element does not exist.
     */
    public List<DomElement> children(String name) {
        return children(name, el -> true);
    }

    /**
     * Returns the first descendant element having the specified name and matching the specified predicate, or
     * <code>null</code> if the underlying element does not exist or has no such descendant.<p>
     * The name can be a path such as <code>a/b</code>: the predicate then applies to the first segment only.
     *
     * @throws IllegalArgumentException if the name is a path and its first segment is not found.
     */
    public DomElement child(String name, Predicate<DomElement> predicate) {
        if (name.contains("/")) {
            String first = StringUtils.substringBeforeFirst(name, "/");
            String then = StringUtils.substringAfterFirst(name, "/");
            DomElement firstChildEl = child(first, predicate);
            if (firstChildEl == null) {
                throw new IllegalArgumentException("Cannot find node " + first);
            }
            return firstChildEl.child(then);
        }
        if (!exist()) {
            return null;
        }
        NodeList nodeList = w3cElement.getElementsByTagName(name);
        for (int i = 0; i < nodeList.getLength(); i++) {
            DomElement el = new DomElement(this, (Element) nodeList.item(i));
            if (predicate.test(el)) {
                return  el;
            }
        }
        return null;
    }

    /**
     * Returns the first descendant element having the specified name, or <code>null</code> if the underlying
     * element does not exist or has no such descendant. The name can be a path such as <code>a/b</code>.
     */
    public DomElement child(String name) {
        return child(name, jkDomElement -> true);
    }

    /**
     * Returns an unmodifiable list of elements matching the specified xPath expression.
     */
    public List<DomElement> xPath(XPathExpression xPathExpression) {
        List<DomElement> result = new LinkedList<>();
        final NodeList nodeList;
        try {
            nodeList = (NodeList) xPathExpression.evaluate(w3cElement, XPathConstants.NODESET);
        } catch (XPathExpressionException e) {
            throw new IllegalStateException("Error when evaluating xPath expression " + xPathExpression, e);
        }
        for (int i = 0; i < nodeList.getLength(); i++) {
            DomElement el = new DomElement(this, (Element) nodeList.item(i));
            result.add(el);
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns an unmodifiable list of elements matching the specified xPath expression.
     */
    public List<DomElement> xPath(String xPathExpression) {
        XPathExpression compiledExpression = DomXPath.compile(xPathExpression);
        return xPath(compiledExpression);
    }



    /**
     * Adds a sibling element of the specified name just before this one, and returns this new sibling.
     */
    public DomElement addSibling(String name) {
        assertExist();
        Element newElement = w3cElement.getOwnerDocument().createElement(name);
        w3cElement.getParentNode().insertBefore(newElement, w3cElement);
        return DomElement.of(this.__, newElement);
    }

    /**
     * Removes the underlying element from its parent.
     */
    public DomElement remove() {
        assertExist();
        this.w3cElement.getParentNode().removeChild(w3cElement);
        return this;
    }

    /**
     * Runs the specified consumer with this element as argument.
     */
    public DomElement apply(Consumer<DomElement> consumer) {
        assertExist();
        consumer.accept(this);
        return this;
    }

    /**
     * Runs the specified consumer with this element as argument, if the condition is <code>true</code>.
     */
    public DomElement applyIf(boolean condition, Consumer<DomElement> consumer) {
        if (!condition) {
            return this;
        }
        assertExist();
        consumer.accept(this);
        return this;
    }

    /**
     * Returns the document owning this element.
     */
    public DomDocument getDoc() {
        return DomDocument.of(this.getW3cElement().getOwnerDocument());
    }

    /**
     * Returns <code>true</code> if the underlying element exists.
     */
    public boolean exist() {
        return w3cElement != null;
    }

    /**
     * Creates the underlying element and its non-existing ancestors.
     * Does nothing if the underlying element already exists.
     */
    public DomElement make() {
        if (!exist()) {
            if (proxyElement == null) {
                throw new IllegalStateException("This element wraps no element and can't be created.");
            }
            this.w3cElement = proxyElement.create().w3cElement;
            this.proxyElement = null;
        }
        return this;
    }

    private void assertExist() {
        if (w3cElement == null) {
            throw new IllegalStateException("Element " + this + " does not exist. " +
                    "Please, invoke #make() prior trying to modify it.");
        }
    }

    private String getName() {
        if (exist()) {
            return w3cElement.getNodeName();
        }
        return proxyElement.name;
    }

    @Override
    public String toString() {
        if (!(this.__ instanceof DomElement))  {
            return getName();
        }
        return this.__ + "/" + getName();
    }

    private static class ElementProxy {

        private final DomElement parent;

        private final String name;

        private ElementProxy(DomElement parent, String name) {
            this.name = name;
            this.parent = parent;
        }

        static ElementProxy of(DomElement parent, String name) {
            return new ElementProxy(parent, name);
        }

        DomElement create() {
            parent.make();
            return parent.add(name);
        }

    }


}
