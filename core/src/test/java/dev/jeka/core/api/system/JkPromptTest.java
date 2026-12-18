package dev.jeka.core.api.system;

import dev.jeka.core.internal.system.Prompt;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class JkPromptTest {

    // Piped answers: each question gets its own line
    @Test
    void ask_severalQuestions_readOneLineEach() {
        InputStream originalIn = System.in;
        System.setIn(new ByteArrayInputStream("first\nsecond\n".getBytes()));
        try {
            assertEquals("first", Prompt.ask("1? "));
            assertEquals("second", Prompt.ask("2? "));
            assertNull(Prompt.ask("3? "));
        } finally {
            System.setIn(originalIn);
        }
    }

}
