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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttachConfigTest {

    private static final String[] PROPERTIES = {"swingpilot.readonly", "swingpilot.dangerous",
            "swingpilot.strictSelectors", "swingpilot.clickMode", "swingpilot.hoverMode",
            "swingpilot.hotreload", "swingpilot.hotreloadFolders",
            "swingpilot.deny", "swingpilot.notes", "swingpilot.auditFile"};

    @BeforeEach
    void resetPolicy() {
        ToolPolicy.configure(false);
    }

    @AfterEach
    void cleanup() {
        ToolPolicy.configure(false);
        for (String property : PROPERTIES) {
            System.clearProperty(property);
        }
    }

    @Test
    void defaultsToReadOnlyAndPassesAllSettings() throws Exception {
        Map<String, Object> defaults = AttachConfig.settings();
        assertEquals("true", defaults.get("readonly"));
        assertEquals("false", defaults.get("dangerous"));
        assertFalse(defaults.containsKey("deny"));
        assertFalse(defaults.containsKey("hotreload"), "hot reload must stay off unless explicitly configured");

        System.setProperty("swingpilot.strictSelectors", "true");
        System.setProperty("swingpilot.clickMode", "fire");
        System.setProperty("swingpilot.hoverMode", "mouse");
        System.setProperty("swingpilot.hotreload", "true");
        System.setProperty("swingpilot.hotreloadFolders", "target/classes,lib/target/classes");
        System.setProperty("swingpilot.deny", "text=Exit,postButton");
        System.setProperty("swingpilot.notes", "Read only test system");
        System.setProperty("swingpilot.auditFile", "test-audit.jsonl");
        Map<String, Object> configured = AttachConfig.settings();
        assertEquals("true", configured.get("strictSelectors"));
        assertEquals("fire", configured.get("clickMode"));
        assertEquals("mouse", configured.get("hoverMode"));
        assertEquals("true", configured.get("hotreload"));
        assertEquals("target/classes,lib/target/classes", configured.get("hotreloadFolders"));
        assertEquals("text=Exit,postButton", configured.get("deny"));
        assertEquals("Read only test system", configured.get("notes"));
        assertEquals("test-audit.jsonl", configured.get("auditFile"));

        ToolPolicy.configure(true);
        Map<String, Object> allowed = AttachConfig.settings();
        assertEquals("false", allowed.get("readonly"));
        assertEquals("true", allowed.get("dangerous"));
    }

    @Test
    void writesAnOwnerOnlyJsonFile() throws Exception {
        System.setProperty("swingpilot.deny", "text=Exit,postButton");
        Path file = AttachConfig.write();
        try {
            assertTrue(Files.exists(file));
            Map<?, ?> parsed = (Map<?, ?>) Json.parse(
                    new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            assertEquals("true", parsed.get("readonly"));
            assertEquals("text=Exit,postButton", parsed.get("deny"));
            if (Files.getFileStore(file).supportsFileAttributeView("posix")) {
                Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(file);
                assertTrue(permissions.contains(PosixFilePermission.OWNER_READ));
                assertFalse(permissions.contains(PosixFilePermission.GROUP_READ));
                assertFalse(permissions.contains(PosixFilePermission.OTHERS_READ));
            }
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void readonlyCanBeAllowedExplicitly() {
        System.setProperty("swingpilot.readonly", "false");
        assertEquals("false", AttachConfig.settings().get("readonly"));
    }
}
