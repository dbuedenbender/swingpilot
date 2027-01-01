/*
 * Copyright 2026 SwingPilot contributors
 * Derived from FxPilot 1.1.1 (https://github.com/dbuedenbender/fxpilot), Copyright 2026 FxPilot contributors.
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
package io.github.dbuedenbender.swingpilot;

import io.github.dbuedenbender.swingpilot.internal.Json;
import io.github.dbuedenbender.swingpilot.internal.TokenFiles;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

/**
 * Token exchange and process registry for {@code swingpilot.token=auto}. The endpoint generates a random token
 * and writes it to {@code <dir>/<port>.token} (kept for existing setups), and writes a per-process registry
 * {@code <dir>/<pid>.json} with the bound port, main class, Java version, agent version, start time and token.
 * Both files are readable by the current user only: POSIX permissions {@code rw-------}, on Windows an ACL
 * with a single entry for the current user instead of the ACL inherited from the directory.
 * {@code swingpilot.tokenDir} / {@code SWINGPILOT_TOKEN_DIR} override the directory.
 *
 * <p>The directory itself comes from {@link TokenFiles}, which the MCP server uses as well.
 */
final class TokenFile {

    static final String AUTO = "auto";

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    private TokenFile() {
    }

    /** 32 random bytes as 64 hex characters (java.util.Base64 is Java 8). */
    static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        char[] out = new char[bytes.length * 2];
        for (int k = 0; k < bytes.length; k++) {
            out[2 * k] = HEX[(bytes[k] >> 4) & 0xF];
            out[2 * k + 1] = HEX[bytes[k] & 0xF];
        }
        return new String(out);
    }

    static Path path(int port) {
        return TokenFiles.file(port);
    }

    static Path write(int port, String token) throws IOException {
        return writePrivate(path(port), token, ".token-");
    }

    /** Writes the per-process registry file with the endpoint's current metadata. */
    static Path writeRegistry(int port, String token, String agentVersion) throws IOException {
        long pid = TokenFiles.currentPid();
        if (pid <= 0) {
            throw new IOException("cannot determine the process ID");
        }
        long startTime = ManagementFactory.getRuntimeMXBean().getStartTime();
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("pid", Long.valueOf(pid));
        entry.put("port", Integer.valueOf(port));
        entry.put("mainClass", mainClass());
        entry.put("javaVersion", System.getProperty("java.version", ""));
        entry.put("agentVersion", agentVersion == null ? "" : agentVersion);
        entry.put("startedAt", isoTime(startTime));
        entry.put("startTime", Long.valueOf(startTime));
        if (token != null && !token.isEmpty()) {
            entry.put("token", token);
        }
        return writePrivate(TokenFiles.registryFile(pid), Json.write(entry), ".registry-");
    }

    /**
     * Replaces the inherited ACL with one entry for the current user. Matters when {@code swingpilot.tokenDir}
     * points to a directory other users can read; a failure only warns, because the default directory under
     * {@code %LOCALAPPDATA%} is private anyway.
     */
    static void restrictAcl(Path file) {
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
            System.err.println("[swingpilot] could not restrict the ACL of the token file: " + e);
        }
    }

    private static Path writePrivate(Path file, String content, String tempPrefix) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), tempPrefix, ".tmp");
        try {
            if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"));
            } else {
                restrictAcl(temp);
            }
            Files.write(temp, content.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temp, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
        return file;
    }

    static void delete(int port) {
        try {
            Files.deleteIfExists(path(port));
        } catch (IOException e) {
            System.err.println("[swingpilot] could not delete token file: " + e);
        }
    }

    /**
     * Deletes the token file only when it still contains this server's token. A late shutdown hook of an old
     * JVM on the same port must not remove the token file of a newer instance.
     */
    static void deleteIfOwned(int port, String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        Path file = path(port);
        try {
            if (!Files.isRegularFile(file)) {
                return;
            }
            String stored = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
            if (MessageDigest.isEqual(stored.getBytes(StandardCharsets.UTF_8),
                    token.getBytes(StandardCharsets.UTF_8))) {
                Files.deleteIfExists(file);
            }
        } catch (IOException e) {
            System.err.println("[swingpilot] could not delete token file: " + e);
        }
    }

    /**
     * Deletes the registry file only when it still belongs to this process and port (and token, when both are
     * present). A late shutdown hook must not remove a newer registration in the same PID file.
     */
    static void deleteRegistryIfOwned(long pid, int port, String token) {
        if (pid <= 0) {
            return;
        }
        Path file = TokenFiles.registryFile(pid);
        try {
            if (!Files.isRegularFile(file)) {
                return;
            }
            Object parsed;
            try {
                parsed = Json.parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                Files.deleteIfExists(file);
                return;
            }
            if (!(parsed instanceof Map)) {
                Files.deleteIfExists(file);
                return;
            }
            Map<?, ?> m = (Map<?, ?>) parsed;
            Object storedPort = m.get("port");
            if (!(storedPort instanceof Number) || ((Number) storedPort).intValue() != port) {
                return;
            }
            Object storedToken = m.get("token");
            if (token != null && !token.isEmpty() && storedToken instanceof String
                    && !MessageDigest.isEqual(((String) storedToken).getBytes(StandardCharsets.UTF_8),
                    token.getBytes(StandardCharsets.UTF_8))) {
                return;
            }
            Files.deleteIfExists(file);
        } catch (IOException e) {
            System.err.println("[swingpilot] could not delete registry file: " + e);
        }
    }

    /** Main class (or jar Main-Class) from {@code sun.java.command}, without its arguments. */
    static String mainClass() {
        String command = System.getProperty("sun.java.command");
        if (Config.isBlank(command)) {
            return "";
        }
        String first = firstCommandToken(command.trim());
        if (first.isEmpty()) {
            return "";
        }
        String lower = first.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".jar")) {
            try {
                JarFile jar = new JarFile(first);
                try {
                    Manifest manifest = jar.getManifest();
                    if (manifest != null) {
                        String main = manifest.getMainAttributes().getValue("Main-Class");
                        if (!Config.isBlank(main)) {
                            return main.trim();
                        }
                    }
                } finally {
                    jar.close();
                }
            } catch (IOException | RuntimeException ignored) {
                // fall back to the jar name
            }
            String normalized = first.replace('\\', '/');
            int slash = normalized.lastIndexOf('/');
            return slash >= 0 ? normalized.substring(slash + 1) : normalized;
        }
        return first;
    }

    private static String firstCommandToken(String command) {
        if (command.isEmpty()) {
            return "";
        }
        if (command.charAt(0) == '"') {
            int end = command.indexOf('"', 1);
            return end > 1 ? command.substring(1, end) : command.substring(1);
        }
        int i = 0;
        while (i < command.length() && !Character.isWhitespace(command.charAt(i))) {
            i++;
        }
        return command.substring(0, i);
    }

    private static String isoTime(long millis) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(millis));
    }
}
