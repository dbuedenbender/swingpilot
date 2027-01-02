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
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.experimental.categories.Category;

import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;
import javax.swing.JFrame;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/**
 * The read endpoints against a real, showing window. Needs a display: run with {@code -Dtest.headless=false}
 * (Windows desktop, or xvfb-run under Linux); in the default headless build the class is skipped.
 */
@Category(UiTest.class)
public class EndpointUiTest {

    private static Fixture f;
    private static JFrame frame;

    @BeforeClass
    public static void showWindow() throws Exception {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        f = Fixture.create();
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                frame = new JFrame("Endpoint UI Test");
                frame.setName("testFrame");
                frame.setContentPane(f.root);
                frame.setSize(700, 500);
                frame.setVisible(true);
            }
        });
        SwingPilotServer.start(0, "none");
    }

    @AfterClass
    public static void close() throws Exception {
        SwingPilotServer.stop();
        if (frame != null) {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    frame.dispose();
                }
            });
        }
    }

    private static String q(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static Map<?, ?> json(String path) throws Exception {
        RawHttp r = RawHttp.get(path);
        assertEquals(r.toString(), 200, r.status);
        assertFalse("password leaked: " + path, r.body.contains("secret"));
        return (Map<?, ?>) Json.parse(r.body);
    }

    @Test
    public void viewListsInterestingComponentsWithRefs() throws Exception {
        Map<?, ?> view = json("/view?window=" + q("title:endpoint ui"));
        List<?> nodes = (List<?>) view.get("nodes");
        String text = Json.write(nodes);
        assertTrue(text, text.contains("\"name\":\"saveButton\""));
        assertTrue(text, text.contains("\"label\":\"Password:\""));
        assertTrue(text, text.contains("\"redacted\":true"));
        assertTrue("group captions are part of the view: " + text, text.contains("\"title\":\"Customer\""));
        assertTrue(text, text.contains("\"tooltip\":\"Show help\""));
        assertFalse("hidden tabs are not in the view", text.contains("\"name\":\"orders\""));
    }

    @Test
    public void textViewIsCompactPlainTextWithTheScreenData() throws Exception {
        RawHttp r = RawHttp.get("/view?window=" + q("title:endpoint ui") + "&format=text");
        assertEquals(r.toString(), 200, r.status);
        assertFalse("plain text, not JSON", r.body.startsWith("{"));
        assertTrue(r.body, r.body.startsWith("window \"Endpoint UI Test\" JFrame"));
        assertTrue(r.body, r.body.contains("tabs tabs"));
        assertTrue(r.body, r.body.contains("selected=\"Form\""));
        assertTrue(r.body, r.body.contains("\"Form\" | \"Table\" | \"Lists\" | \"Tree\""));
        assertTrue(r.body, r.body.contains("button saveButton text=\"Save\""));
        assertTrue(r.body, r.body.contains("label=\"Password:\"") && r.body.contains("value=\"***\" redacted"));
        assertTrue(r.body, r.body.contains("tooltip=\"Show help\""));
        assertTrue(r.body, r.body.contains("title=\"Customer\""));
        assertFalse("password leaked", r.body.contains("secret"));
        assertFalse("hidden tabs are not in the view", r.body.contains("orders"));
        assertTrue("compact: " + r.body.length(), r.body.length() < 1400);
        RawHttp bad = RawHttp.get("/view?format=yaml");
        assertEquals(400, bad.status);
        assertTrue(bad.body, bad.hasCode("INVALID_VALUE"));
        assertTrue("json stays the default", RawHttp.get("/view?window=" + q("title:endpoint ui")).body.startsWith("{"));
    }

    @Test
    public void nodeByRefRoundTrips() throws Exception {
        Map<?, ?> save = json("/node?selector=saveButton");
        assertEquals(true, save.get("visible"));
        assertTrue(save.get("bounds") instanceof Map);
        assertEquals("Endpoint UI Test", save.get("windowTitle"));
        String ref = String.valueOf(save.get("ref"));
        assertTrue(ref, ref.startsWith("JFrame[0]/JRootPane[0]/"));
        Map<?, ?> again = json("/node?selector=" + q("ref=" + ref));
        assertEquals("saveButton", again.get("name"));
        Map<?, ?> scoped = json("/node?selector=" + q("ref=" + ref) + "&within=form");
        assertEquals("saveButton", scoped.get("name"));
        assertEquals(404, RawHttp.get("/node?selector=" + q("ref=" + ref) + "&within=tree").status);
    }

    @Test
    public void matchesCountAndPreferShowingComponents() throws Exception {
        Map<?, ?> m = json("/matches?selector=" + q("text=Save"));
        assertEquals(2L, m.get("count"));
        Map<?, ?> first = (Map<?, ?>) ((List<?>) m.get("matches")).get(0);
        assertEquals("the showing button comes before the closed menu's item", "JButton", first.get("type"));
        assertEquals(1, ((List<?>) json("/matches?selector=JButton&limit=1").get("matches")).size());
    }

    @Test
    public void treeOfAWindowAndOfASelector() throws Exception {
        Map<?, ?> window = json("/tree?maxDepth=3");
        assertEquals("JFrame", window.get("type"));
        Map<?, ?> form = json("/tree?selector=form&full=true");
        assertEquals("form", form.get("name"));
        assertEquals(11, ((List<?>) form.get("children")).size());
    }

    @Test
    public void errorsCarryTheirCodes() throws Exception {
        assertTrue(RawHttp.get("/node?selector=missing").hasCode("NODE_NOT_FOUND"));
        assertTrue(RawHttp.get("/node?selector=" + q("#css")).hasCode("INVALID_SELECTOR"));
        assertTrue(RawHttp.get("/view?window=7").hasCode("WINDOW_NOT_FOUND"));
        assertTrue(RawHttp.get("/view?window=" + q("title:nope")).hasCode("WINDOW_NOT_FOUND"));
        assertTrue(RawHttp.get("/view?window=x").hasCode("BAD_REQUEST"));
        assertTrue(RawHttp.get("/view?format=html").hasCode("INVALID_VALUE"));
        assertTrue(RawHttp.get("/tree?maxDepth=x").hasCode("INVALID_NUMBER"));
        assertTrue(RawHttp.get("/screenshot?x=NaN").hasCode("INVALID_NUMBER"));
        assertTrue(RawHttp.get("/screenshot?mode=camera").hasCode("INVALID_VALUE"));
    }

    @Test
    public void screenshotsOfWindowComponentAndScreen() throws Exception {
        for (String query : new String[]{"", "?selector=saveButton", "?selector=saveButton&mode=robot",
                "?x=10&y=10&width=50&height=40"}) {
            RawHttp r = RawHttp.get("/screenshot" + query);
            assertEquals(query + ": " + r.status, 200, r.status);
            assertTrue(query, r.body.startsWith("�PNG"));
        }
    }
}
