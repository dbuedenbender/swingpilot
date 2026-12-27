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

import io.github.dbuedenbender.swingpilot.internal.TokenFiles;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Token exchange for {@code swingpilot.token=auto}: the endpoint generates a random token and writes it to
 * {@code <dir>/<port>.token}, where the MCP server reads it. The directory is per user
 * ({@code %LOCALAPPDATA%\SwingPilot\ports} on Windows, {@code ~/.swingpilot/ports} elsewhere), and the file
 * is readable by the current user only: POSIX permissions {@code rw-------}, on Windows an ACL with a single
 * entry for the current user instead of the ACL inherited from the directory. {@code swingpilot.tokenDir} /
 * {@code SWINGPILOT_TOKEN_DIR} override the directory.
 *
 * <p>The directory itself comes from {@link TokenFiles}, which the MCP server uses as well.
 */
final class TokenFile {

    static final String AUTO = "auto";

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();

    /** The lock is taken during application start and in a shutdown hook, so waiting for it has a limit. */
    static final long LOCK_WAIT_MS = 2000;
    private static final long LOCK_INTERVAL_MS = 50;
    private static final int MOVE_ATTEMPTS = 10;
    private static final Object LOCK_GUARD = new Object();

    private TokenFile() {
    }

    private interface LockedOperation {
        void run() throws IOException;
    }

    /**
     * Serializes writes and ownership-checked deletes across threads and processes, so the shutdown hook of an old
     * JVM cannot delete the token file a newer one just wrote. The lock file stays: deleting it would reopen the race.
     */
    private static void withLock(Path file, LockedOperation operation) throws IOException {
        synchronized (LOCK_GUARD) {
            FileChannel channel = lock(file.resolveSibling("." + file.getFileName() + ".lock"));
            try {
                operation.run();
            } finally {
                close(channel);
            }
        }
    }

    /** The locked channel (closing it releases the lock), or null when the lock was not to be had. */
    private static FileChannel lock(Path lockFile) {
        FileChannel channel = null;
        Object reason = "still held after " + LOCK_WAIT_MS + " ms";
        try {
            channel = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(LOCK_WAIT_MS);
            do {
                try {
                    if (channel.tryLock() != null) {
                        return channel;
                    }
                } catch (OverlappingFileLockException e) {
                    // held by a second copy of this class (another class loader) in the same JVM
                }
                Thread.sleep(LOCK_INTERVAL_MS);
            } while (System.nanoTime() - deadline < 0);
        } catch (IOException e) {
            reason = e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            reason = e;
        }
        close(channel);
        System.err.println("[swingpilot] continuing without the token file lock " + lockFile + ": " + reason);
        return null;
    }

    private static void close(FileChannel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (IOException e) {
                // nothing was written through it
            }
        }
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
        return write(port, token, new AtomicBoolean());
    }

    /** Writes nothing when {@code cancelled} is set by the time the lock is taken. */
    static Path write(int port, final String token, final AtomicBoolean cancelled) throws IOException {
        final Path file = path(port);
        Files.createDirectories(file.getParent());
        withLock(file, new LockedOperation() {
            @Override
            public void run() throws IOException {
                if (!cancelled.get()) {
                    replace(file, token);
                }
            }
        });
        return file;
    }

    private static void replace(Path file, String token) throws IOException {
        Path temp = Files.createTempFile(file.getParent(), ".token-", ".tmp");
        try {
            if (file.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"));
            } else {
                restrictAcl(temp);
            }
            Files.write(temp, token.getBytes(StandardCharsets.UTF_8));
            move(temp, file);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** On Windows the replace fails while another process (virus scanner, a client) has the old file open. */
    private static void move(Path temp, Path file) throws IOException {
        for (int attempt = 1; ; attempt++) {
            try {
                Files.move(temp, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return;
            } catch (java.nio.file.AccessDeniedException e) {
                if (attempt == MOVE_ATTEMPTS) {
                    throw e;
                }
                try {
                    Thread.sleep(LOCK_INTERVAL_MS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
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
    static void deleteIfOwned(int port, final String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        final Path file = path(port);
        if (!Files.isDirectory(file.getParent())) {
            return;
        }
        try {
            withLock(file, new LockedOperation() {
                @Override
                public void run() throws IOException {
                    if (!Files.isRegularFile(file)) {
                        return;
                    }
                    String stored = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
                    if (MessageDigest.isEqual(stored.getBytes(StandardCharsets.UTF_8),
                            token.getBytes(StandardCharsets.UTF_8))) {
                        Files.deleteIfExists(file);
                    }
                }
            });
        } catch (IOException e) {
            System.err.println("[swingpilot] could not delete token file: " + e);
        }
    }
}
