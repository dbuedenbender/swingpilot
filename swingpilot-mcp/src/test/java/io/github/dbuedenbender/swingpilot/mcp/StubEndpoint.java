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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * A scripted SwingPilot endpoint. Actions (POST) and /node take their answers from queues; the last one
 * repeats. /health and /operations answer like an older endpoint unless a test changes {@link #health}.
 */
final class StubEndpoint implements AutoCloseable {

    static final String DONE = "{\"status\":\"done\"}";
    /** Closes the connection without an answer. */
    static final Answer DROP = new Answer(0, "");

    static final class Answer {
        final int status;
        final String body;

        Answer(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }

    private final HttpServer server;
    private final Deque<Answer> actions = new ArrayDeque<>();
    private final Deque<Answer> nodes = new ArrayDeque<>();
    /** Decoded form bodies of the POST requests received. */
    final List<String> posts = Collections.synchronizedList(new ArrayList<>());
    /** Request URIs (path and query) of the GET requests received. */
    final List<String> gets = Collections.synchronizedList(new ArrayList<>());
    volatile String health = "{\"status\":\"ok\"}";

    StubEndpoint() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", this::handle);
        server.start();
    }

    int port() {
        return server.getAddress().getPort();
    }

    String base() {
        return "http://127.0.0.1:" + port();
    }

    StubEndpoint action(int status, String body) {
        return action(new Answer(status, body));
    }

    synchronized StubEndpoint action(Answer answer) {
        actions.add(answer);
        return this;
    }

    StubEndpoint node(int status, String body) {
        return node(new Answer(status, body));
    }

    synchronized StubEndpoint node(Answer answer) {
        nodes.add(answer);
        return this;
    }

    static String error(String code, String message) {
        return "{\"code\":\"" + code + "\",\"error\":\"" + message + "\"}";
    }

    private synchronized Answer next(Deque<Answer> queue) {
        if (queue.isEmpty()) {
            return new Answer(200, DONE);
        }
        return queue.size() > 1 ? queue.poll() : queue.peek();
    }

    private void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Answer answer;
        if ("POST".equals(ex.getRequestMethod())) {
            posts.add(URLDecoder.decode(body, StandardCharsets.UTF_8));
            answer = next(actions);
        } else if ("/health".equals(path)) {
            gets.add(ex.getRequestURI().toString());
            answer = new Answer(200, health);
        } else if ("/operations".equals(path)) {
            gets.add(ex.getRequestURI().toString());
            answer = new Answer(200, "{\"read\":[\"idle\",\"tableCell\",\"tableRows\",\"springBeans\"],\"write\":[]}");
        } else if ("/spring/beans".equals(path)) {
            gets.add(ex.getRequestURI().toString());
            answer = next(nodes);
        } else {
            gets.add(ex.getRequestURI().toString());
            answer = next(nodes);
        }
        if (answer != DROP) {
            byte[] bytes = answer.body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(answer.status, bytes.length);
            ex.getResponseBody().write(bytes);
        }
        ex.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
