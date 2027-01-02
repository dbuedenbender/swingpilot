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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Creates the owner-only JSON settings file handed to {@code SwingPilotAgent} while attaching. The agent reads
 * and deletes it; attaching prefers {@code readonly=true} unless the developer explicitly allows actions in the
 * MCP server configuration ({@code SWINGPILOT_READONLY=false} or {@code SWINGPILOT_DANGEROUS=true}). Hot reload
 * stays off unless the developer explicitly sets {@code SWINGPILOT_HOTRELOAD=true}; it is never enabled by a tool
 * call and read-only attach still rejects it.
 */
final class AttachConfig {

    private AttachConfig() {
    }

    static Path write() throws IOException {
        Map<String, Object> settings = settings();
        Path file = Files.createTempFile("swingpilot-attach-", ".json");
        try {
            if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
            } else {
                restrictAcl(file);
            }
            Files.write(file, Json.write(settings).getBytes(StandardCharsets.UTF_8));
            return file;
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(file);
            throw e;
        }
    }

    static Map<String, Object> settings() {
        Map<String, Object> settings = new LinkedHashMap<>();
        boolean developerAllowsActions = ToolPolicy.dangerousAllowed();
        String dangerous = setting("swingpilot.dangerous", "SWINGPILOT_DANGEROUS");
        if (dangerous == null) {
            dangerous = developerAllowsActions ? "true" : "false";
        }
        String readonly = setting("swingpilot.readonly", "SWINGPILOT_READONLY");
        if (readonly == null) {
            readonly = developerAllowsActions ? "false" : "true";
        }
        settings.put("readonly", readonly);
        settings.put("dangerous", dangerous);
        putIfPresent(settings, "strictSelectors", setting("swingpilot.strictSelectors", "SWINGPILOT_STRICT"));
        putIfPresent(settings, "clickMode", setting("swingpilot.clickMode", "SWINGPILOT_CLICK_MODE"));
        putIfPresent(settings, "hoverMode", setting("swingpilot.hoverMode", "SWINGPILOT_HOVER_MODE"));
        putIfPresent(settings, "hotreload", setting("swingpilot.hotreload", "SWINGPILOT_HOTRELOAD"));
        putIfPresent(settings, "hotreloadFolders", setting("swingpilot.hotreloadFolders",
                "SWINGPILOT_HOTRELOAD_FOLDERS"));
        putIfPresent(settings, "deny", setting("swingpilot.deny", "SWINGPILOT_DENY"));
        putIfPresent(settings, "notes", setting("swingpilot.notes", "SWINGPILOT_NOTES"));
        putIfPresent(settings, "auditFile", setting("swingpilot.auditFile", "SWINGPILOT_AUDIT_FILE"));
        return settings;
    }

    private static void putIfPresent(Map<String, Object> settings, String key, String value) {
        if (value != null) {
            settings.put(key, value);
        }
    }

    private static String setting(String property, String environment) {
        String value = System.getProperty(property);
        if (value == null) {
            value = System.getenv(environment);
        }
        return value == null || value.trim().isEmpty() ? null : value;
    }

    private static void restrictAcl(Path file) {
        AclFileAttributeView view = Files.getFileAttributeView(file, AclFileAttributeView.class);
        if (view == null) {
            return;
        }
        try {
            UserPrincipal user = file.getFileSystem().getUserPrincipalLookupService()
                    .lookupPrincipalByName(System.getProperty("user.name"));
            AclEntry entry = AclEntry.newBuilder()
                    .setType(AclEntryType.ALLOW)
                    .setPrincipal(user)
                    .setPermissions(java.util.EnumSet.allOf(AclEntryPermission.class))
                    .build();
            view.setAcl(java.util.Collections.singletonList(entry));
        } catch (IOException | RuntimeException e) {
            System.err.println("[swingpilot] could not restrict the ACL of the attach config file: " + e);
        }
    }
}
