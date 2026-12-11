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

package dev.jeka.plugins.osgi;

import aQute.bnd.osgi.Analyzer;
import aQute.bnd.osgi.Jar;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/*
 * Runs bnd. Loaded in a class loader holding bndlib, isolated from JeKa and the build classpath: it must only use
 * JDK and bnd types, and is called by reflection (see JkOsgi).
 */
final class BndRunner {

    private BndRunner() {
    }

    /**
     * Rewrites the jar with the OSGi headers computed by bnd from the instructions, and returns the bnd warnings.
     * The <code>defaultVersion</code>, a Maven-like version, is converted to an OSGi version and used as
     * <code>Bundle-Version</code> when the instructions don't hold one.
     */
    static List<String> addHeaders(Path jarPath, List<Path> classpath, Map<String, String> instructions,
                                   String defaultVersion) throws Exception {
        Path tmp = jarPath.resolveSibling(jarPath.getFileName() + ".bnd.tmp");
        List<String> warnings;
        try (Jar jar = new Jar(jarPath.toFile()); Analyzer analyzer = new Analyzer(jar)) {
            if (jar.getManifest() != null) {
                analyzer.mergeManifest(jar.getManifest());  // keeps the headers set by JeKa (Main-Class, ...)
            }
            for (Path entry : classpath) {
                analyzer.addClasspath(entry.toFile());
            }
            instructions.forEach(analyzer::setProperty);
            if (!instructions.containsKey(Analyzer.BUNDLE_VERSION) && defaultVersion != null) {
                analyzer.setProperty(Analyzer.BUNDLE_VERSION, Analyzer.cleanupVersion(defaultVersion));
            }
            jar.setManifest(analyzer.calcManifest());
            if (!analyzer.isOk()) {
                throw new IllegalStateException("bnd failed on " + jarPath + ": "
                        + String.join(", ", analyzer.getErrors()));
            }
            jar.write(tmp.toFile());
            warnings = new ArrayList<>(analyzer.getWarnings());
        } catch (Exception | Error e) {
            Files.deleteIfExists(tmp);
            throw e;
        }
        Files.move(tmp, jarPath, StandardCopyOption.REPLACE_EXISTING);
        return warnings;
    }

}
