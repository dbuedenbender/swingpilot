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
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.Timer;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** Scrolling, wheel, drag, drop-downs, text actions and late context menus against a showing window. */
@Category(UiTest.class)
public class WidgetActionsUiTest {

    private static JFrame frame;
    private static JTable table;
    private static JScrollPane tablePane;
    private static JSplitPane split;
    private static JComboBox<String> lazy;
    private static JComboBox<String> editable;
    private static JTextField field;
    private static JButton button;
    private static final AtomicInteger comboActions = new AtomicInteger();
    private static final AtomicInteger presses = new AtomicInteger();

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                build();
            }
        });
        SwingPilotServer.start(0, "none");
    }

    private static void build() {
        frame = new JFrame("Widget Actions UI Test");
        table = new JTable(200, 2);
        table.setName("table");
        tablePane = new JScrollPane(table);
        tablePane.setName("tablePane");

        lazy = new JComboBox<>();
        lazy.setName("lazy");
        lazy.addPopupMenuListener(new PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(PopupMenuEvent e) {
                if (lazy.getItemCount() == 0) {
                    lazy.addItem("late one");
                    lazy.addItem("late two");
                }
            }

            @Override
            public void popupMenuWillBecomeInvisible(PopupMenuEvent e) {
                // not needed
            }

            @Override
            public void popupMenuCanceled(PopupMenuEvent e) {
                // not needed
            }
        });
        editable = new JComboBox<>(new String[]{"red", "green"});
        editable.setName("editable");
        editable.setEditable(true);
        editable.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                comboActions.incrementAndGet();
            }
        });
        field = new JTextField("some text", 12);
        field.setName("field");
        JPasswordField password = new JPasswordField("secret", 8);
        password.setName("password");
        JComboBox<String> hidden = new JComboBox<>(new String[]{"x"});
        hidden.setName("hidden");
        hidden.setVisible(false);

        final JLabel slow = new JLabel("slow menu");
        slow.setName("slow");
        final JPopupMenu popup = new JPopupMenu();
        popup.add(new JMenuItem("Refresh"));
        slow.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON3) {
                    Timer timer = new Timer(500, new ActionListener() {
                        @Override
                        public void actionPerformed(ActionEvent event) {
                            popup.show(slow, 5, 5);
                        }
                    });
                    timer.setRepeats(false);
                    timer.start();
                }
            }
        });
        button = new JButton("Danger");
        button.setName("danger");
        button.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                presses.incrementAndGet();
            }
        });

        JMenuBar bar = new JMenuBar();
        final JMenu recent = new JMenu("Recent");
        recent.addMenuListener(new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
                if (recent.getItemCount() == 0) {
                    recent.add(new JMenuItem("a.txt"));
                }
            }

            @Override
            public void menuDeselected(MenuEvent e) {
                // not needed
            }

            @Override
            public void menuCanceled(MenuEvent e) {
                // not needed
            }
        });
        bar.add(recent);
        frame.setJMenuBar(bar);

        JPanel top = new JPanel(new FlowLayout());
        top.add(lazy);
        top.add(editable);
        top.add(field);
        top.add(password);
        top.add(hidden);
        top.add(slow);
        top.add(button);
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, tablePane, new JPanel());
        split.setName("split");
        frame.getContentPane().add(top, BorderLayout.NORTH);
        frame.getContentPane().add(split, BorderLayout.CENTER);
        frame.setSize(800, 400);
        frame.setVisible(true);
        split.setDividerLocation(300);
    }

    @AfterClass
    public static void close() throws Exception {
        SwingPilotServer.stop();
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
    public void reset() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                tablePane.getVerticalScrollBar().setValue(0);
            }
        });
    }

    @After
    public void clearDenyList() {
        DenyList.setDenyPatterns(java.util.Collections.<String>emptyList());
    }

    private static String q(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static RawHttp raw(String body) throws Exception {
        return RawHttp.post("/exec", body, "X-SwingPilot-Client: test");
    }

    private static Map<?, ?> exec(String body) throws Exception {
        RawHttp r = raw(body);
        assertEquals(body + " -> " + r, 200, r.status);
        assertFalse("password leaked: " + body, r.body.contains("secret"));
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static int scrollValue() {
        return Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return tablePane.getVerticalScrollBar().getValue();
            }
        });
    }

    @Test
    public void scrollAndWheelMoveTheTableFromAChildOfTheScrollPane() throws Exception {
        Map<?, ?> scroll = (Map<?, ?>) exec("op=scroll&selector=table&amount=2").get("scroll");
        long scrolled = scrollValue();
        assertTrue(scrolled > 0);
        assertEquals(scrolled, scroll.get("value"));
        exec("op=wheel&selector=table&amount=2");
        assertTrue("the wheel event reached the scroll pane", scrollValue() > scrolled);
        exec("op=wheel&selector=table&amount=-100");
        assertEquals(0, scrollValue());
        assertEquals(200, RawHttp.post("/scroll", "selector=tablePane", "X-SwingPilot-Client: test").status);
        assertTrue(scrollValue() > 0);
        exec("op=scrollTo&selector=table&index=150");
        assertTrue(scrollValue() > scrolled);
        exec("op=scrollTo&selector=tablePane&vvalue=0");
        assertEquals(0, scrollValue());
        assertTrue(raw("op=scrollTo&selector=tablePane&target=field").hasCode("INVALID_VALUE"));
        exec("op=scrollTo&selector=tablePane&target=JTable&targetWithin=tablePane&targetNth=0");
        assertTrue(raw("op=wheel&selector=table&amount=101").hasCode("INVALID_VALUE"));
        assertTrue(RawHttp.get("/exec?op=scroll&selector=table").hasCode("METHOD_NOT_ALLOWED"));
    }

    @Test
    public void dragMovesADividerByTargetOrDistance() throws Exception {
        Map<?, ?> r = exec("op=drag&selector=BasicSplitPaneDivider&dx=60");
        assertEquals("done", r.get("status"));
        assertEquals(360, dividerLocation(), 3);
        Map<?, ?> toTarget = exec("op=drag&selector=BasicSplitPaneDivider&target=split");
        assertEquals("split", ((Map<?, ?>) toTarget.get("target")).get("name"));
        assertTrue("divider at the center: " + dividerLocation(), Math.abs(dividerLocation() - split.getWidth() / 2) < 10);
        assertTrue(raw("op=drag&selector=hidden&dx=5").hasCode("NODE_HIDDEN"));
        assertTrue(raw("op=drag&selector=field&dx=5&x=-1").hasCode("INVALID_VALUE"));
        exec("op=drag&selector=BasicSplitPaneDivider&dx=" + (300 - dividerLocation()));
    }

    private static int dividerLocation() {
        return Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return split.getDividerLocation();
            }
        });
    }

    @Test
    public void deniedComponentsAreOutOfReachForTheNewOperations() throws Exception {
        final java.awt.Point center = Edt.query(new Callable<java.awt.Point>() {
            @Override
            public java.awt.Point call() {
                return javax.swing.SwingUtilities.convertPoint(button, button.getWidth() / 2, button.getHeight() / 2, frame);
            }
        });
        DenyList.setDenyPatterns(java.util.Arrays.asList("danger", "field", "lazy", "table", "JScrollBar"));
        int before = presses.get();
        for (String body : new String[]{"op=drag&selector=danger&dx=5", "op=drag&selector=split&target=danger",
                "op=drag&selector=JFrame&dx=1&x=" + center.x + "&y=" + center.y, "op=popup&selector=lazy",
                "op=textAction&selector=field&action=clear", "op=scroll&selector=table", "op=scroll&selector=tablePane",
                "op=scrollTo&selector=table&index=1", "op=scrollTo&selector=tablePane&target=table",
                "op=wheel&selector=table&amount=1", "op=step&selector=field"}) {
            assertTrue(body + " -> " + raw(body), raw(body).hasCode("NODE_DENIED"));
        }
        assertEquals(before, presses.get());
        assertEquals(0, scrollValue());
    }

    @Test
    public void popupOpensALazyComboBoxAndAMenu() throws Exception {
        assertTrue(raw("op=select&selector=lazy&value=" + q("late two")).hasCode("ITEM_NOT_FOUND"));
        Map<?, ?> node = (Map<?, ?>) exec("op=popup&selector=lazy").get("node");
        assertEquals("[\"late one\",\"late two\"]", Json.write(node.get("items")));
        assertEquals(true, node.get("showing"));
        assertTrue("the drop-down is no context menu",
                raw("op=contextMenuItem&item=x").body.contains("no context menu is open"));
        exec("op=select&selector=lazy&value=" + q("late two"));
        node = (Map<?, ?>) exec("op=popup&selector=lazy&action=close").get("node");
        assertEquals(false, node.get("showing"));
        assertEquals("late two", node.get("value"));

        node = (Map<?, ?>) exec("op=popup&selector=" + q("text=Recent")).get("node");
        assertEquals("[\"a.txt\"]", Json.write(node.get("items")));
        exec("op=popup&action=close&selector=" + q("text=Recent"));

        assertTrue(raw("op=popup&selector=hidden").hasCode("NODE_HIDDEN"));
        assertTrue(raw("op=popup&selector=lazy&action=toggle").hasCode("INVALID_VALUE"));
        assertTrue(raw("op=popup&selector=field").hasCode("UNSUPPORTED_NODE"));
    }

    @Test
    public void committingAnEditableComboBoxSelectsTheText() throws Exception {
        for (String commit : new String[]{"enter", "tab", "focus"}) {
            comboActions.set(0);
            Map<?, ?> r = exec("op=setText&selector=editable&typed=true&commit=" + commit + "&text=" + commit + "Text");
            Edt.idle();
            assertEquals(commit + "Text", ((Map<?, ?>) r.get("node")).get("value"));
            assertTrue(commit + " fired " + comboActions.get(),
                    comboActions.get() == 2 || !commit.equals("enter") && comboActions.get() == 1);
        }
    }

    @Test
    public void textActionsKeepPasswordsSecret() throws Exception {
        exec("op=textAction&selector=field&action=selectRange&start=0&end=4");
        assertEquals("some", Edt.query(new Callable<String>() {
            @Override
            public String call() {
                return field.getSelectedText();
            }
        }));
        exec("op=textAction&selector=password&action=selectAll");
        assertTrue(raw("op=textAction&selector=password&action=copy").hasCode("NODE_DENIED"));
        Map<?, ?> node = (Map<?, ?>) exec("op=textAction&selector=password&action=append&value=x").get("node");
        assertEquals(true, node.get("redacted"));
    }

    @Test
    public void contextMenuWaitsForAMenuThatOpensLate() throws Exception {
        assertEquals("[\"Refresh\"]", Json.write(exec("op=contextMenu&selector=slow").get("items")));
        long start = System.currentTimeMillis();
        assertTrue(raw("op=contextMenuItem&item=Nope").hasCode("MENU_NOT_FOUND"));
        assertTrue("a missing item fails at once", System.currentTimeMillis() - start < 1500);
        exec("op=contextMenuItem&item=Refresh");
        Map<?, ?> none = exec("op=contextMenu&selector=split");
        assertTrue(String.valueOf(none), String.valueOf(none.get("warning")).contains("no context menu"));
    }

    @Test
    public void keysInAPasswordFieldAreMarked() throws Exception {
        for (String keys : new String[]{"op=pressKey&selector=password&key=S", "op=hotkey&selector=password&keys=SHIFT%2BS"}) {
            Map<?, ?> r = exec(keys);
            assertEquals(true, r.get("redacted"));
            assertEquals("password", ((Map<?, ?>) r.get("node")).get("name"));
            assertEquals(r.get("target"), ((Map<?, ?>) r.get("node")).get("ref"));
        }
        Object target = exec("op=pressKey&selector=password&key=S").get("target");
        assertEquals("a plan types into this ref instead", "done",
                exec("op=type&selector=ref%3D" + java.net.URLEncoder.encode(String.valueOf(target), "UTF-8") + "&text=x").get("status"));
        Map<?, ?> plain = exec("op=pressKey&selector=field&key=S");
        assertFalse(plain.containsKey("redacted") || plain.containsKey("node"));
    }
}
