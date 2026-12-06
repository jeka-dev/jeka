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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
/**
 * Marks a KBean instance method that post-initializes another KBean.
 * <p>
 * The method must not be static and must take exactly one parameter: the KBean to post-initialize, whose type
 * is a <code>KBean</code> subclass. It runs once the KBeans of the runbase are initialized, i.e. after
 * properties and command-line arguments are injected and <code>init()</code> methods are run, so it can
 * configure the other KBean from its final state.
 * <p>
 * To be detected, the method must be declared in a KBean class involved in the initialization phase.
 * <p>
 * When declared with <code>required = true</code>, the JeKa engine initializes the post-initialized KBean
 * before the KBean declaring the annotated method.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.METHOD })
public @interface JkPostInit {

    /**
     * If <code>true</code>, the post-initialized KBean is always initialized, before the KBean declaring the
     * annotated method. Otherwise, the method runs only if the post-initialized KBean is initialized anyway.
     */
    boolean required() default false;

}
