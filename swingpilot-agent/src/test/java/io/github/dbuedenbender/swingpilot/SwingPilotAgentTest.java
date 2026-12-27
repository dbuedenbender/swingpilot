/*
 * Copyright 2026 SwingPilot contributors
 * Derived from FxPilot 1.1.1 (https://github.com/dbuedenbender/fxpilot), Copyright 2026 FxPilot contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.dbuedenbender.swingpilot;

import org.junit.After;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.lang.management.ManagementFactory;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * The agent entry points are normally loaded by the JVM through {@code -javaagent}; these tests call
 * them directly. {@code Instrumentation} is not used by the implementation, so {@code null} is enough.
 */
public class SwingPilotAgentTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    @After
    public void stop() {
        SwingPilotServer.stop();
        System.clearProperty("swingpilot.port");
        System.clearProperty("swingpilot.token");
        System.clearProperty("swingpilot.tokenDir");
    }

    @Test
    public void startsEndpointFromAgentArguments() {
        SwingPilotAgent.premain("port = 0, token = secret", null);
        assertTrue(SwingPilotServer.isRunning());
        assertTrue(SwingPilotServer.port() > 0);
    }

    @Test
    public void fallsBackToThePortProperty() {
        System.setProperty("swingpilot.port", "0");
        System.setProperty("swingpilot.token", "none");
        SwingPilotAgent.agentmain(null, null);
        assertTrue(SwingPilotServer.isRunning());
    }

    @Test
    public void ignoresUnknownArgumentsAndABlankPort() {
        SwingPilotAgent.premain("unknown,also=ignored,port= ", null);
        assertFalse(SwingPilotServer.isRunning());
    }

    private static ServerSocket busyPort() throws Exception {
        return new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
    }

    private static boolean runsWithin(long millis) throws InterruptedException {
        long deadline = System.nanoTime() + millis * 1000000;
        while (!SwingPilotServer.isRunning() && System.nanoTime() - deadline < 0) {
            Thread.sleep(50);
        }
        return SwingPilotServer.isRunning();
    }

    @Test
    public void waitsForABusyPortWithoutDelayingTheApplication() throws Exception {
        int port;
        try (ServerSocket busy = busyPort()) {
            port = busy.getLocalPort();
            long start = System.nanoTime();
            SwingPilotAgent.premain("port=" + port + ",token=secret", null);
            assertTrue("premain returns at once", System.nanoTime() - start < 5000L * 1000000);
            assertFalse(SwingPilotServer.isRunning());
        }
        assertTrue(runsWithin(5000));
        assertEquals(port, SwingPilotServer.port());
        assertEquals(200, RawHttp.get("/health", "X-SwingPilot-Token: secret").status);
    }

    @Test
    public void stopCancelsWaitingForABusyPort() throws Exception {
        try (ServerSocket busy = busyPort()) {
            SwingPilotAgent.premain("port=" + busy.getLocalPort() + ",token=secret", null);
            SwingPilotServer.stop();
        }
        assertFalse(runsWithin(1000));
    }

    @Test
    public void givesUpWhenThePortStaysBusy() throws Exception {
        try (ServerSocket busy = busyPort()) {
            SwingPilotServer.startRetrying(busy.getLocalPort(), "secret", 300);
            Thread.sleep(1000);
        }
        assertFalse(runsWithin(1000));
    }

    @Test
    public void startDoesNotRetry() throws Exception {
        try (ServerSocket busy = busyPort()) {
            SwingPilotServer.start(busy.getLocalPort(), "secret");
        }
        assertFalse(runsWithin(1000));
    }

    @Test
    public void aLaterLoadWithAFreePortStartsWhileARetryIsPending() throws Exception {
        try (ServerSocket busy = busyPort()) {
            SwingPilotAgent.premain("port=" + busy.getLocalPort() + ",token=secret", null);
            assertFalse(SwingPilotServer.isRunning());
            SwingPilotAgent.agentmain("port=0,token=secret", null);
            assertTrue(SwingPilotServer.isRunning());
        }
    }

    @Test
    public void aLaterLoadWithABusyPortReplacesThePendingRetry() throws Exception {
        int port;
        try (ServerSocket second = busyPort()) {
            port = second.getLocalPort();
            try (ServerSocket first = busyPort()) {
                SwingPilotAgent.premain("port=" + first.getLocalPort() + ",token=secret", null);
                SwingPilotAgent.agentmain("port=" + port + ",token=secret", null);
            }
            assertFalse(runsWithin(1000));
        }
        assertTrue(runsWithin(5000));
        assertEquals(port, SwingPilotServer.port());
    }

    /** Open handles (Windows) or file descriptors (elsewhere) of this JVM. */
    private static long openHandles() throws Exception {
        String pid = ManagementFactory.getRuntimeMXBean().getName().replaceFirst("@.*", "");
        if (!System.getProperty("os.name").startsWith("Windows")) {
            String[] open = new File("/proc/" + pid + "/fd").list();
            Assume.assumeTrue("needs /proc", open != null);
            return open.length;
        }
        Process p = new ProcessBuilder("powershell", "-NoProfile", "-Command", "(Get-Process -Id " + pid + ").HandleCount")
                .redirectErrorStream(true).start();
        p.getOutputStream().close();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            return Long.parseLong(in.readLine().trim());
        }
    }

    @Test
    public void aBusyPortDoesNotLeakSockets() throws Exception {
        try (ServerSocket busy = busyPort()) {
            SwingPilotServer.start(busy.getLocalPort(), "secret");
            openHandles();
            long before = openHandles();
            for (int i = 0; i < 300; i++) {
                SwingPilotServer.start(busy.getLocalPort(), "secret");
            }
            long added = openHandles() - before;
            assertTrue(added + " handles left by 300 failed starts", added < 150);
        }
    }

    private static FileChannel lockTokenFile(Path dir, int port) throws Exception {
        FileChannel channel = FileChannel.open(dir.resolve("." + port + ".token.lock"), StandardOpenOption.CREATE,
                StandardOpenOption.WRITE);
        channel.lock();
        return channel;
    }

    private static Thread retryThread() {
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.getName().equals("swingpilot-bind-retry")) {
                return t;
            }
        }
        throw new AssertionError("no retry is pending");
    }

    /** Returns once the retry has bound the port, so it is about to write its token file. */
    private static void waitUntilBound(int port) throws Exception {
        long deadline = System.nanoTime() + 5000L * 1000000;
        while (true) {
            try {
                new Socket(InetAddress.getLoopbackAddress(), port).close();
                return;
            } catch (ConnectException e) {
                assertTrue("the retry did not bind the port", System.nanoTime() - deadline < 0);
                Thread.sleep(20);
            }
        }
    }

    private static String token(Path dir, int port) throws Exception {
        return new String(Files.readAllBytes(dir.resolve(port + ".token")), StandardCharsets.UTF_8);
    }

    @Test
    public void stopDoesNotWaitForARetryThatWritesItsTokenFile() throws Exception {
        Path dir = temp.newFolder("stop-in-retry").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        int port;
        FileChannel lock;
        try (ServerSocket busy = busyPort()) {
            port = busy.getLocalPort();
            lock = lockTokenFile(dir, port);
            SwingPilotServer.startRetrying(port, "auto", 10000);
        }
        Thread retry = retryThread();
        try {
            waitUntilBound(port);
            long start = System.nanoTime();
            assertFalse(SwingPilotServer.isRunning());
            SwingPilotServer.stop();
            long millis = (System.nanoTime() - start) / 1000000;
            assertTrue("stop took " + millis + " ms", millis < 1000);
        } finally {
            lock.close();
        }
        // the port is free at once, and the cancelled retry leaves the token file of the new server alone
        SwingPilotServer.start(port, "auto");
        assertTrue(SwingPilotServer.isRunning());
        retry.join(10000);
        assertFalse(retry.isAlive());
        assertEquals(200, RawHttp.get("/health", "X-SwingPilot-Token: " + token(dir, port)).status);
    }

    @Test
    public void aCancelledRetryLeavesNoTokenFile() throws Exception {
        Path dir = temp.newFolder("cancelled-retry").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        int port;
        FileChannel lock;
        try (ServerSocket busy = busyPort()) {
            port = busy.getLocalPort();
            lock = lockTokenFile(dir, port);
            SwingPilotServer.startRetrying(port, "auto", 10000);
        }
        Thread retry = retryThread();
        try {
            waitUntilBound(port);
            SwingPilotServer.stop();
        } finally {
            lock.close();
        }
        retry.join(10000);
        assertFalse(retry.isAlive());
        assertFalse(SwingPilotServer.isRunning());
        assertFalse(Files.exists(dir.resolve(port + ".token")));
    }

    @Test
    public void aRetryWaitsForTheTokenFileLockAndThenRuns() throws Exception {
        Path dir = temp.newFolder("retry-lock").toPath();
        System.setProperty("swingpilot.tokenDir", dir.toString());
        int port;
        FileChannel lock;
        try (ServerSocket busy = busyPort()) {
            port = busy.getLocalPort();
            lock = lockTokenFile(dir, port);
            SwingPilotServer.startRetrying(port, "auto", 10000);
        }
        try {
            waitUntilBound(port);
            // the same port is on its way already
            SwingPilotServer.start(port, "other");
            assertFalse(SwingPilotServer.isRunning());
        } finally {
            lock.close();
        }
        assertTrue(runsWithin(5000));
        assertEquals(200, RawHttp.get("/health", "X-SwingPilot-Token: " + token(dir, port)).status);
        SwingPilotServer.stop();
        assertFalse(Files.exists(dir.resolve(port + ".token")));
    }

    @Test
    public void rejectsAnInvalidPort() {
        SwingPilotAgent.premain("port=not-a-number", null);
        assertFalse(SwingPilotServer.isRunning());
    }
}
