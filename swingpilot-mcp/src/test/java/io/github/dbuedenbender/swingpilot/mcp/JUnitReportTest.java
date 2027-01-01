/*
 * Copyright 2026 SwingPilot contributors
 * Derived from FxPilot 1.1.1 (https://github.com/dbuedenbender/fxpilot), Copyright 2026 FxPilot contributors.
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
package io.github.dbuedenbender.swingpilot.mcp;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The JUnit report of a replay, read back with an XML parser as a CI server would. */
class JUnitReportTest {

    @TempDir
    Path work;

    private StubEndpoint app;

    @BeforeEach
    void start() throws Exception {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, true);
        app = new StubEndpoint();
    }

    @AfterEach
    void stop() {
        app.close();
        ToolCatalog.configure(ToolCatalog.Profile.STANDARD, true);
    }

    private Element report(boolean stopOnError, String... steps) throws Exception {
        Path plan = work.resolve("plan.json");
        Files.writeString(plan, "{\"steps\":[" + String.join(",", steps) + "]}", StandardCharsets.UTF_8);
        Path report = work.resolve("report.xml");
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("file", plan.toString());
        a.put("port", app.port());
        a.put("delayMs", 0);
        a.put("stopOnError", stopOnError);
        a.put("junitReport", report.toString());
        Replayer.replay(a);
        Element suite = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(report.toFile()).getDocumentElement();
        assertEquals("testsuite", suite.getTagName());
        assertEquals(suite.getAttribute("tests"), String.valueOf(count(suite, "testcase")), "tests");
        assertEquals(suite.getAttribute("failures"), String.valueOf(count(suite, "failure")), "failures");
        assertEquals(suite.getAttribute("skipped"), String.valueOf(count(suite, "skipped")), "skipped");
        assertEquals("0", suite.getAttribute("errors"));
        return suite;
    }

    private static int count(Element suite, String tag) {
        return suite.getElementsByTagName(tag).getLength();
    }

    private static String click(String selector) {
        return "{\"tool\":\"swing_click\",\"args\":{\"selector\":\"" + selector + "\"}}";
    }

    @Test
    void stepsAfterTheAbortAreListedAsSkipped() throws Exception {
        app.action(200, StubEndpoint.DONE).action(500, StubEndpoint.error("ACTION_FAILED", "boom"));
        Element suite = report(true, click("a"), click("b"), click("c"), click("d"));
        assertEquals("4", suite.getAttribute("tests"));
        assertEquals("1", suite.getAttribute("failures"));
        assertEquals("2", suite.getAttribute("skipped"));
        NodeList cases = suite.getElementsByTagName("testcase");
        assertEquals("step 4 swing_click", ((Element) cases.item(3)).getAttribute("name"));
        String reason = ((Element) suite.getElementsByTagName("skipped").item(1)).getAttribute("message");
        assertTrue(reason.contains("step 2 failed"), reason);
        assertEquals(2, app.posts.size());
    }

    @Test
    void everyStepRunsWithContinueOnError() throws Exception {
        app.action(500, StubEndpoint.error("ACTION_FAILED", "boom")).action(200, StubEndpoint.DONE);
        Element suite = report(false, click("a"), click("b"));
        assertEquals("1", suite.getAttribute("failures"));
        assertEquals("0", suite.getAttribute("skipped"));
    }

    @Test
    void timesAreInSeconds() throws Exception {
        Element suite = report(true, click("a"), click("b"));
        assertTrue(suite.getAttribute("time").matches("\\d+\\.\\d{3}"), "suite time '" + suite.getAttribute("time") + "'");
        NodeList cases = suite.getElementsByTagName("testcase");
        for (int i = 0; i < cases.getLength(); i++) {
            String time = ((Element) cases.item(i)).getAttribute("time");
            assertTrue(time.matches("\\d+\\.\\d{3}"), "time '" + time + "'");
        }
    }

    @Test
    void charactersThatXmlForbidsAreReplacedAndLineBreaksSurvive() throws Exception {
        app.action(500, StubEndpoint.error("ACTION_FAILED",
                "a\\u0000b\\u001bc\\ud800d\\uffffe <&> \\\"q\\\" \\n\\t \\ud83d\\ude00"));
        Element suite = report(true, click("a"));
        String message = ((Element) suite.getElementsByTagName("failure").item(0)).getAttribute("message");
        assertEquals("ACTION_FAILED: a\uFFFDb\uFFFDc\uFFFDd\uFFFDe <&> \"q\" \n\t \uD83D\uDE00", message);
    }

    @Test
    void aDragIsItsOwnTestCase() throws Exception {
        Element suite = report(true,
                "{\"tool\":\"swing_drag\",\"args\":{\"source\":\"dropSource\",\"sourceValue\":\"Alpha\","
                        + "\"target\":\"dropTableTarget\",\"targetRow\":\"Key=B\",\"action\":\"copy\",\"mode\":\"user\"}}");
        assertEquals("1", suite.getAttribute("tests"));
        assertEquals("0", suite.getAttribute("failures"));
        NodeList cases = suite.getElementsByTagName("testcase");
        assertEquals("step 1 swing_drag", ((Element) cases.item(0)).getAttribute("name"));
        assertEquals("swingpilot", ((Element) cases.item(0)).getAttribute("classname"));
    }

    @Test
    void anEmptyPlanGivesAnEmptySuite() throws Exception {
        assertEquals("0", report(true).getAttribute("tests"));
    }
}
