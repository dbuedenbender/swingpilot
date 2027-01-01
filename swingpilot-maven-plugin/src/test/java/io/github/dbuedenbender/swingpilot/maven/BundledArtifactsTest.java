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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarInputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BundledArtifactsTest {

    @Test
    void bundlesTheMatchingAgentAndMcpServerJars() throws Exception {
        String version = System.getProperty("swingpilot.version");
        assertNotNull(version, "swingpilot.version is set by surefire");
        assertEquals(version, manifestAttribute(BundledArtifacts.openAgent(), "Implementation-Version"));
        assertEquals(version, manifestAttribute(BundledArtifacts.openMcp(), "Implementation-Version"));
        assertEquals("io.github.dbuedenbender.swingpilot.SwingPilotAgent",
                manifestAttribute(BundledArtifacts.openAgent(), "Premain-Class"));
        assertEquals("io.github.dbuedenbender.swingpilot.mcp.SwingPilotMcpServer",
                manifestAttribute(BundledArtifacts.openMcp(), "Main-Class"));
    }

    @Test
    void extractsBundledJarsForChildProcesses(@TempDir Path temp) throws Exception {
        Path agent = BundledArtifacts.extractAgent(temp.resolve("nested/agent.jar"));
        Path mcp = BundledArtifacts.extractMcp(temp.resolve("mcp.jar"));
        assertTrue(Files.size(agent) > 1000);
        assertTrue(Files.size(mcp) > 1000);
        try (JarInputStream jar = new JarInputStream(Files.newInputStream(agent))) {
            assertNotNull(jar.getManifest());
        }
        try (JarInputStream jar = new JarInputStream(Files.newInputStream(mcp))) {
            assertNotNull(jar.getManifest());
        }
    }

    private static String manifestAttribute(InputStream in, String name) throws Exception {
        try (InputStream stream = in; JarInputStream jar = new JarInputStream(stream)) {
            Manifest manifest = jar.getManifest();
            assertNotNull(manifest);
            return manifest.getMainAttributes().getValue(name);
        }
    }

    @Test
    void openStreamsContainTheWholeJar() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = BundledArtifacts.openAgent()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                out.write(buffer, 0, read);
            }
        }
        assertTrue(out.size() > 1000);
        assertEquals('P', out.toByteArray()[0]);
        assertEquals('K', out.toByteArray()[1]);
    }
}
