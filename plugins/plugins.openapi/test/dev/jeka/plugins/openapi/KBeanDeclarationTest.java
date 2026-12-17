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

package dev.jeka.plugins.openapi;

import dev.jeka.core.tool.KBean;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * From JeKa 0.11.77, a KBean in a jar is found only if the jar lists it in 'META-INF/jeka-kbeans'.
 */
class KBeanDeclarationTest {

    private static final String KBEAN_CLASS = "dev.jeka.plugins.openapi.OpenapiKBean";

    @Test
    void jekaKbeans_declaresThePluginKBean() throws Exception {
        List<String> declared = declaredKBeans();

        assertTrue(declared.contains(KBEAN_CLASS), "META-INF/jeka-kbeans doesn't declare " + KBEAN_CLASS
                + ". Declared: " + declared);
        for (String className : declared) {
            if (className.startsWith("dev.jeka.plugins.openapi.")) {
                Class<?> clazz = Class.forName(className);
                assertTrue(KBean.class.isAssignableFrom(clazz), className + " is not a KBean");
            }
        }
    }

    private static List<String> declaredKBeans() throws Exception {
        List<String> result = new ArrayList<>();
        ClassLoader classLoader = KBeanDeclarationTest.class.getClassLoader();
        for (URL url : Collections.list(classLoader.getResources("META-INF/jeka-kbeans"))) {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(url.openStream(), StandardCharsets.UTF_8))) {
                reader.lines().map(String::trim).filter(line -> !line.isEmpty() && !line.startsWith("#"))
                        .forEach(result::add);
            }
        }
        return result;
    }

}
