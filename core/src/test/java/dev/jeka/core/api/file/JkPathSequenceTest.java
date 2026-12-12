package dev.jeka.core.api.file;

import dev.jeka.core.api.utils.JkUtilsIO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.nio.file.Paths;

class JkPathSequenceTest {

    @Test
    void testSerialize() {
        Path path1 = Paths.get("path1");
        Path path2 = Paths.get("path2");
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        JkUtilsIO.serialize(JkPathSequence.of(path1, path2), baos);
        JkPathSequence deser = JkUtilsIO.deserialize(new ByteArrayInputStream(baos.toByteArray()));
        Assertions.assertEquals(path1, deser.toList().get(0));
        Assertions.assertEquals(path2, deser.toList().get(1));
        Assertions.assertEquals(2, deser.toList().size());
    }

    // Read without reflection on the final field (JDK 26 warns about it), through the factory: entries stay
    // unmodifiable, as those of a sequence created directly.
    @Test
    void serialize_readBackThroughFactory_entriesUnmodifiable() {
        JkPathSequence original = JkPathSequence.of(Paths.get("a"), Paths.get("b/c"));
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        JkUtilsIO.serialize(original, baos);
        JkPathSequence deser = JkUtilsIO.deserialize(new ByteArrayInputStream(baos.toByteArray()));
        Assertions.assertEquals(original, deser);
        Assertions.assertThrows(UnsupportedOperationException.class, () -> deser.toList().add(Paths.get("d")));
    }

}