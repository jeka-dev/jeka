package dev.jeka.core.tool;

import dev.jeka.core.api.depmanagement.JkCoordinateDependency;
import dev.jeka.core.api.depmanagement.JkDependencySet;
import dev.jeka.core.internal.utils.SystemUtils;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;


class SourceParserTest {

    @Test
    public void withOneImport() {
        final JkDependencySet dependencies = parseResource("with-1-inject-classpath.javasource").getDependencies();
        assertEquals(1, dependencies.getEntries().size());
    }

    @Test
    public void with3MultiAnnoImports() {
        final JkDependencySet dependencies = parseResource("with-3-inject-classpath.javasource").getDependencies();
        assertEquals(3, dependencies.getEntries().size());
        JkCoordinateDependency fooBBarDep = dependencies.findByModuleId("foo:bar").orElse(null);
        System.out.println(fooBBarDep);
    }

    @Test
    public void withoutImport() {
        final JkDependencySet dependencies = parseResource("without-iannotations.javasource").getExportedDependencies();
        assertEquals(0, dependencies.getEntries().size());
    }

    @Test
    public void withCompileOptions() {
        final List<String> compileOptions = parseResource(("with-compile-options.javasource"))
                .compileOptions;
        assertEquals(3, compileOptions.size());
        assertEquals("-opt1", compileOptions.get(0));
    }

    @Test
    void annotationsOnSameLine_allRead() {
        ParsedSourceInfo info = parseResource("with-annotations-on-same-line.javasource");
        JkDependencySet dependencies = info.getDependencies();
        assertEquals(3, dependencies.getEntries().size(), dependencies.toString());
        assertNotNull(dependencies.findByModuleId("com.google:guava").orElse(null));
        assertNotNull(dependencies.findByModuleId("toto:titi").orElse(null));
        assertNotNull(dependencies.findByModuleId("foo:bar").orElse(null));
        assertEquals(List.of("-opt1"), info.compileOptions);
    }

    @Test
    void compileOptions_arrayAndFullyQualifiedForms_read() {
        ParsedSourceInfo info = parseResource("with-compile-options-array.javasource");
        assertEquals(List.of("--release", "17", "-processorpath", "/foo/my bar", "-deprecation"),
                info.compileOptions);
        assertNotNull(info.getDependencies().findByModuleId("foo:bar").orElse(null));
    }

    private static ParsedSourceInfo parseResource(String resourceName) {
        String pathString = SourceParserTest.class.getResource(resourceName).getFile();
        if (SystemUtils.IS_WINDOWS && pathString.startsWith("/")) {
            pathString = pathString.substring(1);
        }
        Path file = Paths.get(pathString);
        return SourceParser.parse(file, Paths.get(""));
    }

}
