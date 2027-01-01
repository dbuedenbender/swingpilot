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
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.TransferHandler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeNoException;

/**
 * File drops: one and several files inside the working directory arrive as javaFileListFlavor, missing files and
 * paths outside the working directory (also through a symbolic link) are rejected before any drop event runs.
 */
@Category(UiTest.class)
public class FileDropUiTest {

    private static JFrame frame;
    private static FileTarget target;
    private static FileTarget reject;
    private final List<Path> cleanup = new ArrayList<>();

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("File Drop UI Test");
                JPanel content = new JPanel(null);
                content.setName("fileDropRoot");
                target = new FileTarget(false);
                target.setName("fileDropTarget");
                target.setBounds(20, 20, 220, 120);
                content.add(target);
                reject = new FileTarget(true);
                reject.setName("fileDropReject");
                reject.setBounds(20, 160, 220, 80);
                content.add(reject);
                frame.setContentPane(content);
                frame.setSize(280, 300);
                frame.setVisible(true);
                frame.validate();
            }
        });
    }

    @AfterClass
    public static void close() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                if (frame != null) {
                    frame.dispose();
                }
            }
        });
    }

    @Before
    public void start() throws Exception {
        SwingPilotServer.start(0, "none");
        target.reset();
        reject.reset();
    }

    @After
    public void stop() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                DenyList.setDenyPatterns(Collections.<String>emptyList());
            }
        });
        SwingPilotServer.stop();
        Policy.setDangerousAllowed(false);
        for (int i = cleanup.size() - 1; i >= 0; i--) {
            Path path = cleanup.get(i);
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // temp test files; best effort cleanup
            }
        }
        cleanup.clear();
    }

    private static String q(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Path insideDir() throws IOException {
        Path dir = Files.createTempDirectory(Paths.get("").toAbsolutePath(), "swingpilot-ui-filedrop-");
        cleanup.add(dir);
        return dir;
    }

    private Path file(Path dir, String name) throws IOException {
        Path file = dir.resolve(name);
        Files.write(file, ("content " + name).getBytes(StandardCharsets.UTF_8));
        cleanup.add(file);
        return file;
    }

    private Path outsideFile() throws IOException {
        Path dir = Files.createTempDirectory("swingpilot-ui-outside-");
        cleanup.add(dir);
        Path file = dir.resolve("outside.txt");
        Files.write(file, "outside".getBytes(StandardCharsets.UTF_8));
        cleanup.add(file);
        return file;
    }

    private static Map<?, ?> dragFiles(List<Path> files, String target, String extra) throws Exception {
        StringBuilder form = new StringBuilder();
        form.append("files=").append(q(Json.write(files))).append("&target=").append(target);
        if (extra != null) {
            form.append('&').append(extra);
        }
        RawHttp r = RawHttp.post("/drag", form.toString(), "X-SwingPilot-Client: test");
        assertEquals(form + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    @Test
    public void dropsOneAndSeveralFilesAsJavaFileListFlavor() throws Exception {
        Path dir = insideDir();
        Path one = file(dir, "one.txt");
        Path two = file(dir, "two.txt");

        Map<?, ?> single = dragFiles(Arrays.asList(one), "fileDropTarget", "targetX=40&targetY=50");
        assertEquals(Boolean.TRUE, single.get("transfer"));
        assertEquals(Boolean.TRUE, single.get("accepted"));
        assertEquals(Boolean.FALSE, single.get("rejected"));
        assertEquals("copy", single.get("requestedAction"));
        assertEquals("copy", single.get("action"));
        assertEquals("fileDropTarget", ((Map<?, ?>) single.get("target")).get("name"));
        assertEquals(1, ((List<?>) single.get("files")).size());
        assertEquals(one.toRealPath().toString(), ((List<?>) single.get("files")).get(0));
        assertEquals(1, target.imported.size());
        assertEquals(Arrays.asList(one.toRealPath().toFile()), target.imported.get(0));
        assertTrue(target.importedFlavors.get(0), target.importedFlavors.get(0).contains("java-file-list"));
        assertEquals(new java.awt.Point(40, 50), target.lastDropPoint);
        assertEquals(TransferHandler.COPY, target.lastDropAction);
        assertTrue(target.events.contains("drop"));
        assertTrue(target.canImportCalls > 0);

        target.reset();
        Map<?, ?> several = dragFiles(Arrays.asList(one, two), "fileDropTarget", null);
        assertEquals(Boolean.TRUE, several.get("accepted"));
        assertEquals(2, ((List<?>) several.get("files")).size());
        assertEquals(1, target.imported.size());
        assertEquals(Arrays.asList(one.toRealPath().toFile(), two.toRealPath().toFile()),
                target.imported.get(0));
    }

    @Test
    public void missingFileIsRejectedBeforeAnyDropEvent() throws Exception {
        Path dir = insideDir();
        Path missing = dir.resolve("missing.txt");
        RawHttp r = RawHttp.post("/drag",
                "files=" + q(Json.write(Arrays.asList(missing))) + "&target=fileDropTarget",
                "X-SwingPilot-Client: test");
        assertTrue(r.toString(), r.hasCode("FILE_NOT_FOUND"));
        assertEquals(0, target.canImportCalls);
        assertEquals(0, target.importCalls);
        assertTrue(target.events.isEmpty());
        assertEquals(0, reject.canImportCalls);
    }

    @Test
    public void outsidePathAndSymlinkEscapeAreRejectedUnlessDangerous() throws Exception {
        Path outside = outsideFile();
        RawHttp blocked = RawHttp.post("/drag",
                "files=" + q(Json.write(Arrays.asList(outside))) + "&target=fileDropTarget",
                "X-SwingPilot-Client: test");
        assertTrue(blocked.toString(), blocked.hasCode("DANGEROUS_DISABLED"));
        assertEquals(0, target.canImportCalls);
        assertEquals(0, target.importCalls);

        Path dir = insideDir();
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
        RawHttp viaLink = RawHttp.post("/drag",
                "files=" + q(Json.write(Arrays.asList(link))) + "&target=fileDropTarget",
                "X-SwingPilot-Client: test");
        assertTrue(viaLink.toString(), viaLink.hasCode("DANGEROUS_DISABLED"));
        assertEquals(0, target.canImportCalls);
        assertEquals(0, target.importCalls);

        Policy.setDangerousAllowed(true);
        Map<?, ?> allowed = dragFiles(Arrays.asList(outside), "fileDropTarget", null);
        assertEquals(Boolean.TRUE, allowed.get("accepted"));
        assertEquals(1, target.imported.size());
        assertEquals(Arrays.asList(outside.toRealPath().toFile()), target.imported.get(0));
        Policy.setDangerousAllowed(false);
    }

    @Test
    public void rejectedTargetReportsReasonAndMoveIsUnsupported() throws Exception {
        Path dir = insideDir();
        Path one = file(dir, "one.txt");
        Map<?, ?> rejected = dragFiles(Arrays.asList(one), "fileDropReject", null);
        assertEquals(Boolean.TRUE, rejected.get("transfer"));
        assertEquals(Boolean.FALSE, rejected.get("accepted"));
        assertEquals(Boolean.TRUE, rejected.get("rejected"));
        assertEquals("none", rejected.get("action"));
        assertTrue(String.valueOf(rejected.get("reason")).contains("rejected"));
        assertEquals(0, target.canImportCalls);
        assertTrue(reject.canImportCalls > 0);

        RawHttp move = RawHttp.post("/drag",
                "files=" + q(Json.write(Arrays.asList(one))) + "&target=fileDropTarget&action=move",
                "X-SwingPilot-Client: test");
        assertTrue(move.toString(), move.hasCode("UNSUPPORTED_ACTION"));
        assertEquals(0, target.canImportCalls);
    }

    private static void setDeny(final String... patterns) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                DenyList.setDenyPatterns(Arrays.asList(patterns));
            }
        });
    }

    @Test
    public void deniedTargetAndParentAreRejectedBeforeAnyDropEvent() throws Exception {
        Path dir = insideDir();
        Path one = file(dir, "one.txt");
        String form = "files=" + q(Json.write(Arrays.asList(one))) + "&target=fileDropTarget";

        setDeny("fileDropTarget");
        RawHttp denied = RawHttp.post("/drag", form, "X-SwingPilot-Client: test");
        assertTrue(denied.toString(), denied.hasCode("NODE_DENIED"));
        assertTrue(denied.toString(), denied.body.contains("fileDropTarget"));
        assertEquals(0, target.canImportCalls);
        assertEquals(0, target.importCalls);
        assertTrue(target.events.isEmpty());

        setDeny("fileDropRoot");
        RawHttp parent = RawHttp.post("/drag", form, "X-SwingPilot-Client: test");
        assertTrue(parent.toString(), parent.hasCode("NODE_DENIED"));
        assertTrue(parent.toString(), parent.body.contains("fileDropRoot"));
        assertEquals(0, target.canImportCalls);
        assertEquals(0, target.importCalls);
        assertTrue(target.events.isEmpty());
    }

    @Test
    public void malformedFileListIsRejected() throws Exception {
        RawHttp missing = RawHttp.post("/drag", "target=fileDropTarget", "X-SwingPilot-Client: test");
        assertTrue(missing.toString(), missing.hasCode("BAD_REQUEST"));
        RawHttp broken = RawHttp.post("/drag", "files=" + q("[not json") + "&target=fileDropTarget",
                "X-SwingPilot-Client: test");
        assertTrue(broken.toString(), broken.hasCode("INVALID_VALUE"));
        RawHttp both = RawHttp.post("/drag",
                "files=" + q("[]") + "&source=fileDropTarget&target=fileDropTarget",
                "X-SwingPilot-Client: test");
        assertTrue(both.toString(), both.hasCode("INVALID_VALUE"));
        assertFalse(target.canImportCalls > 0);
    }

    private static final class FileTarget extends JPanel {
        private static final long serialVersionUID = 1L;
        private final boolean rejectAll;
        int canImportCalls;
        int importCalls;
        final List<String> events = new ArrayList<>();
        final List<List<File>> imported = new ArrayList<>();
        final List<String> importedFlavors = new ArrayList<>();
        java.awt.Point lastDropPoint;
        int lastDropAction = -1;

        FileTarget(boolean rejectAll) {
            this.rejectAll = rejectAll;
            setTransferHandler(new TransferHandler() {
                private static final long serialVersionUID = 1L;

                @Override
                public int getSourceActions(JComponent c) {
                    return COPY;
                }

                @Override
                public boolean canImport(TransferSupport support) {
                    canImportCalls++;
                    events.add(support.isDrop() ? "canImportDrop" : "canImportDrag");
                    return !FileTarget.this.rejectAll
                            && support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                }

                @Override
                public boolean importData(TransferSupport support) {
                    importCalls++;
                    try {
                        java.awt.datatransfer.Transferable data = support.getTransferable();
                        StringBuilder flavors = new StringBuilder();
                        for (java.awt.datatransfer.DataFlavor flavor : data.getTransferDataFlavors()) {
                            if (flavors.length() > 0) {
                                flavors.append(',');
                            }
                            flavors.append(flavor.getMimeType());
                        }
                        Object value = data.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
                        List<File> files = new ArrayList<>();
                        for (Object o : (List<?>) value) {
                            files.add((File) o);
                        }
                        imported.add(files);
                        importedFlavors.add(flavors.toString());
                        TransferHandler.DropLocation location = support.getDropLocation();
                        lastDropPoint = location == null ? null : location.getDropPoint();
                        lastDropAction = support.getDropAction();
                        events.add("drop");
                        return true;
                    } catch (Exception e) {
                        return false;
                    }
                }
            });
        }

        void reset() {
            canImportCalls = 0;
            importCalls = 0;
            events.clear();
            imported.clear();
            importedFlavors.clear();
            lastDropPoint = null;
            lastDropAction = -1;
        }
    }
}
