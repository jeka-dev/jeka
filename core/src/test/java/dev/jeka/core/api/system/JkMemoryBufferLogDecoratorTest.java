package dev.jeka.core.api.system;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkMemoryBufferLogDecoratorTest {

    @Test
    void activateThenInactivate_restoresState() {
        JkLog.JkState.save();
        try {
            JkLog.setDecorator(JkLog.Style.INDENT);
            JkMemoryBufferLogDecorator.activateOnJkLog();
            assertTrue(JkMemoryBufferLogDecorator.isActive());
            JkLog.info("buffered message");
            JkMemoryBufferLogDecorator.flush();
            JkMemoryBufferLogDecorator.inactivateOnJkLog();
            assertFalse(JkMemoryBufferLogDecorator.isActive());
        } finally {
            JkLog.JkState.restore();
        }
    }

}
