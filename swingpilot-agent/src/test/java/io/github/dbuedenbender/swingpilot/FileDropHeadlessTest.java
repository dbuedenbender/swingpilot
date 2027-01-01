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
import org.junit.After;
import org.junit.Test;

import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeNoException;

/** File drop path resolution, working directory confinement and the javaFileListFlavor transferable. */
public class FileDropHeadlessTest {

    private final List<Path> cleanup = new ArrayList<>();

    @After
    public void clean() throws IOException {
        Policy.setDangerousAllowed(false);
        for (int i = cleanup.size() - 1; i >= 0; i--) {
            Path path = cleanup.get(i);
            if (Files.exists(path) || Files.isSymbolicLink(path)) {
                Files.deleteIfExists(path);
            }
        }
        cleanup.clear();
    }

    private static Map<String, String> params(String... pairs) {
        Map<String, String> p = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            p.put(pairs[i], pairs[i + 1]);
        }
        return p;
    }

    private Path insideDir() throws IOException {
        Path cwd = Paths.get("").toAbsolutePath();
        Path dir = Files.createTempDirectory(cwd, "swingpilot-filedrop-");
        cleanup.add(dir);
        return dir;
    }

    private Path file(Path dir, String name) throws IOException {
        Path file = dir.resolve(name);
        Files.write(file, ("content of " + name).getBytes(StandardCharsets.UTF_8));
        cleanup.add(file);
        return file;
    }

    private Path outsideFile() throws IOException {
        Path dir = Files.createTempDirectory("swingpilot-outside-");
        cleanup.add(dir);
        Path file = dir.resolve("outside.txt");
        Files.write(file, "outside".getBytes(StandardCharsets.UTF_8));
        cleanup.add(file);
        assertFalse("temp file must be outside the working directory", file.toRealPath().startsWith(
                FileDrag.workingDirectory()));
        return file;
    }

    private static SwingPilotException fails(String raw) {
        try {
            FileDrag.resolve(raw);
            fail("expected an error for " + raw);
            return null;
        } catch (SwingPilotException e) {
            return e;
        }
    }

    @Test
    public void resolvesOneAndSeveralFilesInsideTheWorkingDirectory() throws Exception {
        Path dir = insideDir();
        Path one = file(dir, "one.txt");
        Path two = file(dir, "two file.txt");

        List<File> single = FileDrag.resolve(one.toString());
        assertEquals(1, single.size());
        assertEquals(one.toRealPath().toFile(), single.get(0));

        List<File> severalJson = FileDrag.resolve(Json.write(Arrays.asList(one.toString(), two.toString())));
        assertEquals(2, severalJson.size());
        assertEquals(one.toRealPath().toFile(), severalJson.get(0));
        assertEquals(two.toRealPath().toFile(), severalJson.get(1));

        List<File> severalLines = FileDrag.resolve(one.toString() + "\n" + two.toString());
        assertEquals(severalJson, severalLines);

        List<File> fromParams = FileDrag.resolve(params("files", "[" + Json.write(one.toString()) + "]"));
        assertEquals(1, fromParams.size());
    }

    @Test
    public void missingFilesAndDirectoriesAreRejectedBeforeTheDrop() throws Exception {
        Path dir = insideDir();
        Path missing = dir.resolve("missing.txt");
        SwingPilotException notFound = fails(Json.write(Arrays.asList(missing.toString())));
        assertEquals(404, notFound.status);
        assertEquals(Codes.FILE_NOT_FOUND, notFound.code);

        Path folder = Files.createTempDirectory(dir, "folder");
        cleanup.add(folder);
        SwingPilotException directory = fails(folder.toString());
        assertEquals(400, directory.status);
        assertEquals(Codes.INVALID_VALUE, directory.code);

        assertEquals(Codes.BAD_REQUEST, fails("").code);
        assertEquals(Codes.BAD_REQUEST, fails("[]").code);
        assertEquals(Codes.FILE_NOT_FOUND, fails("{}").code);
        assertEquals(Codes.INVALID_VALUE, fails("[not json").code);
        assertEquals(Codes.INVALID_VALUE, fails("[1]").code);
        assertEquals(Codes.INVALID_VALUE, fails("[\"\"]").code);
    }

    @Test
    public void pathsOutsideTheWorkingDirectoryNeedDangerous() throws Exception {
        Path outside = outsideFile();
        SwingPilotException blocked = fails(outside.toString());
        assertEquals(403, blocked.status);
        assertEquals(Codes.DANGEROUS_DISABLED, blocked.code);
        assertTrue(blocked.getMessage(), blocked.getMessage().contains("working directory"));
        assertFalse(blocked.details.isEmpty());
        assertEquals(Boolean.FALSE, blocked.details.get("executed"));

        Policy.setDangerousAllowed(true);
        List<File> allowed = FileDrag.resolve(outside.toString());
        assertEquals(1, allowed.size());
        assertEquals(outside.toRealPath().toFile(), allowed.get(0));
    }

    @Test
    public void symlinkInsideTheWorkingDirectoryIsResolvedAndCannotEscape() throws Exception {
        Path dir = insideDir();
        Path outside = outsideFile();
        Path link = dir.resolve("link.txt");
        try {
            Files.createSymbolicLink(link, outside);
        } catch (UnsupportedOperationException e) {
            assumeNoException("symbolic links are not supported", e);
        } catch (IOException e) {
            assumeNoException("symbolic links cannot be created here", e);
        } catch (SecurityException e) {
            assumeNoException("symbolic links are not permitted here", e);
        }
        cleanup.add(link);
        SwingPilotException blocked = fails(link.toString());
        assertEquals(403, blocked.status);
        assertEquals(Codes.DANGEROUS_DISABLED, blocked.code);

        Path inside = file(dir, "target.txt");
        Path insideLink = dir.resolve("inside-link.txt");
        try {
            Files.createSymbolicLink(insideLink, inside);
        } catch (IOException e) {
            assumeNoException("symbolic links cannot be created here", e);
        }
        cleanup.add(insideLink);
        List<File> allowed = FileDrag.resolve(insideLink.toString());
        assertEquals(1, allowed.size());
        assertEquals(inside.toRealPath().toFile(), allowed.get(0));
    }

    @Test
    public void transferableOffersOnlyTheFileListFlavor() throws Exception {
        Path dir = insideDir();
        Path one = file(dir, "one.txt");
        Path two = file(dir, "two.txt");
        List<File> files = FileDrag.resolve(one + "\n" + two);
        FileDrag.FileListTransferable transferable = (FileDrag.FileListTransferable) FileDrag.transferable(files);
        DataFlavor[] flavors = transferable.getTransferDataFlavors();
        assertEquals(1, flavors.length);
        assertEquals(DataFlavor.javaFileListFlavor, flavors[0]);
        assertTrue(transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor));
        assertFalse(transferable.isDataFlavorSupported(DataFlavor.stringFlavor));
        Object data = transferable.getTransferData(DataFlavor.javaFileListFlavor);
        assertTrue(data instanceof List);
        assertEquals(files, data);
        assertEquals(2, transferable.files().size());
        try {
            transferable.getTransferData(DataFlavor.stringFlavor);
            fail("expected unsupported flavor");
        } catch (java.awt.datatransfer.UnsupportedFlavorException expected) {
            // only javaFileListFlavor is offered
        }
    }

    @Test
    public void dragValidationRejectsFilesWithMissingDestinationOrMixedSource() throws Exception {
        Path dir = insideDir();
        Path one = file(dir, "one.txt");
        String list = Json.write(Arrays.asList(one.toString()));
        try {
            Operations.get("drag").handler.apply(params("files", list));
            fail("target is required");
        } catch (SwingPilotException e) {
            assertEquals(Codes.BAD_REQUEST, e.code);
        }
        try {
            Operations.get("drag").handler.apply(params("files", list, "source", "slider", "target", "target"));
            fail("source and files are exclusive");
        } catch (SwingPilotException e) {
            assertEquals(Codes.INVALID_VALUE, e.code);
        }
    }
}
