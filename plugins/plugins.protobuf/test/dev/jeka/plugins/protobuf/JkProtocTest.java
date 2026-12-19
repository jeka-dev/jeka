/*
 * Copyright 2014-2026  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.plugins.protobuf;

import dev.jeka.core.internal.utils.SystemUtils;
import dev.jeka.core.api.system.JkException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class JkProtocTest {

    @TempDir
    Path tempDir;

    @Test
    void platformClassifier_supportedPlatforms_mapsToMavenClassifier() {
        assertEquals("osx-aarch_64", JkProtoc.platformClassifier("Mac OS X", "aarch64"));
        assertEquals("osx-x86_64", JkProtoc.platformClassifier("Mac OS X", "x86_64"));
        assertEquals("linux-x86_64", JkProtoc.platformClassifier("Linux", "amd64"));
        assertEquals("linux-aarch_64", JkProtoc.platformClassifier("Linux", "aarch64"));
        assertEquals("linux-ppcle_64", JkProtoc.platformClassifier("Linux", "ppc64le"));
        assertEquals("linux-s390_64", JkProtoc.platformClassifier("Linux", "s390x"));
        assertEquals("linux-x86_32", JkProtoc.platformClassifier("Linux", "i386"));
        assertEquals("windows-x86_64", JkProtoc.platformClassifier("Windows 11", "amd64"));
        assertEquals("windows-x86_32", JkProtoc.platformClassifier("Windows 10", "x86"));
    }

    @Test
    void platformClassifier_unsupportedPlatform_failsWithPlatformInMessage() {
        JkException e = assertThrows(JkException.class,
                () -> JkProtoc.platformClassifier("FreeBSD", "amd64"));
        assertTrue(e.getMessage().contains("os.name=FreeBSD"), e.getMessage());
        assertTrue(e.getMessage().contains("linux-x86_64"), e.getMessage());

        assertThrows(JkException.class, () -> JkProtoc.platformClassifier("Windows 11", "aarch64"));
        assertThrows(JkException.class, () -> JkProtoc.platformClassifier("Linux", "riscv64"));
    }

    @Test
    void platformClassifier_runningPlatform_isSupported() {
        assumeFalse(SystemUtils.IS_WINDOWS && "aarch64".equals(System.getProperty("os.arch")));
        assertNotNull(JkProtoc.platformClassifier(System.getProperty("os.name"), System.getProperty("os.arch")));
    }

    @Test
    void toMavenVersion_githubReleaseVersion_translated() {
        assertEquals("4.36.2", JkProtoc.toMavenVersion("36.2"));
        assertEquals("3.25.9", JkProtoc.toMavenVersion("25.9"));
        assertEquals("4.36.2", JkProtoc.toMavenVersion("4.36.2"));
        assertEquals("3.11.4", JkProtoc.toMavenVersion(" 3.11.4 "));
    }

    @Test
    void effectiveProtocVersion_followsProtobufVersionByDefault() {
        assertEquals(JkProtoc.DEFAULT_VERSION, JkProtobuf.of().effectiveProtocVersion());
        assertEquals("4.33.5", JkProtobuf.of().setProtobufVersion("4.33.5").effectiveProtocVersion());
        assertEquals(JkProtoc.DEFAULT_VERSION, JkProtobuf.of().setProtobufVersion("").effectiveProtocVersion());
        assertEquals("4.30.0", JkProtobuf.of().setProtobufVersion("4.33.5").setProtocVersion("4.30.0")
                .effectiveProtocVersion());
    }

    @Test
    void compile_protocFails_throwsWithProtocOutput() throws IOException {
        assumeFalse(SystemUtils.IS_WINDOWS, "The fake protoc is a shell script");
        Path protoc = fakeProtoc("echo 'foo.proto:1:1: Expected top-level statement' >&2; exit 3");
        Path protoDir = protoDir();

        JkException e = assertThrows(JkException.class, () -> JkProtoc.ofJava(tempDir.resolve("out"))
                .setProtocExecutable(protoc)
                .compile(protoDir));
        assertTrue(e.getMessage().contains("exited with code 3"), e.getMessage());
        assertTrue(e.getMessage().contains("Expected top-level statement"), e.getMessage());
    }

    @Test
    void compile_protocJarOptions_translated() throws IOException {
        assumeFalse(SystemUtils.IS_WINDOWS, "The fake protoc is a shell script");
        Path argsFile = tempDir.resolve("args.txt");
        Path protoc = fakeProtoc("for arg in \"$@\"; do printf '%s|' \"$arg\"; done > '" + argsFile + "'");
        Path protoDir = protoDir();
        Path outDir = tempDir.resolve("out");

        JkProtoc.ofJava(outDir)
                .setProtocExecutable(protoc)
                .addOptions("-v3.11.4", "--experimental_allow_proto3_optional")
                .compile(protoDir);

        String args = Files.readString(argsFile);
        assertEquals("--java_out=" + outDir + "|--experimental_allow_proto3_optional|--proto_path=" + protoDir
                + "|foo.proto|", args);
    }

    @Test
    void compile_noProtoFile_doesNotRunProtoc() throws IOException {
        assumeFalse(SystemUtils.IS_WINDOWS, "The fake protoc is a shell script");
        Path protoc = fakeProtoc("exit 1");

        JkProtoc.ofJava(tempDir.resolve("out"))
                .setProtocExecutable(protoc)
                .compile(Collections.emptyList());
    }

    private Path protoDir() throws IOException {
        Path protoDir = Files.createDirectories(tempDir.resolve("proto"));
        Files.writeString(protoDir.resolve("foo.proto"), "syntax = \"proto3\";\n");
        return protoDir;
    }

    private Path fakeProtoc(String script) throws IOException {
        Path file = tempDir.resolve("protoc");
        Files.writeString(file, "#!/bin/sh\n" + script + "\n");
        assertTrue(file.toFile().setExecutable(true));
        return file;
    }

}
