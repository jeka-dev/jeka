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
 * Marks a static KBean method that pre-initializes another KBean.
 * <p>
 * The method must be static and take exactly one parameter: the KBean to pre-initialize, whose type is a
 * <code>KBean</code> subclass. It runs after the pre-initialized KBean is instantiated, but before properties
 * and command-line arguments are injected into it, so it can set default values that users can still override.
 * <p>
 * To be detected, the method must be declared in a KBean class involved in the initialization phase
 * (a KBean activated with an <code>@myKBean=</code> property, present on the command line, or the default KBean).
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.METHOD })
public @interface JkPreInit {

}
