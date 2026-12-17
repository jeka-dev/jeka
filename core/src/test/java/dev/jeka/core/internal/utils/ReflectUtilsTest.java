package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReflectUtilsTest {

    @SuppressWarnings("unused")
    public static int twice(short value) {
        return value * 2;
    }

    @Test
    void invokeStaticMethod_shortParameter_isFound() {
        int result = ReflectUtils.invokeStaticMethod(ReflectUtilsTest.class, "twice", (short) 3);
        assertEquals(6, result);
    }
}
