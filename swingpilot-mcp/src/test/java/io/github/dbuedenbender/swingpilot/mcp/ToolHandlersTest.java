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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Argument validation and batch handling of the MCP tool wrappers, without a running app. */
class ToolHandlersTest {

    @Test
    void retryRejectsMissingNestedAndUnknownTools() {
        rpcError(() -> ToolHandlers.retryTool(Map.of()));
        rpcError(() -> ToolHandlers.retryTool(Map.of("tool", " ")));
        rpcError(() -> ToolHandlers.retryTool(Map.of("tool", "swing_retry")));
        rpcError(() -> ToolHandlers.retryTool(Map.of("tool", "swing_unknown")));
    }

    @Test
    void retryRefusesUiChangingToolsWithoutForce() throws Exception {
        Map<String, Object> result = ToolHandlers.retryTool(Map.of("tool", "swing_click", "args", Map.of()));
        assertTrue(Boolean.TRUE.equals(result.get("isError")));
        assertTrue(Results.textOf(result).contains("force=true"), Results.textOf(result));
    }

    @Test
    void retryStopsAfterTheAttemptLimit() throws Exception {
        Map<String, Object> result = ToolHandlers.retryTool(Map.of("tool", "swing_health",
                "args", Map.of("port", 1), "attempts", 2, "delayMs", 0));
        assertEquals(true, result.get("isError"));
    }

    @Test
    void execTableSelectionAndMenuValidateTheirArguments() {
        rpcError(() -> ToolHandlers.execGeneric(Map.of(), "http://127.0.0.1:1"));
        rpcError(() -> ToolHandlers.execGeneric(Map.of("op", " "), "http://127.0.0.1:1"));
        rpcError(() -> ToolHandlers.table(Map.of(), "http://127.0.0.1:1"));
        rpcError(() -> ToolHandlers.table(Map.of("action", "nope"), "http://127.0.0.1:1"));
        rpcError(() -> ToolHandlers.selection(Map.of(), "http://127.0.0.1:1"));
        rpcError(() -> ToolHandlers.selection(Map.of("action", "nope"), "http://127.0.0.1:1"));
        rpcError(() -> ToolHandlers.clickMenu(Map.of(), "http://127.0.0.1:1"));
        rpcError(() -> ToolHandlers.clickMenu(Map.of("menu", " "), "http://127.0.0.1:1"));
    }

    @Test
    void windowWaitsRequireATitle() {
        rpcError(() -> ToolHandlers.waitForWindow(Map.of(), "http://127.0.0.1:1"));
        rpcError(() -> ToolHandlers.waitForWindow(Map.of("title", " "), "http://127.0.0.1:1"));
    }

    @Test
    void screenshotDiffRequiresABaseline() {
        rpcError(() -> ToolHandlers.screenshotDiff(Map.of(), "http://127.0.0.1:1"));
    }

    @Test
    void screenshotDiffRejectsABaselineOutsideTheWorkingDirectoryWhenDangerousIsOff(@TempDir Path outside) {
        ToolCatalog.configure(ToolCatalog.Profile.ALL, false);
        assertThrows(ToolError.class, () -> ToolHandlers.screenshotDiff(
                Map.of("baseline", outside.resolve("base.png").toString()), "http://127.0.0.1:1"));
    }

    @Test
    void batchRejectsNonArraysAndReportsEachFailure() throws Exception {
        rpcError(() -> ToolHandlers.batch(Map.of("calls", "not-a-list")));

        Map<String, Object> empty = ToolHandlers.batch(Map.of("calls", List.of()));
        assertFalse(Boolean.TRUE.equals(empty.get("isError")));
        assertTrue(Results.textOf(empty).contains("failed=0"), Results.textOf(empty));

        Map<String, Object> nested = ToolHandlers.batch(Map.of("calls", List.of(Map.of("tool", "swing_batch"))));
        assertEquals(true, nested.get("isError"));
        assertTrue(Results.textOf(nested).contains("nested swing_batch is not supported"), Results.textOf(nested));

        Map<String, Object> unknown = ToolHandlers.batch(Map.of("calls",
                List.of(Map.of("tool", "swing_unknown", "args", Map.of()), Map.of("tool", "swing_also_unknown")),
                "port", 1));
        assertEquals(true, unknown.get("isError"));
        assertTrue(Results.textOf(unknown).contains("failed=2"), Results.textOf(unknown));
        assertTrue(Results.textOf(unknown).contains("Unknown tool"), Results.textOf(unknown));
    }

    @Test
    void batchReturnsOnlyTheLastActionView() throws Exception {
        try (StubEndpoint stub = new StubEndpoint()) {
            stub.action(200, "{\"status\":\"done\",\"view\":{\"new\":[\"first row\"],\"removed\":[],\"changed\":[]}}");
            stub.action(200, "{\"status\":\"done\",\"view\":{\"new\":[\"last row\"],\"removed\":[],\"changed\":[]}}");
            Map<String, Object> result = ToolHandlers.batch(Map.of("port", stub.port(), "calls", List.of(
                    Map.of("tool", "swing_set_text", "args", Map.of("selector", "a", "text", "x")),
                    Map.of("tool", "swing_set_text", "args", Map.of("selector", "b", "text", "y")))));
            assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            String text = Results.textOf(result);
            assertTrue(text.contains("Screen changes"), text);
            assertTrue(text.contains("last row"), text);
            assertFalse(text.contains("first row"), text);
        }
    }

    @Test
    void waitForTurnsAnUnreachableAppIntoAToolError() throws Exception {
        Map<String, Object> result = ToolHandlers.waitFor(
                Map.of("selector", "#x", "timeoutMs", 0, "port", 1), "http://127.0.0.1:1");
        assertEquals(true, result.get("isError"));
        assertTrue(Results.textOf(result).contains("Timeout after 0 ms"), Results.textOf(result));
    }

    @Test
    void waitTimeoutsAreCappedSoOneCallCannotBlockTheServer() {
        assertEquals(5000L, ToolHandlers.timeoutMs(Map.of()));
        assertEquals(0L, ToolHandlers.timeoutMs(Map.of("timeoutMs", -5)));
        assertEquals(ToolHandlers.MAX_TIMEOUT_MS, ToolHandlers.timeoutMs(Map.of("timeoutMs", Long.MAX_VALUE)));
    }

    @Test
    void dragFileListIsSentAsAJsonArray() throws Exception {
        try (StubEndpoint stub = new StubEndpoint()) {
            ToolHandlers.exec("drag", Map.of("files", List.of("a.txt", "b c.txt"), "target", "drop"), stub.base());
            assertEquals(1, stub.posts.size());
            assertTrue(stub.posts.get(0).contains("files=[\"a.txt\",\"b c.txt\"]"), stub.posts.get(0));
            ToolHandlers.execGeneric(Map.of("op", "drag", "args",
                    Map.of("files", List.of("x.txt"), "target", "drop")), stub.base());
            assertEquals(2, stub.posts.size());
            assertTrue(stub.posts.get(1).contains("files=[\"x.txt\"]"), stub.posts.get(1));
        }
    }

    @Test
    void getViewPassesFormatAndReturnsPlainText() throws Exception {
        try (StubEndpoint stub = new StubEndpoint()) {
            String text = "window \"Demo\" JFrame uid=c1\n  button saveButton text=\"Save\" uid=c2\n";
            stub.node(200, text);
            stub.node(200, "{\"count\":0}");
            Map<String, Object> result = ToolCatalog.invoke("swing_get_view",
                    Map.of("window", "0", "format", "text"), stub.base());
            assertFalse(Boolean.TRUE.equals(result.get("isError")), Results.textOf(result));
            assertEquals(text, Results.textOf(result));
            assertEquals(List.of("/view?window=0&format=text"), stub.gets);

            Map<String, Object> json = ToolCatalog.invoke("swing_get_view", Map.of("window", "0"), stub.base());
            assertEquals("{\"count\":0}", Results.textOf(json));
            assertEquals("/view?window=0", stub.gets.get(1));
        }
    }

    @Test
    void springBeansToolSendsFilterLimitAndIncludeSpring() throws Exception {
        try (StubEndpoint stub = new StubEndpoint()) {
            stub.node(200, "{\"found\":true,\"beans\":[]}");
            Map<String, Object> result = ToolCatalog.invoke("swing_spring_beans",
                    Map.of("filter", "customer", "limit", 5, "includeSpring", true, "ignored", "x"), stub.base());
            assertEquals("{\"found\":true,\"beans\":[]}", Results.textOf(result));
            assertEquals(List.of("/spring/beans?filter=customer&limit=5&includeSpring=true"), stub.gets);
        }
    }

    @Test
    void openScreenToolPostsBeanOrClassNameToTheOperation() throws Exception {
        try (StubEndpoint stub = new StubEndpoint()) {
            stub.action(200, "{\"status\":\"done\",\"uid\":\"c9\",\"window\":{\"uid\":\"c9\"}}");
            Map<String, Object> result = ToolCatalog.invoke("swing_open_screen",
                    Map.of("bean", "customerFrame"), stub.base());
            assertEquals("{\"status\":\"done\",\"uid\":\"c9\",\"window\":{\"uid\":\"c9\"}}",
                    Results.textOf(result));
            assertEquals(1, stub.posts.size());
            assertTrue(stub.posts.get(0).contains("op=openScreen"), stub.posts.get(0));
            assertTrue(stub.posts.get(0).contains("bean=customerFrame"), stub.posts.get(0));

            Map<String, Object> byClass = ToolCatalog.invoke("swing_open_screen",
                    Map.of("className", "example.ScreenPanel"), stub.base());
            assertFalse(Boolean.TRUE.equals(byClass.get("isError")));
            assertTrue(stub.posts.get(1).contains("className=example.ScreenPanel"), stub.posts.get(1));
        }
    }

    @Test
    void hotReloadToolPostsClassesAsACommaSeparatedList() throws Exception {
        try (StubEndpoint stub = new StubEndpoint()) {
            stub.action(200, "{\"outcome\":\"applied\",\"changed\":[\"a.B\"],\"changedMethods\":[]}");
            Map<String, Object> array = ToolCatalog.invoke("swing_hot_reload",
                    Map.of("classes", List.of("a.B", "c.D")), stub.base());
            assertFalse(Boolean.TRUE.equals(array.get("isError")), Results.textOf(array));
            assertEquals(1, stub.posts.size());
            assertTrue(stub.posts.get(0).contains("op=hotReload"), stub.posts.get(0));
            assertTrue(stub.posts.get(0).contains("classes=a.B,c.D"), stub.posts.get(0));

            ToolCatalog.invoke("swing_hot_reload", Map.of("classes", "a.B"), stub.base());
            assertTrue(stub.posts.get(1).contains("classes=a.B"), stub.posts.get(1));
        }
    }

    @Test
    void selectorAndPickHelpersKeepOnlyPresentArguments() {
        Map<String, Object> source = Map.of("selector", "#x", "within", "#p", "nth", 2, "extra", "v");
        Map<String, Object> selected = ToolHandlers.withSelector(source, "extra", "missing");
        assertEquals("#x", selected.get("selector"));
        assertEquals("#p", selected.get("within"));
        assertEquals(2, selected.get("nth"));
        assertEquals("v", selected.get("extra"));
        assertFalse(selected.containsKey("missing"));

        Map<String, Object> picked = ToolHandlers.pick(source, "selector", "missing");
        assertEquals(Map.of("selector", "#x"), picked);
    }

    private static void rpcError(Executable executable) {
        assertThrows(RpcError.class, executable);
    }
}
