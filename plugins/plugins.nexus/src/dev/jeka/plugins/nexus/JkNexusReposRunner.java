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

package dev.jeka.plugins.nexus;import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.api.system.JkLog;


class JkNexusReposRunner {

    public static void main(String ... args) {
        JkLog.setDecorator(JkLog.Style.INDENT);
        JkRepo repo = JkRepo.of(JkRepo.MAVEN_OSSRH_DEPLOY_RELEASE)
                .setCredentials("djeang", System.getenv("jiraPwd"), "Sonatype Nexus Repository Manager");
        JkNexusRepos.ofRepo(repo).closeAndRelease();
    }

}