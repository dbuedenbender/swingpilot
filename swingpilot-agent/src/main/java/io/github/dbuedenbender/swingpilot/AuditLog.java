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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Optional JSONL audit trail for write requests. Configured with {@code swingpilot.auditFile} /
 * {@code SWINGPILOT_AUDIT_FILE}; disabled when the value is blank. Only request metadata is logged: never the
 * token, request body, text field contents or password values. Screen opening additionally writes a
 * {@code screen} entry with outcome {@code opened} or {@code rejected}, the bean or class name and the window
 * {@code uid} when opened. Hot reload writes a {@code reload} entry with outcome {@code applied} or
 * {@code rejected}, the class names and the error code when rejected.
 */
final class AuditLog {

    private static final long MAX_BYTES = 8L * 1024 * 1024;

    private final Path file;
    private boolean failureLogged;

    AuditLog(String raw) {
        this.file = Config.isBlank(raw) ? null : Paths.get(raw.trim()).toAbsolutePath();
    }

    boolean enabled() {
        return file != null;
    }

    /** One accepted write request; called after authentication and parameter parsing. */
    void request(String method, String path, Map<String, String> p) {
        if (file == null) {
            return;
        }
        Map<String, Object> entry = base("request");
        entry.put("method", method);
        entry.put("path", path);
        putIfPresent(entry, "op", p.get("op"));
        putIfPresent(entry, "selector", p.get("selector"));
        putIfPresent(entry, "window", p.get("window"));
        putIfPresent(entry, "source", p.get("source"));
        putIfPresent(entry, "target", p.get("target"));
        putIfPresent(entry, "action", p.get("action") != null ? p.get("action") : p.get("dropAction"));
        putIfPresent(entry, "bean", p.get("bean"));
        putIfPresent(entry, "className", className(p));
        append(entry);
    }

    /** One screen opened by the agent, with its source and whether it was newly created or reused. */
    void screenOpened(String source, String bean, String className, boolean created, String uid) {
        if (file == null) {
            return;
        }
        Map<String, Object> entry = screen("opened", source, bean, className);
        entry.put("created", Boolean.valueOf(created));
        putIfPresent(entry, "uid", uid);
        append(entry);
    }

    /** One rejected attempt to open a screen, with the stable error code and no request body. */
    void screenRejected(String source, String bean, String className, String code) {
        if (file == null) {
            return;
        }
        Map<String, Object> entry = screen("rejected", source, bean, className);
        putIfPresent(entry, "code", code);
        append(entry);
    }

    /** One hot reload attempt with its class names, outcome and optional stable error code. */
    void reload(String outcome, List<String> classNames, String code) {
        if (file == null) {
            return;
        }
        Map<String, Object> entry = base("reload");
        entry.put("outcome", outcome);
        entry.put("classes", classNames == null ? Collections.<String>emptyList() : classNames);
        putIfPresent(entry, "code", code);
        append(entry);
    }

    private Map<String, Object> screen(String outcome, String source, String bean, String className) {
        Map<String, Object> entry = base("screen");
        entry.put("outcome", outcome);
        putIfPresent(entry, "source", source);
        putIfPresent(entry, "bean", bean);
        putIfPresent(entry, "className", className);
        return entry;
    }

    private static String className(Map<String, String> p) {
        String className = p.get("className");
        return Config.isBlank(className) ? p.get("class") : className;
    }

    /** One failed write request; the message is omitted because it can contain typed text. */
    void error(String path, String code) {
        if (file == null) {
            return;
        }
        Map<String, Object> entry = base("error");
        entry.put("path", path);
        putIfPresent(entry, "code", code);
        append(entry);
    }

    private Map<String, Object> base(String event) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("time", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ROOT).format(new Date()));
        entry.put("timeMs", System.currentTimeMillis());
        entry.put("event", event);
        return entry;
    }

    private static void putIfPresent(Map<String, Object> entry, String key, String value) {
        if (!Config.isBlank(value)) {
            entry.put(key, value);
        }
    }

    private synchronized void append(Map<String, Object> entry) {
        if (file == null) {
            return;
        }
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (Files.exists(file) && Files.size(file) > MAX_BYTES) {
                Path previous = file.resolveSibling(file.getFileName().toString() + ".1");
                Files.move(file, previous, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.write(file, (Json.write(entry) + "\n").getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            if (!failureLogged) {
                failureLogged = true;
                System.err.println("[swingpilot] audit log failed for " + file + ": " + e);
            }
        }
    }
}