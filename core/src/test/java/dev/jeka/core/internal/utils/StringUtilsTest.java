package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Test;

import java.util.LinkedList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StringUtilsTest {

    @Test
    public void extractVariableToken() {
        assertEquals(new LinkedList(), StringUtils.extractVariableToken("kjlkjlkjljl"));
        assertEquals(List.of("foo", "bar"),
                StringUtils.extractVariableToken("yuiy ${foo} ds${bar}"));
        assertEquals(List.of("foo"),
                StringUtils.extractVariableToken("yuiy $${foo} d"));

    }

    @Test
    public void substringAfterLast() {
        assertEquals("eee", StringUtils.substringAfterLast("toto=eee", "toto="));
        assertEquals("", StringUtils.substringAfterLast("toto=", "toto="));
        assertEquals("", StringUtils.substringAfterLast("toto=", ""));
        assertEquals("", StringUtils.substringAfterLast("toto=", "a"));
    }

    @Test
    public void withMarginLeft() {
        String paragraph = "Aaaaaaaa aaaa aaa1\nBnnnnnnb  bbb2\nCCCccccccccc";
        System.out.println("------");
        System.out.print(StringUtils.withLeftMargin(paragraph, "  "));
        System.out.println("------");
    }

    @Test
    public void shortenPackageName() {
        assertEquals("c.e.MyClass.myMethod", StringUtils.shortenPackageName("com.example.MyClass.myMethod"));
        assertEquals("c.e.MyClass", StringUtils.shortenPackageName("com.example.MyClass"));
    }

    @Test
    public void removePackagePrefix() {
        assertEquals("MyClass.myMethod", StringUtils.removePackagePrefix("com.example.MyClass.myMethod"));
        assertEquals("MyClass", StringUtils.removePackagePrefix("com.example.MyClass"));
    }

    @Test
    public void testSplitWhiteSpaves() {
        List<String> tokens = StringUtils.splitWhiteSpaces(null);
        assertTrue(tokens.isEmpty());
    }

    @Test
    void matchesPattern_shouldHandleVariousPatterns() {
        // Test exact matches
        assertTrue(StringUtils.matchesPattern("hello", "hello"));
        assertTrue(StringUtils.matchesPattern("", ""));

        // Test single wildcard matches
        assertTrue(StringUtils.matchesPattern("hello", "h*"));
        assertTrue(StringUtils.matchesPattern("hello", "*o"));
        assertTrue(StringUtils.matchesPattern("hello", "h*o"));
        assertTrue(StringUtils.matchesPattern("hello", "*"));

        // Test multiple wildcards
        assertTrue(StringUtils.matchesPattern("hello world", "h*w*"));
        assertTrue(StringUtils.matchesPattern("hello world", "*e*o*"));
        assertTrue(StringUtils.matchesPattern("abc def ghi", "a*e*i"));

        // Test wildcard matching empty sequences
        assertTrue(StringUtils.matchesPattern("hello", "h*e*l*l*o"));
        assertTrue(StringUtils.matchesPattern("test", "t*e*s*t*"));

        // Test non-matches
        assertFalse(StringUtils.matchesPattern("hello", "world"));
        assertFalse(StringUtils.matchesPattern("hello", "h*x"));
        assertFalse(StringUtils.matchesPattern("hello", "x*o"));
        assertFalse(StringUtils.matchesPattern("hello", "hello world"));

        // Test null handling
        assertTrue(StringUtils.matchesPattern(null, null));
        assertFalse(StringUtils.matchesPattern("hello", null));
        assertFalse(StringUtils.matchesPattern(null, "hello"));

        // Test edge cases
        assertTrue(StringUtils.matchesPattern("", "*"));
        assertTrue(StringUtils.matchesPattern("test", "****"));
        assertFalse(StringUtils.matchesPattern("", "a"));
        assertFalse(StringUtils.matchesPattern("test", ""));

        // Test complex patterns
        assertTrue(StringUtils.matchesPattern("com.example.MyClass", "com.*Class"));
        assertTrue(StringUtils.matchesPattern("file.txt", "*.txt"));
        assertTrue(StringUtils.matchesPattern("HelloWorld", "*World"));
        assertFalse(StringUtils.matchesPattern("com.example.MyClass", "com.*Service"));
    }

}