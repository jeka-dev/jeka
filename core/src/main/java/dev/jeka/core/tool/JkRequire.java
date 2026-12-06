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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a method that computes, at runtime, a KBean required by the KBean declaring the method.
 * The required KBean is initialized before the declaring one.
 * <p>
 * The method must be static, take one argument of type {@link JkRunbase},
 * and return a <code>Class&lt;? extends KBean&gt;</code>, or <code>null</code> to require nothing.
 * A class can declare several such methods.
 *
 * <p>Example:</p>
 *
 * <pre><code>
 *       &#64;JkRequire
 *       private static Class&lt;? extends KBean&gt; require(JkRunbase runbase) {
 *           return runbase.getBuildableKBeanClass();
 *       }
 * </code></pre>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface JkRequire {

    /**
     * Not used by the engine: the required KBean is the class returned by the annotated method.
     */
    Class<? extends KBean>[] value() default {};
}
