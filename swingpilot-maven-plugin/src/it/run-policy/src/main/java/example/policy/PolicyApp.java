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
package example.policy;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Sample application for the policy parameters of the run goal integration test. */
public final class PolicyApp {

    private PolicyApp() {
    }

    public static void main(String[] args) throws Exception {
        String name = ManagementFactory.getRuntimeMXBean().getName();
        int at = name.indexOf('@');
        String pid = at > 0 ? name.substring(0, at) : name;
        List<String> input = ManagementFactory.getRuntimeMXBean().getInputArguments();
        Path registry = registryFile(pid);
        String json = "";
        long deadline = System.currentTimeMillis() + 15000L;
        while (System.currentTimeMillis() < deadline) {
            if (Files.isRegularFile(registry)) {
                json = new String(Files.readAllBytes(registry), StandardCharsets.UTF_8).trim();
                break;
            }
            Thread.sleep(100L);
        }
        String health = "unavailable";
        String post = "unavailable";
        String port = field(json, "port");
        String token = field(json, "token");
        if (port != null && token != null) {
            health = request(port, token, "GET", "/health", null);
            post = request(port, token, "POST", "/click?selector=printButton&waitMs=0", "");
        }
        StringBuilder out = new StringBuilder();
        out.append("args=").append(input).append('\n');
        out.append("health=").append(health).append('\n');
        out.append("post=").append(post).append('\n');
        Path marker = Paths.get("target", "run-marker.txt");
        Files.createDirectories(marker.getParent());
        Files.write(marker, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String request(String port, String token, String method, String path, String body)
            throws Exception {
        String lastError = "unavailable";
        for (int attempt = 0; attempt < 50; attempt++) {
            HttpURLConnection connection = null;
            try {
                URL url = new URL("http://127.0.0.1:" + port + path);
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(500);
                connection.setReadTimeout(2000);
                connection.setRequestMethod(method);
                connection.setRequestProperty("X-SwingPilot-Token", token);
                if (body != null) {
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                    try (OutputStream stream = connection.getOutputStream()) {
                        stream.write(body.getBytes(StandardCharsets.UTF_8));
                    }
                }
                int code = connection.getResponseCode();
                if (code > 0) {
                    StringBuilder out = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                            code >= 400 ? connection.getErrorStream() : connection.getInputStream(),
                            StandardCharsets.UTF_8))) {
                        String line;
                        while (reader != null && (line = reader.readLine()) != null) {
                            out.append(line);
                        }
                    }
                    return "status=" + code + " " + out;
                }
                lastError = "HTTP " + code;
            } catch (Exception e) {
                lastError = e.getClass().getSimpleName();
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            Thread.sleep(100L);
        }
        return lastError;
    }

    private static String field(String json, String name) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(name) + "\"\\s*:\\s*\"?([^,}\"]+)")
                .matcher(json);
        return matcher.find() ? matcher.group(1).trim() : null;
    }

    private static Path registryFile(String pid) {
        String dir = System.getProperty("swingpilot.tokenDir", System.getenv("SWINGPILOT_TOKEN_DIR"));
        if (dir == null || dir.trim().isEmpty()) {
            String localAppData = System.getenv("LOCALAPPDATA");
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.startsWith("windows") && localAppData != null && !localAppData.trim().isEmpty()) {
                dir = Paths.get(localAppData, "SwingPilot", "ports").toString();
            } else {
                dir = Paths.get(System.getProperty("user.home"), ".swingpilot", "ports").toString();
            }
        }
        return Paths.get(dir, pid + ".json");
    }
}
