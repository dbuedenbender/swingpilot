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
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.EventQueue;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import javax.swing.UIManager;
import javax.swing.WindowConstants;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * Selectors, default windows and window actions while modal dialogs are open. Needs a display ({@code
 * -Dtest.headless=false}). Which window has the focus is up to the desktop, so choices that depend on it are
 * tested with the focused window as an argument.
 */
@Category(UiTest.class)
public class ModalityUiTest {

    private final List<Window> opened = new ArrayList<>();
    private volatile String clicked = "";
    private JFrame main;

    @Before
    public void start() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        System.setProperty("swingpilot.dangerous", "true");
        SwingPilotServer.start(0, "none");
        main = frame("Main", "Twin", "OK");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JMenuBar bar = new JMenuBar();
                JMenu file = new JMenu("File");
                JMenuItem save = new JMenuItem("Store");
                save.addActionListener(record("Main/Store"));
                file.add(save);
                file.addSeparator();
                bar.add(file);
                main.setJMenuBar(bar);
                main.getRootPane().setDefaultButton((JButton) Selectors.findAll("text=OK", Arrays.asList(main)).get(0));
                main.validate();
            }
        });
    }

    @After
    public void stop() throws Exception {
        SwingPilotServer.stop();
        System.clearProperty("swingpilot.dangerous");
        System.clearProperty("swingpilot.deny");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                for (int i = opened.size() - 1; i >= 0; i--) {
                    opened.get(i).dispose();
                }
            }
        });
    }

    private ActionListener record(final String what) {
        return new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                clicked = what;
            }
        };
    }

    private void fill(Container content, String title, String... buttons) {
        content.setLayout(new FlowLayout());
        for (String text : buttons) {
            JButton b = new JButton(text);
            b.setToolTipText("tip " + text);
            b.addActionListener(record(title + "/" + text));
            content.add(b);
        }
    }

    private JFrame frame(final String title, final String... buttons) {
        return Edt.query(new Callable<JFrame>() {
            @Override
            public JFrame call() {
                JFrame f = new JFrame(title);
                opened.add(f);
                fill(f.getContentPane(), title, buttons);
                f.setSize(320, 160);
                f.setVisible(true);
                return f;
            }
        });
    }

    private JDialog dialog(final Window owner, final String title, final Dialog.ModalityType type, final String... buttons)
            throws Exception {
        final JDialog d = Edt.query(new Callable<JDialog>() {
            @Override
            public JDialog call() {
                JDialog dialog = new JDialog(owner, title, type);
                opened.add(dialog);
                fill(dialog.getContentPane(), title, buttons);
                dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
                dialog.setSize(280, 140);
                return dialog;
            }
        });
        show(d);
        return d;
    }

    /** setVisible of a modal dialog blocks until it closes. */
    private static void show(final Window w) throws Exception {
        EventQueue.invokeLater(new Runnable() {
            @Override
            public void run() {
                w.setVisible(true);
            }
        });
        long end = System.currentTimeMillis() + 5000;
        while (!showing(w) && System.currentTimeMillis() < end) {
            Thread.sleep(20);
        }
        assertTrue(showing(w));
        Edt.idle();
    }

    private static boolean showing(final Window w) {
        return Edt.query(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                return w.isShowing();
            }
        });
    }

    private static String q(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static Map<?, ?> post(String path, String body) throws Exception {
        RawHttp r = RawHttp.post(path, body, "X-SwingPilot-Client: test");
        assertEquals(path + " " + body + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static RawHttp postRaw(String path, String body) throws Exception {
        return RawHttp.post(path, body, "X-SwingPilot-Client: test");
    }

    private static Map<?, ?> get(String path) throws Exception {
        RawHttp r = RawHttp.get(path);
        assertEquals(path + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static Map<?, ?> windowEntry(String title) throws Exception {
        for (Object item : (List<?>) Json.parse(RawHttp.get("/windows").body)) {
            if (title.equals(((Map<?, ?>) item).get("title"))) {
                return (Map<?, ?>) item;
            }
        }
        throw new AssertionError("no window " + title);
    }

    private static Dialog blocker(final Window w, final List<? extends Dialog> modals, final Window focused) {
        return Edt.query(new Callable<Dialog>() {
            @Override
            public Dialog call() {
                return Modality.blocker(w, new ArrayList<Dialog>(modals), focused);
            }
        });
    }

    private static Dialog active(final List<? extends Dialog> modals, final Window focused) {
        return Edt.query(new Callable<Dialog>() {
            @Override
            public Dialog call() {
                return Modality.active(new ArrayList<Dialog>(modals), focused);
            }
        });
    }

    private static Window defaultWindow(final Window focused) {
        return Edt.query(new Callable<Window>() {
            @Override
            public Window call() {
                return Modality.defaultWindow(WindowInfo.showingWindows(), Modality.modals(), focused);
            }
        });
    }

    // ---------------------------------------------------------------- selectors

    @Test
    public void matchesInTheModalDialogComeFirst() throws Exception {
        dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        for (String selector : new String[]{"text=Twin", "tooltip=tip Twin", "JButton"}) {
            assertEquals(selector, "Ask", get("/node?selector=" + q(selector)).get("windowTitle"));
        }
        Map<?, ?> r = post("/click", "selector=" + q("text=Twin"));
        assertEquals("Ask/Twin", clicked);
        assertEquals(2L, r.get("matches"));
        assertFalse(r.containsKey("blockedBy"));
    }

    @Test
    public void actionsBehindTheModalDialogSayWhatBlocksThem() throws Exception {
        dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        Map<?, ?> r = post("/click", "selector=" + q("text=Twin") + "&nth=1");
        assertEquals("the action still runs", "Main/Twin", clicked);
        assertEquals("Ask", r.get("blockedBy"));
        assertTrue(String.valueOf(r.get("warning")), String.valueOf(r.get("warning")).contains("behind the open modal dialog 'Ask'"));

        Map<?, ?> item = post("/click", "selector=" + q("text=Store"));
        assertEquals("an item of a closed menu belongs to the window of its menu", "Ask", item.get("blockedBy"));
        Map<?, ?> key = post("/key", "key=F7&window=title:Main");
        assertEquals("Ask", key.get("blockedBy"));

        Map<?, ?> both = post("/exec", "op=contextMenu&selector=" + q("tooltip*=tip") + "&within=" + q("ref=JFrame[0]"));
        String warning = String.valueOf(both.get("warning"));
        assertTrue(warning, warning.contains("Selector matched 2") && warning.contains("behind the open modal")
                && warning.contains("no context menu opened"));
    }

    @Test
    public void withoutAModalDialogTheOrderIsUnchanged() throws Exception {
        dialog(main, "Tool", Dialog.ModalityType.MODELESS, "Twin");
        assertEquals("Main", get("/node?selector=" + q("text=Twin")).get("windowTitle"));
        Map<?, ?> r = post("/click", "selector=" + q("text=Twin"));
        assertFalse(r.containsKey("blockedBy"));
        assertFalse(windowEntry("Main").containsKey("blockedBy"));
    }

    @Test
    public void uidsOfClosedMenusResolveAndThoseOfClosedDialogsAreStale() throws Exception {
        Object item = get("/node?selector=" + q("text=Store")).get("uid");
        assertEquals("Store", get("/node?selector=uid=" + item).get("text"));
        assertTrue("shown, but outside the scope",
                RawHttp.get("/node?selector=uid=" + item + "&within=JButton").hasCode("NODE_NOT_FOUND"));

        final JDialog d = dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        String uid = "/node?selector=uid=" + get("/node?selector=" + q("text=Twin")).get("uid");
        d.setVisible(false);
        Edt.idle();
        assertTrue(RawHttp.get(uid).hasCode("STALE_UID"));
        show(d);
        assertEquals("a dialog shown again keeps its uids", "Twin", get(uid).get("text"));
    }

    @Test
    public void refsOfOwnedDialogsStartAtTheDialog() throws Exception {
        dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        String ref = String.valueOf(get("/node?selector=" + q("text=Twin")).get("ref"));
        assertTrue(ref, ref.startsWith("JDialog[0]/JRootPane[0]/"));
        assertEquals("Ask", get("/node?selector=" + q("ref=" + ref)).get("windowTitle"));
        Object uid = get("/node?selector=" + q("text=Twin")).get("uid");
        assertTrue("an owned dialog is not inside its owner",
                RawHttp.get("/node?selector=uid=" + uid + "&within=JFrame").hasCode("NODE_NOT_FOUND"));
    }

    // ---------------------------------------------------------------- modality rules

    @Test
    public void documentModalDialogsBlockOnlyTheirDocument() throws Exception {
        JFrame other = frame("Other", "Twin");
        JDialog d = dialog(other, "Doc", Dialog.ModalityType.DOCUMENT_MODAL, "Twin");
        assertNull(blocker(main, Arrays.asList(d), null));
        assertSame(d, blocker(other, Arrays.asList(d), null));
        assertEquals("a reachable window keeps its place", "Main", get("/node?selector=" + q("text=Twin")).get("windowTitle"));
        assertFalse(post("/click", "selector=" + q("text=Twin")).containsKey("blockedBy"));
        assertEquals("Main/Twin", clicked);
        assertEquals("Doc", post("/click", "selector=" + q("text=Twin") + "&nth=last").get("blockedBy"));
        assertEquals("Other/Twin", clicked);
        assertSame("a reachable window with the focus stays the default", main, defaultWindow(main));
        assertSame(d, defaultWindow(other));
        assertSame(d, defaultWindow(null));
    }

    @Test
    public void excludedWindowsStayReachable() throws Exception {
        final JFrame help = frame("Help", "Twin");
        final JFrame console = frame("Console", "Twin");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                help.setModalExclusionType(Dialog.ModalExclusionType.APPLICATION_EXCLUDE);
                console.setModalExclusionType(Dialog.ModalExclusionType.TOOLKIT_EXCLUDE);
            }
        });
        JDialog tool = dialog(help, "Index", Dialog.ModalityType.MODELESS);
        JDialog d = dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        List<JDialog> modals = Arrays.asList(d);
        assertSame(d, blocker(main, modals, null));
        assertNull(blocker(help, modals, null));
        assertNull("inherited from the owner", blocker(tool, modals, null));
        assertNull(blocker(console, modals, null));
        assertFalse(windowEntry("Help").containsKey("blockedBy"));
        assertEquals(windowEntry("Ask").get("index"), windowEntry("Main").get("blockedBy"));

        d.setVisible(false);
        JDialog toolkit = dialog(main, "Toolkit", Dialog.ModalityType.TOOLKIT_MODAL, "Twin");
        assertSame(toolkit, blocker(help, Arrays.asList(toolkit), null));
        assertNull(blocker(console, Arrays.asList(toolkit), null));
    }

    @Test
    public void nestedDialogsLeaveOnlyTheInnerOneReachable() throws Exception {
        JDialog outer = dialog(main, "Outer", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        JDialog inner = dialog(outer, "Inner", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        JDialog palette = dialog(inner, "Palette", Dialog.ModalityType.MODELESS, "Twin");
        for (List<JDialog> modals : Arrays.asList(Arrays.asList(outer, inner), Arrays.asList(inner, outer))) {
            for (Window focused : new Window[]{null, main, outer, inner, palette}) {
                assertSame(inner, blocker(main, modals, focused));
                assertSame(inner, blocker(outer, modals, focused));
                assertNull(blocker(inner, modals, focused));
                assertNull("owned by the dialog", blocker(palette, modals, focused));
                assertSame(inner, active(modals, focused));
            }
        }
        assertEquals("Inner", post("/click", "selector=" + q("text=Twin") + "&nth=last").get("blockedBy"));
        assertEquals("Inner", get("/node?selector=" + q("text=Twin")).get("windowTitle"));
        assertEquals("Palette", get("/node?selector=" + q("text=Twin") + "&nth=1").get("windowTitle"));
    }

    @Test
    public void ofUnrelatedModalDialogsTheFocusedOrElseTheLastOneCounts() throws Exception {
        JFrame other = frame("Other", "Twin");
        JDialog a = dialog(main, "A", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        JDialog b = dialog(main, "B", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        List<JDialog> modals = Arrays.asList(a, b);
        assertSame(b, active(modals, null));
        assertSame(b, blocker(a, modals, null));
        assertNull(blocker(b, modals, null));
        assertSame("shown again after b", a, active(modals, a));
        assertSame(a, blocker(b, modals, a));
        assertNull(blocker(a, modals, a));
        assertSame(b, blocker(other, modals, null));

        JDialog weaker = dialog(other, "Doc", Dialog.ModalityType.DOCUMENT_MODAL, "Twin");
        assertSame("another document's dialog does not block it back", b, active(Arrays.asList(a, b, weaker), null));
    }

    // ---------------------------------------------------------------- default window, accept, dismiss, close

    @Test
    public void acceptAndDismissWithoutWindowAnswerTheDialog() throws Exception {
        final JDialog d = dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, "Fine");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                d.getRootPane().setDefaultButton((JButton) Selectors.findAll("text=Fine", Arrays.asList(d)).get(0));
            }
        });
        for (Window focused : new Window[]{null, main, d}) {
            assertSame(d, defaultWindow(focused));
        }
        Map<?, ?> r = post("/exec", "op=window&action=accept");
        assertEquals("Ask/Fine", clicked);
        assertEquals(true, r.get("stillOpen"));
        assertTrue(r.get("hint") instanceof String);
        assertEquals("Fine", ((Map<?, ?>) r.get("windowInfo")).get("defaultButton"));
        assertEquals("Fine", windowEntry("Ask").get("defaultButton"));
        assertEquals("APPLICATION_MODAL", windowEntry("Ask").get("modality"));

        Map<?, ?> behind = post("/exec", "op=window&action=accept&window=title:Main");
        assertEquals("an explicit window wins", "Main/OK", clicked);
        assertEquals("Ask", behind.get("blockedBy"));
        assertEquals("Ask", post("/exec", "op=window&action=dismiss").get("window"));
    }

    @Test
    public void dialogsWithoutDefaultButtonAreAnsweredByButtonText() throws Exception {
        String ok = UIManager.getString("OptionPane.okButtonText");
        String cancel = UIManager.getString("OptionPane.cancelButtonText");
        dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, " " + ok + " ", cancel, "Details");
        Map<?, ?> r = post("/exec", "op=window&action=accept");
        assertEquals("Ask/ " + ok + " ", clicked);
        assertEquals(" " + ok + " ", ((Map<?, ?>) r.get("node")).get("text"));
        r = post("/exec", "op=window&action=dismiss");
        assertEquals("Ask/" + cancel, clicked);
        assertEquals(cancel, ((Map<?, ?>) r.get("node")).get("text"));

        SwingPilotServer.stop();
        System.setProperty("swingpilot.deny", "text=" + cancel);
        SwingPilotServer.start(0, "none");
        clicked = "";
        assertTrue(postRaw("/exec", "op=window&action=dismiss").hasCode("NODE_DENIED"));
        assertEquals("", clicked);
    }

    @Test
    public void unclearButtonsAreListedInsteadOfClicked() throws Exception {
        dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, "OK", "Save", "Cancel", "Close");
        RawHttp r = postRaw("/exec", "op=window&action=accept");
        assertTrue(r.toString(), r.hasCode("WINDOW_ACTION_FAILED"));
        assertTrue(r.toString(), r.body.contains("\"text\":\"Save\"") && r.body.contains("\"uid\""));
        Map<?, ?> dismissed = post("/exec", "op=window&action=dismiss");
        assertEquals(true, dismissed.get("stillOpen"));
        assertEquals("", clicked);

        frame("Editor", "Save");
        assertTrue("the Save button of a frame is no answer",
                postRaw("/exec", "op=window&action=accept&window=title:Editor").hasCode("WINDOW_ACTION_FAILED"));
        assertEquals("", clicked);
    }

    @Test
    public void dismissDoesNotClickAfterTheDialogHandledEscape() throws Exception {
        final JDialog d = dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, "Cancel");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                KeyAdapter handler = new KeyAdapter() {
                    @Override
                    public void keyPressed(KeyEvent e) {
                        if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                            clicked = "escape";
                            e.consume();
                        }
                    }
                };
                for (Component c : new Component[]{d, d.getRootPane(), d.getContentPane().getComponent(0)}) {
                    c.addKeyListener(handler);
                }
            }
        });
        Map<?, ?> r = post("/exec", "op=window&action=dismiss");
        assertEquals("escape", clicked);
        assertEquals(true, r.get("stillOpen"));
        assertFalse(r.containsKey("node"));
    }

    @Test
    public void closeAsksTheApplicationUnlessForced() throws Exception {
        JDialog d = dialog(main, "Ask", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        Map<?, ?> vetoed = post("/exec", "op=window&action=close&window=title:Ask");
        assertEquals(true, vetoed.get("stillOpen"));
        assertTrue(vetoed.get("hint") instanceof String);
        assertTrue(postRaw("/exec", "op=window&action=close&force=ja").hasCode("INVALID_VALUE"));

        SwingPilotServer.stop();
        System.setProperty("swingpilot.dangerous", "false");
        SwingPilotServer.start(0, "none");
        assertTrue(postRaw("/exec", "op=window&action=close&force=true&window=title:Ask").hasCode("DANGEROUS_DISABLED"));
        assertTrue(showing(d));

        SwingPilotServer.stop();
        System.setProperty("swingpilot.dangerous", "true");
        SwingPilotServer.start(0, "none");
        Map<?, ?> forced = post("/exec", "op=window&action=close&force=true&window=title:Ask");
        assertEquals(false, forced.get("stillOpen"));
        assertFalse(forced.containsKey("hint"));
        assertFalse(((Map<?, ?>) forced.get("windowInfo")).containsKey("index"));
        assertFalse(showing(d));
    }

    // ---------------------------------------------------------------- menus

    @Test
    public void menuBarOfTheOwnerIsUsedFromAToolWindow() throws Exception {
        final JDialog tool = dialog(main, "Tool", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        Map<?, ?> r = post("/menu", "path=" + q("File > Store"));
        assertEquals("Main/Store", clicked);
        assertEquals("Tool", r.get("blockedBy"));
        assertTrue(postRaw("/menu", "window=title:Tool&path=" + q("File > Store")).hasCode("MENU_NOT_FOUND"));
        tool.setVisible(false);
        Edt.idle();

        // a dialog without owner: the only other bar counts, two are ambiguous
        dialog(null, "Free", Dialog.ModalityType.APPLICATION_MODAL, "Twin");
        clicked = "";
        post("/menu", "path=" + q("File > Store"));
        assertEquals("Main/Store", clicked);
        final JFrame second = frame("Second");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JMenuBar bar = new JMenuBar();
                bar.add(new JMenu("File"));
                second.setJMenuBar(bar);
                second.validate();
            }
        });
        RawHttp ambiguous = postRaw("/menu", "path=" + q("File > Store"));
        assertTrue(ambiguous.toString(), ambiguous.hasCode("MENU_NOT_FOUND"));
        assertTrue(ambiguous.toString(), ambiguous.body.contains("Main") && ambiguous.body.contains("Second"));
    }

    // ---------------------------------------------------------------- pending answers

    @Test
    public void pendingAnswersNameTheTargetAndMarkPasswordFields() throws Exception {
        final JPasswordField password = Edt.query(new Callable<JPasswordField>() {
            @Override
            public JPasswordField call() {
                JPasswordField field = new JPasswordField(10);
                field.setName("loginPassword");
                // an ActionListener would need the focus
                field.addKeyListener(new KeyAdapter() {
                    @Override
                    public void keyPressed(KeyEvent e) {
                        if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                            JOptionPane.showMessageDialog(main, "Login failed", "Login", JOptionPane.ERROR_MESSAGE);
                        }
                    }
                });
                main.getContentPane().add(field);
                ((JButton) Selectors.findAll("text=Twin", Arrays.asList(main)).get(0)).addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        JOptionPane.showMessageDialog(main, "Hello", "Greeting", JOptionPane.PLAIN_MESSAGE);
                    }
                });
                main.validate();
                return field;
            }
        });
        RawHttp raw = postRaw("/setText", "selector=loginPassword&text=geheim7&commit=enter");
        assertFalse(raw.toString(), raw.body.contains("geheim7"));
        Map<?, ?> r = (Map<?, ?>) Json.parse(raw.body);
        assertEquals(raw.toString(), "pending", r.get("status"));
        Map<?, ?> node = (Map<?, ?>) r.get("node");
        assertNotNull(node);
        assertEquals("loginPassword", node.get("name"));
        assertEquals(true, node.get("redacted"));
        assertEquals(get("/node?selector=loginPassword").get("ref"), node.get("ref"));
        RawHttp miss = RawHttp.get("/node?selector=" + q("text=geheim"));
        assertFalse("no hint at the password: " + miss, miss.body.contains("similar"));
        assertEquals(false, post("/exec", "op=window&action=accept").get("stillOpen"));
        assertTrue(password.isShowing());

        Map<?, ?> plain = post("/click", "selector=" + q("text=Twin"));
        assertEquals("pending", plain.get("status"));
        assertFalse(((Map<?, ?>) plain.get("node")).containsKey("redacted"));
        assertEquals(false, post("/exec", "op=window&action=accept").get("stillOpen"));
    }
}
