package dev.jeka.core.tool;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CmdLineArgsTest {

    @Test
    public void splitByKbeanContext_ok() {
        List<CmdLineArgs> split = new CmdLineArgs("boo", "bar=2",  "project:", "version=1.0").splitByKbeanContext();
        assertEquals(2, split.size());
        assertEquals(2, split.get(0).get().length);

        assertEquals("boo", split.get(0).get()[0]);
        assertEquals("bar=2", split.get(0).get()[1]);

        assertEquals("project:", split.get(1).get()[0]);
        assertEquals("version=1.0", split.get(1).get()[1]);
    }

    @Test
    void docPlugins_onlyExactOption_requested() {
        org.junit.jupiter.api.Assertions.assertTrue(new CmdLineArgs("-cp=foo", "--doc-plugins").isDocPluginsRequested());
        org.junit.jupiter.api.Assertions.assertFalse(new CmdLineArgs("--doc").isDocPluginsRequested());
        assertEquals("", new CmdLineArgs("--doc-plugins", "--doc").kbeanDoc("--doc"));
        assertEquals(null, new CmdLineArgs("--doc-plugins").kbeanDoc("--doc"));
    }

    @Test
    void versionAndHelp_afterOtherOptions_requested() {
        org.junit.jupiter.api.Assertions.assertTrue(new CmdLineArgs("--version").isVersionHelpRequested());
        org.junit.jupiter.api.Assertions.assertTrue(new CmdLineArgs("-Dfoo=bar", "--version").isVersionHelpRequested());
        org.junit.jupiter.api.Assertions.assertTrue(new CmdLineArgs("-v", "-V").isVersionHelpRequested());
        org.junit.jupiter.api.Assertions.assertFalse(new CmdLineArgs("-Dfoo=bar").isVersionHelpRequested());
        org.junit.jupiter.api.Assertions.assertFalse(new CmdLineArgs("project:", "version=1.0").isVersionHelpRequested());
        org.junit.jupiter.api.Assertions.assertFalse(new CmdLineArgs("-p", "--version").isVersionHelpRequested());

        org.junit.jupiter.api.Assertions.assertTrue(new CmdLineArgs().isUsageHelpRequested());
        org.junit.jupiter.api.Assertions.assertTrue(new CmdLineArgs("-Dfoo=bar", "--help").isUsageHelpRequested());
        org.junit.jupiter.api.Assertions.assertTrue(new CmdLineArgs("-v", "-h").isUsageHelpRequested());
        org.junit.jupiter.api.Assertions.assertFalse(new CmdLineArgs("-v").isUsageHelpRequested());
        org.junit.jupiter.api.Assertions.assertFalse(new CmdLineArgs("--program", "-h").isUsageHelpRequested());
    }

    @Test
    void optionValue_afterSpace_staysWithOption() {
        CmdLineArgs args = new CmdLineArgs("-ls", "DEBUG", "-kb", "project", "--child-base", "core",
                "-cp", "dev.jeka:foo", "-v", "jekasrc:", "info");
        assertEquals(Arrays.asList("-ls", "DEBUG", "-kb", "project", "--child-base", "core", "-cp", "dev.jeka:foo", "-v"),
                Arrays.asList(args.withOptionsOnly().get()));
        assertEquals(Arrays.asList("jekasrc:", "info"), Arrays.asList(args.withoutOptions().get()));

        // '=' form, unchanged
        CmdLineArgs eqArgs = new CmdLineArgs("-ls=DEBUG", "jekasrc:", "info");
        assertEquals(Arrays.asList("-ls=DEBUG"), Arrays.asList(eqArgs.withOptionsOnly().get()));
        assertEquals(Arrays.asList("jekasrc:", "info"), Arrays.asList(eqArgs.withoutOptions().get()));

        // Boolean options don't take the next argument
        assertEquals(Arrays.asList("info"), Arrays.asList(new CmdLineArgs("-v", "info").withoutOptions().get()));
    }

    @Test
    void optionalBooleanValue_takenOnlyWhenBoolean() {
        CmdLineArgs withValue = new CmdLineArgs("-la", "false", "info");
        assertEquals(Arrays.asList("-la", "false"), Arrays.asList(withValue.withOptionsOnly().get()));
        assertEquals(Arrays.asList("info"), Arrays.asList(withValue.withoutOptions().get()));

        CmdLineArgs withoutValue = new CmdLineArgs("-la", "info");
        assertEquals(Arrays.asList("-la"), Arrays.asList(withoutValue.withOptionsOnly().get()));
        assertEquals(Arrays.asList("info"), Arrays.asList(withoutValue.withoutOptions().get()));
    }

    @Test
    void optionValue_missing_leftToPicocli() {
        // A KBean reference or another option is not taken as the value
        CmdLineArgs args = new CmdLineArgs("-ls", "jekasrc:", "info");
        assertEquals(Arrays.asList("-ls"), Arrays.asList(args.withOptionsOnly().get()));
        assertEquals(Arrays.asList("jekasrc:", "info"), Arrays.asList(args.withoutOptions().get()));
        assertEquals(Arrays.asList("-ls", "-v"), Arrays.asList(new CmdLineArgs("-ls", "-v").withOptionsOnly().get()));
    }

    @Test
    void optionValue_afterSpace_parsedByPicocli() {
        PicocliMainCommand mainCommand = new PicocliMainCommand();
        new CommandLine(mainCommand).parseArgs(
                new CmdLineArgs("-ls", "DEBUG", "jekasrc:", "info").withOptionsOnly().get());
        assertEquals(dev.jeka.core.api.system.JkLog.Style.DEBUG, mainCommand.logSettings().style);
    }

    @Test
    public void filterShellArgsTest() {

        assertEquals(0, filtered("--remote", "/opt/dir").size());

        assertEquals(1, filtered("--remote", "/opt/dir", "helloWorld").size());
        assertEquals("helloWorld", filtered("--remote", "/opt/dir", "helloWorld").get(0));

        // --update is before --remote
        assertEquals(2, filtered("--update", "--remote", "/opt/dir", "helloWorld").size());
        assertEquals("--update", filtered("--update", "--remote", "/opt/dir", "helloWorld").get(0));
        assertEquals("helloWorld", filtered("--update", "--remote", "/opt/dir", "helloWorld").get(1));

        // --update is after --remote
        assertEquals(2, filtered("--remote", "--update", "/opt/dir", "helloWorld").size());
        assertEquals("-u", filtered( "--remote", "-u", "/opt/dir", "helloWorld").get(0));
        assertEquals("helloWorld", filtered("--remote", "--update", "/opt/dir", "helloWorld").get(1));

    }

    private static List<String> filtered(String... args) {
        return Arrays.asList(CmdLineArgs.filterShellArgs(args));
    }
}