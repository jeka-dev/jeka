package dev.jeka.core.tool;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertTrue;

class MasterCmdLineFieldValuesTest {

    @Test
    void withoutMasterRunbase_isEmpty() throws Exception {
        Field masterField = JkRunbase.class.getDeclaredField("MASTER");
        masterField.setAccessible(true);
        Object previous = masterField.get(null);
        try {
            JkRunbase.setMaster(null);
            assertTrue(JkRunbase.masterCmdLineFieldValues().toList().isEmpty());
        } finally {
            masterField.set(null, previous);
        }
    }

}
