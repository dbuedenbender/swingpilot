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

import io.github.dbuedenbender.swingpilot.internal.TokenFiles;
import io.github.dbuedenbender.swingpilot.internal.Json;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;

/**
 * HTTP client for the SwingPilot endpoint of the target app (default {@code SWINGPILOT_URL}, other apps
 * on 127.0.0.1 via the {@code port} argument).
 */
final class EndpointClient {

    /** Sent on every request; the endpoint rejects POSTs without it when no token is configured. */
    private static final String CLIENT_HEADER = "swingpilot-mcp";
    private static final String TOKEN_HEADER = "X-SwingPilot-Token";
    static final String BASE_URL = env("SWINGPILOT_URL", "http://127.0.0.1:8766").replaceAll("/+$", "");
    private static final String TOKEN = env("SWINGPILOT_TOKEN", "");
    private static HttpClient http;

    private EndpointClient() {
    }

    /**
     * Created on first use: building an HttpClient opens a loopback channel, and if that fails (sandboxes,
     * blocked temp directories) the MCP server must still start and report the problem as a tool error.
     */
    static synchronized HttpClient http() throws java.io.IOException {
        if (http == null) {
            try {
                http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
            } catch (RuntimeException e) {
                throw new java.io.IOException("cannot create the HTTP client: " + e.getMessage(), e);
            }
        }
        return http;
    }

    /**
     * SWINGPILOT_TOKEN for the endpoint in SWINGPILOT_URL. For other ports (the {@code port} argument) only the
     * token file that an endpoint started with {@code swingpilot.token=auto} wrote for that port is used, so the
     * token is never sent to an unrelated service that happens to listen on a port a client named. Token files
     * count only for loopback URLs: another host never receives the token of the local port.
     */
    static String token(String base) {
        if (!TOKEN.isEmpty() && sameEndpoint(base, BASE_URL)) {
            return TOKEN;
        }
        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException e) {
            return "";
        }
        int port = uri.getPort();
        if (port < 0 || !isLoopback(uri.getHost())) {
            return "";
        }
        Path file = TokenFiles.file(port);
        try {
            return Files.isReadable(file) ? Files.readString(file, StandardCharsets.UTF_8).trim() : "";
        } catch (java.io.IOException e) {
            return "";
        }
    }


    /**
     * True when two base URLs name the same endpoint. Loopback aliases (127.0.0.1, localhost, [::1]) are
     * equivalent, so a tool that passes the port of {@code SWINGPILOT_URL} still gets the configured token.
     */
    static boolean sameEndpoint(String first, String second) {
        if (first == null || second == null) {
            return false;
        }
        try {
            URI a = URI.create(first);
            URI b = URI.create(second);
            if (a.getScheme() == null || b.getScheme() == null || a.getHost() == null || b.getHost() == null
                    || !a.getScheme().equalsIgnoreCase(b.getScheme())) {
                return false;
            }
            if (port(a) != port(b)) {
                return false;
            }
            return a.getHost().equalsIgnoreCase(b.getHost())
                    || isLoopback(a.getHost()) && isLoopback(b.getHost());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static int port(URI uri) {
        if (uri.getPort() >= 0) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : "http".equalsIgnoreCase(uri.getScheme()) ? 80 : -1;
    }

    private static boolean isLoopback(String host) {
        return "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host)
                || "[::1]".equals(host) || "::1".equals(host);
    }

    /** Default endpoint, or 127.0.0.1 on the port passed by the caller (for several apps at once). */
    static String baseUrl(Object port) {
        if (port == null) {
            return BASE_URL;
        }
        long p;
        try {
            p = port instanceof Number ? ((Number) port).longValue() : Long.parseLong(String.valueOf(port).trim());
        } catch (NumberFormatException e) {
            throw new RpcError(-32602, "port must be an integer");
        }
        if (p < 1 || p > 65535) {
            throw new RpcError(-32602, "port must be between 1 and 65535");
        }
        return "http://127.0.0.1:" + p;
    }

    static String get(String path, Map<String, Object> a, String base) throws Exception {
        return body(send(path, a, false, base));
    }

    static String post(String path, Map<String, Object> a, String base) throws Exception {
        return body(send(path, a, true, base));
    }

    /** Sends the request and returns the response; a status &gt;= 400 is no exception here. */
    static HttpResponse<String> send(String path, Map<String, Object> a, boolean post, String base) throws Exception {
        return exchange(path, a, post, base, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    /** Body of a GET request that answers with a file, e.g. /screenshot. */
    static byte[] getBytes(String path, Map<String, Object> a, String base) throws Exception {
        HttpResponse<byte[]> r = exchange(path, a, false, base, HttpResponse.BodyHandlers.ofByteArray());
        if (r.statusCode() != 200) {
            throw failure(r.statusCode(), new String(r.body(), StandardCharsets.UTF_8));
        }
        return r.body();
    }

    /**
     * On 401 the token is read again and the request repeated once if the token changed: right after an
     * application starts, the first request can carry the token of the previous run or none. The endpoint checks
     * the token before it does anything, so the rejected request had no effect.
     */
    private static <T> HttpResponse<T> exchange(String path, Map<String, Object> a, boolean post, String base,
            HttpResponse.BodyHandler<T> handler) throws Exception {
        if (Thread.interrupted()) {
            // on JDK 11 an interrupted send may still reach the endpoint
            throw new InterruptedException("cancelled");
        }
        HttpRequest first = request(path, a, post, base);
        HttpResponse<T> r = http().send(first, handler);
        if (r.statusCode() == 401) {
            HttpRequest second = request(path, a, post, base);
            if (!second.headers().firstValue(TOKEN_HEADER).equals(first.headers().firstValue(TOKEN_HEADER))) {
                r = http().send(second, handler);
            }
        }
        return r;
    }

    static HttpRequest request(String path, Map<String, Object> a, boolean post, String base) {
        String form = form(a);
        HttpRequest.Builder b;
        if (post) {
            b = HttpRequest.newBuilder(URI.create(base + path))
                    .header("Content-Type", "application/x-www-form-urlencoded; charset=utf-8")
                    .header("X-SwingPilot-Client", CLIENT_HEADER)
                    .POST(HttpRequest.BodyPublishers.ofString(form, StandardCharsets.UTF_8));
        } else {
            b = HttpRequest.newBuilder(URI.create(base + path + (form.isEmpty() ? "" : "?" + form)))
                    .header("X-SwingPilot-Client", CLIENT_HEADER)
                    .GET();
        }
        String token = token(base);
        if (!token.isEmpty()) {
            b.header(TOKEN_HEADER, token);
        }
        return b.timeout(requestTimeout(path, a)).build();
    }

    /** Longest wait of the endpoint for one piece of work on the event dispatch thread. */
    private static final long EDT_QUERY_MS = 10_000;
    /** Up to three such waits. */
    private static final long READ_TIMEOUT_MS = 3 * EDT_QUERY_MS;
    /** Finding a table row by its text before the action (RowSearch.BUDGET_MS in the agent). */
    private static final long ROW_SEARCH_MS = 20_000;
    /** {@code swingpilot.actionTimeoutMs} is at most 60 s; a query and the answer follow. */
    private static final long OPERATION_TIMEOUT_MS = 60_000 + EDT_QUERY_MS + 5_000;
    private static final long MAX_TABLE_TIMEOUT_MS = 600_000;

    /**
     * What the endpoint may legitimately need, so the client does not give up while the endpoint still works.
     * {@code settleMs} adds its wait and three queries around it. {@code tableRows} scrolls through the table and
     * waits {@code settleMs} after each step; a step shows at least one row.
     */
    static Duration requestTimeout(String path, Map<String, Object> a) {
        if (!"/exec".equals(path)) {
            return Duration.ofMillis(READ_TIMEOUT_MS);
        }
        if ("tableRows".equals(a.get("op"))) {
            long rows = number(a, "limit", 1000, 1, 5000);
            long from = number(a, "from", 0, 0, Integer.MAX_VALUE);
            long to = number(a, "to", Integer.MAX_VALUE, 0, Integer.MAX_VALUE);
            rows = Math.min(rows, Math.max(1, to - from + 1));
            long perRow = number(a, "settleMs", 300, 0, 5000) + 50;
            return Duration.ofMillis(Math.min(MAX_TABLE_TIMEOUT_MS, OPERATION_TIMEOUT_MS + rows * perRow));
        }
        long settle = number(a, "settleMs", 0, 0, 10_000);
        return Duration.ofMillis(OPERATION_TIMEOUT_MS + (searchesRow(a) ? ROW_SEARCH_MS : 0) + (settle == 0 ? 0 : settle + 3 * EDT_QUERY_MS));
    }

    /** row=Column=Value, or select by the text of a row. */
    private static boolean searchesRow(Map<String, Object> a) {
        return String.valueOf(a.get("row")).contains("=") || String.valueOf(a.get("index")).contains("=")
                || "select".equals(a.get("op")) && a.get("value") != null;
    }

    /** A numeric argument within its limits; the endpoint reports values that are no number. */
    private static long number(Map<String, Object> a, String name, long def, long min, long max) {
        Object v = a.get(name);
        try {
            long n = v == null ? def : v instanceof Number ? ((Number) v).longValue() : Long.parseLong(String.valueOf(v).trim());
            return Math.max(min, Math.min(max, n));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static String body(HttpResponse<String> r) throws HttpFailure {
        if (r.statusCode() >= 400) {
            throw failure(r.statusCode(), r.body());
        }
        return r.body();
    }

    /**
     * Turns an error body into an HttpFailure that carries the stable SwingPilot error code. The {@code details}
     * (candidates of an ambiguous selector, hints) follow as JSON, because they tell the agent how to fix the call.
     */
    static HttpFailure failure(int status, String body) {
        String code = null;
        String message = null;
        try {
            Map<String, Object> e = Results.asMap(Json.parse(body));
            code = Results.str(e.get("code"));
            message = Results.str(e.get("error"));
            if (message != null && e.get("details") instanceof Map && !((Map<?, ?>) e.get("details")).isEmpty()) {
                message += "\ndetails: " + Json.write(e.get("details"));
            }
        } catch (RuntimeException ignored) {
            // not a JSON error body, fall back to the raw text
        }
        return new HttpFailure(status, code, message == null ? body : message);
    }

    private static String form(Map<String, Object> a) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> e : a.entrySet()) {
            if (e.getValue() == null) {
                continue;
            }
            Object v = e.getValue();
            String s = v instanceof Double && ((Double) v) == Math.rint((Double) v) ? String.valueOf(((Double) v).longValue()) : String.valueOf(v);
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=')
                    .append(URLEncoder.encode(s, StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private static String env(String name, String def) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? def : v;
    }
}
