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
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JTextField;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;

@Category(UiTest.class)
public class EnterKeyUiTest {
    private JFrame frame;
    private JTextField a;
    private JTextField plain;
    private final List<String> fired = new CopyOnWriteArrayList<>();

    private ActionListener record(final String what) {
        return new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                fired.add(what);
            }
        };
    }

    @Before
    public void start() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless());
        SwingPilotServer.start(0, "none");
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Enter");
                frame.setLayout(new FlowLayout());
                a = new JTextField(8);
                a.setName("a");
                a.addActionListener(record("a"));
                plain = new JTextField(8);
                plain.setName("plain");
                JTextField b = new JTextField(8);
                b.setName("b");
                b.addActionListener(record("b"));
                JComboBox<String> combo = new JComboBox<>(new String[]{"x", "y"});
                combo.setEditable(true);
                combo.setName("combo");
                combo.addActionListener(record("combo"));
                JButton ok = new JButton("OK");
                ok.addActionListener(record("default"));
                frame.add(a);
                frame.add(plain);
                frame.add(b);
                frame.add(combo);
                frame.add(ok);
                frame.getRootPane().setDefaultButton(ok);
                frame.pack();
                frame.setVisible(true);
                frame.toFront();
            }
        });
    }

    private void focus(final JTextField f) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        boolean owner = false;
        while (!owner && System.currentTimeMillis() < end) {
            owner = Edt.query(new Callable<Boolean>() {
                @Override
                public Boolean call() {
                    f.requestFocusInWindow();
                    return f.isFocusOwner();
                }
            });
            Thread.sleep(50);
        }
        assumeTrue("window did not get the focus", owner);
    }

    @After
    public void stop() throws Exception {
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

    private void post(String body) throws Exception {
        RawHttp r = RawHttp.post("/exec", body, "X-SwingPilot-Client: test");
        assertEquals(body + " -> " + r, 200, r.status);
        assertEquals("done", ((Map<?, ?>) Json.parse(r.body)).get("status"));
        Edt.idle();
        System.out.println("RV " + body + " -> " + fired);
    }

    @Test
    public void setTextEnterWhileAnotherFieldHasFocus() throws Exception {
        focus(a);
        post("op=setText&selector=b&text=1&commit=enter");
        assertEquals("[b]", fired.toString());
    }

    @Test
    public void setTextEnterWhileAFieldWithoutListenerHasFocus() throws Exception {
        focus(plain);
        post("op=setText&selector=b&text=1&commit=enter");
        assertEquals("[b]", fired.toString());
    }

    @Test
    public void typedEnterWhileAnotherFieldHasFocus() throws Exception {
        focus(a);
        post("op=type&selector=b&text=1&commit=enter");
        assertEquals("[b]", fired.toString());
    }

    @Test
    public void pressKeyWhileAnotherFieldHasFocus() throws Exception {
        focus(a);
        post("op=pressKey&selector=b&key=ENTER");
        assertEquals("[b]", fired.toString());
    }

    @Test
    public void fieldWithoutListenerStillReachesTheDefaultButton() throws Exception {
        focus(a);
        post("op=setText&selector=plain&text=1&commit=enter");
        assertEquals("[default]", fired.toString());
    }

    @Test
    public void enterDoesNotRunTheActionOfADeniedField() throws Exception {
        SwingPilotServer.stop();
        System.setProperty("swingpilot.deny", "name=a");
        try {
            SwingPilotServer.start(0, "none");
            focus(a);
            post("op=setText&selector=b&text=1&commit=enter");
            assertEquals("[b]", fired.toString());
        } finally {
            System.clearProperty("swingpilot.deny");
        }
    }

    /** The default button (Save, OK, Search) must see the text that ENTER committed, as with a real keyboard. */
    @Test
    public void theDefaultButtonSeesTheCommittedComboValue() throws Exception {
        focus(plain);
        final JComboBox<?> combo = (JComboBox<?>) frame.getContentPane().getComponent(3);
        frame.getRootPane().getDefaultButton().addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                fired.add("saved=" + combo.getSelectedItem());
            }
        });
        post("op=setText&selector=combo&text=zz&commit=enter");
        org.junit.Assert.assertTrue(fired.toString(), fired.contains("saved=zz"));
    }

    /** Reference: what Swing does when the editor of the combo box really has the focus. */
    @Test
    public void comboEnterWithRealFocus() throws Exception {
        focus((JTextField) ((JComboBox<?>) frame.getContentPane().getComponent(3)).getEditor().getEditorComponent());
        post("op=setText&selector=combo&text=zz&commit=enter");
        System.out.println("RV focused combo " + fired);
    }

    @Test
    public void comboEnterWhileAnotherFieldHasFocus() throws Exception {
        focus(a);
        post("op=setText&selector=combo&text=zz&commit=enter");
        System.out.println("RV combo " + URLEncoder.encode(fired.toString(), "UTF-8"));
        org.junit.Assert.assertFalse(fired.contains("a"));
    }
}
