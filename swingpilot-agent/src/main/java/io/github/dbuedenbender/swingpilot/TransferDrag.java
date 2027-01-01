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

import java.awt.Component;
import java.awt.Point;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DnDConstants;
import java.awt.dnd.DropTarget;
import java.awt.dnd.DropTargetContext;
import java.awt.dnd.DropTargetDragEvent;
import java.awt.dnd.DropTargetDropEvent;
import java.awt.dnd.DropTargetEvent;
import java.io.File;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.TransferHandler;

/**
 * Runs a Swing transfer through the application's own {@link TransferHandler}s without the platform drag and
 * drop: the source creates the data, the target's {@code DropTarget} receives enter, over and drop events at
 * the real component position, and the source's {@code exportDone} runs with the performed action (or
 * {@code NONE} when the drop was rejected).
 */
final class TransferDrag {

    private TransferDrag() {
    }

    static int parseAction(String raw) {
        String a = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if ("copy".equals(a)) {
            return DnDConstants.ACTION_COPY;
        }
        if ("move".equals(a)) {
            return DnDConstants.ACTION_MOVE;
        }
        throw new SwingPilotException(400, Codes.INVALID_VALUE, "action must be copy or move");
    }

    static Map<String, Object> drag(Map<String, String> p, Component sourceComponent, Component targetAnchor,
            JComponent sourceHandlerComponent, Window window, Point start, Point end, int steps) {
        DenyList.checkDenied("drag source", sourceComponent);
        DenyList.checkDenied("drag source", sourceHandlerComponent);
        DenyList.checkDenied("drag target", targetAnchor);
        DenyList.checkDenied("drag target", findDropComponent(targetAnchor, window, end));
        TransferHandler handler = sourceHandlerComponent.getTransferHandler();
        int sourceActions = handler.getSourceActions(sourceHandlerComponent) & (DnDConstants.ACTION_COPY_OR_MOVE
                | DnDConstants.ACTION_LINK);
        String raw = first(p, "action", "dropAction");
        int requestedAction;
        if (Config.isBlank(raw)) {
            requestedAction = (sourceActions & DnDConstants.ACTION_COPY) != 0 ? DnDConstants.ACTION_COPY
                    : (sourceActions & DnDConstants.ACTION_MOVE) != 0 ? DnDConstants.ACTION_MOVE
                    : DnDConstants.ACTION_COPY;
        } else {
            requestedAction = parseAction(raw);
        }
        if ((sourceActions & requestedAction) == 0) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("executed", false);
            details.put("sourceActions", actionsText(sourceActions));
            details.put("hint", "Use action=copy or action=move that the source TransferHandler allows.");
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION,
                    "Source TransferHandler does not support action '" + actionName(requestedAction)
                            + "' (source actions: " + actionsText(sourceActions) + ")", details);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("transfer", Boolean.TRUE);
        result.put("requestedAction", actionName(requestedAction));
        result.put("action", "none");
        result.put("accepted", Boolean.FALSE);
        result.put("rejected", Boolean.TRUE);
        String reason = null;
        int exportAction = DnDConstants.ACTION_NONE;
        boolean created = false;
        boolean exportCalled = false;
        Transferable data = null;
        Outcome outcome = new Outcome();
        try {
            data = createTransferable(handler, sourceHandlerComponent);
            created = true;
            if (data == null) {
                reason = "source TransferHandler.createTransferable returned null";
            } else {
                outcome = perform(data, targetAnchor, window, start, end, steps, sourceActions, requestedAction);
                if (outcome.accepted) {
                    exportAction = outcome.action;
                }
            }
        } finally {
            if (created && !exportCalled) {
                callExportDone(handler, sourceHandlerComponent, data, exportAction);
                exportCalled = true;
            }
        }
        if (outcome.accepted) {
            result.put("accepted", Boolean.TRUE);
            result.put("rejected", Boolean.FALSE);
            result.put("action", actionName(outcome.action));
        } else {
            result.put("accepted", Boolean.FALSE);
            result.put("rejected", Boolean.TRUE);
            result.put("action", "none");
            reason = outcome.reason != null ? outcome.reason : reason;
            if (reason == null) {
                reason = "drop was rejected";
            }
            result.put("reason", reason);
        }
        result.put("exportDone", actionName(exportAction));
        result.put("events", outcome.events);
        if (outcome.dropPoint != null) {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("x", outcome.dropPoint.x);
            point.put("y", outcome.dropPoint.y);
            result.put("dropPoint", point);
        }
        if (outcome.target != null) {
            result.put("target", NodeInfo.info(outcome.target));
        }
        return result;
    }

    /**
     * Drops local files on a target without a source component: the files are offered as
     * {@link DataFlavor#javaFileListFlavor}, the target's drop target receives enter, over and drop at the
     * point, and copy is the only source action.
     */
    static Map<String, Object> dragFiles(List<File> files, Map<String, String> p, Component targetAnchor,
            Window window, Point end) {
        DenyList.checkDenied("drop target", targetAnchor);
        DenyList.checkDenied("drop target", findDropComponent(targetAnchor, window, end));
        int sourceActions = DnDConstants.ACTION_COPY;
        String raw = first(p, "action", "dropAction");
        int requestedAction = Config.isBlank(raw) ? DnDConstants.ACTION_COPY : parseAction(raw);
        if ((sourceActions & requestedAction) == 0) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("executed", false);
            details.put("sourceActions", actionsText(sourceActions));
            details.put("hint", "File drops use action=copy.");
            throw new SwingPilotException(409, Codes.UNSUPPORTED_ACTION,
                    "File drops only support action 'copy' (source actions: " + actionsText(sourceActions) + ")",
                    details);
        }
        Outcome outcome = perform(FileDrag.transferable(files), targetAnchor, window, end, end, 1, sourceActions,
                requestedAction);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("transfer", Boolean.TRUE);
        result.put("requestedAction", actionName(requestedAction));
        if (outcome.accepted) {
            result.put("accepted", Boolean.TRUE);
            result.put("rejected", Boolean.FALSE);
            result.put("action", actionName(outcome.action));
        } else {
            result.put("accepted", Boolean.FALSE);
            result.put("rejected", Boolean.TRUE);
            result.put("action", "none");
            String reason = outcome.reason == null ? "drop was rejected" : outcome.reason;
            result.put("reason", reason);
        }
        result.put("events", outcome.events);
        if (outcome.dropPoint != null) {
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("x", outcome.dropPoint.x);
            point.put("y", outcome.dropPoint.y);
            result.put("dropPoint", point);
        }
        if (outcome.target != null) {
            result.put("target", NodeInfo.info(outcome.target));
        }
        return result;
    }

    private static final class Outcome {
        boolean accepted;
        int action = DnDConstants.ACTION_NONE;
        String reason;
        Point dropPoint;
        JComponent target;
        boolean dropped;
        final List<String> events = new ArrayList<>();
    }

    private static Outcome perform(Transferable data, Component targetAnchor, Window window, Point start,
            Point end, int steps, int sourceActions, int requestedAction) {
        Outcome outcome = new Outcome();
        JComponent dropComponent = findDropComponent(targetAnchor, window, end);
        if (dropComponent == null) {
            outcome.reason = "target has no TransferHandler with a drop target";
            return outcome;
        }
        outcome.target = dropComponent;
        Point local = SwingUtilities.convertPoint(window, end.x, end.y, dropComponent);
        outcome.dropPoint = local;
        if (!dropComponent.contains(local)) {
            outcome.reason = "drop point is outside the target component";
            return outcome;
        }
        DropTarget dropTarget = dropComponent.getDropTarget();
        if (dropTarget == null) {
            outcome.reason = "target has no DropTarget";
            return outcome;
        }
        if (!dropTarget.isActive()) {
            outcome.reason = "target DropTarget is not active";
            return outcome;
        }

        DropTargetContext context;
        PeerState peer;
        try {
            DetachedDropTarget detached = new DetachedDropTarget(dropComponent);
            context = detached.getDropTargetContext();
            peer = new PeerState(data, detached);
            attachPeer(context, peer);
        } catch (RuntimeException e) {
            outcome.reason = "cannot prepare the target drop target: " + e;
            return outcome;
        }

        try {
            List<Point> path = pathPoints(window, start, end, dropComponent, steps, local);
            Point enterPoint = path.get(0);
            outcome.events.add("dragEnter");
            dropTarget.dragEnter(new DropTargetDragEvent(context, enterPoint, requestedAction, sourceActions));
            if (path.size() == 1) {
                outcome.events.add("dragOver");
                dropTarget.dragOver(new DropTargetDragEvent(context, local, requestedAction, sourceActions));
            } else {
                for (int i = 1; i < path.size(); i++) {
                    outcome.events.add("dragOver");
                    dropTarget.dragOver(new DropTargetDragEvent(context, path.get(i), requestedAction,
                            sourceActions));
                }
            }
            outcome.events.add("drop");
            dropTarget.drop(new DropTargetDropEvent(context, local, requestedAction, sourceActions, true));
            outcome.dropped = true;
            if (peer.dropAccepted && peer.dropCompleted && peer.dropSuccess) {
                outcome.accepted = true;
                outcome.action = peer.dropAction == DnDConstants.ACTION_NONE ? requestedAction : peer.dropAction;
            } else if (peer.dropRejected) {
                outcome.reason = "target rejected the drop (canImport returned false)";
            } else if (peer.dropAccepted && peer.dropCompleted && !peer.dropSuccess) {
                outcome.reason = "target TransferHandler.importData returned false";
            } else if (peer.dropAccepted) {
                outcome.reason = "target did not complete the drop";
            } else {
                outcome.reason = "target did not accept the drop";
            }
        } catch (RuntimeException e) {
            outcome.accepted = false;
            outcome.action = DnDConstants.ACTION_NONE;
            outcome.reason = "target rejected the drop: " + e;
        } finally {
            if (!outcome.dropped) {
                try {
                    dropTarget.dragExit(new DropTargetEvent(context));
                } catch (RuntimeException ignored) {
                    // the drop already failed; cleanup must not hide the reason
                }
            }
            detachPeer(context);
        }
        return outcome;
    }

    private static List<Point> pathPoints(Window window, Point start, Point end, JComponent dropComponent, int steps,
            Point localEnd) {
        List<Point> points = new ArrayList<>();
        for (int i = 1; i <= steps; i++) {
            int x = (int) Math.round(start.x + (end.x - start.x) * (double) i / steps);
            int y = (int) Math.round(start.y + (end.y - start.y) * (double) i / steps);
            Point local = SwingUtilities.convertPoint(window, x, y, dropComponent);
            if (dropComponent.contains(local) && !points.contains(local)) {
                points.add(local);
            }
        }
        if (points.isEmpty()) {
            points.add(localEnd);
        }
        return points;
    }

    private static JComponent findDropComponent(Component targetAnchor, Window window, Point end) {
        if (window == null) {
            return null;
        }
        Component top = SwingUtilities.getDeepestComponentAt(window, end.x, end.y);
        for (Component n = top; n != null && n != window; n = n.getParent()) {
            if (n instanceof JComponent) {
                JComponent jc = (JComponent) n;
                if (jc.getTransferHandler() != null && jc.getDropTarget() != null) {
                    return jc;
                }
            }
        }
        for (Component n = targetAnchor; n != null && n != window; n = n.getParent()) {
            if (n instanceof JComponent) {
                JComponent jc = (JComponent) n;
                if (jc.getTransferHandler() != null && jc.getDropTarget() != null) {
                    return jc;
                }
            }
        }
        return null;
    }

    private static Transferable createTransferable(TransferHandler handler, JComponent component) {
        try {
            return (Transferable) JdkAccess.createTransferable().invoke(handler, component);
        } catch (IllegalAccessException e) {
            throw new SwingPilotException(500, Codes.INTERNAL_ERROR,
                    "Cannot call TransferHandler.createTransferable: " + e);
        } catch (InvocationTargetException e) {
            rethrow(e.getCause());
            return null;
        }
    }

    private static void callExportDone(TransferHandler handler, JComponent component, Transferable data, int action) {
        try {
            JdkAccess.exportDone().invoke(handler, component, data, Integer.valueOf(action));
        } catch (IllegalAccessException e) {
            throw new SwingPilotException(500, Codes.INTERNAL_ERROR,
                    "Cannot call TransferHandler.exportDone: " + e);
        } catch (InvocationTargetException e) {
            rethrow(e.getCause());
        }
    }

    private static void rethrow(Throwable cause) {
        if (cause instanceof RuntimeException) {
            throw (RuntimeException) cause;
        }
        if (cause instanceof Error) {
            throw (Error) cause;
        }
        throw new SwingPilotException(500, Codes.ACTION_FAILED, "TransferHandler failed: " + cause);
    }

    private static String first(Map<String, String> p, String... names) {
        for (String name : names) {
            if (Params.has(p, name)) {
                return p.get(name);
            }
        }
        return null;
    }

    private static String actionName(int action) {
        switch (action) {
            case DnDConstants.ACTION_COPY:
                return "copy";
            case DnDConstants.ACTION_MOVE:
                return "move";
            case DnDConstants.ACTION_LINK:
                return "link";
            case DnDConstants.ACTION_COPY_OR_MOVE:
                return "copyOrMove";
            default:
                return "none";
        }
    }

    private static String actionsText(int actions) {
        List<String> names = new ArrayList<>();
        if ((actions & DnDConstants.ACTION_COPY) != 0) {
            names.add("copy");
        }
        if ((actions & DnDConstants.ACTION_MOVE) != 0) {
            names.add("move");
        }
        if ((actions & DnDConstants.ACTION_LINK) != 0) {
            names.add("link");
        }
        if (names.isEmpty()) {
            return "none";
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                text.append(", ");
            }
            text.append(names.get(i));
        }
        return text.toString();
    }

    /** A detached DropTarget whose context reports the real target component to the target's listener. */
    private static final class DetachedDropTarget extends DropTarget {
        private static final long serialVersionUID = 1L;

        private final Component target;

        DetachedDropTarget(Component target) {
            super();
            this.target = target;
        }

        @Override
        public synchronized Component getComponent() {
            return target;
        }
    }

    /**
     * Implements {@code java.awt.dnd.peer.DropTargetContextPeer} through a dynamic proxy, so the agent does
     * not reference the qualified-exported peer package at class-link time on Java 9+.
     */
    static final class PeerState implements InvocationHandler {
        private final Transferable transferable;
        private final DropTarget dropTarget;
        private final DataFlavor[] flavors;
        private int targetActions = DnDConstants.ACTION_COPY_OR_MOVE;
        private boolean dropAccepted;
        private boolean dropRejected;
        private boolean dropCompleted;
        private boolean dropSuccess;
        private int dropAction = DnDConstants.ACTION_NONE;

        PeerState(Transferable transferable, DropTarget dropTarget) {
            this.transferable = transferable;
            this.dropTarget = dropTarget;
            DataFlavor[] declared = transferable.getTransferDataFlavors();
            this.flavors = declared == null ? new DataFlavor[0] : declared;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if ("getTransferDataFlavors".equals(name)) {
                return flavors;
            }
            if ("getTransferable".equals(name)) {
                return transferable;
            }
            if ("isTransferableJVMLocal".equals(name)) {
                return Boolean.TRUE;
            }
            if ("getTargetActions".equals(name)) {
                return Integer.valueOf(targetActions);
            }
            if ("setTargetActions".equals(name)) {
                targetActions = intArg(args);
                return null;
            }
            if ("getDropTarget".equals(name)) {
                return dropTarget;
            }
            if ("acceptDrag".equals(name) || "rejectDrag".equals(name)) {
                return null;
            }
            if ("acceptDrop".equals(name)) {
                dropAccepted = true;
                dropAction = intArg(args);
                return null;
            }
            if ("rejectDrop".equals(name)) {
                dropRejected = true;
                return null;
            }
            if ("dropComplete".equals(name)) {
                dropCompleted = true;
                dropSuccess = args != null && args.length > 0 && Boolean.TRUE.equals(args[0]);
                return null;
            }
            if ("equals".equals(name)) {
                return Boolean.valueOf(args != null && args.length > 0 && proxy == args[0]);
            }
            if ("hashCode".equals(name)) {
                return Integer.valueOf(System.identityHashCode(proxy));
            }
            if ("toString".equals(name)) {
                return "SwingPilotDropTargetContextPeer";
            }
            return null;
        }

        private static int intArg(Object[] args) {
            return args == null || args.length == 0 || !(args[0] instanceof Number) ? DnDConstants.ACTION_NONE
                    : ((Number) args[0]).intValue();
        }
    }

    private static void attachPeer(DropTargetContext context, PeerState state) {
        try {
            Class<?> peerType = Class.forName("java.awt.dnd.peer.DropTargetContextPeer");
            Object proxy = Proxy.newProxyInstance(TransferDrag.class.getClassLoader(),
                    new Class<?>[]{peerType}, state);
            Method setter = peerSetter(peerType);
            setter.invoke(context, proxy);
        } catch (ClassNotFoundException e) {
            throw new SwingPilotException(500, Codes.INTERNAL_ERROR, "DropTargetContextPeer is not available: " + e);
        } catch (NoSuchMethodException e) {
            throw new SwingPilotException(500, Codes.INTERNAL_ERROR,
                    "DropTargetContext peer setter is not available: " + e);
        } catch (IllegalAccessException e) {
            throw new SwingPilotException(500, Codes.INTERNAL_ERROR,
                    "Cannot attach the drop target context peer: " + e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException) {
                throw (RuntimeException) cause;
            }
            throw new SwingPilotException(500, Codes.INTERNAL_ERROR,
                    "Cannot attach the drop target context peer: " + cause);
        }
    }

    /** Java 7/8 have public addNotify; Java 9+ has the package-private setDropTargetContextPeer. */
    private static Method peerSetter(Class<?> peerType) throws NoSuchMethodException {
        try {
            Method addNotify = DropTargetContext.class.getDeclaredMethod("addNotify", peerType);
            JdkAccess.setAccessible(addNotify);
            return addNotify;
        } catch (NoSuchMethodException e) {
            Method setter = DropTargetContext.class.getDeclaredMethod("setDropTargetContextPeer", peerType);
            JdkAccess.setAccessible(setter);
            return setter;
        }
    }

    private static void detachPeer(DropTargetContext context) {
        try {
            try {
                Method removeNotify = DropTargetContext.class.getDeclaredMethod("removeNotify");
                JdkAccess.setAccessible(removeNotify);
                removeNotify.invoke(context);
            } catch (NoSuchMethodException e) {
                Class<?> peerType = Class.forName("java.awt.dnd.peer.DropTargetContextPeer");
                Method setter = DropTargetContext.class.getDeclaredMethod("setDropTargetContextPeer", peerType);
                JdkAccess.setAccessible(setter);
                setter.invoke(context, new Object[]{null});
            }
        } catch (Exception ignored) {
            // our detached context is discarded anyway
        }
    }
}
