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

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

/*
 * Run by ProgressBarTest: 2 class containers, and method containers (repeated test, test factory) before the
 * nested class.
 */
class ProgressBarFixture {

    @RepeatedTest(2)
    void repeated() {
        // Passes
    }

    @TestFactory
    Stream<DynamicTest> dynamicTests() {
        return Stream.of(DynamicTest.dynamicTest("dynamic", () -> { }));
    }

    @Nested
    class Inner {

        @Test
        void innerTest() {
            // Passes
        }
    }

}
