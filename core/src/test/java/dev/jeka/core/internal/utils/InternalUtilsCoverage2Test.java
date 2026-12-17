package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class InternalUtilsCoverage2Test {

    @Test
    void parseCommandline_quotesAndSpaces() {
        assertArrayEquals(new String[0], StringUtils.parseCommandline(null));
        assertArrayEquals(new String[0], StringUtils.parseCommandline(""));
        assertArrayEquals(new String[] {"a", "b c", "d e", "", "f"},
                StringUtils.parseCommandline("a  'b c' \"d e\" '' f"));
        assertArrayEquals(new String[] {"x'y"}, StringUtils.parseCommandline("\"x'y\""));
        assertArrayEquals(new String[] {"x\"y"}, StringUtils.parseCommandline("'x\"y'"));
        assertThrows(IllegalArgumentException.class, () -> StringUtils.parseCommandline("a 'b"));
        assertThrows(IllegalArgumentException.class, () -> StringUtils.parseCommandline("a \"b"));
    }

    @Test
    void strings_smallHelpers() {
        assertNull(StringUtils.emptyToNull(" "));
        assertEquals("a", StringUtils.emptyToNull("a"));
        assertTrue(StringUtils.startsWithUpperCase("Abc"));
        assertFalse(StringUtils.startsWithUpperCase("abc"));
        assertFalse(StringUtils.startsWithUpperCase(""));
        assertEquals(List.of(), StringUtils.splitWhiteSpaces(null));
        assertEquals(List.of(), StringUtils.splitWhiteSpaces("  "));
        assertEquals(List.of("a", "b"), StringUtils.splitWhiteSpaces(" a b "));
    }

    @Test
    void time_formatMillis() {
        assertEquals("5ms", TimeUtils.formatMillis(5));
        assertEquals("1s5ms", TimeUtils.formatMillis(1005));
        assertEquals("1m3s20ms", TimeUtils.formatMillis(63_020));
        assertEquals("2h1m0ms", TimeUtils.formatMillis(2 * 3_600_000 + 60_000));
    }

    @Test
    void processor_describesArchitectures() {
        String[][] cases = {{"x86", "x86"}, {"amd64", "x86_64"}, {"aarch64", "aarch_64"}, {"ia64", null},
                {"ppc", null}, {"ppc64", null}};
        for (String[] c : cases) {
            SystemUtils.Processor processor = SystemUtils.getProcessor(c[0]);
            assertNotNull(processor, c[0]);
            assertNotEquals(processor.is32Bit(), processor.is64Bit(), c[0]);
            int types = (processor.isX86() ? 1 : 0) + (processor.isAarch64() ? 1 : 0)
                    + (processor.isIA64() ? 1 : 0) + (processor.isPPC() ? 1 : 0);
            assertEquals(1, types, c[0]);
            assertNotNull(processor.toString());
            if (c[1] != null) {
                assertEquals(c[1], processor.toMavenArch(), c[0]);
            }
        }
        assertNull(SystemUtils.getProcessor("no-such-arch"));
        assertEquals(SystemUtils.getProcessor(SystemUtils.Processor.OS_ARCH), SystemUtils.getProcessor());
    }

    @Test
    void system_sleepAndJoin() {
        long start = System.nanoTime();
        SystemUtils.sleep(5);
        assertTrue(System.nanoTime() - start >= 5_000_000);
        Thread thread = new Thread(() -> SystemUtils.sleep(1));
        thread.start();
        SystemUtils.join(thread);
        assertFalse(thread.isAlive());

        Thread.currentThread().interrupt();
        assertThrows(RuntimeException.class, () -> SystemUtils.sleep(1000));
        assertTrue(Thread.interrupted(), "the interrupted status is restored");
    }

    public interface Greeter {
        String greet(String name);

        String missing();
    }

    public static class PlainGreeter {
        public String greet(String name) {
            return "hi " + name;
        }
    }

    @Test
    void reflectionProxy_delegatesBySignature() {
        Greeter greeter = ReflectUtils.createReflectionProxy(Greeter.class, new PlainGreeter());
        assertEquals("hi bob", greeter.greet("bob"));
        assertThrows(RuntimeException.class, greeter::missing);
    }

    @Test
    void iterables_mapOf() {
        Map<String, Integer> map = IterableUtils.mapOf("a", 1, "b", 2);
        assertEquals(Map.of("a", 1, "b", 2), map);
    }

    @Test
    void paths_moreHelpers(@TempDir Path dir) throws Exception {
        Path nested = dir.resolve("x/y/z.txt");
        PathUtils.createFileSafely(nested);
        assertTrue(Files.exists(nested));
        PathUtils.createFileSafely(nested);  // already exists: no-op

        assertEquals(3, PathUtils.walk(dir.resolve("x")).count());
        PathUtils.deleteQuietly(dir.resolve("x"), true);
        assertFalse(Files.exists(dir.resolve("x")));
        PathUtils.deleteQuietly(dir.resolve("none"), false);

        Path zip = dir.resolve("z.zip");
        try (PathUtils.ZipRoot root = PathUtils.zipRoot(zip)) {
            Supplier<Path> supplier = root;
            Files.writeString(supplier.get().resolve("in.txt"), "zipped");
        }
        try (PathUtils.ZipRoot root = PathUtils.zipRoot(zip)) {
            assertEquals("zipped", Files.readString(root.get().resolve("in.txt")));
        }
    }
}
