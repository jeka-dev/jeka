/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.jeka.core.api.tooling.docker;

import dev.jeka.core.api.depmanagement.JkRepoSet;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class JkDockerBuildApi012Test {

    @Test
    void setExposedPorts_replacesThePorts() {
        JkDockerBuild build = JkDockerBuild.of().setExposedPorts(8080, 9090);
        assertEquals(List.of(8080, 9090), build.getExposedPorts());
        build.setExposedPorts(1234);
        assertEquals(List.of(1234), build.getExposedPorts());
    }

    @Test
    void setDownloadMavenRepos_keepsTheJvmBuildType() {
        JkRepoSet repos = JkRepoSet.ofLocal();
        JkDockerJvmBuild build = JkDockerJvmBuild.of().setDownloadMavenRepos(repos).setMainClass("Main");
        assertSame(repos, build.getDownloadMavenRepos());
    }
}
