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
import io.github.dbuedenbender.swingpilot.internal.TokenFiles;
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
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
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

    private static final int MAX_BODY_BYTES = 1 << 20;
    private static final int MAX_HTTP_THREADS = 8;

    /** Direct action endpoints for clients that do not use /exec; all of them run through {@link Operations}. */
    private static final Map<String, String> ACTION_ROUTES = new HashMap<>();

    static {
        ACTION_ROUTES.put("/click", "click");
        ACTION_ROUTES.put("/hover", "hover");
        ACTION_ROUTES.put("/drag", "drag");
        ACTION_ROUTES.put("/setText", "setText");
        ACTION_ROUTES.put("/type", "type");
        ACTION_ROUTES.put("/key", "pressKey");
        ACTION_ROUTES.put("/select", "select");
        ACTION_ROUTES.put("/value", "value");
        ACTION_ROUTES.put("/expand", "expand");
        ACTION_ROUTES.put("/check", "check");
        ACTION_ROUTES.put("/menu", "menu");
        ACTION_ROUTES.put("/dialog", "dialog");
        ACTION_ROUTES.put("/robotClick", "robotClick");
        ACTION_ROUTES.put("/robotDrag", "robotDrag");
        ACTION_ROUTES.put("/screen/open", "openScreen");
    }

    private final HttpServer server;
    private final ExecutorService executor;
    private Thread tokenCleanup;
    private final String token;
    private final boolean tokenFile;
    private final boolean readOnly;
    private final AuditLog audit;
    private final long startedAt = System.currentTimeMillis();
    private final java.util.concurrent.atomic.AtomicLong requests = new java.util.concurrent.atomic.AtomicLong();
    private volatile String lastErrorCode;

    private SwingPilotServer(int port, String token, boolean readOnly, String auditFile) throws IOException {
        String mode = Config.isBlank(token) ? TokenFile.AUTO : token.trim();
        this.tokenFile = TokenFile.AUTO.equalsIgnoreCase(mode);
        this.token = tokenFile ? TokenFile.generate() : NO_TOKEN.equalsIgnoreCase(mode) ? null : token;
        this.readOnly = readOnly;
        this.audit = new AuditLog(auditFile);
        this.server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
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
     * HttpServer creates its "HTTP-Dispatcher" thread in start() without setting the daemon flag, so the
     * thread inherits it from the caller. Starting from a daemon thread keeps the endpoint from holding the
     * JVM open after the application has ended without calling {@link #stop()} (typical in agent mode).
     */
    private void startAsDaemon() {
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
     * for this port; {@code none} turns authentication off. An invalid configuration is reported on stderr and
     * leaves the endpoint off.
     */
    public static synchronized void start(int port, String token) {
        start(port, token, Collections.<String, String>emptyMap());
    }

    /**
     * {@code agentArgs} may hold readonly, dangerous, strictSelectors, clickMode, hoverMode, hotreload,
     * hotreloadFolders, deny, notes and auditFile; they apply to this start only.
     */
    static synchronized void start(int port, String token, Map<String, String> agentArgs) {
        if (instance != null) {
            return;
        }
        if (port < 0 || port > 65535) {
            System.err.println("[swingpilot] invalid port '" + port + "' (must be 0..65535)");
            return;
        }
        try {
            // everything that can be wrong is read before the port is bound
            boolean readOnly = Config.flag(agentArgs, "readonly", "SWINGPILOT_READONLY", true);
            boolean dangerous = Config.flag(agentArgs, "dangerous", "SWINGPILOT_DANGEROUS", false);
            boolean strict = Config.strictSelectors(agentArgs);
            String clickMode = Config.mode(agentArgs, "clickMode", "SWINGPILOT_CLICK_MODE", "user",
                    "user", "fire", "mouse");
            String hoverMode = Config.mode(agentArgs, "hoverMode", "SWINGPILOT_HOVER_MODE", "user",
                    "user", "mouse");
            boolean hotReload = Config.flag(agentArgs, "hotreload", "SWINGPILOT_HOTRELOAD", false);
            String hotReloadFoldersRaw = agentArgs.containsKey("hotreloadFolders")
                    ? agentArgs.get("hotreloadFolders")
                    : Config.get("swingpilot.hotreloadFolders", "SWINGPILOT_HOTRELOAD_FOLDERS");
            List<Path> hotReloadFolders = HotReload.parseClassFolders(hotReloadFoldersRaw);
            String denyRaw = agentArgs.containsKey("deny") ? agentArgs.get("deny")
                    : Config.get("swingpilot.deny", "SWINGPILOT_DENY");
            List<String> deny = parsePatterns(denyRaw);
            DenyList.setDenyPatterns(deny);
            if (agentArgs.containsKey("notes")) {
                setNotes(agentArgs.get("notes"));
            }
            String auditFile = agentArgs.containsKey("auditFile") ? agentArgs.get("auditFile")
                    : Config.get("swingpilot.auditFile", "SWINGPILOT_AUDIT_FILE");
            final long pid = TokenFiles.currentPid();
            TokenFiles.cleanupStaleRegistries(pid);
            instance = new SwingPilotServer(port, token, readOnly, auditFile);
            Policy.setDangerousAllowed(dangerous);
            Policy.setStrictSelectors(strict);
            Policy.setReadOnly(readOnly);
            Policy.setHotReloadAllowed(hotReload);
            InputOps.setDefaultModes(clickMode, hoverMode);
            HotReload.setClassFolders(hotReloadFolders);
            if (HotReload.enabled()) {
                ClassSnapshots.startBackgroundSnapshot(JdkAccess.instrumentation());
            }
            instance.startAsDaemon();
            UncaughtExceptions.install();
            final int bound = instance.server.getAddress().getPort();
            final String boundToken = instance.token;
            final boolean hasTokenFile = instance.tokenFile;
            if (hasTokenFile) {
                System.err.println("[swingpilot] token written to " + TokenFile.write(bound, instance.token));
            }
            try {
                System.err.println("[swingpilot] registry written to "
                        + TokenFile.writeRegistry(bound, boundToken, version()));
            } catch (IOException e) {
                System.err.println("[swingpilot] WARNING: could not write the registry file: " + e);
            }
            // agent mode never calls stop(), so the files go away when the JVM ends
            Thread cleanup = new Thread(new Runnable() {
                @Override
                public void run() {
                    if (hasTokenFile) {
                        TokenFile.deleteIfOwned(bound, boundToken);
                    }
                    TokenFile.deleteRegistryIfOwned(pid, bound, boundToken);
                }
            }, "swingpilot-token-cleanup");
            Runtime.getRuntime().addShutdownHook(cleanup);
            instance.tokenCleanup = cleanup;
            instance.warnIfPermissive();
            System.err.println("[swingpilot] readonly=" + readOnly + " dangerous=" + dangerous + " strictSelectors="
                    + strict + " token=" + instance.tokenRequired() + " denyPatterns=" + deny.size()
                    + " hotreload=" + HotReload.enabled() + " hotreloadFolders="
                    + HotReload.classFolders().size() + " structuralChanges="
                    + HotReload.structuralChangesSupported() + " clickMode=" + clickMode
                    + " hoverMode=" + hoverMode);
            System.err.println("[swingpilot] listening on http://127.0.0.1:" + bound);
        } catch (IOException | IllegalArgumentException e) {
            if (instance != null) {
                instance.server.stop(0);
                instance.executor.shutdownNow();
            }
            UncaughtExceptions.uninstall();
            instance = null;
            Policy.setStrictSelectors(null);
            Policy.setHotReloadAllowed(false);
            Policy.setReadOnly(true);
            InputOps.resetDefaultModes();
            HotReload.clear();
            System.err.println("[swingpilot] could not start on port " + port + ": "
                    + (e instanceof IllegalArgumentException ? e.getMessage() : e.toString()));
        }
    }

    public static synchronized boolean isRunning() {
        return instance != null;
    }

    /** Bound port, or -1 if the endpoint is not running. Used by tests. */
    static synchronized int port() {
        SwingPilotServer s = instance;
        return s == null ? -1 : s.server.getAddress().getPort();
    }

    private boolean tokenRequired() {
        return token != null && !token.isEmpty();
    }

    private void warnIfPermissive() {
        if (!tokenRequired()) {
            System.err.println("[swingpilot] WARNING: token=none; any local process can drive the UI. "
                    + "Leave the token unset (auto) or set token=<secret>, or use swingpilot.readonly=true.");
        }
        if (Policy.dangerousAllowed()) {
            System.err.println("[swingpilot] WARNING: dangerous operations are enabled "
                    + "(swingpilot.dangerous=true); closing windows and file tools outside the working directory "
                    + "are allowed.");
        }
        if (Policy.hotReloadAllowed()) {
            if (Policy.readOnly()) {
                System.err.println("[swingpilot] hot reload is configured but rejected in read-only mode "
                        + "(swingpilot.readonly=true)");
            } else if (HotReload.classFolders().isEmpty()) {
                System.err.println("[swingpilot] WARNING: hot reload is enabled (swingpilot.hotreload=true) but no "
                        + "class folders are configured (swingpilot.hotreloadFolders); every reload will be rejected.");
            } else {
                System.err.println("[swingpilot] WARNING: hot reload is enabled (swingpilot.hotreload=true); "
                        + "compiled classes from " + HotReload.classFolders().size()
                        + " configured class folder(s) can be loaded into the running application.");
            }
        }
    }

    /** Application-specific hints for the SwingPilot client, returned by /health. */
    public static void setNotes(String text) {
        notes = text;
    }

    public static synchronized void stop() {
        if (instance != null) {
            int boundPort = instance.server.getAddress().getPort();
            if (instance.tokenFile) {
                TokenFile.deleteIfOwned(boundPort, instance.token);
            }
            TokenFile.deleteRegistryIfOwned(TokenFiles.currentPid(), boundPort, instance.token);
            if (instance.tokenCleanup != null) {
                try {
                    Runtime.getRuntime().removeShutdownHook(instance.tokenCleanup);
                } catch (IllegalStateException e) {
                    // the JVM is already shutting down; the hook deletes the file anyway
                }
            }
            instance.server.stop(0);
            instance.executor.shutdownNow();
            UncaughtExceptions.uninstall();
            instance = null;
            Policy.setStrictSelectors(null);
            Policy.setReadOnly(true);
            Policy.setHotReloadAllowed(false);
            InputOps.resetDefaultModes();
            HotReload.clear();
            PendingActions.clear();
        }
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
        boolean actionAnswer = ACTION_ROUTES.containsKey(requestPath);
        Map<String, String> parsedParams = null;
        try {
            if (!fromLoopbackClient(ex) || !authorized(ex)) {
                return;
            }
            String method = ex.getRequestMethod();
            if (!"GET".equalsIgnoreCase(method) && !"POST".equalsIgnoreCase(method)) {
                sendJson(ex, 405, error(Codes.METHOD_NOT_ALLOWED, "only GET and POST are supported"));
                return;
            }
            if (readOnly && isPost(ex)) {
                audit.error(requestPath, Codes.READ_ONLY);
                sendJson(ex, 403, error(Codes.READ_ONLY, "Endpoint is read-only (swingpilot.readonly=true)"));
                return;
            }
            final Map<String, String> p = params(ex);
            parsedParams = p;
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
                    final String format = viewFormat(p.get("format"));
                    if ("text".equals(format)) {
                        sendText(ex, 200, Edt.query(new Callable<String>() {
                            @Override
                            public String call() {
                                return TextView.format(Selectors.window(p.get("window")), maxDepth, limit);
                            }
                        }));
                    } else {
                        sendJson(ex, 200, Edt.query(new Callable<Object>() {
                            @Override
                            public Object call() {
                                return TreeInfo.view(Selectors.window(p.get("window")), maxDepth, limit);
                            }
                        }));
                    }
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
                case "/spring":
                    sendJson(ex, 200, Settle.apply(Operations.get("springContext"), p));
                    break;
                case "/spring/beans":
                    sendJson(ex, 200, Settle.apply(Operations.get("springBeans"), p));
                    break;
                case "/exec": {
                    Operations.Operation op = Operations.get(Params.req(p, "op"));
                    actionAnswer = true;
                    if (op.kind != Operations.Kind.READ) {
                        requirePost(ex);
                    }
                    Map<String, Object> answer = Settle.apply(op, p);
                    if ("openScreen".equals(op.name)) {
                        auditScreenOpened(p, answer);
                    }
                    if ("hotReload".equals(op.name)) {
                        auditHotReloadOpened(p, answer);
                    }
                    sendJson(ex, 200, answer);
                    break;
                }
                default: {
                    String operation = ACTION_ROUTES.get(requestPath);
                    if (operation == null) {
                        sendJson(ex, 404, error(Codes.UNKNOWN_ENDPOINT, "unknown endpoint " + requestPath));
                        break;
                    }
                    Operations.Operation op = Operations.get(operation);
                    if (op.kind != Operations.Kind.READ) {
                        requirePost(ex);
                    }
                    Map<String, Object> answer = Settle.apply(op, p);
                    if ("openScreen".equals(op.name)) {
                        auditScreenOpened(p, answer);
                    }
                    sendJson(ex, 200, answer);
                }
            }
        } catch (SwingPilotException e) {
            lastErrorCode = e.code;
            auditScreenRejected(requestPath, parsedParams, isPost(ex), e.code);
            auditHotReloadRejected(requestPath, parsedParams, isPost(ex), e.code);
            audit.error(requestPath, e.code);
            sendError(ex, e.status, e.code, e.getMessage(), e.details, actionAnswer);
        } catch (NumberFormatException e) {
            lastErrorCode = Codes.INVALID_NUMBER;
            auditScreenRejected(requestPath, parsedParams, isPost(ex), Codes.INVALID_NUMBER);
            auditHotReloadRejected(requestPath, parsedParams, isPost(ex), Codes.INVALID_NUMBER);
            audit.error(requestPath, Codes.INVALID_NUMBER);
            sendError(ex, 400, Codes.INVALID_NUMBER, "invalid number: " + e.getMessage(), null, actionAnswer);
        } catch (Exception | LinkageError | StackOverflowError e) {
            // an Error would otherwise close the connection without any response
            lastErrorCode = Codes.INTERNAL_ERROR;
            auditScreenRejected(requestPath, parsedParams, isPost(ex), Codes.INTERNAL_ERROR);
            auditHotReloadRejected(requestPath, parsedParams, isPost(ex), Codes.INTERNAL_ERROR);
            audit.error(requestPath, Codes.INTERNAL_ERROR);
            sendError(ex, 500, Codes.INTERNAL_ERROR, e.toString(), null, actionAnswer);
        } finally {
            ex.close();
        }
    }

    private void auditScreenOpened(Map<String, String> p, Map<String, Object> answer) {
        String bean = p.get("bean");
        String className = screenClassName(p);
        Object source = answer.get("source");
        String sourceName = source != null ? String.valueOf(source)
                : (Config.isBlank(bean) ? "class" : "spring");
        boolean created = Boolean.TRUE.equals(answer.get("created"));
        Object uid = answer.get("uid");
        audit.screenOpened(sourceName, bean, className, created, uid == null ? null : String.valueOf(uid));
    }

    private void auditScreenRejected(String path, Map<String, String> p, boolean post, String code) {
        if (!post || !isOpenScreenRequest(path, p)) {
            return;
        }
        String bean = p == null ? null : p.get("bean");
        String className = screenClassName(p);
        String source = Config.isBlank(bean) ? (Config.isBlank(className) ? null : "class") : "spring";
        audit.screenRejected(source, bean, className, code);
    }

    private static boolean isOpenScreenRequest(String path, Map<String, String> p) {
        if ("/screen/open".equals(path)) {
            return true;
        }
        return "/exec".equals(path) && p != null && "openScreen".equals(p.get("op"));
    }

    private static String screenClassName(Map<String, String> p) {
        if (p == null) {
            return null;
        }
        String className = p.get("className");
        return Config.isBlank(className) ? p.get("class") : className;
    }

    private void auditHotReloadOpened(Map<String, String> p, Map<String, Object> answer) {
        Object outcome = answer.get("outcome");
        List<String> names = "applied".equals(outcome) ? stringList(answer.get("changed"))
                : stringList(answer.get("classes"));
        audit.reload(outcome == null ? "applied" : String.valueOf(outcome), names, null);
    }

    private void auditHotReloadRejected(String path, Map<String, String> p, boolean post, String code) {
        if (!post || p == null || !"/exec".equals(path) || !"hotReload".equals(p.get("op"))) {
            return;
        }
        audit.reload("rejected", HotReload.parseClassList(p.get("classes")), code);
    }

    private static List<String> stringList(Object value) {
        List<String> names = new ArrayList<String>();
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item != null) {
                    names.add(String.valueOf(item));
                }
            }
        }
        return names;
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
        m.put("hotreload", HotReload.enabled());
        List<String> hotReloadFolders = new ArrayList<String>();
        for (Path folder : HotReload.classFolders()) {
            hotReloadFolders.add(folder.toString());
        }
        m.put("hotreloadFolders", hotReloadFolders);
        m.put("structuralChanges", HotReload.structuralChangesSupported());
        m.put("strictSelectors", Edt.strictSelectors());
        m.put("clickMode", InputOps.defaultClickMode());
        m.put("hoverMode", InputOps.defaultHoverMode());
        m.put("actionTimeoutMs", Edt.actionTimeoutMs());
        m.put("token", tokenRequired());
        m.put("audit", audit.enabled());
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
    private boolean fromLoopbackClient(HttpExchange ex) throws IOException {
        int port = server.getAddress().getPort();
        String host = ex.getRequestHeaders().getFirst("Host");
        if (!isLoopbackHost(host, port)) {
            sendJson(ex, 403, error(Codes.HOST_REJECTED, "Host header '" + host + "' does not name this endpoint; "
                    + "use http://127.0.0.1:" + port));
            return false;
        }
        if (ex.getRequestHeaders().containsKey("Origin")) {
            sendJson(ex, 403, error(Codes.ORIGIN_REJECTED, "requests from web pages (Origin header) are not accepted"));
            return false;
        }
        return true;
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

    private boolean authorized(HttpExchange ex) throws IOException {
        if (tokenRequired()) {
            String given = ex.getRequestHeaders().getFirst("X-SwingPilot-Token");
            if (given == null || !MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8),
                    token.getBytes(StandardCharsets.UTF_8))) {
                sendJson(ex, 401, error(Codes.UNAUTHORIZED, "missing or wrong X-SwingPilot-Token"));
                return false;
            }
            return true;
        }
        if (isPost(ex) && ex.getRequestHeaders().getFirst("X-SwingPilot-Client") == null) {
            sendJson(ex, 403, error(Codes.FORBIDDEN, "POST requires the header X-SwingPilot-Client. It stops browser pages from "
                    + "triggering actions on the local endpoint; the SwingPilot MCP server sends it automatically."));
            return false;
        }
        return true;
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
    private static void sendError(HttpExchange ex, int status, String code, String message, Map<String, Object> details,
            boolean actionAnswer) {
        try {
            Map<String, Object> body = error(code, message, details);
            if (actionAnswer) {
                body = UncaughtExceptions.attach(body);
            }
            sendJson(ex, status, body);
        } catch (IOException | RuntimeException ignored) {
            // response already started, nothing left to report
        }
    }

    private static Map<String, Object> error(String code, String message) {
        return error(code, message, null);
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

    /** View output format: json (default, including missing/blank) or text. */
    private static String viewFormat(String raw) {
        if (Config.isBlank(raw)) {
            return "json";
        }
        String value = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if ("json".equals(value) || "text".equals(value)) {
            return value;
        }
        throw new SwingPilotException(400, Codes.INVALID_VALUE, "format must be json or text, not '" + raw + "'");
    }

    private static void sendText(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = String.valueOf(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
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
