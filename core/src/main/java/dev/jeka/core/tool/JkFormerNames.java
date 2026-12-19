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
 * Names a KBean had before being renamed, so that builds using them keep working.
 * <p>
 * A former name is accepted wherever the KBean name is: on the command line (<code>nodeJs: build</code>), in
 * properties (<code>@nodeJs.nodeVersion=24</code>, <code>@nodeJs=on</code>) and as default KBean
 * (<code>jeka.kbean.default=nodeJs</code>). JeKa then logs a warning naming the current name. Former names don't
 * appear in <code>--doc</code>, and a current name of another KBean takes precedence over them.
 * <p>
 * Keep a former name for a few releases, then remove it.
 *
 * <pre>{@code
 * @JkFormerNames("nodeJs")
 * public class NodejsKBean extends KBean { ... }
 * }</pre>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
@Documented
public @interface JkFormerNames {

    /**
     * The former names of the KBean, as used on the command line (e.g. <code>nodeJs</code>).
     */
    String[] value();

}
