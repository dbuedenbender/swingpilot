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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Map;

/**
 * What SWINGPILOT_DANGEROUS=false still allows: closing windows and tabs, and writing files outside the
 * working directory. The endpoint enforces the same rules; these checks give the agent a clear message before
 * the request.
 */
final class ToolPolicy {

    private static volatile boolean dangerousAllowed = "true".equalsIgnoreCase(
            String.valueOf(System.getenv("SWINGPILOT_DANGEROUS")).trim());

    private ToolPolicy() {
    }

    static void configure(boolean allowDangerous) {
        dangerousAllowed = allowDangerous;
    }

    static boolean dangerousAllowed() {
        return dangerousAllowed;
    }

    /** Sub-actions of enabled tools that SWINGPILOT_DANGEROUS=false still rejects; null when allowed. */
    static String blockedByPolicy(String name, Map<String, Object> a) {
        if (dangerousAllowed) {
            return null;
        }
        Map<String, Object> nested = a.get("args") instanceof Map ? Results.asMap(a.get("args")) : Map.of();
        String op = Results.str(a.get("op"));
        String action = "swing_exec".equals(name) ? Results.str(nested.get("action")) : Results.str(a.get("action"));
        boolean closes = "close".equalsIgnoreCase(action)
                && ("swing_window".equals(name) || "swing_tab".equals(name)
                        || "swing_exec".equals(name) && ("window".equals(op) || "tab".equals(op)));
        return closes ? name + (op == null ? "" : " op=" + op) + (action == null ? "" : " action=" + action)
                + " is disabled (SWINGPILOT_DANGEROUS=false)" : null;
    }

    /** SWINGPILOT_DANGEROUS check without the profile check, for replayed steps; null when allowed. */
    static String dangerousBlocked(String name, Map<String, Object> a) {
        return blockedByPolicy(name, a);
    }

    /**
     * Path for a file the MCP server writes (plans, baselines, diffs, reports). With SWINGPILOT_DANGEROUS=false
     * it must lie below the working directory, so a client cannot write anywhere on the disk.
     */
    static Path writablePath(String raw) {
        return confined(raw, "Writing");
    }

    /** Path for a file a tool reads (plans, screenshot baselines); same rule as {@link #writablePath}. */
    static Path readablePath(String raw) {
        return confined(raw, "Reading");
    }

    /**
     * Symbolic links are resolved for the part of the path that exists, so a link below the working
     * directory cannot point the write or read elsewhere. The resolved path is returned, so the file
     * operation uses the path that was checked, not one whose links could still change in between.
     */
    private static Path confined(String raw, String verb) {
        Path path = Path.of(raw);
        if (dangerousAllowed) {
            return path;
        }
        try {
            Path cwd = Path.of("").toAbsolutePath().toRealPath();
            Path real = realPath(path.toAbsolutePath().normalize());
            if (!real.startsWith(cwd)) {
                throw new ToolError(verb + " '" + raw + "' is not allowed: with SWINGPILOT_DANGEROUS=false files must lie below "
                        + cwd);
            }
            return real;
        } catch (IOException e) {
            throw new ToolError(verb + " '" + raw + "' is not allowed: " + e.getMessage());
        }
    }

    private static Path realPath(Path absolute) throws IOException {
        Path existing = absolute;
        Path rest = null;
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            Path name = existing.getFileName();
            rest = rest == null ? name : name.resolve(rest);
            existing = existing.getParent();
        }
        if (existing == null) {
            return absolute;
        }
        Path real = existing.toRealPath();
        return rest == null ? real : real.resolve(rest).normalize();
    }
}
