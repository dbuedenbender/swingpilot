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

import io.github.dbuedenbender.swingpilot.internal.Json;

import java.io.IOException;
import java.net.ConnectException;
import java.util.*;

import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.actionProps;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.commitProp;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.dialogProp;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.prop2;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.settleProp;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.waitProp;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.prop;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.props;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.selectorProps;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.stateProps;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.viewProp;
import static io.github.dbuedenbender.swingpilot.mcp.ToolSchemas.with;

/**
 * The MCP tools as one registry: each entry holds the definition shown by {@code tools/list}, the profile
 * it belongs to, what it does to the app (which drives the MCP annotations and {@code SWINGPILOT_DANGEROUS}),
 * whether it is recorded, and its handler.
 *
 * <p>Each entry is defined once here; the handlers call the endpoint or one of the composite tools.
 */
final class ToolCatalog {

    /** Which tools {@code tools/list} offers ({@code SWINGPILOT_TOOLS=core|standard|all}, default standard). */
    enum Profile { CORE, STANDARD, ALL }

    /** What a tool does to the app. */
    enum Kind {
        /** Only reads the UI. */
        READ,
        /** Writes only SwingPilot's own state or files (plans, baselines). */
        LOCAL,
        /** Drives the UI; the app may have real side effects. */
        WRITE
    }

    interface Handler {
        Map<String, Object> call(Map<String, Object> args, String base) throws Exception;
    }

    static final class Entry {
        final String name;
        final Profile profile;
        final Kind kind;
        final boolean recorded;
        final Handler handler;
        final Map<String, Object> definition;

        Entry(String name, Profile profile, Kind kind, boolean recorded, Handler handler, Map<String, Object> definition) {
            this.name = name;
            this.profile = profile;
            this.kind = kind;
            this.recorded = recorded;
            this.handler = handler;
            this.definition = definition;
        }
    }

    private static final boolean RECORDED = true;
    private static final boolean NOT_RECORDED = false;

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    static {
        for (Entry e : define()) {
            if (ENTRIES.put(e.name, e) != null) {
                throw new IllegalStateException("duplicate tool " + e.name);
            }
        }
    }

    private static volatile Profile profile = parseProfile(System.getenv("SWINGPILOT_TOOLS"));
    /** swing_exec is a powerful escape hatch; it is opt-in so the normal profiles stay small and reviewable. */
    private static volatile boolean execAllowed = "true".equalsIgnoreCase(
            String.valueOf(System.getenv("SWINGPILOT_EXEC")).trim());

    private ToolCatalog() {
    }

    static Profile parseProfile(String raw) {
        if (raw == null || raw.isBlank()) {
            return Profile.STANDARD;
        }
        try {
            return Profile.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            System.err.println("[swingpilot] unknown SWINGPILOT_TOOLS='" + raw + "', using standard (core, standard, all)");
            return Profile.STANDARD;
        }
    }

    /** For tests; the server reads SWINGPILOT_TOOLS, SWINGPILOT_DANGEROUS and SWINGPILOT_EXEC at startup. */
    static void configure(Profile newProfile, boolean allowDangerous) {
        configure(newProfile, allowDangerous, true);
    }

    static void configure(Profile newProfile, boolean allowDangerous, boolean allowExec) {
        profile = newProfile;
        execAllowed = allowExec;
        ToolPolicy.configure(allowDangerous);
    }

    static Profile profile() {
        return profile;
    }

    static boolean execAllowed() {
        return execAllowed;
    }

    static boolean enabled(Entry e) {
        return e.profile.ordinal() <= profile.ordinal();
    }

    /** Process tools are on by default in the standard profile and can be disabled explicitly. */
    static boolean processToolsAllowed() {
        String value = System.getProperty("swingpilot.processTools");
        if (value == null) {
            value = System.getenv("SWINGPILOT_PROCESS_TOOLS");
        }
        return value == null || !"false".equalsIgnoreCase(value.trim());
    }

    private static boolean isProcessTool(String name) {
        return "swing_launch_app".equals(name) || "swing_stop_app".equals(name);
    }

    /** Definitions for {@code tools/list}: the tools of the active profile. */
    static List<Object> list() {
        List<Object> out = new ArrayList<>();
        boolean processes = processToolsAllowed();
        for (Entry e : ENTRIES.values()) {
            if (enabled(e) && (execAllowed || !"swing_exec".equals(e.name))
                    && (processes || !isProcessTool(e.name))) {
                out.add(e.definition);
            }
        }
        return out;
    }

    static Collection<Entry> entries() {
        return Collections.unmodifiableCollection(ENTRIES.values());
    }

    static boolean isRecorded(String tool) {
        Entry e = ENTRIES.get(tool);
        return e != null && e.recorded;
    }

    /** True for tools whose schema has the action {@code view} argument (updated screen in the answer). */
    static boolean hasViewArgument(String tool) {
        Entry e = ENTRIES.get(tool);
        if (e == null) {
            return false;
        }
        Object schema = e.definition.get("inputSchema");
        Object props = schema instanceof Map ? ((Map<?, ?>) schema).get("properties") : null;
        return props instanceof Map && ((Map<?, ?>) props).containsKey("view");
    }

    /** Entry for a tool name, or null for an unknown tool. */
    static Entry entry(String tool) {
        return ENTRIES.get(tool);
    }

    private static List<Entry> define() {
        List<Entry> t = new ArrayList<>();
        t.add(tool("swing_health", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/health", a, base)),
                "Check endpoint, Java, LAF, titles, notes, readonly/dangerous/hotreload/token/audit.", props()));
        t.add(tool("swing_list_windows", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/windows", a, base)),
                "Showing windows: index, type, title, owner, bounds.", props()));
        t.add(tool("swing_list_apps", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(AppDiscovery.list())),
                "Java apps: pid, main/jar, Java, agent, port, attachable.", props()));
        t.add(tool("swing_connect_app", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(AppConnector.connect(a))),
                "Attach agent by pid; later calls need no port.",
                props("pid", "integer", "Process ID from swing_list_apps"), "pid"));
        t.add(tool("swing_launch_app", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(ProcessTools.launch(a))),
                "Launch command, attach agent; failure shows last output.",
                props("command", "string", "Command to run", "workingDir", "string", "Working directory",
                        "javaVersion", "string", "Java home, java executable or version"), "command"));
        t.add(tool("swing_stop_app", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(ProcessTools.stop(a))),
                "Stop registered app; refuses non-agent.",
                props("pid", "integer", "Process ID (default: connected app)")));

        Map<String, Object> tree = selectorProps("Subtree root (optional)");
        tree.put("window", prop("string", "Window index or title:<text> (default: focused)"));
        tree.put("full", prop("boolean", "Include Swing internals"));
        tree.put("maxDepth", prop("integer", "Max depth (default 50)"));
        tree.put("limit", prop("integer", "Max nodes (default 2000, max 20000)"));
        t.add(tool("swing_get_tree", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/tree", ToolHandlers.withSelector(a, "window", "full", "maxDepth", "limit"), base)),
                "Component tree: type, name, text, ref.", tree));
        Map<String, Object> viewProps = props("window", "string", "Window index or title:<text> (default: focused)",
                "maxDepth", "integer", "Maximum depth (default 50)",
                "limit", "integer", "Maximum components (default 200, max 500)");
        viewProps.put("format", prop("string", "json/text"));
        t.add(tool("swing_get_view", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/view",
                        ToolHandlers.pick(a, "window", "maxDepth", "limit", "format"), base)),
                "Compact view; format=text outline.", viewProps));
        t.add(tool("swing_get_node", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/node", ToolHandlers.withSelector(a), base)),
                "Component state incl. table/list/tree rows; swing_find if ambiguous.",
                selectorProps("Target component"), "selector"));

        Map<String, Object> find = selectorProps("Components to list");
        find.put("limit", prop("integer", "Max components to return (default 20, max 200)"));
        t.add(tool("swing_find", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/matches", ToolHandlers.withSelector(a, "limit"), base)),
                "All selector matches: count, type, name, text, ref.", find, "selector"));

        Map<String, Object> shot = selectorProps("Only this component (optional)");
        shot.put("window", prop("string", "Window index or title:<text> (default: focused)"));
        shot.put("x", prop("number", "Crop X"));
        shot.put("y", prop("number", "Crop Y"));
        shot.put("width", prop("number", "Crop width"));
        shot.put("height", prop("number", "Crop height"));
        shot.put("mode", prop("string", "paint (default, works for covered windows) or robot (copies the screen, for "
                + "heavyweight AWT components)"));
        t.add(tool("swing_screenshot", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.screenshot(ToolHandlers.withSelector(a, "window", "x", "y", "width", "height", "mode"), base),
                "Screenshot window/component, optionally cropped.", shot));

        Map<String, Object> diff = selectorProps("Only this component (optional)");
        diff.put("window", prop("string", "Window index/title:<text>"));
        diff.put("baseline", prop("string", "Baseline PNG path"));
        diff.put("tolerance", prop("number", "Max differing pixel fraction (0.01)"));
        diff.put("update", prop("boolean", "Write new baseline"));
        diff.put("saveDiff", prop("string", "Diff PNG path (optional)"));
        t.add(tool("swing_screenshot_diff", Profile.STANDARD, Kind.LOCAL, RECORDED,
                (a, base) -> ToolHandlers.screenshotDiff(a, base),
                "Compare screenshot to baseline; record on pass.",
                diff, "baseline"));

        Map<String, Object> wait = selectorProps("Target component");
        wait.put("timeoutMs", prop("integer", "Default 5000, at most 120000"));
        stateProps(wait);
        t.add(tool("swing_wait_for", Profile.CORE, Kind.READ, RECORDED,
                (a, base) -> ToolHandlers.waitFor(a, base),
                "Wait for selector and expected state.", wait, "selector"));

        Map<String, Object> assertion = selectorProps("Target component");
        stateProps(assertion);
        t.add(tool("swing_assert", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> NodeAssert.assertNode(a),
                "Check component state; recorded on pass.",
                assertion, "selector"));
        t.add(tool("swing_wait_for_window", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.waitForWindow(a, base),
                "Wait for a window with matching title.",
                props("title", "string", "Window title (contains, case-insensitive)", "timeoutMs", "integer", "Default 5000, at most 120000"),
                "title"));

        // ---- actions
        Map<String, Object> click = actionProps("Target component");
        click.put("clicks", prop("integer", "1 (default), 2 (double) or 3"));
        click.put("button", prop("string", "PRIMARY (default), SECONDARY or MIDDLE"));
        click.put("mode", prop("string", "user (default), fire or mouse"));
        click.put("modifiers", prop("string", "CTRL, SHIFT, ALT, META (comma separated)"));
        click.put("x", prop("integer", "Click X (default: center)"));
        click.put("y", prop("integer", "Click Y (default: center)"));
        t.add(tool("swing_click", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("click", a, base),
                "Click; mode=user clicks like a real mouse and focuses first (FOCUS_REJECTED); check swing_health "
                + "for real-world side effects. Modal dialog: status=pending with dialogs; answer first.",
                click, "selector"));
        Map<String, Object> hover = selectorProps("Target component");
        hover.put("mode", prop("string", "user (default) or mouse"));
        hover.put("waitMs", waitProp());
        hover.put("view", viewProp());
        hover.put("dialog", dialogProp());
        t.add(tool("swing_hover", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("hover", a, base),
                "Hover a component for rollover or tooltips.",
                hover, "selector"));
        Map<String, Object> drag = props(
                "source", "string", "Source selector",
                "target", "string", "Target selector",
                "row", "string", "Source row/Column=Value",
                "treeNode", "string", "Source node/path",
                "columnHeader", "string", "Source header",
                "sourceValue", "string", "Source item",
                "targetRow", "string", "Target row/Column=Value",
                "targetColumn", "string", "Target column",
                "targetNode", "string", "Target node/path",
                "targetValue", "string", "Target item",
                "targetPosition", "string", "on/before/after/between",
                "targetColumnHeader", "string", "Target header",
                "x", "integer", "Source X",
                "y", "integer", "Source Y",
                "dx", "integer", "Offset X",
                "dy", "integer", "Offset Y",
                "steps", "integer", "Steps");
        Map<String, Object> files = new LinkedHashMap<>();
        files.put("type", "array");
        files.put("items", Map.of("type", "string"));
        files.put("description", "Files (javaFileListFlavor)");
        drag.put("files", files);
        drag.put("action", prop("string", "copy/move"));
        drag.put("mode", prop("string", "user/window"));
        drag.put("waitMs", waitProp());
        drag.put("view", viewProp());
        drag.put("dialog", dialogProp());
        t.add(tool("swing_drag", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("drag", a, base),
                "Drag slider, divider, TransferHandler, list/table/tree, files.", drag));

        Map<String, Object> setText = actionProps("Text field or editable combo");
        setText.put("text", prop("string", "New text"));
        setText.put("commit", commitProp());
        setText.put("typed", prop("boolean", "Clear and type key by key"));
        setText.put("sensitive", prop("boolean", "Secret text; a recording stores ${password} and exception reports mask it"));
        t.add(tool("swing_set_text", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("setText", a, base),
                "Replace text; commit for Enter/focus-loss; sensitive hides passwords.",
                setText, "selector", "text"));
        Map<String, Object> type = actionProps("Text component");
        type.put("text", prop("string", "Text to type"));
        type.put("commit", commitProp());
        type.put("sensitive", prop("boolean", "Secret text; a recording stores ${password} and exception reports mask it"));
        t.add(tool("swing_type", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("type", a, base),
                "Type text key by key; commit for Enter/focus-loss.",
                type, "selector", "text"));

        Map<String, Object> key = selectorProps("Component that gets the key (optional)");
        key.put("key", prop("string", "Key name: ENTER, TAB, ESCAPE, F2, DELETE, UP, A, 7 ..."));
        key.put("modifiers", prop("string", "CTRL, SHIFT, ALT, META (comma separated)"));
        key.put("window", prop("string", "Window index or title:<text> whose focus owner gets the key"));
        key.put("waitMs", waitProp());
        key.put("settleMs", settleProp());
        key.put("view", viewProp());
        key.put("dialog", dialogProp());
        t.add(tool("swing_press_key", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("pressKey", a, base),
                "Press key with modifiers; default: focus owner.", key, "key"));
        Map<String, Object> hotkey = with(with(props("keys", "string", "Key combination",
                        "window", "string", "Window index/title:<text>",
                        "view", "string", "changes/full/none"),
                        "settleMs", "integer", "Late-dialog wait ms (max 10000, default 0)"),
                        "waitMs", "integer", "Ready wait ms (default 2000)");
        hotkey.put("dialog", dialogProp());
        t.add(tool("swing_hotkey", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("hotkey", a, base),
                "Send key combination such as CTRL+S or ALT+F4.",
                hotkey, "keys"));

        Map<String, Object> select = actionProps("Combo, list, table, tree or tabs");
        select.put("value", prop("string", "Item text as shown (table rows: 'cell | cell'; trees: also 'Root > Child')"));
        select.put("index", prop("integer", "Item, row or tab index"));
        t.add(tool("swing_select", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("select", a, base),
                "Select combo/list/table/tree/tab by text or index.", select, "selector"));
        Map<String, Object> value = actionProps("Slider, spinner, scroll bar, combo or text");
        value.put("value", prop("string", "New value (spinner dates as 2026-11-27)"));
        t.add(tool("swing_set_value", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("value", a, base),
                "Set slider, spinner, scrollbar or combo value.", value,
                "selector", "value"));
        Map<String, Object> checked = actionProps("Check box, radio, toggle or menu check");
        checked.put("checked", prop("boolean", "Desired state"));
        t.add(tool("swing_set_checked", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("check", a, base),
                "Check/uncheck box or toggle; clicks only if state differs.", checked, "selector", "checked"));
        Map<String, Object> expanded = actionProps("JTree");
        expanded.put("value", prop("string", "Text or path 'Root > Child'"));
        expanded.put("index", prop("integer", "Visible row index"));
        expanded.put("expanded", prop("boolean", "true expand (default), false collapse"));
        t.add(tool("swing_set_expanded", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("expand", a, base),
                "Expand/collapse tree item.",
                expanded, "selector"));

        Map<String, Object> menu = selectorProps("JMenuBar (optional, default: menu bar of the window)");
        menu.put("menu", prop("string", "Text of the top-level menu"));
        menu.put("item", prop("string", "Text of the menu item"));
        menu.put("path", prop("string", "Full path, e.g. File > Export > PDF"));
        menu.put("window", prop("string", "Window index/title:<text>"));
        menu.put("waitMs", waitProp());
        menu.put("settleMs", settleProp());
        menu.put("view", viewProp());
        menu.put("dialog", dialogProp());
        t.add(tool("swing_click_menu", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.clickMenu(a, base),
                "Fire menu path; menu path opens.", menu));
        Map<String, Object> context = actionProps("Component whose context menu to open");
        context.put("item", prop("string", "Entry to fire, e.g. Copy or 'More > Detail'; without it the menu stays open "
                + "and the result lists its items"));
        t.add(tool("swing_context_menu", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.contextMenu(a, base),
                "Open context menu, optionally fire.", context, "selector"));

        Map<String, Object> table = selectorProps("JTable");
        table.put("action", prop("string", "cell, rows, diff, edit, click, lookup, sort, select or scroll"));
        table.put("from", prop("integer", "rows: first row (default 0)"));
        table.put("to", prop("integer", "rows: last (default last)"));
        table.put("limit", prop("integer", "rows: max (default 1000, max 5000)"));
        table.put("row", prop2("integer", "string", "Row index or Column=Value[;Column=Value]"));
        table.put("where", prop("string", "rows: Column=Value; answer has matching indices"));
        table.put("cells", prop("boolean", "rows: return cell texts"));
        table.put("snapshot", prop("string", "rows: snapshot name; diff compares (default 'default')"));
        table.put("key", prop("string", "diff: column identifying a row (default index)"));
        table.put("clicks", prop("integer", "click: 1 (default), 2 or 3"));
        table.put("button", prop("string", "click: PRIMARY (default), SECONDARY or MIDDLE"));
        table.put("buttonIndex", prop("integer", "lookup: cell editor button (default 0)"));
        table.put("rows", prop("string", "select: rows, e.g. 0,2"));
        table.put("column", prop("string", "Column header, model name or index"));
        table.put("value", prop("string", "edit: new value (check boxes: true/false)"));
        table.put("order", prop("string", "sort: ASCENDING (default), DESCENDING or UNSORTED"));
        table.put("waitMs", waitProp());
        table.put("settleMs", prop("integer", "rows/diff settle ms (default 300); writes dialog wait"));
        table.put("view", viewProp());
        table.put("dialog", dialogProp());
        t.add(tool("swing_table", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.table(a, base),
                "JTable: cell, rows, edit, click, lookup, sort, select, scroll, diff.",
                table, "selector", "action"));
        // Keep catalog descriptions short: every client pays for the list in each session.
        Map<String, Object> treeProps = selectorProps("JTree");
        treeProps.put("waitMs", waitProp());
        treeProps.put("dialog", dialogProp());
        t.add(tool("swing_tree", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("tree", a, base),
                "Expand, collapse or select tree items.",
                with(treeProps, "action", "string", "expand, collapse, expandAll, collapseAll, select",
                        "value", "string", "Item text or path 'Root > Child'", "index", "integer", "Visible row index",
                        "view", "string", "changes/full/none"),
                "selector", "action"));
        Map<String, Object> tabProps = selectorProps("JTabbedPane");
        tabProps.put("waitMs", waitProp());
        tabProps.put("dialog", dialogProp());
        t.add(tool("swing_tab", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("tab", a, base),
                "Select tab by title or index.",
                with(tabProps, "action", "string", "select (default)",
                        "tab", "string", "Tab title", "index", "integer", "Tab index",
                        "view", "string", "changes/full/none"), "selector"));
        Map<String, Object> windowProps = props("window", "string", "Window index/title:<text>",
                "action", "string", "Window action",
                "x", "integer", "Move X", "y", "integer", "Move Y", "width", "integer", "Resize width",
                "height", "integer", "Resize height", "settleMs", "integer", "Late dialog ms (max 10000)",
                "view", "string", "changes/full/none");
        windowProps.put("dialog", dialogProp());
        t.add(tool("swing_window", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("window", a, base),
                "Window: focus, close (SWINGPILOT_DANGEROUS=false), iconify, restore, maximize, move, resize, "
                + "accept, dismiss.",
                windowProps, "action"));
        Map<String, Object> dialogProps = props(
                "button", "string", "Role ok/yes/no/cancel/open/save/close or text",
                "text", "string", "Input dialog answer",
                "path", "string", "File/dir for file chooser",
                "window", "string", "Dialog index/title:<text> (default newest)");
        dialogProps.put("view", viewProp());
        t.add(tool("swing_dialog", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("dialog", a, base),
                "Answer dialog by role (ok/yes/no/cancel/open/save/close) or text; text input, path chooser "
                + "(outside needs dangerous=true); fails without dialog; returns title/message.",
                dialogProps));
        Map<String, Object> focusProps = selectorProps("Target component");
        focusProps.put("waitMs", waitProp());
        focusProps.put("view", viewProp());
        focusProps.put("dialog", dialogProp());
        t.add(tool("swing_focus", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("focus", a, base),
                "Focus component.", focusProps, "selector"));
        Map<String, Object> selectionProps = selectorProps("JList, JTable or JTree");
        selectionProps.put("waitMs", waitProp());
        selectionProps.put("view", viewProp());
        selectionProps.put("dialog", dialogProp());
        t.add(tool("swing_selection", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.selection(a, base),
                "Select rows or clear selection.",
                with(selectionProps, "action", "string", "rows or clear",
                        "indices", "string", "Comma separated row indices"), "selector", "action"));
        t.add(tool("swing_action_status", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.exec("actionStatus", a, base),
                "Outcome of pending action: RUNNING, DONE or FAILED (code).",
                props("id", "string", "actionId from the pending answer"), "id"));
        t.add(tool("swing_idle", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.exec("idle", a, base),
                "Wait until EDT processed queued work.", props()));
        Map<String, Object> robotClick = props("window", "string", "Window index/title:<text>",
                "x", "number", "X in the window content", "y", "number", "Y in the window content",
                "view", "string", "changes/full/none");
        robotClick.put("dialog", dialogProp());
        t.add(tool("swing_robot_click", Profile.ALL, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("robotClick", a, base),
                "Move the REAL mouse and click a window point; for custom painted areas.",
                robotClick, "x", "y"));
        Map<String, Object> robotDrag = props("window", "string", "Window index/title:<text>",
                "x1", "number", "Start x", "y1", "number", "Start y",
                "x2", "number", "End x", "y2", "number", "End y",
                "view", "string", "changes/full/none");
        robotDrag.put("dialog", dialogProp());
        t.add(tool("swing_robot_drag", Profile.ALL, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("robotDrag", a, base),
                "Drag with the REAL mouse between window points.",
                robotDrag, "x1", "y1", "x2", "y2"));
        t.add(tool("swing_exec", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.execGeneric(a, base),
                "SWINGPILOT_EXEC=true; op with 'args': click,drag,hover,setText,type,pressKey,hotkey,select,value,check,"
                + "expand,focus,selectRows,clearSelection,robotClick,robotDrag,tableCell,tableRows,tableClick,tableLookup,"
                + "tableSelect,tableEdit,tableSort,tableScroll,tree,tab,menu,contextMenu,contextMenuItem,window,dialog,"
                + "actionStatus,idle,springContext,springBeans,openScreen,hotReload.",
                props("op", "string", "Operation name", "args", "object", "Operation arguments"), "op"));
        t.add(tool("swing_spring_beans", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/spring/beans",
                        ToolHandlers.pick(a, "filter", "limit", "includeSpring"), base)),
                "List Spring beans (name, type, scope); windows/panels marked open; filter, limit.",
                props("filter", "string", "Name or type filter",
                        "limit", "integer", "Max beans (default 200, max 2000)",
                        "includeSpring", "boolean", "Include Spring beans (default false)")));
        Map<String, Object> openScreen = props("bean", "string", "Spring bean name",
                "className", "string", "Class name (no-arg ctor)",
                "view", "string", "changes/full/none");
        openScreen.put("dialog", dialogProp());
        t.add(tool("swing_open_screen", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("openScreen", a, base),
                "Open window/panel by bean or class; reuses open screen; returns window uid.",
                openScreen));
        Map<String, Object> hotReload = new LinkedHashMap<>();
        hotReload.put("classes", Map.of("type", List.of("string", "array"),
                "items", Map.of("type", "string"),
                "description", "Class names in hotreloadFolders (array or comma separated)"));
        hotReload.put("mode", Map.of("type", "string",
                "description", "Screen rebuild mode: automatic (default), never or all"));
        hotReload.put("returnPlan", Map.of("type", "string",
                "description", "Return plan path (returnPlan=true) to replay after a restart"));
        hotReload.put("confirm", Map.of("type", "boolean",
                "description", "Confirm restart; unsaved input is lost"));
        hotReload.put("variables", Map.of("type", "object",
                "description", "Values for ${name} placeholders in the return plan"));
        hotReload.put("delayMs", Map.of("type", "integer",
                "description", "Delay between return plan steps in ms"));
        hotReload.put("view", viewProp());
        hotReload.put("dialog", dialogProp());
        t.add(tool("swing_hot_reload", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.hotReload(a, base),
                "Reload classes from hotreloadFolders; structural changes need JetBrains Runtime; mode "
                + "automatic/never/all; needs hotreload=true; restart via returnPlan+confirm=true (input lost).",
                hotReload, "classes"));

        t.add(tool("swing_batch", Profile.CORE, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.batch(a),
                "Several tool calls in one request; each recorded; returns last action's view.",
                props("calls", "array", "List of {tool: string, args: object}"), "calls"));

        t.add(tool("swing_record_start", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Recorder.startRecording(a),
                "Record actions/asserts as plan.",
                props("name", "string", "Plan name",
                        "returnPlan", "boolean", "Mark as a return plan (replay after restart)")));
        t.add(tool("swing_record_stop", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Recorder.stopRecording(a),
                "Stop recording; return/write plan.",
                props("file", "string", "Plan file (optional)", "name", "string", "Plan name override",
                        "returnPlan", "boolean", "Mark as a return plan (replay after restart)")));
        t.add(tool("swing_replay", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Replayer.replay(a),
                "Replay plan; stops on failure.",
                props("file", "string", "Plan JSON file", "stopOnError", "boolean", "Default true",
                        "delayMs", "integer", "Delay between steps in ms",
                        "variables", "object", "Values for ${name} placeholders",
                        "retries", "integer", "Retries per step (default 0); uncertain writes never repeat",
                        "screenshotOnFailure", "boolean", "Save swingpilot/failure-step-N.png",
                        "junitReport", "string", "JUnit XML report path")));
        t.add(tool("swing_retry", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.retryTool(a),
                "Repeat read-only; writes need force=true.",
                props("tool", "string", "Tool name", "args", "object", "Tool arguments",
                        "attempts", "integer", "Max attempts (default 3)",
                        "delayMs", "integer", "Delay ms (default 300)",
                        "force", "boolean", "Also retry writes (default false)"), "tool"));
        return t;
    }

    static Map<String, Object> callTool(String name, Map<String, Object> a) throws Exception {
        if (name == null) {
            throw new RpcError(-32602, "tool name missing");
        }
        if ("swing_exec".equals(name) && !execAllowed) {
            return Results.toolError("swing_exec is disabled; set SWINGPILOT_EXEC=true to allow raw endpoint operations");
        }
        if (isProcessTool(name) && !processToolsAllowed()) {
            return Results.toolError(name + " is disabled (SWINGPILOT_PROCESS_TOOLS=false)");
        }
        Entry e = ENTRIES.get(name);
        if (e == null) {
            throw new RpcError(-32602, "Unknown tool: " + name);
        }
        if (!enabled(e)) {
            return Results.toolError(name + " is not enabled: SWINGPILOT_TOOLS="
                    + profile.name().toLowerCase(Locale.ROOT) + "; use SWINGPILOT_TOOLS=all");
        }
        String blocked = ToolPolicy.blockedByPolicy(name, a);
        if (blocked != null) {
            return Results.toolError(blocked);
        }
        a = InputModes.withDefaults(name, a);
        Map<String, Object> result = invoke(name, a, EndpointClient.baseUrl(a.get("port")));
        Recorder.recordStep(name, a, result);
        return result;
    }

    /** Runs a tool without profile, policy and recording checks; callers check first. */
    static Map<String, Object> invoke(String name, Map<String, Object> a, String base) throws Exception {
        Entry e = ENTRIES.get(name);
        if (e == null) {
            throw new RpcError(-32602, "Unknown tool: " + name);
        }
        a = InputModes.withDefaults(name, a);
        try {
            return e.handler.call(a, base);
        } catch (ToolError ex) {
            return ex.code == null ? Results.toolError(ex.getMessage())
                    : Results.toolError(ex.getMessage(), Map.of("code", ex.code));
        } catch (Json.ParseException ex) {
            return Results.toolError("Invalid JSON: " + ex.getMessage());
        } catch (ConnectException ex) {
            return Results.toolError("Cannot reach the app at " + base + ". Start it with the SwingPilot endpoint enabled "
                    + "(-Dswingpilot.port=<port> or -javaagent:swingpilot-agent.jar=port=<port>).");
        } catch (HttpFailure ex) {
            return Results.toolError(ex.getMessage(), ex.structured());
        } catch (ResultUnknownException ex) {
            return Results.toolError(ex.getMessage(), Map.of("code", ResultUnknownException.CODE));
        } catch (IOException ex) {
            return Results.toolError("I/O error talking to " + base + ": " + ex);
        }
    }

    private static Entry tool(String name, Profile profile, Kind kind, boolean recorded, Handler handler,
            String description, Map<String, Object> properties, String... required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        properties.put("port", Map.of("type", "integer", "description", "App port"));
        schema.put("properties", properties);
        if (required.length > 0) {
            schema.put("required", List.of(required));
        }
        Map<String, Object> annotations = new LinkedHashMap<>();
        annotations.put("readOnlyHint", kind == Kind.READ);
        annotations.put("destructiveHint", kind == Kind.WRITE);
        annotations.put("openWorldHint", false);
        // no idempotentHint: MCP defines it only for tools that write, where its default (false) is right
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("name", name);
        t.put("description", description);
        t.put("inputSchema", schema);
        t.put("annotations", annotations);
        return new Entry(name, profile, kind, recorded, handler, t);
    }
}
