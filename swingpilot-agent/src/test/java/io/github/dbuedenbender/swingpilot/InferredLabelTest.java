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
import java.awt.ComponentOrientation;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.LayoutManager;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** {@code label=} for forms that place labels next to their fields without {@code setLabelFor}. */
public class InferredLabelTest {

    @After
    public void clearDenyList() {
        DenyList.setDenyPatterns(Collections.<String>emptyList());
    }

    private interface Body {
        void run();
    }

    private static void edt(final Body body) {
        Fixture.onEdt(new Callable<Object>() {
            @Override
            public Object call() {
                body.run();
                return null;
            }
        });
    }

    private static JPanel panel(LayoutManager layout, Component... components) {
        JPanel p = new JPanel(layout);
        for (Component c : components) {
            p.add(c);
        }
        p.setSize(1000, 300);
        p.doLayout();
        return p;
    }

    private static JPanel form() {
        JPanel p = new JPanel(null);
        p.setSize(1000, 600);
        return p;
    }

    private static <T extends Component> T at(JPanel p, T c, int x, int y, int w, int h) {
        c.setBounds(x, y, w, h);
        p.add(c);
        return c;
    }

    private static List<Component> find(Component root, String selector) {
        return Selectors.findAll(selector, Collections.singletonList(root));
    }

    /** The search finds exactly this field, the deny list locks it, and its node data show where the label comes from. */
    private static void labels(JPanel root, String label, Component field) {
        List<Component> found = find(root, "label=" + label);
        assertEquals("label=" + label + " -> " + found, 1, found.size());
        assertSame("label=" + label, field, found.get(0));
        assertTrue("deny label=" + label, denied("label=" + label, field));
        assertEquals(Boolean.TRUE, NodeInfo.info(field).get("labelInferred"));
    }

    private static void nothing(JPanel root, String label) {
        assertEquals("label=" + label, Collections.<Component>emptyList(), find(root, "label=" + label));
        for (Component c : root.getComponents()) {
            assertFalse("deny label=" + label + " on " + c, denied("label=" + label, c));
        }
    }

    private static boolean denied(String pattern, Component c) {
        DenyList.setDenyPatterns(Collections.singletonList(pattern));
        try {
            DenyList.checkDenied("field", c);
            return false;
        } catch (SwingPilotException e) {
            assertEquals("NODE_DENIED", e.code);
            return true;
        }
    }

    @Test
    public void flowLayout() {
        edt(new Body() {
            @Override
            public void run() {
                JTextField street = new JTextField(8);
                JComboBox<String> city = new JComboBox<>(new String[]{"Bonn"});
                JSpinner floor = new JSpinner();
                JPanel p = panel(new FlowLayout(), new JLabel("posts=0"), new JButton("Post"), new JLabel("Street:"), street,
                        new JLabel("<html><b>City</b>"), city, new JLabel("Floor"), floor);
                labels(p, "Street", street);
                labels(p, "Street:", street);
                labels(p, "City", city);
                labels(p, "Floor", floor);
                assertEquals(Collections.<Component>singletonList(street), find(p, "label*=tree"));
                nothing(p, "posts=0");
            }
        });
    }

    @Test
    public void gridBagLayoutWithTwoColumns() {
        edt(new Body() {
            @Override
            public void run() {
                JPanel p = new JPanel(new GridBagLayout());
                JTextField[] fields = new JTextField[4];
                String[] names = {"Name:", "Phone:", "Street and number:", "A considerably longer caption:"};
                for (int i = 0; i < 4; i++) {
                    GridBagConstraints g = new GridBagConstraints();
                    g.gridy = i / 2;
                    g.gridx = i % 2 * 2;
                    g.anchor = GridBagConstraints.WEST;
                    p.add(new JLabel(names[i]), g);
                    g.gridx++;
                    fields[i] = new JTextField(12);
                    p.add(fields[i], g);
                }
                p.setSize(900, 200);
                p.doLayout();
                labels(p, "Name", fields[0]);
                labels(p, "Phone", fields[1]);
                labels(p, "Street and number", fields[2]);
                labels(p, "A considerably longer caption", fields[3]);
            }
        });
    }

    @Test
    public void nullLayoutWithSlightlyMisalignedRows() {
        edt(new Body() {
            @Override
            public void run() {
                JPanel p = form();
                at(p, new JLabel("Name:"), 10, 12, 60, 16);
                JTextField name = at(p, new JTextField(), 80, 10, 100, 22);
                at(p, new JLabel("Street:"), 10, 30, 60, 16);
                JTextField street = at(p, new JTextField(), 80, 30, 100, 22);
                at(p, new JLabel("Status"), 10, 60, 60, 16);
                at(p, new JTextField(), 600, 58, 100, 22);
                labels(p, "Name", name);
                labels(p, "Street", street);
                nothing(p, "Status");
            }
        });
    }

    @Test
    public void labelAboveItsField() {
        edt(new Body() {
            @Override
            public void run() {
                JPanel p = form();
                at(p, new JLabel("Name"), 10, 10, 60, 16);
                at(p, new JLabel("Street"), 200, 10, 60, 16);
                JTextField name = at(p, new JTextField(), 10, 28, 150, 22);
                JTextField street = at(p, new JTextField(), 200, 28, 150, 22);
                at(p, new JLabel("Notes"), 10, 60, 60, 16);
                JTextArea notes = new JTextArea();
                at(p, new JScrollPane(notes), 10, 78, 340, 100);
                at(p, new JLabel("Far"), 10, 200, 60, 16);
                at(p, new JTextField(), 10, 260, 150, 22);
                labels(p, "Name", name);
                labels(p, "Street", street);
                labels(p, "Notes", notes);
                nothing(p, "Far");
            }
        });
    }

    @Test
    public void ambiguousPlacementsGiveNoMatch() {
        edt(new Body() {
            @Override
            public void run() {
                JPanel between = form();
                at(between, new JLabel("Street:"), 10, 10, 60, 20);
                at(between, new JLabel("(optional)"), 75, 10, 60, 20);
                JTextField field = at(between, new JTextField(), 140, 10, 100, 20);
                at(between, new JTextField(), 10, 34, 100, 20);
                nothing(between, "Street");
                assertEquals("(optional)", NodeInfo.info(field).get("label"));

                JPanel stacked = form();
                at(stacked, new JLabel("Range:"), 10, 10, 60, 44);
                at(stacked, new JTextField(), 80, 10, 100, 20);
                at(stacked, new JTextField(), 80, 34, 100, 20);
                nothing(stacked, "Range");

                JPanel twoLabels = form();
                at(twoLabels, new JLabel("Notes:"), 10, 10, 60, 20);
                at(twoLabels, new JLabel("Remarks:"), 10, 34, 60, 20);
                JTextArea notes = at(twoLabels, new JTextArea(), 80, 10, 200, 80);
                nothing(twoLabels, "Notes");
                nothing(twoLabels, "Remarks");
                assertFalse(NodeInfo.info(notes).containsKey("label"));

                JPanel rightOrBelow = form();
                at(rightOrBelow, new JLabel("Name:"), 10, 10, 60, 20);
                at(rightOrBelow, new JTextField(), 10, 32, 60, 20);
                at(rightOrBelow, new JTextArea(), 80, 10, 200, 80);
                nothing(rightOrBelow, "Name");

                JPanel button = form();
                at(button, new JLabel("Filter:"), 10, 10, 60, 20);
                at(button, new JButton("Choose"), 80, 10, 100, 20);
                at(button, new JTextField(), 10, 34, 100, 20);
                nothing(button, "Filter");
            }
        });
    }

    @Test
    public void unitsAndMarkersAreNoLabels() {
        edt(new Body() {
            @Override
            public void run() {
                JPanel p = form();
                at(p, new JLabel("Width:"), 10, 10, 60, 20);
                at(p, new JLabel("*"), 72, 10, 8, 20);
                JTextField width = at(p, new JTextField(), 84, 10, 60, 20);
                at(p, new JLabel("mm"), 146, 10, 30, 20);
                JTextField other = at(p, new JTextField(), 220, 10, 60, 20);
                labels(p, "Width", width);
                nothing(p, "mm");
                nothing(p, "*");
                assertFalse(NodeInfo.info(other).containsKey("label"));
            }
        });
    }

    @Test
    public void rightToLeft() {
        edt(new Body() {
            @Override
            public void run() {
                JTextField first = new JTextField(8);
                JTextField second = new JTextField(8);
                JPanel p = new JPanel(new FlowLayout());
                p.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
                p.add(new JLabel("Street:"));
                p.add(first);
                p.add(new JLabel("City:"));
                p.add(second);
                p.setSize(800, 100);
                p.doLayout();
                assertTrue("laid out from right to left", first.getX() > second.getX());
                labels(p, "Street", first);
                labels(p, "City", second);
            }
        });
    }

    @Test
    public void realLabelForWins() {
        edt(new Body() {
            @Override
            public void run() {
                JPanel p = form();
                JLabel real = at(p, new JLabel("Street:"), 10, 100, 60, 20);
                at(p, new JLabel("Street:"), 10, 10, 60, 20);
                JTextField guessed = at(p, new JTextField(), 80, 10, 100, 20);
                JTextField target = at(p, new JTextField(), 400, 100, 100, 20);
                real.setLabelFor(target);
                assertEquals(Collections.<Component>singletonList(target), find(p, "label=Street"));
                assertFalse(NodeInfo.info(target).containsKey("labelInferred"));
                assertTrue("a lock covers both", denied("label=Street", guessed) && denied("label=Street", target));

                // a field with a real label takes no second one from its surroundings
                JPanel q = form();
                JLabel own = at(q, new JLabel("Total:"), 10, 100, 60, 20);
                at(q, new JLabel("Hint"), 10, 10, 60, 20);
                JTextField field = at(q, new JTextField(), 80, 10, 100, 20);
                own.setLabelFor(field);
                nothing(q, "Hint");
                assertEquals("Total:", NodeInfo.info(field).get("label"));
            }
        });
    }

    @Test
    public void hiddenComponentsDoNotCountButHiddenFieldsStayLocked() {
        edt(new Body() {
            @Override
            public void run() {
                JPanel p = form();
                at(p, new JLabel("Street:"), 10, 10, 60, 20);
                at(p, new JButton("x"), 72, 10, 20, 20).setVisible(false);
                JTextField street = at(p, new JTextField(), 100, 10, 100, 20);
                labels(p, "Street", street);
                street.setVisible(false);
                assertTrue(find(p, "label=Street").isEmpty());
                assertTrue(denied("label=Street", street));

                JTextField never = new JTextField();
                JPanel notLaidOut = new JPanel();
                notLaidOut.add(new JLabel("City:"));
                notLaidOut.add(never);
                assertTrue(find(notLaidOut, "label=City").isEmpty());
                assertTrue("without a layout every candidate locks", denied("label=City", never));
                assertFalse(denied("label=Town", never));
            }
        });
    }

    @Test
    public void passwordsStaySecretAndCheckBoxesNeedNoOwnText() {
        edt(new Body() {
            @Override
            public void run() {
                JPasswordField password = new JPasswordField("secret", 8);
                JCheckBox active = new JCheckBox();
                JPanel p = panel(new FlowLayout(), new JLabel("Password:"), password, new JLabel("Active:"), active,
                        new JLabel("Options:"), new JCheckBox("Express"));
                labels(p, "Password", password);
                labels(p, "Active", active);
                nothing(p, "Options");
                Map<String, Object> info = NodeInfo.info(password);
                assertEquals("Password:", info.get("label"));
                assertFalse(info.toString(), info.toString().contains("secret"));
                assertNull(info.get("value"));
            }
        });
    }

    @Test(timeout = 20000)
    public void largeFormsStayFast() {
        edt(new Body() {
            @Override
            public void run() {
                JPanel p = form();
                JTextField last = null;
                for (int i = 0; i < 1500; i++) {
                    at(p, new JLabel("Field " + i + ":"), 10, i * 24, 80, 20);
                    last = at(p, new JTextField(), 100, i * 24, 100, 20);
                }
                assertEquals(Collections.<Component>singletonList(last), find(p, "label=Field 1499"));
            }
        });
    }
}
