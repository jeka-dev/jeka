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

import dev.jeka.core.internal.utils.ReflectUtils;
import dev.jeka.core.internal.utils.StringUtils;
import dev.jeka.core.tool.builtins.app.AppKBean;
import dev.jeka.core.tool.builtins.jekasrc.JekasrcKBean;
import dev.jeka.core.tool.builtins.project.BundleKBean;
import dev.jeka.core.tool.builtins.project.ProjectKBean;
import dev.jeka.core.tool.builtins.setup.SetupKBean;
import dev.jeka.core.tool.builtins.tooling.docker.DockerKBean;
import dev.jeka.core.tool.builtins.tooling.git.GitKBean;
import dev.jeka.core.tool.builtins.tooling.ide.EclipseKBean;
import dev.jeka.core.tool.builtins.tooling.ide.IntellijKBean;
import dev.jeka.core.tool.builtins.tooling.maven.MavenKBean;
import dev.jeka.core.tool.builtins.tooling.nativeimage.NativeKBean;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Describes the methods, fields and initialization methods that a KBean exposes, as found by reflection.
 * This description is used to display help and to generate KBean documentation.
 *
 * @author Jerome Angibaud
 */
public final class JkBeanDescription {

    private static final String TABLE_HEADER_SEPARATOR = "|-------|-------------|\n";

    /**
     * The KBean classes bundled with JeKa core.
     */
    public static final List<Class<? extends KBean>> STANDARD_KBEAN_CLASSES = List.of(
            SetupKBean.class,
            AppKBean.class,
            JekasrcKBean.class,
            ProjectKBean.class,
            BundleKBean.class,
            NativeKBean.class,
            DockerKBean.class,
            GitKBean.class,
            MavenKBean.class,
            IntellijKBean.class,
            EclipseKBean.class
    );

    private static final Map<Class<? extends KBean>, JkBeanDescription> CACHE = new HashMap<>();

    final Class<? extends KBean> kbeanClass;

    /**
     * The first line of the KBean class {@link JkDoc}, or an empty string if there is none.
     */
    public final String synopsisHeader;

    /**
     * The lines following the first one in the KBean class {@link JkDoc}, or an empty string if there are none.
     */
    public final String synopsisDetail;

    /**
     * The methods invokable from the command line: public, non-static, non-abstract, with no parameter and
     * returning <code>void</code>.
     */
    public final List<BeanMethod> beanMethods;

    /**
     * The fields settable from the command line or properties, including nested ones.
     */
    public final List<BeanField> beanFields;

    /**
     * The {@link JkDoc} text of the KBean <code>init()</code> method, or <code>null</code> if it has none.
     */
    public final String initDescription;

    final boolean includeDefaultValues;

    final List<InitMethodInfo> preInitInfos;

    final List<InitMethodInfo> postInitInfos;

    final String docUlr;

    private JkBeanDescription(
            Class<? extends KBean> kbeanClass,
            String synopsisHeader,
            String synopsisDetail,
            List<BeanMethod> beanMethods,
            List<BeanField> beanFields,
            String initDescription,
            boolean includeDefaultValues,
            List<InitMethodInfo> preInitInfos,
            List<InitMethodInfo> postInitInfos,
            String docUlr) {

        super();
        this.kbeanClass = kbeanClass;
        this.synopsisHeader = synopsisHeader;
        this.synopsisDetail = synopsisDetail;
        this.beanMethods = Collections.unmodifiableList(beanMethods);
        this.beanFields = Collections.unmodifiableList(beanFields);
        this.initDescription = initDescription;
        this.includeDefaultValues = includeDefaultValues;
        this.preInitInfos = Collections.unmodifiableList(preInitInfos);
        this.postInitInfos = Collections.unmodifiableList(postInitInfos);
        this.docUlr = docUlr;
    }

    static void forgetAll() {
        CACHE.clear();
    }

    /**
     * Returns the description of the specified KBean class, without computing the default values of its fields.
     *
     * @param kbeanClass The KBean class to describe.
     * @param includeHidden If <code>true</code>, members annotated with <code>@JkDoc(hide = true)</code> are included.
     */
    public static JkBeanDescription of(Class<? extends KBean> kbeanClass, boolean includeHidden) {

        // Reading the members of a plugin KBean built for another JeKa can fail on a removed class: warn first, from
        // the plugin's breaking_versions.txt, or the user only gets a NoClassDefFoundError (once per class).
        JkJekaVersionRanges.checkCompatibility(kbeanClass);

        // The cached descriptions don't include the hidden members
        if (!includeHidden && CACHE.containsKey(kbeanClass)) {

            return CACHE.get(kbeanClass);
        }

        final List<BeanMethod> methods = new LinkedList<>();
        for (final Method method : executableMethods(kbeanClass, includeHidden)) {
            methods.add(BeanMethod.of(method));
        }
        Collections.sort(methods);
        final List<BeanField> beanFields = new LinkedList<>();
        List<NameAndField> nameAndFields =  nameAndFields(kbeanClass, "", true, null, includeHidden);
        for (final NameAndField nameAndField : nameAndFields) {
            final BeanField beanField = BeanField.of(nameAndField);
            beanFields.add(beanField);
        }
        Collections.sort(beanFields);
        String initDescription = getInitDescription(kbeanClass);

        // Grab header + description from content of @JkDoc
        final JkDoc jkDoc = kbeanClass.getAnnotation(JkDoc.class);
        final String header;
        final String detail;
        final String fullDesc = jkDoc == null ? "" : jkDoc.value();
        String[] lines = fullDesc.split("\n");
        if (lines.length == 0) {
            header = "";
            detail = "";
        } else {
            header = lines[0];
            if (lines.length > 1) {
                detail = StringUtils.substringAfterFirst(fullDesc, "\n");
            } else {
                detail = "";
            }
        }
        List<InitMethodInfo> preInitInfos = InitMethodInfo.preInitMethodsOf(kbeanClass);
        List<InitMethodInfo> postInitInfos = InitMethodInfo.postInitMethodsOf(kbeanClass);

        JkDocUrl jkDocUrl = kbeanClass.getAnnotation(JkDocUrl.class);
        String docUlr = jkDocUrl == null ? null : jkDocUrl.value();

        return new JkBeanDescription(kbeanClass, header, detail, methods, beanFields, initDescription, false,
                preInitInfos, postInitInfos, docUlr);
    }

    /**
     * Generates Markdown content describing the KBean: its synopsis as header, then tables for what its activation
     * does, its fields and its methods.
     *
     * @return The Markdown content, split into a header and a body.
     */
    public MdContent toMdContent() {
        StringBuilder header = new StringBuilder();
        header.append(this.synopsisHeader).append("\n\n");
        header.append(this.synopsisDetail);

        StringBuilder body = new StringBuilder();
        List<ActivationEffect> effects = activationEffects();
        if (!effects.isEmpty()) {
            body.append("\n\n");
            body.append("**On activation, as with `@").append(KBean.name(kbeanClass)).append("=on`, this KBean acts on:**\n\n");
            body.append("|KBean  |Description  |\n");
            body.append(TABLE_HEADER_SEPARATOR);
            effects.forEach(effect -> body.append(String.format("|%s |%s |%n",
                    effect.kbeanClass.getSimpleName(), oneLiner(String.join("\n", effect.descriptions)))));
        }

        if (!beanFields.isEmpty()) {
            body.append("\n\n");
            body.append("**This KBean exposes the following fields:**\n\n");
            body.append("|Field  |Description  |\n");
            body.append(TABLE_HEADER_SEPARATOR);
            this.beanFields.forEach(field -> body.append(fieldContent(field)));
        }

        if (!beanMethods.isEmpty()) {
            body.append("\n\n");
            body.append("**This KBean exposes the following methods:**\n\n");
            body.append("|Method  |Description  |\n");
            body.append("|--------|-------------|\n");
            this.beanMethods.forEach(method -> body.append(methodContent(method)));
        }
        return new MdContent(header.toString(), body.toString());
    }

    private static String fieldContent(JkBeanDescription.BeanField beanField) {
        String typeName = StringUtils.removePackagePrefix(beanField.type.getName());
        if (beanField.type.isEnum()) {
            typeName = "enum:" + typeName;
        }
        return String.format("|%s [%s] |%s |%n",
                beanField.name ,
                typeName,
                oneLiner(beanField.description));
    }

    private static String methodContent(JkBeanDescription.BeanMethod beanMethod) {
        return String.format("|%s |%s |%n",
                beanMethod.name,
                oneLiner(beanMethod.description));
    }

    private static String oneLiner(String original) {
        if (original == null) {
            return "";
        }
        String result = original
                .replace("\n", "<br/>")
                .replace("%n", "<br/>")
                .replace("|", "\\|");  // otherwise, it breaks the Markdown table
        if (!result.endsWith(".")) {
            result = result + ".";
        }
        return result;
    }

    static JkBeanDescription ofWithDefaultValues(Class<? extends KBean> kbeanClass, JkRunbase runbase) {
        if (CACHE.containsKey(kbeanClass)) {
            return CACHE.get(kbeanClass);
        }

        final List<BeanMethod> methods = new LinkedList<>();
        for (final Method method : executableMethods(kbeanClass, false)) {
            methods.add(BeanMethod.of(method));
        }
        Collections.sort(methods);
        final List<BeanField> beanFields = new LinkedList<>();
        List<NameAndField> nameAndFields =  nameAndFields(kbeanClass, "", true, null, false);
        for (final NameAndField nameAndField : nameAndFields) {
            beanFields.add(BeanField.ofWithDefaultValues(kbeanClass, nameAndField, runbase));
        }
        Collections.sort(beanFields);
        String initDescription = getInitDescription(kbeanClass);

        // Grab header + description from content of @JkDoc
        final JkDoc jkDoc = kbeanClass.getAnnotation(JkDoc.class);
        final String header;
        final String detail;
        final String fullDesc = jkDoc == null ? "" : jkDoc.value();
        String[] lines = fullDesc.split("\n");
        if (lines.length == 0) {
            header = "";
            detail = "";
        } else {
            header = lines[0];
            if (lines.length > 1) {
                detail = StringUtils.substringAfterFirst(fullDesc, "\n");
            } else {
                detail = "";
            }
        }
        List<InitMethodInfo> preInitInfos = InitMethodInfo.preInitMethodsOf(kbeanClass);
        List<InitMethodInfo> postInitInfos = InitMethodInfo.postInitMethodsOf(kbeanClass);
        JkDocUrl jkDocUrl = kbeanClass.getAnnotation(JkDocUrl.class);
        String docUlr = jkDocUrl == null ? null : jkDocUrl.value();

        JkBeanDescription result = new JkBeanDescription(
                kbeanClass,
                header,
                detail,
                methods,
                beanFields,
                initDescription,
                true,
                preInitInfos,
                postInitInfos,
                docUlr);
        CACHE.put(kbeanClass, result);
        return result;
    }

     boolean isContainingField(String fieldName) {
        return this.beanFields.stream()
                .anyMatch(beanField -> beanField.matchName(fieldName));
    }

    private static List<Method> executableMethods(Class<?> clazz, boolean includeHidden) {
        final List<Method> result = new LinkedList<>();
        for (final Method method : clazz.getMethods()) {
            final JkDoc jkDoc = method.getAnnotation(JkDoc.class);
            if (jkDoc != null && jkDoc.hide() && !includeHidden) {
                continue;
            }
            final int modifier = method.getModifiers();
            if (isVoidReturnType(method) && method.getParameterTypes().length == 0
                    && !ReflectUtils.isMethodPublicIn(Object.class, method.getName())
                    && !Modifier.isAbstract(modifier) && !Modifier.isStatic(modifier)) {
                result.add(method);
            }

        }
        return result;
    }

    private static boolean isVoidReturnType(Method method) {
        Class<?> returnType = method.getReturnType();
        return returnType.equals(void.class);
    }

    private static List<NameAndField> nameAndFields(Class<?> clazz, String prefix,
                                                    boolean root,
                                                    Class<?> rClass,
                                                    boolean includeHidden) {

        final List<NameAndField> result = new LinkedList<>();
        for (final Field field : getPropertyFields(clazz)) {
            final JkDoc jkDoc = field.getAnnotation(JkDoc.class);
            if (jkDoc != null && jkDoc.hide() && !includeHidden) {
                continue;
            }
            final Class<?> rootClass = root ? field.getDeclaringClass() : rClass;

            Class<?> fieldType = field.getType();
            if (isTerminal(fieldType)) {  // optimization to avoid costly discoveries
                result.add(NameAndField.of(prefix + field.getName(), field, rootClass));

            } else if (JkMultiValue.class.equals(fieldType)) {
                Class<?> multiValueType = BeanUtils.getValueType(field);
                String multiPrefix = prefix + field.getName() + "." + JkMultiValue.KEY_TEXT;

                if (isTerminal(multiValueType)) {
                    String descr = BeanField.getDescr(field);
                    result.add(NameAndField.of(multiPrefix, multiValueType, descr, rootClass));
                } else {
                    final List<NameAndField> subOpts = nameAndFields(
                            multiValueType,
                            multiPrefix + ".",
                            false,
                            rootClass, includeHidden);
                    result.addAll(subOpts);
                }

            } else {
                final List<NameAndField> subOpts = nameAndFields(field.getType(), prefix + field.getName() + ".", false,
                        rootClass, includeHidden);
                result.addAll(subOpts);
            }
        }
        return result.stream()
                .filter(nameAndField -> nameAndField.field == null
                        || !Modifier.isFinal(nameAndField.field.getModifiers()))
                .collect(Collectors.toList());
    }

    // For nested props, JkDoc must be present on the class or one of its fields.
    private static boolean isTerminal(Class<?> fieldType) {
        if (fieldType.isEnum()) {
            return true;
        }
        if (JkMultiValue.class.equals(fieldType)) {
            return false;
        }
        return !fieldType.isAnnotationPresent(JkDoc.class) &&
                ReflectUtils.getDeclaredFieldsWithAnnotation(fieldType, JkDoc.class).isEmpty();
    }

    private static List<Field> getPropertyFields(Class<?> clazz) {
        return ReflectUtils.getDeclaredFieldsWithAnnotation(clazz,true).stream()
                .filter(KBean::isPropertyField)
                .collect(Collectors.toList());
    }

    /**
     * What the activation of the KBean does, gathered from the {@link JkDoc} of its <code>init()</code>,
     * {@link JkPreInit} and {@link JkPostInit} methods: first on itself, then on each other KBean, by name.
     */
    List<ActivationEffect> activationEffects() {
        Map<Class<?>, List<String>> byKBean = new TreeMap<>(Comparator
                .comparing((Class<?> clazz) -> !clazz.equals(kbeanClass))
                .thenComparing(Class::getSimpleName)
                .thenComparing(Class::getName));
        if (!StringUtils.isBlank(initDescription)) {
            byKBean.computeIfAbsent(kbeanClass, key -> new LinkedList<>()).add(initDescription.stripTrailing());
        }
        Stream.concat(preInitInfos.stream(), postInitInfos.stream())
                .filter(info -> info.targetKBean != null)
                .forEach(info -> {
                    List<String> descriptions = byKBean.computeIfAbsent(info.targetKBean, key -> new LinkedList<>());
                    if (!StringUtils.isBlank(info.description)) {
                        descriptions.add(info.description.stripTrailing());
                    }
                });
        return byKBean.entrySet().stream()
                .map(entry -> new ActivationEffect(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * What the activation of a KBean does on a given KBean. No description when the methods have no {@link JkDoc}.
     */
    record ActivationEffect(Class<?> kbeanClass, List<String> descriptions) {
    }

    private static String getInitDescription(Class<?> clazz) {
        Method method = ReflectUtils.getDeclaredMethod(clazz, "init");
        if (method == null || method.getAnnotation(JkDoc.class) == null) {
            return null;
        }
        return method.getAnnotation(JkDoc.class).value();
    }

    /**
     * Describes a KBean method that can be invoked from the command line.
     *
     * @author Jerome Angibaud
     */
    public static final class BeanMethod implements Comparable<BeanMethod> {

        /**
         * The name of the method.
         */
        public final String name;

        /**
         * The {@link JkDoc} text of the method, or <code>null</code> if it has none.
         */
        public final String description;

        private final Class<?> declaringClass;

        private BeanMethod(String name, String description, Class<?> declaringClass) {
            super();
            this.name = name;
            this.description = description;
            this.declaringClass = declaringClass;
        }

        static BeanMethod of(Method method) {
            final JkDoc jkDoc = ReflectUtils.getInheritedAnnotation(method, JkDoc.class);
            final String descr;
            if (jkDoc != null) {
                descr = String.join("\n", jkDoc.value());
            } else {
                descr = null;
            }
            return new BeanMethod(method.getName(), descr, method.getDeclaringClass());
        }

        @Override
        public int compareTo(BeanMethod other) {
            if (this.declaringClass.equals(other.declaringClass)) {
                return this.name.compareTo(other.name);
            }
            if (this.declaringClass.isAssignableFrom(other.declaringClass)) {
                return -1;
            }
            return 1;
        }

    }

    /**
     * Describes a KBean field that can be set from the command line or from properties. Nested fields are
     * named with a dotted path, as <code>pack.jarType</code>.
     *
     * @author Jerome Angibaud
     */
    public static final class BeanField implements Comparable<BeanField> {

        final String name;

        final String description;

        private final Object bean;

        final Object defaultValue;

        final Class<?> type;

        final String injectedPropertyName;

        private BeanField(
                String name,
                String description,
                Object bean,
                Object defaultValue,
                Class<?> type,
                String injectedPropertyName) {

            super();
            this.name = name;
            this.description = description;
            this.bean = bean;
            this.defaultValue = defaultValue;
            this.type = type;
            this.injectedPropertyName = injectedPropertyName;
        }

        boolean containsMultiValue() {
            return name.contains(JkMultiValue.KEY_TEXT);
        }

        private static BeanField of(NameAndField nameAndField) {
            if (nameAndField.field == null) {
                return new BeanField(nameAndField.name, nameAndField.descr, null, null, nameAndField.type, null);
            }
            Field field = nameAndField.field;
            return of(field.getAnnotation(JkDoc.class),
                    field.getAnnotation(JkPropValue.class),
                    field.getType(),
                    nameAndField.name);
        }

        private static BeanField of(
                JkDoc jkDoc,
                JkPropValue propValue,
                Class<?> type,
                String name) {


            final String descr = getDescr(jkDoc);
            String propertyName = propValue != null ? propValue.value() : null;
            return new BeanField(
                    name,
                    descr,
                    null,
                    null,
                    type,
                    propertyName);
        }

        private static String getDescr(Field field) {
            JkDoc jkDoc = field.getAnnotation(JkDoc.class);
            if (jkDoc == null) {
                return null;
            }
            return getDescr(jkDoc);
        }

        private static String getDescr(JkDoc jkDoc) {
            final String descr;
            if (jkDoc != null) {
                descr = String.join("\n", jkDoc.value());
            } else {
                descr = null;
            }
            return descr;
        }

        private static BeanField ofWithDefaultValues(
                Class<? extends KBean> beanClass,
                NameAndField nameAndField,
                JkRunbase runbase) {

            final String descr = nameAndField.descr;
            final Class<?> type;
            final JkPropValue injectedPropValue;
            if (nameAndField.field != null) {
                type = nameAndField.field.getType();
                injectedPropValue = nameAndField.field.getAnnotation(JkPropValue.class);

            } else {
                type = nameAndField.type;
                injectedPropValue = null;
            }

            Object instance = runbase.load(beanClass);
            Object defaultValue = nameAndField.field == null ? null : value(instance, nameAndField.name);
            String propertyName = null;
            if (injectedPropValue != null) {
                propertyName = injectedPropValue.value();
            }
            return new BeanField(
                    nameAndField.name,
                    descr,
                    instance,
                    defaultValue,
                    type,
                    propertyName);
        }

        private static Object value(Object runInstance, String optName) {
            if (!optName.contains(".")) {
                return ReflectUtils.getFieldValue(runInstance, optName);
            }
            final String first = StringUtils.substringBeforeFirst(optName, ".");
            final Object firstObject;
            if (runInstance instanceof JkMultiValue) {
                JkMultiValue<?> multiValue = (JkMultiValue<?>) runInstance;
                Class<?> multiValueType = multiValue.getType();
                firstObject = ReflectUtils.newInstance(multiValueType);
            } else {
                Object candidate = ReflectUtils.getFieldValue(runInstance, first);
                if (candidate == null) {
                    final Class<?> firstClass = ReflectUtils.getField(runInstance.getClass(), first).getType();
                    candidate = ReflectUtils.newInstance(firstClass);
                }
                firstObject = candidate;
            }
            final String last = StringUtils.substringAfterFirst(optName, ".");
            return value(firstObject, last);
        }

        @Override
        public int compareTo(BeanField other) {
            if (this.bean == null || other.bean == null) { // maybe null if we don't compute default values
                return 0;
            }
            if (this.bean.getClass().equals(other.bean.getClass())) {
                return this.name.compareTo(other.name);
            }
            if (this.bean.getClass().isAssignableFrom(other.bean.getClass())) {
                return -1;
            }
            return 1;
        }

        boolean matchName(String candidate) {
            return JkMultiValue.propNameMatches(name, candidate);
        }

        BeanField withName(String newName) {
            return new BeanField(newName, description, bean, defaultValue, type, injectedPropertyName);
        }
    }

    private static class NameAndField {
        final String name;
        final Field field;  // either field nor type are set, not both
        final Class<?> type;
        final String descr;
        final Class<?> rootClass; // for nested fields, we need the class declaring

        // the asScopedDependency object

        private NameAndField(String name, Field field, Class<?> type, String descr, Class<?> rootClass) {
            super();
            this.name = name;
            this.field = field;
            this.type = type;
            this.descr = descr;
            this.rootClass = rootClass;
        }

        static NameAndField of(String name, Field field, Class<?> rootClass) {
            return new NameAndField(name, field, null, BeanField.getDescr(field), rootClass);
        }

        static NameAndField of(String name, Class<?> type, String descr, Class<?> rootClass) {
            return new NameAndField(name, null, type, descr, rootClass);
        }

        @Override
        public String toString() {
            return name + ", to " + rootClass.getName();
        }

    }

    /**
     * Describes a method annotated with {@link JkPreInit} or {@link JkPostInit}.
     */
    public static class InitMethodInfo {

        /**
         * The annotated method.
         */
        public final Method declaringMethod;

        /**
         * The class of the KBean that the method initializes, i.e. the type of its parameter.
         */
        public final Class<?> targetKBean;

        /**
         * The {@link JkDoc} text of the method, or <code>null</code> if it has none.
         */
        public final String description;

        private InitMethodInfo(Method method, Class<?> targetKBean, String description) {
            super();
            this.declaringMethod = method;
            this.targetKBean = targetKBean;
            this.description = description;
        }

        static List<InitMethodInfo> preInitMethodsOf(Class<?> declaringClass) {
            return Arrays.stream(declaringClass.getDeclaredMethods())
                    .filter(method -> method.getAnnotation(JkPreInit.class) != null)
                    .map(method -> {
                        Class<?>[] parameterTypes = method.getParameterTypes();
                        Class<?> kbeanClass = parameterTypes.length == 0 ? null : parameterTypes[0];
                        JkDoc jkDoc = method.getAnnotation(JkDoc.class);
                        String description = jkDoc != null ? jkDoc.value() : null;
                        return new InitMethodInfo(method, kbeanClass, description);
                    })
                    .collect(Collectors.toList());
        }

        static List<InitMethodInfo> postInitMethodsOf(Class<?> declaringClass) {
            return Arrays.stream(declaringClass.getDeclaredMethods())
                    .filter(method -> method.getAnnotation(JkPostInit.class) != null)
                    .map(method -> {
                        Class<?>[] parameterTypes = method.getParameterTypes();
                        Class<?> kbeanClass = parameterTypes.length == 0 ? null : parameterTypes[0];
                        JkDoc jkDoc = method.getAnnotation(JkDoc.class);
                        String description = jkDoc != null ? jkDoc.value() : null;
                        return new InitMethodInfo(method, kbeanClass, description);
                    })
                    .collect(Collectors.toList());
        }

    }

    /**
     * Markdown documentation of a KBean, split into a header and a body.
     */
    public static class MdContent {

        /**
         * The synopsis of the KBean.
         */
        public final String header;

        /**
         * The tables describing the initializations, fields and methods of the KBean.
         */
        public final String body;

        /**
         * Creates a Markdown content with the specified header and body.
         */
        public MdContent(String header, String body) {
            this.header = header;
            this.body = body;
        }

        @Override
        public String toString() {
            return header + "\n" + body;
        }
    }

}
