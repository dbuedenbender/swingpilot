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
import io.github.dbuedenbender.swingpilot.springtest.SpringApp;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** The write operation and direct endpoint of screen opening, including validation and read-only mode. */
public class OpenScreenEndpointTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private String savedCommand;

    @Before
    public void clearFixture() {
        SpringApp.clear();
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        savedCommand = System.getProperty("sun.java.command");
    }

    @After
    public void restore() {
        SwingPilotServer.stop();
        SpringApp.clear();
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        if (savedCommand == null) {
            System.clearProperty("sun.java.command");
        } else {
            System.setProperty("sun.java.command", savedCommand);
        }
    }

    private static final String CLIENT = "X-SwingPilot-Client: test";

    @Test
    public void operationAndEndpointReportParameterAndClassErrorsClearly() throws Exception {
        SwingPilotServer.start(0, "none");
        assertTrue(RawHttp.post("/exec", "op=openScreen", CLIENT).hasCode("BAD_REQUEST"));
        assertTrue(RawHttp.post("/screen/open", "", CLIENT).hasCode("BAD_REQUEST"));
        assertTrue(RawHttp.post("/exec", "op=openScreen&bean=a&className=b", CLIENT).hasCode("BAD_REQUEST"));
        assertTrue(RawHttp.post("/screen/open", "className=no.such.Screen", CLIENT).hasCode("NODE_NOT_FOUND"));
        RawHttp notScreen = RawHttp.post("/screen/open",
                "className=" + SpringApp.CustomerService.class.getName(), CLIENT);
        assertTrue(notScreen.toString(), notScreen.hasCode("UNSUPPORTED_NODE"));
        assertTrue(notScreen.body, notScreen.body.contains("not a window"));
        RawHttp params = RawHttp.post("/exec", "op=openScreen&class="
                + SpringApp.ParamPanel.class.getName(), CLIENT);
        assertTrue(params.toString(), params.hasCode("UNSUPPORTED_NODE"));
        assertTrue(params.body, params.body.contains("no constructor without parameters"));
        assertTrue(params.body, params.body.contains("java.lang.String"));

        Map<?, ?> operations = (Map<?, ?>) Json.parse(RawHttp.get("/operations").body);
        List<?> write = (List<?>) operations.get("write");
        List<?> read = (List<?>) operations.get("read");
        assertTrue(write.contains("openScreen"));
        assertFalse(read.contains("openScreen"));
        assertTrue(RawHttp.get("/exec?op=openScreen").hasCode("METHOD_NOT_ALLOWED"));
        assertTrue(RawHttp.get("/screen/open").hasCode("METHOD_NOT_ALLOWED"));
    }

    @Test
    public void readOnlyModeRejectsOpeningAScreen() throws Exception {
        SwingPilotServer.start(0, "none", Collections.singletonMap("readonly", "true"));
        RawHttp exec = RawHttp.post("/exec", "op=openScreen&className="
                + SpringApp.ScreenPanel.class.getName(), CLIENT);
        assertEquals(403, exec.status);
        assertTrue(exec.hasCode("READ_ONLY"));
        RawHttp direct = RawHttp.post("/screen/open", "className=" + SpringApp.ScreenPanel.class.getName(),
                CLIENT);
        assertEquals(403, direct.status);
        assertTrue(direct.hasCode("READ_ONLY"));
        assertEquals(0, SpringApp.ScreenPanel.created);
    }

    @Test
    public void deniedScreensReturnNodeDeniedWithoutRunningCodeAndAreAudited() throws Exception {
        Path auditFile = temp.newFile("screen-audit.jsonl").toPath();
        String deniedClass = SpringApp.class.getName() + "$DeniedScreen";
        Map<String, String> args = new HashMap<String, String>();
        args.put("deny", "class=" + deniedClass + ",bean=secretFrame");
        args.put("auditFile", auditFile.toString());
        SwingPilotServer.start(0, "none", args);
        try {
            RawHttp exec = RawHttp.post("/exec", "op=openScreen&className=" + deniedClass, CLIENT);
            assertEquals(403, exec.status);
            assertTrue(exec.hasCode("NODE_DENIED"));
            assertTrue(exec.body, exec.body.contains("class=" + deniedClass));
            RawHttp direct = RawHttp.post("/screen/open", "className=" + deniedClass, CLIENT);
            assertEquals(403, direct.status);
            assertTrue(direct.hasCode("NODE_DENIED"));
            RawHttp bean = RawHttp.post("/screen/open", "bean=secretFrame", CLIENT);
            assertEquals(403, bean.status);
            assertTrue(bean.hasCode("NODE_DENIED"));
            assertTrue(bean.body, bean.body.contains("bean=secretFrame"));
            assertFalse("a denied screen must not run its static initialiser", SpringApp.deniedScreenInitialized);
            assertEquals(0, SpringApp.deniedScreenCreated);
        } finally {
            SwingPilotServer.stop();
        }
        List<String> lines = Files.readAllLines(auditFile, StandardCharsets.UTF_8);
        boolean rejectedClass = false;
        boolean rejectedBean = false;
        for (String line : lines) {
            Map<?, ?> entry = (Map<?, ?>) Json.parse(line);
            if ("screen".equals(entry.get("event"))) {
                assertEquals("rejected", entry.get("outcome"));
                assertEquals("NODE_DENIED", entry.get("code"));
                if (deniedClass.equals(entry.get("className"))) {
                    rejectedClass = true;
                }
                if ("secretFrame".equals(entry.get("bean"))) {
                    rejectedBean = true;
                }
            }
        }
        assertTrue(lines.toString(), rejectedClass);
        assertTrue(lines.toString(), rejectedBean);
    }
}
