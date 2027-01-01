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
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.net.URLEncoder;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.JTextField;

import static org.junit.Assert.assertEquals;
import static org.junit.Assume.assumeFalse;

/**
 * Non-ASCII and AltGr characters through the endpoint: umlauts and sharp s (common on German keyboards) and the
 * symbols German Windows keyboards produce with AltGr (@, euro sign, braces, brackets, backslash, pipe, tilde,
 * micro sign). Checks HTTP decoding, typed character events and the JSON endpoint on the current keyboard/display
 * platform, including Windows.
 */
@Category(UiTest.class)
public class InputCharactersUiTest {

    private static JFrame frame;
    private static JTextField field;
    private static final StringBuilder TYPED = new StringBuilder();

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Input Characters UI Test");
                field = new JTextField(30);
                field.setName("unicodeField");
                field.addKeyListener(new KeyAdapter() {
                    @Override
                    public void keyTyped(KeyEvent e) {
                        TYPED.append(e.getKeyChar());
                    }
                });
                JPanel panel = new JPanel(new BorderLayout());
                panel.add(field, BorderLayout.CENTER);
                frame.getContentPane().add(panel);
                frame.setSize(500, 120);
                frame.setVisible(true);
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

    @Before
    public void start() throws Exception {
        TYPED.setLength(0);
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                field.setText("");
            }
        });
        SwingPilotServer.start(0, "none");
    }

    @After
    public void stop() {
        SwingPilotServer.stop();
    }

    private static String q(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static Map<?, ?> post(String path, String body) throws Exception {
        RawHttp r = RawHttp.post(path, body, "X-SwingPilot-Client: test");
        assertEquals(path + " " + body + " -> " + r, 200, r.status);
        return (Map<?, ?>) Json.parse(r.body);
    }

    private static void clearTyped() throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                TYPED.setLength(0);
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

    private static String nodeText() throws Exception {
        RawHttp r = RawHttp.get("/node?selector=unicodeField");
        assertEquals(r.toString(), 200, r.status);
        return String.valueOf(((Map<?, ?>) Json.parse(r.body)).get("text"));
    }

    @Test
    public void typesUmlautsAsKeyEvents() throws Exception {
        final String text = "Grüße aus Köln: ÄÖÜ äöü ß";
        post("/setText", "selector=unicodeField&typed=true&text=" + q(text));
        assertEquals(text, fieldText());
        assertEquals(text, TYPED.toString());
        assertEquals(text, nodeText());

        post("/type", "selector=unicodeField&text=" + q(" – Straße"));
        assertEquals(text + " – Straße", fieldText());
        assertEquals(text + " – Straße", TYPED.toString());
        assertEquals(text + " – Straße", nodeText());
    }

    @Test
    public void typesCharactersProducedWithAltGr() throws Exception {
        final String altGr = "@€{[]}\\|~µ";
        post("/setText", "selector=unicodeField&typed=true&text=" + q(altGr));
        assertEquals(altGr, fieldText());
        assertEquals(altGr, TYPED.toString());
        assertEquals(altGr, nodeText());

        clearTyped();
        post("/setText", "selector=unicodeField&text=" + q("Preis: 5 "));
        post("/type", "selector=unicodeField&text=" + q("€ @ {ok} [1] \\ | ~ µ"));
        final String expected = "Preis: 5 € @ {ok} [1] \\ | ~ µ";
        assertEquals(expected, fieldText());
        assertEquals("€ @ {ok} [1] \\ | ~ µ", TYPED.toString());
        assertEquals(expected, nodeText());
    }
}
