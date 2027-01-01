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
                "List running Java apps: pid, main class or jar, Java version, agent status, port, attachable. "
                + "No command line arguments; own process hidden.", props()));
        t.add(tool("swing_connect_app", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(AppConnector.connect(a))),
                "Attach SwingPilot to an open Java process by pid and use it for calls without a port; direct if an "
                + "agent already runs; never implicit.",
                props("pid", "integer", "Process ID from swing_list_apps"), "pid"));
        t.add(tool("swing_launch_app", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(ProcessTools.launch(a))),
                "Launch a command (java -jar, script, Maven, Gradle) with workingDir/javaVersion, attach agent; "
                + "failure shows last output.",
                props("command", "string", "Command to run", "workingDir", "string", "Working directory",
                        "javaVersion", "string", "Java home, java executable or version"), "command"));
        t.add(tool("swing_stop_app", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Results.text(Json.write(ProcessTools.stop(a))),
                "Stop a registered app (pid or connected); normal exit first; refuses non-agent processes.",
                props("pid", "integer", "Process ID (default: connected app)")));

        Map<String, Object> tree = selectorProps("Only the subtree of this component (optional)");
        tree.put("window", prop("string", "Window index or title:<text> (default: focused)"));
        tree.put("full", prop("boolean", "Include Swing internals (layers, scroll bars, combo box buttons)"));
        tree.put("maxDepth", prop("integer", "Maximum depth (default 50)"));
        tree.put("limit", prop("integer", "Maximum nodes (default 2000, max 20000); the result is marked truncated"));
        t.add(tool("swing_get_tree", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/tree", ToolHandlers.withSelector(a, "window", "full", "maxDepth", "limit"), base)),
                "Component tree as JSON: type, name, text, value, items, selection, bounds and ref; prefer "
                + "swing_get_view for large UIs.", tree));
        t.add(tool("swing_get_view", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/view", ToolHandlers.pick(a, "window", "maxDepth", "limit"), base)),
                "Compact flat list of the showing components with ref, label, state and value; prefer it to the "
                + "tree for large UIs.",
                props("window", "string", "Window index or title:<text> (default: focused)",
                        "maxDepth", "integer", "Maximum depth (default 50)",
                        "limit", "integer", "Maximum components (default 200, max 500)")));
        t.add(tool("swing_get_node", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/node", ToolHandlers.withSelector(a), base)),
                "Current state of one component, including rows and columns of JTable, JList and JTree. If the selector "
                + "may match several components, call swing_find first.",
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
                "Take a PNG screenshot of a window or a single component, optionally cropped to a region.", shot));

        Map<String, Object> diff = selectorProps("Only this component (optional)");
        diff.put("window", prop("string", "Window index or title:<text>"));
        diff.put("baseline", prop("string", "Path to the baseline PNG (created if missing or update=true)"));
        diff.put("tolerance", prop("number", "Allowed fraction of differing pixels, default 0.01"));
        diff.put("update", prop("boolean", "Write the current screenshot as the new baseline"));
        diff.put("saveDiff", prop("string", "Optional path for a red/black diff PNG"));
        t.add(tool("swing_screenshot_diff", Profile.STANDARD, Kind.LOCAL, RECORDED,
                (a, base) -> ToolHandlers.screenshotDiff(a, base),
                "Compare a screenshot with a baseline PNG. Passing checks are recorded and replayed.",
                diff, "baseline"));

        Map<String, Object> wait = selectorProps("Target component");
        wait.put("timeoutMs", prop("integer", "Default 5000, at most 120000"));
        stateProps(wait);
        t.add(tool("swing_wait_for", Profile.CORE, Kind.READ, RECORDED,
                (a, base) -> ToolHandlers.waitFor(a, base),
                "Wait until a component matches the selector and the expected state given in the arguments.", wait, "selector"));

        Map<String, Object> assertion = selectorProps("Target component");
        stateProps(assertion);
        t.add(tool("swing_assert", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> NodeAssert.assertNode(a),
                "Check a component's state; give the expected values as arguments. Passing assertions are recorded and "
                + "replayed.",
                assertion, "selector"));
        t.add(tool("swing_wait_for_window", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.waitForWindow(a, base),
                "Wait until a window with a matching title exists.",
                props("title", "string", "Window title (contains, case-insensitive)", "timeoutMs", "integer", "Default 5000, at most 120000"),
                "title"));

        // ---- actions
        Map<String, Object> click = actionProps("Target component");
        click.put("clicks", prop("integer", "1 (default), 2 (double click, e.g. opens a table row) or 3"));
        click.put("button", prop("string", "PRIMARY (default), SECONDARY or MIDDLE"));
        click.put("mode", prop("string", "fire (default doClick), mouse (synthetic), user (window point)"));
        click.put("modifiers", prop("string", "CTRL, SHIFT, ALT, META (comma separated), e.g. CTRL for multi-select"));
        click.put("x", prop("integer", "Mouse click X in the component (default: center)"));
        click.put("y", prop("integer", "Mouse click Y in the component (default: center)"));
        t.add(tool("swing_click", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("click", a, base),
                "Click a component; mode=user clicks like a real mouse, focuses first (FOCUS_REJECTED). "
                + "Check swing_health for buttons with real-world side effects. A modal dialog returns "
                + "status=pending with 'dialogs' (defaultButton = what ENTER/accept press); answer it first.",
                click, "selector"));
        Map<String, Object> hover = selectorProps("Target component");
        hover.put("mode", prop("string", "mouse (default) or user (window point)"));
        hover.put("waitMs", waitProp());
        t.add(tool("swing_hover", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("hover", a, base),
                "Move the mouse over a component, e.g. for rollover effects or tooltips.",
                hover, "selector"));

        Map<String, Object> setText = actionProps("Text field, text area, password field or editable combo box");
        setText.put("text", prop("string", "New text"));
        setText.put("commit", commitProp());
        setText.put("typed", prop("boolean", "Clear the field and type the text key by key, for fields that react only "
                + "to typed input"));
        setText.put("sensitive", prop("boolean", "Secret text; a recording stores ${password} and exception reports mask it"));
        t.add(tool("swing_set_text", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("setText", a, base),
                "Replace the text of a text component and send KEY_RELEASED, so key listeners that validate run. Use "
                + "commit for apps that take the value on Enter or focus loss. Password text is not stored in plans.",
                setText, "selector", "text"));
        Map<String, Object> type = actionProps("Text component");
        type.put("text", prop("string", "Text to type"));
        type.put("commit", commitProp());
        type.put("sensitive", prop("boolean", "Secret text; a recording stores ${password} and exception reports mask it"));
        t.add(tool("swing_type", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("type", a, base),
                "Type text key by key at the end of a text component. Use commit for apps that take the value only on "
                + "Enter or focus loss.",
                type, "selector", "text"));

        Map<String, Object> key = selectorProps("Component that gets the key (optional)");
        key.put("key", prop("string", "Key name: ENTER, TAB, ESCAPE, F2, DELETE, UP, A, 7 ..."));
        key.put("modifiers", prop("string", "CTRL, SHIFT, ALT, META (comma separated)"));
        key.put("window", prop("string", "Window index or title:<text> whose focus owner gets the key"));
        key.put("waitMs", waitProp());
        key.put("settleMs", settleProp());
        t.add(tool("swing_press_key", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("pressKey", a, base),
                "Press a key, optionally with modifiers. Without a selector the window's focus owner gets it, so "
                + "ENTER, ESCAPE, accelerators and mnemonics (ALT+letter) work.", key, "key"));
        t.add(tool("swing_hotkey", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("hotkey", a, base),
                "Send a key combination such as CTRL+S, CTRL+SHIFT+T or ALT+F4 to the focus owner.",
                with(with(props("keys", "string", "Key combination", "window", "string", "Window index or title:<text>"),
                        "settleMs", "integer", "Late-dialog wait ms (max 10000, default 0)"),
                        "waitMs", "integer", "Ready wait ms (default 2000)"),
                "keys"));

        Map<String, Object> select = actionProps("JComboBox, JList, JTable, JTree or JTabbedPane");
        select.put("value", prop("string", "Item text as shown (table rows: 'cell | cell'; trees: also 'Root > Child')"));
        select.put("index", prop("integer", "Item, row or tab index"));
        t.add(tool("swing_select", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("select", a, base),
                "Select an item in a combo box, list, table, tree or a tab, by its visible text or index.", select, "selector"));
        Map<String, Object> value = actionProps("JSlider, JSpinner, JScrollBar, JComboBox or text component");
        value.put("value", prop("string", "New value (spinner dates as 2026-11-27)"));
        t.add(tool("swing_set_value", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("value", a, base),
                "Set the value of a slider, spinner (number, list entry or date), scroll bar or combo box.", value,
                "selector", "value"));
        Map<String, Object> checked = actionProps("Check box, radio button, toggle button or check box menu item");
        checked.put("checked", prop("boolean", "Desired state"));
        t.add(tool("swing_set_checked", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("check", a, base),
                "Check or uncheck a check box or toggle button; it is clicked only when the state differs.", checked, "selector", "checked"));
        Map<String, Object> expanded = actionProps("JTree");
        expanded.put("value", prop("string", "Item text or path 'Root > Child'"));
        expanded.put("index", prop("integer", "Visible row index"));
        expanded.put("expanded", prop("boolean", "true to expand (default), false to collapse"));
        t.add(tool("swing_set_expanded", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("expand", a, base),
                "Expand or collapse a tree item; hidden parents are expanded first.",
                expanded, "selector"));

        Map<String, Object> menu = selectorProps("JMenuBar (optional, default: menu bar of the window)");
        menu.put("menu", prop("string", "Text of the top-level menu"));
        menu.put("item", prop("string", "Text of the menu item"));
        menu.put("path", prop("string", "Full path, e.g. File > Export > PDF"));
        menu.put("window", prop("string", "Window index or title:<text>"));
        menu.put("waitMs", waitProp());
        menu.put("settleMs", settleProp());
        t.add(tool("swing_click_menu", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.clickMenu(a, base),
                "Fire a menu entry by menu/item text or path for submenus; a path ending at a menu opens it.", menu));
        Map<String, Object> context = actionProps("Component whose context menu to open");
        context.put("item", prop("string", "Entry to fire, e.g. Copy or 'More > Detail'; without it the menu stays open "
                + "and the result lists its items"));
        t.add(tool("swing_context_menu", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.contextMenu(a, base),
                "Open a component's context menu and optionally fire an entry.", context, "selector"));

        Map<String, Object> table = selectorProps("JTable");
        table.put("action", prop("string", "cell, rows, diff, edit, click, lookup, sort, select or scroll"));
        table.put("from", prop("integer", "rows: first row (default 0)"));
        table.put("to", prop("integer", "rows: last row (default: the last one)"));
        table.put("limit", prop("integer", "rows: maximum (default 1000, max 5000)"));
        table.put("row", prop2("integer", "string", "Row index as shown, or its content: Column=Value, several joined by "
                + "';' (rendered text, exact; exactly one row must match)"));
        table.put("where", prop("string", "rows: Column=Value[;Column=Value]; the answer lists matching row indices as "
                + "'matches'"));
        table.put("cells", prop("boolean", "rows: also return each row as a list of cell texts"));
        table.put("snapshot", prop("string", "rows: keep the rows under this name; diff: compare with it (default "
                + "'default')"));
        table.put("key", prop("string", "diff: header of a column that identifies a row, so moved rows are matched "
                + "(default: compare by index)"));
        table.put("clicks", prop("integer", "click: 1 (default), 2 or 3"));
        table.put("button", prop("string", "click: PRIMARY (default), SECONDARY or MIDDLE"));
        table.put("buttonIndex", prop("integer", "lookup: which button of the cell editor (default 0)"));
        table.put("rows", prop("string", "select: several rows, e.g. 0,2"));
        table.put("column", prop("string", "Column header text, model column name or index"));
        table.put("value", prop("string", "edit: new value (check boxes: true/false)"));
        table.put("order", prop("string", "sort: ASCENDING (default), DESCENDING or UNSORTED"));
        table.put("waitMs", waitProp());
        table.put("settleMs", prop("integer", "rows, diff: wait after each scroll step (default 300); writes: "
                + "late-dialog wait ms (default 0)"));
        t.add(tool("swing_table", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.table(a, base),
                "Work with a JTable: cell, rows, edit, click, lookup, sort, select, scroll, snapshot, diff; rows by "
                + "content (row=Code=SP01).", table,
                "selector", "action"));
        Map<String, Object> treeProps = selectorProps("JTree");
        treeProps.put("waitMs", waitProp());
        t.add(tool("swing_tree", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("tree", a, base),
                "Expand, collapse or select items of a JTree.",
                with(treeProps, "action", "string", "expand, collapse, expandAll, collapseAll, select",
                        "value", "string", "Item text or path 'Root > Child'", "index", "integer", "Visible row index"),
                "selector", "action"));
        Map<String, Object> tabProps = selectorProps("JTabbedPane");
        tabProps.put("waitMs", waitProp());
        t.add(tool("swing_tab", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("tab", a, base),
                "Select a tab of a JTabbedPane by title or index.",
                with(tabProps, "action", "string", "select (default)",
                        "tab", "string", "Tab title", "index", "integer", "Tab index"), "selector"));
        t.add(tool("swing_window", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("window", a, base),
                "Window actions: focus, close (disabled with SWINGPILOT_DANGEROUS=false), iconify, restore, maximize, "
                + "unmaximize, move, resize, accept (default button) and dismiss (ESCAPE); reports stillOpen.",
                props("window", "string", "Window index or title:<text>", "action", "string", "Window action",
                        "x", "integer", "X for move", "y", "integer", "Y for move", "width", "integer", "Width for resize",
                        "height", "integer", "Height for resize", "settleMs", "integer",
                        "Late-dialog wait ms (max 10000, default 0)"), "action"));
        Map<String, Object> focusProps = selectorProps("Target component");
        focusProps.put("waitMs", waitProp());
        t.add(tool("swing_focus", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("focus", a, base),
                "Move keyboard focus to a component.", focusProps, "selector"));
        Map<String, Object> selectionProps = selectorProps("JList, JTable or JTree");
        selectionProps.put("waitMs", waitProp());
        t.add(tool("swing_selection", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.selection(a, base),
                "Select rows in lists/tables or clear (also trees).",
                with(selectionProps, "action", "string", "rows or clear",
                        "indices", "string", "Comma separated indices for rows"), "selector", "action"));
        t.add(tool("swing_action_status", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.exec("actionStatus", a, base),
                "What became of an action that answered status=pending: state RUNNING, DONE (with a short result) or "
                + "FAILED (with the error code). Use it instead of repeating the action. Works while the UI is blocked.",
                props("id", "string", "actionId from the pending answer"), "id"));
        t.add(tool("swing_idle", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.exec("idle", a, base),
                "Wait until the event dispatch thread has processed the work queued so far.", props()));
        t.add(tool("swing_robot_click", Profile.ALL, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("robotClick", a, base),
                "Move the REAL mouse and click at a point of a window (coordinates as in a window screenshot). Use only "
                + "when there is no component to address, e.g. custom painted areas.",
                props("window", "string", "Window index or title:<text>", "x", "number", "X in the window content",
                        "y", "number", "Y in the window content"), "x", "y"));
        t.add(tool("swing_robot_drag", Profile.ALL, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("robotDrag", a, base),
                "Drag with the REAL mouse from one point of a window to another, e.g. drag and drop.",
                props("window", "string", "Window index or title:<text>", "x1", "number", "Start x", "y1", "number", "Start y",
                        "x2", "number", "End x", "y2", "number", "End y"), "x1", "y1", "x2", "y2"));
        t.add(tool("swing_exec", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.execGeneric(a, base),
                "Disabled unless SWINGPILOT_EXEC=true. Run an endpoint operation directly, with its parameters in 'args': click, "
                + "hover, setText, type, pressKey, hotkey, select, value, check, expand, focus, selectRows, clearSelection, "
                + "robotClick, robotDrag, tableCell, tableRows, tableClick, tableLookup, tableSelect, tableEdit, "
                + "tableSort, tableScroll, tree, tab, "
                + "menu, contextMenu, contextMenuItem, window, actionStatus, idle.",
                props("op", "string", "Operation name", "args", "object", "Operation arguments"), "op"));

        t.add(tool("swing_batch", Profile.CORE, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.batch(a),
                "Run several tool calls in one request, one after the other; each is recorded like a normal call.",
                props("calls", "array", "List of {tool: string, args: object}"), "calls"));

        t.add(tool("swing_record_start", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Recorder.startRecording(a),
                "Start recording mutating tools and passing swing_assert calls as a replayable plan.",
                props("name", "string", "Plan name (default: recording)")));
        t.add(tool("swing_record_stop", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Recorder.stopRecording(a),
                "Stop recording and return the JSON plan, or write it to a file when 'file' is given.",
                props("file", "string", "Target JSON file (optional)", "name", "string", "Plan name override")));
        t.add(tool("swing_replay", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Replayer.replay(a),
                "Replay a recorded plan and report passed/failed steps; stops at the first failure by default.",
                props("file", "string", "Plan JSON file", "stopOnError", "boolean", "Default true",
                        "delayMs", "integer", "Delay between steps in ms (default 300)",
                        "variables", "object", "Values for ${name} placeholders",
                        "retries", "integer", "Retries per step (default 0); an action that may have run is never repeated",
                        "screenshotOnFailure", "boolean", "Save swingpilot/failure-step-N.png",
                        "junitReport", "string", "Optional JUnit XML report path")));
        t.add(tool("swing_retry", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.retryTool(a),
                "Repeat a read-only tool until it succeeds; UI-changing tools only with force=true.",
                props("tool", "string", "Tool name", "args", "object", "Tool arguments",
                        "attempts", "integer", "Maximum attempts, default 3",
                        "delayMs", "integer", "Delay between attempts, default 300",
                        "force", "boolean", "Also retry a tool that changes the UI (default false)"), "tool"));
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
