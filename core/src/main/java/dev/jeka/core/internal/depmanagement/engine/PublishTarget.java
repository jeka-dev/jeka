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

import dev.jeka.core.api.depmanagement.JkRepo;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.file.*;

/**
 * A Maven repository to publish into. Paths are relative to the repository root, with <code>/</code> separators.
 */
interface PublishTarget {

    /**
     * Returns <code>true</code> if the file exists in the repository.
     */
    boolean exists(String path);

    /**
     * Opens the file of the repository, or returns <code>null</code> if it does not exist.
     */
    InputStream openIfExists(String path);

    /**
     * Puts the file in the repository.
     *
     * @throws IllegalStateException if the file exists and <code>overwrite</code> is <code>false</code>
     */
    void put(Path source, String path, boolean overwrite);

    /**
     * Returns where the file is, for messages.
     */
    String location(String path);

    /**
     * Returns the target of the repository: on the file system, or over HTTP.
     */
    static PublishTarget of(JkRepo repo) {
        return "file".equals(repo.getUrl().getProtocol()) ? ofFileRepo(repo) : new HttpPublishTarget(repo);
    }

    /**
     * Returns the target of a file-system repository.
     */
    static PublishTarget ofFileRepo(JkRepo repo) {
        try {
            return new FileTarget(Paths.get(repo.getUrl().toURI()));
        } catch (URISyntaxException e) {
            return new FileTarget(Paths.get(repo.getUrl().getPath()));
        }
    }

    /**
     * A repository on the file system. Files are written atomically: readers never see a partial file.
     */
    final class FileTarget implements PublishTarget {

        private final Path root;

        FileTarget(Path root) {
            this.root = root;
        }

        @Override
        public boolean exists(String path) {
            return Files.exists(root.resolve(path));
        }

        @Override
        public InputStream openIfExists(String path) {
            Path file = root.resolve(path);
            if (!Files.isRegularFile(file)) {
                return null;
            }
            try {
                return Files.newInputStream(file);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void put(Path source, String path, boolean overwrite) {
            Path target = root.resolve(path);
            if (!overwrite && Files.exists(target)) {
                throw new IllegalStateException(target + " already exists: it cannot be overwritten.");
            }
            try {
                Files.createDirectories(target.getParent());
                Path temp = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".part");
                try {
                    Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
                    moveAtomicallyIfSupported(temp, target);
                } finally {
                    Files.deleteIfExists(temp);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        private static void moveAtomicallyIfSupported(Path source, Path target) throws IOException {
            try {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }

        @Override
        public String location(String path) {
            return root.resolve(path).toString();
        }
    }

}
