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

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Finds or builds the {@code swingpilot-agent.jar} to load through the Attach API. The MCP jar carries the agent
 * endpoint classes and can package them into a private temporary agent jar; a separate jar in the release folder
 * or the source-build target directory is used when present.
 */
final class AgentJar {

    private static final String PACKAGE = "io/github/dbuedenbender/swingpilot/";
    private static final String AGENT_CLASS = PACKAGE + "SwingPilotAgent.class";
    private static final String AGENT_CLASS_NAME = "io.github.dbuedenbender.swingpilot.SwingPilotAgent";
    private static volatile Path extracted;

    private AgentJar() {
    }

    static synchronized Path locate() throws IOException {
        if (extracted != null && Files.isRegularFile(extracted)) {
            return extracted;
        }
        String override = System.getProperty("swingpilot.agentJar");
        if (override != null && !override.trim().isEmpty()) {
            Path path = Path.of(override.trim());
            if (Files.isRegularFile(path)) {
                return path;
            }
        }
        try {
            Path code = Path.of(AgentJar.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            if (Files.isRegularFile(code)) {
                Path sibling = code.getParent().resolve("swingpilot-agent.jar");
                if (Files.isRegularFile(sibling)) {
                    return sibling;
                }
            }
        } catch (Exception ignored) {
            // fall through to source-build locations and the packaged agent classes
        }
        for (String relative : new String[]{"../swingpilot-agent/target/swingpilot-agent.jar",
                "swingpilot-agent/target/swingpilot-agent.jar"}) {
            Path path = Path.of(relative).toAbsolutePath().normalize();
            if (Files.isRegularFile(path)) {
                return path;
            }
        }
        Path built = buildFromClasspath();
        if (built != null) {
            extracted = built;
            return built;
        }
        throw new ToolError("swingpilot-agent.jar is not bundled with the MCP server; "
                + "set -Dswingpilot.agentJar=/path/to/swingpilot-agent.jar");
    }

    private static Path buildFromClasspath() throws IOException {
        String classpath = System.getProperty("java.class.path", "");
        for (String element : classpath.split(Pattern.quote(File.pathSeparator))) {
            if (element.isEmpty()) {
                continue;
            }
            Path entry = Path.of(element);
            if (Files.isDirectory(entry) && Files.isRegularFile(entry.resolve(AGENT_CLASS))) {
                return buildFromDirectory(entry);
            }
            if (Files.isRegularFile(entry)) {
                Path built = buildFromJar(entry);
                if (built != null) {
                    return built;
                }
            }
        }
        return null;
    }

    private static Path buildFromDirectory(Path classDir) throws IOException {
        Path pkg = classDir.resolve(PACKAGE);
        List<Path> files = new ArrayList<>();
        try (Stream<Path> root = Files.list(pkg)) {
            root.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".class"))
                    .forEach(files::add);
        }
        Path internal = pkg.resolve("internal");
        if (Files.isDirectory(internal)) {
            try (Stream<Path> nested = Files.walk(internal)) {
                nested.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().endsWith(".class"))
                        .forEach(files::add);
            }
        }
        Path temp = Files.createTempFile("swingpilot-agent-", ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(temp), manifest())) {
            for (Path file : files) {
                String name = classDir.relativize(file).toString().replace(File.separatorChar, '/');
                out.putNextEntry(new JarEntry(name));
                try (InputStream in = Files.newInputStream(file)) {
                    copy(in, out);
                }
                out.closeEntry();
            }
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
        temp.toFile().deleteOnExit();
        return temp;
    }

    private static Path buildFromJar(Path jarPath) throws IOException {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            if (jar.getEntry(AGENT_CLASS) == null) {
                return null;
            }
            Path temp = Files.createTempFile("swingpilot-agent-", ".jar");
            try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(temp), manifest())) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    String name = entry.getName();
                    boolean rootClass = name.startsWith(PACKAGE) && name.endsWith(".class")
                            && name.indexOf('/', PACKAGE.length()) < 0;
                    boolean internal = name.startsWith(PACKAGE + "internal/") && name.endsWith(".class");
                    if (!rootClass && !internal) {
                        continue;
                    }
                    out.putNextEntry(new JarEntry(name));
                    try (InputStream in = jar.getInputStream(entry)) {
                        copy(in, out);
                    }
                    out.closeEntry();
                }
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(temp);
                throw e;
            }
            temp.toFile().deleteOnExit();
            return temp;
        }
    }

    private static Manifest manifest() {
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.putValue("Premain-Class", AGENT_CLASS_NAME);
        attributes.putValue("Agent-Class", AGENT_CLASS_NAME);
        return manifest;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) >= 0) {
            out.write(buffer, 0, read);
        }
    }
}
