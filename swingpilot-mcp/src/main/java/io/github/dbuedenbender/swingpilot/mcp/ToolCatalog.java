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
                "Check whether the Swing app runs with the SwingPilot endpoint. Returns Java version, look and feel, "
                + "window titles and app-specific notes and warnings. Call this first.", props()));
        t.add(tool("swing_list_windows", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/windows", a, base)),
                "List all showing windows (frames, dialogs, popups) with index, type, title, owner and bounds.", props()));
        t.add(tool("swing_list_apps", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(AppDiscovery.list())),
                "List Java apps: pid, main/jar, Java, agent, port, attachable.", props()));
        t.add(tool("swing_connect_app", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(AppConnector.connect(a))),
                "Attach to a Java process by pid; later calls need no port; never implicit.",
                props("pid", "integer", "Process ID from swing_list_apps"), "pid"));
        t.add(tool("swing_launch_app", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(ProcessTools.launch(a))),
                "Launch java -jar, script, Maven or Gradle; attach agent; failure shows last output.",
                props("command", "string", "Command to run", "workingDir", "string", "Working directory",
                        "javaVersion", "string", "Java home, java executable or version"), "command"));
        t.add(tool("swing_stop_app", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(ProcessTools.stop(a))),
                "Stop a registered app; normal exit first; refuses non-agent processes.",
                props("pid", "integer", "Process ID (default: connected app)")));

        Map<String, Object> tree = selectorProps("Subtree root (optional)");
        tree.put("window", prop("string", "Window index or title:<text> (default: focused)"));
        tree.put("full", prop("boolean", "Include Swing internals"));
        tree.put("maxDepth", prop("integer", "Max depth (default 50)"));
        tree.put("limit", prop("integer", "Max nodes (default 2000, max 20000)"));
        t.add(tool("swing_get_tree", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/tree", ToolHandlers.withSelector(a, "window", "full", "maxDepth", "limit"), base)),
                "Component tree with type, name, text, ref; prefer swing_get_view.", tree));
        Map<String, Object> viewProps = props("window", "string", "Window index or title:<text> (default: focused)",
                "maxDepth", "integer", "Maximum depth (default 50)",
                "limit", "integer", "Maximum components (default 200, max 500)");
        viewProps.put("format", prop("string", "json/text"));
        t.add(tool("swing_get_view", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/view",
                        ToolHandlers.pick(a, "window", "maxDepth", "limit", "format"), base)),
                "Compact list; format=text = outline with data, uid.", viewProps));
        t.add(tool("swing_get_node", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/node", ToolHandlers.withSelector(a), base)),
                "State of one component, including table/list/tree rows; call swing_find if several may match.",
                selectorProps("Target component"), "selector"));

        Map<String, Object> find = selectorProps("Components to list");
        find.put("limit", prop("integer", "Max components to return (default 20, max 200)"));
        t.add(tool("swing_find", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/matches", ToolHandlers.withSelector(a, "limit"), base)),
                "List all components matching a selector with count, type, name, text and ref, to check or refine a "
                + "selector.", find, "selector"));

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
                "Screenshot a window or component, optionally cropped.", shot));

        Map<String, Object> diff = selectorProps("Only this component (optional)");
        diff.put("window", prop("string", "Window index or title:<text>"));
        diff.put("baseline", prop("string", "Baseline PNG path"));
        diff.put("tolerance", prop("number", "Max differing pixel fraction (0.01)"));
        diff.put("update", prop("boolean", "Write new baseline"));
        diff.put("saveDiff", prop("string", "Diff PNG path (optional)"));
        t.add(tool("swing_screenshot_diff", Profile.STANDARD, Kind.LOCAL, RECORDED,
                (a, base) -> ToolHandlers.screenshotDiff(a, base),
                "Compare screenshot with baseline PNG; passing checks are recorded.",
                diff, "baseline"));

        Map<String, Object> wait = selectorProps("Target component");
        wait.put("timeoutMs", prop("integer", "Default 5000, at most 120000"));
        stateProps(wait);
        t.add(tool("swing_wait_for", Profile.CORE, Kind.READ, RECORDED,
                (a, base) -> ToolHandlers.waitFor(a, base),
                "Wait until component matches selector and expected state arguments.", wait, "selector"));

        Map<String, Object> assertion = selectorProps("Target component");
        stateProps(assertion);
        t.add(tool("swing_assert", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> NodeAssert.assertNode(a),
                "Check component state; expected values as arguments; passing assertions are recorded and replayed.",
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
                "Click; mode=user (default) clicks like a real mouse, focuses first (FOCUS_REJECTED). Check "
                + "swing_health for real-world side effects. Modal dialog: status=pending with dialogs (defaultButton = "
                + "ENTER/accept); answer first.",
                click, "selector"));
        Map<String, Object> hover = selectorProps("Target component");
        hover.put("mode", prop("string", "user (default) or mouse"));
        hover.put("waitMs", waitProp());
        hover.put("view", viewProp());
        t.add(tool("swing_hover", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("hover", a, base),
                "Hover a component, e.g. for rollover or tooltips.",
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
        t.add(tool("swing_drag", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("drag", a, base),
                "Drag: slider, divider, TransferHandler, list/table/tree, files.", drag));

        Map<String, Object> setText = actionProps("Text field or editable combo");
        setText.put("text", prop("string", "New text"));
        setText.put("commit", commitProp());
        setText.put("typed", prop("boolean", "Clear and type key by key"));
        setText.put("sensitive", prop("boolean", "Secret text; a recording stores ${password} and exception reports mask it"));
        t.add(tool("swing_set_text", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("setText", a, base),
                "Replace text and send KEY_RELEASED so key listeners run; commit for Enter/focus-loss bindings; "
                + "password text is not stored in plans.",
                setText, "selector", "text"));
        Map<String, Object> type = actionProps("Text component");
        type.put("text", prop("string", "Text to type"));
        type.put("commit", commitProp());
        type.put("sensitive", prop("boolean", "Secret text; a recording stores ${password} and exception reports mask it"));
        t.add(tool("swing_type", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("type", a, base),
                "Type text key by key at the end; commit for values taken on Enter/focus loss.",
                type, "selector", "text"));

        Map<String, Object> key = selectorProps("Component that gets the key (optional)");
        key.put("key", prop("string", "Key name: ENTER, TAB, ESCAPE, F2, DELETE, UP, A, 7 ..."));
        key.put("modifiers", prop("string", "CTRL, SHIFT, ALT, META (comma separated)"));
        key.put("window", prop("string", "Window index or title:<text> whose focus owner gets the key"));
        key.put("waitMs", waitProp());
        key.put("settleMs", settleProp());
        key.put("view", viewProp());
        t.add(tool("swing_press_key", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("pressKey", a, base),
                "Press key with modifiers; without selector the focus owner gets it.", key, "key"));
        t.add(tool("swing_hotkey", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("hotkey", a, base),
                "Send a key combination such as CTRL+S, CTRL+SHIFT+T or ALT+F4 to the focus owner.",
                with(with(props("keys", "string", "Key combination", "window", "string", "Window index or title:<text>",
                        "view", "string", "changes(default)/full/none"),
                        "settleMs", "integer", "Late-dialog wait ms (max 10000, default 0)"),
                        "waitMs", "integer", "Ready wait ms (default 2000)"),
                "keys"));

        Map<String, Object> select = actionProps("Combo, list, table, tree or tabs");
        select.put("value", prop("string", "Item text as shown (table rows: 'cell | cell'; trees: also 'Root > Child')"));
        select.put("index", prop("integer", "Item, row or tab index"));
        t.add(tool("swing_select", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("select", a, base),
                "Select combo/list/table/tree item or tab by visible text or index.", select, "selector"));
        Map<String, Object> value = actionProps("Slider, spinner, scroll bar, combo or text");
        value.put("value", prop("string", "New value (spinner dates as 2026-11-27)"));
        t.add(tool("swing_set_value", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("value", a, base),
                "Set slider, spinner (number/list/date), scroll bar or combo value.", value,
                "selector", "value"));
        Map<String, Object> checked = actionProps("Check box, radio, toggle or menu check");
        checked.put("checked", prop("boolean", "Desired state"));
        t.add(tool("swing_set_checked", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("check", a, base),
                "Check/uncheck check box or toggle; clicked only when state differs.", checked, "selector", "checked"));
        Map<String, Object> expanded = actionProps("JTree");
        expanded.put("value", prop("string", "Text or path 'Root > Child'"));
        expanded.put("index", prop("integer", "Visible row index"));
        expanded.put("expanded", prop("boolean", "true expand (default), false collapse"));
        t.add(tool("swing_set_expanded", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("expand", a, base),
                "Expand or collapse tree item; hidden parents expand first.",
                expanded, "selector"));

        Map<String, Object> menu = selectorProps("JMenuBar (optional, default: menu bar of the window)");
        menu.put("menu", prop("string", "Text of the top-level menu"));
        menu.put("item", prop("string", "Text of the menu item"));
        menu.put("path", prop("string", "Full path, e.g. File > Export > PDF"));
        menu.put("window", prop("string", "Window index or title:<text>"));
        menu.put("waitMs", waitProp());
        menu.put("settleMs", settleProp());
        menu.put("view", viewProp());
        t.add(tool("swing_click_menu", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.clickMenu(a, base),
                "Fire menu entry by path; a path ending at a menu opens it.", menu));
        Map<String, Object> context = actionProps("Component whose context menu to open");
        context.put("item", prop("string", "Entry to fire, e.g. Copy or 'More > Detail'; without it the menu stays open "
                + "and the result lists its items"));
        t.add(tool("swing_context_menu", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.contextMenu(a, base),
                "Open context menu and optionally fire an entry.", context, "selector"));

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
        t.add(tool("swing_table", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.table(a, base),
                "JTable: cell, rows, edit, click, lookup, sort, select, scroll, diff; row=Code=SP01.",
                table, "selector", "action"));
        // Keep catalog descriptions short: every client pays for the list in each session.
        Map<String, Object> treeProps = selectorProps("JTree");
        treeProps.put("waitMs", waitProp());
        t.add(tool("swing_tree", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("tree", a, base),
                "Expand, collapse or select JTree items.",
                with(treeProps, "action", "string", "expand, collapse, expandAll, collapseAll, select",
                        "value", "string", "Item text or path 'Root > Child'", "index", "integer", "Visible row index",
                        "view", "string", "changes(default)/full/none"),
                "selector", "action"));
        Map<String, Object> tabProps = selectorProps("JTabbedPane");
        tabProps.put("waitMs", waitProp());
        t.add(tool("swing_tab", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("tab", a, base),
                "Select a JTabbedPane tab by title or index.",
                with(tabProps, "action", "string", "select (default)",
                        "tab", "string", "Tab title", "index", "integer", "Tab index",
                        "view", "string", "changes(default)/full/none"), "selector"));
        t.add(tool("swing_window", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("window", a, base),
                "Window: focus, close (SWINGPILOT_DANGEROUS=false), iconify, restore, maximize, move, resize, "
                + "accept, dismiss; reports stillOpen.",
                props("window", "string", "Window index or title:<text>", "action", "string", "Window action",
                        "x", "integer", "Move X", "y", "integer", "Move Y", "width", "integer", "Resize width",
                        "height", "integer", "Resize height", "settleMs", "integer", "Late dialog ms (max 10000)",
                        "view", "string", "changes(default)/full/none"),
                "action"));
        Map<String, Object> focusProps = selectorProps("Target component");
        focusProps.put("waitMs", waitProp());
        focusProps.put("view", viewProp());
        t.add(tool("swing_focus", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("focus", a, base),
                "Move keyboard focus to component.", focusProps, "selector"));
        Map<String, Object> selectionProps = selectorProps("JList, JTable or JTree");
        selectionProps.put("waitMs", waitProp());
        selectionProps.put("view", viewProp());
        t.add(tool("swing_selection", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.selection(a, base),
                "Select rows or clear (also trees).",
                with(selectionProps, "action", "string", "rows or clear",
                        "indices", "string", "Comma separated row indices"), "selector", "action"));
        t.add(tool("swing_action_status", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.exec("actionStatus", a, base),
                "Outcome of a status=pending action: RUNNING, DONE or FAILED (with code). Works while the UI is blocked.",
                props("id", "string", "actionId from the pending answer"), "id"));
        t.add(tool("swing_idle", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.exec("idle", a, base),
                "Wait until the EDT processed queued work.", props()));
        t.add(tool("swing_robot_click", Profile.ALL, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("robotClick", a, base),
                "Move the REAL mouse and click at a point of a window (coordinates as in a window screenshot). Use only "
                + "when there is no component to address, e.g. custom painted areas.",
                props("window", "string", "Window index or title:<text>", "x", "number", "X in the window content",
                        "y", "number", "Y in the window content",
                        "view", "string", "changes(default)/full/none"), "x", "y"));
        t.add(tool("swing_robot_drag", Profile.ALL, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("robotDrag", a, base),
                "Drag with the REAL mouse from one point of a window to another, e.g. drag and drop.",
                props("window", "string", "Window index or title:<text>", "x1", "number", "Start x", "y1", "number", "Start y",
                        "x2", "number", "End x", "y2", "number", "End y",
                        "view", "string", "changes(default)/full/none"), "x1", "y1", "x2", "y2"));
        t.add(tool("swing_exec", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.execGeneric(a, base),
                "Needs SWINGPILOT_EXEC=true. Run endpoint op, args in 'args': click, "
                + "drag, hover, setText, type, pressKey, hotkey, select, value, check, expand, focus, selectRows, clearSelection, "
                + "robotClick, robotDrag, tableCell, tableRows, tableClick, tableLookup, tableSelect, tableEdit, "
                + "tableSort, tableScroll, tree, tab, "
                + "menu, contextMenu, contextMenuItem, window, actionStatus, idle, springContext, springBeans, "
                + "openScreen, hotReload.",
                props("op", "string", "Operation name", "args", "object", "Operation arguments"), "op"));
        t.add(tool("swing_spring_beans", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/spring/beans",
                        ToolHandlers.pick(a, "filter", "limit", "includeSpring"), base)),
                "List Spring beans (name, type, scope); windows/panels marked open; filter, limit, includeSpring; no "
                + "bean created, no property values.",
                props("filter", "string", "Name or type filter",
                        "limit", "integer", "Max beans (default 200, max 2000)",
                        "includeSpring", "boolean", "Include Spring beans (default false)")));
        t.add(tool("swing_open_screen", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("openScreen", a, base),
                "Open window/panel by Spring bean or class (no-arg ctor); panel in new frame; reuses open screen; "
                + "returns window uid.",
                props("bean", "string", "Spring bean name",
                        "className", "string", "Class name (no-arg ctor)",
                        "view", "string", "changes(default)/full/none")));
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
        t.add(tool("swing_hot_reload", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.hotReload(a, base),
                "Reload classes from hotreloadFolders: method bodies in one step; structural changes need JetBrains "
                + "Runtime with -XX:+AllowEnhancedClassRedefinition (structuralChanges in swing_health); mode "
                + "automatic/never/all; needs hotreload=true; rejected structural changes offer restart via returnPlan "
                + "+ confirm=true (unsaved input is lost).",
                hotReload, "classes"));

        t.add(tool("swing_batch", Profile.CORE, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.batch(a),
                "Several tool calls in one request; each recorded; returns only the last action's view.",
                props("calls", "array", "List of {tool: string, args: object}"), "calls"));

        t.add(tool("swing_record_start", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Recorder.startRecording(a),
                "Record mutating tools and passing asserts as plan.",
                props("name", "string", "Plan name",
                        "returnPlan", "boolean", "Mark as a return plan (replay after restart)")));
        t.add(tool("swing_record_stop", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Recorder.stopRecording(a),
                "Stop recording; return or write plan JSON.",
                props("file", "string", "Plan file (optional)", "name", "string", "Plan name override",
                        "returnPlan", "boolean", "Mark as a return plan (replay after restart)")));
        t.add(tool("swing_replay", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Replayer.replay(a),
                "Replay plan; reports steps; stops at first failure.",
                props("file", "string", "Plan JSON file", "stopOnError", "boolean", "Default true",
                        "delayMs", "integer", "Delay between steps in ms",
                        "variables", "object", "Values for ${name} placeholders",
                        "retries", "integer", "Retries per step (default 0); uncertain writes never repeat",
                        "screenshotOnFailure", "boolean", "Save swingpilot/failure-step-N.png",
                        "junitReport", "string", "JUnit XML report path")));
        t.add(tool("swing_retry", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.retryTool(a),
                "Repeat read-only tool until success; writes need force=true.",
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
