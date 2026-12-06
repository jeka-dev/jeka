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

package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.system.JkLocator;
import dev.jeka.core.api.utils.JkUtilsAssert;
import dev.jeka.core.api.utils.JkUtilsString;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static dev.jeka.core.api.utils.JkUtilsString.blankToNull;
import static dev.jeka.core.api.utils.JkUtilsString.nullToEmpty;

/**
 * Identifies one or more binary artifacts of a module: a module id, a version and an artifact specification
 * (classifiers and type).<p>
 *
 * The string notation accepts the following patterns:
 * <ul>
 *   <li><code>group:name</code></li>
 *   <li><code>group:name:version</code></li>
 *   <li><code>group:name:version@pom</code> (a BOM)</li>
 *   <li><code>group:name:classifier(s):version</code></li>
 *   <li><code>group:name:classifier(s):type:version</code></li>
 *   <li><code>group:name:classifier(s):type:</code> (unspecified version)</li>
 * </ul>
 *
 * <p><b>Notes:</b></p>
 * <ul>
 *   <li>Classifiers can be a single classifier or a comma-separated list (e.g., <i>linux,mac</i>). In this case,
 *   the coordinate stands for several artifacts.</li>
 *   <li>The empty string represents the default classifier.</li>
 *   <li>A missing version means the version is unspecified: it is then expected to be given by a
 *   {@link JkVersionProvider}.</li>
 *   <li>The version <code>'+'</code> selects the highest available version.</li>
 * </ul>
 */
public final class JkCoordinate {

    private static final String AT_POM = "@pom";

    private static final String ERROR_MESSAGE = "Coordinate specification '%s' is not correct. Should be one of \n" +
            "  group:name \n" +
            "  group:name:version \n" +
            "  group:name:classifiers:version \n" +
            "  group:name:classifiers:extension:version \n" +
            "  group:name:classifiers:extension: \n" +
            "  group:name:version@pom \n" +
            "where classifiers can be a coma separated list of classifier.";

    private final JkModuleId moduleId;

    private final JkVersion version;

    private final JkArtifactSpecification artifactSpecification;

    private JkCoordinate(JkModuleId moduleId, JkVersion version,
                         JkArtifactSpecification artifactSpecification) {
        JkUtilsAssert.argument(moduleId != null, "module cannot be null.");
        JkUtilsAssert.argument(version != null, version + " version cannot be null.");
        JkUtilsAssert.argument(artifactSpecification != null, moduleId + " artifactSpecification cannot be null.");
        this.moduleId = moduleId;
        this.version = version;
        this.artifactSpecification = artifactSpecification;
    }

    /**
     * Creates a {@link JkCoordinate} for the main artifact of the specified module, with an unspecified version.
     */
    @SuppressWarnings("unchecked")
    public static JkCoordinate of(JkModuleId jkModuleId) {
        return of(jkModuleId, JkVersion.UNSPECIFIED);
    }

    /**
     * Creates a {@link JkCoordinate} for the main artifact of the specified module and version.
     */
    @SuppressWarnings("unchecked")
    public static JkCoordinate of(JkModuleId jkModuleId, JkVersion version) {
        return new JkCoordinate(jkModuleId, version, JkArtifactSpecification.MAIN);
    }

    /**
     * Creates a {@link JkCoordinate} for the main artifact of the specified module and version (or version range).
     */
    @SuppressWarnings("unchecked")
    public static JkCoordinate of(JkModuleId jkModuleId, String version) {
        return jkModuleId.toCoordinate(version);
    }

    /**
     * Creates a {@link JkCoordinate} for the main artifact of the specified group, name and version
     * (or version range). The version can be any string accepted by
     * {@link JkVersion#of(String)}.
     */
    public static JkCoordinate of(String group, String name, String version) {
        return of(JkModuleId.of(group, name), JkVersion.of(version));
    }

    /**
     * Creates a {@link JkCoordinate} from its string notation (see the class description for the accepted patterns).
     *
     * @param coordinate The coordinate notation. It can contain <code>%s</code> placeholders, replaced by
     *                   <code>tokens</code> as with {@link String#format(String, Object...)}.
     * @throws IllegalArgumentException if the coordinate does not match any accepted pattern.
     */
    public static JkCoordinate of(@JkDepSuggest String coordinate, Object...tokens) {
        String formattedCoordinate = String.format(coordinate, tokens);
        boolean isAtPom = formattedCoordinate.endsWith(AT_POM);
        if (isAtPom) {
            formattedCoordinate = JkUtilsString.substringBeforeLast(formattedCoordinate, AT_POM);
        }
        final String[] strings = formattedCoordinate.split( ":");
        JkUtilsAssert.argument(isCoordinateDescription(formattedCoordinate), ERROR_MESSAGE, formattedCoordinate);
        int separatorCount = JkUtilsString.countOccurrence(formattedCoordinate, ':');
        JkCoordinate result;
        try {
            result = ofParts(strings, separatorCount, isAtPom);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(String.format(ERROR_MESSAGE, formattedCoordinate), e);
        }
        if (result == null) {
            throw new IllegalArgumentException(String.format(ERROR_MESSAGE, formattedCoordinate));
        }
        return result;
    }

    // Returns null if the parts don't match a known coordinate format
    private static JkCoordinate ofParts(String[] strings, int separatorCount, boolean isAtPom) {
        final JkModuleId jkModuleId = JkModuleId.of(strings[0], strings[1]);
        if (separatorCount == 1 && strings.length == 2) {
            return of(jkModuleId, JkVersion.UNSPECIFIED);
        }
        if (separatorCount == 2 && strings.length == 3) {
            JkCoordinate result = of(jkModuleId, JkVersion.of(strings[2]));
            return isAtPom ? result.withClassifierAndType(null, "pom") : result;
        }
        if (separatorCount == 3 && strings.length == 4) {
            return of(jkModuleId, JkVersion.of(strings[3])).withClassifiers(blankToNull(strings[2]));
        }
        if (separatorCount != 4) {
            return null;
        }
        if (strings.length == 3) {
            return of(jkModuleId, JkVersion.UNSPECIFIED).withClassifierAndType(blankToNull(strings[2]), null);
        }
        if (strings.length == 4) {
            return of(jkModuleId, JkVersion.UNSPECIFIED).withClassifierAndType(blankToNull(strings[2]),
                    blankToNull(strings[3]));
        }
        if (strings.length == 5) {
            return of(jkModuleId, JkVersion.of(strings[4])).withClassifierAndType(blankToNull(strings[2])
                    , blankToNull(strings[3]));
        }
        return null;
    }

    /**
     * Returns <code>true</code> if this coordinate stands for the main artifact of the module. Only such
     * dependencies bring their transitive dependencies by default.
     */
    public boolean isTransitiveByDefault() {
        return JkArtifactSpecification.MAIN.equals(artifactSpecification);
    }

    /**
     * Returns <code>true</code> if the specified string looks like a coordinate: 2 to 5 parts separated with ':'
     * and no space.
     */
    public static boolean isCoordinateDescription(String candidate) {
        final String[] strings = candidate.split( ":");
        return strings.length >= 2 && strings.length <= 5 && !candidate.contains(" ");
    }

    /**
     * Returns the module id of this coordinate.
     */
    public JkModuleId getModuleId() {
        return moduleId;
    }

    /**
     * Returns the version of this coordinate.
     */
    public JkVersion getVersion() {
        return version;
    }

    /**
     * Returns <code>true</code> if the version of this coordinate is not specified.
     */
    public boolean hasUnspecifiedVersion() {
        return this.version.isUnspecified();
    }

    /**
     * Returns a copy of this coordinate with the specified version. Returns this object if the specified version
     * is <code>null</code>.
     */
    public JkCoordinate withVersion(JkVersion version) {
        if (version == null) {
            return this;
        }
        return new JkCoordinate(moduleId, version, artifactSpecification);
    }

    /**
     * Same as {@link #withVersion(JkVersion)} but taking the version as a string.
     */
    public JkCoordinate withVersion(String version) {
        if (version == null) {
            return this;
        }
        return withVersion(JkVersion.of(version));
    }

    /**
     * Returns a copy of this coordinate with the specified classifiers and no type.
     *
     * @see #withClassifierAndType(String, String)
     */
    public JkCoordinate withClassifiers(String classifier) {
        return withClassifierAndType(classifier, null);
    }

    /**
     * Returns a copy of this coordinate with the specified classifiers and type as artifact specification.
     *
     * @param classifiers Classifiers separated with ','. For example, 'linux,mac' stands for the
     *                    linux and mac classifiers, and ',mac' for the default classifier plus the
     *                    mac classifier.
     */
    public JkCoordinate withClassifierAndType(String classifiers, String type) {
        return new JkCoordinate(moduleId, version, JkArtifactSpecification.of(classifiers, type));
    }

    /**
     * Returns a copy of this coordinate with the specified type, keeping the current classifiers.
     */
    public JkCoordinate withType(String type) {
        return new JkCoordinate(moduleId, version,
                JkArtifactSpecification.of(this.artifactSpecification.classifier, type));
    }

    /**
     * Returns a copy of this coordinate with the specified classifier and no type.
     *
     * @see #withClassifierAndType(String, String)
     */
    public JkCoordinate withClassifier(String classifier) {
        return withClassifierAndType(classifier, null);
    }


    /**
     * Returns the {@link JkArtifactSpecification} of this coordinate.
     */
    public JkArtifactSpecification getArtifactSpecification() {
        return this.artifactSpecification;
    }

    /**
     * Returns <code>true</code> if this coordinate stands for a BOM, i.e. its type is <i>pom</i>.
     */
    public boolean isBom() {
        return artifactSpecification.type != null && artifactSpecification.type.equalsIgnoreCase("pom");
    }


    @Override
    public String toString() {
        StringBuilder result = new StringBuilder(moduleId.toString());
        if (JkArtifactSpecification.MAIN.equals(artifactSpecification)) {
            if (JkVersion.UNSPECIFIED.equals(version)) {
                return result.toString();
            }
            return result.append(":").append(version.getValue()).toString();
        }
        result.append(":").append(artifactSpecification).append(":");
        result.append(this.hasUnspecifiedVersion() ? "" : version.getValue());
        return result.toString();
    }


    /**
     * Specifies which artifacts of a module a coordinate stands for. By default, a coordinate stands for the main
     * artifact of the module, but it can stand for other artifacts instead, or in addition, using classifiers
     * and a type.
     */
    public static class JkArtifactSpecification {

        /** Stands for the main artifact */
        public static final JkArtifactSpecification MAIN = new JkArtifactSpecification(null, null);

        private final String classifier;

        private final String type;

        private JkArtifactSpecification (String classifier, String type) {
            this.classifier = classifier;
            this.type = type;
        }

        /**
         * Creates an artifact specification. Blank values are taken as <code>null</code>.
         *
         * @param classifier A classifier or a comma-separated list of classifiers.
         * @param type The artifact type (e.g. <i>jar</i>, <i>pom</i>), or <code>null</code> for the default one.
         */
        public static JkArtifactSpecification of(String classifier, String type) {
            return new JkArtifactSpecification(JkUtilsString.blankToNull(classifier),
                    JkUtilsString.blankToNull(type));
        }

        /**
         * Returns the classifier(s) as declared, possibly a comma-separated list, or <code>null</code>.
         */
        public String getClassifier() {
            return classifier;
        }

        /**
         * Returns the list of classifiers. An empty string stands for the default classifier.
         */
        public List<String> getClassifiers() {
            return Arrays.asList(JkUtilsString.nullToEmpty(classifier).split(",")).stream()
                    .map(String::trim)
                    .collect(Collectors.toList());
        }

        /**
         * Returns the type, or <code>null</code> for the default one.
         */
        public String getType() {
            return type;
        }

        /**
         * Returns a copy of this specification with the specified classifier added.
         */
        public JkArtifactSpecification withAdditionalClassifier(String classifier) {
            String newClassifier = JkUtilsString.nullToEmpty(this.classifier) + "," + classifier.trim();
            return JkArtifactSpecification.of(newClassifier, type);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;

            JkArtifactSpecification that = (JkArtifactSpecification) o;

            if (!Objects.equals(classifier, that.classifier)) return false;
            return Objects.equals(type, that.type);
        }

        @Override
        public int hashCode() {
            int result = classifier != null ? classifier.hashCode() : 0;
            result = 31 * result + (type != null ? type.hashCode() : 0);
            return result;
        }

        @Override
        public String toString() {
            return nullToEmpty(this.classifier) + ":" + nullToEmpty(this.type);
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;

        JkCoordinate that = (JkCoordinate) o;
        if (!moduleId.equals(that.moduleId)) return false;
        if (!version.equals(that.version)) return false;
        return  artifactSpecification.equals(that.artifactSpecification);
    }

    @Override
    public int hashCode() {
        int result = moduleId.hashCode();
        result = 31 * result + version.hashCode();
        result = 31 * result + artifactSpecification.hashCode();
        return result;
    }

    /**
     * Returns the location of this artifact in the JeKa repository cache.
     */
    public Path cachePath() {
        String moduleName = this.moduleId.getName();
        JkCoordinate.JkArtifactSpecification artSpec = !this.getArtifactSpecification().equals(JkArtifactSpecification.MAIN) ?
                this.artifactSpecification
                : JkArtifactSpecification.of("", "jar");
        String type = JkUtilsString.isBlank(artSpec.getType()) ? "jar" : artSpec.getType();
        String fileName = cacheFileName();
        Path path = JkLocator.getJekaRepositoryCache()
                .resolve(this.moduleId.getGroup())
                .resolve(moduleName)
                .resolve(type + "s")
                .resolve(fileName);
        return path;
    }

    /**
     * Returns the file name of this artifact in the JeKa repository cache, as <i>name-version[-classifier].type</i>.
     */
    public String cacheFileName() {
        String moduleName = this.moduleId.getName();
        JkCoordinate.JkArtifactSpecification artSpec = !this.getArtifactSpecification().equals(JkArtifactSpecification.MAIN) ?
                this.artifactSpecification
                : JkArtifactSpecification.of("", "jar");
        String type = JkUtilsString.isBlank(artSpec.getType()) ? "jar" : artSpec.getType();
        String classifierElement = JkUtilsString.isBlank(artSpec.getClassifier()) ? "" : "-" + artSpec.getClassifier();
        return moduleName + "-" + this.getVersion() + classifierElement + "." + type;
    }

    /**
     * Returns this coordinate with the version selected between its own and the specified one.
     * A specified version wins over an unspecified one, and a release over a snapshot. Otherwise, the
     * strategy decides.
     *
     * @throws IllegalStateException if the strategy is {@link ConflictStrategy#FAIL} and the versions differ.
     */
    public JkCoordinate resolveConflict(JkVersion other, ConflictStrategy strategy) {
        if (version.isUnspecified()) {
            return withVersion(other);
        }
        if (other.isUnspecified()) {
            return this;
        }
        if (strategy == ConflictStrategy.FAIL && !version.equals(other)) {
            throw new IllegalStateException(this.moduleId + " has been declared with both version '" + version +
                    "' and '" + other + "'");
        }
        if (version.isSnapshot() && !other.isSnapshot()) {
            return withVersion(other);
        }
        if (!version.isSnapshot() && other.isSnapshot()) {
            return this;
        }
        if (strategy == ConflictStrategy.TAKE_FIRST) {
            return this;
        }
        if (strategy == ConflictStrategy.TAKE_LOWEST) {
            return version.isGreaterThan(other) ? this.withVersion(other) : this;
        }
        return version.isGreaterThan(other) ? this : this.withVersion(other);

    }

    /**
     * How to select a version when a module is declared with distinct versions.
     */
    public enum ConflictStrategy {
        TAKE_FIRST, TAKE_HIGHEST, TAKE_LOWEST, FAIL
    }

}