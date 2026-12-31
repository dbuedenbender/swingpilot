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
package io.github.dbuedenbender.swingpilot.mcp;

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs the POSIX scripts with a temporary HOME and fake claude, java, curl and uname commands first in PATH: no
 * network, and never the configuration of the person running the build.
 */
class InstallScriptsTest {

    private static final String JAR_TEXT = "not a real jar";

    @TempDir
    Path temp;
    private Path home;
    private Path bin;
    private Path scripts;
    private Path jar;

    @BeforeEach
    void prepare() throws Exception {
        assumeTrue(runs("sh", "-c", "exit 0"), "no POSIX shell on PATH");
        home = Files.createDirectories(temp.resolve("home dir"));
        bin = Files.createDirectories(temp.resolve("bin"));
        scripts = Files.createDirectories(temp.resolve("my scripts"));
        try (Stream<Path> files = Files.list(Path.of("..", "scripts"))) {
            for (Path file : files.collect(Collectors.toList())) {
                Files.copy(file, scripts.resolve(file.getFileName().toString()), StandardCopyOption.COPY_ATTRIBUTES);
            }
        }
        jar = Files.writeString(temp.resolve("local pilot.jar"), JAR_TEXT);
        fake("java", "echo 'Picked up JAVA_TOOL_OPTIONS: -Dx=1' >&2; echo 'openjdk version \"11.0.2\" 2019-01-15' >&2");
        fake("claude", "for a in \"$@\"; do printf '%s\\n' \"$a\"; done >> \"$HOME/claude.log\"\n"
                + "echo == >> \"$HOME/claude.log\"");
        fake("uname", "echo Linux");
        // Serves the jar text for every URL and logs what was asked for.
        fake("curl", "echo \"$2\" >> \"$HOME/curl.log\"\nprintf '%s' '" + JAR_TEXT + "' > \"$4\"");
        fake("wget", "exit 1");
    }

    @Test
    void claudeCodeEntryKeepsSpacesAndCanBeRepeated() throws Exception {
        for (int i = 0; i < 2; i++) {
            Result r = run("install-claude-code.sh", "--jar", jar.toString(), "--url", "http://127.0.0.1:9000",
                    "--token", "s3cret value");
            assertEquals(0, r.exit, r.output);
            assertFalse(r.output.contains("s3cret"), r.output);
        }
        String log = Files.readString(home.resolve("claude.log"));
        List<String> calls = Arrays.asList(log.split("==\n"));
        assertEquals(4, calls.size(), log);
        assertEquals("mcp\nremove\n--scope\nuser\nswingpilot\n", calls.get(0));
        assertEquals(calls.get(1), calls.get(3));
        List<String> add = Arrays.asList(calls.get(1).split("\n"));
        assertEquals(13, add.size(), log);
        assertEquals(Arrays.asList("mcp", "add", "--scope", "user", "swingpilot",
                "-e", "SWINGPILOT_URL=http://127.0.0.1:9000", "-e", "SWINGPILOT_TOKEN=s3cret value", "--"),
                add.subList(0, 10));
        assertTrue(add.get(10).startsWith("/") && add.get(10).endsWith("/bin/java"), log);
        assertEquals("-jar", add.get(11));
        assertTrue(add.get(12).startsWith("/") && add.get(12).endsWith("/local pilot.jar"), log);
    }

    @Test
    void oldOrMissingJavaIsRejectedBeforeAnythingChanges() throws Exception {
        fake("java8", "echo 'java version \"1.8.0_402\"' >&2");
        for (String script : new String[] {"install-claude-code.sh", "install-claude-desktop.sh"}) {
            Result old = run(script, "--jar", jar.toString(), "--java", bin.resolve("java8").toString());
            assertEquals(1, old.exit, old.output);
            assertTrue(old.output.contains("is Java 8") && old.output.contains("Java 11 or newer"), old.output);
            Result missing = run(script, "--jar", jar.toString(), "--java", "no-such-java");
            assertEquals(1, missing.exit, missing.output);
            assertTrue(missing.output.contains("cannot run 'no-such-java'"), missing.output);
        }
        assertFalse(Files.exists(home.resolve("claude.log")));
        assertFalse(Files.exists(config()));
    }

    @Test
    void downloadIsVerifiedAndCached() throws Exception {
        Result bad = run("install-claude-code.sh", "--version", "9.9.9", "--sha256", "0".repeat(64));
        assertEquals(1, bad.exit, bad.output);
        assertTrue(bad.output.contains("checksum mismatch"), bad.output);
        assertFalse(Files.exists(home.resolve("claude.log")));
        Path cache = home.resolve(".cache").resolve("swingpilot");
        assertEquals(List.of(), names(cache));

        for (int i = 0; i < 2; i++) {
            Result good = run("install-claude-code.sh", "--version", "9.9.9", "--sha256", sha256(JAR_TEXT));
            assertEquals(0, good.exit, good.output);
        }
        assertEquals(List.of("swingpilot-9.9.9.jar"), names(cache));
        assertEquals(2, Files.readAllLines(home.resolve("curl.log")).size(), "the second install must use the cache");

        // A cached file that is not the expected one must not be registered either.
        Files.writeString(cache.resolve("swingpilot-9.9.9.jar"), "tampered");
        Result tampered = run("install-claude-code.sh", "--version", "9.9.9", "--sha256", sha256(JAR_TEXT));
        assertEquals(1, tampered.exit, tampered.output);
        assertTrue(tampered.output.contains("checksum mismatch"), tampered.output);
    }

    @Test
    void wrongUsageIsRejectedWithoutRepeatingAMisplacedToken() throws Exception {
        Result unknown = run("install-claude-code.sh", "s3cret");
        assertEquals(2, unknown.exit, unknown.output);
        assertFalse(unknown.output.contains("s3cret"), unknown.output);
        assertEquals(2, run("install-claude-code.sh", "--token").exit);
        assertEquals(2, run("install-claude-code.sh", "--config-path", "x").exit);
        Result ignoredHash = run("install-claude-code.sh", "--jar", jar.toString(), "--sha256", "0".repeat(64));
        assertEquals(2, ignoredHash.exit, ignoredHash.output);
    }

    @Test
    void desktopConfigIsMergedWithPython() throws Exception {
        assumeTrue(hasPython(), "no python3");
        desktopConfigIsMerged();
    }

    @Test
    void desktopConfigIsMergedWithNode() throws Exception {
        assumeTrue(hasNode(), "no node");
        fake("python3", "exit 1");
        desktopConfigIsMerged();
    }

    private void desktopConfigIsMerged() throws Exception {
        Result created = run("install-claude-desktop.sh", "--jar", jar.toString());
        assertEquals(0, created.exit, created.output);
        assertEquals("http://127.0.0.1:8766", object(server(config()).get("env")).get("SWINGPILOT_URL"));
        assertEquals(List.of("claude_desktop_config.json"), names(config().getParent()));

        // Windows PowerShell and some editors write a byte order mark.
        String original = "\uFEFF{\"theme\": \"d\u00fcster\", \"mcpServers\": {\"other\": {\"command\": \"x\"},"
                + " \"swingpilot\": {\"command\": \"old\"}}}";
        Files.writeString(config(), original);
        for (int i = 0; i < 2; i++) {
            Result r = run("install-claude-desktop.sh", "--jar", jar.toString(), "--token", "s3cret \\ value");
            assertEquals(0, r.exit, r.output);
            assertFalse(r.output.contains("s3cret"), r.output);
        }
        Map<?, ?> merged = object(Json.parse(Files.readString(config())));
        assertEquals("d\u00fcster", merged.get("theme"));
        assertEquals("x", object(object(merged.get("mcpServers")).get("other")).get("command"));
        Map<?, ?> entry = server(config());
        assertEquals("s3cret \\ value", object(entry.get("env")).get("SWINGPILOT_TOKEN"));
        assertTrue(entry.get("command").toString().endsWith("/bin/java"), entry.toString());
        List<?> args = (List<?>) entry.get("args");
        assertEquals("-jar", args.get(0));
        assertTrue(args.get(1).toString().endsWith("/local pilot.jar"), entry.toString());
        // The second, identical run must not replace the backup of the original.
        assertEquals(original, Files.readString(backup()));

        for (String invalid : new String[] {"{\"mcpServers\": {", "[]", "{\"mcpServers\": []}", ""}) {
            Files.writeString(config(), invalid);
            Result r = run("install-claude-desktop.sh", "--jar", jar.toString());
            assertEquals(1, r.exit, invalid + ": " + r.output);
            assertTrue(r.output.contains("left unchanged"), r.output);
            assertEquals(invalid, Files.readString(config()));
            assertEquals(original, Files.readString(backup()));
        }
    }

    @Test
    void withoutAJsonToolTheConfigIsNotTouched() throws Exception {
        fake("python3", "exit 1");
        fake("node", "exit 1");
        Files.createDirectories(config().getParent());
        Files.writeString(config(), "{}");
        Result r = run("install-claude-desktop.sh", "--jar", jar.toString(), "--token", "s3cret");
        assertEquals(1, r.exit, r.output);
        assertEquals("{}", Files.readString(config()));
        assertFalse(Files.exists(backup()));
        assertFalse(r.output.contains("s3cret"), r.output);
        Map<?, ?> snippet = object(Json.parse(r.output.substring(r.output.indexOf('{'))));
        List<?> args = (List<?>) object(object(snippet.get("mcpServers")).get("swingpilot")).get("args");
        assertTrue(args.get(1).toString().endsWith("/local pilot.jar"), r.output);
    }

    @Test
    void desktopPathDependsOnTheSystemAndCanBeSet() throws Exception {
        assumeTrue(hasPython() || hasNode(), "no python3 or node");
        fake("xcode-select", "exit 0");
        fake("uname", "echo Darwin");
        Result mac = run("install-claude-desktop.sh", "--jar", jar.toString());
        assertEquals(0, mac.exit, mac.output);
        assertTrue(Files.exists(home.resolve("Library/Application Support/Claude/claude_desktop_config.json")));

        fake("uname", "echo FreeBSD");
        Result unknown = run("install-claude-desktop.sh", "--jar", jar.toString());
        assertEquals(1, unknown.exit, unknown.output);
        assertTrue(unknown.output.contains("--config-path"), unknown.output);
        Path other = temp.resolve("other dir").resolve("config.json");
        Result set = run("install-claude-desktop.sh", "--jar", jar.toString(), "--config-path", other.toString());
        assertEquals(0, set.exit, set.output);
        assertTrue(server(other).containsKey("command"));
    }

    @Test
    void pinReleaseUpdatesEveryPinAndKeepsTheLauncherExecutable() throws Exception {
        String sha = "ab".repeat(32);
        boolean executable = Files.isExecutable(scripts.resolve("swingpilot-mcp.sh"));
        Result r = run("pin-release.sh", "9.8.7", sha);
        assertEquals(0, r.exit, r.output);
        for (String name : new String[] {"swingpilot-mcp.sh", "swingpilot-mcp.cmd", "swingpilot-jar.ps1"}) {
            String text = Files.readString(scripts.resolve(name));
            assertTrue(text.contains("9.8.7") && text.contains(sha), name);
        }
        assertEquals(executable, Files.isExecutable(scripts.resolve("swingpilot-mcp.sh")));
        assertFalse(names(scripts).stream().anyMatch(name -> name.endsWith(".tmp")));
    }

    private Path config() {
        return home.resolve(".config/Claude/claude_desktop_config.json");
    }

    private Path backup() {
        return home.resolve(".config/Claude/claude_desktop_config.json.bak");
    }

    private static Map<?, ?> object(Object value) {
        return (Map<?, ?>) value;
    }

    private static Map<?, ?> server(Path config) throws IOException {
        Map<?, ?> root = object(Json.parse(Files.readString(config)));
        return object(object(root.get("mcpServers")).get("swingpilot"));
    }

    private static List<String> names(Path directory) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(file -> file.getFileName().toString()).sorted().collect(Collectors.toList());
        }
    }

    private void fake(String name, String body) throws IOException {
        Path file = Files.writeString(bin.resolve(name), "#!/bin/sh\n" + body + "\n");
        assertTrue(file.toFile().setExecutable(true));
    }

    private static String sha256(String text) throws Exception {
        StringBuilder hex = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    private static boolean hasPython() throws Exception {
        return runs("sh", "-c", "python3 -I -c 'import json'");
    }

    private static boolean hasNode() throws Exception {
        return runs("sh", "-c", "node -e 0");
    }

    private static boolean runs(String... command) throws InterruptedException {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            return process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0;
        } catch (IOException e) {
            return false;
        }
    }

    private Result run(String script, String... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("sh", scripts.resolve(script).toString()));
        command.addAll(Arrays.asList(args));
        Path output = Files.createTempFile(temp, "output", ".txt");
        ProcessBuilder builder = new ProcessBuilder(command).directory(temp.toFile()).redirectErrorStream(true)
                .redirectOutput(output.toFile());
        Map<String, String> env = builder.environment();
        env.keySet().removeIf(name -> name.startsWith("SWINGPILOT_") || name.startsWith("XDG_"));
        env.put("HOME", home.toString());
        // Windows spells it Path; adding a second PATH would leave the winner to chance.
        String path = env.keySet().stream().filter("PATH"::equalsIgnoreCase).findFirst().orElse("PATH");
        env.put(path, bin + File.pathSeparator + env.get(path));
        Process process = builder.start();
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), script + " did not finish");
        return new Result(process.exitValue(), Files.readString(output));
    }

    private static final class Result {
        private final int exit;
        private final String output;

        private Result(int exit, String output) {
            this.exit = exit;
            this.output = output;
        }
    }
}
