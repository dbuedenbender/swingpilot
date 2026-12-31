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

    /** Definitions for {@code tools/list}: the tools of the active profile. */
    static List<Object> list() {
        List<Object> out = new ArrayList<>();
        for (Entry e : ENTRIES.values()) {
            if (enabled(e) && (execAllowed || !"swing_exec".equals(e.name))) {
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
                "Check whether the Swing app is running with the SwingPilot endpoint enabled. Returns Java version, "
                + "look and feel, window titles and app-specific notes/warnings. Call this first.", props()));
        t.add(tool("swing_list_windows", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/windows", a, base)),
                "List all showing windows (frames, dialogs, popups) with index, type, title, owner and bounds.", props()));

        Map<String, Object> tree = selectorProps("Only return the subtree of this component (optional)");
        tree.put("window", prop("string", "Window index or title:<text> (default: focused window)"));
        tree.put("full", prop("boolean", "Include Swing internals (root pane layers, scroll bars, combo box buttons)"));
        tree.put("maxDepth", prop("integer", "Maximum depth (default 50)"));
        tree.put("limit", prop("integer", "Maximum nodes (default 2000, max 20000); the result is marked truncated"));
        t.add(tool("swing_get_tree", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/tree", ToolHandlers.withSelector(a, "window", "full", "maxDepth", "limit"), base)),
                "Get the component tree of a window as JSON: type, name, text, value, items, selection, bounds and ref. "
                + "Tables, lists, combo boxes and trees show the texts their renderers display. Internals of Swing "
                + "components are left out unless full=true.", tree));
        t.add(tool("swing_get_view", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/view", ToolHandlers.pick(a, "window", "maxDepth", "limit"), base)),
                "Compact flat snapshot of the showing, interesting components (buttons, text fields, labels, lists, "
                + "tables, named components) with ref, label, state and value. Use this instead of the tree for large UIs.",
                props("window", "string", "Window index or title:<text> (default: focused window)",
                        "maxDepth", "integer", "Maximum depth (default 50)",
                        "limit", "integer", "Maximum components (default 200, max 500)")));
        t.add(tool("swing_get_node", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/node", ToolHandlers.withSelector(a), base)),
                "Get the current state of one component, including rows and columns of JTable, JList and JTree. "
                + "If the selector may match several components, call swing_find first.",
                selectorProps("Target component"), "selector"));

        Map<String, Object> find = selectorProps("Components to list");
        find.put("limit", prop("integer", "Max components to return (default 20, max 200)"));
        t.add(tool("swing_find", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> Results.text(EndpointClient.get("/matches", ToolHandlers.withSelector(a, "limit"), base)),
                "List all components matching a selector with count, type, name, text and ref. Use it to disambiguate "
                + "selectors and to check how many components exist.", find, "selector"));

        Map<String, Object> shot = selectorProps("Only this component (optional)");
        shot.put("window", prop("string", "Window index or title:<text> (default: focused window)"));
        shot.put("x", prop("number", "Optional crop X"));
        shot.put("y", prop("number", "Optional crop Y"));
        shot.put("width", prop("number", "Optional crop width"));
        shot.put("height", prop("number", "Optional crop height"));
        shot.put("mode", prop("string", "paint (default: the component paints itself, works for covered windows) "
                + "or robot (copy of the screen, for heavyweight AWT components)"));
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
                "Compare a screenshot with a baseline PNG (pixel diff with tolerance). Use it for "
                + "visual regression; passing checks are recorded and replayed.", diff, "baseline"));

        Map<String, Object> wait = selectorProps("Target component");
        wait.put("timeoutMs", prop("integer", "Default 5000, at most 120000"));
        stateProps(wait);
        t.add(tool("swing_wait_for", Profile.CORE, Kind.READ, RECORDED,
                (a, base) -> ToolHandlers.waitFor(a, base),
                "Wait until a component matches the selector and the optional state checks.", wait, "selector"));

        Map<String, Object> assertion = selectorProps("Target component");
        stateProps(assertion);
        t.add(tool("swing_assert", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> NodeAssert.assertNode(a),
                "Check a component's state: exists, text, value, count, visible, enabled, checked, selection, "
                + "rowCount, focus, progress, tooltip and accessible name. Passing assertions are recorded and replayed.",
                assertion, "selector"));
        t.add(tool("swing_wait_for_window", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.waitForWindow(a, base),
                "Wait until a window with a matching title exists.",
                props("title", "string", "Window title (contains, case-insensitive)", "timeoutMs", "integer", "Default 5000, at most 120000"),
                "title"));

        // ---- actions
        Map<String, Object> click = actionProps("Target component");
        click.put("clicks", prop("integer", "1 (default), 2 for a double click (e.g. to open a table row) or 3"));
        click.put("button", prop("string", "PRIMARY (default), SECONDARY or MIDDLE"));
        click.put("mode", prop("string", "fire (default: buttons and menu items via doClick) or mouse (synthetic mouse events)"));
        click.put("modifiers", prop("string", "CTRL, SHIFT, ALT, META (comma separated), e.g. CTRL for multi-select"));
        click.put("x", prop("integer", "Optional x inside the component for mouse clicks (default: center)"));
        click.put("y", prop("integer", "Optional y inside the component for mouse clicks (default: center)"));
        t.add(tool("swing_click", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("click", a, base),
                "Click a component. Buttons and menu items are fired with doClick; other components, double clicks, "
                + "secondary clicks and modifiers use synthetic mouse events. A click that opens a modal dialog returns "
                + "status=pending with 'dialogs' (title, message, buttons, defaultButton = what ENTER and accept press); answer the dialog before any other action. "
                + "Check the notes from swing_health "
                + "for buttons with real-world side effects before clicking.", click, "selector"));
        t.add(tool("swing_hover", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("hover", a, base),
                "Move the synthetic mouse over a component (MOUSE_ENTERED/MOUSE_MOVED), e.g. for rollover effects or tooltips.",
                selectorProps("Target component"), "selector"));

        Map<String, Object> setText = actionProps("Text field, text area, password field or editable combo box");
        setText.put("text", prop("string", "New text"));
        setText.put("commit", commitProp());
        setText.put("typed", prop("boolean", "Clear the field and type the text key by key, for fields that react only "
                + "to typed input (e.g. filters)"));
        setText.put("sensitive", prop("boolean", "Mark the text as a secret so a recording stores a ${password} variable instead"));
        t.add(tool("swing_set_text", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("setText", a, base),
                "Replace the text of a text component and send KEY_RELEASED, so key listeners that validate run. "
                + "Formatted fields commit the value; commit=enter (or true), tab or focus hands it to bindings that "
                + "write on Enter, on a real focus change or on focus loss; typed=true types it instead. "
                + "Text for password fields is not stored in recorded plans.",
                setText, "selector", "text"));
        Map<String, Object> type = actionProps("Text component");
        type.put("text", prop("string", "Text to type"));
        type.put("commit", commitProp());
        type.put("sensitive", prop("boolean", "Mark the text as a secret so a recording stores a ${password} variable instead"));
        t.add(tool("swing_type", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("type", a, base),
                "Type text character by character (KEY_PRESSED/KEY_TYPED/KEY_RELEASED) at the end of a text component. "
                + "commit=enter (or true), tab or focus hands the text to bindings that write on Enter, on a real "
                + "focus change or on focus loss.",
                type, "selector", "text"));

        Map<String, Object> key = selectorProps("Target component (optional, default: focus owner of the window)");
        key.put("key", prop("string", "Key name: ENTER, TAB, ESCAPE, F2, DELETE, UP, A, 7 ..."));
        key.put("modifiers", prop("string", "CTRL, SHIFT, ALT, META (comma separated)"));
        key.put("window", prop("string", "Window index or title:<text> whose focus owner gets the key"));
        key.put("settleMs", settleProp());
        t.add(tool("swing_press_key", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("pressKey", a, base),
                "Send a key press/release, optionally with modifiers. Without a selector the focus owner of the window "
                + "gets it, so ENTER (default button), ESCAPE, menu accelerators and mnemonics (ALT+letter) work as on "
                + "the keyboard.", key, "key"));
        t.add(tool("swing_hotkey", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("hotkey", a, base),
                "Send a key combination such as CTRL+S, CTRL+SHIFT+T or ALT+F4 to the focus owner.",
                with(props("keys", "string", "Key combination", "window", "string", "Window index or title:<text>"),
                        "settleMs", "integer", "Wait up to this long (ms) for a modal dialog that opens late; returns as soon as one is open"),
                "keys"));

        Map<String, Object> select = actionProps("JComboBox, JList, JTable, JTree or JTabbedPane");
        select.put("value", prop("string", "Item text as shown (table rows: 'cell | cell | cell'; trees: also 'Root > Child')"));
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
                "Set a check box or toggle button to checked or unchecked; it is clicked only when the state differs, so "
                + "its listeners fire.", checked, "selector", "checked"));
        Map<String, Object> expanded = actionProps("JTree");
        expanded.put("value", prop("string", "Item text or path 'Root > Child'"));
        expanded.put("index", prop("integer", "Visible row index"));
        expanded.put("expanded", prop("boolean", "true to expand (default), false to collapse"));
        t.add(tool("swing_set_expanded", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("expand", a, base),
                "Expand or collapse a tree item by text, path or visible row index; hidden parents are expanded first.",
                expanded, "selector"));

        Map<String, Object> menu = selectorProps("JMenuBar (optional, default: menu bar of the window)");
        menu.put("menu", prop("string", "Text of the top-level menu"));
        menu.put("item", prop("string", "Text of the menu item"));
        menu.put("path", prop("string", "Full path, e.g. File > Export > PDF"));
        menu.put("window", prop("string", "Window index or title:<text>"));
        menu.put("settleMs", settleProp());
        t.add(tool("swing_click_menu", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.clickMenu(a, base),
                "Fire a menu entry without opening the menus: pick the top-level menu and item by text, or use path "
                + "for submenus. A path that ends at a menu opens it.", menu));
        Map<String, Object> context = actionProps("Component whose context menu to open");
        context.put("item", prop("string", "Entry to fire, e.g. Copy or 'More > Detail' (optional: without it the "
                + "menu stays open and the result lists its items)"));
        t.add(tool("swing_context_menu", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.contextMenu(a, base),
                "Open the context menu of a component (its popup menu, or a secondary click for apps that open menus "
                + "in mouse listeners) and optionally fire an entry.", context, "selector"));

        Map<String, Object> table = selectorProps("JTable");
        table.put("action", prop("string", "cell (read), rows (read all rows), diff (compare with a snapshot), "
                + "edit, click (mouse click into a cell), lookup (open the lookup dialog of a cell editor with a "
                + "button), sort, select or scroll"));
        table.put("from", prop("integer", "First row for rows (default 0)"));
        table.put("to", prop("integer", "Last row for rows (default: last row)"));
        table.put("limit", prop("integer", "Maximum rows for rows (default 1000, max 5000)"));
        table.put("row", prop2("integer", "string", "Row index as shown (after sorting), or the row's content: "
                + "Column=Value, several joined by ';' (rendered text, exact; exactly one row must match)"));
        table.put("where", prop("string", "For rows: Column=Value[;Column=Value]; the answer lists the matching "
                + "row indices as 'matches'"));
        table.put("cells", prop("boolean", "For rows: also return each row as a list of cell texts ('cells')"));
        table.put("snapshot", prop("string", "For rows: keep the rows under this name; for diff: the snapshot to "
                + "compare with (default 'default')"));
        table.put("key", prop("string", "For diff: header of a column that identifies a row (e.g. a code), so moved "
                + "rows are matched; default: compare by index"));
        table.put("clicks", prop("integer", "For click: 1 (default), 2 or 3"));
        table.put("button", prop("string", "For click: PRIMARY (default), SECONDARY or MIDDLE"));
        table.put("buttonIndex", prop("integer", "For lookup: which button of the cell editor (default 0)"));
        table.put("rows", prop("string", "Several rows for select, e.g. 0,2"));
        table.put("column", prop("string", "Column header text, model column name or index"));
        table.put("value", prop("string", "New value for edit (check boxes: true/false)"));
        table.put("order", prop("string", "ASCENDING, DESCENDING or UNSORTED for sort"));
        table.put("settleMs", prop("integer", "For rows/diff: wait after each scroll step so the app can load the "
                + "chunk (default 300). For write actions: wait up to this long for a modal dialog that opens late "
                + "(default 0)"));
        t.add(tool("swing_table", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.table(a, base),
                "JTable operations: read a cell as rendered; read all rows (action=rows), which scrolls through "
                + "the table chunk by chunk so tables that load rows only when shown (database paging) come back "
                + "complete, then restores the scroll position; edit a cell through the table's cell editor (its "
                + "validation applies; the cell is clicked first so the row becomes the selected one, and combo box "
                + "editors pick the item by the text they show); click into a cell (double click with clicks=2; the "
                + "answer names an active editor with its uid); open the lookup dialog of a cell editor made of a "
                + "field and a button (action=lookup, answers pending with the dialog); sort by a column; select "
                + "rows or cells; scroll to a row. Rows can be addressed by content (row=Code=SP01), which survives "
                + "re-sorting. rows with snapshot=<name> keeps the rows, diff compares the current rows with it "
                + "(added, removed, changed cells; key=<column> matches moved rows). swing_get_node "
                + "shows only the first 100 rows and empty cells for rows that were never loaded.", table,
                "selector", "action"));
        t.add(tool("swing_tree", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("tree", a, base),
                "JTree operations: expand, collapse, expandAll, collapseAll or select.",
                with(selectorProps("JTree"), "action", "string", "expand, collapse, expandAll, collapseAll, select",
                        "value", "string", "Item text or path 'Root > Child'", "index", "integer", "Visible row index"),
                "selector", "action"));
        t.add(tool("swing_tab", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("tab", a, base),
                "Select a tab of a JTabbedPane by title or index.",
                with(selectorProps("JTabbedPane"), "action", "string", "select (default)",
                        "tab", "string", "Tab title", "index", "integer", "Tab index"), "selector"));
        t.add(tool("swing_window", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("window", a, base),
                "Window actions: focus, close (as the close button; disabled with SWINGPILOT_DANGEROUS=false), iconify, "
                + "restore, maximize, unmaximize, move, resize, accept (default button, e.g. OK of a dialog) and dismiss (ESCAPE). "
                + "close, accept and dismiss report stillOpen when the window remains visible.",
                props("window", "string", "Window index or title:<text>", "action", "string", "Window action",
                        "x", "integer", "X for move", "y", "integer", "Y for move", "width", "integer", "Width for resize",
                        "height", "integer", "Height for resize", "settleMs", "integer",
                        "Wait up to this long (ms) for a modal dialog that opens late; returns as soon as one is open"), "action"));
        t.add(tool("swing_focus", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("focus", a, base),
                "Move keyboard focus to a component.", selectorProps("Target component"), "selector"));
        t.add(tool("swing_selection", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.selection(a, base),
                "Selection in lists and tables: rows (several indices) or clear (also trees).",
                with(selectorProps("JList, JTable or JTree"), "action", "string", "rows or clear",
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
                "Disabled unless SWINGPILOT_EXEC=true. Run an endpoint operation directly, e.g. one whose tool the active profile hides. Operations: click, "
                + "hover, setText, type, pressKey, hotkey, select, value, check, expand, focus, selectRows, clearSelection, "
                + "robotClick, robotDrag, tableCell, tableRows, tableClick, tableLookup, tableSelect, tableEdit, "
                + "tableSort, tableScroll, tree, tab, "
                + "menu, contextMenu, contextMenuItem, window, actionStatus, idle. 'args' holds the parameters.",
                props("op", "string", "Operation name", "args", "object", "Operation arguments"), "op"));

        t.add(tool("swing_batch", Profile.CORE, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.batch(a),
                "Run several tool calls in one request, sequentially. 'calls' is a list of "
                + "{tool: string, args: object}; each call is executed like a normal tool call and recorded during recording.",
                props("calls", "array", "List of {tool, args} objects"), "calls"));

        t.add(tool("swing_record_start", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Recorder.startRecording(a),
                "Start recording a replayable plan. Captures mutating tools and passing swing_assert "
                + "calls; the port argument is not recorded.",
                props("name", "string", "Plan name (default: recording)")));
        t.add(tool("swing_record_stop", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> Recorder.stopRecording(a),
                "Stop recording and return the JSON plan, or write it to a file when 'file' is given.",
                props("file", "string", "Target JSON file (optional)", "name", "string", "Plan name override")));
        t.add(tool("swing_replay", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Replayer.replay(a),
                "Replay a recorded plan against the running app. Stops at the first failing step by default "
                + "and reports passed/failed steps. Supports ${variables}, per-step retries, failure screenshots and JUnit XML. "
                + "Also available as CLI: --replay plan.json.",
                props("file", "string", "Plan JSON file", "stopOnError", "boolean", "Default true",
                        "delayMs", "integer", "Delay between steps in ms (default 300)",
                        "variables", "object", "Values for ${name} placeholders",
                        "retries", "integer", "Retries per step (default 0); an action that may have run is never repeated",
                        "screenshotOnFailure", "boolean", "Save swingpilot/failure-step-N.png",
                        "junitReport", "string", "Optional JUnit XML report path")));
        t.add(tool("swing_retry", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.retryTool(a),
                "Call a read-only tool repeatedly until it succeeds or the attempt limit is reached. "
                + "Tools that change the UI are retried only with force=true, so a click cannot fire twice by accident.",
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
            return Results.toolError(ex.getMessage());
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
        properties.put("port", Map.of("type", "integer", "description", "Port of the target app on 127.0.0.1 (default from SWINGPILOT_URL)"));
        schema.put("properties", properties);
        if (required.length > 0) {
            schema.put("required", List.of(required));
        }
        Map<String, Object> annotations = new LinkedHashMap<>();
        annotations.put("readOnlyHint", kind == Kind.READ);
        annotations.put("destructiveHint", kind == Kind.WRITE);
        annotations.put("idempotentHint", kind == Kind.READ);
        annotations.put("openWorldHint", false);
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("name", name);
        t.put("description", description);
        t.put("inputSchema", schema);
        t.put("annotations", annotations);
        return new Entry(name, profile, kind, recorded, handler, t);
    }
}
