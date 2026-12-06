package dev.jeka.core.api.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkUtilsReflectTest {

    @SuppressWarnings("unused")
    public static int twice(short value) {
        return value * 2;
    }

    @Test
    void invokeStaticMethod_shortParameter_isFound() {
        int result = JkUtilsReflect.invokeStaticMethod(JkUtilsReflectTest.class, "twice", (short) 3);
        assertEquals(6, result);
    }
}
