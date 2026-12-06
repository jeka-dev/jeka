package dev.jeka.core.api.file;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JkPathTreeSetTest {

    @Test
    void mergeDuplicateRoots_3treesIncluding2havingSameRoot_result2Trees() {
        JkPathTree tree1 = JkPathTree.of(Paths.get("a")).andMatching("**/*.txt");
        JkPathTree tree2 = JkPathTree.of(Paths.get("b")).andMatching("**/*.zip");
        JkPathTree tree3 = JkPathTree.of(Paths.get("a")).andMatching("**/*.xml");
        JkPathTreeSet treeSet = JkPathTreeSet.of(tree1, tree2, tree3).mergeDuplicateRoots();
        assertEquals(2, treeSet.toList().size());
        JkPathTree merged = treeSet.toList().get(0);
        assertEquals(tree1.getRoot(), merged.getRoot());
        assertTrue(merged.getMatcher().matches(merged.getRoot().resolve("foo/bar.txt")));
        assertTrue(merged.getMatcher().matches(merged.getRoot().resolve("foo/bar.xml")));
    }

    @Test
    void watch_runSetToFalse_stops(@org.junit.jupiter.api.io.TempDir Path tempDir) throws Exception {
        java.util.concurrent.atomic.AtomicBoolean run = new java.util.concurrent.atomic.AtomicBoolean(true);
        JkPathTreeSet treeSet = JkPathTreeSet.of(JkPathTree.of(tempDir));
        Thread watcher = new Thread(() -> treeSet.watch(10, run, changes -> { }));
        watcher.start();
        watcher.join(200);  // lets the watch loop run a few times
        run.set(false);
        watcher.join(5_000);
        org.junit.jupiter.api.Assertions.assertFalse(watcher.isAlive());
    }
}
