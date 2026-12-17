package dev.jeka.core.api.depmanagement;

import dev.jeka.core.api.marshalling.xml.JkDomDocument;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.internal.utils.StringUtils;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;


import java.io.IOException;
import java.util.Comparator;
import java.util.List;

class JkSearchTest {

    @Test
    @Disabled
    public void testSearchWithSpecifiedUrl() throws IOException {
        JkLog.setDecorator(JkLog.Style.INDENT);
        List<String> result = JkCoordinateSearch.of()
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
        JkRepo repo = JkRepo.ofMavenOssrhDownloadAndDeploySnapshot("djeang", System.getenv("jiraPwd"));
        List<String> result = JkCoordinateSearch.of(repo)
                .setGroupOrNameCriteria("guav")
                .search();
        result.forEach(System.out::println);
        JkCoordinateSearch.of(repo)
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
        List<String> result = JkCoordinateSearch.of(repo)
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
        List<String> result = JkCoordinateSearch.of(repo)
                .setGroupOrNameCriteria("org.springframework.boot")
                .search();
        result.forEach(System.out::println);
        JkLog.setVerbosity(verbosity);
    }

    @Test
    @Disabled
    void testSearchSpring() throws IOException {
        JkLog.setDecorator(JkLog.Style.INDENT);
        List<String> result = JkCoordinateSearch.of(JkRepo.ofMavenCentral())
                .setGroupOrNameCriteria("org.sprin*")
                .search();
        result.forEach(System.out::println);
    }

    @Test
    @Disabled
    void testSearchSpringPom()  {
        JkLog.setDecorator(JkLog.Style.INDENT);
        List<String> result = JkCoordinateSearch.of(JkRepo.ofMavenCentral())
                .setGroupOrNameCriteria("org.springframework.boot:spring-boot-dependencies::")
                .search();
        result.forEach(System.out::println);
    }

    @Test
    @Disabled
    void testSJekaVersions()  {
        JkLog.setDecorator(JkLog.Style.INDENT);
        List<String> result = JkCoordinateSearch.of(JkRepo.ofMavenCentral())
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
        JkDomDocument doc = JkDomDocument.parse("<searchNGResponse><data><artifact>"
                + "<groupId>g</groupId><artifactId>a</artifactId><version>1.0</version>"
                + "</artifact></data></searchNGResponse>");
        Assertions.assertEquals(List.of("g:a:1.0"), JkCoordinateSearch.toResultFromLuceneSearch(doc));
    }

    @Test
    void toResultFromLuceneSearch_withoutData_isEmpty() {
        JkDomDocument doc = JkDomDocument.parse("<searchNGResponse><totalCount>0</totalCount></searchNGResponse>");
        Assertions.assertTrue(JkCoordinateSearch.toResultFromLuceneSearch(doc).isEmpty());
    }
}
