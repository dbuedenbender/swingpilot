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
package io.github.dbuedenbender.swingpilot;

import io.github.dbuedenbender.swingpilot.internal.Json;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Local files offered to a drop target as {@link DataFlavor#javaFileListFlavor}. Paths are resolved (symbolic
 * links included) before they are checked, and only regular files inside the application working directory are
 * allowed unless the endpoint was started with {@code dangerous=true}.
 */
final class FileDrag {

    private static final String[] PARAMETERS = {"files", "sourceFiles", "sourcePaths", "paths"};

    private FileDrag() {
    }

    /** The raw file list parameter, or null when the request is a component drag. */
    static String raw(Map<String, String> p) {
        for (String name : PARAMETERS) {
            if (Params.has(p, name)) {
                return p.get(name);
            }
        }
        return null;
    }

    static List<File> resolve(Map<String, String> p) {
        return resolve(raw(p));
    }

    /** Parses one path or a JSON/newline list of paths and validates every file before any drop event runs. */
    static List<File> resolve(String raw) {
        List<String> entries = parse(raw);
        Path cwd = workingDirectory();
        List<File> files = new ArrayList<>();
        for (String entry : entries) {
            Path given;
            try {
                given = Paths.get(entry);
            } catch (InvalidPathException e) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE,
                        "invalid file path '" + entry + "': " + e.getMessage());
            }
            if (!Files.exists(given)) {
                throw new SwingPilotException(404, Codes.FILE_NOT_FOUND, "file does not exist: " + entry);
            }
            Path real;
            try {
                real = given.toRealPath();
            } catch (IOException e) {
                throw new SwingPilotException(404, Codes.FILE_NOT_FOUND,
                        "cannot resolve file '" + entry + "': " + e.getMessage());
            }
            if (!Files.isRegularFile(real)) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "not a regular file: " + entry);
            }
            if (!Policy.dangerousAllowed() && !real.startsWith(cwd)) {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("executed", Boolean.FALSE);
                details.put("file", real.toString());
                details.put("workingDirectory", cwd.toString());
                details.put("hint", "Only files inside the application working directory can be dropped unless "
                        + "the endpoint runs with swingpilot.dangerous=true.");
                throw new SwingPilotException(403, Codes.DANGEROUS_DISABLED,
                        "file '" + real + "' is outside the working directory " + cwd
                                + " (swingpilot.dangerous=false)", details);
            }
            files.add(real.toFile());
        }
        return files;
    }

    static Path workingDirectory() {
        try {
            return Paths.get("").toAbsolutePath().toRealPath();
        } catch (IOException e) {
            return Paths.get("").toAbsolutePath().normalize();
        }
    }

    private static List<String> parse(String raw) {
        String text = raw == null ? "" : raw.trim();
        if (text.isEmpty()) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "parameter 'files' is required");
        }
        List<String> entries = new ArrayList<>();
        if (text.startsWith("[")) {
            Object parsed;
            try {
                parsed = Json.parse(text);
            } catch (Json.ParseException e) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE,
                        "files must be a JSON array of paths: " + e.getMessage());
            }
            if (!(parsed instanceof List)) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "files must be a JSON array of paths");
            }
            for (Object item : (List<?>) parsed) {
                if (!(item instanceof String)) {
                    throw new SwingPilotException(400, Codes.INVALID_VALUE, "files must contain path strings");
                }
                entries.add((String) item);
            }
        } else if (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            for (String line : text.split("\\r?\\n")) {
                entries.add(line.trim());
            }
        } else {
            entries.add(text);
        }
        if (entries.isEmpty()) {
            throw new SwingPilotException(400, Codes.BAD_REQUEST, "files must name at least one file");
        }
        for (String entry : entries) {
            if (entry == null || entry.trim().isEmpty()) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "files must not contain an empty path");
            }
        }
        return entries;
    }

    static Transferable transferable(List<File> files) {
        return new FileListTransferable(files);
    }

    static List<String> paths(List<File> files) {
        List<String> paths = new ArrayList<>();
        for (File file : files) {
            paths.add(file.getAbsolutePath());
        }
        return paths;
    }

    /** A transferable that offers the selected local files as {@code javaFileListFlavor}. */
    static final class FileListTransferable implements Transferable {
        private static final DataFlavor[] FLAVORS = {DataFlavor.javaFileListFlavor};
        private final List<File> files;

        FileListTransferable(List<File> files) {
            this.files = Collections.unmodifiableList(new ArrayList<File>(files));
        }

        List<File> files() {
            return files;
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return FLAVORS.clone();
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor flavor) {
            return DataFlavor.javaFileListFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) {
                throw new UnsupportedFlavorException(flavor);
            }
            return new ArrayList<File>(files);
        }
    }
}
