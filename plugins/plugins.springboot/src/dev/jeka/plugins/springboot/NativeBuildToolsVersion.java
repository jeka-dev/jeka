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

package dev.jeka.plugins.springboot;

import dev.jeka.core.api.depmanagement.JkCoordinate;
import dev.jeka.core.api.depmanagement.JkCoordinateFileProxy;
import dev.jeka.core.api.depmanagement.JkModuleId;
import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.JkVersionProvider;
import dev.jeka.core.api.project.JkBuildable;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.tooling.maven.Pom;
import dev.jeka.core.internal.utils.StringUtils;

import java.nio.file.Path;

/*
 * Finds the version of the GraalVM Native Build Tools that the Spring Boot version of an app manages: the Maven
 * and Gradle plugins apply the reachability metadata repository of their own version, so this version makes JeKa
 * apply the same metadata as them.
 */
final class NativeBuildToolsVersion {

    static final String PROPERTY = "native-build-tools-plugin.version";

    private static final JkModuleId BOM = JkModuleId.of("org.springframework.boot:spring-boot-dependencies");

    private static final JkModuleId SPRING_BOOT = JkModuleId.of("org.springframework.boot:spring-boot");

    private NativeBuildToolsVersion() {
    }

    // Returns null if the Spring Boot version or the property can't be found
    static String of(JkBuildable buildable) {
        try {
            String springbootVersion = springbootVersion(buildable);
            if (springbootVersion == null) {
                JkLog.verbose("Spring Boot version not found: the default reachability metadata repository is used.");
                return null;
            }
            JkCoordinate bom = JkCoordinate.of(BOM.toColonNotation() + ":" + springbootVersion + "@pom");
            Path pomFile = JkCoordinateFileProxy.of(buildable.getDependencyResolver().getRepos(), bom).get();
            String result = fromBomPom(pomFile);
            String bomName = BOM.toColonNotation() + ":" + springbootVersion;
            if (result == null) {
                JkLog.verbose("No %s property in %s: the default reachability metadata repository is used.",
                        PROPERTY, bomName);
            } else {
                JkLog.verbose("Use reachability metadata repository %s, the Native Build Tools version of %s.",
                        result, bomName);
            }
            return result;
        } catch (RuntimeException e) {
            JkLog.verbose("Cannot read the Native Build Tools version of the Spring Boot BOM: %s", e.getMessage());
            return null;
        }
    }

    // The property is declared in the BOM itself, which has no parent
    static String fromBomPom(Path pomFile) {
        String value = Pom.of(pomFile).getProperties().get(PROPERTY);
        return StringUtils.isBlank(value) ? null : value.trim();
    }

    // The version of the Spring Boot BOM, otherwise the resolved version of spring-boot
    private static String springbootVersion(JkBuildable buildable) {
        JkVersionProvider versionProvider = buildable.getRuntimesDependencies().getVersionProvider();
        String bomVersion = versionProvider.getBoms().stream()
                .filter(coordinate -> BOM.equals(coordinate.getModuleId()))
                .map(coordinate -> coordinate.getVersion().getValue())
                .findFirst().orElse(null);
        if (bomVersion != null) {
            return bomVersion;
        }
        return buildable.resolveRuntimeDependencies().getDependencyTree().getDescendantModuleCoordinates().stream()
                .filter(coordinate -> SPRING_BOOT.equals(coordinate.getModuleId()))
                .map(JkCoordinate::getVersion)
                .map(JkVersion::getValue)
                .findFirst().orElse(null);
    }

}
