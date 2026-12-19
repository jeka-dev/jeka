/*
 * Copyright 2014-2025  the original author or authors.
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

package dev.jeka.core.internal.tooling.intellij;

import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.internal.marshalling.xml.DomElement;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Reads information from an existing IntelliJ module (.iml) file.
 */
public class IntellijImlReader {

    /**
     * The JDK name returned for a module using the JDK of the project.
     */
    public static final String INHERITED_JDK = "<inherited>";

    private final DomDocument doc;

    private IntellijImlReader(DomDocument doc) {
        this.doc = doc;
    }

    /**
     * Returns the name of the JDK declared in the specified .iml file, {@link #INHERITED_JDK} if the module uses the
     * project JDK, or <code>null</code> if the file does not exist, cannot be parsed, or declares no JDK.
     */
    public static String getJdkName(Path imlFile) {
        IntellijImlReader imlReader = IntellijImlReader.of(imlFile);
        if (imlReader == null) {
            return null;
        }
        return imlReader.specificJdkName();

    }

    /**
     * Creates a reader for the specified .iml file, or returns <code>null</code> if the file does not exist or
     * cannot be parsed.
     */
    public static IntellijImlReader of(Path imlFile) {
        if (!Files.exists(imlFile)) {
            return null;
        }
        try {
            return new IntellijImlReader(DomDocument.parse(imlFile));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Returns the JDK name of this module: {@link #INHERITED_JDK} if the module uses the project JDK,
     * the declared Java SDK otherwise, or <code>null</code> if none is declared.
     */
    public String specificJdkName() {
        List<DomElement> els =doc.root().xPath("/module/component/orderEntry[@type='inheritedJdk']");
        if (!els.isEmpty()) {
            return INHERITED_JDK;
        }

        els =doc.root().xPath("/module/component/orderEntry[@type='jdk' and @jdkType='JavaSDK']");
        if (els.isEmpty()) {
            return null;
        }
        DomElement el = els.get(0);
        String jdkName = el.attr("jdkName");
        return jdkName;
    }
}
