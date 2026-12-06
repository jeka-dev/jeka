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

package dev.jeka.core.api.depmanagement;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

/**
 * Marks a parameter, method or field whose value is a dependency coordinate, so IDE plugins can suggest
 * coordinates and versions.
 */
@Target({ElementType.PARAMETER, ElementType.METHOD, ElementType.FIELD})
public @interface JkDepSuggest {

    /**
     * A query narrowing the suggestions, such as "com.google.guava:guava-".
     * <p>
     * An arbitrary list of values can also be specified as a comma-separated string,
     * combined with {@code versionOnly=true}.
     * <p>
     * Example:
     * <pre><code>
     * {@literal @}JkDepSuggest(versionOnly = true, hint = "choice 1,choice 2,choice 3")
     * {@literal @}JkDepSuggest(versionOnly = true, hint = "com.google.guava:guava-core:")
     * {@literal @}JkDepSuggest(hint = "com.google.guava:guava-core:")
     * </code></pre>
     */
    @JkDepSuggest
    String hint() default "";

    /**
     * If <code>true</code>, only versions are suggested. It must then be used along with {@link #hint()},
     * specifying a complete group and name, as <i>com.google.guava:guava:</i>.
     */
    boolean versionOnly() default false;
}
