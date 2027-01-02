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

import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;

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
        Path marker = Paths.get("target", "run-marker.txt");
        Files.createDirectories(marker.getParent());
        Files.write(marker, out.toString().getBytes(StandardCharsets.UTF_8));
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
