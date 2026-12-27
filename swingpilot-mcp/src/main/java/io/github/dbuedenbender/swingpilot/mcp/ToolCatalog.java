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
        tree.put("window", prop("string", "Window index or title:<text> (default: focused window or open modal dialog)"));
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
                props("window", "string", "Window index or title:<text> (default: focused window or open modal dialog)",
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
        shot.put("window", prop("string", "Window index or title:<text> (default: focused window or open modal dialog)"));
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
                "Wait until a component matches the selector and the given state checks, polling every 200 ms; "
                + "exists=false waits until it is gone. An application that does not answer yet counts as not matching. "
                + "Returns PASS with the elapsed time, or a timeout error with the checks that still failed. Use it after "
                + "an action whose effect comes later; to check once use swing_assert, for a window or dialog use "
                + "swing_wait_for_window.", wait, "selector"));

        Map<String, Object> assertion = selectorProps("Target component");
        stateProps(assertion);
        t.add(tool("swing_assert", Profile.CORE, Kind.READ, NOT_RECORDED,
                (a, base) -> NodeAssert.assertNode(a),
                "Check a component's state: exists, text, value, count, visible, enabled, checked, selection, "
                + "rowCount, focus, progress, tooltip and accessible name. Passing assertions are recorded and replayed.",
                assertion, "selector"));
        t.add(tool("swing_wait_for_window", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.waitForWindow(a, base),
                "Wait until a window (frame or dialog) whose title contains the text is showing, polling every 200 ms. "
                + "Returns the window with index, type, title and bounds, or a timeout error with the last answer. Call it "
                + "first after starting an application: it keeps waiting while the endpoint is not reachable or the event "
                + "dispatch thread is busy (EDT_TIMEOUT), where other tools fail at once.",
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
                "Move the synthetic mouse over a component (MOUSE_ENTERED/MOUSE_MOVED), e.g. for rollover effects or "
                + "tooltips. The real mouse pointer stays where it is and nothing is clicked. To read a tooltip use "
                + "swing_get_node, which returns it without hovering.",
                actionProps("Target component"), "selector"));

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
        Map<String, Object> type = actionProps("Text component or editable combo box");
        type.put("text", prop("string", "Text to type, at most 10000 characters"));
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
                + "the keyboard. A recording does not store characters pressed in a password field: the plan types a "
                + "${variable} there instead.", key, "key"));
        t.add(tool("swing_hotkey", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("hotkey", a, base),
                "Send a key combination such as CTRL+S, CTRL+SHIFT+T or ALT+F4 to the focus owner.",
                with(props("keys", "string", "Key combination", "window", "string", "Window index or title:<text>"),
                        "settleMs", "integer", "Wait this long (ms) afterwards and report modal dialogs that opened late"),
                "keys"));

        Map<String, Object> select = actionProps("JComboBox, JList, JTable, JTree or JTabbedPane");
        select.put("value", prop("string", "Item text as shown (table rows: 'cell | cell | cell'; trees: also 'Root > Child')"));
        select.put("index", prop("integer", "Item, row or tab index"));
        t.add(tool("swing_select", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("select", a, base),
                "Select an item in a combo box, list, table, tree or a tab, by its visible text or index.", select, "selector"));
        Map<String, Object> value = actionProps("JSlider, JSpinner, JScrollBar, JComboBox, JColorChooser or text component");
        value.put("value", prop("string", "New value (spinner dates as 2026-11-27, colors as #rrggbb)"));
        t.add(tool("swing_set_value", Profile.CORE, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("value", a, base),
                "Set the value of a slider, spinner (number, list entry or date; values outside its range are rejected), "
                + "scroll bar, combo box or color chooser.", value,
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
        Map<String, Object> context = actionProps("Component whose context menu to open (optional with item: "
                + "then the entry is fired in the popup menu that is open now, e.g. after a click on a drop-down button)");
        context.put("item", prop("string", "Entry to fire, e.g. Copy or 'More > Detail' (optional: without it the "
                + "menu stays open and the result lists its items; menus that open late are waited for up to 2 s)"));
        t.add(tool("swing_context_menu", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.contextMenu(a, base),
                "Open the context menu of a component (its popup menu, or a secondary click for apps that open menus "
                + "in mouse listeners) and optionally fire an entry. With item but no selector it fires the entry in "
                + "the popup menu that is already open.", context));

        Map<String, Object> table = selectorProps("JTable");
        table.put("action", prop("string", "cell (read), rows (read all rows), diff (compare with a snapshot), "
                + "edit, click (mouse click into a cell), lookup (open the lookup dialog of a cell editor with a "
                + "button), sort, select or scroll"));
        table.put("from", prop("integer", "First row for rows (default 0)"));
        table.put("to", prop("integer", "Last row for rows (default: last row)"));
        table.put("limit", prop("integer", "Maximum rows for rows (default 1000, with snapshot 5000, max 5000)"));
        table.put("row", prop2("integer", "string", "Row index as shown (after sorting), or the row's content: "
                + "Column=Value, several joined by ';' (rendered text, exact; exactly one row must match)"));
        table.put("where", prop("string", "For rows: Column=Value[;Column=Value], searched in the whole table; "
                + "the answer lists the row indices as 'matches' (matchedBy=value: only the model value matched, no "
                + "shown text). matchesComplete=false means the time ran out: rows outside searchedRows can match too"));
        table.put("raw", prop("boolean", "Use model values instead of the shown text for the cells of rows and for "
                + "the conditions in where and row (default false)"));
        table.put("cells", prop("boolean", "For rows: also return each row as a list of cell texts ('cells')"));
        table.put("snapshot", prop("string", "For rows: keep the rows under this name; for diff: the snapshot to "
                + "compare with (default 'default')"));
        table.put("key", prop("string", "For diff: header of a column that identifies a row (e.g. a code), so moved "
                + "rows are matched; default: compare by index"));
        table.put("clicks", prop("integer", "For click: 1 (default), 2 or 3"));
        table.put("button", prop("string", "For click: PRIMARY (default), SECONDARY or MIDDLE"));
        table.put("modifiers", prop("string", "For click: held keys, e.g. CTRL (add a row) or SHIFT (extend the selection)"));
        table.put("buttonIndex", prop("integer", "For lookup: which button of the cell editor (default 0)"));
        table.put("rows", prop("string", "Several rows for select, e.g. 0,2"));
        table.put("column", prop("string", "Column header text, model column name or index"));
        table.put("value", prop("string", "New value for edit (check boxes: true/false)"));
        table.put("sensitive", prop("boolean", "For edit: mark the value as a secret so a recording stores a ${password} "
                + "variable instead"));
        table.put("order", prop("string", "ASCENDING, DESCENDING or UNSORTED for sort"));
        table.put("requireVisible", prop("boolean", "Write actions: fail when the table is not on screen"));
        table.put("requireEnabled", prop("boolean", "Write actions: fail when the table is disabled"));
        table.put("settleMs", prop("integer", "For rows: wait after each scroll step so the app can load the "
                + "chunk (default 300); diff reads with the value of its snapshot. For write actions: wait this long afterwards and report modal dialogs that "
                + "opened late (default 0)"));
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
                "Act on a JTree: expandAll and collapseAll work on the whole tree; expand, collapse and select work on "
                + "one item, found by value (its text, or a path) or by index (visible row). Collapsed parents of the item "
                + "are expanded first; an item that does not exist answers TREE_ITEM_NOT_FOUND. Use expandAll before "
                + "reading a tree with swing_get_tree. swing_select and swing_set_expanded do the same for one item.",
                with(actionProps("JTree"), "action", "string", "expand, collapse, expandAll, collapseAll, select",
                        "value", "string", "Item text or path 'Root > Child'", "index", "integer", "Visible row index"),
                "selector", "action"));
        t.add(tool("swing_tab", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("tab", a, base),
                "Show a tab of a JTabbedPane, found by its exact title or by index; index wins when both are given. A "
                + "wrong title answers TAB_NOT_FOUND and lists the tabs, a disabled tab answers NODE_DISABLED. Tabs "
                + "cannot be closed or moved with this tool; click the close button an application draws into the tab.",
                with(actionProps("JTabbedPane"), "action", "string", "select (default, the only action)",
                        "tab", "string", "Exact tab title", "index", "integer", "0-based tab index"), "selector"));
        t.add(tool("swing_window", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("window", a, base),
                "Window actions: focus, close (as the close button; only with SWINGPILOT_DANGEROUS=true), iconify, "
                + "restore, maximize, unmaximize, move, resize, accept (default button, e.g. OK of a dialog) and dismiss (ESCAPE). "
                + "close, accept and dismiss report stillOpen when the window remains visible. Without window, accept and "
                + "dismiss answer the open modal dialog. force=true closes without asking the application, so unsaved "
                + "changes are lost, and the application may end with its last window.",
                props("window", "string", "Window index or title:<text>", "action", "string", "Window action",
                        "force", "boolean", "Close without asking the application (action=close only)",
                        "x", "integer", "X for move", "y", "integer", "Y for move", "width", "integer", "Width for resize",
                        "height", "integer", "Height for resize", "settleMs", "integer",
                        "Wait this long (ms) afterwards and report modal dialogs that opened late"), "action"));
        t.add(tool("swing_focus", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("focus", a, base),
                "Request the keyboard focus for a component without clicking it, so no action fires and no selection "
                + "changes. Use it before swing_press_key or swing_hotkey, which act on the focus owner, or to leave a "
                + "field that validates on focus loss. The focus moves only when the window is active; check it with "
                + "swing_assert focused=true. swing_type focuses its field itself.",
                actionProps("Target component"), "selector"));
        t.add(tool("swing_selection", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.selection(a, base),
                "Set the selection by index: rows replaces the selection of a JList, JTable or JTree with the given "
                + "indices, all selects everything, clear empties it. A control in single-selection mode rejects several "
                + "indices with INVALID_VALUE. To select one item by its text use swing_select, a table row by its "
                + "content swing_table action=select.",
                with(actionProps("JList, JTable or JTree"), "action", "string", "rows, all or clear",
                        "indices", "string", "For rows: 0-based indices as shown, e.g. 0,2,5"), "selector", "action"));
        t.add(tool("swing_idle", Profile.STANDARD, Kind.READ, NOT_RECORDED,
                (a, base) -> ToolHandlers.exec("idle", a, base),
                "Wait until the event dispatch thread has processed the events queued so far; fails with EDT_TIMEOUT "
                + "after 10 s. It does not wait for background threads or timers of the application: use swing_wait_for "
                + "for a result that comes later.", props()));
        Map<String, Object> scroll = actionProps("Scroll pane, scroll bar or a component inside a scroll pane");
        scroll.put("amount", prop("integer", "Wheel notches, -1000 to 1000 (default 1); negative scrolls up or left"));
        scroll.put("orientation", prop("string", "vertical (default) or horizontal"));
        t.add(tool("swing_scroll", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("scroll", a, base),
                "Scroll the nearest scroll pane by wheel notches. The answer has the new position as 'scroll' (value, min, "
                + "max); value=max means the end. One notch is three units of the content: three rows of a table, but "
                + "only a few pixels in plain panels, so use swing_scroll_to when the row, component or position is "
                + "known. Selects nothing. Fails with NOT_SCROLLABLE when everything is visible already.",
                scroll, "selector"));
        Map<String, Object> scrollTo = actionProps("Component to bring into view, or with one of the other parameters "
                + "the JList, JTable, JTree, JScrollPane or JScrollBar to scroll");
        scrollTo.put("index", prop("integer", "Row to show in a JList, JTable or JTree"));
        scrollTo.put("row", prop2("integer", "string", "Same as index; for a JTable also Column=Value[;Column=Value]"));
        scrollTo.put("value", prop("string", "JList: item text; JTree: item text or path 'Root > Child'; JScrollBar: value"));
        scrollTo.put("target", prop("string", "JScrollPane: selector of the component inside it to show"));
        scrollTo.put("targetWithin", prop("string", "Search the target only inside the first match of this selector"));
        scrollTo.put("targetNth", prop("string", "0-based index of the target match or 'last'"));
        scrollTo.put("vvalue", prop("number", "JScrollPane: vertical position 0..1"));
        scrollTo.put("hvalue", prop("number", "JScrollPane: horizontal position 0..1"));
        t.add(tool("swing_scroll_to", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("scrollTo", a, base),
                "Scroll to something known. With only a selector, the component itself is brought into view; index, row or "
                + "value show a row of a list, table or tree; target, vvalue and hvalue scroll a JScrollPane. Selects "
                + "nothing. Use swing_scroll to scroll step by step.", scrollTo, "selector"));
        t.add(tool("swing_wheel", Profile.ALL, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("wheel", a, base),
                "Send real mouse wheel events to a component, e.g. for CTRL+wheel zoom or custom wheel listeners. To "
                + "scroll, prefer swing_scroll.",
                with(actionProps("Target component"), "amount", "integer",
                        "Wheel notches, -100 to 100; positive turns down, negative up",
                        "modifiers", "string", "CTRL, SHIFT, ALT, META (comma separated)"), "selector", "amount"));
        Map<String, Object> drag = actionProps("Component to press the mouse on");
        drag.put("target", prop("string", "Selector of the component to drag to (its center); or use dx/dy"));
        drag.put("targetWithin", prop("string", "Search the target only inside the first match of this selector"));
        drag.put("targetNth", prop("string", "0-based index of the target match or 'last'"));
        drag.put("dx", prop("integer", "Pixels to the right instead of a target (negative: left)"));
        drag.put("dy", prop("integer", "Pixels down instead of a target (negative: up)"));
        drag.put("x", prop("integer", "Start x inside the source component (default: center)"));
        drag.put("y", prop("integer", "Start y inside the source component (default: center)"));
        drag.put("steps", prop("integer", "Intermediate moves, 1 to 200 (default 10)"));
        drag.put("modifiers", prop("string", "CTRL, SHIFT, ALT, META (comma separated)"));
        t.add(tool("swing_drag", Profile.ALL, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("drag", a, base),
                "Drag with synthetic mouse events from a component to a target or by dx/dy, e.g. split pane dividers "
                + "(BasicSplitPaneDivider), column headers, sliders and custom painted items. The source gets all events. "
                + "Drag and drop of data between components (TransferHandler) needs the real mouse: swing_robot_drag.",
                drag, "selector"));
        t.add(tool("swing_popup", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("popup", a, base),
                "Open or close the drop-down of a JComboBox or JMenu without choosing an entry. The answer lists the "
                + "items, also those the app adds only when the drop-down opens. To choose use swing_select or "
                + "swing_click_menu.",
                with(actionProps("JComboBox or JMenu"), "action", "string", "open (default) or close"), "selector"));
        t.add(tool("swing_step", Profile.ALL, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("step", a, base),
                "Step a spinner, slider or scroll bar up or down like its arrow buttons; it stops at the end of the range. "
                + "To set a known value use swing_set_value.",
                with(actionProps("JSpinner, JSlider or JScrollBar"), "amount", "integer",
                        "Steps, -1000 to 1000 (default 1); negative steps down"), "selector"));
        Map<String, Object> text = actionProps("Text field, text area or editable combo box");
        text.put("action", prop("string", "clear, append, selectAll, selectRange, caret, replace, copy, cut or paste"));
        text.put("value", prop("string", "Text for append and replace"));
        text.put("start", prop("integer", "0-based offset for selectRange, caret and replace (default 0)"));
        text.put("end", prop("integer", "End offset, exclusive, for selectRange and replace (default: end of the text)"));
        text.put("sensitive", prop("boolean", "Mark the value as a secret so a recording stores a ${password} variable instead"));
        t.add(tool("swing_text", Profile.STANDARD, Kind.WRITE, RECORDED,
                (a, base) -> ToolHandlers.exec("textAction", a, base),
                "Edit or select part of a text: clear, append, replace a range, select, move the caret, or copy, cut and "
                + "paste through the system clipboard (copy and cut overwrite it). Sends KEY_RELEASED afterwards. "
                + "Password fields refuse copy and cut. To replace the whole text use swing_set_text, to type swing_type.",
                text, "selector", "action"));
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
                + "hover, setText, type, pressKey, hotkey, select, value, check, expand, focus, selectRows, selectAll, clearSelection, "
                + "robotClick, robotDrag, tableCell, tableRows, tableClick, tableLookup, tableSelect, tableEdit, "
                + "tableSort, tableScroll, tree, tab, "
                + "menu, contextMenu, contextMenuItem, scroll, scrollTo, wheel, drag, popup, step, textAction, window, idle. 'args' holds the parameters.",
                props("op", "string", "Operation name", "args", "object", "Operation arguments"), "op"));

        t.add(tool("swing_batch", Profile.CORE, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.batch(a),
                "Run several tool calls in one request, in order. 'calls' is a list of {tool: string, args: object}; "
                + "each call runs like a normal tool call, takes the port of the batch when it has none, and is recorded "
                + "during a recording. The batch continues after a failed call; the summary lists ok or FAIL with the "
                + "error for each call, not the answers of the calls that passed, and the result is an error when at "
                + "least one failed. swing_batch cannot be nested. Call the tools one by one when a later call depends "
                + "on an answer or must not run after a failure.",
                props("calls", "array", "List of {tool, args} objects"), "calls"));

        t.add(tool("swing_record_start", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> RecordingSession.start(a, base),
                "Start recording a replayable plan. Captures mutating tools and passing swing_assert "
                + "calls; the port argument is not recorded. With source=user the application records what the person "
                + "using it does (clicks, typed text, selections, menus) instead of your tool calls; tell that person first. "
                + "Not available on read-only endpoints or with swingpilot.recorder=false.",
                props("name", "string", "Plan name (default: recording)",
                        "source", "string", "agent (default): record your tool calls; user: record the person's input")));
        t.add(tool("swing_record_stop", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> RecordingSession.stop(a, base),
                "Stop recording and return the JSON plan, or write it to a file when 'file' is given. "
                + "If the file cannot be written, the recording is kept and the call can be repeated.",
                props("file", "string", "Target JSON file (optional)", "name", "string", "Plan name override")));
        t.add(tool("swing_record_pause", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> RecordingSession.pause(a, base),
                "Pause the active recording; nothing is captured until swing_record_resume.", props()));
        t.add(tool("swing_record_resume", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> RecordingSession.resume(a, base),
                "Continue a paused recording.", props()));
        t.add(tool("swing_record_discard", Profile.STANDARD, Kind.LOCAL, NOT_RECORDED,
                (a, base) -> RecordingSession.discard(a, base),
                "End the active recording and drop its steps without a plan.", props()));
        t.add(tool("swing_replay", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> Replayer.replay(a),
                "Replay a recorded plan against the running app. Stops at the first failing step by default "
                + "and reports passed/failed steps. Supports ${variables}, per-step retries, failure screenshots and JUnit XML. "
                + "Also available as CLI: --replay plan.json.",
                props("file", "string", "Plan JSON file", "stopOnError", "boolean", "Default true",
                        "delayMs", "integer", "Delay between steps in ms (default 300)",
                        "variables", "object", "Values for ${name} placeholders",
                        "retries", "integer", "Retries per step (default 0); a step that changes the UI "
                                + "is retried only after errors that prove it did not start",
                        "screenshotOnFailure", "boolean", "Save swingpilot/failure-step-N.png",
                        "junitReport", "string", "Optional JUnit XML report path",
                        "dryRun", "boolean", "Only check the plan and its variables; nothing is sent to the app",
                        "listSteps", "boolean", "Only list the steps (tool and selector); nothing is sent to the app")));
        t.add(tool("swing_retry", Profile.STANDARD, Kind.WRITE, NOT_RECORDED,
                (a, base) -> ToolHandlers.retryTool(a),
                "Call a tool repeatedly until it succeeds or the attempt limit is reached. A tool that changes the UI is "
                + "retried only after errors that prove the action did not start (NODE_NOT_FOUND, NODE_AMBIGUOUS, "
                + "NODE_DISABLED, app not reachable ...), so a click cannot fire twice by accident; force=true retries "
                + "after every error.",
                props("tool", "string", "Tool name", "args", "object", "Tool arguments",
                        "attempts", "integer", "Maximum attempts, default 3",
                        "delayMs", "integer", "Delay between attempts, default 300",
                        "force", "boolean", "Also retry after errors that leave open whether the action ran (default false)"),
                "tool"));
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
        Map<String, Object> args = new LinkedHashMap<>(a);
        String invalid = convertBooleans(e, args);
        if (invalid != null) {
            return Results.toolError(invalid);
        }
        try {
            return e.handler.call(args, base);
        } catch (ToolError ex) {
            return Results.toolError(ex.getMessage());
        } catch (Json.ParseException ex) {
            return Results.toolError("Invalid JSON: " + ex.getMessage());
        } catch (ConnectException ex) {
            return Results.toolError("Cannot reach the app at " + base + ". Start it with the SwingPilot endpoint enabled "
                    + "(-Dswingpilot.port=<port> or -javaagent:swingpilot-agent.jar=port=<port>).");
        } catch (HttpFailure ex) {
            return Results.toolError(ex.getMessage());
        } catch (IOException ex) {
            return Results.toolError("I/O error talking to " + base + ": " + ex);
        }
    }

    /** Where the schema says boolean, turns the texts true and false into booleans; returns an error for the rest. */
    private static String convertBooleans(Entry e, Map<String, Object> a) {
        Map<String, Object> properties = Results.asMap(Results.asMap(e.definition.get("inputSchema")).get("properties"));
        for (Map.Entry<String, Object> p : properties.entrySet()) {
            Object value = a.get(p.getKey());
            if (value != null && !(value instanceof Boolean) && "boolean".equals(Results.asMap(p.getValue()).get("type"))) {
                Boolean converted = Results.bool(value);
                if (converted == null) {
                    return "INVALID_VALUE: parameter '" + p.getKey() + "' must be true or false, not '" + value + "'";
                }
                a.put(p.getKey(), converted);
            }
        }
        return null;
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
