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
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Safe file operations for client configuration files and the installed MCP server jar. */
final class FileOps {

    private FileOps() {
    }

    static String readUtf8(Path path) throws IOException {
        String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        return !text.isEmpty() && text.charAt(0) == '\uFEFF' ? text.substring(1) : text;
    }

    /** Writes a file atomically, saving an existing file as {@code <name>.bak} first. */
    static void writeWithBackup(Path path, String content) throws IOException {
        write(path, content.getBytes(StandardCharsets.UTF_8), true);
    }

    /** Writes a file atomically without a backup. */
    static void writeWithoutBackup(Path path, String content) throws IOException {
        write(path, content.getBytes(StandardCharsets.UTF_8), false);
    }

    /** Writes bytes atomically without a backup. */
    static void writeBytes(Path path, byte[] content) throws IOException {
        write(path, content, false);
    }

    private static void write(Path path, byte[] content, boolean backup) throws IOException {
        Path target = path.toAbsolutePath().normalize();
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        boolean existed = Files.exists(target);
        if (backup && existed && Files.isRegularFile(target)) {
            Files.copy(target, target.resolveSibling(target.getFileName().toString() + ".bak"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        Path temp = Files.createTempFile(parent, ".swingpilot-", ".tmp");
        try {
            Files.write(temp, content);
            if (existed) {
                copyPermissions(target, temp);
            }
            try {
                Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // keep the original error
            }
            throw e;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static void copyPermissions(Path source, Path target) {
        try {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(source);
            Files.setPosixFilePermissions(target, permissions);
        } catch (IOException | UnsupportedOperationException ignored) {
            // non-POSIX file system (Windows)
        }
    }

    static void deleteIfExists(Path path) throws IOException {
        Files.deleteIfExists(path);
    }

    /** Returns the directories on the way to {@code directory} that do not exist yet, top-down. */
    static List<Path> missingDirectories(Path directory) {
        List<Path> missing = new ArrayList<Path>();
        if (directory == null) {
            return missing;
        }
        Path current = directory.toAbsolutePath().normalize();
        while (current != null && !Files.exists(current)) {
            missing.add(current);
            current = current.getParent();
        }
        Collections.reverse(missing);
        return missing;
    }

    static boolean isEmptyDirectory(Path directory) {
        if (directory == null || !Files.isDirectory(directory)) {
            return false;
        }
        try {
            java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(directory);
            try {
                return !stream.iterator().hasNext();
            } finally {
                stream.close();
            }
        } catch (IOException e) {
            return false;
        }
    }

    /** Orders paths deepest first, so child directories are removed before their parents. */
    static Comparator<Path> deepestFirst() {
        return new Comparator<Path>() {
            @Override
            public int compare(Path left, Path right) {
                int leftDepth = left.getNameCount();
                int rightDepth = right.getNameCount();
                if (leftDepth != rightDepth) {
                    return rightDepth - leftDepth;
                }
                return right.toString().compareTo(left.toString());
            }
        };
    }

}
