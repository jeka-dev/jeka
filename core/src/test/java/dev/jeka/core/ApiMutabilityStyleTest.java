/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.jeka.core;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import dev.jeka.core.tool.Main;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

// A public class of the API is either mutable (set…/add… returning itself) or immutable (with…/and…/minus… returning
// a new instance), never both: see the package documentation of dev.jeka.core.api.
class ApiMutabilityStyleTest {

    @Test
    void noApiClassMixesMutableAndImmutableStyles() throws Exception {
        Path mainClasses = Paths.get(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        JavaClasses classes = new ClassFileImporter().importPath(mainClasses);
        assertFalse(classes.isEmpty(), "No JeKa class found in " + mainClasses);
        List<String> mixed = new ArrayList<>();
        for (JavaClass javaClass : classes) {
            if (javaClass.getPackageName().startsWith("dev.jeka.core.api")
                    && javaClass.getModifiers().contains(JavaModifier.PUBLIC)
                    && javaClass.getSimpleName().startsWith("Jk")) {
                List<String> mutators = selfReturning(javaClass, "set", "add");
                List<String> withers = selfReturning(javaClass, "with", "and", "minus");
                if (!mutators.isEmpty() && !withers.isEmpty()) {
                    mixed.add(javaClass.getName() + " " + mutators + " " + withers);
                }
            }
        }
        assertEquals(List.of(), mixed, "Classes with both set…/add… and with…/and…/minus… returning themselves");

        // The test sees both styles: it would not detect anything otherwise
        assertFalse(selfReturning(classes.get("dev.jeka.core.api.depmanagement.JkRepo"), "set", "add").isEmpty());
        assertFalse(selfReturning(classes.get("dev.jeka.core.api.depmanagement.JkCoordinate"), "with", "and")
                .isEmpty());
    }

    private static List<String> selfReturning(JavaClass javaClass, String... prefixes) {
        List<String> result = new ArrayList<>();
        for (JavaMethod method : javaClass.getMethods()) {
            if (!method.getModifiers().contains(JavaModifier.PUBLIC)
                    || method.getModifiers().contains(JavaModifier.STATIC)
                    || method.getModifiers().contains(JavaModifier.SYNTHETIC)
                    || method.getModifiers().contains(JavaModifier.BRIDGE)
                    || !method.getRawReturnType().equals(javaClass)) {
                continue;
            }
            for (String prefix : prefixes) {
                String name = method.getName();
                if (name.startsWith(prefix) && name.length() > prefix.length()
                        && Character.isUpperCase(name.charAt(prefix.length()))) {
                    result.add(name);
                }
            }
        }
        return result;
    }
}
