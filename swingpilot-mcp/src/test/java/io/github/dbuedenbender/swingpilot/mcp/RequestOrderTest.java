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
package io.github.dbuedenbender.swingpilot.mcp;

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Actions run in the order they were sent, and a cancelled action never reaches the application. */
class RequestOrderTest {

    @BeforeEach
    @AfterEach
    void defaults() throws Exception {
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
        if (Recorder.isRecording()) {
            Recorder.stopRecording(Map.of());
        }
    }

    @Test
    void gateAdmitsInOrderAndLetsReadsShare() throws Exception {
        SwingPilotMcpServer.Gate gate = new SwingPilotMcpServer.Gate();
        SwingPilotMcpServer.Gate.Ticket read1 = gate.ticket(true);
        SwingPilotMcpServer.Gate.Ticket read2 = gate.ticket(true);
        SwingPilotMcpServer.Gate.Ticket write = gate.ticket(false);
        SwingPilotMcpServer.Gate.Ticket read3 = gate.ticket(true);
        gate.enter(read1);
        gate.enter(read2); // reads share the gate
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch done = new CountDownLatch(2);
        new Thread(() -> enter(gate, read3, "read3", order, done)).start();
        Thread.sleep(150);
        new Thread(() -> enter(gate, write, "write", order, done)).start();
        Thread.sleep(150);
        assertTrue(order.isEmpty(), "the write waits for the reads, the later read waits for the write: " + order);
        gate.release(read1);
        gate.release(read2);
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("write", "read3"), order, "a read never overtakes an earlier write");
        gate.release(read3);
        gate.release(read3); // a second release does nothing
        assertTrue(gate.idle());
    }

    private static void enter(SwingPilotMcpServer.Gate gate, SwingPilotMcpServer.Gate.Ticket t, String name,
            List<String> order, CountDownLatch done) {
        try {
            gate.enter(t);
            order.add(name);
            if (!t.read) {
                Thread.sleep(100);
                gate.release(t);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            done.countDown();
        }
    }

    @Test
    void gateKeepsTheOrderOfWritesOnAPoolManyTimes() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < 5000; round++) {
                SwingPilotMcpServer.Gate gate = new SwingPilotMcpServer.Gate();
                List<Integer> order = Collections.synchronizedList(new ArrayList<>());
                List<Future<?>> tasks = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    int n = i;
                    SwingPilotMcpServer.Gate.Ticket t = gate.ticket(false);
                    tasks.add(pool.submit(() -> {
                        gate.enter(t);
                        order.add(n);
                        gate.release(t);
                        return null;
                    }));
                }
                for (Future<?> task : tasks) {
                    task.get(10, TimeUnit.SECONDS);
                }
                assertEquals(List.of(0, 1, 2, 3), order, "round " + round);
                assertTrue(gate.idle());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aTicketGivenUpLeavesTheQueue() throws Exception {
        SwingPilotMcpServer.Gate gate = new SwingPilotMcpServer.Gate();
        SwingPilotMcpServer.Gate.Ticket cancelled = gate.ticket(false);
        SwingPilotMcpServer.Gate.Ticket next = gate.ticket(false);
        gate.cancelWaiting(cancelled); // cancelled before its task ran
        gate.enter(next);
        gate.release(next);
        assertThrows(InterruptedException.class, () -> gate.enter(cancelled), "a released ticket cannot enter");
        assertTrue(gate.idle());
    }

    @Test
    void cancellingARunningCallKeepsTheGateUntilItEnds() throws Exception {
        SwingPilotMcpServer.Gate gate = new SwingPilotMcpServer.Gate();
        SwingPilotMcpServer.Gate.Ticket running = gate.ticket(false);
        SwingPilotMcpServer.Gate.Ticket next = gate.ticket(false);
        gate.enter(running);
        gate.cancelWaiting(running);
        CountDownLatch entered = new CountDownLatch(1);
        new Thread(() -> enter(gate, next, "next", new ArrayList<>(), entered)).start();
        assertFalse(entered.await(150, TimeUnit.MILLISECONDS), "the next action must wait for the running one");
        gate.release(running);
        assertTrue(entered.await(5, TimeUnit.SECONDS));
    }

    @Test
    void onlyReadToolsOutsideARecordingMayOverlap() throws Exception {
        assertTrue(SwingPilotMcpServer.readOnlyRequest(call("swing_get_view")));
        assertTrue(SwingPilotMcpServer.readOnlyRequest(call("swing_wait_for")));
        assertFalse(SwingPilotMcpServer.readOnlyRequest(call("swing_click")));
        Recorder.startRecording(Map.of());
        assertFalse(SwingPilotMcpServer.readOnlyRequest(call("swing_assert")));
        assertFalse(SwingPilotMcpServer.readOnlyRequest(call("swing_wait_for")), "a passing wait is recorded");
        assertFalse(SwingPilotMcpServer.readOnlyRequest(call("swing_get_view")));
    }

    private static Map<String, Object> call(String tool) {
        return Map.of("method", "tools/call", "params", Map.of("name", tool));
    }

    @Test
    void actionsAndReadsReachTheApplicationInTheOrderTheyWereSent() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.ok("{\"status\":\"done\"}"))) {
            StringBuilder input = new StringBuilder();
            List<String> expected = new ArrayList<>();
            for (int i = 0; i < 600; i++) {
                String tool = i % 3 == 2 ? "swing_get_node" : "swing_click"; // click, click, read
                input.append(request(i, tool, "n" + i, app.port)).append('\n');
                expected.add("n" + i);
            }
            try (BufferedReader in = new BufferedReader(new StringReader(input.toString()));
                 PrintStream out = new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8)) {
                SwingPilotMcpServer.serve(in, out);
            }
            List<String> arrived = new ArrayList<>();
            for (HttpStub.Request r : app.requests) {
                arrived.add(r.args.replaceAll(".*selector=(n\\d+).*", "$1"));
            }
            assertEquals(expected, arrived);
        }
    }

    @Test
    void aCancelledActionThatStillWaitsIsNeverSent() throws Exception {
        CountDownLatch clicked = new CountDownLatch(1);
        CountDownLatch finish = new CountDownLatch(1);
        // the cancelled click goes to an endpoint of its own: the first call there asks for /operations before the POST
        try (HttpStub slow = new HttpStub(r -> {
                clicked.countDown();
                try {
                    finish.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return HttpStub.ok("{\"status\":\"done\"}");
            });
             HttpStub other = new HttpStub(r -> HttpStub.ok("{\"status\":\"done\"}"))) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            PrintStream out = new PrintStream(bytes, true, StandardCharsets.UTF_8);
            Thread server;
            try (PipedOutputStream client = new PipedOutputStream()) {
                BufferedReader in = new BufferedReader(new InputStreamReader(new PipedInputStream(client), StandardCharsets.UTF_8));
                server = new Thread(() -> {
                    try {
                        SwingPilotMcpServer.serve(in, out);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                });
                server.start();
                send(client, request(1, "swing_click", "slow", slow.port));
                assertTrue(clicked.await(10, TimeUnit.SECONDS));
                send(client, request(2, "swing_click", "cancelled", other.port));
                Thread.sleep(300);
                send(client, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/cancelled\",\"params\":{\"requestId\":2}}");
                send(client, "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"ping\"}");
                Thread.sleep(300);
                finish.countDown();
            }
            server.join(20_000);
            assertFalse(server.isAlive());
            assertEquals(1, slow.requests.size());
            assertEquals(List.of(), other.requests, "the cancelled click must not be sent");
            String[] replies = bytes.toString(StandardCharsets.UTF_8).trim().split("\\R");
            assertEquals(2, replies.length, "the cancelled request gets no reply");
            assertEquals(1L, ((Map<?, ?>) Json.parse(replies[0])).get("id"));
            assertEquals(3L, ((Map<?, ?>) Json.parse(replies[1])).get("id"));
        }
    }

    @Test
    void askingForTheReadOperationsPassesACancellationOn() throws Exception {
        try (HttpStub app = new HttpStub(r -> HttpStub.ok("{}"))) {
            Thread.currentThread().interrupt();
            assertThrows(InterruptedException.class, () -> ToolHandlers.exec("click", Map.of("selector", "x"), app.base));
            assertEquals(List.of(), app.requests);
        } finally {
            Thread.interrupted();
        }
    }

    private static String request(int id, String tool, String selector, int port) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
                + "\",\"arguments\":{\"selector\":\"" + selector + "\",\"port\":" + port + "}}}";
    }

    private static void send(PipedOutputStream client, String line) throws Exception {
        client.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        client.flush();
    }

    @Test
    void readsBehindAQueuedRecordStartAreRecordedInRequestOrder() throws Exception {
        try (HttpStub app = new HttpStub(r -> {
            if (r.args.contains("slow")) {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return HttpStub.ok("{\"visible\":true}");
        })) {
            for (String start : new String[] {"{\"name\":\"swing_record_start\"}", "{\"name\":\"swing_batch\",\"arguments\":"
                    + "{\"calls\":[{\"tool\":\"swing_record_start\"}]}}"}) {
                RecordingSession.reset();
                String in = recordCall(1, start)
                        + recordCall(2, "{\"name\":\"swing_wait_for\",\"arguments\":{\"selector\":\"slow\",\"port\":" + app.port + "}}")
                        + recordCall(3, "{\"name\":\"swing_assert\",\"arguments\":{\"selector\":\"fast\",\"port\":" + app.port + "}}")
                        + recordCall(4, "{\"name\":\"swing_record_stop\"}");
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                SwingPilotMcpServer.serve(new java.io.BufferedReader(new java.io.StringReader(in)),
                        new java.io.PrintStream(out, true, "UTF-8"));
                String plan = out.toString("UTF-8");
                plan = plan.substring(plan.lastIndexOf("steps"));
                assertTrue(plan.contains("slow") && plan.indexOf("slow") < plan.indexOf("fast"), plan);
            }
        } finally {
            RecordingSession.reset();
        }
    }

    private static String recordCall(int id, String params) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":" + params + "}\n";
    }
}
