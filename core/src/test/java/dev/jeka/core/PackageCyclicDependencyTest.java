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


package dev.jeka.core;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import com.tngtech.archunit.library.dependencies.SliceRule;
import dev.jeka.core.tool.Main;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/*
 * Fails if a cyclic dependency is added between the packages of jeka-core.
 */
class PackageCyclicDependencyTest {

    private static final String ROOT = "dev.jeka.core.";

    // Any cycle involving 'engine' is accepted, so this package is left out of the analysis. E.g. 'resolution' creates
    // the native resolver of 'engine', which implements the interfaces and returns the results of 'resolution'.
    private static final String ACCEPTED_CYCLE_PACKAGE = ROOT + "api.depmanagement.engine";

    // Dependencies, from a class to a package, that close the cycles existing when this test was written: see
    // KNOWN_BUGS.md. Remove the entries of the dependencies you break. Don't add any: change the code instead.
    private static final Set<String> KNOWN_CYCLIC_DEPENDENCIES = Set.of(

            // 'api.utils' should not depend on other packages
            "api.utils.JkUtilsJdk -> api.file",
            "api.utils.JkUtilsJdk -> api.http",
            "api.utils.JkUtilsJdk -> api.system",
            "api.utils.JkUtilsNet -> api.system",
            "api.utils.JkUtilsPath -> api.system",
            "api.utils.JkUtilsReflect -> api.java",
            "api.utils.JkUtilsSystem -> api.file",
            "api.utils.JkUtilsSystem -> api.java",
            "api.utils.JkUtilsZip -> api.file",
            "api.utils.JkUtilsZip -> api.system",

            // Between other 'api' packages
            "api.depmanagement.JkComputedDependency -> api.java",
            "api.depmanagement.JkCoordinateFileProxy -> api.depmanagement.resolution",
            "api.depmanagement.JkRepoSet -> api.depmanagement.resolution",
            "api.depmanagement.JkVersionProvider -> api.tooling.maven",
            "api.system.JkAnsiConsole -> api.depmanagement",
            "api.system.JkAnsiConsole -> api.java",
            "api.tooling.git.JkVersionFromGit -> api.project",

            // 'api' should not depend on 'tool'
            "api.project.JkProject -> tool",
            "api.project.JkProjectPackaging -> tool",
            "api.testing.JkApplicationTester -> tool",
            "api.testing.JkTestResult -> tool",
            "api.tooling.git.JkGit -> tool",

            // 'tool' should not depend on the KBeans it runs
            "tool.JkBeanDescription -> tool.builtins.app",
            "tool.JkBeanDescription -> tool.builtins.base",
            "tool.JkBeanDescription -> tool.builtins.project",
            "tool.JkBeanDescription -> tool.builtins.setup",
            "tool.JkBeanDescription -> tool.builtins.tooling.docker",
            "tool.JkBeanDescription -> tool.builtins.tooling.git",
            "tool.JkBeanDescription -> tool.builtins.tooling.ide",
            "tool.JkBeanDescription -> tool.builtins.tooling.maven",
            "tool.JkBeanDescription -> tool.builtins.tooling.nativ",
            "tool.JkRunbase -> tool.builtins.base",
            "tool.JkRunbase -> tool.builtins.project"
    );

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() throws URISyntaxException {
        Path mainClasses = Paths.get(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        classes = new ClassFileImporter().importPath(mainClasses);

        // This test once analyzed the wrong classes, and passed without checking anything
        assertFalse(classes.that(inPackage(ROOT + "api.utils")).isEmpty(), "No JeKa class found in " + mainClasses);
    }

    @Test
    void packages_haveNoNewCycle() {
        noCycleIgnoring(KNOWN_CYCLIC_DEPENDENCIES).check(classes);
    }

    @Test
    void knownCyclicDependencies_stillExist() {
        Set<String> existing = classes.stream()
                .flatMap(javaClass -> javaClass.getDirectDependenciesFromSelf().stream())
                .map(PackageCyclicDependencyTest::describe)
                .collect(Collectors.toSet());
        Set<String> removed = new TreeSet<>(KNOWN_CYCLIC_DEPENDENCIES);
        removed.removeAll(existing);
        assertEquals(Set.of(), removed, "Dependencies that no longer exist: remove them from KNOWN_CYCLIC_DEPENDENCIES");
    }

    private static ArchRule noCycleIgnoring(Set<String> dependencies) {
        SliceRule rule = slices().assignedFrom(new PackageSlices()).should().beFreeOfCycles();
        for (String dependency : dependencies) {
            String[] originAndTarget = dependency.split(" -> ");
            rule = rule.ignoreDependency(inTopLevelClass(ROOT + originAndTarget[0]), inPackage(ROOT + originAndTarget[1]));
        }
        return rule;
    }

    private static String describe(Dependency dependency) {
        return topLevelClassName(dependency.getOriginClass()).replace(ROOT, "") + " -> "
                + dependency.getTargetClass().getPackageName().replace(ROOT, "");
    }

    // Nested, anonymous and local classes count as their top level class
    private static String topLevelClassName(JavaClass javaClass) {
        String name = javaClass.getName();
        int nested = name.indexOf('$');
        return nested < 0 ? name : name.substring(0, nested);
    }

    private static DescribedPredicate<JavaClass> inTopLevelClass(String className) {
        return DescribedPredicate.describe(className, javaClass -> topLevelClassName(javaClass).equals(className));
    }

    private static DescribedPredicate<JavaClass> inPackage(String packageName) {
        return DescribedPredicate.describe(packageName, javaClass -> javaClass.getPackageName().equals(packageName));
    }

    // One slice per package
    private static class PackageSlices implements SliceAssignment {

        @Override
        public SliceIdentifier getIdentifierOf(JavaClass javaClass) {
            String packageName = javaClass.getPackageName();
            return packageName.startsWith(ROOT) && !packageName.equals(ACCEPTED_CYCLE_PACKAGE)
                    ? SliceIdentifier.of(packageName)
                    : SliceIdentifier.ignore();
        }

        @Override
        public String getDescription() {
            return "packages of jeka-core, except " + ACCEPTED_CYCLE_PACKAGE;
        }
    }

}
