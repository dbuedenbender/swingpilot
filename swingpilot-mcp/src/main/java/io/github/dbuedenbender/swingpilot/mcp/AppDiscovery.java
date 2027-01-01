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

import com.sun.tools.attach.VirtualMachine;
import com.sun.tools.attach.VirtualMachineDescriptor;
import io.github.dbuedenbender.swingpilot.internal.TokenFiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Data for {@code swing_list_apps}: running JVMs from the Attach API combined with the SwingPilot process
 * registry. Command-line arguments are never returned, only the main class or jar. The MCP server's own process
 * is omitted.
 */
final class AppDiscovery {

    /** One JVM from the Attach API (or a test double). */
    static final class Jvm {
        final long pid;
        final String mainClass;
        final String javaVersion;
        final boolean attachable;
        final String attachError;

        Jvm(long pid, String mainClass, String javaVersion, boolean attachable, String attachError) {
            this.pid = pid;
            this.mainClass = mainClass == null ? "" : mainClass;
            this.javaVersion = javaVersion;
            this.attachable = attachable;
            this.attachError = attachError;
        }
    }

    private AppDiscovery() {
    }

    static List<Map<String, Object>> list() {
        long ownPid = TokenFiles.currentPid();
        List<TokenFiles.Registration> registrations = TokenFiles.registrations();
        List<Jvm> jvms = new ArrayList<>();
        boolean attachApi = true;
        try {
            for (VirtualMachineDescriptor descriptor : VirtualMachine.list()) {
                long pid;
                try {
                    pid = Long.parseLong(descriptor.id().trim());
                } catch (NumberFormatException e) {
                    continue;
                }
                if (pid == ownPid) {
                    continue;
                }
                jvms.add(inspect(descriptor, pid));
            }
        } catch (LinkageError | RuntimeException e) {
            attachApi = false;
        }
        return combine(registrations, jvms, ownPid, attachApi);
    }

    private static Jvm inspect(VirtualMachineDescriptor descriptor, long pid) {
        String mainClass = mainClass(descriptor.displayName());
        String javaVersion = null;
        boolean attachable = true;
        String attachError = null;
        VirtualMachine vm = null;
        try {
            vm = VirtualMachine.attach(descriptor);
            Properties props = vm.getSystemProperties();
            String fromCommand = mainClass(props.getProperty("sun.java.command"));
            if (!fromCommand.isEmpty()) {
                mainClass = fromCommand;
            }
            javaVersion = props.getProperty("java.version");
        } catch (Exception | LinkageError e) {
            attachable = false;
            attachError = describe(e);
        } finally {
            if (vm != null) {
                try {
                    vm.detach();
                } catch (Exception ignored) {
                    // already detached or the target ended
                }
            }
        }
        return new Jvm(pid, mainClass, javaVersion, attachable, attachError);
    }

    /** Combines live registry entries with JVM processes; exposed for tests. */
    static List<Map<String, Object>> combine(List<TokenFiles.Registration> registrations, List<Jvm> jvms,
                                             long ownPid, boolean attachApi) {
        Map<Long, Map<String, Object>> apps = new TreeMap<>();
        for (TokenFiles.Registration registration : registrations) {
            if (registration.pid == ownPid) {
                continue;
            }
            Map<String, Object> app = new LinkedHashMap<>();
            app.put("pid", Long.valueOf(registration.pid));
            app.put("mainClass", registration.mainClass == null ? "" : registration.mainClass);
            app.put("javaVersion", registration.javaVersion);
            app.put("agentStatus", "running");
            app.put("agentVersion", registration.agentVersion);
            app.put("port", Integer.valueOf(registration.port));
            if (registration.startedAt != null) {
                app.put("startedAt", registration.startedAt);
            }
            app.put("attachable", Boolean.FALSE);
            app.put("attachError", attachApi ? "process is not visible to the Attach API"
                    : "Attach API is not available (run the MCP server on a JDK)");
            apps.put(registration.pid, app);
        }
        for (Jvm jvm : jvms) {
            if (jvm.pid == ownPid) {
                continue;
            }
            String jvmMain = mainClass(jvm.mainClass);
            Map<String, Object> app = apps.get(jvm.pid);
            if (app == null) {
                app = new LinkedHashMap<>();
                app.put("pid", Long.valueOf(jvm.pid));
                app.put("mainClass", jvmMain);
                app.put("javaVersion", jvm.javaVersion);
                app.put("agentStatus", "none");
                apps.put(jvm.pid, app);
            } else {
                if (isEmpty(String.valueOf(app.get("mainClass"))) && !jvmMain.isEmpty()) {
                    app.put("mainClass", jvmMain);
                }
                if (app.get("javaVersion") == null && jvm.javaVersion != null) {
                    app.put("javaVersion", jvm.javaVersion);
                }
            }
            app.put("attachable", Boolean.valueOf(jvm.attachable));
            if (jvm.attachable || jvm.attachError == null) {
                app.remove("attachError");
            } else {
                app.put("attachError", jvm.attachError);
            }
        }
        return new ArrayList<>(apps.values());
    }

    /** First token of a command line, never its arguments; quoted paths are kept whole. */
    static String mainClass(String command) {
        if (command == null) {
            return "";
        }
        String commandLine = command.trim();
        if (commandLine.isEmpty()) {
            return "";
        }
        if (commandLine.charAt(0) == '"') {
            int end = commandLine.indexOf('"', 1);
            return end > 1 ? commandLine.substring(1, end) : commandLine.substring(1);
        }
        int i = 0;
        while (i < commandLine.length() && !Character.isWhitespace(commandLine.charAt(i))) {
            i++;
        }
        return commandLine.substring(0, i);
    }

    private static String describe(Throwable e) {
        String message = e.getMessage();
        String name = e.getClass().getSimpleName();
        return message == null || message.trim().isEmpty() ? name : name + ": " + message.trim();
    }

    private static boolean isEmpty(String value) {
        return value == null || value.trim().isEmpty();
    }
}
