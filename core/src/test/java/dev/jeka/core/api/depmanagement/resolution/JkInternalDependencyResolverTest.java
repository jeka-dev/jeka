package dev.jeka.core.api.depmanagement.resolution;

import dev.jeka.core.internal.depmanagement.engine.DependencyResolver;
import dev.jeka.core.api.depmanagement.JkRepoSet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class JkInternalDependencyResolverTest {

    @Test
    void of_contextClassLoaderWithoutJeka_loadsNativeEngine() {
        // As when jeka-core is embedded in another tool (e.g. a background task of an IDE plugin)
        Thread thread = Thread.currentThread();
        ClassLoader contextClassLoader = thread.getContextClassLoader();
        thread.setContextClassLoader(ClassLoader.getPlatformClassLoader());
        try {
            assertNotNull(DependencyResolver.of(JkRepoSet.ofLocal()));
        } finally {
            thread.setContextClassLoader(contextClassLoader);
        }
    }

}
