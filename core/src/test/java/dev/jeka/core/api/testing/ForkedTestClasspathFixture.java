/*
 * Copyright 2014-2026  the original author or authors.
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

package dev.jeka.core.api.testing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Run in a forked JVM by ForkedTestClasspathTest, whose test classpath lacks ArchUnit and the class defining the
 * discovery configurer. Skipped elsewhere: the property is set by that configurer.
 */
@EnabledIfSystemProperty(named = ForkedTestClasspathTest.CALLBACK_RAN_PROP, matches = "true")
class ForkedTestClasspathFixture {

    @Test
    void buildLibrariesAreNotVisible() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("com.tngtech.archunit.ArchConfiguration"));
    }

    // Libraries define proxies in the context class loader, as Spring Data for its repositories
    @Test
    void nonPublicInterface_canBeProxiedInTheContextClassLoader() {
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        assertSame(getClass().getClassLoader(), contextClassLoader);
        Object proxy = Proxy.newProxyInstance(contextClassLoader, new Class<?>[] {NonPublic.class},
                (target, method, args) -> null);
        assertInstanceOf(NonPublic.class, proxy);
    }

    interface NonPublic {
    }

}
