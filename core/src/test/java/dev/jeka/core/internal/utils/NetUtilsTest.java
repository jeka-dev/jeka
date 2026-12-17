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

package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertTrue;

class NetUtilsTest {

    // Parallel test JVMs looking for a port at the same time got the same one, the first free of the range, and
    // the second to bind it failed.
    @Test
    void findFreePort_inRange_notAlwaysTheSame() {
        Set<Integer> ports = new HashSet<>();
        for (int i = 0; i < 20; i++) {
            int port = NetUtils.findFreePort(49152, 65535);
            assertTrue(port >= 49152 && port <= 65535, "Port out of range: " + port);
            ports.add(port);
        }
        assertTrue(ports.size() > 1, "Always the same port: " + ports);
    }

}
