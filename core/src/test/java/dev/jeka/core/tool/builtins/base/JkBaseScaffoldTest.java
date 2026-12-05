package dev.jeka.core.tool.builtins.base;

import dev.jeka.core.api.file.JkPathFile;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.utils.JkUtilsPath;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkBaseScaffoldTest {

    @Test
    void scaffold_app_ok() throws Exception {
        Path baseDir = JkUtilsPath.createTempDirectory("jk-test-");
        BaseKBean.BaseScaffoldOptions options = new BaseKBean.BaseScaffoldOptions();
        options.kind = JkBaseScaffold.Kind.APP;
        JkBaseScaffold selfScaffold = JkBaseScaffold.of(baseDir, options);
        selfScaffold.run();

        String readmeTitle = JkPathFile.of(baseDir.resolve("README.md")).readAsLines().get(0);
        assertEquals("# " + baseDir.getFileName(), readmeTitle);
        assertTrue(JkPathFile.of(baseDir.resolve("README.md")).readAsString().contains("[AGENTS.md](AGENTS.md)"));
        assertTrue(JkPathFile.of(baseDir.resolve("AGENTS.md")).readAsString().contains(" pack"));

        // cleanup
         //Desktop.getDesktop().open(baseDir.toFile());
        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    public void scaffold_script_ok() throws Exception {
        Path baseDir = JkUtilsPath.createTempDirectory("jk-test-");
        BaseKBean.BaseScaffoldOptions options = new BaseKBean.BaseScaffoldOptions();
        options.kind = JkBaseScaffold.Kind.JEKA_SCRIPT;
        JkBaseScaffold selfScaffold = JkBaseScaffold.of(baseDir, options);
        selfScaffold.run();

        // cleanup
        //Desktop.getDesktop().open(baseDir.toFile());
        JkPathTree.of(baseDir).deleteRoot();
    }

    @Test
    void scaffold_plugin_activatesCustomKBeanSettingCompatibilityRange() {
        Path baseDir = JkUtilsPath.createTempDirectory("jk-test-");
        BaseKBean.BaseScaffoldOptions options = new BaseKBean.BaseScaffoldOptions();
        options.kind = JkBaseScaffold.Kind.PLUGIN;
        JkBaseScaffold.of(baseDir, options).run();

        // Custom.java configures the module id, version and manifest: it must be activated
        String jekaProps = JkPathFile.of(baseDir.resolve("jeka.properties")).readAsString();
        assertTrue(jekaProps.contains("@custom=on"), jekaProps);

        // getManifest() returns a new instance on each call: the range must go through manifestCustomizers
        String custom = JkPathFile.of(baseDir.resolve("jeka-src/_dev/Custom.java")).readAsString();
        assertTrue(custom.contains("baseKBean.manifestCustomizers.append("), custom);

        JkPathTree.of(baseDir).deleteRoot();
    }

}
