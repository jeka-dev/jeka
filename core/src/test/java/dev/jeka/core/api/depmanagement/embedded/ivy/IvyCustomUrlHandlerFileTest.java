package dev.jeka.core.api.depmanagement.embedded.ivy;

import dev.jeka.core.api.depmanagement.JkRepoSet;
import org.apache.ivy.util.url.URLHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

// File URLs go through the non-HTTP branches, without network
class IvyCustomUrlHandlerFileTest {

    @Test
    void downloadAndUrlInfo_fileUrl(@TempDir Path tempDir) throws Exception {
        Path source = tempDir.resolve("source.txt");
        Files.writeString(source, "content");
        URL url = source.toUri().toURL();
        IvyCustomUrlHandler handler = IvyCustomUrlHandler.of(JkRepoSet.of());

        File dest = tempDir.resolve("dest.txt").toFile();
        handler.download(url, dest, null, null);
        assertEquals("content", Files.readString(dest.toPath()));

        URLHandler.URLInfo info = handler.getURLInfo(url, null);
        assertTrue(info.isReachable());
        assertEquals(7, info.getContentLength());

        Path empty = Files.createFile(tempDir.resolve("empty.txt"));
        assertFalse(handler.getURLInfo(empty.toUri().toURL(), null).isReachable());
    }

}
