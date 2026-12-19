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

package dev.jeka.core.internal.testing.embedded.junitplatform;

import org.junit.platform.engine.FilterResult;
import org.junit.platform.engine.TestDescriptor;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.launcher.PostDiscoveryFilter;

import java.lang.annotation.Annotation;
import java.lang.reflect.Modifier;

/**
 * Discovered from the class path roots, the nested classes of a JUnit 4 class run with {@code @RunWith(Enclosed.class)}
 * appear twice under the vintage engine: as test classes of their own, and as children of the enclosing class.
 * This filter removes the first ones, when the enclosing class is discovered too, so that they run once, as with
 * Gradle and Maven. JUnit 4 is accessed by reflection: it may not be on the class path.
 */
class EnclosedNestedClassFilter implements PostDiscoveryFilter {

    private static final String RUN_WITH = "org.junit.runner.RunWith";

    private static final String ENCLOSED = "org.junit.experimental.runners.Enclosed";

    // The launcher applies this filter to the tests only, and prunes the containers left empty: the decision is taken
    // on the top-level unit (child of the engine) holding the test.
    @Override
    public FilterResult apply(TestDescriptor descriptor) {
        TestDescriptor unit = descriptor;
        TestDescriptor parent = unit.getParent().orElse(null);
        while (parent != null && parent.getParent().isPresent()) {
            unit = parent;
            parent = unit.getParent().orElse(null);
        }
        if (parent == null) {  // An engine
            return FilterResult.included(null);
        }
        Class<?> enclosing = enclosingClassRunWithEnclosed(unit.getSource().orElse(null));
        if (enclosing == null) {
            return FilterResult.included(null);
        }
        boolean enclosingDiscovered = parent.getChildren().stream()
                .map(sibling -> sibling.getSource().orElse(null))
                .anyMatch(source -> source instanceof ClassSource
                        && ((ClassSource) source).getClassName().equals(enclosing.getName()));
        return enclosingDiscovered
                ? FilterResult.excluded("Runs within its enclosing class " + enclosing.getName())
                : FilterResult.included(null);
    }

    private static Class<?> enclosingClassRunWithEnclosed(TestSource source) {
        if (!(source instanceof ClassSource)) {
            return null;
        }
        final Class<?> testClass;
        try {
            testClass = ((ClassSource) source).getJavaClass();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
        Class<?> enclosing = testClass.getEnclosingClass();
        if (enclosing == null || !Modifier.isStatic(testClass.getModifiers())) {
            return null;
        }
        for (Annotation annotation : enclosing.getAnnotations()) {
            if (annotation.annotationType().getName().equals(RUN_WITH) && isEnclosedRunner(annotation)) {
                return enclosing;
            }
        }
        return null;
    }

    private static boolean isEnclosedRunner(Annotation runWith) {
        final Object runner;
        try {
            runner = runWith.annotationType().getMethod("value").invoke(runWith);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
        for (Class<?> type = (Class<?>) runner; type != null; type = type.getSuperclass()) {
            if (type.getName().equals(ENCLOSED)) {
                return true;
            }
        }
        return false;
    }

}
