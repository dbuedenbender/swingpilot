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

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.Log;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientMojoTest {

    private static void set(Object target, String name, Object value) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                field.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static SetupMojo setupMojo(Path temp, String clients, boolean yes, List<String> lines)
            throws Exception {
        SetupMojo mojo = new SetupMojo();
        set(mojo, "clients", clients);
        set(mojo, "userHome", temp.resolve("home").toFile());
        set(mojo, "installDir", temp.resolve("home/.swingpilot").toFile());
        set(mojo, "yes", yes);
        set(mojo, "javaHome", new File(System.getProperty("java.home")));
        set(mojo, "url", "http://127.0.0.1:8766");
        set(mojo, "token", "secret");
        mojo.setLog(new RecordingLog(lines));
        return mojo;
    }

    private static UninstallMojo uninstallMojo(Path temp, String clients, boolean yes, List<String> lines)
            throws Exception {
        UninstallMojo mojo = new UninstallMojo();
        set(mojo, "clients", clients);
        set(mojo, "userHome", temp.resolve("home").toFile());
        set(mojo, "installDir", temp.resolve("home/.swingpilot").toFile());
        set(mojo, "yes", yes);
        mojo.setLog(new RecordingLog(lines));
        return mojo;
    }

    private static InputStream input(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean contains(List<String> lines, String fragment) {
        for (String line : lines) {
            if (line.contains(fragment)) {
                return true;
            }
        }
        return false;
    }

    @Test
    void setupRepeatUninstallAndRepeatLogEveryStep(@TempDir Path temp) throws Exception {
        List<String> lines = new ArrayList<String>();
        setupMojo(temp, "cursor,codex", true, lines).execute();
        assertTrue(contains(lines, "Java for the MCP server: "), String.valueOf(lines));
        assertTrue(contains(lines, "Setup plan:"), String.valueOf(lines));
        assertTrue(contains(lines, "Cursor: create "), String.valueOf(lines));
        assertTrue(contains(lines, "Codex: create "), String.valueOf(lines));
        assertTrue(contains(lines, "Setup complete."), String.valueOf(lines));
        assertFalse(String.valueOf(lines).contains("secret"), "token is masked in the log");
        Path jar = temp.resolve("home/.swingpilot/swingpilot.jar");
        assertTrue(Files.isRegularFile(jar));
        assertTrue(Files.isRegularFile(temp.resolve("home/.cursor/mcp.json")));
        assertTrue(Files.isRegularFile(temp.resolve("home/.codex/config.toml")));

        List<String> repeatLines = new ArrayList<String>();
        setupMojo(temp, "cursor,codex", true, repeatLines).execute();
        assertTrue(contains(repeatLines, "already up to date"), String.valueOf(repeatLines));
        assertTrue(contains(repeatLines, "Nothing to change"), String.valueOf(repeatLines));

        List<String> uninstallLines = new ArrayList<String>();
        uninstallMojo(temp, "cursor,codex", true, uninstallLines).execute();
        assertTrue(contains(uninstallLines, "Uninstall plan:"), String.valueOf(uninstallLines));
        assertTrue(contains(uninstallLines, "Cursor: delete "), String.valueOf(uninstallLines));
        assertTrue(contains(uninstallLines, "MCP server: delete "), String.valueOf(uninstallLines));
        assertTrue(contains(uninstallLines, "Uninstall complete."), String.valueOf(uninstallLines));
        assertFalse(Files.exists(temp.resolve("home/.cursor/mcp.json")));
        assertFalse(Files.exists(temp.resolve("home/.codex/config.toml")));
        assertFalse(Files.exists(jar));

        List<String> againLines = new ArrayList<String>();
        uninstallMojo(temp, "cursor,codex", true, againLines).execute();
        assertTrue(contains(againLines, "Nothing to remove"), String.valueOf(againLines));
        assertTrue(contains(againLines, "config file not found") || contains(againLines, "not installed"),
                String.valueOf(againLines));
    }

    @Test
    void setupCancellationAndMissingConfirmationKeepFilesUntouched(@TempDir Path temp) throws Exception {
        InputStream original = System.in;
        try {
            System.setIn(input("n\n"));
            List<String> lines = new ArrayList<String>();
            setupMojo(temp, "cursor", false, lines).execute();
            assertTrue(contains(lines, "Setup cancelled; nothing was changed."), String.valueOf(lines));
            assertFalse(Files.exists(temp.resolve("home/.cursor/mcp.json")));
            assertFalse(Files.exists(temp.resolve("home/.swingpilot/swingpilot.jar")));

            System.setIn(input(""));
            MojoExecutionException eof = assertThrows(MojoExecutionException.class,
                    () -> setupMojo(temp, "cursor", false, new ArrayList<String>()).execute());
            assertTrue(eof.getMessage().contains("-Dswingpilot.yes=true"), eof.getMessage());
        } finally {
            System.setIn(original);
        }
    }

    @Test
    void setupPromptsForJavaPathWhenNoneIsFound(@TempDir Path temp) throws Exception {
        Path fakeJava = temp.resolve("jdk-17/bin/java");
        Files.createDirectories(fakeJava.getParent());
        Files.createFile(fakeJava);
        final String fakePath = fakeJava.toFile().getAbsolutePath();
        ServerJava.VersionProbe probe = new ServerJava.VersionProbe() {
            @Override
            public int majorVersion(File executable) throws IOException {
                if (executable.getAbsolutePath().equals(fakePath)) {
                    return 17;
                }
                return 8;
            }
        };
        InputStream original = System.in;
        try {
            System.setIn(input(fakeJava.getParent().getParent() + "\n"));
            List<String> lines = new ArrayList<String>();
            SetupMojo mojo = setupMojo(temp, "cursor", true, lines);
            set(mojo, "javaHome", null);
            set(mojo, "versionProbe", probe);
            mojo.execute();
            assertTrue(contains(lines, "No Java 11 or newer was found."), String.valueOf(lines));
            assertTrue(contains(lines, "Setup complete."), String.valueOf(lines));
            String written = new String(Files.readAllBytes(temp.resolve("home/.cursor/mcp.json")),
                    StandardCharsets.UTF_8);
            assertTrue(written.contains(Json.write(fakeJava.toFile().getAbsolutePath())), written);

            System.setIn(input("\n"));
            SetupMojo missing = setupMojo(temp.resolve("other"), "cursor", true, new ArrayList<String>());
            set(missing, "javaHome", null);
            set(missing, "versionProbe", probe);
            MojoExecutionException noJava = assertThrows(MojoExecutionException.class, missing::execute);
            assertTrue(noJava.getMessage().contains("-Dswingpilot.javaHome"), noJava.getMessage());
        } finally {
            System.setIn(original);
        }
    }

    @Test
    void setupRejectsInvalidClientsJavaAndConfig(@TempDir Path temp) throws Exception {
        MojoExecutionException badClient = assertThrows(MojoExecutionException.class,
                () -> setupMojo(temp, "bogus", true, new ArrayList<String>()).execute());
        assertTrue(badClient.getMessage().contains("Unknown client"), badClient.getMessage());

        SetupMojo badJava = setupMojo(temp, "cursor", true, new ArrayList<String>());
        set(badJava, "javaHome", temp.resolve("missing-jdk").toFile());
        MojoExecutionException javaError = assertThrows(MojoExecutionException.class, badJava::execute);
        assertTrue(javaError.getMessage().contains("does not exist"), javaError.getMessage());

        Path cursor = temp.resolve("home/.cursor/mcp.json");
        Files.createDirectories(cursor.getParent());
        Files.write(cursor, "{broken".getBytes(StandardCharsets.UTF_8));
        MojoExecutionException configError = assertThrows(MojoExecutionException.class,
                () -> setupMojo(temp, "cursor", true, new ArrayList<String>()).execute());
        assertTrue(configError.getMessage().contains("invalid JSON"), configError.getMessage());

        MojoExecutionException uninstallError = assertThrows(MojoExecutionException.class,
                () -> uninstallMojo(temp, "cursor", true, new ArrayList<String>()).execute());
        assertTrue(uninstallError.getMessage().contains("invalid JSON"), uninstallError.getMessage());

        MojoExecutionException uninstallClientError = assertThrows(MojoExecutionException.class,
                () -> uninstallMojo(temp, "bogus", true, new ArrayList<String>()).execute());
        assertTrue(uninstallClientError.getMessage().contains("Unknown client"),
                uninstallClientError.getMessage());
    }

    @Test
    void uninstallCancellationAndStateCleanupWork(@TempDir Path temp) throws Exception {
        List<String> lines = new ArrayList<String>();
        setupMojo(temp, "cursor", true, lines).execute();
        Path cursor = temp.resolve("home/.cursor/mcp.json");
        assertTrue(Files.isRegularFile(cursor));

        InputStream original = System.in;
        try {
            System.setIn(input("n\n"));
            List<String> cancelLines = new ArrayList<String>();
            uninstallMojo(temp, "cursor", false, cancelLines).execute();
            assertTrue(contains(cancelLines, "Uninstall cancelled; nothing was changed."),
                    String.valueOf(cancelLines));
            assertTrue(Files.isRegularFile(cursor));
            assertTrue(Files.isRegularFile(temp.resolve("home/.swingpilot/swingpilot.jar")));
        } finally {
            System.setIn(original);
        }

        List<String> partialLines = new ArrayList<String>();
        uninstallMojo(temp, "cursor,codex", true, partialLines).execute();
        assertTrue(contains(partialLines, "Cursor: delete "), String.valueOf(partialLines));
        assertTrue(contains(partialLines, "Codex: ") && contains(partialLines, "config file not found"),
                String.valueOf(partialLines));

        List<String> cleanupLines = new ArrayList<String>();
        setupMojo(temp, "cursor", true, cleanupLines).execute();
        assertTrue(Files.isRegularFile(cursor));
        Files.delete(cursor);
        List<String> stateLines = new ArrayList<String>();
        uninstallMojo(temp, "cursor", true, stateLines).execute();
        assertTrue(contains(stateLines, "Setup state: remove records for files created by setup"),
                String.valueOf(stateLines));
        assertFalse(Files.exists(temp.resolve("home/.swingpilot/swingpilot-setup.json")));
    }

    private static final class RecordingLog implements Log {

        private final List<String> lines;

        RecordingLog(List<String> lines) {
            this.lines = lines;
        }

        @Override
        public boolean isDebugEnabled() {
            return false;
        }

        @Override
        public void debug(CharSequence content) {
            // ignored
        }

        @Override
        public void debug(CharSequence content, Throwable error) {
            // ignored
        }

        @Override
        public void debug(Throwable error) {
            // ignored
        }

        @Override
        public boolean isInfoEnabled() {
            return true;
        }

        @Override
        public void info(CharSequence content) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void info(CharSequence content, Throwable error) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void info(Throwable error) {
            lines.add(String.valueOf(error));
        }

        @Override
        public boolean isWarnEnabled() {
            return true;
        }

        @Override
        public void warn(CharSequence content) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void warn(CharSequence content, Throwable error) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void warn(Throwable error) {
            lines.add(String.valueOf(error));
        }

        @Override
        public boolean isErrorEnabled() {
            return true;
        }

        @Override
        public void error(CharSequence content) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void error(CharSequence content, Throwable error) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void error(Throwable error) {
            lines.add(String.valueOf(error));
        }
    }
}
