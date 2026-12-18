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

package dev.jeka.plugins.springboot;

import dev.jeka.core.api.depmanagement.JkCoordinateFileProxy;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.resolution.JkDependencyResolver;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.java.JkClassLoader;
import dev.jeka.core.api.java.JkInternalClassFile;
import dev.jeka.core.api.java.JkManifest;
import dev.jeka.core.api.java.JkUrlClassLoader;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Path;
import java.util.List;

/**
 * Utilities to create Spring Boot executable jars.
 */
public class JkSpringbootJars {

     static final String SPRINGBOOT_APPLICATION_ANNOTATION_NAME =
            "org.springframework.boot.autoconfigure.SpringBootApplication";


    /**
     * Creates a Spring Boot executable jar from class files and libraries. The main class is the one annotated
     * with <code>@SpringBootApplication</code>.
     *
     * @param classTree the class files and resources to include
     * @param libsToInclude the library jars to nest in the jar
     * @param downloadRepo the repositories to fetch the Spring Boot loader from
     * @param targetJar the jar file to create
     * @param originalManifest the manifest to complete with the Spring Boot entries
     */
    public static void createBootJar(JkPathTree classTree, List<Path> libsToInclude, JkRepoSet downloadRepo,
                                     Path targetJar, JkManifest originalManifest) {
        AssertUtils.argument(classTree.exists(), "%s", "class dir not found " + classTree.getRoot());
        String mainClassName = findMainClassName(classTree.getRoot());

        SpringbootPacker.of(libsToInclude, downloadRepo, mainClassName, originalManifest)
                .makeExecJar(classTree, targetJar);
    }

    /**
     * Returns the name of the main class annotated with <code>@SpringBootApplication</code> in the specified
     * class directory. For Kotlin, it is the <code>[class]Kt</code> class hosting the <code>main</code> function of
     * the annotated class.
     *
     * @throws IllegalStateException if no such class is found, or if its main method is not static: Spring Boot's
     * launcher can't invoke the instance main methods that Java 25 allows.
     */
    public static String findMainClassName(Path classDir) {
        JkClassLoader classLoader = JkUrlClassLoader.of(classDir, ClassLoader.getSystemClassLoader().getParent())
                .toJkClassLoader();
        List<String> mainClasses = classLoader.findClassesHavingMainMethod();
        List<String> classWithSpringbootAppAnnotation = classLoader.findClassesMatchingAnnotations(
                annotationNames -> annotationNames.contains(SPRINGBOOT_APPLICATION_ANNOTATION_NAME));
        for (String name : mainClasses) {
            if (classWithSpringbootAppAnnotation.contains(name)) {
                return checkStaticMain(classDir, name);
            }
        }

        // Kotlin adds a special [mainClass]Kt class to host main method
        for (String name : mainClasses) {
            if (name.endsWith("Kt")) {
                String originalName = StringUtils.substringBeforeLast(name, "Kt");
                if (classWithSpringbootAppAnnotation.contains(originalName)) {
                    return name;
                }
            }
        }
        throw new IllegalStateException("No class annotated with @SpringBootApplication found.");
    }

    // Spring Boot's launcher invokes 'main(String[])' statically: an instance one (Java 25) fails at startup
    private static String checkStaticMain(Path classDir, String className) {
        Path classFile = classDir.resolve(className.replace('.', '/') + ".class");
        JkInternalClassFile classInfo = JkInternalClassFile.read(PathUtils.readAllBytes(classFile));
        boolean staticMain = classInfo != null && classInfo.getMethods().stream()
                .anyMatch(method -> "main".equals(method.getName())
                        && "([Ljava/lang/String;)V".equals(method.getDescriptor())
                        && (method.getAccessFlags() & JkInternalClassFile.ACC_STATIC) != 0);
        if (!staticMain) {
            throw new IllegalStateException(String.format("The main method of %s is not 'static void main(String[])': "
                    + "Spring Boot's launcher can't invoke it. Declare it as 'static void main(String[] args)'.",
                    className));
        }
        return className;
    }

}
