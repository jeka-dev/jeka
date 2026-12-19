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

package dev.jeka.core.tool;

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.AssertUtils;
import dev.jeka.core.internal.utils.ReflectUtils;
import dev.jeka.core.internal.utils.StringUtils;

import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.*;
import java.util.stream.Collectors;


/**
 * Reflection utilities to set KBean field values, including nested and {@link JkMultiValue} fields.
 */
class BeanUtils {

    private BeanUtils() {
        // Not meant to be instantiated
    }

    /**
     * Sets the value of the specified field of the bean. The property name can be a dotted path to a nested
     * field, as <code>layout.style</code> or <code>addresses.main.street</code> for a {@link JkMultiValue} field.
     */
    static void setValue(Object bean, String propName, Object value) {

        if (propName.contains(".")) {
            String first = StringUtils.substringBeforeFirst(propName, ".");
            String remaining = StringUtils.substringAfterFirst(propName, ".");
            Object child = ReflectUtils.getFieldValue(bean, first);
            if (child == null) {
                String msg = java.lang.String.format("Compound property '%s' on class '%s' should not value 'null' right after " +
                        "been instantiate.%n. Please instantiate this property in %s constructor",
                        first, bean.getClass().getName(), bean.getClass().getSimpleName());
                throw new JkException(msg);
            } else {
                if (child instanceof JkMultiValue<?> multiValue) {
                    setMultiValue(multiValue, propName, first, remaining, value);
                } else {
                    setValue(child, remaining, value);
                }

            }
        } else {
            Field field = ReflectUtils.getField(bean.getClass(), propName);
            AssertUtils.state(field != null, "Null field found for class %s and field %s",
                    bean.getClass().getName(), propName);
            ReflectUtils.setFieldValue(bean, field, value);
        }
    }

    // Sets the value of a property such as 'first.key' or 'first.key.remaining', 'first' being a multi-value field
    private static void setMultiValue(JkMultiValue<?> multiValue, String propName, String first, String remaining,
                                      Object value) {
        String key = remaining;
        if (key.contains(".")) {
            key = StringUtils.substringBeforeFirst(remaining, ".");
        }
        String keyRemaining = StringUtils.substringAfterFirst(propName, first + "." + key + ".");
        if (keyRemaining.isEmpty()) {
            multiValue.putAny(key, value);
            return;
        }
        Object mValue = multiValue.get(key);
        if (mValue == null) {
            mValue = ReflectUtils.newInstance(multiValue.getType());
            multiValue.putAny(key, mValue);
        }
        setValue(mValue, keyRemaining, value);
    }

    /**
     * Replaces the generic multi-value fields, as <code>addresses.[key].street</code>, with the actual fields
     * mentioned in the specified arguments, as <code>addresses.1.street</code>.
     * @param cmdArgs The field arguments, as <code>addresses.1.street=toto</code>.
     */
    static List<JkBeanDescription.BeanField> enhanceWithMultiValues(List<JkBeanDescription.BeanField> beanFields,
                                                                    List<String> cmdArgs) {
        List<String> propNames = cmdArgs.stream().map(BeanUtils::argToPropName).collect(Collectors.toList());
        return beanFields.stream()
                .flatMap(beanField -> convert(beanField, propNames).stream())
                .collect(Collectors.toList());

    }

    static List<String> extractKBeanPropertyNamesFromProps(Class<? extends KBean> kbeanClass, JkProperties props) {
        Map<String, String> allProps = props.getAllStartingWith("@", false);
        List<String> beanProps = new ArrayList<>();
        allProps.forEach((key, value) -> {
            String beanName = StringUtils.substringBeforeFirst(key, ".");
            if (KBean.nameMatches(kbeanClass.getName(), beanName)
                    || KBeanFormerNames.isFormerName(kbeanClass, beanName)) {
                String propName = StringUtils.substringAfterFirst(key, ".");
                beanProps.add(propName);
            }
        });
        return beanProps;
    }

    private static String argToPropName(String cmdArg) {
        String propName = cmdArg;
        if (cmdArg.contains("=")) {
            propName = StringUtils.substringBeforeFirst(cmdArg, "=");
        }
        return propName;
    }

    private static List<JkBeanDescription.BeanField> convert(JkBeanDescription.BeanField beanField, List<String> propNames) {
        if (!beanField.containsMultiValue()) {
            return Collections.singletonList(beanField);
        }
        List<JkBeanDescription.BeanField> result = new LinkedList<>();
        for (String propName : propNames) {
            if (beanField.matchName(propName)) {
                result.add(beanField.withName(propName));
            }
        }
        return result;
    }

    static Class<?> getValueType(Field multiValueField) {
        Type genericType = multiValueField.getGenericType();

        if (genericType instanceof ParameterizedType) {
            ParameterizedType pt = (ParameterizedType) genericType;
            Type[] typeArguments = pt.getActualTypeArguments();
            if (typeArguments.length == 0) {
                throw new IllegalStateException("JkMultiValue field " + multiValueField + " must declare a generic type");
            }
            Type type = typeArguments[0];
            if (type instanceof Class<?>) {
                return (Class<?>) type;
            }
            if (type instanceof ParameterizedType) {
                Type rawType = ((ParameterizedType) type).getRawType();
                if (rawType instanceof Class<?>) {
                    return (Class<?>) rawType;
                }
            }
            throw new IllegalStateException("Cannot find class of type " + type);
        } else {
            throw new IllegalStateException("No parametrized type found in " + multiValueField);
        }
    }
}
