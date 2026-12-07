/*
 * Copyright 2014-2024  the original author or authors.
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

package dev.jeka.core.api.depmanagement.embedded.ivy;

import dev.jeka.core.api.depmanagement.JkRepoSet;
import dev.jeka.core.api.depmanagement.publication.JkInternalPublisher;

import java.nio.file.Path;

/**
 * Creates the Ivy publisher. This class is only used through reflection: please do not remove.
 */
final class IvyInternalPublisherFactory {

    private IvyInternalPublisherFactory() {
        // Not meant to be instantiated
    }

    /*
     * This method is only invoked by reflection. Please do not remove.
     */
    static JkInternalPublisher of(JkRepoSet publishRepos, Path artifactDir) {
        return IvyInternalPublisher.of(publishRepos, artifactDir);
    }

}
