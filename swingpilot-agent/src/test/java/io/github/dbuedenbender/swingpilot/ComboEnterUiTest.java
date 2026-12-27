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
import java.awt.EventQueue;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JTextField;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

/** ENTER in an editable combo box: the same events as on the keyboard, whether or not the box has the focus. */
@Category(UiTest.class)
public class ComboEnterUiTest {

    private static final String[] WAYS = {
        "op=pressKey&selector=combo&key=ENTER",
        "op=pressKey&selector=editor&key=ENTER",
        "op=hotkey&selector=combo&keys=ENTER",
        "op=setText&selector=combo&text=zz&commit=enter",
        "op=setText&selector=editor&text=zz&commit=enter",
        "op=setText&selector=combo&text=zz&typed=true&commit=enter",
        "op=type&selector=combo&text=z&commit=enter",
        "op=type&selector=editor&text=z&commit=enter",
        "op=type&selector=combo&text=z%0A",
        "op=type&selector=editor&text=z%0A",
    };

    private JFrame frame;
    private JTextField other;
    private JComboBox<String> combo;
    private JTextField editor;
    private JButton ok;
    private final List<String> fired = new CopyOnWriteArrayList<>();

    private ActionListener record(final String what) {
        return new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                fired.add((e.getSource() == combo ? e.getActionCommand() : what) + "=" + combo.getSelectedItem());
            }
        };
    }

    private static void onEdt(final Runnable task) {
        Edt.query(new Callable<Object>() {
            @Override
            public Object call() {
                task.run();
                return null;
            }
        });
    }

    @Before
    public void show() throws Exception {
        assumeFalse("needs a display", GraphicsEnvironment.isHeadless());
        SwingPilotServer.start(0, "none");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Combo enter");
                frame.setLayout(new FlowLayout());
                other = new JTextField(8);
                other.addActionListener(record("other"));
                combo = new JComboBox<>(new String[]{"x", "y"});
                combo.setEditable(true);
                combo.setName("combo");
                combo.addActionListener(record("combo"));
                editor = (JTextField) combo.getEditor().getEditorComponent();
                editor.setName("editor");
                ok = new JButton("OK");
                ok.addActionListener(record("ok"));
                frame.add(other);
                frame.add(combo);
                frame.add(ok);
                frame.pack();
                frame.setVisible(true);
                frame.toFront();
            }
        });
    }

    @After
    public void close() throws Exception {
        SwingPilotServer.stop();
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                if (frame != null) {
                    frame.dispose();
                }
            }
        });
    }

    private void focus(final JComponent c) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        boolean owner = false;
        while (!owner && System.currentTimeMillis() < end) {
            owner = Edt.query(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    c.requestFocusInWindow();
                    return c.isFocusOwner();
                }
            });
            Thread.sleep(50);
        }
        assumeTrue("the window did not get the focus", owner);
    }

    /** The events of one ENTER; for the ways that add no text, "zz" is in the editor already. */
    private List<String> enter(String body, final boolean defaultButton, boolean focused) throws Exception {
        focus(focused ? editor : other);
        final String before = body.contains("text=zz") ? "x" : body.contains("text=z") ? "z" : "zz";
        onEdt(new Runnable() {
            @Override
            public void run() {
                frame.getRootPane().setDefaultButton(defaultButton ? ok : null);
                combo.setSelectedItem("x");
                editor.setText(before);
            }
        });
        fired.clear();
        RawHttp r = RawHttp.post("/exec", body, "X-SwingPilot-Client: test");
        assertEquals(body + " -> " + r.body, "done", ((Map<?, ?>) Json.parse(r.body)).get("status"));
        Edt.idle();
        return new ArrayList<>(fired);
    }

    @Test
    public void selectsTheTextOnce() throws Exception {
        for (String body : WAYS) {
            for (boolean focused : new boolean[]{true, false}) {
                assertEquals(body + " focused=" + focused, Arrays.asList("comboBoxChanged=zz", "comboBoxEdited=zz"),
                        enter(body, false, focused));
            }
        }
    }

    @Test
    public void selectsTheTextBeforeTheDefaultButton() throws Exception {
        for (String body : WAYS) {
            for (boolean focused : new boolean[]{true, false}) {
                assertEquals(body + " focused=" + focused, Arrays.asList("comboBoxChanged=zz", "ok=zz", "comboBoxEdited=zz"),
                        enter(body, true, focused));
            }
        }
    }

    /** Without a selector the key goes to the focus owner, which is the reference for the other ways. */
    @Test
    public void keyWithoutSelector() throws Exception {
        assertEquals(Arrays.asList("comboBoxChanged=zz", "ok=zz", "comboBoxEdited=zz"),
                enter("op=pressKey&key=ENTER", true, true));
    }

    @Test
    public void enterOnTheBoxRespectsTheDenyList() throws Exception {
        focus(other);
        DenyList.setDenyPatterns(Collections.singletonList("editor"));
        try {
            assertTrue(RawHttp.post("/exec", WAYS[0], "X-SwingPilot-Client: test").hasCode("NODE_DENIED"));
        } finally {
            DenyList.setDenyPatterns(Collections.<String>emptyList());
        }
        assertEquals("[]", fired.toString());
    }
}
