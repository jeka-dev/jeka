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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.fail;

/*
 * Run by TestRetryTest, which sets the property: skipped elsewhere.
 */
@EnabledIfSystemProperty(named = TestRetryTest.MARKER_PROP, matches = ".+")
class TestRetryFixture {

    @Test
    void passes() {
        // Passes
    }

    // Fails the first time, passes after: the marker file survives the JVM, so this works in forks too
    @Test
    void flaky() throws IOException {
        Path marker = Paths.get(System.getProperty(TestRetryTest.MARKER_PROP));
        if (!Files.exists(marker)) {
            Files.createFile(marker);
            fail("First run of the flaky test");
        }
    }

    @Test
    void broken() {
        fail("Always fails");
    }

}
