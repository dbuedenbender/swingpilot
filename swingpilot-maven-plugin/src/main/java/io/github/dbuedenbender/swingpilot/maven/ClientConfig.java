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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads, patches and renders one client configuration file. JSON files keep every existing setting; TOML files
 * are edited line by line so other tables, comments and formatting stay untouched. Nothing is written here;
 * callers first show the plan and apply it after confirmation.
 */
final class ClientConfig {

    enum Kind {
        CREATE,
        UPDATE,
        UNCHANGED,
        REMOVE,
        DELETE,
        ABSENT
    }

    static final class Plan {
        final MavenClient client;
        final Path path;
        final Kind kind;
        final String content;
        final String preview;
        final String detail;

        Plan(MavenClient client, Path path, Kind kind, String content, String preview, String detail) {
            this.client = client;
            this.path = path;
            this.kind = kind;
            this.content = content;
            this.preview = preview;
            this.detail = detail;
        }

        boolean changes() {
            return kind != Kind.UNCHANGED && kind != Kind.ABSENT;
        }
    }

    private static final String SWINGPILOT = ClientEntry.SERVER_NAME;
    private static final Pattern TABLE_HEADER = Pattern.compile(
            "^\\s*\\[\\[?\\s*([A-Za-z0-9_.\\-\"'\\s]+?)\\s*\\]\\]?\\s*(?:#.*)?$");

    private ClientConfig() {
    }

    static Plan planSetup(MavenClient client, Path path, ClientEntry entry) throws IOException {
        if (client == MavenClient.CODEX) {
            return planTomlSetup(client, path, entry);
        }
        return planJsonSetup(client, path, entry);
    }

    static Plan planUninstall(MavenClient client, Path path, boolean createdBySetup) throws IOException {
        if (client == MavenClient.CODEX) {
            return planTomlUninstall(client, path, createdBySetup);
        }
        return planJsonUninstall(client, path, createdBySetup);
    }

    /** Returns whether the file contains a swingpilot entry; malformed files throw. */
    static boolean hasEntry(MavenClient client, Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            return false;
        }
        String text = FileOps.readUtf8(path);
        if (client == MavenClient.CODEX) {
            return removeTomlSections(normalizeNewlines(text)).removed;
        }
        Map<String, Object> root = parseRoot(text, path);
        Map<String, Object> servers = findJsonParent(root, client, path, false);
        return servers != null && servers.containsKey(SWINGPILOT);
    }

    // ------------------------------------------------------------------ JSON

    private static Plan planJsonSetup(MavenClient client, Path path, ClientEntry entry) throws IOException {
        boolean exists = Files.exists(path);
        Map<String, Object> root;
        if (exists) {
            requireRegularFile(path);
            root = parseRoot(FileOps.readUtf8(path), path);
        } else {
            root = new LinkedHashMap<String, Object>();
        }
        Map<String, Object> servers = findJsonParent(root, client, path, true);
        Map<String, Object> newEntry = client == MavenClient.OPENCODE
                ? entry.openCodeEntry()
                : entry.mcpServersEntry(client == MavenClient.CLAUDE_CODE);
        Object existing = servers.get(SWINGPILOT);
        if (existing != null && existing.equals(newEntry)) {
            return new Plan(client, path, Kind.UNCHANGED, null, null, "already up to date");
        }
        servers.put(SWINGPILOT, newEntry);
        String content = Json.writePretty(root) + "\n";
        Kind kind = exists ? Kind.UPDATE : Kind.CREATE;
        return new Plan(client, path, kind, content, entry.preview(client), kind == Kind.CREATE
                ? "add " + SWINGPILOT + " entry" : "set " + SWINGPILOT + " entry");
    }

    private static Plan planJsonUninstall(MavenClient client, Path path, boolean createdBySetup)
            throws IOException {
        if (!Files.exists(path)) {
            return new Plan(client, path, Kind.ABSENT, null, null, "config file not found");
        }
        requireRegularFile(path);
        Map<String, Object> root = parseRoot(FileOps.readUtf8(path), path);
        Map<String, Object> servers = findJsonParent(root, client, path, false);
        if (servers == null || !servers.containsKey(SWINGPILOT)) {
            return new Plan(client, path, Kind.ABSENT, null, null, "no " + SWINGPILOT + " entry");
        }
        servers.remove(SWINGPILOT);
        if (servers.isEmpty()) {
            if (client == MavenClient.OPENCODE) {
                Object mcpObject = root.get("mcp");
                if (mcpObject instanceof Map) {
                    Map<?, ?> mcp = (Map<?, ?>) mcpObject;
                    mcp.remove("servers");
                    if (mcp.isEmpty()) {
                        root.remove("mcp");
                    }
                }
            } else {
                root.remove("mcpServers");
            }
        }
        if (root.isEmpty() && createdBySetup) {
            return new Plan(client, path, Kind.DELETE, null, null, "delete file created by setup");
        }
        String content = Json.writePretty(root) + "\n";
        return new Plan(client, path, Kind.REMOVE, content, null, "remove " + SWINGPILOT + " entry");
    }

    private static void requireRegularFile(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("Configuration path is not a regular file: " + path);
        }
    }

    private static Map<String, Object> parseRoot(String text, Path path) {
        Object parsed;
        try {
            parsed = Json.parse(text);
        } catch (Json.ParseException e) {
            throw new IllegalArgumentException(path + ": invalid JSON: " + e.getMessage(), e);
        }
        if (!(parsed instanceof Map)) {
            throw new IllegalArgumentException(path + ": expected a JSON object at the top level");
        }
        return castMap(parsed);
    }

    private static Map<String, Object> findJsonParent(Map<String, Object> root, MavenClient client, Path path,
                                                      boolean create) {
        if (client == MavenClient.OPENCODE) {
            Map<String, Object> mcp = objectChild(root, "mcp", path, create);
            return mcp == null ? null : objectChild(mcp, "servers", path, create);
        }
        return objectChild(root, "mcpServers", path, create);
    }

    private static Map<String, Object> objectChild(Map<String, Object> parent, String key, Path path,
                                                   boolean create) {
        if (!parent.containsKey(key)) {
            if (!create) {
                return null;
            }
            Map<String, Object> child = new LinkedHashMap<String, Object>();
            parent.put(key, child);
            return child;
        }
        Object value = parent.get(key);
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException(path + ": expected a JSON object at \"" + key + "\"");
        }
        return castMap(value);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }

    // ------------------------------------------------------------------ TOML

    private static Plan planTomlSetup(MavenClient client, Path path, ClientEntry entry) throws IOException {
        boolean exists = Files.exists(path);
        String original = null;
        if (exists) {
            requireRegularFile(path);
            original = FileOps.readUtf8(path);
        }
        String separator = original != null && original.contains("\r\n") ? "\r\n" : "\n";
        String normalized = normalizeNewlines(original == null ? "" : original);
        String block = entry.codexBlock();
        String updated = appendTomlBlock(removeTomlSections(normalized).remaining, block);
        String content = separator.equals("\n") ? updated : updated.replace("\n", separator);
        if (exists && content.equals(original)) {
            return new Plan(client, path, Kind.UNCHANGED, null, null, "already up to date");
        }
        Kind kind = exists ? Kind.UPDATE : Kind.CREATE;
        return new Plan(client, path, kind, content, entry.preview(client), kind == Kind.CREATE
                ? "add mcp_servers." + SWINGPILOT + " tables" : "set mcp_servers." + SWINGPILOT + " tables");
    }

    private static Plan planTomlUninstall(MavenClient client, Path path, boolean createdBySetup)
            throws IOException {
        if (!Files.exists(path)) {
            return new Plan(client, path, Kind.ABSENT, null, null, "config file not found");
        }
        requireRegularFile(path);
        String original = FileOps.readUtf8(path);
        String separator = original.contains("\r\n") ? "\r\n" : "\n";
        TomlRemoval removal = removeTomlSections(normalizeNewlines(original));
        if (!removal.removed) {
            return new Plan(client, path, Kind.ABSENT, null, null, "no " + SWINGPILOT + " entry");
        }
        List<String> kept = new ArrayList<String>(removal.remaining);
        while (!kept.isEmpty() && kept.get(kept.size() - 1).trim().isEmpty()) {
            kept.remove(kept.size() - 1);
        }
        boolean empty = kept.isEmpty();
        if (empty && createdBySetup) {
            return new Plan(client, path, Kind.DELETE, null, null, "delete file created by setup");
        }
        String normalized = empty ? "" : joinLines(kept) + "\n";
        String content = separator.equals("\n") ? normalized : normalized.replace("\n", separator);
        return new Plan(client, path, Kind.REMOVE, content, null, "remove mcp_servers." + SWINGPILOT
                + " tables");
    }

    private static final class TomlRemoval {
        private final boolean removed;
        private final List<String> remaining;

        TomlRemoval(boolean removed, List<String> remaining) {
            this.removed = removed;
            this.remaining = remaining;
        }
    }

    private static TomlRemoval removeTomlSections(String normalized) {
        List<String> lines = splitLines(normalized);
        List<String> kept = new ArrayList<String>();
        TomlState state = new TomlState();
        boolean skipping = false;
        boolean removed = false;
        for (String line : lines) {
            boolean header = !state.inMultiline() && isTableHeader(line);
            if (header) {
                String table = tableName(line);
                skipping = isSwingPilotTable(table);
                if (skipping) {
                    removed = true;
                }
            }
            if (!skipping) {
                kept.add(line);
            }
            state.scan(line);
        }
        return new TomlRemoval(removed, kept);
    }

    private static String appendTomlBlock(List<String> remaining, String block) {
        List<String> kept = new ArrayList<String>(remaining);
        while (!kept.isEmpty() && kept.get(kept.size() - 1).trim().isEmpty()) {
            kept.remove(kept.size() - 1);
        }
        if (kept.isEmpty()) {
            return block + "\n";
        }
        return joinLines(kept) + "\n\n" + block + "\n";
    }

    private static String normalizeNewlines(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static List<String> splitLines(String normalized) {
        if (normalized.isEmpty()) {
            return new ArrayList<String>();
        }
        List<String> lines = new ArrayList<String>(Arrays.asList(normalized.split("\n", -1)));
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    private static String joinLines(List<String> lines) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                out.append('\n');
            }
            out.append(lines.get(i));
        }
        return out.toString();
    }

    private static boolean isTableHeader(String line) {
        return TABLE_HEADER.matcher(line).matches();
    }

    private static String tableName(String line) {
        Matcher matcher = TABLE_HEADER.matcher(line);
        return matcher.matches() ? matcher.group(1).trim() : "";
    }

    private static boolean isSwingPilotTable(String table) {
        String compact = table.replace("\"", "").replace("'", "").replaceAll("\\s+", "");
        return compact.equals("mcp_servers." + SWINGPILOT)
                || compact.startsWith("mcp_servers." + SWINGPILOT + ".");
    }

    /** Tracks TOML multi-line strings so table-looking text inside a string is not treated as a header. */
    private static final class TomlState {
        private boolean multilineBasic;
        private boolean multilineLiteral;

        boolean inMultiline() {
            return multilineBasic || multilineLiteral;
        }

        void scan(String line) {
            int index = 0;
            while (index < line.length()) {
                if (multilineBasic) {
                    int end = line.indexOf("\"\"\"", index);
                    if (end < 0) {
                        return;
                    }
                    multilineBasic = false;
                    index = end + 3;
                    continue;
                }
                if (multilineLiteral) {
                    int end = line.indexOf("'''", index);
                    if (end < 0) {
                        return;
                    }
                    multilineLiteral = false;
                    index = end + 3;
                    continue;
                }
                char c = line.charAt(index);
                if (c == '#') {
                    return;
                }
                if (c == '"') {
                    if (line.startsWith("\"\"\"", index)) {
                        multilineBasic = true;
                        index += 3;
                        continue;
                    }
                    index = skipBasicString(line, index + 1);
                    continue;
                }
                if (c == '\'') {
                    if (line.startsWith("'''", index)) {
                        multilineLiteral = true;
                        index += 3;
                        continue;
                    }
                    int end = line.indexOf('\'', index + 1);
                    index = end < 0 ? line.length() : end + 1;
                    continue;
                }
                index++;
            }
        }

        private static int skipBasicString(String line, int start) {
            int index = start;
            while (index < line.length()) {
                char c = line.charAt(index);
                if (c == '\\') {
                    index += 2;
                } else if (c == '"') {
                    return index + 1;
                } else {
                    index++;
                }
            }
            return line.length();
        }
    }
}
