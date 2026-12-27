/*
 * Copyright 2026 SwingPilot contributors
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

import com.sun.net.httpserver.HttpServer;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

/** Stands in for the endpoint: answers with what the test decides and keeps the requests. */
final class HttpStub implements AutoCloseable {

    static final class Request {
        final String method;
        final String path;
        /** Decoded query or form body. */
        final String args;
        final String token;

        Request(String method, String path, String args, String token) {
            this.method = method;
            this.path = path;
            this.args = args;
            this.token = token;
        }

        @Override
        public String toString() {
            return method + " " + path + "?" + args;
        }
    }

    static final class Answer {
        final int status;
        final byte[] body;

        Answer(int status, byte[] body) {
            this.status = status;
            this.body = body;
        }
    }

    /** Every request except those for /operations. */
    final List<Request> requests = new CopyOnWriteArrayList<>();
    final int port;
    final String base;
    private final HttpServer server;
    private final ExecutorService threads = Executors.newCachedThreadPool();

    HttpStub(Function<Request, Answer> answers) throws Exception {
        this(0, answers);
    }

    HttpStub(int port, Function<Request, Answer> answers) throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 50);
        this.port = server.getAddress().getPort();
        base = "http://127.0.0.1:" + this.port;
        server.setExecutor(threads);
        server.createContext("/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String query = ex.getRequestURI().getRawQuery();
            Request request = new Request(ex.getRequestMethod(), ex.getRequestURI().getPath(),
                    URLDecoder.decode("POST".equals(ex.getRequestMethod()) ? body : query == null ? "" : query,
                            StandardCharsets.UTF_8), ex.getRequestHeaders().getFirst("X-SwingPilot-Token"));
            Answer answer;
            if ("/operations".equals(request.path)) {
                answer = ok("{\"read\":[\"idle\",\"tableCell\",\"tableRows\"],\"write\":[]}");
            } else {
                requests.add(request);
                answer = answers.apply(request);
            }
            ex.sendResponseHeaders(answer.status, answer.body.length == 0 ? -1 : answer.body.length);
            ex.getResponseBody().write(answer.body);
            ex.close();
        });
        server.start();
    }

    static Answer ok(String json) {
        return new Answer(200, json.getBytes(StandardCharsets.UTF_8));
    }

    static Answer error(int status, String code) {
        return new Answer(status, ("{\"error\":\"stub\",\"code\":\"" + code + "\"}").getBytes(StandardCharsets.UTF_8));
    }

    /** Answers in this order; the last one stays. */
    static Function<Request, Answer> inOrder(Answer... answers) {
        java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
        return r -> answers[Math.min(answers.length - 1, next.getAndIncrement())];
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }
}
