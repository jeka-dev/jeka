package dev.jeka.samples.jib;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GreetingTest {

    @Test
    void toJson_containsMessage() {
        assertTrue(Greeting.of("Hi").toJson().startsWith("{\"message\":\"Hi\","));
    }

    @Test
    void of_noGreeting_defaultMessage() {
        assertEquals("Hello", Greeting.of(null).message());
        assertEquals("Hello", Greeting.of(" ").message());
    }

}
