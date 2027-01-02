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

import org.apache.maven.execution.DefaultMavenExecutionRequest;
import org.apache.maven.execution.DefaultMavenExecutionResult;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.model.Build;
import org.apache.maven.model.Parent;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.logging.Log;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SuppressWarnings("deprecation")
class AgentOptionsTest {

    @Test
    void runDefaultsToReadOnlyWithoutOverridingUnsetStrictSelectors(@TempDir Path temp) throws Exception {
        AgentOptions options = AgentOptions.forRun(null, null, null, null, temp.toFile());
        assertTrue(options.readOnly);
        assertNull(options.strictSelectors);
        assertNull(options.deny);
        assertNull(options.auditFile);
        assertEquals(0, options.denyPatternCount);
        assertEquals("port=0,token=auto,readonly=true", options.agentArguments(0));
        List<String> command = new ArrayList<String>(Arrays.asList("/java", "-javaagent:agent.jar=x", "-cp", "cp",
                "Main"));
        options.addSystemProperties(command);
        assertEquals(Arrays.asList("/java", "-javaagent:agent.jar=x", "-cp", "cp", "Main"), command);
    }

    @Test
    void parsesExplicitRunSettingsAndAddsThemToTheCommand(@TempDir Path temp) throws Exception {
        AgentOptions options = AgentOptions.forRun("FALSE", " printButton , text=Delete all , ",
                "TRUE", "logs/audit.jsonl", temp.toFile());
        assertFalse(options.readOnly);
        assertEquals(Boolean.TRUE, options.strictSelectors);
        assertEquals("printButton,text=Delete all", options.deny);
        assertEquals(2, options.denyPatternCount);
        File audit = temp.resolve("logs/audit.jsonl").toAbsolutePath().normalize().toFile();
        assertEquals(audit, options.auditFile);
        assertEquals("port=8766,token=auto,readonly=false,strictSelectors=true", options.agentArguments(8766));
        assertTrue(options.strictSelectorsEnabled());
        List<String> command = new ArrayList<String>(Arrays.asList("/java", "-javaagent:agent.jar=x", "-cp", "cp",
                "Main"));
        options.addSystemProperties(command);
        assertEquals(Arrays.asList("/java", "-javaagent:agent.jar=x", "-Dswingpilot.deny=printButton,"
                        + "text=Delete all", "-Dswingpilot.auditFile=" + audit.getAbsolutePath(), "-cp", "cp",
                "Main"), command);
    }

    @Test
    void acceptsAllSupportedDenyPatternFormsAndEmptyLists(@TempDir Path temp) throws Exception {
        AgentOptions options = AgentOptions.forRun("true", "saveButton,JButton,com.example.Panel,text=Save,"
                + "text*=Dele,label=Name,label*=Na,tooltip=Hint,tooltip*=Hi,title=Title,title*=T,accessible=Ok,"
                + "accessible*=O,name=explicit,type=JLabel,bean=customerFrame,class=com.example.CustomerFrame",
                null, null, temp.toFile());
        assertEquals(17, options.denyPatternCount);
        AgentOptions empty = AgentOptions.forRun("true", " , ,", "false", " ", temp.toFile());
        assertNull(empty.deny);
        assertEquals(Boolean.FALSE, empty.strictSelectors);
        assertNull(empty.auditFile);
    }

    @Test
    void rejectsInvalidFlagsAndDenyPatterns(@TempDir Path temp) {
        MojoExecutionException error = assertThrows(MojoExecutionException.class,
                () -> AgentOptions.forRun("yes", null, null, null, temp.toFile()));
        assertTrue(error.getMessage().contains("readonly"), error.getMessage());
        assertTrue(error.getMessage().contains("expected true or false"), error.getMessage());

        error = assertThrows(MojoExecutionException.class,
                () -> AgentOptions.forRun("true", null, "sometimes", null, temp.toFile()));
        assertTrue(error.getMessage().contains("strictSelectors"), error.getMessage());

        for (String pattern : new String[]{"ref=frame/button", "uid=c12", "text=", "tooltip=   ",
                "bean=", "class=   ", "class*=Screen", "bad selector!", "not-a-type!"}) {
            final String value = pattern;
            error = assertThrows(MojoExecutionException.class,
                    () -> AgentOptions.forRun("true", value, null, null, temp.toFile()),
                    "pattern should be rejected: " + pattern);
            assertTrue(error.getMessage().contains("Invalid deny pattern"), error.getMessage());
        }
    }

    @Test
    void rejectsInvalidAuditFile(@TempDir Path temp) throws Exception {
        File directory = Files.createDirectory(temp.resolve("dir")).toFile();
        MojoExecutionException error = assertThrows(MojoExecutionException.class,
                () -> AgentOptions.forRun("true", null, null, directory.getAbsolutePath(), temp.toFile()));
        assertTrue(error.getMessage().contains("auditFile"), error.getMessage());
        assertTrue(error.getMessage().contains("directory"), error.getMessage());

        Path parentFile = Files.write(temp.resolve("parent-file"), "x".getBytes(StandardCharsets.UTF_8));
        error = assertThrows(MojoExecutionException.class,
                () -> AgentOptions.forRun("true", null, null, parentFile.resolve("audit.jsonl").toString(),
                        temp.toFile()));
        assertTrue(error.getMessage().contains("auditFile"), error.getMessage());
        assertTrue(error.getMessage().contains("not a directory"), error.getMessage());
    }

    @Test
    void parsesHotReloadSettingsAndForwardsItsClassFolders(@TempDir Path temp) throws Exception {
        AgentOptions options = AgentOptions.forRun("false", null, null, null, "TRUE",
                " target/classes , lib/target/classes ", temp.toFile());
        assertFalse(options.readOnly);
        assertEquals(Boolean.TRUE, options.hotReload);
        assertEquals(2, options.hotReloadFolders.size());
        assertTrue(options.hotReloadEnabled());
        assertEquals("port=8766,token=auto,readonly=false,hotreload=true", options.agentArguments(8766));
        String classes = temp.resolve("target/classes").toAbsolutePath().normalize().toString();
        String lib = temp.resolve("lib/target/classes").toAbsolutePath().normalize().toString();
        List<String> command = new ArrayList<String>(Arrays.asList("/java", "-javaagent:agent.jar=x", "-cp", "cp",
                "Main"));
        options.addSystemProperties(command);
        assertEquals(Arrays.asList("/java", "-javaagent:agent.jar=x", "-Dswingpilot.hotreloadFolders="
                + classes + "," + lib, "-cp", "cp", "Main"), command);

        AgentOptions defaultOptions = AgentOptions.forRun("false", null, null, null, null, null, temp.toFile());
        assertNull(defaultOptions.hotReload);
        assertTrue(defaultOptions.hotReloadFolders.isEmpty());
        assertFalse(defaultOptions.hotReloadEnabled());
        assertEquals("port=0,token=auto,readonly=false", defaultOptions.agentArguments(0));
    }

    @Test
    void readOnlyKeepsHotReloadOffEvenWhenConfigured(@TempDir Path temp) throws Exception {
        AgentOptions options = AgentOptions.forRun(null, null, null, null, "true", temp.toString(), temp.toFile());
        assertTrue(options.readOnly);
        assertEquals(Boolean.TRUE, options.hotReload);
        assertFalse(options.hotReloadEnabled());
        assertEquals("port=0,token=auto,readonly=true,hotreload=true", options.agentArguments(0));

        AgentOptions replay = AgentOptions.forReplay("false", null, null, null, "true", temp.toString(),
                temp.toFile());
        assertFalse(replay.readOnly);
        assertTrue(replay.hotReloadEnabled());
        assertEquals("port=1,token=auto,readonly=false,hotreload=true", replay.agentArguments(1));
    }

    @Test
    void rejectsInvalidHotReloadAndFolderSettings(@TempDir Path temp) throws Exception {
        MojoExecutionException error = assertThrows(MojoExecutionException.class,
                () -> AgentOptions.forRun("false", null, null, null, "yes", null, temp.toFile()));
        assertTrue(error.getMessage().contains("hotreload"), error.getMessage());
        assertTrue(error.getMessage().contains("expected true or false"), error.getMessage());

        Path file = Files.write(temp.resolve("not-a-folder"), "x".getBytes(StandardCharsets.UTF_8));
        error = assertThrows(MojoExecutionException.class,
                () -> AgentOptions.forRun("false", null, null, null, "true", file.toString(), temp.toFile()));
        assertTrue(error.getMessage().contains("hotreloadFolders"), error.getMessage());
        assertTrue(error.getMessage().contains("not a directory"), error.getMessage());
    }

    private static MavenProject project(String artifactId, Path basedir) {
        MavenProject project = new MavenProject();
        project.setGroupId("test");
        project.setArtifactId(artifactId);
        project.setVersion("1.0");
        project.setPackaging("jar");
        project.setFile(basedir.resolve("pom.xml").toFile());
        Build build = new Build();
        build.setDirectory(basedir.resolve("target").toString());
        build.setOutputDirectory(basedir.resolve("target/classes").toString());
        project.setBuild(build);
        return project;
    }

    @Test
    void usesReactorFoldersWhenNoHotReloadFoldersParameterIsSet(@TempDir Path temp) throws Exception {
        Files.createDirectories(temp.resolve("app"));
        Files.createDirectories(temp.resolve("lib"));
        Path parentPom = temp.resolve("pom.xml");
        Files.write(parentPom, ("<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>parent</artifactId>"
                + "<version>1.0</version><packaging>pom</packaging>"
                + "<modules><module>lib</module><module>app</module></modules></project>")
                .getBytes(StandardCharsets.UTF_8));
        Path libPom = temp.resolve("lib/pom.xml");
        Files.write(libPom, ("<project xmlns=\"http://maven.apache.org/POM/4.0.0\">"
                + "<modelVersion>4.0.0</modelVersion><groupId>test</groupId><artifactId>lib</artifactId>"
                + "<version>1.0</version></project>").getBytes(StandardCharsets.UTF_8));
        MavenProject app = project("app", temp.resolve("app"));
        Parent parent = new Parent();
        parent.setGroupId("test");
        parent.setArtifactId("parent");
        parent.setVersion("1.0");
        app.getModel().setParent(parent);
        MavenSession session = new MavenSession(null, null, new DefaultMavenExecutionRequest(),
                new DefaultMavenExecutionResult());
        session.setProjects(Arrays.asList(app));

        AgentOptions options = AgentOptions.forRun("false", null, null, null, "true", null, app, session);
        assertTrue(options.hotReloadFoldersFromReactor);
        assertEquals(2, options.hotReloadFolders.size());
        assertEquals(temp.resolve("app/target/classes").toAbsolutePath().normalize().toFile(),
                options.hotReloadFolders.get(0));
        assertEquals(temp.resolve("lib/target/classes").toAbsolutePath().normalize().toFile(),
                options.hotReloadFolders.get(1));
        List<String> lines = new ArrayList<String>();
        options.logMode(new RecordingLog(lines));
        assertTrue(contains(lines, "Hot reload class folders (Maven reactor):"));
        assertTrue(contains(lines, temp.resolve("lib/target/classes").toAbsolutePath().normalize().toString()));

        AgentOptions explicit = AgentOptions.forRun("false", null, null, null, "true", "target/classes", app,
                session);
        assertFalse(explicit.hotReloadFoldersFromReactor);
        assertEquals(1, explicit.hotReloadFolders.size());
        assertEquals(temp.resolve("app/target/classes").toAbsolutePath().normalize().toFile(),
                explicit.hotReloadFolders.get(0));

        AgentOptions explicitlyEmpty = AgentOptions.forRun("false", null, null, null, "true", "", app, session);
        assertFalse(explicitlyEmpty.hotReloadFoldersFromReactor);
        assertTrue(explicitlyEmpty.hotReloadFolders.isEmpty());
    }

    private static boolean contains(List<String> lines, String fragment) {
        for (String line : lines) {
            if (line.contains(fragment)) {
                return true;
            }
        }
        return false;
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

    @Test
    void replayRequiresExplicitReadonlyFalse(@TempDir Path temp) throws Exception {
        MojoExecutionException unset = assertThrows(MojoExecutionException.class,
                () -> AgentOptions.forReplay(null, null, null, null, temp.toFile()));
        assertTrue(unset.getMessage().contains("swingpilot:replay needs actions"), unset.getMessage());
        assertTrue(unset.getMessage().contains("-Dswingpilot.readonly=false"), unset.getMessage());

        MojoExecutionException readOnly = assertThrows(MojoExecutionException.class,
                () -> AgentOptions.forReplay("true", null, null, null, temp.toFile()));
        assertTrue(readOnly.getMessage().contains("readonly=true rejects actions"), readOnly.getMessage());
        assertTrue(readOnly.getMessage().contains("<readonly>false</readonly>"), readOnly.getMessage());

        MojoExecutionException invalid = assertThrows(MojoExecutionException.class,
                () -> AgentOptions.forReplay("yes", null, null, null, temp.toFile()));
        assertTrue(invalid.getMessage().contains("expected true or false"), invalid.getMessage());

        AgentOptions options = AgentOptions.forReplay("false", "printButton", "false", null, temp.toFile());
        assertFalse(options.readOnly);
        assertEquals("port=9123,token=auto,readonly=false,strictSelectors=false",
                options.agentArguments(9123));
    }
}
