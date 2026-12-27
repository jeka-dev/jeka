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

package dev.jeka.core.api.tooling.intellij;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class JkIntellijImlContentTest {

    @Test
    void contentSettings_areWrittenInXml() {
        JkIntellijIml iml = JkIntellijIml.of().setModuleDir(Path.of("."));
        iml.component.getContent()
                .setUrl("file://$PROJECT_DIR$/jeka-src")
                .setExcludePattern(".idea")
                .addSourceFolder(Path.of("src"), false, null);
        String xml = iml.toXml();
        assertTrue(xml.contains("file://$PROJECT_DIR$/jeka-src"), xml);
        assertTrue(xml.contains("pattern=\".idea\""), xml);
        assertEquals(Path.of("src"), iml.component.getContent().getSourceFolders().getFirst().getPath());
    }

    @Test
    void excludeFolder_of_keepsPath() {
        assertEquals(Path.of("out"), JkIntellijIml.ExcludeFolder.of(Path.of("out")).getPath());
    }

    @Test
    void jdk_ofName_isNotInherited() {
        JkIntellijJdk jdk = JkIntellijJdk.ofName("17");
        assertEquals("17", jdk.getJdkName());
        assertFalse(jdk.isInherited());
    }

    @Test
    void ideaPath_outOfModule_hasNoMachineSpecificPath(@TempDir Path tempDir) throws IOException {
        Path project = tempDir.toRealPath().resolve("project");
        Path home = Path.of(System.getProperty("user.home")).toAbsolutePath();
        JkIntellijIml iml = JkIntellijIml.of().setModuleDir(project.resolve("samples/basic"));
        JkIntellijIml.PathUrlResolver resolver = iml.pathUrlResolver;
        Path siblingJar = project.resolve("core/jeka-output/core.jar");
        assertTrue(resolver.ideaPath(false, siblingJar).endsWith(siblingJar.toString().replace('\\', '/') + "!/"),
                "absolute without path variables");

        resolver.setPathSubstitute(home.resolve(".jeka/cache"));

        assertEquals("jar://$MODULE_DIR$/lib/a.jar!/", resolver.ideaPath(false, project.resolve("samples/basic/lib/a.jar")));
        assertEquals("jar://$JEKA_CACHE_DIR$/a.jar!/", resolver.ideaPath(false, home.resolve(".jeka/cache/a.jar")));
        assertEquals("jar://$MODULE_DIR$/../../core/jeka-output/core.jar!/", resolver.ideaPath(false, siblingJar));
        assertEquals("jar://$USER_HOME$/.m2/a.jar!/", resolver.ideaPath(false, home.resolve(".m2/a.jar")));
    }

}
