package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.system.JkProperties;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class JkRepoPropertiesTest {

    private static final String URL = "https://myurl";

    @Test
    void getPublishRepository_default_mavenCentral() {
        Map<String, String> props = new HashMap<>();
        assertEquals(JkRepo.ofMavenCentral().getUrl(), of(props).getDownloadRepos().getRepos().get(0).getUrl());
    }

    @Test
    void getPublishRepository_downloadPropOnly_present() {
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.download", URL);
        JkRepo repo = of(props).getDownloadRepos().getRepos().get(0);
        assertEquals(URL, repo.getUrl().toString());
    }

    @Test
    void getDownloadRepos_ivyPrefix_failsSayingIvyIsNotSupported() {
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.download", "ivy:https://myurl");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> of(props).getDownloadRepos());
        assertTrue(e.getMessage().contains("Ivy repositories are no longer supported"), e.getMessage());
        assertFalse(e.getMessage().contains("not defined"), e.getMessage());
    }

    @Test
    void getPublishRepository_downloadPropWithCredential_present() {
        String name = "myname";
        String pwd = "myPwd";
        String realm = "myRealm";
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.download", URL);
        props.put("jeka.repos.download.username", name);
        props.put("jeka.repos.download.password", pwd);
        props.put("jeka.repos.download.realm", realm);
        props.put("jeka.repos.download.headers.a", "1");
        props.put("jeka.repos.download.headers.bb", "2");
        JkRepo repo = of(props).getDownloadRepos().getRepos().get(0);
        assertEquals(URL, repo.getUrl().toString());
        assertEquals(name, repo.getCredentials().getUserName());
        assertEquals(pwd, repo.getCredentials().getPassword());
        assertEquals(realm, repo.getCredentials().getRealm());
        Map<String, String> headers = repo.getHttpHeaders();
        assertEquals(3, headers.size());  // 3 headers cause Authorization is implicitly added
        assertEquals("1", headers.get("a"));
        assertEquals("2", headers.get("bb"));
    }

    @Test
    void getPublishRepository_downloadPropWithNames_present() {
        String name = "myname";
        String pwd = "myPwd";
        String realm = "myRealm";
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.download", URL + ", myRepo");
        props.put("jeka.repos.download.username", name);
        props.put("jeka.repos.download.password", pwd);
        props.put("jeka.repos.download.realm", realm);

        String myRepoUrl = "https://anotherUrl";
        String myRepoUsername = "myRepoUsername";
        props.put("jeka.repos.myRepo", myRepoUrl);
        props.put("jeka.repos.myRepo.username", myRepoUsername);
        JkRepo repo = of(props).getDownloadRepos().getRepos().get(0);
        assertEquals(URL, repo.getUrl().toString());
        assertEquals(name, repo.getCredentials().getUserName());
        assertEquals(pwd, repo.getCredentials().getPassword());
        assertEquals(realm, repo.getCredentials().getRealm());

        JkRepo repo2 = of(props).getDownloadRepos().getRepos().get(1);
        assertEquals(myRepoUrl, repo2.getUrl().toString());
        assertEquals(myRepoUsername, repo2.getCredentials().getUserName());
    }

    @Test
    void getPublishRepository_uniqueSnapshotAndChecksums_applied() {
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.publish", URL);
        props.put("jeka.repos.publish.unique-snapshot", "true");
        props.put("jeka.repos.publish.checksums", "sha1, MD5");
        JkRepo repo = of(props).getPublishRepository().getRepos().get(0);
        assertTrue(repo.publishConfig.isUniqueSnapshot());
        assertEquals(Set.of("sha1", "md5"), repo.publishConfig.getChecksumAlgos());
    }

    @Test
    void getPublishRepository_noPublishConfigProperty_defaultsKept() {
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.publish", URL);
        JkRepo repo = of(props).getPublishRepository().getRepos().get(0);
        assertFalse(repo.publishConfig.isUniqueSnapshot());
        assertTrue(repo.publishConfig.getChecksumAlgos().isEmpty());
    }

    @Test
    void getPublishRepository_namedRepo_usesItsOwnPublishConfig() {
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.publish", "myRepo");
        props.put("jeka.repos.myRepo", URL);
        props.put("jeka.repos.myRepo.unique-snapshot", "true");
        props.put("jeka.repos.myRepo.checksums", "sha256");
        JkRepo repo = of(props).getPublishRepository().getRepos().get(0);
        assertTrue(repo.publishConfig.isUniqueSnapshot());
        assertEquals(Set.of("sha256"), repo.publishConfig.getChecksumAlgos());
    }

    @Test
    void getPublishRepository_invalidValues_fail() {
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.publish", URL);
        props.put("jeka.repos.publish.unique-snapshot", "yes");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> of(props).getPublishRepository());
        assertTrue(e.getMessage().contains("unique-snapshot"), e.getMessage());

        props.put("jeka.repos.publish.unique-snapshot", "false");
        props.put("jeka.repos.publish.checksums", "sha1, crc32");
        e = assertThrows(IllegalArgumentException.class, () -> of(props).getPublishRepository());
        assertTrue(e.getMessage().contains("crc32"), e.getMessage());
    }

    @Test
    void testToColumnText() {
        Map<String, String> map = new HashMap<>();
        System.out.println(JkProperties.ofMap(map).toColumnText(1, 1, false).toString());
    }

    @Test
    @Disabled("Does not work in GH action cause name values GH_TOKEN")
    void getPublishRepository_downloadAliases_ok() {
        String name = "myname";
        String pwd = "myPwd";
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.download", JkRepoProperties.JEKA_GITHUB_ALIAS
                + ", " + JkRepoProperties.JEKA_GITHUB_ALIAS);
        props.put("jeka.repos.jekaGithub.username", name);
        props.put("jeka.repos.jekaGithub.password", pwd);

        JkRepo repo = of(props).getDownloadRepos().getRepos().get(1);
        JkRepo ghRepo = JkRepo.ofGitHub("jeka-dev", "jeka");
        assertEquals(ghRepo.getUrl(), repo.getUrl());
        assertEquals(name, repo.getCredentials().getUserName());
        assertEquals(pwd, repo.getCredentials().getPassword());
        assertEquals(ghRepo.getCredentials().getRealm(), repo.getCredentials().getRealm());
    }

    // An undefined reference in a credential doesn't prevent creating the repositories: it is ignored
    @Test
    void getDownloadRepos_undefinedCredentialReference_credentialIgnored() {
        Map<String, String> props = new HashMap<>();
        props.put("jeka.repos.nexus", URL);
        props.put("jeka.repos.nexus.username", "${UNDEFINED_JK_TEST_USERNAME}");
        props.put("jeka.repos.nexus.password", "secret");
        props.put("jeka.repos.nexus.headers.Private-Token", "${UNDEFINED_JK_TEST_TOKEN}");
        props.put("jeka.repos.nexus.headers.X-Other", "other");
        props.put("jeka.repos.download", "nexus");

        JkRepo repo = assertDoesNotThrow(() -> of(props).getDownloadRepos().getRepos().get(0));
        assertEquals(URL, repo.getUrl().toString());
        // The password is not sent without its username
        assertTrue(repo.getCredentials().isEmpty());
        assertFalse(repo.getHttpHeaders().containsKey("Authorization"));
        assertFalse(repo.getHttpHeaders().containsKey("Private-Token"));
        assertEquals("other", repo.getHttpHeaders().get("X-Other"));
    }

    private static JkRepoProperties of(Map<String, String> map) {
        return JkRepoProperties.of(JkProperties.ofMap("test", map));
    }



}