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

import org.junit.After;
import org.junit.Test;

import java.awt.Component;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Callable;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Captions written as HTML are found, and locked, by the text the user sees. */
public class HtmlTextTest {

    private static final String SAVE_ALL = "<html><b>Save</b> all</html>";

    @After
    public void clearDenyList() {
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    private static int hits(final String selector, final JComponent... components) {
        return Fixture.onEdt(new Callable<Integer>() {
            @Override
            public Integer call() {
                JPanel root = new JPanel();
                for (JComponent c : components) {
                    root.add(c);
                }
                List<Component> found = Selectors.findAll(selector, Collections.singletonList(root));
                int self = 0;
                for (JComponent c : components) {
                    self += Selectors.matchesSelf(c, selector) ? 1 : 0;
                }
                assertEquals("search and deny list must agree on " + selector, found.size(), self);
                return found.size();
            }
        });
    }

    private static void button(String html, String selector) {
        assertEquals(selector + " on " + html, 1, hits(selector, new JButton(html)));
    }

    private static void noButton(String html, String selector) {
        assertEquals(selector + " on " + html, 0, hits(selector, new JButton(html)));
    }

    private static boolean denied(final Runnable check) {
        return Fixture.onEdt(new Callable<Boolean>() {
            @Override
            public Boolean call() {
                try {
                    check.run();
                    return false;
                } catch (SwingPilotException e) {
                    assertEquals("NODE_DENIED", e.code);
                    return true;
                }
            }
        });
    }

    @Test
    public void textMatchesWhatTheUserSees() {
        button(SAVE_ALL, "text=Save all");
        button(SAVE_ALL, "text*=ave al");
        button("<HTML>Save<BR>all", "text=Save all");
        button("<html>Save<br/>\n   all", "text=Save all");
        button("<html><p>Save</p><p>all</p>", "text=Save all");
        button("<html>Sa<b>ve</b>", "text=Save");
        button("<html><font title=\"a>b\">Save</font>", "text=Save");
        button("<html><head><title>T</title><style>b {color: red}</style></head><body>Save<!-- not me --></body>", "text=Save");
        noButton(SAVE_ALL, "text=Save");
    }

    @Test
    public void entitiesAreResolvedOnceAndNbspIsABlank() {
        button("<html>Cut &amp; paste", "text=Cut & paste");
        button("<html>&Uuml;bernehmen &#252; &#xFC;", "text=\u00dcbernehmen \u00fc \u00fc");
        button("<html>Save&nbsp;&nbsp;all", "text=Save all");
        button("<html>a &amp;lt; b", "text=a &lt; b");
        button("<html>1 &lt; 2", "text=1 < 2");
    }

    @Test
    public void rawTextStaysValid() {
        button(SAVE_ALL, "text=" + SAVE_ALL);
        button(SAVE_ALL, "text*=<b>Save</b>");
        button("a &amp; b", "text=a &amp; b");
        noButton("a &amp; b", "text=a & b");
    }

    @Test
    public void onlyWhatSwingRendersAsHtmlIsInterpreted() {
        noButton(" <html>Save", "text=Save");
        noButton("<b>Save</b>", "text=Save");
        JButton plain = new JButton();
        plain.putClientProperty("html.disable", Boolean.TRUE);
        plain.setText("<html>Save");
        assertEquals(0, hits("text=Save", plain));
        // disabled too late: the text is already rendered as HTML
        JButton late = new JButton("<html>Save");
        late.putClientProperty("html.disable", Boolean.TRUE);
        assertEquals(1, hits("text=Save", late));
    }

    @Test
    public void typedTextIsNeverInterpreted() {
        assertEquals(0, hits("text=Save all", new JTextField(SAVE_ALL), new JTextArea(SAVE_ALL),
                new JEditorPane("text/plain", SAVE_ALL)));
        assertEquals(1, hits("text=" + SAVE_ALL, new JTextField(SAVE_ALL)));
    }

    @Test
    public void tooltipTitleAccessibleNameAndLabelMatchToo() {
        JButton icon = new JButton();
        icon.setToolTipText("<html>Post<br>all orders</html>");
        assertEquals(1, hits("tooltip=Post all orders", icon));
        assertEquals(1, hits("tooltip*=all ord", icon));

        JPanel group = new JPanel();
        group.setBorder(BorderFactory.createTitledBorder("<html><i>Delivery</i> address</html>"));
        assertEquals(1, hits("title=Delivery address", group));
        assertEquals(1, hits("title*=address", group));

        assertEquals(1, hits("accessible=save all", new JButton(SAVE_ALL)));
        assertEquals(1, hits("accessible*=Save all", new JButton(SAVE_ALL)));

        JTextField street = new JTextField();
        JLabel label = new JLabel("<html><b>Street</b>&nbsp;name:</html>");
        label.setLabelFor(street);
        assertEquals(1, hits("label=Street name", label, street));
        assertEquals(1, hits("label=Street name:", label, street));
        assertEquals(1, hits("label*=eet na", label, street));
        assertEquals(0, hits("label=Street", label, street));
    }

    @Test
    public void everyLabelOfAFieldFindsAndLocksIt() {
        JTextField field = new JTextField();
        JLabel first = new JLabel("Amount:");
        first.setLabelFor(field);
        JLabel second = new JLabel("(net)");
        second.setLabelFor(field);
        assertEquals(1, hits("label=Amount", first, second, field));
        assertEquals(1, hits("label=(net)", first, second, field));
    }

    @Test
    public void denyPatternsLockHtmlButtonsAndTabs() {
        final JButton save = new JButton(SAVE_ALL);
        final JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("<html>Danger<br>zone</html>", new JPanel());
        tabs.addTab("Orders ", new JPanel());
        DenyList.setDenyPatterns(java.util.Arrays.asList("text=Save all", "text=Danger zone"));
        assertTrue(denied(new Runnable() {
            @Override
            public void run() {
                DenyList.checkDenied("save", save);
            }
        }));
        Runnable danger = new Runnable() {
            @Override
            public void run() {
                DenyList.checkTab(tabs, 0);
            }
        };
        assertTrue(denied(danger));
        DenyList.setDenyPatterns(Collections.singletonList("text*=ger zo"));
        assertTrue(denied(danger));
        DenyList.setDenyPatterns(Collections.singletonList("text=Orders"));
        assertFalse(denied(danger));
        assertTrue(denied(new Runnable() {
            @Override
            public void run() {
                DenyList.checkTab(tabs, 1);
            }
        }));
    }

    @Test
    public void tabsAreSelectedByTheirVisibleTitle() {
        Fixture.onEdt(new Callable<Object>() {
            @Override
            public Object call() {
                JTabbedPane tabs = new JTabbedPane();
                tabs.addTab("First", new JPanel());
                tabs.addTab("<html><b>Order</b> lines</html>", new JPanel());
                tabs.addTab("Order lines", new JPanel());
                tabs.addTab("<html>Last&nbsp;tab", new JPanel());
                Actions.select(tabs, "<html><b>Order</b> lines</html>", null);
                assertEquals(1, tabs.getSelectedIndex());
                Actions.select(tabs, "Order lines", null);
                assertEquals("the literal title wins", 2, tabs.getSelectedIndex());
                Actions.select(tabs, "Last tab", null);
                assertEquals(3, tabs.getSelectedIndex());
                try {
                    Actions.select(tabs, "Nope", null);
                    fail();
                } catch (SwingPilotException e) {
                    assertTrue(e.getMessage(), e.getMessage().contains("Nope"));
                }
                return null;
            }
        });
    }

    @Test
    public void headersResolveEntitiesAndLineBreaks() {
        String header = Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                JTable table = new JTable(new DefaultTableModel(new Object[]{"<html>Qty &amp;<br>unit</html>"}, 1));
                assertEquals(0, TableOps.column(table, "Qty & unit"));
                return CellText.headerText(table, 0);
            }
        });
        assertEquals("Qty & unit", header);
    }

    @Test
    public void menuEntriesAreFoundByVisibleTextWhenNoneHasItLiterally() {
        Fixture.onEdt(new Callable<Object>() {
            @Override
            public Object call() {
                JMenu menu = new JMenu("File");
                JMenuItem html = menu.add(new JMenuItem("<html><b>Save</b> all"));
                JMenuItem other = menu.add(new JMenuItem("<html>Print&nbsp;now"));
                JMenuItem literal = menu.add(new JMenuItem("Save all"));
                assertSame(literal, MenuOps.child(menu, "Save all"));
                assertSame(other, MenuOps.child(menu, "Print now"));
                assertSame(html, MenuOps.entryReading(menu.getMenuComponents(), JMenuItem.class, "Save all"));
                assertNull(MenuOps.entryReading(menu.getMenuComponents(), JMenu.class, "Save all"));
                try {
                    MenuOps.child(menu, "Save");
                    fail();
                } catch (SwingPilotException e) {
                    assertEquals("MENU_NOT_FOUND", e.code);
                }
                return null;
            }
        });
    }

    @Test(timeout = 20000)
    public void brokenMarkupNeitherThrowsNorHangs() {
        StringBuilder open = new StringBuilder("<html>");
        for (int i = 0; i < 20000; i++) {
            open.append(i % 2 == 0 ? "<" : "&");
        }
        VisibleText.of(open.toString());
        Random random = new Random(7);
        String[] parts = {"<", ">", "&", ";", "\"", "'", "<b>", "</b>", "<!--", "-->", "<br", "/>", "&#", "x41", "&amp;",
            "<style>", "</style>", "<table>", "<td>", " ", "text", "<p/>", "<title>", "\u0000", "<!", "<a href="};
        for (int n = 0; n < 2000; n++) {
            StringBuilder html = new StringBuilder("<html>");
            for (int i = random.nextInt(20); i > 0; i--) {
                html.append(parts[random.nextInt(parts.length)]);
            }
            assertNotNull(html.toString(), VisibleText.of(html.toString()));
        }
        assertNull(VisibleText.of(null));
    }
}
