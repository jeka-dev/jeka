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

package dev.jeka.core.api.system;


import java.io.PrintStream;
import java.util.LinkedList;
import java.util.stream.Collectors;

/**
 * Log decorator that numbers tasks hierarchically, as in:
 * <pre>
 * Task 1: ...
 * Task 1.1: ...
 * Task 1.1.1: ...
 * Task 1.1.2: ...
 * </pre>
 */
public final class JkNumberLogDecorator extends JkLog.JkLogDecorator {

    private transient PrintStream out;

    private transient PrintStream err;

    private final LinkedList<Integer> stack = new LinkedList<>();

    private int next = 1;

    @Override
    protected void init(PrintStream out, PrintStream err) {
        this.out = out;
        this.err = err;
    }

    @Override
    PrintStream getOut() {
        return out;
    }

    @Override
    PrintStream getErr() {
        return err;
    }


    /**
     * Prints the specified event: errors and warnings go to the error stream, other events to the output stream.
     */
    public void handle(JkLog.JkLogEvent event) {
        JkLog.Type logType = event.getType();
        PrintStream outStream = getOut();
        PrintStream errStream = getErr();
        PrintStream stream = getOut();
        if (logType == JkLog.Type.ERROR || logType == JkLog.Type.WARN) {
            outStream.flush();
            stream = errStream;
        } else {
            errStream.flush();
        }
        String message = event.getMessage();
        if (logType == JkLog.Type.END_TASK) {
            if (!event.getMessage().isEmpty()) {
                errStream.flush();
                outStream.println(event.getMessage());
            }
            outStream.println();
            endTask();

        } else if (logType == JkLog.Type.START_TASK) {
            startNewTask();
            String title = String.format("Task %s: %s", toNumber(), message);
            errStream.flush();
            outStream.println();
            outStream.println(title);
        } else {
            stream.println(message);
        }
    }

    // Keeps the task numbers, so that the tasks of the copy are numbered as if run in sequence
    @Override
    JkLog.JkLogDecorator copy() {
        JkNumberLogDecorator result = new JkNumberLogDecorator();
        result.stack.addAll(this.stack);
        result.next = this.next;
        return result;
    }

    private void startNewTask() {
        stack.addLast(next);
    }

    private void endTask() {
        int last = stack.pollLast();
        next = last + 1;
    }

    private String toNumber() {
        return stack.stream().map(i -> Integer.toString(i)).collect(Collectors.joining("."));
    }








}
