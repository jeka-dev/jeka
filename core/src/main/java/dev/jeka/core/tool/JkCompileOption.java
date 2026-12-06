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

import java.lang.annotation.*;

/**
 * Adds options to the compiler of the jeka-src classes.
 * This annotation is repeatable; each one usually holds one option, with its value if any:
 * <pre><code>
 * &#64;JkCompileOption("-deprecation")
 * &#64;JkCompileOption({"-processorPath", "/foo/bar"})
 * </code></pre>
 *
 * @author Jerome Angibaud
 */
@Retention(RetentionPolicy.SOURCE)
@Target(ElementType.TYPE)
@Repeatable(JkCompileOption.JkCompileOptions.class)
public @interface JkCompileOption {

    /**
     * The compiler option, followed by its value if it takes one (as <code>{"-processorPath", "/foo/bar"}</code>).
     */
    String[] value();


    /**
     * Repeatable container.
     */
    @Target(ElementType.TYPE)
    @interface JkCompileOptions {

        /**
         * The repeated {@link JkCompileOption} annotations.
         */
        JkCompileOption[] value();
    }

}