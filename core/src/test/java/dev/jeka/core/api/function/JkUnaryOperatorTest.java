package dev.jeka.core.api.function;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JkUnaryOperatorTest {

    @Test
    void andThen_appliesThisThenOther() {
        JkUnaryOperator<String> addA = s -> s + "a";
        JkUnaryOperator<String> addB = s -> s + "b";
        assertEquals("_ab", addA.andThen(addB).apply("_"));
    }
}
