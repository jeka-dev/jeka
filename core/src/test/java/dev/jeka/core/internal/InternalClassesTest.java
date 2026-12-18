package dev.jeka.core.internal;

import com.sun.net.httpserver.HttpServer;
import dev.jeka.core.internal.crypto.gpg.GpgVerifier;
import dev.jeka.core.internal.file.UrlFileProxy;
import dev.jeka.core.internal.j2e.J2eWarArchiver;
import dev.jeka.core.api.file.JkZipTree;
import dev.jeka.core.internal.function.StreamDecorator;
import dev.jeka.core.internal.marshalling.xml.DomDocument;
import dev.jeka.core.internal.marshalling.xml.DomElement;
import dev.jeka.core.internal.text.ThreeColumnsText;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class InternalClassesTest {

    private static final class Decorated extends StreamDecorator<Integer> {
        Decorated(Stream<Integer> stream) {
            super(stream);
        }
    }

    private static Decorated numbers() {
        return new Decorated(Stream.of(3, 1, 2, 3));
    }

    @Test
    void streamDecorator_delegatesEveryOperation() {
        assertEquals(List.of(3, 3), numbers().filter(i -> i == 3).collect(Collectors.toList()));
        assertEquals(List.of("3", "1", "2", "3"), numbers().map(String::valueOf).collect(Collectors.toList()));
        assertEquals(9, numbers().mapToInt(i -> i).sum());
        assertEquals(9L, numbers().mapToLong(i -> i).sum());
        assertEquals(9.0, numbers().mapToDouble(i -> i).sum());
        assertEquals(8, numbers().flatMap(i -> Stream.of(i, i)).count());
        assertEquals(18, numbers().flatMapToInt(i -> Stream.of(i, i).mapToInt(x -> x)).sum());
        assertEquals(18L, numbers().flatMapToLong(i -> Stream.of(i, i).mapToLong(x -> x)).sum());
        assertEquals(18.0, numbers().flatMapToDouble(i -> Stream.of(i, i).mapToDouble(x -> x)).sum());
        assertEquals(List.of(3, 1, 2), numbers().distinct().collect(Collectors.toList()));
        assertEquals(List.of(1, 2, 3, 3), numbers().sorted().collect(Collectors.toList()));
        assertEquals(List.of(3, 3, 2, 1), numbers().sorted(Comparator.reverseOrder()).collect(Collectors.toList()));
        List<Integer> peeked = new ArrayList<>();
        numbers().peek(peeked::add).forEach(i -> { });
        assertEquals(4, peeked.size());
        assertEquals(List.of(3, 1), numbers().limit(2).collect(Collectors.toList()));
        assertEquals(List.of(2, 3), numbers().skip(2).collect(Collectors.toList()));
        AtomicInteger sum = new AtomicInteger();
        numbers().forEachOrdered(sum::addAndGet);
        assertEquals(9, sum.get());
        assertEquals(4, numbers().toArray().length);
        assertEquals(4, numbers().toArray(Integer[]::new).length);
        assertEquals(9, numbers().reduce(0, Integer::sum));
        assertEquals(Optional.of(9), numbers().reduce(Integer::sum));
        assertEquals(9, numbers().reduce(0, (a, b) -> a + b, Integer::sum));
        assertEquals(4, numbers().collect(ArrayList::new, ArrayList::add, ArrayList::addAll).size());
        assertEquals(Optional.of(1), numbers().min(Comparator.naturalOrder()));
        assertEquals(Optional.of(3), numbers().max(Comparator.naturalOrder()));
        assertTrue(numbers().anyMatch(i -> i == 2));
        assertTrue(numbers().allMatch(i -> i > 0));
        assertTrue(numbers().noneMatch(i -> i > 5));
        assertEquals(Optional.of(3), numbers().findFirst());
        assertTrue(numbers().findAny().isPresent());
        assertTrue(numbers().iterator().hasNext());
        assertNotNull(numbers().spliterator());
        assertTrue(numbers().parallel().isParallel());
        assertFalse(numbers().sequential().isParallel());
        assertFalse(numbers().isParallel());
        assertEquals(4, numbers().unordered().count());
        AtomicBoolean closed = new AtomicBoolean();
        Stream<Integer> stream = numbers().onClose(() -> closed.set(true));
        stream.close();
        assertTrue(closed.get());
        Decorated decorated = numbers();
        decorated.close();
        assertThrows(IllegalStateException.class, decorated::count);
    }

    @Test
    void dom_buildQueryAndPrint(@TempDir Path dir) {
        DomDocument doc = DomDocument.of("project");
        DomElement root = doc.root();
        root.add("name").text("demo").__
                .add("dependencies")
                    .add("dependency").attr("scope", "test").text("junit").__
                    .add("dependency").attr("scope", "compile").text("gson");
        assertEquals("demo", root.get("name").text());
        DomElement dependencies = root.get("dependencies");
        assertEquals(2, dependencies.children("dependency").size());
        assertEquals(1, dependencies.children("dependency", el -> "test".equals(el.attr("scope"))).size());
        assertEquals("gson", dependencies.child("dependency", el -> "compile".equals(el.attr("scope"))).text());
        assertEquals("junit", dependencies.child("dependency").text());
        assertEquals(2, root.xPath("/project/dependencies/dependency").size());

        DomElement missing = root.get("build");
        assertFalse(missing.exist());
        missing.make().add("plugin").text("p");
        assertEquals("p", root.get("build").get("plugin").text());
        assertTrue(root.get("reporting").get("plugins").exist(), "get on a missing element creates both");

        dependencies.child("dependency").removeAttr("scope");
        assertEquals("", dependencies.child("dependency").attr("scope"));
        dependencies.addSibling("profiles").text("none");
        root.get("profiles").remove();
        assertFalse(root.get("profiles").exist());
        AtomicBoolean applied = new AtomicBoolean();
        root.apply(el -> applied.set(true)).applyIf(false, el -> fail("not applied"));
        assertTrue(applied.get());
        assertNotNull(root.getDoc());
        assertTrue(root.toString().contains("project"));
        assertThrows(IllegalStateException.class, () -> DomElement.of((org.w3c.dom.Element) null).make());

        String xml = doc.toXml();
        assertTrue(xml.contains("<name>demo</name>"), xml);
        DomDocument parsed = DomDocument.parse(xml);
        assertEquals("demo", parsed.root().get("name").text());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        parsed.print(out);
        assertTrue(out.toString(StandardCharsets.UTF_8).contains("gson"));
        Path file = dir.resolve("pom.xml");
        parsed.save(file);
        assertEquals("demo", DomDocument.parse(file).root().get("name").text());
    }

    @Test
    void threeColumnsText_formatsRows() {
        String text = ThreeColumnsText.of(10, 30, 60)
                .add("left", "right")
                .add("a much longer left text", "right text")
                .setAdjustLeft(true)
                .toString();
        assertTrue(text.contains("left") && text.contains("right text"), text);
        String delimited = ThreeColumnsText.of(5, 40, 10, " | ").add("x", "y").toString();
        assertTrue(delimited.contains(" | "), delimited);
    }

    @Test
    void urlFileProxy_downloadsOnceThenUsesTheFile(@TempDir Path dir) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/file.txt", exchange -> {
            calls.incrementAndGet();
            byte[] bytes = "remote".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/file.txt";
            Path file = dir.resolve("file.txt");
            AtomicBoolean customized = new AtomicBoolean();
            UrlFileProxy proxy = UrlFileProxy.of(url, file).setUrlConnectionCustomizer(c -> customized.set(true));
            assertEquals("remote", Files.readString(proxy.get()));
            assertEquals("remote", Files.readString(proxy.get()));
            assertEquals(1, calls.get());
            assertTrue(customized.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void warArchiver_copiesWebappClassesLibsAndStaticResources(@TempDir Path dir) throws IOException {
        Path classes = Files.createDirectories(dir.resolve("classes/pkg"));
        Files.writeString(classes.resolve("A.class"), "a");
        Path webapp = Files.createDirectories(dir.resolve("webapp"));
        Files.writeString(webapp.resolve("index.html"), "hi");
        Path statics = Files.createDirectories(dir.resolve("static"));
        Files.writeString(statics.resolve("style.css"), "css");
        Path lib = Files.writeString(dir.resolve("lib.jar"), "jar");

        J2eWarArchiver archiver = J2eWarArchiver.of()
                .setClassDir(dir.resolve("classes"))
                .setWebappDir(webapp)
                .setExtraStaticResourceDir(statics)
                .setLibs(List.of(lib));
        Path warDir = dir.resolve("war");
        archiver.generateWarDir(warDir);
        assertTrue(Files.exists(warDir.resolve("index.html")));
        assertTrue(Files.exists(warDir.resolve("style.css")));
        assertTrue(Files.exists(warDir.resolve("WEB-INF/classes/pkg/A.class")));
        assertTrue(Files.exists(warDir.resolve("WEB-INF/lib/lib.jar")));

        Path war = dir.resolve("app.war");
        archiver.setWebappDir(dir.resolve("no-webapp")).generateWarFile(war);
        try (JkZipTree zip = JkZipTree.of(war)) {
            assertTrue(Files.exists(zip.get("WEB-INF/classes/pkg/A.class")));
            assertFalse(Files.exists(zip.get("index.html")));
        }
    }

    @Test
    void gpgVerifier_needsAnExistingPublicRing(@TempDir Path dir) {
        assertTrue(GpgVerifier.getDefaultGpgPublicRingPath().toString().contains("pubring.gpg"));
        Path missing = dir.resolve("pubring.gpg");
        GpgVerifier verifier = GpgVerifier.of(missing);
        assertEquals(missing, verifier.getPublicRingPath());
        assertThrows(IllegalStateException.class, () -> verifier.verify(dir.resolve("f"), dir.resolve("f.asc")));
    }
}
