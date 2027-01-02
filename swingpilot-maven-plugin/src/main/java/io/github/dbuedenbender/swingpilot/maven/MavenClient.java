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
package io.github.dbuedenbender.swingpilot.maven;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** The MCP clients supported by {@code swingpilot:setup} and {@code swingpilot:uninstall}. */
enum MavenClient {

    CLAUDE_CODE("claude-code", "Claude Code"),
    CLAUDE_DESKTOP("claude-desktop", "Claude Desktop"),
    CURSOR("cursor", "Cursor"),
    CODEX("codex", "Codex"),
    OPENCODE("opencode", "OpenCode");

    private final String key;
    private final String displayName;

    MavenClient(String key, String displayName) {
        this.key = key;
        this.displayName = displayName;
    }

    String key() {
        return key;
    }

    String displayName() {
        return displayName;
    }

    static List<MavenClient> all() {
        return new ArrayList<MavenClient>(Arrays.asList(values()));
    }

    static MavenClient parse(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if ("claude-code".equals(value) || "claude_code".equals(value) || "claudecode".equals(value)
                || "claude".equals(value)) {
            return CLAUDE_CODE;
        }
        if ("claude-desktop".equals(value) || "claude_desktop".equals(value) || "claudedesktop".equals(value)) {
            return CLAUDE_DESKTOP;
        }
        if ("cursor".equals(value)) {
            return CURSOR;
        }
        if ("codex".equals(value)) {
            return CODEX;
        }
        if ("opencode".equals(value) || "open-code".equals(value) || "open_code".equals(value)) {
            return OPENCODE;
        }
        throw new IllegalArgumentException("Unknown client '" + raw + "'. Supported clients: "
                + supportedNames());
    }

    /**
     * Parses a comma-separated list of clients. An empty value or {@code all} selects every supported client.
     */
    static List<MavenClient> parseList(String raw) {
        if (raw == null || raw.trim().isEmpty() || "all".equalsIgnoreCase(raw.trim())) {
            return all();
        }
        LinkedHashSet<MavenClient> selected = new LinkedHashSet<MavenClient>();
        String[] parts = raw.split(",");
        for (String part : parts) {
            String value = part.trim();
            if (!value.isEmpty()) {
                selected.add(parse(value));
            }
        }
        if (selected.isEmpty()) {
            throw new IllegalArgumentException("No clients selected. Supported clients: " + supportedNames());
        }
        return new ArrayList<MavenClient>(selected);
    }

    static String supportedNames() {
        StringBuilder names = new StringBuilder();
        for (MavenClient client : values()) {
            if (names.length() > 0) {
                names.append(", ");
            }
            names.append(client.key);
        }
        return names.toString();
    }
}
