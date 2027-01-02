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

import io.github.dbuedenbender.swingpilot.springtest.SpringApp;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import javax.swing.JFrame;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** Spring context discovery through objects reachable from a real showing window. */
@Category(UiTest.class)
public class SpringContextsUiTest {

    private JFrame frame;

    @Before
    public void clearFixture() {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        SpringApp.clear();
    }

    @After
    public void closeWindow() throws Exception {
        SpringApp.clear();
        if (frame != null) {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
            frame = null;
        }
    }

    @Test
    public void contextReachableThroughAWindowIsFound() throws Exception {
        final Object context = SpringApp.newContext("window-demo");
        final SpringContexts.Result[] out = new SpringContexts.Result[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new SpringApp.ContextFrame(context);
                frame.setVisible(true);
                out[0] = SpringContexts.find(8, 5000);
            }
        });
        SpringContexts.Result result = out[0];
        assertNotNull(result.message, result.message);
        assertSame(context, result.chosen.get());
        assertEquals("window", result.chosen.source);
        assertTrue(result.chosen.where, result.chosen.where.contains("ContextFrame"));
        assertTrue(result.chosen.where, result.chosen.where.contains("controller"));
        assertEquals(Boolean.TRUE, result.toMap().get("found"));
    }

    @Test
    public void contextReachableThroughAButtonListenerIsFound() throws Exception {
        final Object context = SpringApp.newContext("window-listener");
        final SpringContexts.Result[] out = new SpringContexts.Result[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new SpringApp.ListenerFrame(context);
                frame.setVisible(true);
                out[0] = SpringContexts.find(8, 5000);
            }
        });
        SpringContexts.Result result = out[0];
        assertNotNull(result.message, result.message);
        assertSame(context, result.chosen.get());
        assertEquals("window", result.chosen.source);
        assertTrue(result.chosen.where, result.chosen.where.contains("ListenerFrame"));
        assertTrue(result.chosen.where, result.chosen.where.contains("actionListeners"));
    }
}
