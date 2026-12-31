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
import org.junit.Before;
import org.junit.Test;

import java.awt.Component;
import java.awt.Container;
import java.awt.FocusTraversalPolicy;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDesktopPane;
import javax.swing.JInternalFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JRootPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.MenuElement;
import javax.swing.MenuSelectionManager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

/** The deny list for every way to send keys, in a root pane without a window (headless). */
public class DenyKeysTest {

    private JRootPane root;
    private JTextField field;
    private JPasswordField password;
    private JButton post;
    private JButton other;
    private AtomicInteger keys;

    @Before
    public void build() {
        edt(new Runnable() {
            @Override
            public void run() {
                root = new JRootPane();
                field = new JTextField("old");
                password = new JPasswordField();
                post = new JButton("Post");
                post.setName("postButton");
                other = new JButton("Other");
                keys = new AtomicInteger();
                field.addKeyListener(new KeyAdapter() {
                    @Override
                    public void keyPressed(KeyEvent e) {
                        keys.incrementAndGet();
                    }
                });
                JPanel panel = new JPanel();
                panel.add(field);
                panel.add(password);
                panel.add(post);
                panel.add(other);
                root.setContentPane(panel);
            }
        });
        DenyList.setDenyPatterns(Collections.singletonList("postButton"));
    }

    @After
    public void clear() {
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        MenuSelectionManager.defaultManager().clearSelectedPath();
    }

    private static void edt(final Runnable body) {
        Fixture.onEdt(new Callable<Object>() {
            @Override
            public Object call() {
                body.run();
                return null;
            }
        });
    }

    private void set(final Component c, final String text, final Actions.Commit commit, final boolean typed) {
        edt(new Runnable() {
            @Override
            public void run() {
                Actions.setText(c, text, commit, typed);
            }
        });
    }

    private void type(final Component c, final String text, final Actions.Commit commit) {
        edt(new Runnable() {
            @Override
            public void run() {
                Actions.type(c, text, commit);
            }
        });
    }

    private void press(final Component c, final String key, final int modifiers) {
        edt(new Runnable() {
            @Override
            public void run() {
                DenyList.checkKey(c, InputOps.keyStroke(key, modifiers));
            }
        });
    }

    private String denied(Runnable action) {
        try {
            action.run();
        } catch (SwingPilotException e) {
            assertEquals(e.getMessage(), "NODE_DENIED", e.code);
            assertEquals("text changed", "old", field.getText());
            assertEquals("keys sent", 0, keys.get());
            return e.getMessage();
        }
        fail("not denied");
        return null;
    }

    private String setDenied(final String text, final Actions.Commit commit, final boolean typed) {
        return denied(new Runnable() {
            @Override
            public void run() {
                set(field, text, commit, typed);
            }
        });
    }

    private String typeDenied(final String text, final Actions.Commit commit) {
        return denied(new Runnable() {
            @Override
            public void run() {
                type(field, text, commit);
            }
        });
    }

    private void pressDenied(final Component c, final String key, final int modifiers) {
        denied(new Runnable() {
            @Override
            public void run() {
                press(c, key, modifiers);
            }
        });
    }

    private void bind(final JComponent c, KeyStroke key) {
        c.registerKeyboardAction(new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                c.setToolTipText("fired");
            }
        }, key, JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    @Test
    public void everyWayToSendEnterIsStoppedByADeniedDefaultButton() {
        root.setDefaultButton(post);
        setDenied("x", Actions.Commit.ENTER, false);
        setDenied("x", Actions.Commit.parse("true"), false);
        setDenied("x", Actions.Commit.ENTER, true);
        setDenied("x\ny", Actions.Commit.NONE, true);
        typeDenied("x", Actions.Commit.ENTER);
        typeDenied("x\n", Actions.Commit.NONE);
        typeDenied("x\r", Actions.Commit.NONE);
        pressDenied(field, "ENTER", 0);
    }

    @Test
    public void editableCombosFollowTheSameRules() {
        root.setDefaultButton(post);
        final JComboBox<String> combo = new JComboBox<>(new String[]{"a"});
        combo.setEditable(true);
        root.getContentPane().add(combo);
        for (final boolean typed : new boolean[]{false, true}) {
            denied(new Runnable() {
                @Override
                public void run() {
                    set(combo, "x", Actions.Commit.ENTER, typed);
                }
            });
        }
        assertEquals("a", combo.getSelectedItem());
        assertEquals("a", combo.getEditor().getItem());
        set(combo, "x", Actions.Commit.FOCUS, true);
        assertEquals("x", combo.getSelectedItem());
    }

    @Test
    public void typingWithoutEnterAndOtherCommitsStillWork() {
        root.setDefaultButton(post);
        type(field, " Grace", Actions.Commit.NONE);
        assertEquals("old Grace", field.getText());
        set(field, "new", Actions.Commit.FOCUS, false);
        assertEquals("new", field.getText());
        set(field, "tab", Actions.Commit.TAB, false);
        assertEquals("tab", field.getText());
        set(field, "typed", Actions.Commit.TAB, true);
        assertEquals("typed", field.getText());
        set(field, "a\nb", Actions.Commit.NONE, false);
    }

    @Test
    public void enterWorksWithAnAllowedOrADisabledDefaultButton() {
        root.setDefaultButton(other);
        set(field, "x", Actions.Commit.ENTER, false);
        type(field, "y\n", Actions.Commit.NONE);
        assertEquals("xy", field.getText());
        root.setDefaultButton(post);
        post.setEnabled(false);
        set(field, "z", Actions.Commit.ENTER, true);
        assertEquals("z", field.getText());
    }

    @Test
    public void pressedTypedAndReleasedBindingsCount() {
        bind(post, KeyStroke.getKeyStroke('#'));
        typeDenied("a#b", Actions.Commit.NONE);
        setDenied("a#b", Actions.Commit.NONE, true);
        bind(post, KeyStroke.getKeyStroke(KeyEvent.VK_Q, 0));
        typeDenied("q", Actions.Commit.NONE);
        pressDenied(field, "Q", 0);
        bind(post, KeyStroke.getKeyStroke(KeyEvent.VK_R, 0, true));
        typeDenied("r", Actions.Commit.NONE);
        bind(post, KeyStroke.getKeyStroke(KeyEvent.VK_W, InputEvent.SHIFT_DOWN_MASK));
        typeDenied("W", Actions.Commit.NONE);
        bind(post, KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0));
        setDenied("x", Actions.Commit.TAB, false);
        typeDenied("x\t", Actions.Commit.NONE);
        // the other case of a bound letter is another key stroke
        type(field, "Qw", Actions.Commit.NONE);
        assertEquals("oldQw", field.getText());
    }

    @Test
    public void bindingsOfAllowedComponentsDoNotCount() {
        bind(other, KeyStroke.getKeyStroke('#'));
        type(field, "#", Actions.Commit.NONE);
        assertEquals("old#", field.getText());
    }

    @Test
    public void lettersOfADeniedMnemonicCanBeTyped() {
        post.setMnemonic('G');
        type(field, "gG", Actions.Commit.NONE);
        assertEquals("oldgG", field.getText());
        field.setText("old");
        keys.set(0);
        press(field, "G", 0);
        pressDenied(field, "G", InputEvent.ALT_DOWN_MASK);
    }

    @Test
    public void acceleratorsOfDeniedMenuItemsCount() {
        JMenuBar bar = new JMenuBar();
        JMenu menu = new JMenu("File");
        JMenuItem item = new JMenuItem("Post");
        item.setName("postButton");
        item.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_P, 0));
        menu.add(item);
        bar.add(menu);
        root.setJMenuBar(bar);
        typeDenied("xp", Actions.Commit.NONE);
        type(field, "x", Actions.Commit.NONE);
    }

    @Test
    public void enterAndSpaceFireTheSelectedItemOfAnOpenMenu() {
        final JMenuItem item = new JMenuItem("Post");
        item.setName("postButton");
        edt(new Runnable() {
            @Override
            public void run() {
                MenuSelectionManager.defaultManager().setSelectedPath(new MenuElement[]{item});
            }
        });
        pressDenied(root, "ENTER", 0);
        typeDenied("a b", Actions.Commit.NONE);
        type(field, "ab", Actions.Commit.NONE);
    }

    @Test
    public void internalFramesKeepTheirDefaultButton() {
        JDesktopPane desktop = new JDesktopPane();
        JInternalFrame inner = new JInternalFrame("inner");
        JTextField innerField = new JTextField();
        JButton innerPost = new JButton("Post");
        innerPost.setName("postButton");
        inner.getContentPane().add(innerField);
        inner.getRootPane().setDefaultButton(innerPost);
        desktop.add(inner);
        root.getContentPane().add(desktop);
        pressDenied(innerField, "ENTER", 0);
        set(field, "x", Actions.Commit.ENTER, false);
        assertEquals("x", field.getText());
    }

    /** Swing's ENTER action of a text field fires the listeners of the focused text field, not of the target. */
    @Test
    public void enterMustNotFireADeniedTextFieldThatHasTheFocus() {
        final AtomicInteger fired = new AtomicInteger();
        final JTextField denied = new JTextField();
        denied.setName("postButton");
        denied.addActionListener(new java.awt.event.ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                fired.incrementAndGet();
            }
        });
        focusGained(denied);
        try {
            setDenied("x", Actions.Commit.ENTER, false);
            typeDenied("x\n", Actions.Commit.NONE);
            type(field, "x", Actions.Commit.NONE);
            assertEquals(0, fired.get());
        } finally {
            focusGained(field);
        }
        set(field, "y", Actions.Commit.ENTER, false);
        assertEquals("y", field.getText());
    }

    private static void focusGained(final JTextField f) {
        edt(new Runnable() {
            @Override
            public void run() {
                for (java.awt.event.FocusListener l : f.getFocusListeners()) {
                    l.focusGained(new java.awt.event.FocusEvent(f, java.awt.event.FocusEvent.FOCUS_GAINED));
                }
            }
        });
    }

    /** AWT delivers what is typed after a traversal key to the component that gets the focus. */
    @Test
    public void keysAfterATabMustNotReachADeniedComponent() {
        order(field, post, other);
        typeDenied("x\t ", Actions.Commit.NONE);
        typeDenied("x\t", Actions.Commit.ENTER);
        setDenied("x\t ", Actions.Commit.NONE, true);
        type(field, "x\t", Actions.Commit.NONE);
        type(field, "\t", Actions.Commit.TAB);
        order(field, other, post);
        type(field, "x\t ", Actions.Commit.NONE);
        order(field, password, post);
        type(field, "\tpw\t", Actions.Commit.NONE);
        field.setText("old");
        keys.set(0);
        typeDenied("\tpw\t ", Actions.Commit.NONE);
        // a text area takes TAB as text
        JTextArea area = new JTextArea();
        root.getContentPane().add(area);
        order(area, post);
        type(area, "a\tb", Actions.Commit.NONE);
        assertEquals("a\tb", area.getText());
    }

    private void order(Component... components) {
        final List<Component> order = new ArrayList<>(Arrays.asList(components));
        root.setFocusCycleRoot(true);
        root.setFocusTraversalPolicy(new FocusTraversalPolicy() {
            private Component at(Component c, int step) {
                return order.get((order.indexOf(c) + step + order.size()) % order.size());
            }

            @Override
            public Component getComponentAfter(Container r, Component c) {
                return at(c, 1);
            }

            @Override
            public Component getComponentBefore(Container r, Component c) {
                return at(c, -1);
            }

            @Override
            public Component getFirstComponent(Container r) {
                return order.get(0);
            }

            @Override
            public Component getLastComponent(Container r) {
                return order.get(order.size() - 1);
            }

            @Override
            public Component getDefaultComponent(Container r) {
                return order.get(0);
            }
        });
    }

    @Test
    public void theMessageDoesNotRepeatAPasswordCharacter() {
        bind(post, KeyStroke.getKeyStroke('#'));
        String message = denied(new Runnable() {
            @Override
            public void run() {
                type(password, "a#", Actions.Commit.NONE);
            }
        });
        assertFalse(message, message.contains("#"));
        assertEquals(0, password.getDocument().getLength());
    }

    /** 200,000 characters: one search per text, not one per character. */
    @Test(timeout = 60000)
    public void longTextsAreCheckedOnce() {
        final AtomicInteger searches = new AtomicInteger();
        JPanel counted = new JPanel() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component[] getComponents() {
                searches.incrementAndGet();
                return super.getComponents();
            }
        };
        root.getContentPane().add(counted);
        final char[] text = new char[200000];
        Arrays.fill(text, 'x');
        edt(new Runnable() {
            @Override
            public void run() {
                DenyList.checkText(field, new String(text), null);
            }
        });
        assertEquals(1, searches.get());
    }
}
