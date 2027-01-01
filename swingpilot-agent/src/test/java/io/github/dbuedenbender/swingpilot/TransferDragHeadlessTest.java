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

import org.junit.Test;

import java.awt.Point;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.TransferHandler;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Source-side TransferHandler access and action selection without a window. */
public class TransferDragHeadlessTest {

    private static Map<String, String> params(String... pairs) {
        Map<String, String> p = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            p.put(pairs[i], pairs[i + 1]);
        }
        return p;
    }

    @Test
    public void parsesCopyAndMoveActions() {
        assertEquals(TransferHandler.COPY, TransferDrag.parseAction("copy"));
        assertEquals(TransferHandler.COPY, TransferDrag.parseAction(" COPY "));
        assertEquals(TransferHandler.MOVE, TransferDrag.parseAction("Move"));
        try {
            TransferDrag.parseAction(null);
            fail("expected an invalid action");
        } catch (SwingPilotException e) {
            assertEquals(Codes.INVALID_VALUE, e.code);
        }
        try {
            TransferDrag.parseAction("link");
            fail("expected an invalid action");
        } catch (SwingPilotException e) {
            assertEquals(400, e.status);
            assertEquals(Codes.INVALID_VALUE, e.code);
        }
    }

    @Test
    public void peerStateAnswersTheDropTargetContextPeerMethods() throws Throwable {
        Class<?> peer = Class.forName("java.awt.dnd.peer.DropTargetContextPeer");
        Transferable data = new StringSelection("data");
        TransferDrag.PeerState state = new TransferDrag.PeerState(data, null);
        DataFlavor[] flavors = (DataFlavor[]) state.invoke(null, peer.getMethod("getTransferDataFlavors"),
                new Object[0]);
        assertTrue(flavors.length > 0);
        assertEquals(data, state.invoke(null, peer.getMethod("getTransferable"), new Object[0]));
        assertEquals(Boolean.TRUE, state.invoke(null, peer.getMethod("isTransferableJVMLocal"), new Object[0]));
        assertEquals(Integer.valueOf(TransferHandler.COPY | TransferHandler.MOVE),
                state.invoke(null, peer.getMethod("getTargetActions"), new Object[0]));
        assertNull(state.invoke(null, peer.getMethod("setTargetActions", Integer.TYPE),
                new Object[]{Integer.valueOf(TransferHandler.COPY)}));
        assertEquals(Integer.valueOf(TransferHandler.COPY),
                state.invoke(null, peer.getMethod("getTargetActions"), new Object[0]));
        assertNull(state.invoke(null, peer.getMethod("getDropTarget"), new Object[0]));
        assertNull(state.invoke(null, peer.getMethod("acceptDrag", Integer.TYPE),
                new Object[]{Integer.valueOf(TransferHandler.COPY)}));
        assertNull(state.invoke(null, peer.getMethod("rejectDrag"), new Object[0]));
        assertNull(state.invoke(null, peer.getMethod("acceptDrop", Integer.TYPE),
                new Object[]{Integer.valueOf(TransferHandler.MOVE)}));
        assertNull(state.invoke(null, peer.getMethod("rejectDrop"), new Object[0]));
        assertNull(state.invoke(null, peer.getMethod("dropComplete", Boolean.TYPE),
                new Object[]{Boolean.TRUE}));
        assertNull(state.invoke(null, peer.getMethod("dropComplete", Boolean.TYPE),
                new Object[]{Boolean.FALSE}));
        assertEquals(Boolean.FALSE, state.invoke(null, Object.class.getMethod("equals", Object.class),
                new Object[]{data}));
        assertTrue(state.invoke(null, Object.class.getMethod("hashCode"), new Object[0]) instanceof Integer);
        assertTrue(String.valueOf(state.invoke(null, Object.class.getMethod("toString"), new Object[0])).length() > 0);
        Transferable noFlavors = new Transferable() {
            @Override
            public DataFlavor[] getTransferDataFlavors() {
                return null;
            }

            @Override
            public boolean isDataFlavorSupported(DataFlavor flavor) {
                return false;
            }

            @Override
            public Object getTransferData(DataFlavor flavor) {
                return null;
            }
        };
        TransferDrag.PeerState empty = new TransferDrag.PeerState(noFlavors, null);
        assertEquals(0, ((DataFlavor[]) empty.invoke(null, peer.getMethod("getTransferDataFlavors"),
                new Object[0])).length);
    }

    @Test
    public void jdkAccessInvokesProtectedTransferHandlerMethods() throws Exception {
        final boolean[] exported = new boolean[1];
        final int[] action = new int[1];
        TransferHandler handler = new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public int getSourceActions(JComponent c) {
                return COPY_OR_MOVE;
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                return new StringSelection("data");
            }

            @Override
            protected void exportDone(JComponent source, Transferable data, int dropAction) {
                exported[0] = data != null;
                action[0] = dropAction;
            }
        };
        JComponent component = new JPanel();
        Transferable data = (Transferable) JdkAccess.createTransferable().invoke(handler, component);
        assertEquals("data", data.getTransferData(DataFlavor.stringFlavor));
        JdkAccess.exportDone().invoke(handler, component, data, Integer.valueOf(TransferHandler.MOVE));
        assertTrue(exported[0]);
        assertEquals(TransferHandler.MOVE, action[0]);
    }

    @Test
    public void actionNotAllowedByTheSourceFailsBeforeCreatingData() {
        final int[] calls = new int[2];
        TransferHandler handler = new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public int getSourceActions(JComponent c) {
                return COPY;
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                calls[0]++;
                return new StringSelection("data");
            }

            @Override
            protected void exportDone(JComponent source, Transferable data, int action) {
                calls[1]++;
            }
        };
        JComponent component = new JPanel();
        component.setTransferHandler(handler);
        try {
            TransferDrag.drag(params("action", "move"), component, null, component, null, new Point(0, 0),
                    new Point(5, 5), 5);
            fail("expected unsupported action");
        } catch (SwingPilotException e) {
            assertEquals(409, e.status);
            assertEquals(Codes.UNSUPPORTED_ACTION, e.code);
        }
        assertEquals(0, calls[0]);
        assertEquals(0, calls[1]);
    }

    @Test
    public void nullTransferableIsReportedAndFinishesWithExportDoneNone() {
        final int[] exportCalls = new int[1];
        final int[] exportAction = {-1};
        final Transferable[] exportedData = {new StringSelection("sentinel")};
        TransferHandler handler = new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public int getSourceActions(JComponent c) {
                return COPY_OR_MOVE;
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                return null;
            }

            @Override
            protected void exportDone(JComponent source, Transferable data, int action) {
                exportCalls[0]++;
                exportAction[0] = action;
                exportedData[0] = data;
            }
        };
        JComponent component = new JPanel();
        component.setTransferHandler(handler);
        Map<String, Object> result = TransferDrag.drag(params(), component, null, component, null, new Point(0, 0),
                new Point(10, 10), 5);
        assertEquals(Boolean.TRUE, result.get("transfer"));
        assertEquals("copy", result.get("requestedAction"));
        assertEquals("none", result.get("action"));
        assertEquals("none", result.get("exportDone"));
        assertEquals(Boolean.FALSE, result.get("accepted"));
        assertEquals(Boolean.TRUE, result.get("rejected"));
        assertTrue(String.valueOf(result.get("reason")).contains("createTransferable"));
        assertEquals(1, exportCalls[0]);
        assertEquals(TransferHandler.NONE, exportAction[0]);
        assertNull(exportedData[0]);
    }

    @Test
    public void supportedActionWithoutATargetStillFinishesWithExportDoneNone() {
        final int[] exportCalls = new int[1];
        final int[] exportAction = {-1};
        TransferHandler handler = new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public int getSourceActions(JComponent c) {
                return COPY_OR_MOVE;
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                return new StringSelection("data");
            }

            @Override
            protected void exportDone(JComponent source, Transferable data, int action) {
                exportCalls[0]++;
                exportAction[0] = action;
            }
        };
        JComponent component = new JPanel();
        component.setTransferHandler(handler);
        Map<String, Object> result = TransferDrag.drag(params("action", "move"), component, null, component, null,
                new Point(0, 0), new Point(10, 10), 5);
        assertEquals("move", result.get("requestedAction"));
        assertEquals("none", result.get("action"));
        assertEquals("none", result.get("exportDone"));
        assertEquals(Boolean.FALSE, result.get("accepted"));
        assertEquals(Boolean.TRUE, result.get("rejected"));
        assertTrue(String.valueOf(result.get("reason")).contains("TransferHandler"));
        assertEquals(1, exportCalls[0]);
        assertEquals(TransferHandler.NONE, exportAction[0]);
    }

    @Test
    public void createTransferableFailureIsPropagatedAndDoesNotCallExportDone() {
        final int[] exportCalls = new int[1];
        TransferHandler handler = new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public int getSourceActions(JComponent c) {
                return COPY;
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                throw new IllegalStateException("no data");
            }

            @Override
            protected void exportDone(JComponent source, Transferable data, int action) {
                exportCalls[0]++;
            }
        };
        JComponent component = new JPanel();
        component.setTransferHandler(handler);
        try {
            TransferDrag.drag(params(), component, null, component, null, new Point(0, 0), new Point(10, 10), 5);
            fail("expected the source failure");
        } catch (IllegalStateException e) {
            assertEquals("no data", e.getMessage());
        }
        assertEquals(0, exportCalls[0]);
    }

    @Test
    public void defaultActionUsesMoveWhenTheSourceOnlyAllowsMove() {
        TransferHandler handler = new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public int getSourceActions(JComponent c) {
                return MOVE;
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                return null;
            }
        };
        JComponent component = new JPanel();
        component.setTransferHandler(handler);
        Map<String, Object> result = TransferDrag.drag(params(), component, null, component, null, new Point(0, 0),
                new Point(10, 10), 5);
        assertEquals("move", result.get("requestedAction"));
        assertEquals("none", result.get("exportDone"));
    }
}
