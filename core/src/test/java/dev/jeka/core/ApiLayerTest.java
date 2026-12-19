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

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import dev.jeka.core.tool.Main;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertFalse;

// The public API is usable without the KBean engine: no class of dev.jeka.core.api depends on dev.jeka.core.tool.
class ApiLayerTest {

    @Test
    void api_doesNotDependOnTool() throws Exception {
        Path mainClasses = Paths.get(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        JavaClasses classes = new ClassFileImporter().importPath(mainClasses);
        assertFalse(classes.isEmpty(), "No JeKa class found in " + mainClasses);
        ArchRule rule = noClasses().that().resideInAPackage("dev.jeka.core.api..")
                .should().dependOnClassesThat().resideInAPackage("dev.jeka.core.tool..");
        rule.check(classes);
    }
}
