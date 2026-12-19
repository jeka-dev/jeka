package dev.jeka.core.api.depmanagement.publication;

import dev.jeka.core.internal.depmanagement.engine.Publisher;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class JkInternalPublisherTest {

    @TempDir
    Path artifactDir;

    @Test
    void of_contextClassLoaderWithoutJeka_loadsNativePublisher() {
        // As when jeka-core is embedded in another tool (e.g. a background task of an IDE plugin)
        Thread thread = Thread.currentThread();
        ClassLoader contextClassLoader = thread.getContextClassLoader();
        thread.setContextClassLoader(ClassLoader.getPlatformClassLoader());
        try {
            assertNotNull(Publisher.of(JkRepoSet.ofLocal(), artifactDir));
        } finally {
            thread.setContextClassLoader(contextClassLoader);
        }
    }

}
