package dev.jeka.core.api.depmanagement;

import dev.jeka.core.internal.depmanagement.engine.MavenMetadata;
import dev.jeka.core.api.depmanagement.publication.JkPomMetadata;
import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JkDependencyApiRegressionTest {

    @Test
    void resolveConflict_takeLowest_keepsLowestVersion() {
        JkCoordinate coordinate = JkCoordinate.of("org.acme:lib:1.2");
        assertEquals("1.2", coordinate.resolveConflict(JkVersion.of("1.5"),
                JkCoordinate.ConflictStrategy.TAKE_LOWEST).getVersion().getValue());
        assertEquals("1.0", coordinate.resolveConflict(JkVersion.of("1.0"),
                JkCoordinate.ConflictStrategy.TAKE_LOWEST).getVersion().getValue());
        assertEquals("1.5", coordinate.resolveConflict(JkVersion.of("1.5"),
                JkCoordinate.ConflictStrategy.TAKE_HIGHEST).getVersion().getValue());
    }

    @Test
    void lastAndIf_false_addsNothing() {
        JkDependencySet deps = JkDependencySet.of().and("org.acme:a:1.0");
        assertEquals(1, deps.and(JkDependencySet.Hint.lastAndIf(false), "org.acme:b:1.0").getEntries().size());
        assertEquals(2, deps.and(JkDependencySet.Hint.lastAndIf(true), "org.acme:b:1.0").getEntries().size());
    }

    @Test
    void and_withTransitivity_usesTokens() {
        JkDependencySet deps = JkDependencySet.of().and("org.acme:a:%s", JkTransitivity.RUNTIME, "1.2");
        JkCoordinateDependency dep = (JkCoordinateDependency) deps.getEntries().get(0);
        assertEquals("1.2", dep.getCoordinate().getVersion().getValue());
    }

    @Test
    void andWithFirstHint_keepsExclusionsAndVersionsOfOther() {
        JkDependencySet other = JkDependencySet.of().and("org.acme:b")
                .withGlobalExclusions("org.acme:excluded")
                .withVersionProvider(JkVersionProvider.of("org.acme:b", "2.0"));
        JkDependencySet result = JkDependencySet.of().and("org.acme:a:1.0")
                .and(JkDependencySet.Hint.first(), other);
        assertEquals(1, result.getGlobalExclusions().size());
        assertEquals(JkVersion.of("2.0"), result.getVersionProvider().findVersionOf("org.acme:b").orElse(null));
    }

    @Test
    void qualifiedDependency_equalQualifiersOfDistinctInstances_areEqual() {
        JkDependency dep = JkCoordinateDependency.of("org.acme:a:1.0");
        assertEquals(JkQualifiedDependency.of(new String("compile"), dep),
                JkQualifiedDependency.of(new String("compile"), dep));
    }

    @Test
    void popularLibs_haveWellFormedModuleIds() throws Exception {
        for (Field field : JkPopularLibs.class.getFields()) {
            if (!Modifier.isStatic(field.getModifiers()) || field.getType() != JkModuleId.class) {
                continue;
            }
            String moduleId = field.get(null).toString();
            assertFalse(moduleId.contains(" "), field.getName() + ": " + moduleId);
        }
        assertEquals("ch.qos.logback:logback-classic", JkPopularLibs.LOGBACK_CLASSIC.toString());
        assertEquals("net.sf.ehcache:ehcache", JkPopularLibs.EHCACHE.toString());
        assertEquals("javax.enterprise:cdi-api", JkPopularLibs.JAVAX_CDI_API.toString());
        assertEquals("org.springframework.security:spring-security-core",
                JkPopularLibs.SPRING_SECURITY_CORE.toString());
    }

    @Test
    void addApache2License_hasValidUrl() {
        JkPomMetadata metadata = JkPomMetadata.of().addApache2License();
        assertEquals("https://www.apache.org/licenses/LICENSE-2.0.html", metadata.getLicenses().get(0).getUrl());
    }

    @Test
    void repoCopy_keepsHttpHeaders() {
        JkRepo repo = JkRepo.of("https://repo.example").setHttpHeaders("X-Token", "abc");
        assertEquals("abc", repo.copy().getHttpHeaders().get("X-Token"));
    }

    @Test
    void withDefaultSigner_readOnlyRepo_noNpe() {
        JkRepoSet repoSet = JkRepo.of("https://repo.example").toSet().toReadonly();
        assertEquals(1, repoSet.withDefaultSigner(null).getRepos().size());
    }

    @Test
    void namedRepo_getsItsHeaders() {
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.download", "myRepo");
        props.put("jeka.repos.myRepo", "https://repo.example");
        props.put("jeka.repos.myRepo.headers.X-Token", "abc");
        JkRepo repo = repoProperties(props).getDownloadRepos().getRepos().get(0);
        assertEquals("abc", repo.getHttpHeaders().get("X-Token"));
    }

    @Test
    void unknownRepoName_failsWithClearMessage() {
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.download", "unknownRepo");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> repoProperties(props).getDownloadRepos());
        assertTrue(e.getMessage().contains("unknownRepo"), e.getMessage());
    }

    @Test
    void mavenMetadata_sortsVersionsAsVersions() {
        MavenMetadata metadata = MavenMetadata.of(JkModuleId.of("org.acme:a"));
        metadata.addVersion("1.10", "20260101000000");
        metadata.addVersion("1.9", "20260101000000");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        metadata.output(out);
        String xml = out.toString();
        assertTrue(xml.indexOf("<version>1.9</version>") < xml.indexOf("<version>1.10</version>"), xml);
    }

    private static JkRepoProperties repoProperties(Map<String, String> map) {
        return JkRepoProperties.of(JkProperties.ofMap("test", map));
    }
}
