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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Remembers which client configuration files and folders were created by {@code swingpilot:setup}, so
 * {@code swingpilot:uninstall} can remove them again without touching files or folders that existed before.
 */
final class SetupState {

    private final Map<String, String> createdFiles = new LinkedHashMap<String, String>();
    private final List<String> createdDirectories = new ArrayList<String>();

    static SetupState load(Path file) throws IOException {
        SetupState state = new SetupState();
        if (!Files.isRegularFile(file)) {
            return state;
        }
        String text = FileOps.readUtf8(file);
        if (text.trim().isEmpty()) {
            return state;
        }
        Object parsed;
        try {
            parsed = Json.parse(text);
        } catch (RuntimeException e) {
            throw new IOException("Cannot read setup state " + file + ": " + e.getMessage(), e);
        }
        if (!(parsed instanceof Map)) {
            throw new IOException("Cannot read setup state " + file + ": expected a JSON object");
        }
        Map<?, ?> root = (Map<?, ?>) parsed;
        Object files = root.get("createdFiles");
        if (files != null && !(files instanceof Map)) {
            throw new IOException("Cannot read setup state " + file + ": createdFiles is not an object");
        }
        if (files instanceof Map) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) files).entrySet()) {
                if (entry.getValue() instanceof String) {
                    state.createdFiles.put(String.valueOf(entry.getKey()), (String) entry.getValue());
                }
            }
        }
        Object directories = root.get("createdDirectories");
        if (directories != null && !(directories instanceof List)) {
            throw new IOException("Cannot read setup state " + file + ": createdDirectories is not a list");
        }
        if (directories instanceof List) {
            for (Object item : (List<?>) directories) {
                if (item instanceof String) {
                    state.createdDirectories.add((String) item);
                }
            }
        }
        return state;
    }

    boolean isEmpty() {
        return createdFiles.isEmpty() && createdDirectories.isEmpty();
    }

    boolean hasCreatedFiles() {
        return !createdFiles.isEmpty();
    }

    boolean wasCreated(MavenClient client, Path path) {
        String recorded = createdFiles.get(client.key());
        return recorded != null && samePath(Paths.get(recorded), path);
    }

    boolean hasRecordFor(MavenClient client) {
        return createdFiles.containsKey(client.key());
    }

    void markCreatedFile(MavenClient client, Path path) {
        createdFiles.put(client.key(), normalize(path));
    }

    void removeCreatedFile(MavenClient client) {
        createdFiles.remove(client.key());
    }

    void addCreatedDirectory(Path directory) {
        String value = normalize(directory);
        if (!createdDirectories.contains(value)) {
            createdDirectories.add(value);
        }
    }

    List<Path> createdDirectories() {
        List<Path> paths = new ArrayList<Path>();
        for (String value : createdDirectories) {
            paths.add(Paths.get(value));
        }
        return paths;
    }

    void removeCreatedDirectory(Path directory) {
        String value = normalize(directory);
        Iterator<String> it = createdDirectories.iterator();
        while (it.hasNext()) {
            if (samePath(Paths.get(it.next()), Paths.get(value))) {
                it.remove();
            }
        }
    }

    void save(Path file) throws IOException {
        if (isEmpty()) {
            Files.deleteIfExists(file);
            return;
        }
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        if (!createdFiles.isEmpty()) {
            Map<String, Object> files = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, String> entry : createdFiles.entrySet()) {
                files.put(entry.getKey(), entry.getValue());
            }
            root.put("createdFiles", files);
        }
        if (!createdDirectories.isEmpty()) {
            List<Object> directories = new ArrayList<Object>();
            directories.addAll(createdDirectories);
            root.put("createdDirectories", directories);
        }
        FileOps.writeWithoutBackup(file, Json.writePretty(root) + "\n");
    }

    private static String normalize(Path path) {
        return path.toAbsolutePath().normalize().toString();
    }

    private static boolean samePath(Path left, Path right) {
        return normalPath(left).equals(normalPath(right));
    }

    private static Path normalPath(Path path) {
        return path.toAbsolutePath().normalize();
    }
}
