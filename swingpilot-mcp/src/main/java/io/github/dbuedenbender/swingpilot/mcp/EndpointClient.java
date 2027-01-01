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

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * HTTP client for the SwingPilot endpoint of the target app (default {@code SWINGPILOT_URL}, other apps
 * on 127.0.0.1 via the {@code port} argument).
 */
final class EndpointClient {

    /** Sent on every request; the endpoint rejects POSTs without it when no token is configured. */
    private static final String CLIENT_HEADER = "swingpilot-mcp";
    private static final String URL_ENV = System.getenv("SWINGPILOT_URL");
    static final String BASE_URL = env("SWINGPILOT_URL", "http://127.0.0.1:8766").replaceAll("/+$", "");
    private static final String TOKEN = env("SWINGPILOT_TOKEN", "");
    /** Reads run into the endpoint's own 10 s EDT timeout first, so there is nothing to wait for after this. */
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(30);
    /** The longest swingpilot.actionTimeoutMs an endpoint accepts; assumed until /health names the real one. */
    private static final long MAX_ACTION_TIMEOUT_MS = 60_000;
    private static final long MAX_SETTLE_MS = 10_000;
    /** The default and maximum target wait (waitMs) an endpoint accepts. */
    private static final long DEFAULT_WAIT_MS = 2_000;
    private static final long MAX_WAIT_MS = 10_000;
    /** What the endpoint may spend besides wait, action and settleMs: up to four EDT queries of 10 s each. */
    private static final long WRITE_MARGIN_MS = 45_000;
    /** {@code actionTimeoutMs} per endpoint, as last reported by its /health. */
    private static final Map<String, Long> ACTION_TIMEOUTS = new ConcurrentHashMap<>();
    /** See {@link #possibleWrites}. */
    private static final AtomicLong POSSIBLE_WRITES = new AtomicLong();
    /** Endpoint selected by swing_connect_app for calls without a port; null means default discovery. */
    private static volatile String connectedBase;
    private static volatile long connectedPid = -1L;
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
     * token is never sent to an unrelated service that happens to listen on a port a client named.
     */
    static String token(String base) {
        if (!TOKEN.isEmpty() && sameEndpoint(base, BASE_URL)) {
            return TOKEN;
        }
        int port = URI.create(base).getPort();
        if (port < 0) {
            return "";
        }
        Path file = TokenFiles.file(port);
        try {
            if (Files.isReadable(file)) {
                String token = Files.readString(file, StandardCharsets.UTF_8).trim();
                if (!token.isEmpty()) {
                    return token;
                }
            }
        } catch (java.io.IOException ignored) {
            // fall through to the per-process registry
        }
        TokenFiles.Registration registration = TokenFiles.registrationForPort(port);
        return registration != null && registration.token != null ? registration.token : "";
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

    /**
     * Default endpoint, or 127.0.0.1 on the port passed by the caller (for several apps at once). Without
     * SWINGPILOT_URL and without a port, a single live registered application is used, so an app started with
     * {@code port=0} can be reached without its port; with several apps the caller picks a registered port.
     */
    static String baseUrl(Object port) {
        if (port == null) {
            String connected = connectedBase;
            if (connected != null) {
                return connected;
            }
            if (URL_ENV != null && !URL_ENV.trim().isEmpty()) {
                return BASE_URL;
            }
            List<TokenFiles.Registration> apps = TokenFiles.registrations();
            if (apps.size() == 1) {
                return "http://127.0.0.1:" + apps.get(0).port;
            }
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
        String body = send(request(path, a, false, base));
        if ("/health".equals(path)) {
            learnActionTimeout(base, body);
        }
        return body;
    }

    /** GET with an explicit token; used while connecting before the registry is authoritative. */
    static String getWithToken(String path, Map<String, Object> a, String base, String token) throws Exception {
        String body = send(request(path, a, false, base, token));
        if ("/health".equals(path)) {
            learnActionTimeout(base, body);
        }
        return body;
    }

    /** Select the application for following tool calls without a port. */
    static void connect(String base, long pid) {
        connectedBase = base;
        connectedPid = pid;
    }

    static void clearConnected() {
        connectedBase = null;
        connectedPid = -1L;
    }

    static long connectedPid() {
        return connectedPid;
    }

    static boolean isConnectedPid(long pid) {
        return connectedPid > 0 && connectedPid == pid;
    }

    /**
     * Sends an action. When the answer is lost after the request went out, nobody knows whether the action ran;
     * that is a {@link ResultUnknownException}, not an ordinary connection error.
     */
    static String post(String path, Map<String, Object> a, String base) throws Exception {
        HttpRequest request = request(path, a, true, base);
        http(); // a client that cannot be created has sent nothing
        boolean nothingRan = false;
        try {
            return send(request);
        } catch (HttpFailure e) {
            nothingRan = e.notExecuted(Results.str(a.get("op")));
            throw e;
        } catch (IOException e) {
            if (maybeSent(e)) {
                throw new ResultUnknownException(base, e);
            }
            nothingRan = true;
            throw e;
        } finally {
            if (!nothingRan) {
                POSSIBLE_WRITES.incrementAndGet();
            }
        }
    }

    /**
     * Number of actions sent so far that ran or may have run. A caller that sees the same number before and
     * after a tool call knows that the call changed nothing in the app, also for tools that send several actions.
     */
    static long possibleWrites() {
        return POSSIBLE_WRITES.get();
    }

    /** False only when the connection was never established, so the endpoint cannot have seen the request. */
    static boolean maybeSent(IOException e) {
        return !(e instanceof ConnectException || e instanceof HttpConnectTimeoutException);
    }

    private static void learnActionTimeout(String base, String health) {
        Object limit = null;
        try {
            limit = Results.asMap(Json.parse(health)).get("actionTimeoutMs");
        } catch (RuntimeException ignored) {
            // no JSON object: treated like an endpoint that does not announce its limit
        }
        if (limit instanceof Number) {
            ACTION_TIMEOUTS.put(base, Math.max(0, Math.min(MAX_ACTION_TIMEOUT_MS, ((Number) limit).longValue())));
        } else {
            ACTION_TIMEOUTS.remove(base);
        }
    }

    /** Longer than the endpoint can take to answer, so the endpoint and not the client reports a slow action. */
    private static Duration writeTimeout(Map<String, Object> a, String base) {
        long settleMs = 0;
        Object raw = a.get("settleMs");
        if (raw != null) {
            try {
                settleMs = (long) Double.parseDouble(String.valueOf(raw).trim());
            } catch (NumberFormatException ignored) {
                // the endpoint rejects it
            }
        }
        long waitMs = DEFAULT_WAIT_MS;
        Object wait = a.get("waitMs");
        if (wait != null) {
            try {
                waitMs = (long) Double.parseDouble(String.valueOf(wait).trim());
            } catch (NumberFormatException ignored) {
                // the endpoint rejects it
            }
        }
        return Duration.ofMillis(ACTION_TIMEOUTS.getOrDefault(base, MAX_ACTION_TIMEOUT_MS)
                + Math.max(0, Math.min(MAX_WAIT_MS, waitMs))
                + Math.max(0, Math.min(MAX_SETTLE_MS, settleMs)) + WRITE_MARGIN_MS);
    }

    static HttpRequest request(String path, Map<String, Object> a, boolean post, String base) {
        return request(path, a, post, base, token(base));
    }

    private static HttpRequest request(String path, Map<String, Object> a, boolean post, String base, String token) {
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
        if (token != null && !token.isEmpty()) {
            b.header("X-SwingPilot-Token", token);
        }
        return b.timeout(post ? writeTimeout(a, base) : READ_TIMEOUT).build();
    }

    private static String send(HttpRequest req) throws Exception {
        HttpResponse<String> r = http().send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() >= 400) {
            throw failure(r.statusCode(), r.body());
        }
        return r.body();
    }

    /** Turns an error body into an HttpFailure that carries the stable SwingPilot error code and the details. */
    static HttpFailure failure(int status, String body) {
        String code = null;
        String message = null;
        Map<String, Object> details = Map.of();
        try {
            Map<String, Object> e = Results.asMap(Json.parse(body));
            code = Results.str(e.get("code"));
            message = Results.str(e.get("error"));
            if (e.get("details") instanceof Map) {
                details = Results.asMap(e.get("details"));
            }
            if (e.get("uncaughtExceptions") instanceof List) {
                Map<String, Object> withUncaught = new LinkedHashMap<>(details);
                withUncaught.put("uncaughtExceptions", e.get("uncaughtExceptions"));
                details = withUncaught;
            }
        } catch (RuntimeException ignored) {
            // not a JSON error body, fall back to the raw text
        }
        return new HttpFailure(status, code, message == null ? body : message, details);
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
