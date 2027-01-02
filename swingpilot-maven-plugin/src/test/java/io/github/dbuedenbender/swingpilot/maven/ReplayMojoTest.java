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

import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Dependency;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SuppressWarnings("deprecation")
class ReplayMojoTest {

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static MavenProject project(String artifactId, String packaging, Path basedir) {
        MavenProject project = new MavenProject();
        project.setGroupId("test");
        project.setArtifactId(artifactId);
        project.setVersion("1.0");
        project.setPackaging(packaging);
        project.setFile(basedir.resolve("pom.xml").toFile());
        Build build = new Build();
        build.setDirectory(basedir.resolve("target").toString());
        build.setOutputDirectory(basedir.resolve("target/classes").toString());
        build.setFinalName(artifactId + "-1.0");
        project.setBuild(build);
        return project;
    }

    private static MavenSession session(MavenProject... projects) {
        MavenSession session = new MavenSession(null,
                (org.eclipse.aether.RepositorySystemSession) null,
                new org.apache.maven.execution.DefaultMavenExecutionRequest(),
                new org.apache.maven.execution.DefaultMavenExecutionResult());
        session.setProjects(Arrays.asList(projects));
        return session;
    }

    private static Path appClasses() throws Exception {
        return Paths.get(ReplayMojoTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    private static ReplayMojo mojo(Path temp, MavenProject project, MavenSession session, List<String> lines)
            throws Exception {
        ReplayMojo mojo = new ReplayMojo();
        set(mojo, "project", project);
        set(mojo, "session", session);
        set(mojo, "mainClass", HealthApp.class.getName());
        set(mojo, "readonly", "false");
        set(mojo, "javaHome", new File(System.getProperty("java.home")));
        set(mojo, "mcpJavaHome", new File(System.getProperty("java.home")));
        set(mojo, "startupTimeout", 10);
        set(mojo, "planTimeout", 30);
        set(mojo, "delayMs", 0L);
        set(mojo, "retries", 0);
        set(mojo, "continueOnError", false);
        set(mojo, "reportsDirectory", temp.resolve("target/swingpilot-reports").toFile());
        set(mojo, "screenshotsDirectory", temp.resolve("target/swingpilot-failures").toFile());
        mojo.setLog(new RecordingLog(lines));
        return mojo;
    }

    private static Path plan(Path temp, String name, String content) throws Exception {
        Path plans = temp.resolve("plans");
        Files.createDirectories(plans);
        Path file = plans.resolve(name);
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static void setTokenDir(String value) {
        System.setProperty("swingpilot.tokenDir", value);
    }

    private static void restoreTokenDirValue(String previous) {
        if (previous == null) {
            System.clearProperty("swingpilot.tokenDir");
        } else {
            System.setProperty("swingpilot.tokenDir", previous);
        }
    }

    private static long appMarkerPid(Path temp) throws Exception {
        String text = new String(Files.readAllBytes(temp.resolve("replay-app.txt")), StandardCharsets.UTF_8);
        for (String line : text.split("\\r?\\n")) {
            if (line.startsWith("pid=")) {
                return Long.parseLong(line.substring(4).trim());
            }
        }
        throw new AssertionError("no pid in marker: " + text);
    }

    private static boolean markerHasWindow(Path temp) throws Exception {
        String text = new String(Files.readAllBytes(temp.resolve("replay-app.txt")), StandardCharsets.UTF_8);
        return text.contains("window=true");
    }

    private static boolean processAlive(long pid) {
        try {
            Class<?> processHandle = Class.forName("java.lang.ProcessHandle");
            Object optional = processHandle.getMethod("of", long.class).invoke(null, Long.valueOf(pid));
            if (!Boolean.TRUE.equals(optional.getClass().getMethod("isPresent").invoke(optional))) {
                return false;
            }
            Object handle = optional.getClass().getMethod("get").invoke(optional);
            return Boolean.TRUE.equals(processHandle.getMethod("isAlive").invoke(handle));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** Windows may keep a killed application's agent jar locked for a moment while the JVM exits. */
    private static void deleteWhenUnlocked(Path file) throws InterruptedException {
        for (int attempt = 0; attempt < 100 && Files.exists(file); attempt++) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                Thread.sleep(50L);
            }
        }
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
    void replaysPlansWritesReportsAndStopsTheApplication(@TempDir Path temp) throws Exception {
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        setTokenDir(temp.resolve("tokens").toString());
        try {
            Path plansDir = temp.resolve("plans");
            plan(temp, "health.json", "{\"steps\":[{\"tool\":\"swing_health\",\"args\":{}}]}");
            plan(temp, "empty.json", "{\"steps\":[]}");
            MavenProject project = project("app", "jar", temp);
            project.getBuild().setOutputDirectory(appClasses().toString());
            List<String> lines = new ArrayList<String>();
            ReplayMojo mojo = mojo(temp, project, session(project), lines);
            set(mojo, "plans", Arrays.asList(plansDir.toString()));
            mojo.execute();

            assertTrue(Files.isRegularFile(temp.resolve("target/swingpilot-reports/health.xml")));
            assertTrue(Files.isRegularFile(temp.resolve("target/swingpilot-reports/empty.xml")));
            String report = new String(Files.readAllBytes(temp.resolve("target/swingpilot-reports/health.xml")),
                    StandardCharsets.UTF_8);
            assertTrue(report.contains("tests=\"1\"") && report.contains("failures=\"0\""), report);
            assertTrue(contains(lines, "Endpoint ready on http://127.0.0.1:"), String.valueOf(lines));
            assertTrue(contains(lines, "Java for the replay CLI: "), String.valueOf(lines));
            assertTrue(contains(lines, "Replay passed for health.json"), String.valueOf(lines));
            assertTrue(contains(lines, "Replay passed for empty.json"), String.valueOf(lines));
            long pid = appMarkerPid(temp);
            assertFalse(processAlive(pid), "application " + pid + " is still running");
        } finally {
            restoreTokenDirValue(previousTokenDir);
        }
    }

    @Test
    void failedPlanBreaksTheBuildWritesReportAndScreenshotAndStopsTheApplication(@TempDir Path temp)
            throws Exception {
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        setTokenDir(temp.resolve("tokens").toString());
        try {
            Path plan = plan(temp, "failure.json",
                    "{\"steps\":[{\"tool\":\"swing_click\",\"args\":{\"selector\":\"okButton\",\"waitMs\":3000}},"
                            + "{\"tool\":\"swing_unknown\",\"args\":{}}]}");
            MavenProject project = project("app", "jar", temp);
            project.getBuild().setOutputDirectory(appClasses().toString());
            List<String> lines = new ArrayList<String>();
            ReplayMojo mojo = mojo(temp, project, session(project), lines);
            set(mojo, "plans", Arrays.asList(plan.toString()));
            MojoExecutionException error = assertThrows(MojoExecutionException.class, mojo::execute);
            assertTrue(error.getMessage().contains("failure.json"), error.getMessage());
            assertTrue(error.getMessage().contains("exit code 1"), error.getMessage());
            Path report = temp.resolve("target/swingpilot-reports/failure.xml");
            assertTrue(Files.isRegularFile(report));
            String xml = new String(Files.readAllBytes(report), StandardCharsets.UTF_8);
            assertTrue(xml.contains("<failure "), xml);
            assertTrue(xml.contains("swing_unknown"), xml);
            if (markerHasWindow(temp)) {
                Path screenshot = temp.resolve("target/swingpilot-failures/failure/failure-step-2.png");
                assertTrue(Files.isRegularFile(screenshot), "missing failure screenshot " + screenshot);
                assertTrue(Files.size(screenshot) > 100);
            }
            long pid = appMarkerPid(temp);
            assertFalse(processAlive(pid), "application " + pid + " is still running");
        } finally {
            restoreTokenDirValue(previousTokenDir);
        }
    }

    @Test
    void variablesComeFromEnvironmentAndFileWithoutBeingPrinted(@TempDir Path temp) throws Exception {
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        setTokenDir(temp.resolve("tokens").toString());
        try {
            String envSecret = "environment-unique-value-64";
            String fileSecret = "file-s3cr3t-value-64";
            Path secretFile = temp.resolve("secret.txt");
            Files.write(secretFile, (fileSecret + "\n").getBytes(StandardCharsets.UTF_8));
            Path plan = plan(temp, "variables.json", "{\"steps\":[{\"tool\":\"swing_health\",\"args\":{"
                    + "\"note\":\"${user} ${pw}\",\"sensitive\":true}}]}");
            MavenProject project = project("app", "jar", temp);
            project.getBuild().setOutputDirectory(appClasses().toString());
            Map<String, String> environment = new HashMap<String, String>();
            environment.put("APP_TEST_VALUE", envSecret);
            Map<String, String> env = new HashMap<String, String>();
            env.put("user", "APP_TEST_VALUE");
            Map<String, String> file = new HashMap<String, String>();
            file.put("pw", "secret.txt");
            List<String> lines = new ArrayList<String>();
            ReplayMojo mojo = mojo(temp, project, session(project), lines);
            set(mojo, "plans", Arrays.asList(plan.toString()));
            set(mojo, "environment", environment);
            set(mojo, "varEnv", env);
            set(mojo, "varFile", file);
            mojo.execute();
            assertTrue(contains(lines, "Variables: user (environment), pw (file)"), String.valueOf(lines));
            assertFalse(String.valueOf(lines).contains(fileSecret), "secret value was printed");
            assertFalse(String.valueOf(lines).contains(envSecret), "environment value was printed");
            assertTrue(Files.isRegularFile(temp.resolve("target/swingpilot-reports/variables.xml")));
            assertFalse(processAlive(appMarkerPid(temp)));
        } finally {
            restoreTokenDirValue(previousTokenDir);
        }
    }

    @Test
    void timeoutStopsReplayAndApplication(@TempDir Path temp) throws Exception {
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        setTokenDir(temp.resolve("tokens").toString());
        try {
            Path plan = plan(temp, "slow.json", "{\"steps\":[{\"tool\":\"swing_health\",\"args\":{}},"
                    + "{\"tool\":\"swing_health\",\"args\":{}}]}");
            MavenProject project = project("app", "jar", temp);
            project.getBuild().setOutputDirectory(appClasses().toString());
            List<String> lines = new ArrayList<String>();
            ReplayMojo mojo = mojo(temp, project, session(project), lines);
            set(mojo, "plans", Arrays.asList(plan.toString()));
            set(mojo, "planTimeout", 1);
            set(mojo, "delayMs", 5000L);
            MojoExecutionException error = assertThrows(MojoExecutionException.class, mojo::execute);
            assertTrue(error.getMessage().contains("timed out after 1s"), error.getMessage());
            assertTrue(contains(lines, "timed out after 1 seconds"), String.valueOf(lines));
            long pid = appMarkerPid(temp);
            assertFalse(processAlive(pid), "application " + pid + " is still running");
        } finally {
            restoreTokenDirValue(previousTokenDir);
            deleteWhenUnlocked(temp.resolve("target/swingpilot/swingpilot-agent.jar"));
        }
    }

    @Test
    void startupTimeoutStopsTheApplication(@TempDir Path temp) throws Exception {
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        setTokenDir(temp.resolve("tokens").toString());
        java.net.ServerSocket blocker = new java.net.ServerSocket(0, 1,
                java.net.InetAddress.getByName("127.0.0.1"));
        try {
            Path plan = plan(temp, "health.json", "{\"steps\":[]}");
            MavenProject project = project("app", "jar", temp);
            project.getBuild().setOutputDirectory(appClasses().toString());
            List<String> lines = new ArrayList<String>();
            ReplayMojo mojo = mojo(temp, project, session(project), lines);
            set(mojo, "plans", Arrays.asList(plan.toString()));
            set(mojo, "startupTimeout", 1);
            set(mojo, "port", blocker.getLocalPort());
            MojoExecutionException error = assertThrows(MojoExecutionException.class, mojo::execute);
            assertTrue(error.getMessage().contains("did not become ready")
                            || error.getMessage().contains("before the endpoint became ready"),
                    error.getMessage());
            long pid = appMarkerPid(temp);
            assertFalse(processAlive(pid), "application " + pid + " is still running");
        } finally {
            blocker.close();
            restoreTokenDirValue(previousTokenDir);
        }
    }

    @Test
    void replayCommandUsesSourcesAndFailureOptionsWithoutValues(@TempDir Path temp) throws Exception {
        Map<String, String> env = new HashMap<String, String>();
        env.put("password", "APP_PW");
        Map<String, String> file = new HashMap<String, String>();
        file.put("token", "secrets/token.txt");
        List<String> command = ReplayMojo.replayCommand("/jdk11/bin/java", temp.resolve("mcp.jar").toFile(),
                temp.resolve("plans/demo.json").toFile(), 9123, 250L, 2, true,
                temp.resolve("reports/demo.xml").toFile(), temp.resolve("shots/demo").toFile(),
                env, file, temp.toFile());
        String joined = String.valueOf(command);
        assertTrue(command.contains("--continue-on-error"), joined);
        assertTrue(command.contains("--screenshot-on-failure"), joined);
        assertTrue(command.contains("--report"), joined);
        assertTrue(joined.contains("demo.xml"), joined);
        assertTrue(command.contains("--var-env"), joined);
        assertTrue(command.contains("password=APP_PW"), joined);
        assertTrue(command.contains("--var-file"), joined);
        assertTrue(command.contains("token=" + temp.resolve("secrets/token.txt").toAbsolutePath().normalize()
                .toString()), joined);
        assertTrue(command.contains("--screenshot-dir"), joined);
        assertFalse(joined.contains("top-secret"), joined);
    }

    @Test
    void rejectsMissingPlansAndVariables(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(appClasses().toString());
        List<String> lines = new ArrayList<String>();

        ReplayMojo noPlans = mojo(temp, project, session(project), lines);
        MojoExecutionException error = assertThrows(MojoExecutionException.class, noPlans::execute);
        assertTrue(error.getMessage().contains("No plans configured"), error.getMessage());

        ReplayMojo missingPlan = mojo(temp, project, session(project), lines);
        set(missingPlan, "plans", Arrays.asList(temp.resolve("missing.json").toString()));
        error = assertThrows(MojoExecutionException.class, missingPlan::execute);
        assertTrue(error.getMessage().contains("Plan not found"), error.getMessage());

        ReplayMojo emptyDir = mojo(temp, project, session(project), lines);
        Path empty = Files.createDirectories(temp.resolve("empty-plans"));
        set(emptyDir, "plans", Arrays.asList(empty.toString()));
        error = assertThrows(MojoExecutionException.class, emptyDir::execute);
        assertTrue(error.getMessage().contains("No plan files"), error.getMessage());

        Path plan = plan(temp, "health.json", "{\"steps\":[]}");
        ReplayMojo missingEnv = mojo(temp, project, session(project), lines);
        set(missingEnv, "plans", Arrays.asList(plan.toString()));
        Map<String, String> env = new HashMap<String, String>();
        env.put("pw", "SWINGPILOT_TEST_VARIABLE_THAT_IS_NOT_SET_64");
        set(missingEnv, "varEnv", env);
        error = assertThrows(MojoExecutionException.class, missingEnv::execute);
        assertTrue(error.getMessage().contains("pw"), error.getMessage());
        assertTrue(error.getMessage().contains("not set or empty"), error.getMessage());

        ReplayMojo missingFile = mojo(temp, project, session(project), lines);
        set(missingFile, "plans", Arrays.asList(plan.toString()));
        Map<String, String> file = new HashMap<String, String>();
        file.put("pw", "does-not-exist.txt");
        set(missingFile, "varFile", file);
        error = assertThrows(MojoExecutionException.class, missingFile::execute);
        assertTrue(error.getMessage().contains("pw"), error.getMessage());
        assertFalse(error.getMessage().contains("does-not-exist.txt"), error.getMessage());

        ReplayMojo badName = mojo(temp, project, session(project), lines);
        set(badName, "plans", Arrays.asList(plan.toString()));
        Map<String, String> bad = new HashMap<String, String>();
        bad.put("a b", "PATH");
        set(badName, "varEnv", bad);
        error = assertThrows(MojoExecutionException.class, badName::execute);
        assertTrue(error.getMessage().contains("Invalid variable name"), error.getMessage());

        ReplayMojo badTimeout = mojo(temp, project, session(project), lines);
        set(badTimeout, "startupTimeout", 0);
        error = assertThrows(MojoExecutionException.class, badTimeout::execute);
        assertTrue(error.getMessage().contains("startupTimeout"), error.getMessage());

        ReplayMojo badPlanTimeout = mojo(temp, project, session(project), lines);
        set(badPlanTimeout, "planTimeout", -1);
        error = assertThrows(MojoExecutionException.class, badPlanTimeout::execute);
        assertTrue(error.getMessage().contains("planTimeout"), error.getMessage());
    }

    @Test
    void skipsParentPomsAndLibraryModules(@TempDir Path temp) throws Exception {
        MavenProject parent = project("parent", "pom", temp);
        MavenProject lib = project("lib", "jar", temp);
        MavenProject app = project("app", "jar", temp);
        Dependency dependency = new Dependency();
        dependency.setGroupId("test");
        dependency.setArtifactId("lib");
        dependency.setVersion("1.0");
        app.setDependencies(Arrays.asList(dependency));
        Path plan = plan(temp, "health.json", "{\"steps\":[]}");
        List<String> lines = new ArrayList<String>();
        ReplayMojo mojo = mojo(temp, parent, session(parent, lib, app), lines);
        set(mojo, "mainClass", null);
        set(mojo, "plans", Arrays.asList(plan.toString()));
        mojo.execute();
        assertTrue(contains(lines, "Skipping parent"), String.valueOf(lines));
        assertFalse(Files.exists(temp.resolve("replay-app.txt")));
    }

    @Test
    void requiresAnExplicitSettingThatAllowsActions(@TempDir Path temp) throws Exception {
        MavenProject project = project("app", "jar", temp);
        project.getBuild().setOutputDirectory(appClasses().toString());
        Path plan = plan(temp, "health.json", "{\"steps\":[]}");

        ReplayMojo unset = mojo(temp, project, session(project), new ArrayList<String>());
        set(unset, "readonly", null);
        set(unset, "plans", Arrays.asList(plan.toString()));
        MojoExecutionException error = assertThrows(MojoExecutionException.class, unset::execute);
        assertTrue(error.getMessage().contains("swingpilot:replay needs actions"), error.getMessage());
        assertTrue(error.getMessage().contains("-Dswingpilot.readonly=false"), error.getMessage());

        ReplayMojo readOnly = mojo(temp, project, session(project), new ArrayList<String>());
        set(readOnly, "readonly", "true");
        set(readOnly, "plans", Arrays.asList(plan.toString()));
        error = assertThrows(MojoExecutionException.class, readOnly::execute);
        assertTrue(error.getMessage().contains("readonly=true rejects actions"), error.getMessage());
        assertTrue(error.getMessage().contains("-Dswingpilot.readonly=false"), error.getMessage());

        ReplayMojo invalid = mojo(temp, project, session(project), new ArrayList<String>());
        set(invalid, "readonly", "yes");
        set(invalid, "plans", Arrays.asList(plan.toString()));
        error = assertThrows(MojoExecutionException.class, invalid::execute);
        assertTrue(error.getMessage().contains("readonly"), error.getMessage());
        assertTrue(error.getMessage().contains("true or false"), error.getMessage());
        assertFalse(Files.exists(temp.resolve("replay-app.txt")), "the application must not start");
    }

    @Test
    void forwardsProtectionSettingsToTheApplication(@TempDir Path temp) throws Exception {
        String previousTokenDir = System.getProperty("swingpilot.tokenDir");
        setTokenDir(temp.resolve("tokens").toString());
        try {
            Path plan = plan(temp, "health.json", "{\"steps\":[{\"tool\":\"swing_health\",\"args\":{}}]}");
            MavenProject project = project("app", "jar", temp);
            project.getBuild().setOutputDirectory(appClasses().toString());
            List<String> lines = new ArrayList<String>();
            ReplayMojo mojo = mojo(temp, project, session(project), lines);
            set(mojo, "plans", Arrays.asList(plan.toString()));
            set(mojo, "readonly", "false");
            set(mojo, "deny", "printButton, text=Delete all");
            set(mojo, "strictSelectors", "true");
            set(mojo, "hotreload", "true");
            set(mojo, "hotreloadFolders", "target/classes");
            set(mojo, "auditFile", "target/swingpilot-audit.jsonl");
            mojo.execute();

            String marker = new String(Files.readAllBytes(temp.resolve("replay-app.txt")),
                    StandardCharsets.UTF_8);
            String audit = temp.resolve("target/swingpilot-audit.jsonl").toAbsolutePath().normalize().toString();
            String classes = temp.resolve("target/classes").toAbsolutePath().normalize().toString();
            assertTrue(marker.contains("readonly=false,strictSelectors=true,hotreload=true"), marker);
            assertTrue(marker.contains("-Dswingpilot.deny=printButton,text=Delete all"), marker);
            assertTrue(marker.contains("-Dswingpilot.auditFile=" + audit), marker);
            assertTrue(marker.contains("-Dswingpilot.hotreloadFolders=" + classes), marker);
            assertTrue(contains(lines, "SwingPilot mode: readonly=false, strictSelectors=true, denyPatterns=2, "
                    + "auditFile=" + audit + ", hotreload=true, hotreloadFolders=1"), String.valueOf(lines));
            assertTrue(contains(lines, "Hot reload is enabled"), String.valueOf(lines));
            assertTrue(contains(lines, "Actions are allowed (readonly=false)"), String.valueOf(lines));
        } finally {
            restoreTokenDirValue(previousTokenDir);
        }
    }

    @Test
    void planNamesAreSanitizedAndUnique() {
        Set<String> used = new HashSet<String>();
        assertEquals("demo-save", ReplayMojo.planBaseName(new File("demo-save.json"), used));
        assertEquals("demo-save-2", ReplayMojo.planBaseName(new File("other/demo-save.json"), used));
        assertEquals("demo_save", ReplayMojo.planBaseName(new File("other/demo save.json"), used));
    }

    @Test
    void freePortAndEndpointReadyHelpers() throws Exception {
        int port = ReplayMojo.freePort();
        assertTrue(port >= 1 && port <= 65535, String.valueOf(port));
        assertFalse(ReplayMojo.endpointReady(port));
    }

    /** Application that keeps running while the endpoint answers; optionally opens a window for screenshots. */
    public static final class HealthApp {
        public static void main(String[] args) throws Exception {
            final boolean[] created = {false};
            if (!GraphicsEnvironment.isHeadless()) {
                try {
                    SwingUtilities.invokeAndWait(new Runnable() {
                        @Override
                        public void run() {
                            JFrame frame = new JFrame("SwingPilot replay test");
                            JButton button = new JButton("OK");
                            button.setName("okButton");
                            frame.getContentPane().add(button);
                            frame.setSize(240, 120);
                            frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
                            frame.setVisible(true);
                            created[0] = true;
                        }
                    });
                } catch (Exception e) {
                    // a display that cannot open a window is treated like a headless session
                }
            }
            String name = ManagementFactory.getRuntimeMXBean().getName();
            int at = name.indexOf('@');
            String pid = at > 0 ? name.substring(0, at) : name;
            Files.write(Paths.get("replay-app.txt"),
                    ("pid=" + pid + "\nwindow=" + created[0] + "\nargs="
                            + ManagementFactory.getRuntimeMXBean().getInputArguments() + "\n")
                            .getBytes(StandardCharsets.UTF_8));
            Thread.sleep(Long.MAX_VALUE);
        }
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
            lines.add(String.valueOf(content));
        }

        @Override
        public void debug(CharSequence content, Throwable error) {
            lines.add(String.valueOf(content));
        }

        @Override
        public void debug(Throwable error) {
            lines.add(String.valueOf(error));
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
