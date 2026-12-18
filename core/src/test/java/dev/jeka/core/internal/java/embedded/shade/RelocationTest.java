/*
 * Copyright 2014-2024  the original author or authors.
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

package dev.jeka.core.internal.java.embedded.shade;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RelocationTest {

    private final Relocation relocation = new Relocation("app/_shaded/", ShadedPackages.of(
            List.of("app/Main.class", "com/google/common/Mine.class"),
            List.of("com/google/gson/Gson.class",
                    "com/google/gson/internal/Excluder.class",
                    "com/google/gson/messages.properties",
                    "org/xml/sax/InputSource.class",
                    "META-INF/versions/11/com/google/gson/Recent.class")));

    @Test
    void relocatePath() {
        assertEquals("app/_shaded/com/google/gson/Gson", relocation.relocatePath("com/google/gson/Gson"));
        assertEquals("app/_shaded/com/google/gson/Gson.class", relocation.relocatePath("com/google/gson/Gson.class"));
        assertEquals("app/_shaded/com/google/gson/Gson$1", relocation.relocatePath("com/google/gson/Gson$1"));
        assertEquals("/app/_shaded/com/google/gson/messages.properties",
                relocation.relocatePath("/com/google/gson/messages.properties"));
        assertEquals("META-INF/versions/11/app/_shaded/com/google/gson/Recent.class",
                relocation.relocatePath("META-INF/versions/11/com/google/gson/Recent.class"));
    }

    @Test
    void relocatePath_notShaded_unchanged() {
        assertEquals("app/Main", relocation.relocatePath("app/Main"));
        assertEquals("com/google/common/Mine", relocation.relocatePath("com/google/common/Mine"));
        assertEquals("org/xml/sax/InputSource", relocation.relocatePath("org/xml/sax/InputSource"));
        assertEquals("java/lang/String", relocation.relocatePath("java/lang/String"));
        assertEquals("com", relocation.relocatePath("com"));
        assertEquals("META-INF/MANIFEST.MF", relocation.relocatePath("META-INF/MANIFEST.MF"));
        assertEquals("Gson", relocation.relocatePath("Gson"));
    }

    @Test
    void relocateClassName() {
        assertEquals("app._shaded.com.google.gson.Gson", relocation.relocateClassName("com.google.gson.Gson"));
        assertEquals("app._shaded.com.google.gson.internal",
                relocation.relocateClassName("com.google.gson.internal"));
        assertEquals("app.Main", relocation.relocateClassName("app.Main"));
        assertEquals("java.lang.String", relocation.relocateClassName("java.lang.String"));
        assertEquals("com/google/gson/Gson", relocation.relocateClassName("com/google/gson/Gson"));
    }

    @Test
    void relocateString() {
        assertEquals("app._shaded.com.google.gson.Gson", relocation.relocateString("com.google.gson.Gson"));
        assertEquals("app/_shaded/com/google/gson/Gson", relocation.relocateString("com/google/gson/Gson"));
        assertEquals("Lapp/_shaded/com/google/gson/Gson;", relocation.relocateString("Lcom/google/gson/Gson;"));
        assertEquals("[[Lapp/_shaded/com/google/gson/Gson;", relocation.relocateString("[[Lcom/google/gson/Gson;"));
        assertEquals("Ljava/lang/String;", relocation.relocateString("Ljava/lang/String;"));
        assertEquals("Hello com.google.gson.Gson", relocation.relocateString("Hello com.google.gson.Gson"));
        assertEquals("", relocation.relocateString(""));
    }

}
