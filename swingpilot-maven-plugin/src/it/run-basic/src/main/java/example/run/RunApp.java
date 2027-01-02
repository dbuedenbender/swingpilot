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
package example.run;

import java.io.BufferedReader;
import java.io.InputStreamReader;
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

/** Sample application for the run goal integration test. */
public final class RunApp {

    private RunApp() {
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
        StringBuilder out = new StringBuilder();
        out.append("pid=").append(pid).append('\n');
        out.append("args=").append(input).append('\n');
        out.append("classpath=").append(System.getProperty("java.class.path")).append('\n');
        out.append("java.home=").append(System.getProperty("java.home")).append('\n');
        out.append("java.version=").append(System.getProperty("java.version")).append('\n');
        out.append("registry=").append(json).append('\n');
        out.append("health=").append(fetchHealth(json)).append('\n');
        Path marker = Paths.get("target", "run-marker.txt");
        Files.createDirectories(marker.getParent());
        Files.write(marker, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String fetchHealth(String registry) throws Exception {
        String port = field(registry, "port");
        String token = field(registry, "token");
        if (port == null || token == null) {
            return "unavailable";
        }
        String lastError = "unavailable";
        for (int attempt = 0; attempt < 50; attempt++) {
            HttpURLConnection connection = null;
            try {
                URL url = new URL("http://127.0.0.1:" + port + "/health");
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(500);
                connection.setReadTimeout(2000);
                connection.setRequestProperty("X-SwingPilot-Token", token);
                if (connection.getResponseCode() == 200) {
                    StringBuilder body = new StringBuilder();
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            body.append(line);
                        }
                    }
                    return body.toString();
                }
                lastError = "HTTP " + connection.getResponseCode();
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
