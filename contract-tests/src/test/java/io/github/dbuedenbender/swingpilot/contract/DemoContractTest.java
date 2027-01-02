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
package io.github.dbuedenbender.swingpilot.contract;

import io.github.dbuedenbender.swingpilot.internal.Json;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.github.dbuedenbender.swingpilot.contract.Target.assertError;
import static io.github.dbuedenbender.swingpilot.contract.Target.q;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reads, selectors, error codes, actions and the deny list against examples/swing-demo. The runner starts the
 * demo with {@code -Dswingpilot.deny=text=Exit,postButton}, so the menu entry that closes it is locked. Each test
 * sets the state it checks, so the order does not matter.
 */
class DemoContractTest {

    private static Target t;

    @BeforeAll
    static void target() throws Exception {
        t = Target.main();
    }

    // ---------------------------------------------------------------- reads

    @Test
    void nestedTreeAndTableAreReadable() throws Exception {
        Map<?, ?> tree = (Map<?, ?>) t.read("/node?selector=nestedTree");
        assertTrue(((Number) tree.get("rowCount")).intValue() >= 3, tree.toString());
        Map<?, ?> table = (Map<?, ?>) t.read("/node?selector=nestedTable");
        assertEquals(2, ((Number) table.get("rowCount")).intValue());
    }

    @Test
    void healthAndWindowsDescribeTheDemo() throws Exception {
        Map<?, ?> health = (Map<?, ?>) t.read("/health");
        assertEquals("ok", health.get("status"));
        assertTrue(((List<?>) health.get("titles")).contains("SwingPilot Demo"), health.toString());
        Map<?, ?> window = (Map<?, ?>) ((List<?>) t.read("/windows")).get(0);
        assertEquals("JFrame", window.get("type"));
    }

    @Test
    void springContextDiscoveryAnswersClearlyWithoutSpring() throws Exception {
        for (String path : new String[]{"/exec?op=springContext", "/spring"}) {
            Map<?, ?> spring = (Map<?, ?>) t.read(path);
            assertEquals(false, spring.get("found"), path + ": " + spring);
            assertEquals(false, spring.get("springPresent"), path + ": " + spring);
            assertEquals(0L, ((Number) spring.get("count")).longValue());
            assertTrue(String.valueOf(spring.get("message")).contains("No Spring"), spring.toString());
            assertFalse(spring.containsKey("error"), path + ": " + spring);
        }
    }

    @Test
    void springBeansWithoutSpringAnswersClearly() throws Exception {
        for (String path : new String[]{"/exec?op=springBeans", "/spring/beans"}) {
            Map<?, ?> body = (Map<?, ?>) t.read(path);
            assertEquals(false, body.get("found"), path + ": " + body);
            assertEquals(false, body.get("springPresent"), path + ": " + body);
            assertEquals(false, body.get("readable"), path + ": " + body);
            assertEquals(0L, ((Number) body.get("total")).longValue());
            assertTrue(String.valueOf(body.get("message")).contains("No Spring"), body.toString());
            assertFalse(body.containsKey("error"), path + ": " + body);
            assertTrue(((List<?>) body.get("windows")).isEmpty());
            assertTrue(((List<?>) body.get("panels")).isEmpty());
            assertTrue(((List<?>) body.get("beans")).isEmpty());
        }
    }

    @Test
    void openScreenWithoutSpringRejectsUnsuitableClassesWithoutOpeningAWindow() throws Exception {
        int before = ((List<?>) t.read("/windows")).size();
        HttpResponse<String> notScreen = t.post("/exec",
                "op=openScreen&className=" + q("java.lang.String"));
        assertError(notScreen, 400, "UNSUPPORTED_NODE");
        assertTrue(notScreen.body().contains("not a window"), notScreen.body());
        assertEquals(before, ((List<?>) t.read("/windows")).size());

        HttpResponse<String> missingBean = t.post("/screen/open", "bean=missingScreen");
        assertError(missingBean, 404, "NODE_NOT_FOUND");
        assertTrue(missingBean.body().contains("className"), missingBean.body());
        assertEquals(before, ((List<?>) t.read("/windows")).size());
    }

    @Test
    void viewTreeAndNodeAgreeOnRefs() throws Exception {
        String view = Json.write(t.read("/view?window=" + q("title:SwingPilot Demo")));
        assertTrue(view.contains("\"name\":\"saveButton\""), view);
        Map<?, ?> save = (Map<?, ?>) t.read("/node?selector=saveButton");
        String ref = String.valueOf(save.get("ref"));
        assertEquals("saveButton", ((Map<?, ?>) t.read("/node?selector=" + q("ref=" + ref))).get("name"));
        Map<?, ?> tree = (Map<?, ?>) t.read("/tree?selector=customerPanel");
        assertEquals("customerPanel", tree.get("name"));
        assertEquals(200, t.get("/screenshot?selector=saveButton").statusCode());
    }

    @Test
    void compactTextViewFitsTheDemoWithinTheSwing2McpBudget() throws Exception {
        t.ok("/select", "selector=tabs&index=0");
        HttpResponse<String> form = t.get("/view?window=" + q("title:SwingPilot Demo") + "&format=text");
        assertEquals(200, form.statusCode(), form.body());
        assertTrue(form.body().startsWith("window \"SwingPilot Demo\" JFrame"), form.body());
        assertTrue(form.body().contains("selected=\"Customer\""), form.body());
        for (String tab : new String[]{"Orders", "Nested", "Posting", "Focus", "Security", "Drag",
                "Drop targets", "File drop"}) {
            assertTrue(form.body().contains("\"" + tab + "\""), "tab " + tab + " in " + form.body());
        }
        assertTrue(form.body().contains("\"Switzerland\""), "combo entries in " + form.body());
        assertTrue(form.body().contains("\"Exit\""), "menu items in " + form.body());
        assertTrue(form.body().getBytes(StandardCharsets.UTF_8).length <= 1414,
                "demo form needed " + form.body().length() + " bytes, budget 1414");
        try {
            t.ok("/select", "selector=tabs&value=Orders");
            HttpResponse<String> table = t.get("/view?window=" + q("title:SwingPilot Demo") + "&format=text");
            assertEquals(200, table.statusCode(), table.body());
            assertTrue(table.body().contains("table ordersTable"), table.body());
            assertTrue(table.body().contains("cols [4]: Order | Item | Quantity | Status"), table.body());
            assertTrue(table.body().contains("1002 | Bearing | 10 | Shipped"), table.body());
            assertTrue(table.body().getBytes(StandardCharsets.UTF_8).length <= 1414,
                    "demo table needed " + table.body().length() + " bytes, budget 1414");
        } finally {
            t.ok("/select", "selector=tabs&index=0");
        }
    }

    @Test
    void passwordFieldsNeverShowTheirContent() throws Exception {
        t.ok("/select", "selector=tabs&index=0");
        t.ok("/setText", "selector=" + q("label=Password") + "&text=" + q("s3cret!"));
        Map<?, ?> node = (Map<?, ?>) t.read("/node?selector=" + q("label=Password"));
        assertEquals("***", node.get("text"));
        assertEquals(true, node.get("redacted"));
        for (String path : new String[]{"/view", "/tree", "/tree?full=true", "/matches?selector=JPasswordField"}) {
            assertFalse(t.get(path).body().contains("s3cret!"), path);
        }
        assertEquals(0L, ((Map<?, ?>) t.read("/matches?selector=" + q("text=s3cret!"))).get("count"));
    }

    // ---------------------------------------------------------------- selectors and ambiguity

    @Test
    void ambiguousSelectorsAreResolvedWithNthAndWithin() throws Exception {
        t.ok("/select", "selector=tabs&index=0");
        Map<?, ?> matches = (Map<?, ?>) t.read("/matches?selector=" + q("text=Save"));
        assertEquals(2L, matches.get("count"), "the Save button and the Save menu item");
        assertEquals("JButton", ((Map<?, ?>) t.read("/node?selector=" + q("text=Save"))).get("type"));
        assertEquals("JMenuItem", ((Map<?, ?>) t.read("/node?selector=" + q("text=Save") + "&nth=1")).get("type"));
        assertEquals("JButton", ((Map<?, ?>) t.read("/node?selector=" + q("text=Save") + "&within=customerPanel")).get("type"));
        Map<?, ?> click = t.ok("/click", "selector=" + q("text=Save"));
        assertEquals(2L, click.get("matches"));
        assertTrue(String.valueOf(click.get("warning")).contains("used the first one"));
        assertError(t.get("/node?selector=" + q("text=Save") + "&nth=5"), 404, "NODE_NOT_FOUND");
    }

    @Test
    void labelsFindUnnamedComponents() throws Exception {
        assertEquals("JPasswordField", ((Map<?, ?>) t.read("/node?selector=" + q("label=Password"))).get("type"));
        assertEquals("nameField", ((Map<?, ?>) t.read("/node?selector=" + q("label=Name"))).get("name"));
    }

    // ---------------------------------------------------------------- error codes

    @Test
    void errorsCarryStableCodes() throws Exception {
        t.ok("/select", "selector=tabs&index=0");
        assertError(t.get("/node?selector=missing"), 404, "NODE_NOT_FOUND");
        assertError(t.get("/node?selector=" + q("#css")), 400, "INVALID_SELECTOR");
        assertError(t.get("/node"), 400, "INVALID_SELECTOR");
        assertError(t.get("/view?window=9"), 404, "WINDOW_NOT_FOUND");
        assertError(t.get("/tree?maxDepth=deep"), 400, "INVALID_NUMBER");
        assertError(t.get("/exec?op=teleport"), 400, "INVALID_OPERATION");
        assertError(t.post("/setText", "selector=nameField"), 400, "BAD_REQUEST");
        assertError(t.post("/select", "selector=countryCombo&value=Mars"), 404, "ITEM_NOT_FOUND");
        assertError(t.post("/select", "selector=saveButton&value=x"), 400, "UNSUPPORTED_NODE");
        assertError(t.post("/menu", "path=" + q("Edit > Undo")), 404, "MENU_NOT_FOUND");
        assertError(t.post("/key", "key=HYPERSPACE"), 400, "INVALID_KEY");
        assertError(t.post("/check", "selector=saveButton&checked=true"), 400, "UNSUPPORTED_NODE");
    }

    @Test
    void hiddenTargetsAreNotDrivenUntilTheTabIsSelected() throws Exception {
        t.ok("/select", "selector=tabs&value=Orders");
        try {
            HttpResponse<String> hidden = t.post("/click", "selector=saveButton&waitMs=150");
            assertError(hidden, 409, "NODE_HIDDEN");
            assertTrue(hidden.body().contains("\"executed\":false"), hidden.body());
            t.ok("/select", "selector=tabs&index=0");
            t.ok("/click", "selector=saveButton");
        } finally {
            t.ok("/select", "selector=tabs&index=0");
        }
    }

    // ---------------------------------------------------------------- actions

    @Test
    void fillTheFormAndSave() throws Exception {
        t.ok("/select", "selector=tabs&index=0");
        t.ok("/setText", "selector=nameField&text=Ada");
        t.ok("/select", "selector=countryCombo&value=Switzerland");
        t.ok("/check", "selector=newsletterCheck&checked=false");
        t.ok("/click", "selector=saveButton");
        assertEquals("Saved Ada (Switzerland)", t.status());
        t.ok("/type", "selector=nameField&text=" + q(" Lovelace"));
        t.ok("/check", "selector=newsletterCheck&checked=true");
        t.ok("/key", "selector=saveButton&key=SPACE");
        assertEquals("Saved Ada Lovelace (Switzerland) with newsletter", t.status());
    }

    @Test
    void actionViewReturnsTheChangedScreenInTheSameAnswer() throws Exception {
        t.ok("/select", "selector=tabs&index=0");
        t.ok("/setText", "selector=nameField&text=Ada&view=none");
        Map<?, ?> saved = t.ok("/click", "selector=saveButton&mode=fire&view=changes");
        Map<?, ?> view = (Map<?, ?>) saved.get("view");
        assertTrue(view != null, String.valueOf(saved));
        assertTrue(Json.write(view).contains("Saved Ada"), Json.write(view));
        assertTrue(Json.write(view).contains("label status"), Json.write(view));

        Map<?, ?> none = t.ok("/click", "selector=saveButton&mode=fire&view=none");
        assertFalse(none.containsKey("view"), none.toString());
        Map<?, ?> full = t.ok("/click", "selector=saveButton&mode=fire&view=full");
        assertTrue(String.valueOf(full.get("view")).contains("saveButton"));
        assertTrue(String.valueOf(full.get("view")).contains("Saved Ada"));
    }

    @Test
    void menuAndAccelerator() throws Exception {
        t.ok("/select", "selector=tabs&index=0");
        t.ok("/menu", "path=" + q("File > Save"));
        assertEquals("Saved", t.status());
        t.ok("/setText", "selector=nameField&text=x");
        t.ok("/click", "selector=saveButton");
        t.ok("/exec", "op=hotkey&keys=" + q("CTRL+S"));
        assertEquals("Saved", t.status());
    }

    @Test
    void tabsAndTable() throws Exception {
        t.ok("/select", "selector=tabs&value=Orders");
        t.ok("/exec", "op=tableSelect&selector=ordersTable&row=2");
        Map<?, ?> table = (Map<?, ?>) t.read("/node?selector=ordersTable");
        assertEquals(2L, table.get("selectedIndex"));
        assertEquals(3L, table.get("rowCount"));
        Map<?, ?> cell = (Map<?, ?>) t.read("/exec?op=tableCell&selector=ordersTable&row=0&column=Item");
        assertTrue(String.valueOf(cell.get("text")).length() > 0);
        t.ok("/select", "selector=tabs&index=0");
    }

    @Test
    void aPendingActionCanBeFollowedToItsEnd() throws Exception {
        t.ok("/select", "selector=tabs&value=Nested");
        try {
            Map<?, ?> pending = t.ok("/click", "selector=openDialogButton");
            assertEquals("pending", pending.get("status"));
            String path = "/exec?op=actionStatus&id=" + q(String.valueOf(pending.get("actionId")));
            assertEquals("RUNNING", ((Map<?, ?>) t.read(path)).get("state"));
            Object window = ((Map<?, ?>) ((List<?>) pending.get("dialogs")).get(0)).get("window");
            t.ok("/exec", "op=window&action=accept&window=" + window);
            for (int i = 0; i < 100 && !"Dialog closed".equals(t.status()); i++) {
                Thread.sleep(50);
            }
            assertEquals("Dialog closed", t.status());
            assertEquals("DONE", ((Map<?, ?>) t.read(path)).get("state"));
            assertError(t.get("/exec?op=actionStatus&id=unknown"), 404, "ACTION_NOT_FOUND");
        } finally {
            t.ok("/select", "selector=tabs&index=0");
        }
    }

    // ---------------------------------------------------------------- focus before click

    @Test
    void userClickValidatesTheFocusedFieldAndCommitsFormattedFieldsBeforeTheAction() throws Exception {
        t.ok("/select", "selector=tabs&value=Focus");
        t.ok("/setText", "selector=verifiedField&text=OK");
        t.ok("/click", "selector=verifiedField&mode=user");
        t.ok("/setText", "selector=verifiedField&text=BAD");
        String before = t.status();
        HttpResponse<String> blocked = t.post("/click", "selector=focusSaveButton&mode=user");
        assertError(blocked, 409, "FOCUS_REJECTED");
        assertTrue(blocked.body().contains("verifiedField"), blocked.body());
        assertTrue(blocked.body().contains("\"focusOwner\""), blocked.body());
        assertTrue(blocked.body().contains("BAD"), blocked.body());
        assertEquals(before, t.status(), "the action did not run");

        t.ok("/setText", "selector=verifiedField&text=OK");
        t.ok("/click", "selector=formattedField&mode=user");
        t.ok("/type", "selector=formattedField&text=2.5");
        String uncommitted = String.valueOf(((Map<?, ?>) t.read("/node?selector=formattedField")).get("text"));
        assertEquals("2.5", uncommitted);
        t.ok("/click", "selector=focusSaveButton&mode=user");
        assertEquals("Focus saved OK / 2.50", t.status());
        assertEquals("2.50", ((Map<?, ?>) t.read("/node?selector=formattedField")).get("text"));
    }

    // ---------------------------------------------------------------- TransferHandler drag

    @Test
    void dragTransfersThroughTheApplicationTransferHandlers() throws Exception {
        t.ok("/select", "selector=tabs&value=Drag");
        try {
            t.ok("/click", "selector=dragResetButton");
            t.ok("/select", "selector=dragSource&value=Alpha");
            Map<?, ?> copy = t.ok("/drag",
                    "source=dragSource&target=dragDropTarget&targetX=30&targetY=40&action=copy");
            assertEquals(Boolean.TRUE, copy.get("transfer"));
            assertEquals(Boolean.TRUE, copy.get("accepted"));
            assertEquals(Boolean.FALSE, copy.get("rejected"));
            assertEquals("copy", copy.get("requestedAction"));
            assertEquals("copy", copy.get("action"));
            assertEquals("copy", copy.get("exportDone"));
            assertEquals("dragDropTarget", ((Map<?, ?>) copy.get("target")).get("name"));
            Map<?, ?> point = (Map<?, ?>) copy.get("dropPoint");
            assertEquals(30L, ((Number) point.get("x")).longValue());
            assertEquals(40L, ((Number) point.get("y")).longValue());
            assertTrue(((List<?>) copy.get("events")).contains("dragEnter"));
            assertTrue(((List<?>) copy.get("events")).contains("dragOver"));
            assertTrue(((List<?>) copy.get("events")).contains("drop"));
            assertEquals("Alpha @ 30,40 (COPY)",
                    ((Map<?, ?>) t.read("/node?selector=dragDropResult")).get("text"));
            assertEquals("Export Alpha COPY", t.status());
            Map<?, ?> source = (Map<?, ?>) t.read("/node?selector=dragSource");
            assertEquals(3L, source.get("rowCount"));
            assertTrue(((List<?>) source.get("items")).contains("Alpha"));

            t.ok("/click", "selector=dragResetButton");
            t.ok("/select", "selector=dragSource&value=Alpha");
            Map<?, ?> move = t.ok("/drag",
                    "source=dragSource&target=dragDropTarget&targetX=20&targetY=25&action=move");
            assertEquals(Boolean.TRUE, move.get("accepted"));
            assertEquals("move", move.get("requestedAction"));
            assertEquals("move", move.get("action"));
            assertEquals("move", move.get("exportDone"));
            assertEquals("Alpha @ 20,25 (MOVE)",
                    ((Map<?, ?>) t.read("/node?selector=dragDropResult")).get("text"));
            assertEquals("Export Alpha MOVE", t.status());
            Map<?, ?> moved = (Map<?, ?>) t.read("/node?selector=dragSource");
            assertEquals(2L, moved.get("rowCount"));
            assertFalse(((List<?>) moved.get("items")).contains("Alpha"));
            assertEquals("Beta", ((List<?>) moved.get("items")).get(0));

            t.ok("/click", "selector=dragResetButton");
            t.ok("/select", "selector=dragSource&value=Alpha");
            Map<?, ?> rejected = t.ok("/drag",
                    "source=dragSource&target=dragRejectTarget&targetX=15&targetY=20&action=move");
            assertEquals(Boolean.TRUE, rejected.get("transfer"));
            assertEquals(Boolean.FALSE, rejected.get("accepted"));
            assertEquals(Boolean.TRUE, rejected.get("rejected"));
            assertEquals("none", rejected.get("action"));
            assertEquals("none", rejected.get("exportDone"));
            assertTrue(String.valueOf(rejected.get("reason")).length() > 0);
            assertEquals("Export Alpha NONE", t.status());
            assertEquals("No drops",
                    ((Map<?, ?>) t.read("/node?selector=dragDropResult")).get("text"));
            assertEquals("Reject target ready",
                    ((Map<?, ?>) t.read("/node?selector=dragRejectResult")).get("text"));
            Map<?, ?> unchanged = (Map<?, ?>) t.read("/node?selector=dragSource");
            assertEquals(3L, unchanged.get("rowCount"));
            assertTrue(((List<?>) unchanged.get("items")).contains("Alpha"));
        } finally {
            t.ok("/select", "selector=tabs&index=0");
        }
    }

    // ---------------------------------------------------------------- list, table and tree drop targets

    @Test
    void dropTargetsAcceptOnAndBetweenForListsTablesAndTrees() throws Exception {
        t.ok("/select", "selector=tabs&value=" + q("Drop targets"));
        try {
            t.ok("/click", "selector=dropTargetResetButton");
            Map<?, ?> listCopy = t.ok("/drag",
                    "source=dropTargetSource&sourceValue=Alpha&target=dropListTarget&targetValue=Two&action=copy");
            assertEquals(Boolean.TRUE, listCopy.get("accepted"));
            assertEquals("listItem", ((Map<?, ?>) listCopy.get("targetLocation")).get("kind"));
            assertEquals(List.of("One", "Alpha", "Three"),
                    ((Map<?, ?>) t.read("/node?selector=dropListTarget")).get("items"));

            t.ok("/click", "selector=dropTargetResetButton");
            Map<?, ?> listMove = t.ok("/drag",
                    "source=dropTargetSource&sourceValue=Alpha&target=dropListTarget&targetValue=Two"
                            + "&targetPosition=before&action=move");
            assertEquals("move", listMove.get("action"));
            assertEquals(List.of("One", "Alpha", "Two", "Three"),
                    ((Map<?, ?>) t.read("/node?selector=dropListTarget")).get("items"));
            assertEquals(List.of("Beta", "Gamma"),
                    ((Map<?, ?>) t.read("/node?selector=dropTargetSource")).get("items"));

            t.ok("/click", "selector=dropTargetResetButton");
            Map<?, ?> tableCopy = t.ok("/drag",
                    "source=dropTargetSource&sourceValue=Alpha&target=dropTableTarget"
                            + "&targetRow=Key=B&targetColumn=Value&action=copy");
            assertEquals("tableCell", ((Map<?, ?>) tableCopy.get("targetLocation")).get("kind"));
            Map<?, ?> tableCell = (Map<?, ?>) t.read(
                    "/exec?op=tableCell&selector=dropTableTarget&row=1&column=Value");
            assertEquals("Alpha", tableCell.get("text"));

            t.ok("/click", "selector=dropTargetResetButton");
            Map<?, ?> tableMove = t.ok("/drag",
                    "source=dropTargetSource&sourceValue=Alpha&target=dropTableTarget"
                            + "&targetRow=Key=B&targetPosition=before&action=move");
            assertEquals("move", tableMove.get("action"));
            Map<?, ?> inserted = (Map<?, ?>) t.read(
                    "/exec?op=tableCell&selector=dropTableTarget&row=1&column=Key");
            assertEquals("Alpha", inserted.get("text"));
            assertEquals(3L, ((Number) ((Map<?, ?>) t.read("/node?selector=dropTableTarget"))
                    .get("rowCount")).longValue());

            t.ok("/click", "selector=dropTargetResetButton");
            Map<?, ?> treeCopy = t.ok("/drag",
                    "source=dropTargetSource&sourceValue=Alpha&target=dropTreeTarget&targetNode="
                            + q("Root > Folder") + "&action=copy");
            assertEquals("treeNode", ((Map<?, ?>) treeCopy.get("targetLocation")).get("kind"));
            assertTreeOrder("dropTreeTarget", "B", "Alpha");

            t.ok("/click", "selector=dropTargetResetButton");
            Map<?, ?> treeMove = t.ok("/drag",
                    "source=dropTargetSource&sourceValue=Alpha&target=dropTreeTarget&targetNode="
                            + q("Root > Folder > B") + "&targetPosition=before&action=move");
            assertEquals("move", treeMove.get("action"));
            assertTreeOrder("dropTreeTarget", "Alpha", "B");
            assertEquals(List.of("Beta", "Gamma"),
                    ((Map<?, ?>) t.read("/node?selector=dropTargetSource")).get("items"));
        } finally {
            t.ok("/select", "selector=tabs&index=0");
        }
    }

    private static void assertTreeOrder(String selector, String first, String second) throws Exception {
        Map<?, ?> node = (Map<?, ?>) t.read("/node?selector=" + selector);
        List<?> items = (List<?>) node.get("items");
        int firstIndex = -1;
        int secondIndex = -1;
        for (int i = 0; i < items.size(); i++) {
            String label = String.valueOf(items.get(i)).trim();
            if (label.equals(first)) {
                firstIndex = i;
            }
            if (label.equals(second)) {
                secondIndex = i;
            }
        }
        assertTrue(firstIndex >= 0 && secondIndex >= 0 && firstIndex < secondIndex,
                "tree " + items + " should have " + first + " before " + second);
    }

    // ---------------------------------------------------------------- file drop

    @Test
    void fileDropAcceptsFilesInTheWorkingDirectoryAndRejectsOthers() throws Exception {
        t.ok("/select", "selector=tabs&value=" + q("File drop"));
        List<Path> cleanup = new ArrayList<>();
        try {
            t.ok("/click", "selector=fileDropResetButton");
            Path dir = Files.createTempDirectory(Paths.get("").toAbsolutePath(), "swingpilot-file-drop-");
            cleanup.add(dir);
            Path one = dir.resolve("one.txt");
            Path two = dir.resolve("two.txt");
            Files.write(one, "one".getBytes(StandardCharsets.UTF_8));
            Files.write(two, "two".getBytes(StandardCharsets.UTF_8));
            cleanup.add(one);
            cleanup.add(two);

            String singleForm = "files=" + q(Json.write(List.of(one.toString()))) + "&target=fileDropTarget";
            Map<?, ?> single = t.ok("/drag", singleForm);
            assertEquals(Boolean.TRUE, single.get("transfer"));
            assertEquals(Boolean.TRUE, single.get("accepted"));
            assertEquals("copy", single.get("action"));
            assertEquals(1, ((List<?>) single.get("files")).size());
            assertEquals("1 file(s): one.txt",
                    ((Map<?, ?>) t.read("/node?selector=fileDropResult")).get("text"));

            Map<?, ?> several = t.ok("/drag", "files=" + q(Json.write(List.of(one.toString(), two.toString())))
                    + "&target=fileDropTarget");
            assertEquals(Boolean.TRUE, several.get("accepted"));
            assertEquals(2, ((List<?>) several.get("files")).size());
            assertEquals("2 file(s): one.txt, two.txt",
                    ((Map<?, ?>) t.read("/node?selector=fileDropResult")).get("text"));
            assertEquals("Dropped 2 file(s)", t.status());

            Path missing = dir.resolve("missing.txt");
            HttpResponse<String> notFound = t.post("/drag",
                    "files=" + q(Json.write(List.of(missing.toString()))) + "&target=fileDropTarget");
            assertError(notFound, 404, "FILE_NOT_FOUND");
            assertEquals("2 file(s): one.txt, two.txt",
                    ((Map<?, ?>) t.read("/node?selector=fileDropResult")).get("text"));

            Path outsideDir = Files.createTempDirectory("swingpilot-contract-outside-");
            cleanup.add(outsideDir);
            Path outside = outsideDir.resolve("outside.txt");
            Files.write(outside, "outside".getBytes(StandardCharsets.UTF_8));
            cleanup.add(outside);
            HttpResponse<String> blocked = t.post("/drag",
                    "files=" + q(Json.write(List.of(outside.toString()))) + "&target=fileDropTarget");
            assertError(blocked, 403, "DANGEROUS_DISABLED");

            Path link = dir.resolve("link.txt");
            try {
                Files.createSymbolicLink(link, outside);
                cleanup.add(link);
                HttpResponse<String> viaLink = t.post("/drag",
                        "files=" + q(Json.write(List.of(link.toString()))) + "&target=fileDropTarget");
                assertError(viaLink, 403, "DANGEROUS_DISABLED");
            } catch (UnsupportedOperationException | java.io.IOException | SecurityException ignored) {
                // Windows without symlink privilege; the Linux contract job checks the link
            }
            assertEquals("2 file(s): one.txt, two.txt",
                    ((Map<?, ?>) t.read("/node?selector=fileDropResult")).get("text"));
        } finally {
            for (int i = cleanup.size() - 1; i >= 0; i--) {
                try {
                    Files.deleteIfExists(cleanup.get(i));
                } catch (java.io.IOException ignored) {
                    // best effort cleanup of test files
                }
            }
            t.ok("/select", "selector=tabs&index=0");
        }
    }

    // ---------------------------------------------------------------- deny list

    @Test
    void deniedDragSourceAndTargetAreRejectedBeforeAnyEvent() throws Exception {
        t.ok("/select", "selector=tabs&value=Security");
        try {
            t.ok("/select", "selector=securityFixtures&value=Drag");
            String before = t.status();
            assertEquals(1L, ((Number) ((Map<?, ?>) t.read("/node?selector=securityDragSource"))
                    .get("rowCount")).longValue());
            assertEquals(1L, ((Number) ((Map<?, ?>) t.read("/node?selector=deniedDragSource"))
                    .get("rowCount")).longValue());

            HttpResponse<String> deniedSource = t.post("/drag",
                    "source=deniedDragSource&target=securityDragTarget&targetX=40&targetY=30&action=move");
            assertError(deniedSource, 403, "NODE_DENIED");
            assertTrue(deniedSource.body().contains("deniedDragSource"), deniedSource.body());
            assertEquals("No drops",
                    ((Map<?, ?>) t.read("/node?selector=securityDragResult")).get("text"));
            assertEquals(before, t.status(), "a denied drag source must not run exportDone");
            assertEquals(1L, ((Number) ((Map<?, ?>) t.read("/node?selector=deniedDragSource"))
                    .get("rowCount")).longValue());

            HttpResponse<String> deniedTarget = t.post("/drag",
                    "source=securityDragSource&target=deniedDragTarget&targetX=30&targetY=30&action=move");
            assertError(deniedTarget, 403, "NODE_DENIED");
            assertTrue(deniedTarget.body().contains("deniedDragTarget"), deniedTarget.body());
            assertEquals("No drops",
                    ((Map<?, ?>) t.read("/node?selector=deniedDragResult")).get("text"));
            assertEquals(before, t.status(), "a denied drag target must not run the source or target handler");
            assertEquals(1L, ((Number) ((Map<?, ?>) t.read("/node?selector=securityDragSource"))
                    .get("rowCount")).longValue());
        } finally {
            t.ok("/select", "selector=tabs&index=0");
        }
    }

    @Test
    void theDeniedMenuEntryCannotBeFired() throws Exception {
        assertError(t.post("/menu", "path=" + q("File > Exit")), 403, "NODE_DENIED");
        assertError(t.post("/click", "selector=" + q("text=Exit")), 403, "NODE_DENIED");
        assertError(t.post("/exec", "op=click&selector=" + q("text=Exit")), 403, "NODE_DENIED");
        assertEquals(1, ((List<?>) t.read("/windows")).size(), "the demo is still open");
    }
}
