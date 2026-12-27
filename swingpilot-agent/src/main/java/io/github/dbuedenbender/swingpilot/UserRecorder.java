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

import io.github.dbuedenbender.swingpilot.RecorderChoices.Unsupported;
import io.github.dbuedenbender.swingpilot.RecorderLog.Step;
import io.github.dbuedenbender.swingpilot.RecorderSelector.Target;

import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.AWTEventListener;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.InputMethodEvent;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.swing.AbstractButton;
import javax.swing.ButtonGroup;
import javax.swing.DefaultButtonModel;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JScrollBar;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToggleButton;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SingleSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.plaf.basic.BasicArrowButton;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.table.JTableHeader;
import javax.swing.text.JTextComponent;
import javax.swing.tree.TreePath;

/**
 * Records what a person does in the application as steps for a replay. One global event listener sees input
 * before the component reacts: what is certain then is written at once, everything else is compared in a
 * {@link Check} right after the event. Observes only; the application's events are never consumed or changed.
 * State lives on the EDT except where noted.
 */
class UserRecorder implements AWTEventListener {

    static final String IDLE = "idle";
    static final String RECORDING = "recording";
    static final String PAUSED = "paused";
    static final String STOPPED = "stopped";

    /** Ends a recording nobody stops, so listeners do not stay in the application for good. */
    static final int TIME_LIMIT_MS = 60 * 60 * 1000;
    static final int WAIT_MS = 10000;
    private static final int MAX_NAME = 200;
    private static final int DRAG_PIXELS = 5;
    private static final long EVENTS = AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK | AWTEvent.FOCUS_EVENT_MASK
            | AWTEvent.INPUT_METHOD_EVENT_MASK;
    private static final Pattern VARIABLE = Pattern.compile("\\$\\{[^}]+\\}");
    private static final boolean MAC = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("mac");

    /** Compares the state after an event with the state before it. */
    abstract static class Check {
        abstract void run() throws Unsupported;
    }

    private static final SecureRandom RANDOM = new SecureRandom();

    private final boolean enabled;
    private final int timeLimitMs;
    private final RecorderText text = new RecorderText(this);
    private final RecorderTables tables = new RecorderTables(this);
    private final RecorderMenus menus = new RecorderMenus(this);

    /** Set from any thread; once true no listener reacts any more. */
    private volatile boolean closed;
    private volatile String state = IDLE;

    private String id;
    private String name;
    private long startedAt;
    private RecorderLog log = new RecorderLog();
    private RecorderSecrets secrets;
    /** Names that remain after the digests are gone. */
    private List<String> secretNames = Collections.emptyList();
    private Timer timer;
    private Set<Window> knownWindows;
    private long captureMaxNanos;

    private boolean capturing;
    private Check pending;
    private int gesture;
    private boolean keyboard;
    private boolean userInput;
    private int menuGesture = -1;
    private Component targetOf;
    private Target target;
    private MouseEvent lastMouse;
    /** What the current event can do with menus: it went to one, or its key can be an accelerator. */
    private boolean menuInput;
    private KeyEvent keyInput;
    private boolean menuTaken;
    private boolean buttonFired;
    /** Gesture in which the application itself fired a menu entry, or -1. */
    private int ignoredMenu = -1;
    private Watch watch;
    private TreePath editedPath;
    private Component pressed;
    private Object pressedState;
    private Point pressedAt;
    private Step pressedStep;

    UserRecorder() {
        this(isEnabled(Config.get("swingpilot.recorder", "SWINGPILOT_RECORDER")), TIME_LIMIT_MS);
    }

    UserRecorder(boolean enabled, int timeLimitMs) {
        this.enabled = enabled;
        this.timeLimitMs = timeLimitMs;
    }

    /** On by default; anything but true switches it off, so a typo cannot allow what an operator meant to forbid. */
    static boolean isEnabled(String raw) {
        return Config.isBlank(raw) || "true".equalsIgnoreCase(raw.trim());
    }

    // ---------------------------------------------------------------- endpoint

    /** Answers a {@code /record/*} request; null for an unknown path. Runs on the HTTP thread. */
    Map<String, Object> route(final String path, boolean post, final Map<String, String> p) {
        final String action = path.startsWith("/record/") ? path.substring(8) : "";
        switch (action) {
            case "status":
                break;
            case "start": case "pause": case "resume": case "stop": case "discard":
                if (!post) {
                    throw new SwingPilotException(405, Codes.METHOD_NOT_ALLOWED, "use POST");
                }
                if (!enabled) {
                    throw new SwingPilotException(403, Codes.FORBIDDEN, "recording is switched off (swingpilot.recorder)");
                }
                if (!"start".equals(action) && !Params.has(p, "recordingId")) {
                    throw new SwingPilotException(400, Codes.BAD_REQUEST, "parameter 'recordingId' is required");
                }
                break;
            default:
                return null;
        }
        return Edt.query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                String recordingId = p.get("recordingId");
                switch (action) {
                    case "start": return start(p.get("name"));
                    case "pause": return pause(recordingId);
                    case "resume": return resume(recordingId);
                    case "stop": return stop(recordingId);
                    case "discard": return discard(recordingId);
                    default: return status();
                }
            }
        });
    }

    /** Readable from any thread. */
    String state() {
        return state;
    }

    Map<String, Object> start(String recordingName) {
        if (!IDLE.equals(state)) {
            throw conflict("a recording exists already; stop or discard it first");
        }
        log = new RecorderLog();
        secrets = new RecorderSecrets();
        captureMaxNanos = 0;
        listen();
        byte[] random = new byte[8];
        RANDOM.nextBytes(random);
        StringBuilder sb = new StringBuilder();
        for (byte b : random) {
            sb.append(Character.forDigit(b >> 4 & 15, 16)).append(Character.forDigit(b & 15, 16));
        }
        id = sb.toString();
        String n = Config.isBlank(recordingName) ? RECORDING : recordingName.trim();
        name = n.length() > MAX_NAME ? n.substring(0, MAX_NAME) : n;
        startedAt = System.currentTimeMillis();
        timer = new Timer(timeLimitMs, new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                timeUp();
            }
        });
        timer.setRepeats(false);
        timer.start();
        System.err.println("[swingpilot] recording of user input started");
        return status();
    }

    Map<String, Object> pause(String recordingId) {
        require(recordingId, RECORDING);
        completeOpenWork();
        silence();
        List<Component> all = components();
        text.paused(all);
        tables.paused(all);
        state = PAUSED;
        return status();
    }

    Map<String, Object> resume(String recordingId) {
        require(recordingId, PAUSED);
        List<Component> all = components();
        text.resumed(all);
        tables.resumed(all);
        listen();
        return status();
    }

    /** Can be repeated until {@link #discard}, in case the answer gets lost. */
    Map<String, Object> stop(String recordingId) {
        require(recordingId, RECORDING, PAUSED, STOPPED);
        if (!STOPPED.equals(state)) {
            end();
        }
        Map<String, Object> result = status();
        result.put("steps", log.steps());
        return result;
    }

    Map<String, Object> discard(String recordingId) {
        require(recordingId, RECORDING, PAUSED, STOPPED);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("status", "discarded");
        result.put("recordingId", id);
        result.put("discardedSteps", log.size());
        boolean announce = !STOPPED.equals(state);
        reset();
        if (announce) {
            System.err.println("[swingpilot] recording of user input discarded");
        }
        return result;
    }

    Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", state);
        if (IDLE.equals(state)) {
            return m;
        }
        SimpleDateFormat utc = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        utc.setTimeZone(TimeZone.getTimeZone("UTC"));
        m.put("recordingId", id);
        m.put("name", name);
        m.put("startedAt", utc.format(new Date(startedAt)));
        m.put("stepCount", log.size());
        m.put("droppedSteps", log.dropped());
        List<Map<String, Object>> skipped = secrets == null ? log.skipped() : secrets.replaced(log.skipped());
        List<Map<String, Object>> warnings = secrets == null ? log.warnings() : secrets.replaced(log.warnings());
        m.put("secrets", secrets == null ? secretNames : secrets.names());
        m.put("skipped", skipped);
        m.put("warnings", warnings);
        m.put("captureMaxMs", TimeUnit.NANOSECONDS.toMillis(captureMaxNanos));
        return m;
    }

    /**
     * Any thread. Does not wait for the EDT: the caller holds the server's lock, and the EDT may be waiting for it.
     */
    void shutdown() {
        closed = true;
        boolean used = !IDLE.equals(state);
        removeEventListener();
        if (used) {
            EventQueue.invokeLater(new Runnable() {
                @Override
                public void run() {
                    reset();
                }
            });
        }
    }

    private void timeUp() {
        if (RECORDING.equals(state) || PAUSED.equals(state)) {
            end();
            log.skip("internal", "recording stopped by the time limit", null);
        }
    }

    private void end() {
        if (RECORDING.equals(state)) {
            completeOpenWork();
        }
        silence();
        timer.stop();
        try {
            log.replaceSecrets(secrets);
        } catch (RuntimeException | LinkageError | OutOfMemoryError e) {
            log = new RecorderLog(); // half replaced steps could still contain a secret
            log.internal(e);
        }
        secretNames = log.used(secrets.names());
        secrets = null;
        text.forgetPauses();
        tables.forgetPauses();
        knownWindows = null;
        state = STOPPED;
        System.err.println("[swingpilot] recording of user input stopped");
    }

    private void reset() {
        silence();
        text.forgetPauses();
        tables.forgetPauses();
        if (timer != null) {
            timer.stop();
        }
        timer = null;
        log = new RecorderLog();
        secrets = null;
        secretNames = Collections.emptyList();
        knownWindows = null;
        id = null;
        name = null;
        state = IDLE;
    }

    private void require(String recordingId, String... states) {
        boolean ok = id != null && id.equals(recordingId);
        if (!ok) {
            throw conflict(IDLE.equals(state) ? "no recording is active" : "the recordingId belongs to another recording");
        }
        for (String s : states) {
            if (s.equals(state)) {
                return;
            }
        }
        throw conflict("the recording is " + state);
    }

    private SwingPilotException conflict(String message) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("status", state);
        if (name != null) {
            details.put("name", name);
        }
        return new SwingPilotException(409, Codes.CONFLICT, message, details);
    }

    // ---------------------------------------------------------------- listeners

    private void listen() {
        if (closed) {
            throw new SwingPilotException(503, Codes.TOOLKIT_NOT_RUNNING, "the endpoint is stopping");
        }
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(this, EVENTS);
        } catch (SecurityException e) {
            throw new SwingPilotException(403, Codes.FORBIDDEN, "a security manager does not allow recording");
        }
        if (closed) {
            // shutdown ran in between and found no listener to remove
            removeEventListener();
            throw new SwingPilotException(503, Codes.TOOLKIT_NOT_RUNNING, "the endpoint is stopping");
        }
        menus.attach();
        if (knownWindows == null) {
            knownWindows = Collections.newSetFromMap(new WeakHashMap<Window, Boolean>());
        }
        knownWindows.addAll(WindowInfo.showingWindows());
        InputOrigin.setRecording(true);
        state = RECORDING;
    }

    /** Removes every listener and forgets the state of the gesture. */
    private void silence() {
        removeEventListener();
        menus.detach();
        InputOrigin.setRecording(false);
        text.drop();
        tables.drop();
        pending = null;
        targetOf = null;
        target = null;
        lastMouse = null;
        keyInput = null;
        ignoredMenu = -1;
        unwatch(watch);
        pressed = null;
        pressedState = null;
        pressedStep = null;
        userInput = false;
    }

    private void removeEventListener() {
        try {
            Toolkit.getDefaultToolkit().removeAWTEventListener(this);
        } catch (SecurityException e) {
            // it could not be added either
        }
    }

    private void completeOpenWork() {
        guarded(new Runnable() {
            @Override
            public void run() {
                flush();
                tables.finish();
                reportIgnoredMenu();
                text.close(null);
            }
        });
    }

    /** An exception here would break the application's own event, so none leaves the recorder. */
    void guarded(Runnable work) {
        if (closed || capturing || !RECORDING.equals(state) || !EventQueue.isDispatchThread()) {
            return;
        }
        long start = System.nanoTime();
        capturing = true;
        try {
            work.run();
        } catch (Throwable t) {
            failed(t);
        } finally {
            capturing = false;
            captureMaxNanos = Math.max(captureMaxNanos, System.nanoTime() - start);
        }
    }

    private void failed(Throwable t) {
        try {
            log.internal(t);
        } catch (Throwable again) {
            // out of memory or stack; the recording is worth less than the application
        }
    }

    @Override
    public void eventDispatched(final AWTEvent e) {
        switch (e.getID()) {
            case MouseEvent.MOUSE_PRESSED: case MouseEvent.MOUSE_RELEASED: case MouseEvent.MOUSE_CLICKED:
            case KeyEvent.KEY_PRESSED: case KeyEvent.KEY_TYPED: case KeyEvent.KEY_RELEASED:
            case InputMethodEvent.INPUT_METHOD_TEXT_CHANGED: case FocusEvent.FOCUS_LOST:
                break;
            default:
                return;
        }
        if (e.getSource() instanceof Component) {
            guarded(new Runnable() {
                @Override
                public void run() {
                    handle(e, (Component) e.getSource());
                }
            });
        }
    }

    /** At most one check waits; the next input runs it early, so the steps of a fast person stay in order. */
    void schedule(final Check check) {
        flush();
        pending = check;
        final Watch mine = watch;
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                guarded(new Runnable() {
                    @Override
                    public void run() {
                        if (pending == check) {
                            flush();
                        }
                        unwatch(mine);
                    }
                });
            }
        });
    }

    private void flush() {
        Check check = pending;
        pending = null;
        if (check == null) {
            return;
        }
        try {
            check.run();
        } catch (Unsupported e) {
            log.skip("selection", e.getMessage(), null);
        } catch (Throwable t) {
            failed(t);
        }
    }

    // ---------------------------------------------------------------- services for the parts

    List<? extends Component> roots() {
        return WindowInfo.showingWindows();
    }

    boolean showing(Component c) {
        return c.isShowing();
    }

    RecorderSecrets secrets() {
        return secrets;
    }

    RecorderText text() {
        return text;
    }

    RecorderTables tables() {
        return tables;
    }

    int gesture() {
        return gesture;
    }

    boolean isKeyboard() {
        return keyboard;
    }

    /** False while the last input came from SwingPilot itself. */
    boolean isUserInput() {
        return userInput;
    }

    void menuFired() {
        menuGesture = gesture;
    }

    /**
     * Whether the person chose this entry. The application can also fire entries, e.g. for a toolbar button; a replay of
     * the button does that again. One event chooses one entry, further ones are fired by its listeners.
     */
    boolean isInputFor(JMenuItem item) {
        boolean key = keyInput != null && (KeyStroke.getKeyStrokeForEvent(keyInput).equals(item.getAccelerator())
                || keyInput.isAltDown() && item.getMnemonic() != 0 && item.getMnemonic() == keyInput.getKeyCode());
        if (!menuTaken && !buttonFired && (menuInput || key)) {
            menuTaken = true;
            return true;
        }
        if (!menuTaken) {
            ignoredMenu = gesture;
        }
        return false;
    }

    private void reportIgnoredMenu() {
        if (ignoredMenu >= 0 && !log.hasGesture(ignoredMenu) && !text.isTyped()) {
            log.skip("menu", "the application fired a menu entry after input that gave no step", null);
        }
        ignoredMenu = -1;
    }

    private void nextGesture(boolean byKey) {
        reportIgnoredMenu();
        tables.nextGesture();
        gesture++;
        keyboard = byKey;
    }

    /** All components of the windows on screen, also those on hidden tabs. */
    private List<Component> components() {
        List<Component> all = new ArrayList<Component>(roots());
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i) instanceof Container) {
                all.addAll(Arrays.asList(((Container) all.get(i)).getComponents()));
            }
        }
        return all;
    }

    /** Selector of the component; kept until the next mouse press or focus change. */
    Target target(Component c) {
        if (targetOf != c) {
            target = showing(c) ? RecorderSelector.resolve(c, roots()) : null;
            targetOf = c;
        }
        return target;
    }

    Step last() {
        return log.last();
    }

    void removeLast() {
        log.removeLast();
    }

    void skip(String action, String reason, Component c, Target t) {
        log.skip(action, reason, t == null || t.sensitive ? Selectors.typeName(c) : t.selector);
    }

    /** Has a selector, holds no secret and is not denied; otherwise the action goes to the skipped ones. */
    boolean permitted(String action, Target t, Component c) {
        if (t == null) {
            skip(action, "no selector for the component", c, null);
            return false;
        }
        if (t.sensitive) {
            skip(action, "sensitive component", c, t);
            return false;
        }
        return allowed(action, t, c);
    }

    /** A replay would be refused by the deny list. */
    boolean allowed(String action, Target t, Component c) {
        try {
            DenyList.checkDenied(t.selector, c);
            if (c instanceof JTabbedPane && "tab".equals(action)) {
                DenyList.checkTab((JTabbedPane) c, ((JTabbedPane) c).getSelectedIndex());
            }
            return true;
        } catch (SwingPilotException e) {
            skip(action, e.code + ": " + e.getMessage(), c, t);
            return false;
        }
    }

    boolean keyAllowed(Target t, Component c, KeyStroke key) {
        try {
            DenyList.checkKey(c, key);
            return true;
        } catch (SwingPilotException e) {
            skip("key", e.code + ": " + e.getMessage(), c, t);
            return false;
        }
    }

    /** Writes a step after the text edit that precedes it; false if it was left out. */
    boolean add(Step s) {
        tables.beforeStep();
        if (!s.keepsEdit) {
            text.close(null);
        }
        s.gesture = gesture;
        s.keyboard = keyboard;
        if (!isWritable(s)) {
            return false;
        }
        Component c = s.component.get();
        Step last = log.last();
        if (last != null && s.merge != null && s.merge.equals(last.merge) && c != null && last.component.get() == c
                && (last.gesture == s.gesture || last.keyboard && s.keyboard)) {
            log.removeLast();
        }
        for (Iterator<Window> known = knownWindows.iterator(); known.hasNext();) {
            if (!known.next().isShowing()) {
                known.remove(); // when it is shown again a replay has to wait again
            }
        }
        Step first = s;
        Window window = c == null ? null : c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
        if (window != null && knownWindows.add(window)) {
            // the application may open the window from a background thread
            Step wait = new Step(s.action, "swing_wait_for", c);
            for (String key : new String[]{"selector", "within", "nth"}) {
                if (s.args.containsKey(key)) {
                    wait.with(key, s.args.get(key));
                }
            }
            first = wait.with("visible", true).with("timeoutMs", WAIT_MS);
            log.add(first);
        }
        tables.stepAdded(first);
        return log.add(s);
    }

    /** Writes the edit of a cell before a step whose action ended it; false if that step is not in the log. */
    boolean insertBefore(Step later, Step edit) {
        int position = later == null ? log.size() : log.position(later);
        if (position == log.size()) {
            return false;
        }
        edit.gesture = later.gesture;
        edit.keyboard = later.keyboard;
        if (isWritable(edit)) {
            while (RecorderTables.isClickOnCellOf(log.at(position - 1), edit)) {
                log.remove(--position);
            }
            log.insert(position, edit);
        }
        return true;
    }

    private boolean isWritable(Step s) {
        for (Map.Entry<String, Object> arg : s.args.entrySet()) {
            boolean own = s.variable && ("text".equals(arg.getKey()) || "value".equals(arg.getKey()));
            if (!own && arg.getValue() instanceof String && VARIABLE.matcher((String) arg.getValue()).find()) {
                log.skip(s.action, "contains ${...}, which a replay would read as a variable",
                        s.target() == null ? null : String.valueOf(s.target()));
                return false;
            }
        }
        return true;
    }

    // ---------------------------------------------------------------- what the input means

    /**
     * The component a person means: a table for its editor and header, a combo box for its popup, but no scroll
     * bars or split pane dividers.
     */
    static Component semantic(Component source) {
        Component inner = source instanceof JTabbedPane ? source : null;
        Component outer = null;
        for (Component n = source; n != null && !(n instanceof Window); ) {
            if (n instanceof JScrollBar || n instanceof BasicSplitPaneDivider
                    || n instanceof BasicArrowButton && n.getParent() instanceof JTabbedPane) {
                return null;
            }
            if (n instanceof JTableHeader) {
                return ((JTableHeader) n).getTable();
            }
            if (n instanceof JTable || n instanceof JTree || n instanceof JComboBox || n instanceof JSpinner
                    || n instanceof JSlider) {
                outer = n;
            } else if (inner == null && (n instanceof JList || n instanceof JTextComponent || n instanceof AbstractButton)) {
                inner = n;
            }
            if (n instanceof JPopupMenu) {
                n = ((JPopupMenu) n).getInvoker();
                if (!(n instanceof JComboBox)) {
                    break;
                }
            } else {
                n = n.getParent();
            }
        }
        return outer != null ? outer : inner;
    }

    static JList<?> comboPopupList(Component source) {
        JPopupMenu popup = source instanceof JList
                ? (JPopupMenu) SwingUtilities.getAncestorOfClass(JPopupMenu.class, source) : null;
        return popup != null && popup.getInvoker() instanceof JComboBox ? (JList<?>) source : null;
    }

    /** Whether releasing the mouse button or SPACE now fires the button. */
    static boolean willFire(AbstractButton b) {
        return b.isEnabled() && b.getModel().isArmed() && b.getModel().isPressed();
    }

    static boolean hasApplicationMouseListener(Component c) {
        for (MouseListener l : c.getMouseListeners()) {
            if (!isPlatformClass(l)) {
                return true;
            }
        }
        return false;
    }

    static boolean isPlatformClass(Object o) {
        String type = o.getClass().getName();
        return type.startsWith("java.") || type.startsWith("javax.") || type.startsWith("sun.") || type.startsWith("com.sun.");
    }

    private void handle(AWTEvent e, Component source) {
        if (e instanceof FocusEvent) {
            if (!((FocusEvent) e).isTemporary()) {
                focusLost(source);
            }
            return;
        }
        userInput = !InputOrigin.isRobotActive() && !(e instanceof InputEvent && InputOrigin.isOwn((InputEvent) e));
        if (!userInput) {
            return;
        }
        InputOrigin.userEvent();
        if (e instanceof MouseEvent && isForwarded((MouseEvent) e, source)) {
            return;
        }
        menuInput = RecorderMenus.isPart(source) || RecorderMenus.isOpen();
        keyInput = e instanceof KeyEvent ? (KeyEvent) e : null;
        menuTaken = false;
        buttonFired = false;
        if (e instanceof MouseEvent) {
            MouseEvent m = (MouseEvent) e;
            lastMouse = m;
            flush();
            mouse(m, source);
        } else {
            flush();
            if (e instanceof KeyEvent) {
                key((KeyEvent) e, source);
            } else if (!RecorderMenus.isOpen()) {
                text.open(semanticOr(source), true);
            }
        }
    }

    /** A table hands its mouse events on to the cell editor as new events. */
    private boolean isForwarded(MouseEvent e, Component source) {
        return lastMouse != null && lastMouse.getID() == e.getID() && lastMouse.getWhen() == e.getWhen()
                && lastMouse.getClickCount() == e.getClickCount() && lastMouse.getSource() != source
                && SwingUtilities.isDescendingFrom(source, (Component) lastMouse.getSource());
    }

    private static Component semanticOr(Component source) {
        Component c = semantic(source);
        return c == null ? source : c;
    }

    private void focusLost(Component source) {
        targetOf = null;
        text.focusLost(source);
        Component c = semantic(source);
        if (c instanceof JSpinner) {
            schedule(choiceCheck(c, RecorderChoices.state(c), null));
        } else if (c instanceof JTable && ((JTable) c).isEditing()) {
            flush();
            tables.capture(null, false);
            tables.settleLater((JTable) c);
        }
    }

    // ---------------------------------------------------------------- mouse

    private void mouse(MouseEvent e, Component source) {
        boolean press = e.getID() == MouseEvent.MOUSE_PRESSED;
        if (press) {
            nextGesture(false);
            targetOf = null;
        }
        if (RecorderMenus.isPart(source)) {
            tables.capture(null, false); // the entry can end the edit
            menus.attach(source);
            return;
        }
        Component c = semantic(source);
        tables.capture(comboPopupList(source), false);
        if (press) {
            mousePressed(e, source, c);
        } else if (SwingUtilities.isLeftMouseButton(e)) {
            if (e.getID() == MouseEvent.MOUSE_RELEASED) {
                mouseReleased(e, source, c);
            } else if (source instanceof JTableHeader && c != null) {
                tables.headerClicked((JTable) c, e.getPoint(), hasApplicationMouseListener(source));
            }
        }
    }

    private void mousePressed(MouseEvent e, Component source, Component c) {
        pressed = null;
        pressedState = null;
        pressedStep = null;
        if (RecorderText.field(c) != null && comboPopupList(source) == null) {
            // the middle button pastes on X11
            text.open(c, SwingUtilities.isMiddleMouseButton(e));
        }
        if (e.isPopupTrigger() || SwingUtilities.isRightMouseButton(e) || MAC && e.isControlDown()) {
            Component on = c == null ? source : c;
            menus.setOrigin(on, SwingUtilities.convertPoint(source, e.getPoint(), on));
            return;
        }
        if (!SwingUtilities.isLeftMouseButton(e) || source instanceof JTableHeader) {
            return;
        }
        menus.clearOrigin();
        if (c == null) {
            if (source.isEnabled() && hasApplicationMouseListener(source)) {
                customClick(source, e);
            }
        } else if (c instanceof JTable) {
            tables.pressed(e, source, (JTable) c);
        } else if (c instanceof JTree) {
            schedule(treeCheck((JTree) c, e.getPoint(), e.getClickCount()));
        } else if (c instanceof JSlider || c instanceof JSpinner) {
            pressed = c;
            pressedState = RecorderChoices.state(c);
            target(c);
        } else if (c instanceof JList) {
            listPressed((JList<?>) c, e);
        } else if (RecorderChoices.supports(c) && comboPopupList(source) == null && RecorderText.field(c) == null) {
            schedule(choiceCheck(c, RecorderChoices.state(c), null));
        }
    }

    private void mouseReleased(MouseEvent e, Component source, Component c) {
        JList<?> popup = comboPopupList(source);
        if (c instanceof JTable) {
            if (!(source instanceof JTableHeader)) {
                tables.released((JTable) c);
            }
        } else if (popup != null) {
            comboPicked((JComboBox<?>) c, popup.getSelectedIndex());
        } else if (c instanceof AbstractButton) {
            if (willFire((AbstractButton) c)) {
                button((AbstractButton) c);
            }
        } else if (c instanceof JSlider || c instanceof JSpinner) {
            if (c == pressed) {
                schedule(choiceCheck(c, pressedState, null));
            }
        } else if (c instanceof JTree) {
            schedule(treeCheck((JTree) c, e.getPoint(), 0));
        } else if (c instanceof JList || c instanceof JComboBox && RecorderText.field(c) == null) {
            schedule(choiceCheck(c, RecorderChoices.state(c), null));
        } else if (c == null && source == pressed && pressedStep != null && pressedStep == log.last()
                && e.getPoint().distance(pressedAt) > DRAG_PIXELS) {
            log.removeLast();
            log.skip("click", "drag inside the component", String.valueOf(pressedStep.target()));
        }
    }

    /** Written before the application's listener can replace the items. */
    private void comboPicked(JComboBox<?> combo, int index) {
        if (RecorderText.field(combo) != null) {
            text.drop();
        }
        Target t = target(combo);
        if (index >= 0 && index < combo.getItemCount() && permitted("select", t, combo)) {
            add(RecorderChoices.selectStep(combo, t, index));
        }
    }

    private void listPressed(final JList<?> list, MouseEvent e) {
        final Check selection = choiceCheck(list, RecorderChoices.state(list), null);
        int index = e.getClickCount() == 2 ? list.locationToIndex(e.getPoint()) : -1;
        final Point at = index >= 0 && list.getCellBounds(index, index).contains(e.getPoint())
                ? RecorderChoices.entryPoint(list, e.getPoint()) : null;
        final Target t = target(list);
        schedule(new Check() {
            @Override
            void run() throws Unsupported {
                selection.run();
                if (at != null) {
                    doubleClick(list, t, at);
                }
            }
        });
    }

    private void doubleClick(Component c, Target t, Point at) {
        if (permitted("click", t, c)) {
            add(t.step("click", "swing_click", c).with("mode", "mouse").with("clicks", 2).with("x", at.x).with("y", at.y)
                    .warn("position inside the component recorded"));
        }
    }

    private void customClick(Component c, MouseEvent e) {
        pressed = c;
        pressedAt = e.getPoint();
        Step last = log.last();
        if (e.getClickCount() == 2 && last != null && last.component.get() == c && "swing_click".equals(last.tool)) {
            last.with("clicks", 2);
            return;
        }
        Target t = target(c);
        if (e.getClickCount() > 2 || !permitted("click", t, c)) {
            return;
        }
        Step s = t.step("click", "swing_click", c).with("mode", "mouse");
        if (!(c instanceof JLabel)) {
            s.with("x", e.getX()).with("y", e.getY()).warn("position inside the component recorded");
        }
        if (add(s)) {
            pressedStep = s;
        }
    }

    private void button(final AbstractButton b) {
        buttonFired = true;
        final Target t = target(b);
        boolean toggle = b instanceof JToggleButton;
        if (toggle && b.isSelected() && group(b) != null || !permitted(toggle ? "toggle" : "click", t, b)) {
            return;
        }
        if (!toggle) {
            Step s = t.step("click", "swing_click", b);
            add(hasApplicationMouseListener(b) ? s.with("mode", "mouse") : s);
            return;
        }
        final boolean checked = !b.isSelected();
        final Step s = t.step("toggle", "swing_set_checked", b).with("checked", checked);
        if (add(s)) {
            schedule(new Check() {
                @Override
                void run() {
                    // a listener reverted the state, which swing_set_checked reports as an error
                    if (b.isSelected() != checked && log.last() == s) {
                        log.removeLast();
                        add(t.step("click", "swing_click", b));
                    }
                }
            });
        }
    }

    private static ButtonGroup group(AbstractButton b) {
        return b.getModel() instanceof DefaultButtonModel ? ((DefaultButtonModel) b.getModel()).getGroup() : null;
    }

    // ---------------------------------------------------------------- keyboard

    private void key(KeyEvent e, Component source) {
        if (e.getID() == KeyEvent.KEY_PRESSED && RecorderKeys.isModifier(e.getKeyCode()) && !hasCharacter(e)) {
            return;
        }
        tables.capture(null, true);
        if (e.getID() == KeyEvent.KEY_PRESSED) {
            nextGesture(true);
        }
        if (RecorderMenus.isOpen()) {
            menus.attachOpen();
            return;
        }
        Component c = semanticOr(source);
        if (e.getID() == KeyEvent.KEY_PRESSED) {
            keyPressed(e, source, c);
        } else if (e.getID() == KeyEvent.KEY_TYPED) {
            if (RecorderText.field(c) != null) {
                if (hasCharacter(e)) {
                    text.open(c, true);
                }
            } else {
                schedule(keyCheck(c, null));
            }
        } else if (e.getKeyCode() == KeyEvent.VK_SPACE) {
            if (c instanceof JTable) {
                tables.released((JTable) c);
            } else if (c instanceof AbstractButton && willFire((AbstractButton) c)) {
                button((AbstractButton) c);
            }
        }
    }

    private static boolean hasCharacter(KeyEvent e) {
        return e.getKeyChar() != KeyEvent.CHAR_UNDEFINED && !Character.isISOControl(e.getKeyChar());
    }

    private void keyPressed(KeyEvent e, Component source, Component c) {
        if (RecorderKeys.opensContextMenu(e)) {
            menus.setOrigin(c, null);
            return;
        }
        boolean accelerator = (RecorderKeys.isFunctionKey(e.getKeyCode())
                || (e.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.META_DOWN_MASK)) != 0)
                && menus.listenToAccelerator(source, KeyStroke.getKeyStrokeForEvent(e));
        // the tabbed pane around the focused component also takes some keys, e.g. CTRL+PAGE_DOWN
        final Component pane = SwingUtilities.getAncestorOfClass(JTabbedPane.class, c);
        final boolean paneKey = pane != null && (e.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK)) != 0
                && RecorderKeys.isBound(pane, JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, KeyStroke.getKeyStrokeForEvent(e));
        boolean escape = RecorderKeys.isPlain(e, KeyEvent.VK_ESCAPE);
        boolean enter = RecorderKeys.isPlain(e, KeyEvent.VK_ENTER);
        if (RecorderText.field(c) == null) {
            if (escape && c instanceof JTable) {
                tables.escaped();
            }
            if (hasCharacter(e)) {
                treeEdit(c);
            }
            final KeyStep step = new KeyStep(keyStep(c, e));
            final Check own = keyCheck(c, e, step);
            final Object tab = paneKey ? RecorderChoices.state(pane) : null;
            final Check tabs = paneKey ? choiceCheck(pane, tab, null) : null;
            schedule(tabs == null ? own : new Check() {
                @Override
                void run() throws Unsupported {
                    if (!tab.equals(RecorderChoices.state(pane))) {
                        step.step = null; // the new tab is recorded
                    }
                    own.run();
                    tabs.run();
                }
            });
            return;
        }
        boolean combo = c instanceof JComboBox;
        text.open(c, combo || c instanceof JFormattedTextField || RecorderKeys.canEdit(e)
                || enter && RecorderText.isMultiLine(RecorderText.field(c)));
        if (paneKey) {
            schedule(choiceCheck(pane, RecorderChoices.state(pane), null));
            return;
        }
        if (combo && ((JComboBox<?>) c).isPopupVisible() && (enter || escape)) {
            // ENTER takes the highlighted entry over; the text changes with it
            schedule(new Check() {
                @Override
                void run() {
                    text.close(null);
                }
            });
            return;
        }
        if (enter && !RecorderText.isMultiLine(RecorderText.field(c)) && text.close("enter")) {
            return;
        }
        if (RecorderKeys.isPlain(e, KeyEvent.VK_TAB) && !combo && RecorderText.tabLeaves(c)) {
            text.close("tab");
            return;
        }
        final Step s = enter && RecorderText.isMultiLine(RecorderText.field(c)) ? null : keyStep(c, e);
        if (s == null) {
            return;
        }
        if (escape) {
            text.escaped();
            s.keepsEdit = true;
        }
        if (accelerator || e.isAltDown() || e.getKeyCode() == KeyEvent.VK_F10 || combo && RecorderKeys.isBound(c,
                JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT, KeyStroke.getKeyStrokeForEvent(e))) {
            schedule(keyCheck(c, e, new KeyStep(s)));
        } else {
            add(s);
        }
    }

    /** The new text of a tree item is in no step. */
    private void treeEdit(Component c) {
        TreePath path = c instanceof JTree ? ((JTree) c).getEditingPath() : null;
        if (path != null && path != editedPath) {
            skip("tree", "text typed into a tree item cannot be replayed", c, target(c));
        }
        editedPath = path;
    }

    /** The key as a step, or null when its effect is recorded instead or it could reveal typed text. */
    private Step keyStep(Component c, KeyEvent e) {
        boolean tree = c instanceof JTree && ((JTree) c).isEditing();
        boolean editing = c instanceof JTable && ((JTable) c).isEditing();
        boolean popup = c instanceof JComboBox && ((JComboBox<?>) c).isPopupVisible();
        int code = e.getKeyCode();
        if ((editing || tree || popup) && (code == KeyEvent.VK_ENTER || code == KeyEvent.VK_ESCAPE)) {
            return null;
        }
        Component input = editing ? ((JTable) c).getEditorComponent() : e.getComponent();
        JTextComponent field = RecorderText.field(input);
        if (field != null && e.getModifiersEx() != 0 && RecorderKeys.isTextAction(field, KeyStroke.getKeyStrokeForEvent(e))) {
            return null;
        }
        Target t = target(c);
        boolean secret = editing && RecorderTables.isSensitive((JTable) c, ((JTable) c).getEditingRow(),
                ((JTable) c).getEditingColumn());
        RecorderKeys.Place place = t == null || t.sensitive || secret ? RecorderKeys.Place.SENSITIVE_TEXT
                : RecorderText.field(c) != null || c instanceof JSpinner || editing || tree ? RecorderKeys.Place.TEXT
                : c instanceof JTable || c instanceof JTree || RecorderChoices.supports(c) ? RecorderKeys.Place.CHOICE
                : RecorderKeys.Place.OTHER;
        String key = RecorderKeys.isStep(e, place, MAC) ? RecorderKeys.name(code) : null;
        if (key == null) {
            return null;
        }
        if (t == null) {
            skip("key", "no selector for the component", c, null);
            return null;
        }
        if (!keyAllowed(t, c, KeyStroke.getKeyStrokeForEvent(e))) {
            return null;
        }
        Step s = t.step("key", "swing_press_key", c).with("key", key);
        String modifiers = RecorderKeys.modifiers(e.getModifiersEx());
        return modifiers == null ? s : s.with("modifiers", modifiers);
    }

    /** The step for a key, unless the check after the key finds that its effect is recorded in another way. */
    final class KeyStep {
        Step step;

        KeyStep(Step step) {
            this.step = step;
        }

        boolean write() {
            // a replay chooses the menu entry by its path, so the key that opened the menu would leave it open
            return step != null && !RecorderMenus.isMenuBarOpen() && add(step);
        }
    }

    private Check keyCheck(Component c, Step key) {
        return keyCheck(c, null, new KeyStep(key));
    }

    /** Writes the key step, or without one the change the key made in the component; never both. */
    private Check keyCheck(Component c, KeyEvent e, final KeyStep key) {
        final int at = gesture;
        boolean enter = e != null && RecorderKeys.isPlain(e, KeyEvent.VK_ENTER);
        final Check change = c instanceof JTable
                ? tables.keyCheck((JTable) c, e == null ? null : KeyStroke.getKeyStrokeForEvent(e), key)
                : c instanceof JSpinner && key.step != null && !enter ? spinnerCheck((JSpinner) c, key)
                : c instanceof JSpinner ? choiceCheck(c, RecorderChoices.state(c), key.step)
                : key.step != null ? openCheck(c, e, key)
                : c instanceof JTree ? treeCheck((JTree) c, null, 0)
                : c instanceof JRadioButton ? radioCheck((JRadioButton) c)
                : RecorderChoices.supports(c) && RecorderText.field(c) == null ? choiceCheck(c, RecorderChoices.state(c), null)
                : null;
        return new Check() {
            @Override
            void run() throws Unsupported {
                if (menuGesture != at && change != null) {
                    change.run();
                }
            }
        };
    }

    /** A key that opens the list of a combo box or the editor of a tree item is no step: a replay would leave it open. */
    private Check openCheck(final Component c, KeyEvent e, final KeyStep key) {
        final KeyStroke stroke = e == null ? null : KeyStroke.getKeyStrokeForEvent(e);
        final boolean before = isOpen(c);
        return new Check() {
            @Override
            void run() {
                if (!RecorderKeys.onlyOpens(c, stroke, before, isOpen(c))) {
                    key.write();
                }
            }
        };
    }

    private static boolean isOpen(Component c) {
        return c instanceof JComboBox ? ((JComboBox<?>) c).isPopupVisible() : c instanceof JTree && ((JTree) c).isEditing();
    }

    /** Other keys than ENTER leave the typed value alone, so a change comes from the application's reaction. */
    private Check spinnerCheck(final JSpinner spinner, final KeyStep key) {
        final Object before = spinner.getValue();
        return new Check() {
            @Override
            void run() {
                Object after = spinner.getValue();
                if (key.write() && (before == null ? after != null : !before.equals(after))) {
                    key.step.warn("the key also changed the value of the spinner; a value typed before it is not in the plan");
                }
            }
        };
    }

    /** The arrow keys select the next radio button of a group. */
    private Check radioCheck(JRadioButton b) {
        final ButtonGroup group = group(b);
        final Object before = group == null ? null : group.getSelection();
        return new Check() {
            @Override
            void run() {
                if (group == null || group.getSelection() == before) {
                    return;
                }
                for (Enumeration<AbstractButton> all = group.getElements(); all.hasMoreElements();) {
                    AbstractButton selected = all.nextElement();
                    if (selected.getModel() == group.getSelection()) {
                        Target t = target(selected);
                        if (permitted("toggle", t, selected)) {
                            add(t.step("toggle", "swing_set_checked", selected).with("checked", true));
                        }
                    }
                }
            }
        };
    }

    // ---------------------------------------------------------------- selections

    /** {@code otherwise} is written when nothing changed (ENTER in a spinner). */
    private Check choiceCheck(final Component c, final Object before, final Step otherwise) {
        final Target t = target(c);
        final Watch w = new Watch(c, t, before);
        unwatch(watch);
        watch = w;
        w.install();
        return new Check() {
            @Override
            void run() {
                w.over = true;
                if (w.written) {
                    return;
                }
                Object after = w.unchanged ? before : RecorderChoices.state(c);
                if (before == null ? after == null : before.equals(after)) {
                    if (otherwise != null) {
                        add(otherwise);
                    }
                    return;
                }
                choice(c, t);
            }
        };
    }

    private void choice(Component c, Target t) {
        String action = c instanceof JTabbedPane ? "tab" : c instanceof JSlider || c instanceof JSpinner ? "value" : "select";
        if (!permitted(action, t, c)) {
            return;
        }
        try {
            add(RecorderChoices.step(c, t));
        } catch (Unsupported e) {
            skip(action, e.getMessage(), c, t);
        }
    }

    private void unwatch(Watch w) {
        if (w != null) {
            w.over = true;
            w.remove();
            if (watch == w) {
                watch = null;
            }
        }
    }

    /**
     * Writes a choice as soon as it is made. Swing calls the listener added last first, so this comes before the
     * listeners of the application, which can change the choice or the entries again.
     */
    private final class Watch implements ListSelectionListener, ChangeListener, ItemListener {
        private final Component c;
        private final Target t;
        private final Object before;
        private Object source;
        private boolean over;
        private boolean written;
        /** The person's part is over without a change; what follows is done by listeners. */
        private boolean unchanged;

        Watch(Component c, Target t, Object before) {
            this.c = c;
            this.t = t;
            this.before = before;
        }

        void install() {
            if (c instanceof JList) {
                source = ((JList<?>) c).getSelectionModel();
                ((ListSelectionModel) source).addListSelectionListener(this);
            } else if (c instanceof JTabbedPane) {
                source = ((JTabbedPane) c).getModel();
                ((SingleSelectionModel) source).addChangeListener(this);
            } else if (c instanceof JComboBox) {
                source = c;
                ((JComboBox<?>) c).addItemListener(this);
            }
        }

        void remove() {
            if (source instanceof ListSelectionModel) {
                ((ListSelectionModel) source).removeListSelectionListener(this);
            } else if (source instanceof SingleSelectionModel) {
                ((SingleSelectionModel) source).removeChangeListener(this);
            } else if (source instanceof JComboBox) {
                ((JComboBox<?>) source).removeItemListener(this);
            }
            source = null;
        }

        private void changed(final boolean complete) {
            if (over || written || unchanged || !userInput || InputOrigin.isAgentTask()) {
                return;
            }
            guarded(new Runnable() {
                @Override
                public void run() {
                    Object now = RecorderChoices.state(c);
                    if (before == null ? now != null : !before.equals(now)) {
                        written = true;
                        choice(c, t);
                    } else {
                        unchanged = complete;
                    }
                }
            });
        }

        @Override
        public void valueChanged(ListSelectionEvent e) {
            changed(!e.getValueIsAdjusting());
        }

        @Override
        public void stateChanged(ChangeEvent e) {
            changed(false);
        }

        @Override
        public void itemStateChanged(ItemEvent e) {
            changed(false);
        }
    }

    /** {@code point} is null for keys, which act on the lead row. */
    private Check treeCheck(final JTree tree, Point point, final int clicks) {
        final Target t = target(tree);
        final TreePath[] before = tree.getSelectionPaths();
        TreePath path = tree.getLeadSelectionPath();
        if (point != null) {
            int row = tree.getClosestRowForLocation(point.x, point.y);
            Rectangle bounds = row < 0 ? null : tree.getRowBounds(row);
            path = bounds == null || point.y < bounds.y || point.y >= bounds.y + bounds.height ? null : tree.getPathForRow(row);
        }
        final TreePath at = path;
        final boolean expanded = at != null && tree.isExpanded(at);
        // the click may close or rebuild the tree, so describe the item now
        final Step item = at == null || t == null || t.sensitive ? null : describe(tree, at);
        final Point centre = clicks == 2 && tree.getPathForLocation(point.x, point.y) != null
                && hasApplicationMouseListener(tree) ? RecorderChoices.entryPoint(tree, point) : null;
        return new Check() {
            @Override
            void run() {
                TreePath[] after = tree.getSelectionPaths();
                boolean toggled = at != null && tree.isExpanded(at) != expanded;
                boolean selected = !Arrays.equals(before, after);
                if (!toggled && !selected && centre == null || !permitted("tree", t, tree)) {
                    return;
                }
                if (centre != null) {
                    // replaying the double click also expands or collapses the item
                    doubleClick(tree, t, centre);
                    return;
                }
                if (toggled) {
                    treeStep(tree, t.step("tree", "swing_set_expanded", tree), at, item, at, t, !expanded);
                }
                if (selected && !(toggled && expanded && isBelow(at, before))) {
                    treeSelection(tree, t, after, at, item);
                }
            }
        };
    }

    private Step describe(JTree tree, TreePath path) {
        try {
            return RecorderChoices.treeItem(new Step("tree", "", tree), tree, path);
        } catch (Unsupported e) {
            return null;
        }
    }

    /** Collapsing an item moves the selection from inside it to the item, on replay as well. */
    private static boolean isBelow(TreePath item, TreePath[] selection) {
        if (selection != null) {
            for (TreePath path : selection) {
                if (item.isDescendant(path) && !item.equals(path)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void treeSelection(JTree tree, Target t, TreePath[] after, TreePath at, Step item) {
        if (after == null || after.length == 0) {
            Step s = t.step("selection", "swing_selection", tree).with("action", "clear");
            s.merge = "selection";
            add(s);
        } else if (after.length > 1) {
            skip("tree", "several tree items selected", tree, t);
        } else {
            Step s = t.step("select", "swing_select", tree);
            s.merge = "selection";
            treeStep(tree, s, after[0], item, at, t, null);
        }
    }

    private void treeStep(JTree tree, Step s, TreePath path, Step item, TreePath described, Target t, Boolean expanded) {
        Step d = path.equals(described) ? item : describe(tree, path);
        if (d == null) {
            skip("tree", "the tree item is not visible", tree, t);
            return;
        }
        s.args.putAll(d.args);
        s.warnings.addAll(d.warnings);
        add(expanded == null ? s : s.with("expanded", expanded));
    }
}
