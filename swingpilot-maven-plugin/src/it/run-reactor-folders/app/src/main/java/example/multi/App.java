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
package example.multi;

import example.multi.lib.Greeting;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sample application for the reactor class folders integration test. The application starts from its own module,
 * changes the compiled class of the sibling module in its class folder and applies it through hot reload.
 */
public final class App {

    private App() {
    }

    public static void main(String[] args) throws Exception {
        String name = ManagementFactory.getRuntimeMXBean().getName();
        int at = name.indexOf('@');
        String pid = at > 0 ? name.substring(0, at) : name;
        String folders = System.getProperty("swingpilot.hotreloadFolders", "");
        Path registry = registryFile(pid);
        String json = waitForFile(registry);
        String before = Greeting.text();
        waitForHealth(json);
        Path libFolder = findLibFolder(folders);
        compileChangedGreeting(libFolder);
        String reload = post(json, "/exec?op=hotReload&classes=example.multi.lib.Greeting");
        String after = Greeting.text();
        StringBuilder out = new StringBuilder();
        out.append("pid=").append(pid).append('\n');
        out.append("before=").append(before).append('\n');
        out.append("after=").append(after).append('\n');
        out.append("hotreloadFolders=").append(folders).append('\n');
        out.append("reload=").append(reload).append('\n');
        Path marker = Paths.get("target", "run-marker.txt");
        Files.createDirectories(marker.getParent());
        Files.write(marker, out.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String waitForFile(Path file) throws Exception {
        long deadline = System.currentTimeMillis() + 15000L;
        while (System.currentTimeMillis() < deadline) {
            if (Files.isRegularFile(file)) {
                return new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
            }
            Thread.sleep(100L);
        }
        return "";
    }

    private static Path findLibFolder(String folders) {
        for (String part : folders.split("[,]")) {
            String value = part.trim();
            if (value.isEmpty()) {
                continue;
            }
            String normalized = value.replace('\\', '/');
            if (normalized.endsWith("/lib/target/classes") || normalized.endsWith("/lib/classes")) {
                return Paths.get(value);
            }
        }
        throw new IllegalStateException("sibling lib class folder is not in hotreloadFolders: " + folders);
    }

    private static void compileChangedGreeting(Path libFolder) throws Exception {
        String source = "package example.multi.lib;\n"
                + "public final class Greeting {\n"
                + "    private Greeting() {\n"
                + "    }\n"
                + "    public static String text() {\n"
                + "        return \"hello from reloaded lib\";\n"
                + "    }\n"
                + "}\n";
        Path work = Files.createTempDirectory("swingpilot-reactor-hotreload");
        Path sourceFile = work.resolve("src/example/multi/lib/Greeting.java");
        Files.createDirectories(sourceFile.getParent());
        Files.write(sourceFile, source.getBytes(StandardCharsets.UTF_8));
        Path out = work.resolve("classes");
        Files.createDirectories(out);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("hot reload sample needs a JDK with javac");
        }
        ByteArrayOutputStream errors = new ByteArrayOutputStream();
        int code = compiler.run(null, null, errors, "-source", "8", "-target", "8", "-d", out.toString(),
                sourceFile.toString());
        if (code != 0) {
            throw new IllegalStateException("could not compile changed Greeting: "
                    + new String(errors.toByteArray(), StandardCharsets.UTF_8));
        }
        Path target = libFolder.resolve("example/multi/lib/Greeting.class");
        Files.createDirectories(target.getParent());
        Files.write(target, Files.readAllBytes(out.resolve("example/multi/lib/Greeting.class")));
    }

    private static void waitForHealth(String registry) throws Exception {
        String port = field(registry, "port");
        String token = field(registry, "token");
        if (port == null || token == null) {
            throw new IllegalStateException("no application registry: " + registry);
        }
        for (int attempt = 0; attempt < 100; attempt++) {
            HttpURLConnection connection = null;
            try {
                URL url = new URL("http://127.0.0.1:" + port + "/health");
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(500);
                connection.setReadTimeout(2000);
                connection.setRequestProperty("X-SwingPilot-Token", token);
                if (connection.getResponseCode() == 200) {
                    return;
                }
            } catch (Exception ignored) {
                // endpoint is still starting
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
            Thread.sleep(100L);
        }
        throw new IllegalStateException("endpoint did not become ready");
    }

    private static String post(String registry, String path) throws Exception {
        String port = field(registry, "port");
        String token = field(registry, "token");
        HttpURLConnection connection = null;
        try {
            URL url = new URL("http://127.0.0.1:" + port + path);
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(1000);
            connection.setReadTimeout(5000);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("X-SwingPilot-Token", token);
            connection.setDoOutput(true);
            OutputStream out = connection.getOutputStream();
            out.close();
            int code = connection.getResponseCode();
            StringBuilder body = new StringBuilder();
            java.io.InputStream in = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            if (in != null) {
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                try {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        body.append(line);
                    }
                } finally {
                    reader.close();
                }
            }
            return "status=" + code + " " + body.toString();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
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
