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

import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.TransferHandler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * TransferHandler drag mode: the source's createTransferable and exportDone run, the target's drop target
 * receives enter, over and drop events at the real component position, and copy, move and rejected drops are
 * reported without the platform drag and in a background window.
 */
@Category(UiTest.class)
public class TransferDragUiTest {

    private static JFrame frame;
    private static JFrame other;
    private static JList<String> source;
    private static DefaultListModel<String> model;
    private static JPanel target;
    private static JPanel rejectTarget;
    private static JPanel failImportTarget;
    private static RecordingHandler sourceHandler;
    private static RecordingHandler targetHandler;
    private static RecordingHandler rejectHandler;
    private static RecordingHandler failImportHandler;

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Transfer Drag UI Test");
                JPanel content = new JPanel(null);
                content.setName("transferRoot");

                model = new DefaultListModel<>();
                model.addElement("Alpha");
                model.addElement("Beta");
                source = new JList<>(model);
                source.setName("transferSource");
                source.setDragEnabled(true);
                source.setSelectedIndex(0);
                source.setBounds(10, 10, 160, 100);
                sourceHandler = new RecordingHandler(model, "Alpha", false, false);
                source.setTransferHandler(sourceHandler);
                content.add(source);

                target = new JPanel();
                target.setName("transferTarget");
                target.setBounds(240, 10, 180, 100);
                targetHandler = new RecordingHandler(null, null, false, false);
                target.setTransferHandler(targetHandler);
                content.add(target);

                rejectTarget = new JPanel();
                rejectTarget.setName("transferReject");
                rejectTarget.setBounds(240, 140, 180, 80);
                rejectHandler = new RecordingHandler(null, null, true, false);
                rejectTarget.setTransferHandler(rejectHandler);
                content.add(rejectTarget);

                failImportTarget = new JPanel();
                failImportTarget.setName("transferFailImport");
                failImportTarget.setBounds(10, 140, 180, 80);
                failImportHandler = new RecordingHandler(null, null, false, true);
                failImportTarget.setTransferHandler(failImportHandler);
                content.add(failImportTarget);

                frame.setContentPane(content);
                frame.setSize(460, 280);
                frame.setVisible(true);
                frame.validate();

                other = new JFrame("Transfer Drag Background Window");
                other.setName("transferOtherWindow");
                other.setSize(200, 100);
                other.setLocation(frame.getX() + 30, frame.getY() + 30);
                other.setVisible(true);
                other.toFront();
                other.requestFocus();
            }
        });
    }

    @AfterClass
    public static void close() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                if (other != null) {
                    other.dispose();
                }
                if (frame != null) {
                    frame.dispose();
                }
            }
        });
    }

    @Before
    public void start() throws Exception {
        SwingPilotServer.start(0, "none");
        reset();
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                other.toFront();
                other.requestFocus();
            }
        });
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
    }

    private static void setDeny(final String... patterns) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                DenyList.setDenyPatterns(Arrays.asList(patterns));
            }
        });
    }

    private static void reset() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                model.clear();
                model.addElement("Alpha");
                model.addElement("Beta");
                source.setSelectedIndex(0);
                sourceHandler.reset(COPY_OR_MOVE);
                targetHandler.reset(COPY_OR_MOVE);
                rejectHandler.reset(COPY_OR_MOVE);
                failImportHandler.reset(COPY_OR_MOVE);
            }
        });
    }

    private static final int COPY_OR_MOVE = TransferHandler.COPY | TransferHandler.MOVE;

    private static Map<?, ?> drag(String form) throws Exception {
        RawHttp r = RawHttp.post("/drag", form, "X-SwingPilot-Client: test");
        assertEquals(form + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static Point point(Map<?, ?> map) {
        return new Point(((Number) map.get("x")).intValue(), ((Number) map.get("y")).intValue());
    }

    private static List<String> strings(Map<?, ?> result, String key) {
        List<String> out = new ArrayList<>();
        for (Object o : (List<?>) result.get(key)) {
            out.add(String.valueOf(o));
        }
        return out;
    }

    private static void assertEvents(Map<?, ?> result) {
        List<String> events = strings(result, "events");
        assertTrue("events " + events, events.contains("dragEnter"));
        assertTrue("events " + events, events.contains("dragOver"));
        assertTrue("events " + events, events.contains("drop"));
    }

    private static void assertPoints(List<Point> points, Point expected) {
        assertFalse("no points recorded", points.isEmpty());
        assertEquals(expected, points.get(points.size() - 1));
    }

    @Test
    public void copyAcceptedRunsSourceAndTargetHandlersAtTheDropPoint() throws Exception {
        Map<?, ?> r = drag("source=transferSource&target=transferTarget&targetX=42&targetY=55&action=copy");
        assertEquals("done", r.get("status"));
        assertEquals(Boolean.TRUE, r.get("transfer"));
        assertEquals(r.toString(), Boolean.TRUE, r.get("accepted"));
        assertEquals(Boolean.FALSE, r.get("rejected"));
        assertEquals(r.toString(), "copy", r.get("requestedAction"));
        assertEquals("copy", r.get("action"));
        assertEquals("copy", r.get("exportDone"));
        assertEquals(new Point(42, 55), point((Map<?, ?>) r.get("dropPoint")));
        assertEquals("transferTarget", ((Map<?, ?>) r.get("target")).get("name"));
        assertEvents(r);
        assertEquals(Boolean.FALSE, r.get("changed"));

        assertEquals(1, sourceHandler.createCalls);
        assertEquals(1, sourceHandler.exportCalls);
        assertTrue("exportDone gets the created transferable", sourceHandler.exportedSame);
        assertEquals(TransferHandler.COPY, sourceHandler.exportAction);
        assertEquals(source, sourceHandler.exportSource);
        assertTrue("source keeps its item on copy", sourceHandler.removed.isEmpty());
        assertEquals(2, model.getSize());

        assertTrue(targetHandler.canImportCalls >= 3);
        assertTrue("support was a drop", targetHandler.lastDrop);
        assertPoints(targetHandler.canImportPoints, new Point(42, 55));
        assertEquals(new Point(42, 55), targetHandler.importPoints.get(0));
        assertEquals(1, targetHandler.importPoints.size());
        assertEquals("Alpha", targetHandler.importedValues.get(0));
        assertEquals(Integer.valueOf(TransferHandler.COPY), targetHandler.importActions.get(0));
    }

    @Test
    public void moveAcceptedRemovesFromTheSource() throws Exception {
        Map<?, ?> r = drag("source=transferSource&target=transferTarget&targetX=60&targetY=30&action=move");
        assertEquals(r.toString(), Boolean.TRUE, r.get("accepted"));
        assertEquals(Boolean.FALSE, r.get("rejected"));
        assertEquals("move", r.get("requestedAction"));
        assertEquals("move", r.get("action"));
        assertEquals("move", r.get("exportDone"));
        assertEquals(new Point(60, 30), point((Map<?, ?>) r.get("dropPoint")));
        assertEvents(r);
        assertEquals(Boolean.TRUE, r.get("changed"));

        assertEquals(1, sourceHandler.createCalls);
        assertEquals(1, sourceHandler.exportCalls);
        assertEquals(TransferHandler.MOVE, sourceHandler.exportAction);
        assertTrue(sourceHandler.exportedSame);
        assertEquals(1, sourceHandler.removed.size());
        assertEquals("Alpha", sourceHandler.removed.get(0));
        assertEquals(1, model.getSize());
        assertEquals("Beta", model.get(0));

        assertTrue(targetHandler.lastDrop);
        assertPoints(targetHandler.canImportPoints, new Point(60, 30));
        assertEquals(new Point(60, 30), targetHandler.importPoints.get(0));
        assertEquals("Alpha", targetHandler.importedValues.get(0));
        assertEquals(Integer.valueOf(TransferHandler.MOVE), targetHandler.importActions.get(0));
    }

    @Test
    public void dropRejectedByCanImportIsReportedAndLeavesBothSidesUnchanged() throws Exception {
        Map<?, ?> r = drag("source=transferSource&target=transferReject&targetX=35&targetY=40&action=move");
        assertEquals("done", r.get("status"));
        assertEquals(Boolean.TRUE, r.get("transfer"));
        assertEquals(Boolean.FALSE, r.get("accepted"));
        assertEquals(Boolean.TRUE, r.get("rejected"));
        assertEquals("move", r.get("requestedAction"));
        assertEquals("none", r.get("action"));
        assertEquals("none", r.get("exportDone"));
        assertEquals(new Point(35, 40), point((Map<?, ?>) r.get("dropPoint")));
        assertEquals("transferReject", ((Map<?, ?>) r.get("target")).get("name"));
        assertTrue(r.toString(), String.valueOf(r.get("reason")).contains("rejected"));
        assertEvents(r);

        assertEquals(1, sourceHandler.createCalls);
        assertEquals(1, sourceHandler.exportCalls);
        assertEquals(TransferHandler.NONE, sourceHandler.exportAction);
        assertTrue(sourceHandler.exportedSame);
        assertTrue("source unchanged after rejected move", sourceHandler.removed.isEmpty());
        assertEquals(2, model.getSize());
        assertEquals("Alpha", model.get(0));

        assertTrue(rejectHandler.canImportCalls >= 1);
        assertTrue(rejectHandler.lastDrop);
        assertPoints(rejectHandler.canImportPoints, new Point(35, 40));
        assertEquals(0, rejectHandler.importCalls);
        assertTrue(rejectHandler.importedValues.isEmpty());

        assertEquals(0, targetHandler.canImportCalls);
        assertEquals(0, failImportHandler.canImportCalls);
    }

    @Test
    public void dropRejectedByImportDataIsReportedAndLeavesBothSidesUnchanged() throws Exception {
        Map<?, ?> r = drag("source=transferSource&target=transferFailImport&targetX=50&targetY=30&action=copy");
        assertEquals(Boolean.FALSE, r.get("accepted"));
        assertEquals(Boolean.TRUE, r.get("rejected"));
        assertEquals("none", r.get("action"));
        assertEquals("none", r.get("exportDone"));
        assertEquals(new Point(50, 30), point((Map<?, ?>) r.get("dropPoint")));
        assertTrue(r.toString(), String.valueOf(r.get("reason")).contains("importData"));
        assertEvents(r);

        assertEquals(1, sourceHandler.createCalls);
        assertEquals(1, sourceHandler.exportCalls);
        assertEquals(TransferHandler.NONE, sourceHandler.exportAction);
        assertEquals(2, model.getSize());
        assertTrue(sourceHandler.removed.isEmpty());

        assertTrue(failImportHandler.canImportCalls >= 3);
        assertPoints(failImportHandler.canImportPoints, new Point(50, 30));
        assertEquals(1, failImportHandler.importCalls);
        assertEquals(new Point(50, 30), failImportHandler.importPoints.get(0));
        assertTrue(failImportHandler.importedValues.isEmpty());
    }

    @Test
    public void actionNotSupportedByTheSourceIsRejectedBeforeAnyHandlerRuns() throws Exception {
        reset();
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                sourceHandler.sourceActions = TransferHandler.COPY;
            }
        });
        RawHttp r = RawHttp.post("/drag",
                "source=transferSource&target=transferTarget&targetX=20&targetY=20&action=move",
                "X-SwingPilot-Client: test");
        assertTrue(r.toString(), r.hasCode("UNSUPPORTED_ACTION"));
        assertEquals(0, sourceHandler.createCalls);
        assertEquals(0, sourceHandler.exportCalls);
        assertEquals(0, targetHandler.canImportCalls);
        assertEquals(2, model.getSize());
    }

    @Test
    public void deniedSourceTargetAndParentAreRejectedBeforeAnyHandlerRuns() throws Exception {
        reset();
        setDeny("transferSource");
        RawHttp source = RawHttp.post("/drag",
                "source=transferSource&target=transferTarget&targetX=30&targetY=30&action=move",
                "X-SwingPilot-Client: test");
        assertTrue(source.toString(), source.hasCode("NODE_DENIED"));
        assertTrue(source.toString(), source.body.contains("transferSource"));
        assertEquals(0, sourceHandler.createCalls);
        assertEquals(0, sourceHandler.exportCalls);
        assertEquals(0, targetHandler.canImportCalls);
        assertEquals(0, targetHandler.importCalls);
        assertEquals(2, model.getSize());
        assertEquals("Alpha", model.get(0));

        reset();
        setDeny("transferTarget");
        RawHttp target = RawHttp.post("/drag",
                "source=transferSource&target=transferTarget&targetX=30&targetY=30&action=move",
                "X-SwingPilot-Client: test");
        assertTrue(target.toString(), target.hasCode("NODE_DENIED"));
        assertTrue(target.toString(), target.body.contains("transferTarget"));
        assertEquals(0, sourceHandler.createCalls);
        assertEquals(0, sourceHandler.exportCalls);
        assertEquals(0, targetHandler.canImportCalls);
        assertEquals(0, targetHandler.importCalls);
        assertEquals(2, model.getSize());
        assertEquals("Alpha", model.get(0));

        reset();
        setDeny("transferRoot");
        RawHttp parent = RawHttp.post("/drag",
                "source=transferSource&target=transferTarget&targetX=30&targetY=30&action=move",
                "X-SwingPilot-Client: test");
        assertTrue(parent.toString(), parent.hasCode("NODE_DENIED"));
        assertTrue(parent.toString(), parent.body.contains("transferRoot"));
        assertEquals(0, sourceHandler.createCalls);
        assertEquals(0, sourceHandler.exportCalls);
        assertEquals(0, targetHandler.canImportCalls);
        assertEquals(0, targetHandler.importCalls);
        assertEquals(2, model.getSize());
        assertEquals("Alpha", model.get(0));
    }

    @Test
    public void defaultActionPicksCopyWhenTheSourceAllowsIt() throws Exception {
        reset();
        Map<?, ?> r = drag("source=transferSource&target=transferTarget&targetX=25&targetY=25");
        assertEquals(r.toString(), "copy", r.get("requestedAction"));
        assertEquals("copy", r.get("action"));
        assertEquals(TransferHandler.COPY, sourceHandler.exportAction);
        assertEquals(2, model.getSize());
        assertNotEquals(0, targetHandler.importCalls);
    }

    private static final class RecordingHandler extends TransferHandler {
        private static final long serialVersionUID = 1L;
        private final DefaultListModel<String> model;
        private final String sourceValue;
        private final boolean rejectCanImport;
        private final boolean importReturnsFalse;
        private int sourceActions = COPY_OR_MOVE;
        private int createCalls;
        private int exportCalls;
        private int exportAction = -1;
        private boolean exportedSame;
        private JComponent exportSource;
        private Transferable created;
        private int canImportCalls;
        private int importCalls;
        private boolean lastDrop;
        private final List<Point> canImportPoints = new ArrayList<>();
        private final List<Point> importPoints = new ArrayList<>();
        private final List<Integer> importActions = new ArrayList<>();
        private final List<String> importedValues = new ArrayList<>();
        private final List<String> removed = new ArrayList<>();

        RecordingHandler(DefaultListModel<String> model, String sourceValue, boolean rejectCanImport,
                boolean importReturnsFalse) {
            this.model = model;
            this.sourceValue = sourceValue;
            this.rejectCanImport = rejectCanImport;
            this.importReturnsFalse = importReturnsFalse;
        }

        void reset(int actions) {
            sourceActions = actions;
            createCalls = 0;
            exportCalls = 0;
            exportAction = -1;
            exportedSame = false;
            exportSource = null;
            created = null;
            canImportCalls = 0;
            importCalls = 0;
            lastDrop = false;
            canImportPoints.clear();
            importPoints.clear();
            importActions.clear();
            importedValues.clear();
            removed.clear();
        }

        @Override
        public int getSourceActions(JComponent c) {
            return sourceActions;
        }

        @Override
        protected Transferable createTransferable(JComponent c) {
            createCalls++;
            created = new StringSelection(sourceValue);
            return created;
        }

        @Override
        protected void exportDone(JComponent source, Transferable data, int action) {
            exportCalls++;
            exportAction = action;
            exportSource = source;
            exportedSame = data == created;
            if (action == MOVE && model != null) {
                try {
                    Object value = data == null ? null : data.getTransferData(DataFlavor.stringFlavor);
                    if (value != null && model.removeElement(value)) {
                        removed.add(String.valueOf(value));
                    }
                } catch (Exception ignored) {
                    // the test checks the recorded action and source state
                }
            }
        }

        @Override
        public boolean canImport(TransferSupport support) {
            canImportCalls++;
            lastDrop = support.isDrop();
            if (support.getDropLocation() != null) {
                canImportPoints.add(support.getDropLocation().getDropPoint());
            }
            if (rejectCanImport) {
                return false;
            }
            return support.isDataFlavorSupported(DataFlavor.stringFlavor);
        }

        @Override
        public boolean importData(TransferSupport support) {
            importCalls++;
            if (support.getDropLocation() != null) {
                importPoints.add(support.getDropLocation().getDropPoint());
            }
            importActions.add(Integer.valueOf(support.getDropAction()));
            if (importReturnsFalse) {
                return false;
            }
            try {
                Object value = support.getTransferable().getTransferData(DataFlavor.stringFlavor);
                importedValues.add(String.valueOf(value));
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }
}
