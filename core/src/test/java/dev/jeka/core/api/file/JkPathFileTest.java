package dev.jeka.core.api.file;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class JkPathFileTest {

    @Test
    void testCopyReplacingTokens() throws Exception {
        Path from = Paths.get(JkPathFileTest.class.getResource("tokenSample.txt").toURI());
        Path to = Files.createTempFile("test", ".txt");
        Map<String, String> tokens = new HashMap<>();
        tokens.put("${1}", "first");
        tokens.put("${2}", "second");
        tokens.put("${3}", "next ${2}");
        Charset utf8 = StandardCharsets.UTF_8;
        JkPathFile.of(from).copyReplacingTokens(to, tokens, utf8);
        List<String> resultLines = Files.readAllLines(to, utf8);
        Assertions.assertEquals("This is the first line.", resultLines.get(0));
        Assertions.assertEquals("This is the second line.", resultLines.get(1));
        Assertions.assertEquals("This is the next second line.", resultLines.get(2));
        System.out.println(to);
    }

    @Test
    void readAsLines_crlf_noTrailingCarriageReturn() throws Exception {
        Path file = Files.createTempFile("test", ".txt");
        Files.writeString(file, "first\r\nsecond\nthird\r\n");
        Assertions.assertEquals(List.of("first", "second", "third"), JkPathFile.of(file).readAsLines());
        Files.delete(file);
    }

    @Test
    void dos2Unix_removesCarriageReturns() throws Exception {
        Path source = Files.createTempFile("dos", ".txt");
        Path target = Files.createTempFile("unix", ".txt");
        Files.write(source, "a\r\nb\r\n".getBytes(StandardCharsets.UTF_8));
        JkPathFile.of(source).dos2Unix(target);
        Assertions.assertEquals("a\nb\n", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
        Files.delete(source);
        Files.delete(target);
    }

    @Test
    void copyToDir_fileOfZip_copiedOnDisk(@TempDir Path dir) throws Exception {
        Path target = dir.resolve("target");
        try (JkZipTree zip = JkZipTree.of(zipWithEntry(dir))) {
            JkPathFile.of(zip.get("icons/book.svg")).copyToDir(target);
        }
        Assertions.assertEquals("<svg/>", Files.readString(target.resolve("book.svg")));
    }

    @Test
    void importFiles_fileOfZip_copiedOnDisk(@TempDir Path dir) throws Exception {
        Path target = Files.createDirectory(dir.resolve("target"));
        try (JkZipTree zip = JkZipTree.of(zipWithEntry(dir))) {
            JkPathTree.of(target).importFiles(List.of(zip.get("icons/book.svg")));
        }
        Assertions.assertEquals("<svg/>", Files.readString(target.resolve("book.svg")));
    }

    @Test
    void fetchContentFrom_createsFileAndParents(@TempDir Path dir) throws Exception {
        Path source = Files.writeString(dir.resolve("source.txt"), "content");
        JkPathFile file = JkPathFile.of(dir.resolve("a/b/target.txt")).fetchContentFrom(source.toUri().toURL());
        Assertions.assertEquals("content", Files.readString(file.get()));
    }

    @Test
    void fetchContentFrom_unreadableUrl_fileLeftAsItWas(@TempDir Path dir) throws Exception {
        URL missing = dir.resolve("missing.txt").toUri().toURL();
        Path absent = dir.resolve("absent.txt");
        Path existing = Files.writeString(dir.resolve("existing.txt"), "previous");

        Assertions.assertThrows(UncheckedIOException.class, () -> JkPathFile.of(absent).fetchContentFrom(missing));
        Assertions.assertThrows(UncheckedIOException.class, () -> JkPathFile.of(existing).fetchContentFrom(missing));

        Assertions.assertFalse(Files.exists(absent));
        Assertions.assertEquals("previous", Files.readString(existing));
    }

    private static Path zipWithEntry(Path dir) throws Exception {
        Path content = dir.resolve("content");
        Files.createDirectories(content.resolve("icons"));
        Files.writeString(content.resolve("icons/book.svg"), "<svg/>");
        Path zip = dir.resolve("icons.zip");
        JkPathTree.of(content).zipTo(zip);
        return zip;
    }
}
