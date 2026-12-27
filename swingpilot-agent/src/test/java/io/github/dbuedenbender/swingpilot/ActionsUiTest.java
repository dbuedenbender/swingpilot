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

import java.awt.BorderLayout;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.KeyStroke;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * Actions through the HTTP endpoint against a showing window: menus, accelerators, modal dialogs, context
 * menus and the deny list. Needs a display ({@code -Dtest.headless=false}). The robot is only checked for its
 * refusals; a real robot click would move the mouse on the developer's desktop.
 */
@Category(UiTest.class)
public class ActionsUiTest {

    private static JFrame frame;
    private static JLabel status;
    private static JTextField field;
    private static JButton okButton;
    private static JButton dangerButton;
    private static JMenuItem copyItem;

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Actions UI Test");
                status = new JLabel("Ready");
                status.setName("status");
                field = new JTextField(20);
                field.setName("field");

                JMenuBar bar = new JMenuBar();
                JMenu file = new JMenu("File");
                file.setMnemonic('F');
                file.add(item("Save", "Saved", KeyStroke.getKeyStroke(KeyEvent.VK_S, java.awt.event.InputEvent.CTRL_DOWN_MASK)));
                JMenu export = new JMenu("Export");
                export.add(item("PDF", "Exported PDF", null));
                file.add(export);
                file.add(item("Delete all", "Deleted", KeyStroke.getKeyStroke(KeyEvent.VK_D, java.awt.event.InputEvent.CTRL_DOWN_MASK)));
                bar.add(file);
                frame.setJMenuBar(bar);

                JButton ok = button("okButton", "OK", "Clicked OK");
                JButton danger = button("dangerButton", "Danger", "Danger clicked");
                danger.setMnemonic('G');
                okButton = ok;
                dangerButton = danger;
                JButton dialog = new JButton("Open dialog");
                dialog.setName("dialogButton");
                dialog.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        int answer = JOptionPane.showConfirmDialog(frame, "Continue?", "Confirm", JOptionPane.OK_CANCEL_OPTION);
                        status.setText("Dialog answer " + answer);
                    }
                });

                final JPopupMenu popup = new JPopupMenu();
                copyItem = item("Copy", "Copied", null);
                copyItem.setMnemonic('C');
                popup.add(copyItem);
                JMenu more = new JMenu("More");
                more.add(item("Detail", "Detail shown", null));
                popup.add(more);
                JList<String> list = new JList<>(new String[]{"a", "b"});
                list.setName("list");
                list.setComponentPopupMenu(popup);

                // a context menu opened by the app's own mouse listener, as many older apps do it
                final JPopupMenu own = new JPopupMenu();
                own.add(item("Refresh", "Refreshed", null));
                final JLabel area = new JLabel("right-click me");
                area.setName("area");
                area.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mousePressed(MouseEvent e) {
                        maybeShow(e);
                    }

                    @Override
                    public void mouseReleased(MouseEvent e) {
                        maybeShow(e);
                    }

                    private void maybeShow(MouseEvent e) {
                        if (e.isPopupTrigger()) {
                            own.show(area, e.getX(), e.getY());
                        }
                    }
                });

                JPanel panel = new JPanel(new GridLayout(0, 2));
                panel.add(field);
                panel.add(ok);
                panel.add(danger);
                panel.add(dialog);
                panel.add(list);
                panel.add(area);
                frame.getContentPane().add(panel, BorderLayout.CENTER);
                frame.getContentPane().add(status, BorderLayout.SOUTH);
                frame.getRootPane().setDefaultButton(ok);
                frame.setSize(500, 300);
                frame.setVisible(true);
            }
        });
    }

    private static JMenuItem item(String text, final String result, KeyStroke accelerator) {
        JMenuItem item = new JMenuItem(text);
        item.setAccelerator(accelerator);
        item.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                status.setText(result);
            }
        });
        return item;
    }

    private static JButton button(String name, String text, final String result) {
        JButton b = new JButton(text);
        b.setName(name);
        b.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                status.setText(result);
            }
        });
        return b;
    }

    @AfterClass
    public static void close() throws Exception {
        if (frame != null) {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
        }
    }

    @Before
    public void start() throws Exception {
        SwingPilotServer.start(0, "none");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                status.setText("Ready");
            }
        });
    }

    @After
    public void stop() {
        SwingPilotServer.stop();
        System.clearProperty("swingpilot.deny");
        System.clearProperty("swingpilot.dangerous");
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

    private static String status() {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return status.getText();
            }
        });
    }

    private static void waitForStatus(String expected) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (!expected.equals(status()) && System.currentTimeMillis() < end) {
            Thread.sleep(50);
        }
        assertEquals(expected, status());
    }

    @Test
    public void clickTypeAndSetText() throws Exception {
        Map<?, ?> r = post("/click", "selector=okButton");
        assertEquals("done", r.get("status"));
        assertEquals("okButton", ((Map<?, ?>) r.get("node")).get("name"));
        waitForStatus("Clicked OK");
        post("/setText", "selector=field&text=" + q("Hello"));
        post("/type", "selector=field&text=" + q(" World"));
        assertEquals("Hello World", Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return field.getText();
            }
        }));
        post("/click", "selector=area&mode=mouse&clicks=2");
        assertTrue(postRaw("/click", "selector=okButton&mode=drag").hasCode("INVALID_VALUE"));
        assertTrue(RawHttp.get("/click?selector=okButton").hasCode("METHOD_NOT_ALLOWED"));
    }

    @Test
    public void menusByPathAndByAccelerator() throws Exception {
        post("/menu", "path=" + q("File > Export > PDF"));
        waitForStatus("Exported PDF");
        post("/menu", "menu=File&item=Save");
        waitForStatus("Saved");
        post("/click", "selector=okButton");
        waitForStatus("Clicked OK");
        Map<?, ?> key = post("/key", "key=S&modifiers=CTRL");
        assertEquals("done", key.get("status"));
        waitForStatus("Saved");
        post("/exec", "op=hotkey&keys=" + q("CTRL+S"));
        assertTrue(postRaw("/menu", "path=" + q("Edit > Undo")).hasCode("MENU_NOT_FOUND"));
        assertTrue(postRaw("/menu", "path=" + q("File > Nope")).hasCode("MENU_NOT_FOUND"));
    }

    @Test
    public void enterFiresTheDefaultButton() throws Exception {
        post("/key", "selector=field&key=ENTER");
        waitForStatus("Clicked OK");
    }

    @Test
    public void modalDialogIsPendingAndCanBeAccepted() throws Exception {
        Map<?, ?> r = post("/click", "selector=dialogButton");
        assertEquals("pending", r.get("status"));
        List<?> dialogs = (List<?>) r.get("dialogs");
        assertEquals("the pending answer reports the dialog", 1, dialogs.size());
        Map<?, ?> dialog = (Map<?, ?>) dialogs.get(0);
        assertEquals("Confirm", dialog.get("title"));
        assertEquals("Continue?", dialog.get("message"));
        // OK and Cancel, in the default locale's words
        assertEquals(String.valueOf(dialog.get("buttons")), 2, ((List<?>) dialog.get("buttons")).size());
        List<?> windows = (List<?>) Json.parse(RawHttp.get("/windows").body);
        assertEquals("the dialog is open while the click is pending", 2, windows.size());
        // reads still work: Swing runs a nested event loop for the modal dialog
        assertEquals(200, RawHttp.get("/view?window=" + q("title:Confirm")).status);
        List<?> open = (List<?>) ((Map<?, ?>) Json.parse(RawHttp.get("/health").body)).get("dialogs");
        assertEquals("/health reports the dialog", dialogs, open);
        post("/exec", "op=window&action=accept&window=" + q("title:Confirm"));
        waitForStatus("Dialog answer 0");
        assertTrue(!((Map<?, ?>) Json.parse(RawHttp.get("/health").body)).containsKey("dialogs"));
        assertEquals(1, ((List<?>) Json.parse(RawHttp.get("/windows").body)).size());
    }

    @Test
    public void dismissClosesADialogWithEscape() throws Exception {
        assertEquals("pending", post("/click", "selector=dialogButton").get("status"));
        post("/exec", "op=window&action=dismiss&window=" + q("title:Confirm"));
        waitForStatus("Dialog answer -1");
    }

    @Test
    public void contextMenusOfComponentAndOfMouseListeners() throws Exception {
        Map<?, ?> opened = post("/exec", "op=contextMenu&selector=list");
        assertEquals("[\"Copy\",\"More >\"]", Json.write(opened.get("items")));
        post("/exec", "op=contextMenuItem&item=" + q("More > Detail"));
        waitForStatus("Detail shown");
        Map<?, ?> own = post("/exec", "op=contextMenu&selector=area");
        assertEquals("[\"Refresh\"]", Json.write(own.get("items")));
        post("/exec", "op=contextMenuItem&item=Refresh");
        waitForStatus("Refreshed");
        assertTrue(postRaw("/exec", "op=contextMenuItem&item=Refresh").hasCode("MENU_NOT_FOUND"));
    }

    @Test
    public void windowMoveResizeAndCloseNeedsDangerous() throws Exception {
        String target = "window=" + q("title:Actions UI Test");
        post("/exec", "op=window&action=resize&width=520&height=310&" + target);
        post("/exec", "op=window&action=move&x=40&y=50&" + target);
        Map<?, ?> w = null;
        for (Object item : (List<?>) Json.parse(RawHttp.get("/windows").body)) {
            Map<?, ?> candidate = (Map<?, ?>) item;
            if ("Actions UI Test".equals(candidate.get("title"))) {
                w = candidate;
                break;
            }
        }
        assertTrue("main window is showing", w != null);
        assertEquals(520L, ((Map<?, ?>) w.get("bounds")).get("width"));
        assertEquals(40L, ((Map<?, ?>) w.get("bounds")).get("x"));
        assertTrue(postRaw("/exec", "op=window&action=spin").hasCode("UNSUPPORTED_ACTION"));
        SwingPilotServer.stop();
        System.setProperty("swingpilot.dangerous", "false");
        SwingPilotServer.start(0, "none");
        assertTrue(postRaw("/exec", "op=window&action=close").hasCode("DANGEROUS_DISABLED"));
    }

    @Test
    public void denyListBlocksDirectMenuKeyMnemonicAndRobotPaths() throws Exception {
        SwingPilotServer.stop();
        System.setProperty("swingpilot.deny", "dangerButton,text=Delete all");
        SwingPilotServer.start(0, "none");
        assertTrue(postRaw("/click", "selector=dangerButton").hasCode("NODE_DENIED"));
        assertTrue(postRaw("/menu", "path=" + q("File > Delete all")).hasCode("NODE_DENIED"));
        assertTrue("accelerator of a denied item", postRaw("/key", "key=D&modifiers=CTRL").hasCode("NODE_DENIED"));
        assertTrue("mnemonic of a denied button", postRaw("/key", "key=G&modifiers=ALT").hasCode("NODE_DENIED"));
        Map<?, ?> danger = (Map<?, ?>) Json.parse(RawHttp.get("/node?selector=dangerButton").body);
        Map<?, ?> root = (Map<?, ?>) Json.parse(RawHttp.get("/node?selector=JRootPane").body);
        long x = (Long) ((Map<?, ?>) danger.get("bounds")).get("screenX") - (Long) ((Map<?, ?>) root.get("bounds")).get("screenX") + 5;
        long y = (Long) ((Map<?, ?>) danger.get("bounds")).get("screenY") - (Long) ((Map<?, ?>) root.get("bounds")).get("screenY") + 5;
        assertTrue("robot click on a denied button", postRaw("/robotClick", "x=" + x + "&y=" + y).hasCode("NODE_DENIED"));
        assertTrue("outside the window", postRaw("/robotClick", "x=-1&y=5").hasCode("INVALID_VALUE"));
        assertTrue(postRaw("/robotDrag", "x1=1&y1=1&x2=1").hasCode("BAD_REQUEST"));
        assertEquals("Ready", status());
        post("/click", "selector=okButton");
        waitForStatus("Clicked OK");
    }

    private static void restartWithDeny(String patterns) {
        SwingPilotServer.stop();
        System.setProperty("swingpilot.deny", patterns);
        SwingPilotServer.start(0, "none");
        assertTrue(SwingPilotServer.isRunning());
    }

    /** Makes {@code button} the default button of the window and resets the text field. */
    private static void prepareField(final JButton button, final String text) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame.getRootPane().setDefaultButton(button);
                field.setText(text);
            }
        });
    }

    private static String fieldText() {
        return Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return field.getText();
            }
        });
    }

    @Test
    public void committedAndTypedEnterRespectTheDenyList() throws Exception {
        String[][] calls = {
                {"/setText", "selector=field&text=new&commit=enter"},
                {"/setText", "selector=field&text=new&commit=true"},
                {"/setText", "selector=field&text=new&typed=true&commit=enter"},
                {"/setText", "selector=field&text=" + q("new\n") + "&typed=true"},
                {"/type", "selector=field&text=new&commit=true"},
                {"/type", "selector=field&text=" + q("a\nb")},
                {"/exec", "op=setText&selector=field&text=new&commit=enter"}};
        restartWithDeny("dangerButton");
        try {
            for (String[] call : calls) {
                prepareField(dangerButton, "before");
                RawHttp r = postRaw(call[0], call[1]);
                assertTrue(call[0] + " " + call[1] + " -> " + r, r.hasCode("NODE_DENIED"));
                assertEquals("a denied call changes nothing", "before", fieldText());
                assertEquals("Ready", status());
            }
            // without a key that reaches the button the text is not affected by the deny list
            post("/setText", "selector=field&text=new&commit=focus");
            post("/type", "selector=field&text=er");
            assertEquals("newer", fieldText());
            assertEquals("Ready", status());
            prepareField(okButton, "before");
            post("/setText", "selector=field&text=new&commit=enter");
            waitForStatus("Clicked OK");
        } finally {
            prepareField(okButton, "");
        }
    }

    @Test
    public void enterIsDeniedWhenTheTextEnablesTheDeniedDefaultButton() throws Exception {
        final javax.swing.event.DocumentListener enabler = new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                update();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                update();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                update();
            }

            private void update() {
                dangerButton.setEnabled(field.getDocument().getLength() > 0);
            }
        };
        restartWithDeny("dangerButton");
        field.getDocument().addDocumentListener(enabler);
        try {
            prepareField(dangerButton, "");
            assertTrue(postRaw("/setText", "selector=field&text=new&commit=enter").hasCode("NODE_DENIED"));
            prepareField(dangerButton, "");
            assertTrue(postRaw("/type", "selector=field&text=" + q("a\n")).hasCode("NODE_DENIED"));
            assertEquals("Ready", status());
        } finally {
            field.getDocument().removeDocumentListener(enabler);
            prepareField(okButton, "");
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    dangerButton.setEnabled(true);
                }
            });
        }
    }

    @Test
    public void keysInAnOpenContextMenuFireItsItems() throws Exception {
        post("/exec", "op=contextMenu&selector=list");
        post("/key", "key=DOWN");
        post("/key", "key=ENTER");
        waitForStatus("Copied");
    }

    @Test
    public void keysInAnOpenContextMenuRespectTheDenyList() throws Exception {
        restartWithDeny("text=Copy");
        post("/exec", "op=contextMenu&selector=list");
        try {
            RawHttp mnemonic = postRaw("/key", "key=C");
            assertTrue("mnemonic: " + mnemonic, mnemonic.hasCode("NODE_DENIED"));
            post("/key", "key=DOWN");
            for (String key : new String[]{"ENTER", "SPACE"}) {
                RawHttp r = postRaw("/key", "key=" + key);
                assertTrue(key + ": " + r, r.hasCode("NODE_DENIED"));
            }
            RawHttp typed = postRaw("/type", "selector=field&text=" + q("\n"));
            assertTrue("typed newline: " + typed, typed.hasCode("NODE_DENIED"));
            assertTrue(postRaw("/setText", "selector=field&text=x&commit=enter").hasCode("NODE_DENIED"));
            assertEquals("Ready", status());
            // the next item is a submenu that is not denied
            post("/key", "key=DOWN");
            post("/key", "key=ENTER");
            assertEquals("Ready", status());
        } finally {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();
                }
            });
        }
    }

    @Test
    public void ambiguousSelectorsWarnAndStrictModeRejects() throws Exception {
        Map<?, ?> r = post("/click", "selector=JButton");
        assertEquals(3L, r.get("matches"));
        assertTrue(String.valueOf(r.get("warning")).contains("used the first one"));
        System.setProperty("swingpilot.strictSelectors", "true");
        try {
            assertTrue(postRaw("/click", "selector=JButton").hasCode("NODE_AMBIGUOUS"));
            post("/click", "selector=JButton&nth=0");
        } finally {
            System.clearProperty("swingpilot.strictSelectors");
        }
    }

    @Test
    public void readOnlyExecOperationsWorkWithGet() throws Exception {
        assertEquals(200, RawHttp.get("/exec?op=idle").status);
        assertTrue(RawHttp.get("/exec?op=menu&path=File").hasCode("METHOD_NOT_ALLOWED"));
        assertTrue(RawHttp.get("/exec?op=teleport").hasCode("INVALID_OPERATION"));
    }
}
