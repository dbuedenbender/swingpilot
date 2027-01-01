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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The agent and MCP server jars bundled in this plugin. They are built from the same Maven reactor and therefore
 * always have the plugin's version; goals can extract them where a separate process needs a jar file.
 */
final class BundledArtifacts {

    static final String AGENT_RESOURCE = "/META-INF/swingpilot/swingpilot-agent.jar";
    static final String MCP_RESOURCE = "/META-INF/swingpilot/swingpilot.jar";

    private BundledArtifacts() {
    }

    static InputStream openAgent() {
        return open(AGENT_RESOURCE);
    }

    static InputStream openMcp() {
        return open(MCP_RESOURCE);
    }

    static Path extractAgent(Path target) throws IOException {
        return extract(AGENT_RESOURCE, target);
    }

    static Path extractMcp(Path target) throws IOException {
        return extract(MCP_RESOURCE, target);
    }

    private static InputStream open(String resource) {
        InputStream in = BundledArtifacts.class.getResourceAsStream(resource);
        if (in == null) {
            throw new IllegalStateException("Missing bundled artifact " + resource);
        }
        return in;
    }

    private static Path extract(String resource, Path target) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (InputStream in = open(resource)) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }
}
