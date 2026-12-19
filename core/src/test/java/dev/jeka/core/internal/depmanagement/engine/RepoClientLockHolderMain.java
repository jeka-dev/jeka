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

package dev.jeka.core.internal.depmanagement.engine;

import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;

/**
 * Holds a byte of a lock file, then waits for another one, in its own JVM, so that {@link RepoClientTest} can make
 * the system see a deadlock between processes.
 * <p>
 * Arguments: lock file, byte held, byte waited for, marker file. Prints a line once the first byte is held, and
 * writes the marker file just before releasing it.
 */
class RepoClientLockHolderMain {

    public static void main(String[] args) throws Exception {
        try (FileChannel channel = FileChannel.open(Paths.get(args[0]), StandardOpenOption.CREATE,
                StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            FileLock held = channel.lock(Long.parseLong(args[1]), 1, false);
            System.out.println("held");
            System.out.flush();
            FileLock waited = channel.lock(Long.parseLong(args[2]), 1, false);
            Files.writeString(Paths.get(args[3]), "released");
            held.release();
            waited.release();
        }
    }

}
