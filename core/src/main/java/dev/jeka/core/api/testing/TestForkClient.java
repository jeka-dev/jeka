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

package dev.jeka.core.api.testing;

import java.io.*;
import java.net.InetAddress;
import java.net.Socket;
import java.util.List;

/*
 * Fork side of TestForkPool: takes the units to run from the pool, and sends it the output of each unit once done.
 * The standard output and error streams are captured while a unit runs.
 */
final class TestForkClient implements JkInternalJunitDoer.UnitDispatcher, Closeable {

    private final Socket socket;

    private final DataInputStream in;

    private final DataOutputStream out;

    private final int forkEvery;

    private final CapturingStream capture;

    private int runCount;

    private TestForkClient(TestForkPool.DispatchInfo info, CapturingStream capture) throws IOException {
        this.socket = new Socket(InetAddress.getLoopbackAddress(), info.port);
        this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        this.out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        this.forkEvery = info.forkEvery;
        this.capture = capture;
        out.writeUTF(info.token);
        out.writeInt(info.sessionId);
        out.flush();
    }

    /*
     * Connects to the pool, and redirects the standard output and error streams to a capturing stream.
     */
    static TestForkClient connect(TestForkPool.DispatchInfo info) {
        CapturingStream capture = new CapturingStream(System.out, System.err);  // NOSONAR: captures the console
        try {
            TestForkClient client = new TestForkClient(info, capture);
            capture.install();
            return client;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot connect to the test dispatcher", e);
        }
    }

    @Override
    public synchronized void registerUnits(List<String> ids, List<String> labels) {
        try {
            out.writeUTF(TestForkPool.CMD_UNITS);
            out.writeInt(ids.size());
            for (int i = 0; i < ids.size(); i++) {
                out.writeUTF(ids.get(i));
                out.writeUTF(labels.get(i));
            }
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public synchronized String next() {
        try {
            if (forkEvery > 0 && runCount >= forkEvery) {
                out.writeUTF(TestForkPool.CMD_QUOTA);
                out.flush();
                return null;
            }
            out.writeUTF(TestForkPool.CMD_NEXT);
            out.flush();
            String id = in.readUTF();
            return id.isEmpty() ? null : id;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void unitStarted(String id) {
        capture.start();
    }

    @Override
    public synchronized void unitFinished(String id, long durationMillis, JkTestResult result) {
        runCount++;
        byte[] output = capture.stop();
        try {
            out.writeUTF(TestForkPool.CMD_DONE);
            out.writeUTF(id);
            out.writeLong(durationMillis);
            byte[] serializedResult = serialize(result);
            out.writeInt(serializedResult.length);
            out.write(serializedResult);
            out.writeInt(output.length);
            out.write(output);
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] serialize(JkTestResult result) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream objectOut = new ObjectOutputStream(bytes)) {
            objectOut.writeObject(result);
        }
        return bytes.toByteArray();
    }

    @Override
    public void close() throws IOException {
        capture.uninstall();
        socket.close();
    }

    /*
     * Writes on the original streams, or in a buffer shared by both while a unit runs.
     */
    private static final class CapturingStream {

        private final PrintStream originalOut;

        private final PrintStream originalErr;

        private ByteArrayOutputStream buffer;  // guarded by this

        CapturingStream(PrintStream originalOut, PrintStream originalErr) {
            this.originalOut = originalOut;
            this.originalErr = originalErr;
        }

        // Redirects the standard output and error streams to this one
        void install() {
            System.setOut(new PrintStream(new Target(originalOut), true));
            System.setErr(new PrintStream(new Target(originalErr), true));
        }

        void uninstall() {
            System.out.flush();  // NOSONAR: restores the console streams
            System.err.flush();  // NOSONAR
            System.setOut(originalOut);
            System.setErr(originalErr);
        }

        synchronized void start() {
            buffer = new ByteArrayOutputStream();
        }

        byte[] stop() {
            // Outside the lock: a writing thread holds the print stream lock, then takes this one
            System.out.flush();  // NOSONAR: flushes the captured console streams
            System.err.flush();  // NOSONAR
            synchronized (this) {
                byte[] result = buffer == null ? new byte[0] : buffer.toByteArray();
                buffer = null;
                return result;
            }
        }

        private final class Target extends OutputStream {

            private final OutputStream original;

            Target(OutputStream original) {
                this.original = original;
            }

            @Override
            public void write(int b) throws IOException {
                synchronized (CapturingStream.this) {
                    if (buffer != null) {
                        buffer.write(b);
                    } else {
                        original.write(b);
                    }
                }
            }

            @Override
            public void write(byte[] bytes, int off, int len) throws IOException {
                synchronized (CapturingStream.this) {
                    if (buffer != null) {
                        buffer.write(bytes, off, len);
                    } else {
                        original.write(bytes, off, len);
                    }
                }
            }

            @Override
            public void flush() throws IOException {
                original.flush();
            }
        }
    }

}
