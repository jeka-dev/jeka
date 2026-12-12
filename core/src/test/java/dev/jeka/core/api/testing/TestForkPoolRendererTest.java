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

package dev.jeka.core.api.testing;

import dev.jeka.core.api.system.JkLog;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class TestForkPoolRendererTest {

    private static final String MARGIN = "      ";  // a task level of the indent log decorator

    // The live block is redrawn in place, indented as the task running the tests, and removed at the end
    @Test
    void liveBlock_indented_showsEachFork_removedAtEnd() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        JkLog.JkState.save();
        PrintStream systemOut = System.out;
        PrintStream systemErr = System.err;
        JkLog.setDecorator(JkLog.Style.INDENT);
        PrintStream initialOut = JkLog.getOutPrintStream();
        PrintStream initialErr = JkLog.getErrPrintStream();
        PrintStream stream = new PrintStream(bytes, true);
        JkLog.redirect(stream, stream);
        List<String> midRun;
        try {
            JkLog.startTask("execute-tests");
            TestForkPool.Renderer renderer = new TestForkPool.Renderer(JkTestProcessor.JkProgressStyle.BAR, 2,
                    JkLog.getOutPrintStream(), true);
            renderer.start(3);
            renderer.unitStarted(1, "a.ATest");
            renderer.unitStarted(2, "b.BTest");
            renderer.processOutput("A JVM warning\n");
            renderer.processOutput("A JVM warning\n");  // printed once
            renderer.unitDone(1, "a.ATest", true, new byte[0]);
            renderer.unitStarted(1, "c.CTest");
            midRun = screen(bytes.toString(StandardCharsets.UTF_8));
            renderer.unitDone(2, "b.BTest", false, new byte[0]);
            renderer.unitDone(1, "c.CTest", false, new byte[0]);
            renderer.end();
            JkLog.info("After the tests");
            JkLog.endTask();
        } finally {
            JkLog.redirect(initialOut, initialErr);
            JkLog.JkState.restore();
            System.setOut(systemOut);
            System.setErr(systemErr);
        }
        String raw = bytes.toString(StandardCharsets.UTF_8);

        assertTrue(midRun.contains(MARGIN + "Found 3 test containers, run in 2 forked JVMs."), midRun.toString());
        assertTrue(midRun.contains(MARGIN + "A JVM warning"), midRun.toString());
        assertEquals(1, midRun.stream().filter(line -> line.contains("A JVM warning")).count(), midRun.toString());
        assertTrue(midRun.stream().anyMatch(line -> line.startsWith(MARGIN + "Testing [") && line.contains("1/3")
                && line.contains("1 failed")), midRun.toString());
        assertTrue(midRun.contains(MARGIN + "  #1 CTest (0s)"), midRun.toString());
        assertTrue(midRun.contains(MARGIN + "  #2 BTest (0s)"), midRun.toString());

        List<String> end = screen(raw);
        assertFalse(end.stream().anyMatch(line -> line.contains("Testing [") || line.contains("#1")), end.toString());
        assertTrue(end.contains(MARGIN + "After the tests"), end.toString());
    }

    // Replays the output as a terminal does: line feeds, carriage returns, cursor up, clear to the end of screen
    private static List<String> screen(String output) {
        List<StringBuilder> lines = new ArrayList<>();
        lines.add(new StringBuilder());
        int row = 0;
        int col = 0;
        Matcher csi = Pattern.compile("\u001B\\[([0-9;]*)([A-Za-z])").matcher(output);
        int i = 0;
        while (i < output.length()) {
            if (csi.find(i) && csi.start() == i) {
                int n = csi.group(1).isEmpty() ? 1 : Integer.parseInt(csi.group(1).split(";")[0]);
                if (csi.group(2).equals("A")) {
                    row = Math.max(0, row - n);
                } else if (csi.group(2).equals("J")) {
                    lines.get(row).setLength(Math.min(col, lines.get(row).length()));
                    while (lines.size() > row + 1) {
                        lines.remove(lines.size() - 1);
                    }
                }
                i = csi.end();
                continue;
            }
            char c = output.charAt(i++);
            if (c == '\r') {
                col = 0;
            } else if (c == '\n') {
                row++;
                col = 0;
                while (lines.size() <= row) {
                    lines.add(new StringBuilder());
                }
            } else {
                StringBuilder line = lines.get(row);
                while (line.length() < col) {
                    line.append(' ');
                }
                if (col < line.length()) {
                    line.setCharAt(col, c);
                } else {
                    line.append(c);
                }
                col++;
            }
        }
        List<String> result = new ArrayList<>();
        lines.forEach(line -> result.add(line.toString().replaceAll("\\s+$", "")));
        return result;
    }

}
