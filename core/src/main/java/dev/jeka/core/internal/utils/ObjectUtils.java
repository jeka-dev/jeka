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

package dev.jeka.core.internal.utils;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Utility class for dealing with generic Object class instances.
 *
 * @author Jerome Angiabud
 */
public final class ObjectUtils {

    private ObjectUtils() {
        // Not meant to be instantiated
    }

    /**
     * Null-safe version of {@link Object#toString()}: returns "null" if the specified object is
     * <code>null</code>.
     */
    public static String toString(Object object) {
        if (object == null) {
            return "null";
        }
        return object.toString();
    }

    /**
     * Copies the non-null public instance fields of the overrider into the source object.
     * When both values are non-null and the field type has public instance fields itself, the copy recurses into
     * the field value instead of replacing it.
     */
    public static <T> void copyNonNullPublicFieldsInto(T source, T overrider) {
        List<Field> fields = getInstancePublicField(source.getClass());
        for (Field field : fields) {
            Object overriderValue = ReflectUtils.getFieldValue(overrider, field);
            if (overriderValue != null) {
                Object sourceFieldValue = ReflectUtils.getFieldValue(source, field);
                if (sourceFieldValue == null) {
                    ReflectUtils.setFieldValue(source, field, overriderValue);
                    continue;
                }
                // both field values are not null
                boolean isTerminal = getInstancePublicField(sourceFieldValue.getClass()).isEmpty();
                if (isTerminal) {
                    ReflectUtils.setFieldValue(source, field, overriderValue);
                } else {
                    copyNonNullPublicFieldsInto(sourceFieldValue, overriderValue);
                }
            }
        }
    }

    private static List<Field> getInstancePublicField(Class clazz) {
        return Arrays.stream(clazz.getFields())
                .filter(field -> !Modifier.isStatic(field.getModifiers()))
                .collect(Collectors.toList());
    }

}
