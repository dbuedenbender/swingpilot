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
import java.awt.Component;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * {@code mode=user} mouse input: events go through the window at the component's point, so AWT picks the receiver
 * as for a real mouse, including parent panels, table cells and spinner arrows.
 */
@Category(UiTest.class)
public class UserMouseUiTest {

    private static JFrame frame;
    private static JButton button;
    private static JLabel label;
    private static JPanel clickablePanel;
    private static JPanel nestedOuter;
    private static JPanel nestedInner;
    private static JTable table;
    private static JSpinner spinner;
    private static int buttonClicks;
    private static final List<String> events = new ArrayList<>();

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("User Mouse UI Test");

                button = new JButton("User button");
                button.setName("userButton");
                button.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        buttonClicks++;
                    }
                });
                listen(button, "button");

                label = new JLabel("Click me");
                label.setName("clickLabel");
                clickablePanel = new JPanel(new BorderLayout());
                clickablePanel.setName("clickablePanel");
                clickablePanel.add(label, BorderLayout.CENTER);
                listen(clickablePanel, "panel");

                spinner = new JSpinner(new SpinnerNumberModel(5, 0, 10, 1));
                spinner.setName("userSpinner");

                table = new JTable(new DefaultTableModel(
                        new Object[][]{{"a", "1"}, {"b", "2"}}, new Object[]{"Name", "Value"}));
                table.setName("userTable");
                listen(table, "table");

                nestedOuter = new JPanel(new BorderLayout());
                nestedOuter.setName("nestedOuter");
                listen(nestedOuter, "outer");
                nestedInner = new JPanel(new BorderLayout());
                nestedInner.setName("nestedInner");
                listen(nestedInner, "inner");
                JLabel nestedLabel = new JLabel("Nested label");
                nestedLabel.setName("nestedLabel");
                nestedInner.add(nestedLabel, BorderLayout.CENTER);
                nestedOuter.add(nestedInner, BorderLayout.CENTER);

                JPanel top = new JPanel(new GridLayout(1, 3));
                top.add(button);
                top.add(clickablePanel);
                top.add(spinner);

                frame.getContentPane().add(top, BorderLayout.NORTH);
                frame.getContentPane().add(new JScrollPane(table), BorderLayout.CENTER);
                frame.getContentPane().add(nestedOuter, BorderLayout.SOUTH);
                frame.setSize(600, 400);
                frame.setVisible(true);
                frame.validate();
            }
        });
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

    private static void record(String name, String event) {
        synchronized (events) {
            events.add(name + ":" + event);
        }
    }

    private static void listen(Component c, String name) {
        MouseAdapter adapter = recorder(name);
        c.addMouseListener(adapter);
        c.addMouseMotionListener(adapter);
    }

    private static MouseAdapter recorder(final String name) {
        return new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                record(name, "entered");
            }

            @Override
            public void mouseExited(MouseEvent e) {
                record(name, "exited");
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                record(name, "moved");
            }

            @Override
            public void mousePressed(MouseEvent e) {
                record(name, "pressed");
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                record(name, "released");
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                record(name, "clicked");
            }
        };
    }

    private static List<String> eventsFor(String name) {
        List<String> result = new ArrayList<>();
        synchronized (events) {
            for (String entry : events) {
                if (entry.startsWith(name + ":")) {
                    result.add(entry.substring(name.length() + 1));
                }
            }
        }
        return result;
    }

    private static void clearEvents() {
        synchronized (events) {
            events.clear();
        }
    }

    @Before
    public void start() throws Exception {
        SwingPilotServer.start(0, "none");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                buttonClicks = 0;
                spinner.setValue(5);
                table.clearSelection();
                table.setRowSelectionInterval(0, 0);
                // forget the component AWT saw under the mouse in the previous test
                frame.dispatchEvent(new MouseEvent(frame, MouseEvent.MOUSE_EXITED, System.currentTimeMillis(), 0,
                        0, 0, 0, false, MouseEvent.NOBUTTON));
            }
        });
        clearEvents();
    }

    @After
    public void stop() {
        SwingPilotServer.stop();
    }

    private static String q(String value) throws Exception {
        return java.net.URLEncoder.encode(value, "UTF-8");
    }

    private static Map<?, ?> post(String path, String body) throws Exception {
        RawHttp r = RawHttp.post(path, body, "X-SwingPilot-Client: test");
        assertEquals(path + " " + body + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static List<String> sequence(String... names) {
        List<String> expected = new ArrayList<>();
        for (String name : names) {
            expected.add(name);
        }
        return expected;
    }

    @Test
    public void userClickOnButtonSendsEventsInOrderAndFiresAction() throws Exception {
        Map<?, ?> r = post("/click", "selector=userButton&mode=user");
        assertEquals("done", r.get("status"));
        assertEquals(1, Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return buttonClicks;
            }
        }).intValue());
        assertEquals(sequence("entered", "moved", "pressed", "released", "clicked"), eventsFor("button"));
    }

    @Test
    public void labelInsideClickablePanelReachesThePanel() throws Exception {
        post("/click", "selector=" + q("text=Click me") + "&mode=user");
        assertEquals(sequence("entered", "moved", "pressed", "released", "clicked"), eventsFor("panel"));
    }

    @Test
    public void nestedPanelReceivesClickAtLabel() throws Exception {
        post("/click", "selector=" + q("text=Nested label") + "&mode=user");
        assertEquals(sequence("entered", "moved", "pressed", "released", "clicked"), eventsFor("inner"));
        assertTrue("the outer panel is not the receiver", eventsFor("outer").isEmpty());
    }

    @Test
    public void tableCellClickSelectsRowAndReachesTable() throws Exception {
        Point cell = Edt.query(new Callable<Point>() {
            @Override
            public Point call() {
                Rectangle r = table.getCellRect(1, 0, false);
                return new Point(r.x + r.width / 2, r.y + r.height / 2);
            }
        });
        post("/click", "selector=userTable&mode=user&x=" + cell.x + "&y=" + cell.y);
        assertEquals(1, Edt.query(new Callable<Integer>() {
            @Override
            public Integer call() {
                return table.getSelectedRow();
            }
        }).intValue());
        assertEquals(sequence("entered", "moved", "pressed", "released", "clicked"), eventsFor("table"));
    }

    @Test
    public void spinnerArrowClickChangesValue() throws Exception {
        Point arrow = Edt.query(new Callable<Point>() {
            @Override
            public Point call() {
                JButton up = null;
                for (Component child : spinner.getComponents()) {
                    if (child instanceof JButton && child.isVisible()) {
                        if (up == null || child.getY() < up.getY()) {
                            up = (JButton) child;
                        }
                    }
                }
                assertTrue("spinner has an arrow button", up != null);
                return SwingUtilities.convertPoint(up, up.getWidth() / 2, up.getHeight() / 2, spinner);
            }
        });
        post("/click", "selector=userSpinner&mode=user&x=" + arrow.x + "&y=" + arrow.y);
        assertEquals(6, Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                return spinner.getValue();
            }
        }));
    }

    @Test
    public void hoverAndNextPositionGiveThePreviousComponentItsExit() throws Exception {
        post("/hover", "selector=userButton&mode=user");
        assertEquals(sequence("entered", "moved"), eventsFor("button"));
        post("/hover", "selector=" + q("text=Click me") + "&mode=user");
        assertEquals(sequence("entered", "moved", "exited"), eventsFor("button"));
        assertEquals(sequence("entered", "moved"), eventsFor("panel"));
        RawHttp invalid = RawHttp.post("/hover", "selector=userButton&mode=drag", "X-SwingPilot-Client: test");
        assertTrue(invalid.toString(), invalid.hasCode("INVALID_VALUE"));
    }

    @Test
    public void userClickWorksWhileAnotherWindowShowsAndExitsIt() throws Exception {
        final JFrame[] other = new JFrame[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                other[0] = new JFrame("Other User Mouse Window");
                JPanel panel = new JPanel();
                panel.setName("otherUserPanel");
                listen(panel, "other");
                other[0].getContentPane().add(panel, BorderLayout.CENTER);
                other[0].setSize(200, 120);
                other[0].setVisible(true);
                other[0].toFront();
            }
        });
        try {
            post("/click", "selector=userButton&mode=user");
            assertEquals(1, Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return buttonClicks;
                }
            }).intValue());
            post("/click", "selector=otherUserPanel&mode=user");
            assertEquals(sequence("entered", "moved", "pressed", "released", "clicked"), eventsFor("other"));
            post("/click", "selector=userButton&mode=user");
            assertEquals(2, Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return buttonClicks;
                }
            }).intValue());
            assertEquals(sequence("entered", "moved", "pressed", "released", "clicked", "exited"), eventsFor("other"));
            assertFalse("the previous component got no exit", eventsFor("button").isEmpty());
        } finally {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    other[0].dispose();
                }
            });
        }
    }

    @Test
    public void coveredButtonIsRejectedAndErrorNamesTheCoveringComponent() throws Exception {
        final JFrame[] holder = new JFrame[1];
        final int[] clicks = new int[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame f = new JFrame("Covered Target Test");
                JPanel panel = new JPanel(null);
                panel.setName("coveredPanel");
                // Swing draws earlier children on top of later ones, so the cover goes in first
                JLabel cover = new JLabel("Covering label");
                cover.setName("coverLabel");
                cover.setOpaque(true);
                cover.setBounds(10, 10, 200, 60);
                panel.add(cover);
                JButton covered = new JButton("Covered");
                covered.setName("coveredButton");
                covered.setBounds(20, 20, 160, 40);
                covered.addActionListener(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        clicks[0]++;
                    }
                });
                panel.add(covered);
                f.getContentPane().add(panel);
                f.setSize(300, 160);
                f.setVisible(true);
                f.validate();
                holder[0] = f;
            }
        });
        try {
            RawHttp r = RawHttp.post("/click", "selector=coveredButton&mode=user", "X-SwingPilot-Client: test");
            assertTrue(r.toString(), r.hasCode("NODE_COVERED"));
            assertTrue(r.toString(), r.body.contains("JLabel"));
            assertTrue(r.toString(), r.body.contains("coverLabel"));
            assertTrue(r.toString(), r.body.contains("Covering label"));
            assertEquals(0, Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return clicks[0];
                }
            }).intValue());
            RawHttp hover = RawHttp.post("/hover", "selector=coveredButton&mode=user", "X-SwingPilot-Client: test");
            assertTrue(hover.toString(), hover.hasCode("NODE_COVERED"));
        } finally {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    holder[0].dispose();
                }
            });
        }
    }

    @Test
    public void fieldAtEndOfLongScrollPaneIsReachedWithoutAnExtraScroll() throws Exception {
        final JFrame[] holder = new JFrame[1];
        final JTextField[] field = new JTextField[1];
        final JViewport[] viewport = new JViewport[1];
        final int[] clicks = new int[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame f = new JFrame("Scroll Target Test");
                JPanel content = new JPanel(null);
                content.setName("longContent");
                for (int i = 0; i < 30; i++) {
                    JLabel row = new JLabel("Row " + i);
                    row.setBounds(10, 10 + i * 40, 120, 25);
                    content.add(row);
                }
                JTextField end = new JTextField("end");
                end.setName("endField");
                end.setBounds(10, 10 + 30 * 40, 180, 30);
                end.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        clicks[0]++;
                    }
                });
                content.add(end);
                content.setPreferredSize(new Dimension(260, 10 + 30 * 40 + 60));
                JScrollPane scroll = new JScrollPane(content);
                scroll.setName("longScroll");
                f.getContentPane().add(scroll);
                f.setSize(300, 200);
                f.setVisible(true);
                f.validate();
                holder[0] = f;
                field[0] = end;
                viewport[0] = scroll.getViewport();
            }
        });
        try {
            assertEquals(0, Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return viewport[0].getViewPosition().y;
                }
            }).intValue());
            Map<?, ?> r = post("/click", "selector=endField&mode=user");
            assertEquals("done", r.get("status"));
            assertEquals(1, Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return clicks[0];
                }
            }).intValue());
            assertTrue("the scroll pane moved to the field", Edt.query(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    return viewport[0].getViewPosition().y > 0
                            && field[0].getVisibleRect().contains(field[0].getWidth() / 2, field[0].getHeight() / 2);
                }
            }).booleanValue());
        } finally {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    holder[0].dispose();
                }
            });
        }
    }

    @Test
    public void coverCheckRunsAgainAtTheNewPositionAfterScrolling() throws Exception {
        final JFrame[] holder = new JFrame[1];
        final int[] clicks = new int[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame f = new JFrame("Scrolled Cover Target Test");
                JPanel content = new JPanel(null);
                content.setName("scrolledCoverContent");
                JLabel cover = new JLabel("Scroll cover");
                cover.setName("scrollCover");
                cover.setOpaque(true);
                cover.setBounds(0, 10 + 30 * 40 - 5, 260, 50);
                content.add(cover);
                JTextField end = new JTextField("covered end");
                end.setName("coveredEndField");
                end.setBounds(10, 10 + 30 * 40, 180, 30);
                end.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        clicks[0]++;
                    }
                });
                content.add(end);
                content.setPreferredSize(new Dimension(260, 10 + 30 * 40 + 60));
                JScrollPane scroll = new JScrollPane(content);
                scroll.setName("coveredScroll");
                f.getContentPane().add(scroll);
                f.setSize(300, 200);
                f.setVisible(true);
                f.validate();
                holder[0] = f;
            }
        });
        try {
            RawHttp r = RawHttp.post("/click", "selector=coveredEndField&mode=user", "X-SwingPilot-Client: test");
            assertTrue(r.toString(), r.hasCode("NODE_COVERED"));
            assertTrue(r.toString(), r.body.contains("scrollCover"));
            assertTrue(r.toString(), r.body.contains("Scroll cover"));
            assertEquals(0, Edt.query(new Callable<Integer>() {
                @Override
                public Integer call() {
                    return clicks[0];
                }
            }).intValue());
        } finally {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    holder[0].dispose();
                }
            });
        }
    }

    @Test
    public void targetOutsideTheWindowWithoutScrollPaneIsOffscreen() throws Exception {
        final JFrame[] holder = new JFrame[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                JFrame f = new JFrame("Offscreen Target Test");
                JPanel panel = new JPanel(null);
                panel.setName("offscreenPanel");
                JButton button = new JButton("Far below");
                button.setName("offscreenButton");
                button.setBounds(20, 500, 120, 30);
                panel.add(button);
                f.getContentPane().add(panel);
                f.setSize(300, 160);
                f.setVisible(true);
                f.validate();
                holder[0] = f;
            }
        });
        try {
            RawHttp r = RawHttp.post("/click", "selector=offscreenButton&mode=user", "X-SwingPilot-Client: test");
            assertTrue(r.toString(), r.hasCode("NODE_OFFSCREEN"));
        } finally {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    holder[0].dispose();
                }
            });
        }
    }
}
