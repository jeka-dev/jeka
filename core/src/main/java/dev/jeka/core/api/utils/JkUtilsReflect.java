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

package dev.jeka.core.api.utils;

import dev.jeka.core.api.java.JkClassLoader;

import java.lang.annotation.Annotation;
import java.lang.reflect.*;
import java.util.*;

/**
 * Utility class for dealing with reflection.
 *
 * @author Jerome Angibaud
 */
public final class JkUtilsReflect {

    /**
     * Sets the specified field to accessible if not already done.
     */
    public static void setAccessibleIfNeeded(Field field) {
        if (!field.isAccessible()) {
            field.setAccessible(true);
        }
    }

    /**
     * Returns the public method of the target class having the same name and argument types as the specified one.
     * Argument types are compared by name, to handle classes loaded by distinct class loaders.
     *
     * @throws IllegalArgumentException if no such method is found.
     */
    public static Method methodWithSameNameAndArgType(Method original, Class<?> targetClass) {
        for (final Method method : targetClass.getMethods()) {
            if (!method.getName().equals(original.getName())) {
                continue;
            }
            final Class<?>[] originalTypes = original.getParameterTypes();
            final Class<?>[] types = method.getParameterTypes();
            if (types.length == 0 && originalTypes.length == 0) {
                return method;
            }
            if (types.length != originalTypes.length) {
                continue;
            }
            boolean found = false;
            for (int i = 0; i < originalTypes.length; i++) {
                if (!originalTypes[i].getName().equals(types[i].getName())) {  //NOSONAR
                    break;
                }
                found = true;
            }
            if (found) {
                return method;
            }
        }
        throw new IllegalArgumentException("No method " + original + " found on class "
                + targetClass.getName());
    }

    /**
     * Returns the public methods of the specified class, including inherited ones, having the specified name.
     */
    public static List<Method> methodsHavingName(Class clazz, String name) {
        List<Method> result = new LinkedList<>();
        for (Method method : clazz.getMethods()) {
            if (method.getName().equals(name)) {
                result.add(method);
            }
        }
        return result;
    }



    /**
     * Returns the classes of the specified objects, with <code>null</code> for <code>null</code> objects.
     */
    public static Class<?>[] getTypesOf(Object[] params) {
        final Class<?>[] result = new Class[params.length];
        for (int i = 0; i < params.length; i++) {
            result[i] = params[i] == null ? null : params[i].getClass();
        }
        return result;
    }

    /**
     * Same as {@link Field#get(Object)} but making the field accessible first, and throwing only unchecked
     * exceptions.
     */
    @SuppressWarnings("unchecked")
    public static <T> T getFieldValue(Object object, Field field) {
        setAccessibleIfNeeded(field);
        try {
            return (T) field.get(object);
        } catch (final Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Sets the specified value on the specified field of the specified object, making the field accessible first.
     * On failure, the exception message tells whether the value and field types come from distinct class loaders.
     */
    public static void setFieldValue(Object object, Field field, Object value) {
        try {
            setAccessibleIfNeeded(field);
            field.set(object, value);
        } catch (final Exception e) {
            Class<?> valueType = value == null ? Void.class : value.getClass();
            Class<?> fieldType = field.getType();
            StringBuilder msg = new StringBuilder();
            msg.append(String.format("Can not set object of type %s on field %s", valueType, field));

            // Classloader issue: same class name but coming from distinct classloader
            if(fieldType.getName().equals(valueType.getName())) {
                ClassLoader fieldClassLoader = fieldType.getClassLoader();
                ClassLoader valueClassLoader = valueType.getClassLoader();
                msg.append("\nTry to assign a value of compatible type but coming from distinct classloader\n");
                msg.append("Field: ").append(field).append("\n");
                msg.append("Value: ").append(value).append("\n");
                msg.append("Field classloader: ").append(JkClassLoader.of(fieldClassLoader)).append("\n\n");
                msg.append("Value classloader: ").append(JkClassLoader.of(valueClassLoader)).append("\n");
            }
            throw new RuntimeException(msg.toString(), e);
        }
    }

    /**
     * Returns the value of the field having the specified name on the specified object. The field can be private
     * and declared in a superclass.
     *
     * @throws IllegalArgumentException if no such field exists.
     */
    public static Object getFieldValue(Object object, String fieldName) {
        try {
            final Field field = getField(object.getClass(), fieldName);
            if (field == null) {
                throw new IllegalArgumentException("No field '" + fieldName + "' found in "
                        + object.getClass().getName() + " or its super classes");
            }
            if (!field.isAccessible()) {
                field.setAccessible(true);
            }
            return field.get(object);
        } catch (final Exception e) {
            throw JkUtilsThrowable.unchecked(e);
        }
    }

    /**
     * Returns the field having the specified name, declared in the specified class or in one of its superclasses,
     * or <code>null</code> if none.
     */
    public static Field getField(Class<?> clazz, String fieldName) {
        final Field[] fields = clazz.getDeclaredFields();
        final Field field = getField(fields, fieldName);
        if (field == null) {
            final Class<?> superClass = clazz.getSuperclass();
            if (Object.class.equals(superClass)) {
                return null;
            }
            return getField(superClass, fieldName);
        }
        return field;
    }

    private static Field getField(Field[] fields, String fieldName) {
        for (final Field field : fields) {
            if (fieldName.equals(field.getName())) {
                return field;
            }
        }
        return null;
    }

    /**
     * Instantiates the specified class with its no-arg constructor, even if not public.
     */
    public static <T> T newInstance(Class<T> clazz) {
        try {
            final Constructor<T> constructor = clazz.getDeclaredConstructor();
            if (!constructor.isAccessible()) {
                constructor.setAccessible(true);
            }
            return constructor.newInstance();
        } catch (InvocationTargetException e) {
            Throwable targetException = e.getTargetException();
            throw JkUtilsThrowable.unchecked(targetException, targetException.getMessage());
        } catch (final Exception e) {
            throw JkUtilsThrowable.unchecked(e);
        }
    }

    /**
     * Instantiates the specified class with its constructor taking the specified single parameter type, even if not
     * public.
     */
    public static <T> T newInstance(Class<T> clazz, Class<?> parameterType, Object parameter) {
        try {
            final Constructor<T> constructor = clazz.getDeclaredConstructor(parameterType);
            if (!constructor.isAccessible()) {
                constructor.setAccessible(true);
            }
            return constructor.newInstance(parameter);
        } catch (final InvocationTargetException e) {
            if (e.getTargetException() instanceof RuntimeException) {
                throw (RuntimeException) e.getTargetException();
            } else {
                throw new RuntimeException(e.getTargetException());
            }
        } catch (final RuntimeException e) {
            throw e;
        } catch (final Exception e) {
            throw new RuntimeException("No constructor found with parameter of type " + parameterType.getName() + " on class " + clazz, e);
        }
    }

    /**
     * Invokes the public no-arg method having the specified name on the specified object.
     *
     * @throws IllegalArgumentException if no such method exists.
     */
    public static <T> T invoke(Object target, String methodName) {
        final Method method;
        try {
            method = target.getClass().getMethod(methodName);
        } catch (final NoSuchMethodException e) {
            throw new IllegalArgumentException("No method " + methodName + " found on class " + target.getClass().getName());
        }
        return invoke(target, method);
    }

    /**
     * Invokes the specified no-arg method on the specified object, making it accessible first.
     * Exceptions thrown by the method are rethrown unchecked.
     */
    @SuppressWarnings("unchecked")
    public static <T> T invoke(Object target, Method method) {
        if (!method.isAccessible()) {
            method.setAccessible(true);
        }
        try {
            return (T) method.invoke(target);
        } catch (final InvocationTargetException e) {
            if (e.getTargetException() instanceof RuntimeException) {
                throw (RuntimeException) e.getTargetException();
            } else {
                throw new RuntimeException(e.getTargetException());
            }
        } catch (final RuntimeException e) {
            throw e;
        } catch (final Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Invokes the specified method on the specified object with the specified arguments, making the method
     * accessible first. Exceptions thrown by the method are rethrown unchecked.
     *
     * @param target The object to invoke the method on, or <code>null</code> for a static method.
     */
    @SuppressWarnings("unchecked")
    public static <V> V invoke(Object target, Method method, Object... params) {
        try {
            if (!method.isAccessible()) {
                method.setAccessible(true);
            }
            return (V) method.invoke(target, params);
        } catch (final InvocationTargetException e) {
            final Throwable targetEx = e.getTargetException();
            if (targetEx instanceof Error) {
                throw (Error) targetEx;
            }
            throw JkUtilsThrowable.unchecked((Exception) targetEx);
        } catch (final IllegalArgumentException e) {
            throw new IllegalArgumentException("Type mismatch. Expecting "
                    + Arrays.toString(method.getParameterTypes()) + " but got "
                    + Arrays.toString(params), e);
        } catch (final Exception e) {
            throw JkUtilsThrowable.unchecked(e, "Error while invoking " + method + " with params "
                    + Arrays.toString(params));
        }
    }

    private static String[] detailedTypesOf(Object... params) {
        final String[] result = new String[params.length];
        for (int i = 0; i < params.length; i++) {
            result[i] = params[i] == null ? null : params[i].getClass().getName() + ":"
                    + params[i].getClass().getClassLoader();
        }
        return result;
    }

    private static String[] classloaderOf(Class<?>... params) {
        final String[] result = new String[params.length];
        for (int i = 0; i < params.length; i++) {
            final ClassLoader classLoader = params[i].getClassLoader();
            result[i] = params[i] == null ? null : params[i].getName() + ":"
                    + classLoader.toString();
        }
        return result;
    }

    /**
     * Same as {@link Class#getMethod(String, Class...)} but throwing only
     * unchecked exceptions.
     */
    public static Method getMethod(Class<?> clazz, String name, Class<?>... argTypes) {
        try {
            return clazz.getMethod(name, argTypes);
        } catch (final SecurityException e) {
            throw new RuntimeException(e);
        } catch (final NoSuchMethodException e) {
            throw new IllegalStateException("No method " + name + " with argTypes "
                    + toString(argTypes) + " found on class " + clazz.getName());
        }
    }

    /**
     * Same as {@link Class#getMethod(String, Class...)} but returns <code>null</code> if there is no such method.
     */
    public static Method getMethodOrNull(Class<?> clazz, String name, Class<?>... argTypes) {
        try {
            return clazz.getMethod(name, argTypes);
        } catch (final SecurityException e) {
            throw new RuntimeException(e);
        } catch (final NoSuchMethodException e) {
            return null;
        }
    }

    /**
     * Returns the method of the given name and argument types declared in the specified class, made accessible,
     * or <code>null</code> if none. Methods of superclasses are not considered.
     */
    public static Method getDeclaredMethod(Class<?> clazz, String name, Class<?>... argTypes) {
        try {
            final Method method = clazz.getDeclaredMethod(name, argTypes);
            method.setAccessible(true);
            return method;
        } catch (final SecurityException e) {
            throw new RuntimeException(e);
        } catch (final NoSuchMethodException e) {
            return null;
        }
    }

    /**
     * Returns the method of the given name and argument types declared in the specified class or in the nearest of
     * its superclasses, or <code>null</code> if none.
     */
    public static Method findMethodMethodDeclaration(Class<?> clazz, String name, Class<?>... argTypes) {
        try {
            return clazz.getDeclaredMethod(name, argTypes);
        } catch (final SecurityException e) {
            throw new RuntimeException(e);
        } catch (final NoSuchMethodException e) {
            if (clazz.equals(Object.class)) {
                return null;
            }
            return findMethodMethodDeclaration(clazz.getSuperclass(), name, argTypes);
        }
    }

    private static String toString(Class<?>... classes) {
        return "[" + JkUtilsString.join(Arrays.asList(classes), ", ") + "]";
    }

    /**
     * Returns <code>true</code> if the specified class has a public method, possibly inherited, with the
     * specified name and argument types.
     */
    public static boolean isMethodPublicIn(Class<?> clazz, String method, Class<?>... args) {
        try {
            clazz.getMethod(method, args);
        } catch (final NoSuchMethodException e) {
            return false;
        }
        return true;
    }




    /**
     * Returns the annotation of the specified type on the specified method. If the method does not have it,
     * the annotation is searched on the public methods with the same signature in the superclasses.
     * Returns <code>null</code> if none is found.
     */
    public static <T extends Annotation> T getInheritedAnnotation(Method method,
            Class<T> annotationClass) {
        final T result = method.getAnnotation(annotationClass);
        if (result != null) {
            return result;
        }
        final Class<?> methodSuperClass = method.getDeclaringClass().getSuperclass();
        if (methodSuperClass != null) {
            final Method superMethod = getMethodOrNull(methodSuperClass, method.getName(),
                    method.getParameterTypes());
            if (superMethod == null) {
                return null;
            }
            return getInheritedAnnotation(superMethod, annotationClass);
        }
        return null;
    }

    /**
     * Same as {@link #getInheritedAnnotation(Method, Class)}, for the method of the specified name and argument types
     * declared in the specified class or in the nearest of its superclasses.
     */
    public static <T extends Annotation> T getInheritedAnnotation(Class<?> clazz,
                                                                  Class<T> annotationClass, String methodName,
                                                                  Class<?> ... argTypes) {
        Method method = getDeclaredMethod(clazz, methodName, argTypes);
        if (method == null) {
            if (clazz.equals(Object.class)) {
                return null;
            }
            return getInheritedAnnotation(clazz.getSuperclass(), annotationClass, methodName, argTypes);
        }
        return getInheritedAnnotation(method, annotationClass);
    }

    /**
     * Returns the fields, declared in the specified class or its superclasses, annotated with the specified
     * annotation.
     */
    public static List<Field> getDeclaredFieldsWithAnnotation(Class<?> clazz,
                                                              Class<? extends Annotation> annotationClass) {
        final List<Field> result = new LinkedList<>();
        for (final Field field : clazz.getDeclaredFields()) {
            final Object annotation = field.getAnnotation(annotationClass);
            if (annotation != null) {
                result.add(field);
            }
        }
        final Class<?> superClass = clazz.getSuperclass();
        if (superClass != null) {
            result.addAll(getDeclaredFieldsWithAnnotation(superClass, annotationClass));
        }
        return result;
    }

    /**
     * Returns the methods declared in the specified class, not in its superclasses, annotated with the specified
     * annotation.
     */
    public static List<Method> getDeclaredMethodsWithAnnotation(Class<?> clazz,
                                                              Class<? extends Annotation> annotationClass) {
        final List<Method> result = new LinkedList<>();
        for (final Method method : clazz.getDeclaredMethods()) {
            final Object annotation = method.getAnnotation(annotationClass);
            if (annotation != null) {
                result.add(method);
            }
        }
        return result;
    }

    /**
     * Returns all the fields declared in the specified class and, optionally, in its superclasses. Despite its
     * name, this method does not filter on annotations.
     */
    public static List<Field> getDeclaredFieldsWithAnnotation(Class<?> clazz, boolean includeSuperClass) {
        final List<Field> result = new LinkedList<>();
        Collections.addAll(result, clazz.getDeclaredFields());
        final Class<?> superClass = clazz.getSuperclass();
        if (superClass != null && includeSuperClass) {
            result.addAll(getDeclaredFieldsWithAnnotation(superClass, true));
        }
        return result;
    }

    /**
     * Invokes the static method of the specified name, choosing it from the types of the specified arguments.
     *
     * @param clazz The class the method is invoked on.
     * @param methodName The name of the method to invoke.
     * @param args The arguments the method is invoked with.
     * @throws IllegalArgumentException if no method or several methods match the arguments.
     */
    @SuppressWarnings("unchecked")
    public static <T> T invokeStaticMethod(Class<?> clazz, String methodName, Object... args) {
        return (T) invokeMethod(null, clazz, methodName, args);
    }

    /**
     * Invokes the instance method of the specified name, choosing it from the types of the specified arguments.
     *
     * @param instance The instance the method is invoked on.
     * @param methodName The name of the method to invoke.
     * @param args The arguments the method is invoked with.
     * @throws IllegalArgumentException if no method or several methods match the arguments.
     */
    @SuppressWarnings("unchecked")
    public static <T> T invokeInstanceMethod(Object instance, String methodName, Object... args) {
        return (T) invokeMethod(instance, null, methodName, args);
    }

    /**
     * Returns a string representation of the specified object, listing the values of the fields declared in its
     * class.
     */
    public static String toString(Object object) {
        if (object == null) {
            return "[null]";
        }
        StringBuilder b = new StringBuilder("[" + object.getClass().getName() + "    ");
        for (Field f : object.getClass().getDeclaredFields()) {
            b.append(f.getName() + "=" + getFieldValue(object, f.getName()) + " ");
        }
        b.append(']');
        return b.toString();
    }

    private static Object invokeMethod(Object target, Class<?> clazz, String methodName,
            Object... args) {
        final boolean staticMethod = target == null;
        final Class<?> effectiveClass = clazz == null ? target.getClass() : clazz;
        final String className = effectiveClass.getName();
        final Set<Method> candidates = new HashSet<>(Arrays.asList(effectiveClass
                .getMethods()));
        candidates.addAll(Arrays.asList(effectiveClass.getDeclaredMethods()));
        final Class<?>[] types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) {
            final Object arg = args[i];
            types[i] = arg == null ? null : arg.getClass();
        }
        final Set<Method> result = findMethodsCompatibleWith(staticMethod, candidates, methodName,
                types);
        if (result.isEmpty()) {
            throw new IllegalArgumentException("No " + (staticMethod ? "static" : "instance")
                    + " method found on class " + className + " for method " + methodName
                    + " and param types " + Arrays.toString(types));
        } else if (result.size() > 1) {
            throw new IllegalArgumentException("Several " + (staticMethod ? "static" : "instance")
                    + " methods match on class " + className + " for method " + methodName
                    + " and param types " + Arrays.toString(types)
                    + ". You should use method #invoke(Method, Object[] args) instead.");
        }
        final Method method = result.iterator().next();
        return invoke(target, method, args);
    }

    private static Set<Method> findMethodsCompatibleWith(boolean staticMethod, Set<Method> methods,
            String methodName, Class<?>[] argTypes) {
        final Set<Method> list = new HashSet<>(methods);
        for (final Iterator<Method> it = list.iterator(); it.hasNext();) {
            final Method method = it.next();
            if (!methodName.equals(method.getName())) {
                it.remove();
                continue;
            }
            if (argTypes.length != method.getParameterTypes().length) {
                it.remove();
                continue;
            }
            if (Modifier.isAbstract(method.getModifiers())
                    || Modifier.isStatic(method.getModifiers()) != staticMethod) {
                it.remove();
                continue;
            }
            if (!isMethodArgCompatible(method, argTypes)) {
                it.remove();
            }

        }
        return list;
    }

    private static boolean isMethodArgCompatible(Method method, Class<?>... argTypes) {
        for (int i = 0; i < argTypes.length; i++) {
            if (!isCompatible(method.getParameterTypes()[i], argTypes[i])) {
                return false;
            }
        }
        return true;
    }

    private static boolean isCompatible(Class<?> type0, Class<?> type1) {
        if (type1 == null) {
            return true;
        }
        if (type0.getName().equals(type1.getName())) {  //NOSONAR
            return true;
        }
        if (type0.isPrimitive()) {
            return isCompatible(PRIMITIVE_TO_WRAPPER.get(type0), type1);
        }
        if (type1.isPrimitive()) {
            return isCompatible(type0, PRIMITIVE_TO_WRAPPER.get(type1));
        }
        return type0.isAssignableFrom(type1);
    }

    private static final Map<Class<?>, Class<?>> PRIMITIVE_TO_WRAPPER = new HashMap<>();

    static {
        PRIMITIVE_TO_WRAPPER.put(int.class, Integer.class);
        PRIMITIVE_TO_WRAPPER.put(long.class, Long.class);
        PRIMITIVE_TO_WRAPPER.put(double.class, Double.class);
        PRIMITIVE_TO_WRAPPER.put(float.class, Float.class);
        PRIMITIVE_TO_WRAPPER.put(boolean.class, Boolean.class);
        PRIMITIVE_TO_WRAPPER.put(char.class, Character.class);
        PRIMITIVE_TO_WRAPPER.put(byte.class, Byte.class);
        PRIMITIVE_TO_WRAPPER.put(void.class, Void.class);
        PRIMITIVE_TO_WRAPPER.put(short.class, Short.class);
    }

    /**
     * Creates a dynamic proxy implementing the specified interface, delegating calls by reflection to the public
     * methods of the target object having the same signature. The target does not need to implement the
     * interface.
     */
    public static <T> T createReflectionProxy(Class<T> interfaze, Object target) {
        return (T) Proxy.newProxyInstance(
                interfaze.getClassLoader(),
                new Class[] {interfaze},
                new JkUtilsReflect.ReflectionInvocationHandler(target)
        );
    }

    /**
     * Proxy invocation handler delegating calls, by reflection, to the public methods of a target object having
     * the same signature.
     */
    public static class ReflectionInvocationHandler implements InvocationHandler {

        private final Object targetInstance;

        /**
         * Creates a handler delegating to the specified object.
         */
        public ReflectionInvocationHandler(Object targetInstance) {
            this.targetInstance = targetInstance;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            try {
                Method targetMethod = targetInstance.getClass().getMethod(method.getName(), method.getParameterTypes());
                return targetMethod.invoke(targetInstance, args);
            } catch (final IllegalArgumentException | NoSuchMethodException | IllegalAccessException |
                           InvocationTargetException e) {
                throw new RuntimeException(e);
            }
        }

    }

}
