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

package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.PathUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;

/**
 * Base class for KBeans. A KBean exposes its public no-arg <code>void</code> methods as commands and its public
 * fields as properties, settable from the command line or from <code>jeka.properties</code>.
 * <p>
 * KBeans are singletons within a runbase. User code must not instantiate them with <code>new</code>, but get
 * them with {@link JkRunbase#load(java.lang.Class)} or {@link #load(Class)}.
 */
public abstract class KBean {

    private static final String JKBEAN_CLASS_SIMPLE_NAME = KBean.class.getSimpleName();

    private static final String CLASS_SUFFIX = KBean.class.getSimpleName();

    static final List<String> ADMIN_KBEAN_NAMES = Arrays.asList("app", "setup");

    private final JkRunbase runbase;

    /**
     * Don't put initialization code in constructors: use {@link #init()} instead.
     * <p>
     * Code in a constructor runs before the fields are injected (from properties, the command line or
     * {@link JkInject}), so it sees default values only.
     */
    protected KBean() {
        this(JkRunbase.CURRENT.get());
    }

    private KBean(JkRunbase runbase) {
        this.runbase = runbase;
    }

    /**
     * Called by the JeKa engine right after the fields have been injected from properties and from the
     * command line.<p>
     * Override it to put initialization and configuration code.
     */
    protected void init() {
    }

    /**
     * Returns the base directory of the runbase holding this KBean. For a single project, it is the working
     * directory. In a multi-module project, it is the base directory of the module.
     */
    public final Path getBaseDir() {
        return runbase.getBaseDir();
    }

    /**
     * Resolves the specified relative path against the base directory.
     */
    public final Path resolve(String relativePath) {
        return getBaseDir().resolve(relativePath);
    }

    /**
     * Returns the name of the base directory folder.
     */
    public final String getBaseDirName() {
        String result = getBaseDir().getFileName().toString();
        return result.isEmpty() ? getBaseDir().toAbsolutePath().getFileName().toString() : result;
    }

    /**
     * Returns the output directory (<code>jeka-output</code>), where final and intermediate artifacts are generated.
     */
    public final Path getOutputDir() {
        return getBaseDir().resolve(JkLocator.OUTPUT_PATH);
    }

    /**
     * Returns the {@link JkRunbase} in which this KBean has been instantiated.
     */
    public final JkRunbase getRunbase() {
        return runbase;
    }

    /**
     * Returns the KBean of the specified class from the runbase of this KBean, instantiating it if needed.
     *
     * @see JkRunbase#load(Class)
     */
    public final <T extends KBean> T load(Class<T> beanClass) {
        return runbase.load(beanClass);
    }

    /**
     * Returns the KBean of the specified class from the runbase of this KBean, if it is present.
     *
     * @see JkRunbase#find(Class)
     */
    public final <T extends KBean> Optional<T> find(Class<T> beanClass){
        return runbase.find(beanClass);
    }

    static boolean nameMatches(String className, String nameCandidate) {
        if (nameCandidate == null) {
            return false;
        }
        if (nameCandidate.equals(className)) {
            return true;
        }
        String classSimpleName = className.contains(".") ? StringUtils.substringAfterLast(className, ".")
                : className;
        String uncapitalizedClassSimpleName = StringUtils.uncapitalize(classSimpleName);
        if (StringUtils.uncapitalize(nameCandidate).equals(uncapitalizedClassSimpleName)) {
            return true;
        }
        if (className.endsWith(JKBEAN_CLASS_SIMPLE_NAME)) {
            return uncapitalizedClassSimpleName.equals(nameCandidate + KBean.class.getSimpleName());
        }
        return false;
    }

    @Override
    public String toString() {
        return "KBean '" + shortName() + "' [from project '" + PathUtils.friendlyName(this.runbase.getBaseDir()) + "']";
    }

    /**
     * Deletes the content of the output directory.
     *
     * @return This object for call chaining.
     */
    public final KBean cleanOutput() {
        Path output = getOutputDir();
        JkLog.verbose("Clean output directory %s", output.toAbsolutePath().normalize());
        if (Files.exists(output)) {
            JkPathTree.of(output).deleteContent();
        }
        return this;
    }

    final String shortName() {
        return name(this.getClass());
    }

    static String name(String fullyQualifiedClassName) {
        final String className = fullyQualifiedClassName.contains(".")
                ? StringUtils.substringAfterLast(fullyQualifiedClassName, ".")
                : fullyQualifiedClassName;
        if (!className.endsWith(CLASS_SUFFIX) || className.equals(CLASS_SUFFIX)) {
            return StringUtils.uncapitalize(className);
        }
        final String prefix = StringUtils.substringBeforeLast(className, CLASS_SUFFIX);
        return StringUtils.uncapitalize(prefix);
    }

    static List<String> acceptedNames(Class<? extends KBean> kbeanClass) {
        List<String> result = new LinkedList<>();
        result.add(kbeanClass.getName());
        result.add(kbeanClass.getSimpleName());
        String uncapitalized = StringUtils.uncapitalize(kbeanClass.getSimpleName());
        result.add(uncapitalized);
        if (uncapitalized.endsWith(CLASS_SUFFIX)) {
            result.add(StringUtils.substringBeforeFirst(uncapitalized, CLASS_SUFFIX));
        }
        return result;
    }

    static String name(Class<?> kbeanClass) {
        return name(kbeanClass.getName());
    }

    static boolean isPropertyField(Field field) {
        if (Modifier.isStatic(field.getModifiers())) {
            return false;
        }
        if (Modifier.isPublic(field.getModifiers())) {
            return true;
        }
        return field.getAnnotation(JkDoc.class) != null;
    }


    /**
     * Marker annotation, not used by the engine.
     */
    public @interface JkDirAgnostic {

    }

}

