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

import java.nio.file.Paths;

/**
 * Fetches one artifact in its own JVM, so that {@link RepoClientTest} can check the locking between processes.
 * <p>
 * Arguments: repository URL, cache directory, group, artifact, version. Exits with 0 if the artifact is fetched.
 */
class RepoClientFetchMain {

    public static void main(String[] args) {
        RepoClient client = new RepoClient(JkRepo.of(args[0]).toSet(), Paths.get(args[1]));
        RepoClient.Fetch fetch = client.fetch(new ArtifactRef(args[2], args[3], args[4], null, "jar"));
        if (!fetch.found()) {
            System.err.println(fetch.failureReport());
            System.exit(1);
        }
        System.exit(0);
    }

}
