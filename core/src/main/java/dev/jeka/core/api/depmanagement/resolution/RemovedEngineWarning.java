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

package dev.jeka.core.api.depmanagement.resolution;

import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;

import java.util.concurrent.atomic.AtomicBoolean;

import static dev.jeka.core.api.depmanagement.resolution.JkInternalDependencyResolver.ENGINE_PROPERTY;

// Warns once per JVM when the property selects another engine than the native one, now the only one
final class RemovedEngineWarning {

    private static final AtomicBoolean WARNED = new AtomicBoolean();

    private RemovedEngineWarning() {
    }

    static void warnIfIvySelected() {
        String engine = JkProperties.ofStandardProperties().get(ENGINE_PROPERTY);
        if (engine != null && !engine.isBlank() && !"native".equalsIgnoreCase(engine.trim())
                && WARNED.compareAndSet(false, true)) {
            JkLog.warn("The Ivy dependency engine has been removed: property %s=%s is ignored.",
                    ENGINE_PROPERTY, engine.trim());
        }
    }
}
