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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The MCP server entry written into every supported client, in the client's own format. */
final class ClientEntry {

    static final String SERVER_NAME = "swingpilot";
    private static final String URL_ENV = "SWINGPILOT_URL";
    private static final String TOKEN_ENV = "SWINGPILOT_TOKEN";

    private final String command;
    private final String jar;
    private final Map<String, String> env;

    ClientEntry(String javaExecutable, Path jar, String url, String token) {
        this.command = javaExecutable;
        this.jar = jar.toAbsolutePath().normalize().toString();
        Map<String, String> values = new LinkedHashMap<String, String>();
        if (url != null && !url.trim().isEmpty()) {
            values.put(URL_ENV, url.trim());
        }
        if (token != null && !token.trim().isEmpty()) {
            values.put(TOKEN_ENV, token.trim());
        }
        this.env = values;
    }

    String command() {
        return command;
    }

    String jar() {
        return jar;
    }

    Map<String, Object> mcpServersEntry(boolean includeType) {
        return mcpServersEntry(includeType, env);
    }

    private Map<String, Object> mcpServersEntry(boolean includeType, Map<String, String> values) {
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        if (includeType) {
            entry.put("type", "stdio");
        }
        entry.put("command", command);
        List<Object> args = new ArrayList<Object>();
        args.add("-jar");
        args.add(jar);
        entry.put("args", args);
        Map<String, Object> envObject = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, String> item : values.entrySet()) {
            envObject.put(item.getKey(), item.getValue());
        }
        entry.put("env", envObject);
        return entry;
    }

    Map<String, Object> openCodeEntry() {
        return openCodeEntry(env);
    }

    private Map<String, Object> openCodeEntry(Map<String, String> values) {
        Map<String, Object> entry = new LinkedHashMap<String, Object>();
        entry.put("type", "local");
        List<Object> commandLine = new ArrayList<Object>();
        commandLine.add(command);
        commandLine.add("-jar");
        commandLine.add(jar);
        entry.put("command", commandLine);
        Map<String, Object> environment = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, String> item : values.entrySet()) {
            environment.put(item.getKey(), item.getValue());
        }
        entry.put("environment", environment);
        return entry;
    }

    /** The Codex TOML tables, without a trailing newline. */
    String codexBlock() {
        return codexBlock(env);
    }

    private String codexBlock(Map<String, String> values) {
        StringBuilder out = new StringBuilder();
        out.append("[mcp_servers.").append(SERVER_NAME).append("]\n");
        out.append("command = ").append(tomlString(command)).append('\n');
        out.append("args = [");
        List<String> args = Arrays.asList("-jar", jar);
        for (int i = 0; i < args.size(); i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(tomlString(args.get(i)));
        }
        out.append("]\n");
        if (!values.isEmpty()) {
            out.append("\n[mcp_servers.").append(SERVER_NAME).append(".env]\n");
            for (Map.Entry<String, String> item : values.entrySet()) {
                out.append(item.getKey()).append(" = ").append(tomlString(item.getValue())).append('\n');
            }
        }
        int end = out.length();
        while (end > 0 && out.charAt(end - 1) == '\n') {
            end--;
        }
        out.setLength(end);
        return out.toString();
    }

    /** A compact preview of the entry with the token value masked. */
    String preview(MavenClient client) {
        Map<String, String> masked = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> item : env.entrySet()) {
            masked.put(item.getKey(), TOKEN_ENV.equals(item.getKey()) ? "***" : item.getValue());
        }
        if (client == MavenClient.CODEX) {
            return codexBlock(masked).replace("\n", " ");
        }
        if (client == MavenClient.OPENCODE) {
            return Json.write(openCodeEntry(masked));
        }
        return Json.write(mcpServersEntry(client == MavenClient.CLAUDE_CODE, masked));
    }

    private static String tomlString(String value) {
        StringBuilder out = new StringBuilder();
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\b': out.append("\\b"); break;
                case '\t': out.append("\\t"); break;
                case '\n': out.append("\\n"); break;
                case '\f': out.append("\\f"); break;
                case '\r': out.append("\\r"); break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        out.append('"');
        return out.toString();
    }
}
