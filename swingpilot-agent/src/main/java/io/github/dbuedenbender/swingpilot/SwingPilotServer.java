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

import io.github.dbuedenbender.swingpilot.internal.Json;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.LookAndFeel;
import javax.swing.UIManager;

/**
 * Local HTTP endpoint that lets a SwingPilot client (the SwingPilot MCP server) inspect and drive a Swing UI.
 * Runs on Java 7.
 *
 * <p>Usage as library: call {@link #startIfEnabled()} or {@link #start(int, String)} after the main window is
 * shown and {@link #stop()} on exit. Usage without code changes: {@code -javaagent:swingpilot-agent.jar=port=8766}.
 *
 * <p>Disabled unless the system property {@code swingpilot.port} (or env {@code SWINGPILOT_PORT}) is set.
 * Binds to the loopback interface only and only answers requests whose {@code Host} header names the
 * loopback address and that carry no {@code Origin} header, so a web page cannot reach it through DNS
 * rebinding. Every request must send the token in the {@code X-SwingPilot-Token} header. Without
 * {@code swingpilot.token} / {@code SWINGPILOT_TOKEN}, or with {@code auto}, the endpoint generates one and writes
 * it to a per-user token file (see {@link TokenFile}); {@code none} turns the check off. {@link #setNotes(String)} or {@code -Dswingpilot.notes=...} publish
 * application-specific hints (e.g. dangerous buttons) via /health.
 */
public final class SwingPilotServer {

    /** Version of the HTTP API; additive changes keep it, breaking changes bump it. */
    static final String API_VERSION = "1";

    /** Token value that switches authentication off; without any token the endpoint uses {@code auto}. */
    static final String NO_TOKEN = "none";

    private static SwingPilotServer instance;
    private static volatile String notes;
    /** Waits for a busy port, see {@link #startRetrying}. */
    private static Thread bindRetry;
    private static final long BIND_RETRY_INTERVAL_MS = 200;
    /** Started by the retry thread: has its port, but is still writing its token file. */
    private static SwingPilotServer starting;

    private static final int MAX_BODY_BYTES = 1 << 20;
    private static final int MAX_HTTP_THREADS = 8;

    /** Direct action endpoints for clients that do not use /exec; all of them run through {@link Operations}. */
    private static final Map<String, String> ACTION_ROUTES = new HashMap<>();

    static {
        ACTION_ROUTES.put("/click", "click");
        ACTION_ROUTES.put("/hover", "hover");
        ACTION_ROUTES.put("/setText", "setText");
        ACTION_ROUTES.put("/type", "type");
        ACTION_ROUTES.put("/key", "pressKey");
        ACTION_ROUTES.put("/select", "select");
        ACTION_ROUTES.put("/value", "value");
        ACTION_ROUTES.put("/expand", "expand");
        ACTION_ROUTES.put("/check", "check");
        ACTION_ROUTES.put("/scroll", "scroll");
        ACTION_ROUTES.put("/menu", "menu");
        ACTION_ROUTES.put("/robotClick", "robotClick");
        ACTION_ROUTES.put("/robotDrag", "robotDrag");
    }

    private final HttpServer server;
    private final ExecutorService executor;
    private Thread tokenCleanup;
    private boolean started;
    private boolean closed;
    private final int bound;
    /** Set when nobody wants this server any more, so it must not write its token file. */
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final String token;
    private final boolean tokenFile;
    private final boolean readOnly;
    private final AuditLog audit;
    private final UserRecorder recorder = new UserRecorder();
    private final long startedAt = System.currentTimeMillis();
    private final java.util.concurrent.atomic.AtomicLong requests = new java.util.concurrent.atomic.AtomicLong();
    private volatile String lastErrorCode;
    /** Second of the last audit line per rejection code, guarded by itself. */
    private final Map<String, Long> rejections = new HashMap<>();

    private SwingPilotServer(int port, String token) throws IOException {
        String mode = Config.isBlank(token) ? TokenFile.AUTO : token.trim();
        this.tokenFile = TokenFile.AUTO.equalsIgnoreCase(mode);
        this.token = tokenFile ? TokenFile.generate() : NO_TOKEN.equalsIgnoreCase(mode) ? null : mode;
        String readonly = Config.get("swingpilot.readonly", "SWINGPILOT_READONLY");
        // fails safe: a value that is neither true nor false (warned about in warnIfPermissive) does not allow writes
        this.readOnly = !Config.isBlank(readonly) && !"false".equalsIgnoreCase(readonly.trim());
        this.audit = new AuditLog(Config.get("swingpilot.auditFile", "SWINGPILOT_AUDIT_FILE"));
        requireFreePort(port);
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        this.bound = server.getAddress().getPort();
        // bounded: UI work is serialized on the EDT anyway, and a client must not create threads without limit
        ThreadPoolExecutor pool = new ThreadPoolExecutor(MAX_HTTP_THREADS, MAX_HTTP_THREADS, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(64), new ThreadFactory() {
                    @Override
                    public Thread newThread(Runnable r) {
                        Thread t = new Thread(r, "swingpilot-http");
                        t.setDaemon(true);
                        return t;
                    }
                }, new ThreadPoolExecutor.CallerRunsPolicy());
        pool.allowCoreThreadTimeOut(true);
        this.executor = pool;
        server.setExecutor(executor);
        server.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                SwingPilotServer.this.handle(ex);
            }
        });
    }

    /**
     * HttpServer.create leaks a socket each time it cannot bind; a Socket does not. It binds without listening: a
     * client that connects to a listening probe would be cut off when the probe closes.
     */
    private static void requireFreePort(int port) throws IOException {
        if (port == 0) {
            return;
        }
        try (Socket probe = new Socket()) {
            probe.setReuseAddress(true); // like HttpServer, so that connections in TIME_WAIT do not count on Unix
            probe.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(), port));
        }
    }

    /**
     * HttpServer creates its "HTTP-Dispatcher" thread in start() without setting the daemon flag, so the
     * thread inherits it from the caller. Starting from a daemon thread keeps the endpoint from holding the
     * JVM open after the application has ended without calling {@link #stop()} (typical in agent mode).
     */
    private void startAsDaemon() {
        started = true;
        Thread starter = new Thread(new Runnable() {
            @Override
            public void run() {
                server.start();
            }
        }, "swingpilot-start");
        starter.setDaemon(true);
        starter.start();
        try {
            starter.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Starts the endpoint if {@code swingpilot.port} / {@code SWINGPILOT_PORT} is configured. */
    public static synchronized void startIfEnabled() {
        String port = Config.get("swingpilot.port", "SWINGPILOT_PORT");
        if (Config.isBlank(port)) {
            return;
        }
        try {
            start(Integer.parseInt(port.trim()), Config.get("swingpilot.token", "SWINGPILOT_TOKEN"));
        } catch (NumberFormatException e) {
            System.err.println("[swingpilot] invalid port '" + port + "'");
        }
    }

    /**
     * Starts the endpoint on 127.0.0.1:{@code port}. Does nothing if it is already running. A {@code token}
     * of {@code auto}, {@code null} or blank generates a random token and writes it to the per-user token file
     * for this port; {@code none} turns authentication off.
     */
    public static synchronized void start(int port, String token) {
        try {
            tryStart(port, token);
        } catch (BindException e) {
            couldNotStart(port, e);
        }
    }

    /**
     * Like {@link #start(int, String)}, but keeps trying in the background for {@code retryMillis} while the port
     * is busy. A later call replaces a pending retry, so the most recent port and token win.
     */
    static synchronized void startRetrying(final int port, final String token, long retryMillis) {
        try {
            tryStart(port, token);
        } catch (BindException e) {
            cancelBindRetry();
            System.err.println("[swingpilot] could not bind port " + port + ", retrying for " + retryMillis + " ms: " + e);
            final long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(retryMillis);
            bindRetry = new Thread(new Runnable() {
                @Override
                public void run() {
                    retryBind(port, token, deadline);
                }
            }, "swingpilot-bind-retry");
            bindRetry.setDaemon(true);
            bindRetry.start();
        }
    }

    /**
     * Writes the token file outside the class lock: that can take seconds while another process holds the token
     * file lock, and stop() or isRunning() may be called on the event dispatch thread meanwhile.
     */
    private static void retryBind(int port, String token, long deadline) {
        while (true) {
            try {
                Thread.sleep(BIND_RETRY_INTERVAL_MS);
            } catch (InterruptedException e) {
                return;
            }
            SwingPilotServer s;
            synchronized (SwingPilotServer.class) {
                if (bindRetry != Thread.currentThread()) {
                    return; // cancelled by stop() or replaced by a later start
                }
                if (instance != null) {
                    bindRetry = null;
                    return;
                }
                try {
                    s = open(port, token);
                } catch (BindException e) {
                    if (System.nanoTime() - deadline < 0) {
                        continue;
                    }
                    bindRetry = null;
                    couldNotStart(port, e);
                    return;
                } catch (IOException | RuntimeException e) {
                    bindRetry = null;
                    couldNotStart(port, e);
                    return;
                }
                bindRetry = null;
                starting = s;
            }
            finishStart(s);
            return;
        }
    }

    private static void finishStart(SwingPilotServer s) {
        Exception failure = null;
        try {
            s.writeToken();
        } catch (IOException | RuntimeException e) {
            failure = e;
        }
        synchronized (SwingPilotServer.class) {
            boolean wanted = starting == s && instance == null;
            if (starting == s) {
                starting = null;
            }
            if (wanted && failure == null) {
                try {
                    s.listen();
                    instance = s;
                    return;
                } catch (RuntimeException e) {
                    failure = e;
                }
            }
            if (wanted) {
                couldNotStart(s.bound, failure);
            }
        }
        s.close();
    }

    private static void cancelBindRetry() {
        if (bindRetry != null) {
            bindRetry.interrupt();
            bindRetry = null;
        }
        if (starting != null) {
            // frees the port at once; the retry thread removes the token file, if it got to write one
            starting.cancelled.set(true);
            starting.closePort();
            starting = null;
        }
    }

    private static void couldNotStart(int port, Exception e) {
        System.err.println("[swingpilot] could not start on port " + port + ": " + e);
    }

    /** Reports every failure itself except a busy port, which the caller may want to retry. */
    private static void tryStart(int port, String token) throws BindException {
        if (instance != null || starting != null && starting.bound == port) {
            return;
        }
        if (port < 0 || port > 65535) {
            System.err.println("[swingpilot] invalid port '" + port + "' (must be 0..65535)");
            return;
        }
        try {
            instance = open(port, token);
            instance.writeToken();
            instance.listen();
        } catch (BindException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            discard();
            couldNotStart(port, e);
        }
    }

    private static SwingPilotServer open(int port, String token) throws IOException {
        DenyList.setDenyPatterns(parsePatterns(Config.get("swingpilot.deny", "SWINGPILOT_DENY")));
        Sensitive.setPatterns(parsePatterns(Config.get("swingpilot.sensitive", "SWINGPILOT_SENSITIVE")));
        Policy.setDangerousAllowed(Config.isTrue("swingpilot.dangerous", "SWINGPILOT_DANGEROUS"));
        return new SwingPilotServer(port, token);
    }

    /**
     * The port is bound already; the token file comes before {@link #listen()}, so no request is answered while a
     * client still finds no token file, or the one of the previous run.
     */
    private void writeToken() throws IOException {
        if (!tokenFile) {
            return;
        }
        // agent mode never calls stop(), so the token file goes away when the JVM ends
        Thread cleanup = new Thread(new Runnable() {
            @Override
            public void run() {
                cancelled.set(true);
                TokenFile.deleteIfOwned(bound, token);
            }
        }, "swingpilot-token-cleanup");
        Runtime.getRuntime().addShutdownHook(cleanup);
        tokenCleanup = cleanup;
        Path file = TokenFile.write(bound, token, cancelled);
        if (!cancelled.get()) {
            System.err.println("[swingpilot] token written to " + file);
        }
    }

    private void listen() {
        startAsDaemon();
        warnIfPermissive();
        System.err.println("[swingpilot] listening on http://127.0.0.1:" + bound);
    }

    private static void discard() {
        SwingPilotServer s = instance;
        instance = null;
        if (s != null) {
            s.close();
        }
    }

    /** Removes everything a running or half started server has left: token file, shutdown hook, port, threads. */
    private void close() {
        if (tokenFile) {
            TokenFile.deleteIfOwned(bound, token);
        }
        if (tokenCleanup != null) {
            try {
                Runtime.getRuntime().removeShutdownHook(tokenCleanup);
            } catch (IllegalStateException | SecurityException e) {
                // the JVM is already shutting down, or forbids it; the hook deletes the file anyway
            }
        }
        closePort();
    }

    private synchronized void closePort() {
        if (closed) {
            return;
        }
        closed = true;
        if (!started) {
            // the dispatcher thread closes the selector, and without that the port stays bound (seen on Windows)
            startAsDaemon();
        }
        recorder.shutdown();
        server.stop(0);
        executor.shutdownNow();
    }

    public static synchronized boolean isRunning() {
        return instance != null;
    }

    /** Bound port, or -1 if the endpoint is not running. Used by tests. */
    static synchronized int port() {
        SwingPilotServer s = instance;
        return s == null ? -1 : s.server.getAddress().getPort();
    }

    private void warnIfPermissive() {
        if (token == null || token.isEmpty()) {
            System.err.println(readOnly
                    ? "[swingpilot] WARNING: token=none; any local process can read the UI. "
                            + "Leave the token unset (auto) or set token=<secret>."
                    : "[swingpilot] WARNING: token=none; any local process can drive the UI. "
                            + "Leave the token unset (auto) or set token=<secret>, or use swingpilot.readonly=true.");
        }
        if (readOnly && !Config.isTrue("swingpilot.readonly", "SWINGPILOT_READONLY")) {
            System.err.println("[swingpilot] WARNING: swingpilot.readonly must be true or false, not '"
                    + Config.get("swingpilot.readonly", "SWINGPILOT_READONLY") + "'; the endpoint is read-only.");
        }
        if (Policy.dangerousAllowed()) {
            System.err.println("[swingpilot] WARNING: dangerous operations are enabled "
                    + "(swingpilot.dangerous=true); closing windows and file tools outside the working directory "
                    + "are allowed.");
        }
    }

    /** Application-specific hints for the SwingPilot client, returned by /health. */
    public static void setNotes(String text) {
        notes = text;
    }

    public static synchronized void stop() {
        cancelBindRetry();
        discard();
    }

    static List<String> parsePatterns(String raw) {
        List<String> list = new ArrayList<>();
        if (raw != null) {
            for (String part : raw.split(",")) {
                String pattern = part.trim();
                if (!pattern.isEmpty()) {
                    list.add(pattern);
                }
            }
        }
        return list;
    }

    // ---------------------------------------------------------------- HTTP

    private void handle(HttpExchange ex) {
        requests.incrementAndGet();
        String requestPath = ex.getRequestURI().getPath();
        boolean accepted = false;
        try {
            requireLoopbackClient(ex);
            requireAuthorized(ex);
            accepted = true;
            String method = ex.getRequestMethod();
            if (!"GET".equalsIgnoreCase(method) && !"POST".equalsIgnoreCase(method)) {
                throw new SwingPilotException(405, Codes.METHOD_NOT_ALLOWED, "only GET and POST are supported");
            }
            if (readOnly && isPost(ex)) {
                throw new SwingPilotException(403, Codes.READ_ONLY, "Endpoint is read-only (swingpilot.readonly=true)");
            }
            final Map<String, String> p = params(ex);
            if (isPost(ex)) {
                audit.request(method, requestPath, p);
            }
            switch (requestPath) {
                case "/":
                case "/health":
                    sendJson(ex, 200, Edt.query(new Callable<Object>() {
                        @Override
                        public Object call() {
                            return health();
                        }
                    }));
                    break;
                case "/windows":
                    sendJson(ex, 200, Edt.query(new Callable<Object>() {
                        @Override
                        public Object call() {
                            return WindowInfo.listWindows();
                        }
                    }));
                    break;
                case "/tree": {
                    final boolean full = Params.bool(p, "full", false);
                    final int maxDepth = Params.intParam(p, "maxDepth", 50, 1, 200);
                    final int limit = Params.intParam(p, "limit", 2000, 1, 20000);
                    sendJson(ex, 200, Edt.query(new Callable<Object>() {
                        @Override
                        public Object call() {
                            Component root = p.containsKey("selector")
                                    ? Selectors.find(p.get("selector"), p.get("within"), p.get("nth"))
                                    : Selectors.window(p.get("window"));
                            return TreeInfo.treeLimited(root, full, maxDepth, limit);
                        }
                    }));
                    break;
                }
                case "/node":
                    sendJson(ex, 200, Edt.query(new Callable<Object>() {
                        @Override
                        public Object call() {
                            return NodeInfo.info(Selectors.find(p.get("selector"), p.get("within"), p.get("nth")));
                        }
                    }));
                    break;
                case "/matches": {
                    final int limit = Params.intParam(p, "limit", 20, 1, 200);
                    sendJson(ex, 200, Edt.query(new Callable<Object>() {
                        @Override
                        public Object call() {
                            return Selectors.matches(p.get("selector"), p.get("within"), limit);
                        }
                    }));
                    break;
                }
                case "/view": {
                    final int maxDepth = Params.intParam(p, "maxDepth", 50, 1, 200);
                    final int limit = Params.intParam(p, "limit", 200, 1, 500);
                    sendJson(ex, 200, Edt.query(new Callable<Object>() {
                        @Override
                        public Object call() {
                            return TreeInfo.view(Selectors.window(p.get("window")), maxDepth, limit);
                        }
                    }));
                    break;
                }
                case "/screenshot": {
                    Component[] target = Edt.query(new Callable<Component[]>() {
                        @Override
                        public Component[] call() {
                            Window w = Selectors.window(p.get("window"));
                            Component c = p.containsKey("selector")
                                    ? Selectors.find(p.get("selector"), p.get("within"), p.get("nth")) : null;
                            return new Component[]{w, c};
                        }
                    });
                    byte[] png = Screenshots.screenshot((Window) target[0], target[1],
                            Params.doubleParam(p, "x", 0), Params.doubleParam(p, "y", 0),
                            Params.doubleParam(p, "width", -1), Params.doubleParam(p, "height", -1), p.get("mode"));
                    ex.getResponseHeaders().set("Content-Type", "image/png");
                    ex.sendResponseHeaders(200, png.length);
                    try (OutputStream os = ex.getResponseBody()) {
                        os.write(png);
                    }
                    break;
                }
                case "/operations": {
                    Map<String, Object> operations = new LinkedHashMap<>();
                    operations.put("read", Operations.names(Operations.Kind.READ));
                    operations.put("write", Operations.names(Operations.Kind.WRITE));
                    sendJson(ex, 200, operations);
                    break;
                }
                case "/exec": {
                    Operations.Operation op = Operations.get(Params.req(p, "op"));
                    if (op.kind != Operations.Kind.READ) {
                        requirePost(ex);
                    }
                    sendJson(ex, 200, Settle.apply(op, p));
                    break;
                }
                default: {
                    Map<String, Object> record = recorder.route(requestPath, isPost(ex), p);
                    if (record != null) {
                        sendJson(ex, 200, record);
                        break;
                    }
                    String operation = ACTION_ROUTES.get(requestPath);
                    if (operation == null) {
                        throw new SwingPilotException(404, Codes.UNKNOWN_ENDPOINT, "unknown endpoint " + requestPath);
                    }
                    Operations.Operation op = Operations.get(operation);
                    if (op.kind != Operations.Kind.READ) {
                        requirePost(ex);
                    }
                    sendJson(ex, 200, Settle.apply(op, p));
                }
            }
        } catch (SwingPilotException e) {
            failed(requestPath, e.code, accepted);
            sendError(ex, e.status, e.code, e.getMessage(), e.details);
        } catch (NumberFormatException e) {
            failed(requestPath, Codes.INVALID_NUMBER, accepted);
            sendError(ex, 400, Codes.INVALID_NUMBER, "invalid number: " + e.getMessage(), null);
        } catch (Exception | LinkageError | StackOverflowError e) {
            // an Error would otherwise close the connection without any response
            failed(requestPath, Codes.INTERNAL_ERROR, accepted);
            sendError(ex, 500, Codes.INTERNAL_ERROR, e.toString(), null);
        } finally {
            ex.close();
        }
    }

    /**
     * Rejections before authentication get at most one audit line per code and second: any local process can cause
     * them, and must not be able to rotate the real entries out of the log.
     */
    private void failed(String path, String code, boolean accepted) {
        lastErrorCode = code;
        if (!accepted) {
            Long second = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime());
            synchronized (rejections) {
                if (second.equals(rejections.put(code, second))) {
                    return;
                }
            }
        }
        audit.error(path, code);
    }

    private Map<String, Object> health() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", "ok");
        m.put("version", version());
        m.put("apiVersion", API_VERSION);
        m.put("java", System.getProperty("java.version"));
        LookAndFeel laf = UIManager.getLookAndFeel();
        m.put("lookAndFeel", laf == null ? null : laf.getName());
        m.put("headless", GraphicsEnvironment.isHeadless());
        m.put("uptimeMs", System.currentTimeMillis() - startedAt);
        m.put("requests", requests.get());
        m.put("readonly", readOnly);
        m.put("dangerous", Policy.dangerousAllowed());
        m.put("token", token != null && !token.isEmpty());
        m.put("audit", audit.enabled());
        m.put("actionTimeoutMs", Edt.actionTimeoutMs());
        m.put("recording", recorder.state());
        String lastError = lastErrorCode;
        if (lastError != null) {
            m.put("lastError", lastError);
        }
        List<Window> windows = WindowInfo.showingWindows();
        List<String> titles = new ArrayList<>();
        for (Window w : windows) {
            String title = WindowInfo.title(w);
            if (title != null) {
                titles.add(title);
            }
        }
        m.put("windows", windows.size());
        m.put("titles", titles);
        List<Map<String, Object>> dialogs = WindowInfo.modalDialogs();
        if (!dialogs.isEmpty()) {
            m.put("dialogs", dialogs);
        }
        String n = notes != null ? notes : System.getProperty("swingpilot.notes");
        if (!Config.isBlank(n)) {
            m.put("notes", n);
        }
        return m;
    }

    /** Implementation-Version from the jar manifest, "dev" when running from classes. */
    static String version() {
        Package pkg = SwingPilotServer.class.getPackage();
        String v = pkg == null ? null : pkg.getImplementationVersion();
        return v == null || Config.isBlank(v) ? "dev" : v;
    }

    /**
     * DNS rebinding guard: a page on evil.example that resolves to 127.0.0.1 is same-origin with this
     * endpoint, so binding to loopback alone does not keep browsers out. Browsers send the page's host in
     * {@code Host} and an {@code Origin} on POST and cross-origin requests; SwingPilot clients send
     * {@code Host: 127.0.0.1:<port>} and no {@code Origin}.
     */
    private void requireLoopbackClient(HttpExchange ex) {
        int port = server.getAddress().getPort();
        String host = ex.getRequestHeaders().getFirst("Host");
        if (!isLoopbackHost(host, port)) {
            throw new SwingPilotException(403, Codes.HOST_REJECTED, "Host header '" + host
                    + "' does not name this endpoint; use http://127.0.0.1:" + port);
        }
        if (ex.getRequestHeaders().containsKey("Origin")) {
            throw new SwingPilotException(403, Codes.ORIGIN_REJECTED,
                    "requests from web pages (Origin header) are not accepted");
        }
    }

    static boolean isLoopbackHost(String host, int port) {
        if (host == null) {
            return false;
        }
        String h = host.trim().toLowerCase(Locale.ROOT);
        for (String name : new String[]{"127.0.0.1", "localhost", "[::1]"}) {
            if (h.equals(name + ":" + port) || (port == 80 && h.equals(name))) {
                return true;
            }
        }
        return false;
    }

    private void requireAuthorized(HttpExchange ex) {
        if (token != null && !token.isEmpty()) {
            String given = ex.getRequestHeaders().getFirst("X-SwingPilot-Token");
            if (given == null || !MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8),
                    token.getBytes(StandardCharsets.UTF_8))) {
                throw new SwingPilotException(401, Codes.UNAUTHORIZED, "missing or wrong X-SwingPilot-Token");
            }
        } else if (isPost(ex) && ex.getRequestHeaders().getFirst("X-SwingPilot-Client") == null) {
            throw new SwingPilotException(403, Codes.FORBIDDEN, "POST requires the header X-SwingPilot-Client. It stops "
                    + "browser pages from triggering actions on the local endpoint; the SwingPilot MCP server sends it "
                    + "automatically.");
        }
    }

    private static boolean isPost(HttpExchange ex) {
        return "POST".equalsIgnoreCase(ex.getRequestMethod());
    }

    private static void requirePost(HttpExchange ex) {
        if (!isPost(ex)) {
            throw new SwingPilotException(405, Codes.METHOD_NOT_ALLOWED, "use POST");
        }
    }

    /** Sends an error response unless the headers were already sent (e.g. a screenshot failed while streaming). */
    private static void sendError(HttpExchange ex, int status, String code, String message, Map<String, Object> details) {
        try {
            sendJson(ex, status, error(code, message, details));
        } catch (IOException | RuntimeException ignored) {
            // response already started, nothing left to report
        }
    }

    private static Map<String, Object> error(String code, String message, Map<String, Object> details) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("error", message);
        m.put("code", code);
        if (details != null && !details.isEmpty()) {
            m.put("details", details);
        }
        return m;
    }

    /** Query string plus application/x-www-form-urlencoded body. */
    private static Map<String, String> params(HttpExchange ex) throws IOException {
        Map<String, String> p = new HashMap<>();
        parse(ex.getRequestURI().getRawQuery(), p);
        if (isPost(ex)) {
            byte[] body = readAtMost(ex.getRequestBody(), MAX_BODY_BYTES + 1);
            if (body.length > MAX_BODY_BYTES) {
                throw new SwingPilotException(413, Codes.BODY_TOO_LARGE, "request body larger than " + MAX_BODY_BYTES + " bytes");
            }
            parse(new String(body, StandardCharsets.UTF_8), p);
        }
        return p;
    }

    /** InputStream.readNBytes is Java 9. */
    static byte[] readAtMost(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int n;
        while (total < limit && (n = in.read(buffer, 0, Math.min(buffer.length, limit - total))) > 0) {
            out.write(buffer, 0, n);
            total += n;
        }
        return out.toByteArray();
    }

    static void parse(String raw, Map<String, String> into) {
        if (raw == null || raw.isEmpty()) {
            return;
        }
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) {
                continue;
            }
            int eq = pair.indexOf('=');
            String k = eq < 0 ? pair : pair.substring(0, eq);
            String v = eq < 0 ? "" : pair.substring(eq + 1);
            try {
                into.put(URLDecoder.decode(k, "UTF-8"), URLDecoder.decode(v, "UTF-8"));
            } catch (IllegalArgumentException e) {
                throw new SwingPilotException(400, Codes.BAD_REQUEST, "malformed form encoding: " + e.getMessage());
            } catch (UnsupportedEncodingException e) {
                throw new IllegalStateException(e); // every JVM supports UTF-8
            }
        }
    }

    private static void sendJson(HttpExchange ex, int status, Object body) throws IOException {
        byte[] bytes = Json.write(body instanceof List || body instanceof Map ? body : String.valueOf(body))
                .getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
