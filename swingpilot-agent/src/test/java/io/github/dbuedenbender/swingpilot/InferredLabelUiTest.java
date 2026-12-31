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

import java.awt.Component;
import java.awt.EventQueue;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeFalse;

/** Inferred labels against a showing window: view, actions, strict mode and deny list. Needs a display. */
@Category(UiTest.class)
public class InferredLabelUiTest {

    private JFrame frame;
    private JTextField street;

    @Before
    public void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Label UI Test");
                street = new JTextField(8);
                JPanel form = new JPanel(new FlowLayout());
                form.add(new JLabel("Street:"));
                form.add(street);
                for (int i = 0; i < 2; i++) {
                    form.add(new JLabel("Twice:"));
                    form.add(new JTextField(8));
                }
                frame.add(form);
                frame.setSize(900, 200);
                frame.setVisible(true);
            }
        });
    }

    @After
    public void close() throws Exception {
        System.clearProperty("swingpilot.strictSelectors");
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

    private static Map<String, Object> type(String selector) {
        return Edt.action(selector, null, null, false, false, new Edt.Action() {
            @Override
            public void run(Component c) {
                ((JTextField) c).setText("Main St");
            }
        });
    }

    private static void rejected(String selector, String code) {
        try {
            type(selector);
            fail(selector);
        } catch (SwingPilotException e) {
            assertEquals(code, e.code);
        }
    }

    @Test
    public void viewMarksInferredLabels() {
        Map<String, Object> view = Fixture.onEdt(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                return TreeInfo.view(frame, 30, 100);
            }
        });
        boolean marked = false;
        for (Object node : (List<?>) view.get("nodes")) {
            Map<?, ?> m = (Map<?, ?>) node;
            marked |= "Street:".equals(m.get("label")) && Boolean.TRUE.equals(m.get("labelInferred"));
        }
        assertTrue(view.toString(), marked);
    }

    @Test
    public void strictModeAcceptsTheOnlyFieldAndRejectsTwo() {
        System.setProperty("swingpilot.strictSelectors", "true");
        Map<?, ?> node = (Map<?, ?>) type("label=Street").get("node");
        assertEquals("Main St", node.get("text"));
        assertEquals(Boolean.TRUE, node.get("labelInferred"));
        rejected("label=Twice", "NODE_AMBIGUOUS");
    }

    @Test
    public void denyPatternLocksTheFieldUnderAnySelector() {
        DenyList.setDenyPatterns(Collections.singletonList("label=Street"));
        rejected("label=Street", "NODE_DENIED");
        rejected("JTextField", "NODE_DENIED");
        assertEquals("", Fixture.onEdt(new Callable<String>() {
            @Override
            public String call() {
                return street.getText();
            }
        }));
    }
}
