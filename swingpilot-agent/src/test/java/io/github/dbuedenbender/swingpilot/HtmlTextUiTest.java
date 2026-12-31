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
import org.junit.experimental.categories.Category;

import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeFalse;

/** HTML captions through the operations against a showing window. Needs a display. */
@Category(UiTest.class)
public class HtmlTextUiTest {

    private JFrame frame;
    private volatile String fired;

    private <T extends JMenuItem> T item(T item, final String result) {
        item.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                fired = result;
            }
        });
        return item;
    }

    @Before
    public void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Html UI Test");
                JMenuBar bar = new JMenuBar();
                JMenu file = new JMenu("<html><u>F</u>ile</html>");
                file.add(item(new JMenuItem("<html><b>Save</b> all</html>"), "saved"));
                bar.add(file);
                frame.setJMenuBar(bar);
                JButton post = new JButton("<html><b>Post</b> all</html>");
                post.setName("post");
                JPopupMenu popup = new JPopupMenu();
                popup.add(item(new JMenuItem("<html>Copy&nbsp;row"), "copied"));
                post.setComponentPopupMenu(popup);
                frame.add(post);
                frame.setSize(400, 200);
                frame.setVisible(true);
            }
        });
    }

    @After
    public void close() throws Exception {
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                if (frame != null) {
                    frame.dispose();
                }
            }
        });
    }

    private static Map<String, String> params(String key, String value) {
        Map<String, String> p = new HashMap<>();
        p.put(key, value);
        p.put("window", "title:Html UI Test");
        return p;
    }

    @Test
    public void menusContextMenusAndDenyPatternsUseTheVisibleText() {
        assertEquals("done", MenuOps.menu(params("path", "File > Save all")).get("status"));
        assertEquals("saved", fired);

        Map<String, Object> opened = MenuOps.contextMenu(params("selector", "text=Post all"));
        assertTrue(opened.toString(), opened.containsKey("items"));
        assertEquals("done", MenuOps.contextMenuItem(params("item", "Copy row")).get("status"));
        assertEquals("copied", fired);

        fired = null;
        DenyList.setDenyPatterns(Collections.singletonList("text=Save all"));
        try {
            MenuOps.menu(params("path", "File > Save all"));
            fail();
        } catch (SwingPilotException e) {
            assertEquals("NODE_DENIED", e.code);
        }
        assertEquals(null, fired);
        assertEquals(1, Fixture.onEdt(new Callable<Object>() {
            @Override
            public Object call() {
                return Selectors.matches("text=Post all", null, 10).get("count");
            }
        }));
    }
}
