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

import dev.jeka.core.api.system.JkException;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.system.JkProperties;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Path;
import java.util.List;

/**
 * Determines the default KBean of a base: the one named by the <code>--kbean</code> option (master base only),
 * otherwise by the <code>jeka.kbean.default</code> property, otherwise the first KBean found in jeka-src.
 */
// non-private for testing purpose
class DefaultKBeanResolver {

    private DefaultKBeanResolver() {
        // Not meant to be instantiated
    }

    // Replaced by 'jeka.kbean.default': still detected, to fail with a clear message
    private static final String LEGACY_KBEAN_DEFAULT_PROP = "jeka.default.kbean";


    static String get(boolean isMaster, JkProperties properties,
                      List<String> kbeanClassNames,
                      List<String> localKbeanClassNames) {
        return get(isMaster, properties, kbeanClassNames, localKbeanClassNames, List.of());
    }

    /**
     * @param classpath The classpath holding the KBean classes, read only to find a KBean by a former name.
     */
    static String get(boolean isMaster, JkProperties properties,
                      List<String> kbeanClassNames,
                      List<String> localKbeanClassNames,
                      Iterable<Path> classpath) {

        String defaultKBeanName = null;
        if (isMaster) {  // The --kbean option is only taken in account for the master base.
            defaultKBeanName = BehaviorSettings.INSTANCE.defaultKbeanName.orElse(null);
        }
        if (defaultKBeanName == null) {
            defaultKBeanName = properties.get(JkConstants.KBEAN_DEFAULT_PROP);
        }
        if (properties.get(LEGACY_KBEAN_DEFAULT_PROP) != null) {
            throw new JkException("Property '%s' is no longer supported: use '%s' instead.",
                    LEGACY_KBEAN_DEFAULT_PROP, JkConstants.KBEAN_DEFAULT_PROP);
        }
        if (StringUtils.isBlank(defaultKBeanName)) {
            return localKbeanClassNames.stream().findFirst().orElse(null);
        }
        String finalDefaultKBeanName = defaultKBeanName;
        String result = KBeanFormerNames.findClassName(kbeanClassNames, finalDefaultKBeanName, classpath)
                .orElse(null);
        if (result == null) {
            throw new JkException("Specified default KBean '%s' not found among KBeans:%n %s", defaultKBeanName,
                    String.join("\n- ", kbeanClassNames));
        } else {
            JkLog.debug("Default KBean Class Name : " + result);
        }
        return result;
    }


}
