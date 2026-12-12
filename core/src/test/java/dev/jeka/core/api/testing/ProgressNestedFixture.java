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

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/*
 * Run by MavenLikeProgressTest: a class holding a @Nested class.
 */
class ProgressNestedFixture {

    @Test
    void outerTest() {
        // Passes
    }

    @Nested
    class Inner {

        @Test
        void innerTest1() {
            // Passes
        }

        @Test
        void innerTest2() {
            // Passes
        }

        @Test
        @Disabled("Counted as skipped in Inner")
        void innerSkipped() {
            // Not run
        }
    }

}
