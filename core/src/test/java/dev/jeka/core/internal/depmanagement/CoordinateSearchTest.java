package dev.jeka.core.internal.depmanagement;

import dev.jeka.core.api.depmanagement.JkVersion;
import dev.jeka.core.api.depmanagement.JkRepo;
import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;


import java.io.IOException;
import java.util.Comparator;
import java.util.List;

class CoordinateSearchTest {

    @Test
    @Disabled
    public void testSearchWithSpecifiedUrl() throws IOException {
        JkLog.setDecorator(JkLog.Style.INDENT);
        List<String> result = CoordinateSearch.of()
                .setApiUrl("https://oss.sonatype.org/service/local/lucene/search")
                        .setGroupOrNameCriteria("guav")
                        .search();
        result.forEach(System.out::println);
    }

    @Test
    @Disabled
   void testSearchWithOssrh() throws IOException {
        JkLog.setDecorator(JkLog.Style.INDENT);
        JkLog.Verbosity verbosity = JkLog.getVerbosity();
        JkLog.setVerbosity(JkLog.Verbosity.VERBOSE);
        JkRepo repo = JkRepo.of(JkRepo.MAVEN_OSSRH_DOWNLOAD_AND_DEPLOY_SNAPSHOT)
                .setCredentials("djeang", System.getenv("jiraPwd"), "Sonatype Nexus Repository Manager");
        List<String> result = CoordinateSearch.of(repo)
                .setGroupOrNameCriteria("guav")
                .search();
        result.forEach(System.out::println);
        CoordinateSearch.of(repo)
                .setGroupOrNameCriteria("guav")
                .search();
        JkLog.setVerbosity(verbosity);
    }

    @Test
    @Disabled
    void testSearchWithMavenCentral() throws IOException {
        JkLog.setDecorator(JkLog.Style.INDENT);
        JkLog.Verbosity verbosity = JkLog.getVerbosity();
        JkLog.setVerbosity(JkLog.Verbosity.VERBOSE);
        JkRepo repo = JkRepo.ofMavenCentral();
        List<String> result = CoordinateSearch.of(repo)
                .setGroupOrNameCriteria("guav")
                .search();
        result.forEach(System.out::println);
        JkLog.setVerbosity(verbosity);
    }

    @Test
    @Disabled
    void testSearchWithMavenCentralWithVersion() throws IOException {
        JkLog.setDecorator(JkLog.Style.INDENT);
        JkLog.Verbosity verbosity = JkLog.getVerbosity();
        JkLog.setVerbosity(JkLog.Verbosity.VERBOSE);
        JkRepo repo = JkRepo.ofMavenCentral();
        List<String> result = CoordinateSearch.of(repo)
                .setGroupOrNameCriteria("org.springframework.boot")
                .search();
        result.forEach(System.out::println);
        JkLog.setVerbosity(verbosity);
    }

    @Test
    @Disabled
    void testSearchSpring() throws IOException {
        JkLog.setDecorator(JkLog.Style.INDENT);
        List<String> result = CoordinateSearch.of(JkRepo.ofMavenCentral())
                .setGroupOrNameCriteria("org.sprin*")
                .search();
        result.forEach(System.out::println);
    }

    @Test
    @Disabled
    void testSearchSpringPom()  {
        JkLog.setDecorator(JkLog.Style.INDENT);
        List<String> result = CoordinateSearch.of(JkRepo.ofMavenCentral())
                .setGroupOrNameCriteria("org.springframework.boot:spring-boot-dependencies::")
                .search();
        result.forEach(System.out::println);
    }

    @Test
    @Disabled
    void testSJekaVersions()  {
        JkLog.setDecorator(JkLog.Style.INDENT);
        List<String> result = CoordinateSearch.of(JkRepo.ofMavenCentral())
                .setTimeout(10000)
                .setGroupOrNameCriteria("dev.jeka:jeka-core:")
                .search();
        JkVersion max = result.stream()
                .map(s -> StringUtils.substringAfterLast(s, ":"))
                .map(JkVersion::of)
                .filter(JkVersion::isDigitsOnly)
                .max(Comparator.naturalOrder()).orElse(null);
        System.out.println(max);
    }

    @Test
    void toResultFromLuceneSearch_withData_listsCoordinates() {
        DomDocument doc = DomDocument.parse("<searchNGResponse><data><artifact>"
                + "<groupId>g</groupId><artifactId>a</artifactId><version>1.0</version>"
                + "</artifact></data></searchNGResponse>");
        Assertions.assertEquals(List.of("g:a:1.0"), CoordinateSearch.toResultFromLuceneSearch(doc));
    }

    @Test
    void toResultFromLuceneSearch_withoutData_isEmpty() {
        DomDocument doc = DomDocument.parse("<searchNGResponse><totalCount>0</totalCount></searchNGResponse>");
        Assertions.assertTrue(CoordinateSearch.toResultFromLuceneSearch(doc).isEmpty());
    }
}
