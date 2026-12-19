package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class InternalUtilsCoverageTest {

    @Retention(RetentionPolicy.RUNTIME)
    @interface Marked {
    }

    static class Base {
        @Marked
        public void hook() {
            // Only its annotation is tested
        }

        protected String inherited() {
            return "base";
        }
    }

    static class Sample extends Base implements Serializable {

        private String name = "initial";

        private int count;

        Sample() {
            // Instantiated by reflection
        }

        Sample(String name) {
            this.name = name;
        }

        @Override
        public void hook() {
            // Overrides without the annotation: it is found on the parent
        }

        public String hello() {
            return "hello " + name;
        }

        public String echo(String value) {
            return value;
        }

        public void failChecked() throws IOException {
            throw new IOException("checked");
        }

        public void failRuntime() {
            throw new IllegalStateException("runtime");
        }
    }

    static class FailingConstructor {
        FailingConstructor() throws IOException {
            throw new IOException("ctor");
        }

        FailingConstructor(String s) {
            throw new IllegalArgumentException(s);
        }
    }

    @Test
    void reflect_newInstance() {
        assertEquals("initial", ReflectUtils.newInstance(Sample.class).name);
        assertEquals("given", ReflectUtils.newInstance(Sample.class, String.class, "given").name);
        assertThrows(RuntimeException.class, () -> ReflectUtils.newInstance(FailingConstructor.class));
        assertThrows(IllegalArgumentException.class,
                () -> ReflectUtils.newInstance(FailingConstructor.class, String.class, "bad"));
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> ReflectUtils.newInstance(Sample.class, Integer.class, 1));
        assertTrue(e.getMessage().contains("No constructor found"), e.getMessage());
    }

    @Test
    void reflect_invoke() throws Exception {
        Sample sample = new Sample("x");
        assertEquals("hello x", ReflectUtils.invoke(sample, "hello"));
        assertThrows(IllegalArgumentException.class, () -> ReflectUtils.invoke(sample, "noSuchMethod"));
        assertThrows(IllegalStateException.class,
                () -> ReflectUtils.invoke(sample, Sample.class.getMethod("failRuntime")));
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> ReflectUtils.invoke(sample, Sample.class.getMethod("failChecked")));
        assertInstanceOf(IOException.class, e.getCause());

        Method echo = Sample.class.getMethod("echo", String.class);
        assertEquals("v", ReflectUtils.invoke(sample, echo, "v"));
        assertThrows(IllegalArgumentException.class, () -> ReflectUtils.invoke(sample, echo, 12));
        assertThrows(IllegalStateException.class,
                () -> ReflectUtils.invoke(sample, Sample.class.getMethod("failRuntime"), new Object[0]));
        assertThrows(RuntimeException.class,
                () -> ReflectUtils.invoke(sample, Sample.class.getMethod("failChecked"), new Object[0]));
    }

    @Test
    void reflect_fieldsAndMethods() throws Exception {
        Sample sample = new Sample();
        Field name = Sample.class.getDeclaredField("name");
        ReflectUtils.setFieldValue(sample, name, "set");
        assertEquals("set", ReflectUtils.getFieldValue(sample, "name"));
        RuntimeException e = assertThrows(RuntimeException.class,
                () -> ReflectUtils.setFieldValue(sample, name, 3));
        assertTrue(e.getMessage().contains("Can not set object of type"), e.getMessage());
        Field count = Sample.class.getDeclaredField("count");
        assertThrows(RuntimeException.class, () -> ReflectUtils.setFieldValue(sample, count, null));

        assertNotNull(ReflectUtils.getMethod(Sample.class, "hello"));
        IllegalStateException noMethod = assertThrows(IllegalStateException.class,
                () -> ReflectUtils.getMethod(Sample.class, "nope", String.class, int.class));
        assertTrue(noMethod.getMessage().contains("java.lang.String, int"), noMethod.getMessage());
        assertNotNull(ReflectUtils.findMethodMethodDeclaration(Sample.class, "inherited"));
        assertNull(ReflectUtils.findMethodMethodDeclaration(Sample.class, "nope"));

        assertNotNull(ReflectUtils.getInheritedAnnotation(Sample.class, Marked.class, "hook"));
        assertNull(ReflectUtils.getInheritedAnnotation(Sample.class, Marked.class, "hello"));
        assertNull(ReflectUtils.getInheritedAnnotation(Sample.class, Marked.class, "nope"));

        String text = ReflectUtils.toString(sample);
        assertTrue(text.contains("name=set") && text.contains("count=0"), text);
        assertEquals("[null]", ReflectUtils.toString((Object) null));
    }

    @Test
    void paths(@TempDir Path dir) throws Exception {
        assertEquals("a" + File.separator + "b", PathUtils.friendlyName(Paths.get("a/b")));
        assertEquals(Paths.get("").toAbsolutePath().getFileName().toString(), PathUtils.friendlyName(Paths.get("")));
        assertEquals("c", PathUtils.friendlyName(Paths.get("").toAbsolutePath().resolve("c")));

        Path file = dir.resolve("f.txt");
        PathUtils.createFile(file);
        assertThrows(UncheckedIOException.class, () -> PathUtils.createFile(file));
        Files.setLastModifiedTime(file, FileTime.fromMillis(0));
        PathUtils.touch(file);
        assertTrue(Files.getLastModifiedTime(file).toMillis() > 0);
        PathUtils.touch(dir.resolve("missing"));
        assertFalse(Files.exists(dir.resolve("missing")));

        File[] files = PathUtils.toFiles(file, dir);
        assertEquals(file.toFile(), files[0]);
        Path[] paths = PathUtils.toPaths(files);
        assertArrayEquals(new Path[] {file, dir}, paths);
    }

    @Test
    void strings_joinAndRepeat() {
        assertEquals("a, b, c", StringUtils.join(List.of("a", "b", "c"), ", "));
        assertEquals("", StringUtils.join(List.of(), ", "));
        assertEquals("ababab", StringUtils.repeat("ab", 3));
        assertEquals("", StringUtils.repeat("ab", 0));
    }

    @Test
    void io_copyFlushClone(@TempDir Path dir) throws Exception {
        Path source = dir.resolve("source.txt");
        Files.writeString(source, "content");
        Path target = dir.resolve("copy.txt");
        IOUtils.copyUrlToFile(source.toUri().toURL(), target);
        assertEquals("content", Files.readString(target));
        IOUtils.copyUrlToFile(source.toUri().toString(), target);
        assertEquals("content", Files.readString(target));
        assertThrows(UncheckedIOException.class,
                () -> IOUtils.copyUrlToFile(dir.resolve("none.txt").toUri().toURL(), dir.resolve("x.txt")));

        Path cacheDir = dir.resolve("cache");
        Files.createDirectories(cacheDir);
        ByteArrayOutputStream report = new ByteArrayOutputStream();
        Path cached = IOUtils.copyUrlContentToCacheFile(source.toUri().toURL(), new PrintStream(report, true),
                cacheDir);
        assertEquals("content", Files.readString(cached));
        IOUtils.copyUrlContentToCacheFile(source.toUri().toURL(), new PrintStream(report, true), cacheDir);
        assertTrue(report.toString().contains("existing cached file"), report.toString());

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        IOUtils.copy(new ByteArrayInputStream("xyz".getBytes(StandardCharsets.UTF_8)), out);
        assertEquals("xyz", out.toString(StandardCharsets.UTF_8));
        IOUtils.flush(out);
        OutputStream failing = new OutputStream() {
            @Override
            public void write(int b) throws IOException {
                throw new IOException("w");
            }

            @Override
            public void flush() throws IOException {
                throw new IOException("f");
            }
        };
        assertThrows(UncheckedIOException.class, () -> IOUtils.flush(failing));
        assertThrows(UncheckedIOException.class,
                () -> IOUtils.copy(new ByteArrayInputStream(new byte[] {1}), failing));

        Sample clone = IOUtils.cloneBySerialization(new Sample("cloned"), getClass().getClassLoader());
        assertEquals("cloned", clone.name);
    }

    @Test
    void xml_createAndRead(@TempDir Path dir) throws Exception {
        Document document = XmlUtils.createDocument();
        document.appendChild(document.createElement("root"));
        assertEquals("root", document.getDocumentElement().getTagName());

        Path xml = dir.resolve("a.xml");
        Files.writeString(xml, "<project><name>n</name></project>");
        Document read = XmlUtils.documentFrom(xml.toFile());
        assertEquals("n", XmlUtils.directChildText(read.getDocumentElement(), "name"));
        assertThrows(RuntimeException.class, () -> XmlUtils.documentFrom(dir.resolve("missing.xml").toFile()));
        Path bad = dir.resolve("bad.xml");
        Files.writeString(bad, "<unclosed>");
        assertThrows(RuntimeException.class, () -> XmlUtils.documentFrom(bad.toFile()));
    }

    @Test
    void iterables_listOfAndSetOf() {
        List<String> source = new ArrayList<>(List.of("a", "b"));
        assertEquals(List.of("a", "b"), IterableUtils.listOf(source));
        Iterable<String> iterable = source::iterator;
        assertEquals(List.of("a", "b"), IterableUtils.listOf(iterable));
        Set<String> set = IterableUtils.setOf(iterable);
        assertEquals(new LinkedHashSet<>(List.of("a", "b")), set);
        assertEquals(Set.of("a"), IterableUtils.setOf(Set.of("a")));
    }
}
