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

import dev.jeka.core.api.depmanagement.*;
import dev.jeka.core.api.depmanagement.publication.JkArtifactPublisher;
import dev.jeka.core.api.depmanagement.publication.JkIvyPublication;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.utils.JkUtilsIO;
import org.apache.ivy.core.module.descriptor.Artifact;
import org.apache.ivy.core.module.descriptor.DefaultModuleDescriptor;
import org.apache.ivy.core.module.descriptor.DependencyDescriptor;
import org.apache.ivy.core.module.descriptor.OverrideDependencyDescriptorMediator;
import org.apache.ivy.core.module.id.ModuleRevisionId;
import org.apache.ivy.plugins.matcher.ExactOrRegexpPatternMatcher;

import java.io.PrintStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static dev.jeka.core.api.depmanagement.embedded.ivy.IvyTranslatorToConfiguration.toMasterConfigurations;
import static dev.jeka.core.api.depmanagement.embedded.ivy.IvyTranslatorToDependency.*;

/**
 * Creates the Ivy module descriptors used to resolve dependencies and to publish modules.
 */
class IvyTranslatorToModuleDescriptor {

    private IvyTranslatorToModuleDescriptor() {
        // Not meant to be instantiated
    }

    static DefaultModuleDescriptor toResolveModuleDescriptor(JkCoordinate coordinate,
                                                             JkQualifiedDependencySet dependencies) {
        final ModuleRevisionId thisModuleRevisionId = ModuleRevisionId.newInstance(
                coordinate.getModuleId().getGroup(),
                coordinate.getModuleId().getName(),
                coordinate.getVersion().getValue());
        final DefaultModuleDescriptor result = newDefaultModuleDescriptor(thisModuleRevisionId);

        // Add configurations
        toMasterConfigurations(dependencies).forEach(configuration -> result.addConfiguration(configuration));

        // Add dependencies
        toDependencyDescriptors(dependencies).forEach(dep -> IvyTranslatorToDependency.bind(result, dep));

        // Add global exclusions
        dependencies.getGlobalExclusions().stream().map(exclusion -> toExcludeRule(exclusion,
                result.getConfigurationsNames()))
                .forEach(excludeRule -> result.addExcludeRule(excludeRule));

        // Collect modules for which the user explicitly declared a version.
        // The BOM mediator must not override these — direct declarations beat BOM (Maven semantics).
        Set<JkModuleId> explicitlyVersioned = dependencies.getEntries().stream()
                .map(JkQualifiedDependency::getDependency)
                .filter(dep -> dep instanceof JkCoordinateDependency)
                .map(dep -> ((JkCoordinateDependency) dep).getCoordinate())
                .filter(coord -> !coord.getVersion().isUnspecified())
                .map(JkCoordinate::getModuleId)
                .collect(Collectors.toSet());

        // Add version overwrites for transitive dependencies
        JkVersionProvider versionProvider = dependencies.getVersionProvider();
        for (final JkModuleId jkModuleId : versionProvider.getModuleIds()) {
            if (jkModuleId.toColonNotation().contains("${")) {
                throw new IllegalStateException("Invalid module id " + jkModuleId.toColonNotation());
            }

            final JkVersion version = versionProvider.getVersionOf(jkModuleId);
            result.addDependencyDescriptorMediator(toModuleId(jkModuleId),
                    ExactOrRegexpPatternMatcher.INSTANCE,
                    new FallbackVersionMediator(version.getValue(), explicitlyVersioned));

        }
        return result;
    }

    static DefaultModuleDescriptor toMavenPublishModuleDescriptor(JkCoordinate coordinate,
                                                                  JkDependencySet dependencies,
                                                                  JkArtifactPublisher artifactPublisher) {
        List<JkQualifiedDependency> qualifiedDependencies = dependencies.getEntries().stream()
                .filter(JkCoordinateDependency.class::isInstance)
                .map(JkCoordinateDependency.class::cast)
                .map(dep -> {
                    JkTransitivity transitivity = dep.getTransitivity();
                    String qualifier = JkTransitivity.COMPILE.equals(transitivity) ? "compile" : "runtime";
                    return JkQualifiedDependency.of(qualifier, dep);
                })
                .collect(Collectors.toList());
        DefaultModuleDescriptor result = toResolveModuleDescriptor(coordinate,
                JkQualifiedDependencySet.of(qualifiedDependencies));
        Map<String, Artifact> artifactMap = IvyTranslatorToArtifact.toMavenArtifacts(coordinate, artifactPublisher);
        IvyTranslatorToArtifact.bind(result, artifactMap);
        return result;
    }

    static DefaultModuleDescriptor toIvyPublishModuleDescriptor(JkCoordinate coordinate,
                                                                JkQualifiedDependencySet dependencies,
                                                                List<JkIvyPublication.JkIvyPublishedArtifact> publishedArtifacts) {
        DefaultModuleDescriptor result = toResolveModuleDescriptor(coordinate, dependencies);
        List<IvyTranslatorToArtifact.ArtifactAndConfigurations> artifactAndConfigurationsList =
            IvyTranslatorToArtifact.toIvyArtifacts(coordinate, publishedArtifacts);
        IvyTranslatorToArtifact.bind(result, artifactAndConfigurationsList);
        return result;
    }

    private static DefaultModuleDescriptor newDefaultModuleDescriptor(ModuleRevisionId moduleRevisionId) {
        JkLog.Verbosity verbosity = JkLog.verbosity();
        if (!JkLog.isVerbose()) {  // Avoid internal ivy system.output emitted on DefaultModuleDescriptor constructor
            PrintStream previous = System.out;
            System.setOut(JkUtilsIO.nopPrintStream());
            try {
                return new DefaultModuleDescriptor(moduleRevisionId, "integration", null);
            } finally {
                System.setOut(previous);
                JkLog.setVerbosity(verbosity);
            }
        } else {
            return new DefaultModuleDescriptor(moduleRevisionId, "integration", null);
        }
    }

    private static class FallbackVersionMediator extends OverrideDependencyDescriptorMediator {

        private final Set<JkModuleId> explicitlyVersioned;

        public FallbackVersionMediator(String version, Set<JkModuleId> explicitlyVersioned) {
            super(null, version);
            this.explicitlyVersioned = explicitlyVersioned;
        }

        @Override
        public DependencyDescriptor mediate(DependencyDescriptor dd) {
            ModuleRevisionId mrid = dd.getDependencyRevisionId();
            String fallbackVersion = getVersion();

            // Direct declarations beat BOM (Maven semantics): never override a version the
            // user pinned explicitly in their own dependency list.
            JkModuleId moduleId = JkModuleId.of(mrid.getOrganisation(), mrid.getName());
            if (explicitlyVersioned.contains(moduleId)) {
                return dd;
            }

            if (fallbackVersion == null || fallbackVersion.equals(mrid.getRevision())) {
                return dd;
            }

            return dd.clone(ModuleRevisionId.newInstance(mrid.getOrganisation(), mrid.getName(),
                    null, fallbackVersion, mrid.getQualifiedExtraAttributes()));
        }
    }


}
