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
 * Fetches one artifact in its own JVM, then tells if the HTTP client was created, so that {@link RepoClientTest}
 * can check that a file found in the cache does not create it, and that it is shut down when the JVM exits.
 * <p>
 * Arguments: repository URL, cache directory, group, artifact, version. Exits with 0 if the artifact is fetched.
 */
class RepoClientHttpClientMain {

    public static void main(String[] args) throws InterruptedException {
        RepoClient client = new RepoClient(JkRepo.of(args[0]).toSet(), Paths.get(args[1]));
        RepoClient.Fetch fetch = client.fetch(new ArtifactRef(args[2], args[3], args[4], null, "jar"));
        if (!fetch.found()) {
            System.err.println(fetch.failureReport());
            System.exit(1);
        }
        boolean created = RepoClient.isHttpClientCreated();
        System.out.println("created=" + created);
        System.out.println("selectorThreads=" + selectorThreadCount());
        if (created) {
            // Runs the shutdown hook now, to see its effect
            Thread shutdownHook = RepoClient.HttpClientHolder.SHUTDOWN_HOOK;
            System.out.println("shutdownHookRegistered=" + Runtime.getRuntime().removeShutdownHook(shutdownHook));
            shutdownHook.run();
            long deadline = System.nanoTime() + 20_000_000_000L;
            while (selectorThreadCount() > 0 && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
            System.out.println("selectorThreadsAfterShutdownHook=" + selectorThreadCount());
        }
        System.exit(0);
    }

    // The thread polling the sockets of a java.net.http.HttpClient, named as 'HttpClient-1-SelectorManager'
    private static long selectorThreadCount() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith("HttpClient-"))
                .filter(thread -> thread.getName().endsWith("SelectorManager"))
                .count();
    }

}
