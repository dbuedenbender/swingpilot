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
import org.apache.maven.plugin.descriptor.PluginDescriptor;
import org.apache.maven.plugin.descriptor.PluginDescriptorBuilder;
import org.apache.maven.plugin.logging.Log;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HelpMojoTest {

    private static PluginDescriptor descriptor() throws Exception {
        InputStream in = HelpMojoTest.class.getResourceAsStream("/META-INF/maven/plugin.xml");
        if (in == null) {
            throw new AssertionError("plugin descriptor not generated");
        }
        try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            return new PluginDescriptorBuilder().build(reader);
        }
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static HelpMojo help(PluginDescriptor descriptor, boolean detail, String goal) throws Exception {
        HelpMojo mojo = new HelpMojo();
        set(mojo, "plugin", descriptor);
        set(mojo, "detail", detail);
        set(mojo, "goal", goal);
        set(mojo, "indentSize", 2);
        set(mojo, "lineLength", 80);
        return mojo;
    }

    @Test
    void descriptorUsesTheSwingPilotGoalPrefixAndDescribesEveryParameter() throws Exception {
        PluginDescriptor descriptor = descriptor();
        assertEquals("swingpilot", descriptor.getGoalPrefix());
        boolean sawHelp = false;
        boolean sawRun = false;
        boolean sawReplay = false;
        boolean sawSetup = false;
        boolean sawUninstall = false;
        for (org.apache.maven.plugin.descriptor.MojoDescriptor mojo : descriptor.getMojos()) {
            sawHelp |= "help".equals(mojo.getGoal());
            sawRun |= "run".equals(mojo.getGoal());
            sawReplay |= "replay".equals(mojo.getGoal());
            sawSetup |= "setup".equals(mojo.getGoal());
            sawUninstall |= "uninstall".equals(mojo.getGoal());
            for (org.apache.maven.plugin.descriptor.Parameter parameter : mojo.getParameters()) {
                assertFalse(parameter.getDescription() == null || parameter.getDescription().trim().isEmpty(),
                        mojo.getGoal() + " parameter " + parameter.getName());
            }
        }
        assertTrue(sawHelp, "help goal is missing");
        assertTrue(sawRun, "run goal is missing");
        assertTrue(sawReplay, "replay goal is missing");
        assertTrue(sawSetup, "setup goal is missing");
        assertTrue(sawUninstall, "uninstall goal is missing");
    }

    @Test
    void defaultHelpListsEveryGoalAndEveryParameterDescription() throws Exception {
        String text = help(descriptor(), false, null).render();
        assertTrue(text.contains("SwingPilot Maven plugin"), text);
        assertTrue(text.contains("swingpilot:help"), text);
        assertTrue(text.contains("swingpilot:run"), text);
        assertTrue(text.contains("swingpilot:replay"), text);
        assertTrue(text.contains("swingpilot:setup"), text);
        assertTrue(text.contains("swingpilot:uninstall"), text);
        assertTrue(text.contains("This plugin has 5 goals:"), text);
        assertTrue(text.contains("Available parameters:"), text);
        for (String parameter : new String[]{"detail", "goal", "indentSize", "lineLength", "mainClass",
                "javaHome", "mcpJavaHome", "plans", "varEnv", "varFile", "startupTimeout", "planTimeout",
                "reportsDirectory", "screenshotsDirectory", "clients", "userHome", "installDir", "yes", "url",
                "token"}) {
            assertTrue(text.contains(parameter), parameter + "\n" + text);
        }
        assertTrue(text.contains("show the type, default value"), text);
        assertTrue(text.contains("The goal to describe"), text);
        assertTrue(text.contains("Number of spaces per indentation level"), text);
        assertTrue(text.contains("Maximum line length"), text);
        assertTrue(text.contains("Overrides the main class"), text);
        assertTrue(text.contains("Comma-separated clients"), text);
        assertTrue(text.contains("Plan files or directories"), text);
        assertTrue(text.contains("Variables whose values are read from environment"), text);
        assertTrue(text.contains("Skip the confirmation prompt"), text);
        assertFalse(text.contains("plugin (type"), "the injected descriptor is not a user parameter");
        assertFalse(text.contains("(type:"), text);
    }

    @Test
    void detailDescribesTheRunGoalParameters() throws Exception {
        String text = help(descriptor(), true, "run").render();
        assertTrue(text.contains("swingpilot:run"), text);
        assertTrue(text.contains("mainClass (type: java.lang.String, property: ${swingpilot.mainClass})"), text);
        assertTrue(text.contains("javaHome (type: java.io.File, property: ${swingpilot.javaHome})"), text);
        assertFalse(text.contains("swingpilot:help"), text);
    }

    @Test
    void detailDescribesTheReplayGoalParameters() throws Exception {
        String text = help(descriptor(), true, "replay").render();
        assertTrue(text.contains("swingpilot:replay"), text);
        assertTrue(text.contains("plans (type: java.util.List, property: ${swingpilot.plans})"), text);
        assertTrue(text.contains("mcpJavaHome (type: java.io.File, property: ${swingpilot.mcpJavaHome})"), text);
        assertTrue(text.contains("startupTimeout (type: int, default: 60, property: "
                + "${swingpilot.startupTimeout})"), text);
        assertTrue(text.contains("planTimeout (type: int, default: 300, property: ${swingpilot.planTimeout})"),
                text);
        assertTrue(text.contains("reportsDirectory (type: java.io.File, default: "
                + "${project.build.directory}/swingpilot-reports, property: ${swingpilot.reportsDirectory})"),
                text);
        assertTrue(text.contains("delayMs (type: long, default: 300, property: ${swingpilot.delayMs})"), text);
        assertTrue(text.contains("continueOnError (type: boolean, default: false, property: "
                + "${swingpilot.continueOnError})"), text);
        assertFalse(text.contains("swingpilot:run"), text);
    }

    @Test
    void detailDescribesSetupAndUninstallParameters() throws Exception {
        String setup = help(descriptor(), true, "setup").render();
        assertTrue(setup.contains("clients (type: java.lang.String, property: ${swingpilot.clients})"), setup);
        assertTrue(setup.contains("javaHome (type: java.io.File, property: ${swingpilot.javaHome})"), setup);
        assertTrue(setup.contains("userHome (type: java.io.File, default: ${user.home}, property: "
                + "${swingpilot.userHome})"), setup);
        assertTrue(setup.contains("installDir (type: java.io.File, property: ${swingpilot.installDir})"), setup);
        assertTrue(setup.contains("yes (type: boolean, default: false, property: ${swingpilot.yes})"), setup);
        assertTrue(setup.contains("url (type: java.lang.String, default: http://127.0.0.1:8766, property: "
                + "${swingpilot.url})"), setup);
        assertTrue(setup.contains("token (type: java.lang.String, property: ${swingpilot.token})"), setup);
        assertFalse(setup.contains("swingpilot:uninstall"), setup);

        String uninstall = help(descriptor(), true, "uninstall").render();
        assertTrue(uninstall.contains("clients (type: java.lang.String, property: ${swingpilot.clients})"),
                uninstall);
        assertTrue(uninstall.contains("This plugin has 1 goal:"), uninstall);
        assertTrue(uninstall.contains("swingpilot:uninstall\n"), uninstall);
        assertFalse(uninstall.contains("swingpilot:setup\n"), uninstall);
    }

    @Test
    void detailAddsTypeDefaultAndProperty() throws Exception {
        String text = help(descriptor(), true, "help").render();
        assertTrue(text.contains("detail (type: boolean, default: false, property: ${detail})"), text);
        assertTrue(text.contains("goal (type: java.lang.String, property: ${goal})"), text);
        assertTrue(text.contains("indentSize (type: int, default: 2, property: ${indentSize})"), text);
        assertTrue(text.contains("lineLength (type: int, default: 80, property: ${lineLength})"), text);
    }

    @Test
    void unknownGoalIsRejectedWithTheKnownGoals() throws Exception {
        HelpMojo mojo = help(descriptor(), false, "does-not-exist");
        MojoExecutionException error = assertThrows(MojoExecutionException.class, mojo::execute);
        assertTrue(error.getMessage().contains("Unknown goal 'does-not-exist'"), error.getMessage());
        assertTrue(error.getMessage().contains("help"), error.getMessage());
    }

    @Test
    void executeLogsTheRenderedLines() throws Exception {
        HelpMojo mojo = help(descriptor(), false, null);
        final List<String> lines = new ArrayList<String>();
        mojo.setLog(new RecordingLog(lines));
        mojo.execute();
        assertTrue(lines.size() > 3, String.valueOf(lines));
        assertTrue(lines.get(0).contains("SwingPilot Maven plugin"), lines.get(0));
        assertTrue(lines.contains("swingpilot:help"), String.valueOf(lines));
        assertFalse(lines.get(lines.size() - 1).isEmpty(), "the trailing newline is not logged as a line");
    }

    @Test
    void breaksLongDescriptionsAndRecoversFromInvalidSizes() throws Exception {
        HelpMojo mojo = help(descriptor(), false, null);
        set(mojo, "lineLength", 1);
        set(mojo, "indentSize", 0);
        String text = mojo.render();
        assertTrue(text.contains("show the type, default value"), text);
        HelpMojo narrow = help(descriptor(), false, null);
        set(narrow, "lineLength", 40);
        String wrapped = narrow.render();
        for (String line : wrapped.split("\n")) {
            assertTrue(line.length() <= 40, "line longer than 40: " + line);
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
