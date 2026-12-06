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
 * Injects a KBean, or a {@link JkRunbase}, into the annotated field of a KBean.
 * <ul>
 *     <li>With no value, the field receives the KBean of the field type from the same runbase. This KBean is
 *     initialized before the KBean declaring the field.</li>
 *     <li>With a value, the field receives the KBean of the field type from the runbase located at this path,
 *     relative to the current base directory.</li>
 *     <li>When the field type is {@link JkRunbase}, the field receives the runbase located at the specified path.</li>
 * </ul>
 *
 * Example:
 * <pre><code>
 * public class FatJarBuild extends KBean {
 *
 *     &#64;JkInject
 *     ProjectKBean projectKBean;
 *
 *     &#64;JkInject("../anotherJekaProject")
 *     private AClassicBuild sampleBuild;
 *
 *     ...
 * </code></pre>
 *
 *
 * @author Jerome Angibaud
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD})
public @interface JkInject {

    /** The path of the runbase to inject from, relative to the current base directory. Empty for the current runbase. */
    String value() default "";

}
