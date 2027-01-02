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

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.UIManager;
import javax.swing.text.JTextComponent;

/**
 * Answers modal dialogs by button role (ok, yes, no, cancel, open, save, close) or button text, in the language
 * of the look and feel. Input dialogs take {@code text}, file choosers take {@code path}; paths outside the
 * working directory need {@code swingpilot.dangerous=true}. The same request can answer the dialog an action
 * opens in one step.
 */
final class Dialogs {

    static final String[] ROLES = {"ok", "yes", "no", "cancel", "open", "save", "close"};
    private static final long POLL_MS = 20;
    private static final ThreadLocal<Plan> CURRENT = new ThreadLocal<>();

    private Dialogs() {
    }

    /** One dialog answer: a button role or text, optional input text and optional file chooser path. */
    static final class Plan {
        final String raw;
        final String role;
        final String text;
        final String pathRaw;
        final Path path;

        Plan(String raw, String text, String pathRaw) {
            this.raw = raw == null || raw.trim().isEmpty() ? null : raw.trim();
            this.role = roleOf(this.raw);
            this.text = text;
            this.pathRaw = pathRaw;
            this.path = pathRaw == null ? null : resolvePath(pathRaw);
        }
    }

    static Plan currentPlan() {
        return CURRENT.get();
    }

    static void setPlan(Plan plan) {
        if (plan == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(plan);
        }
    }

    static void clearPlan() {
        CURRENT.remove();
    }

    /** The dialog answer carried by an action tool request ({@code dialog=yes}, {@code dialog=Save}). */
    static Plan actionPlan(Map<String, String> p) {
        if (!Params.has(p, "dialog")) {
            return null;
        }
        return new Plan(p.get("dialog"), firstValue(p, "dialogText", "dialogInput"),
                firstValue(p, "dialogPath", "dialogFile"));
    }

    private static Plan commandPlan(Map<String, String> p) {
        return new Plan(firstValue(p, "button", "role", "dialog"),
                firstValue(p, "text", "value"),
                firstValue(p, "path", "file", "dialogPath"));
    }

    private static String firstValue(Map<String, String> p, String... names) {
        for (String name : names) {
            String value = p.get(name);
            if (value != null && !value.trim().isEmpty()) {
                return value;
            }
        }
        return null;
    }

    /** Checks the predicted dialog button against the deny list before the action starts. */
    static void precheck(Plan plan) {
        if (plan == null || plan.raw == null) {
            return;
        }
        List<String> texts = plan.role != null
                ? roleTexts(plan.role) : Collections.singletonList(plan.raw);
        DenyList.checkDeniedButton("dialog button '" + plan.raw + "'", texts);
    }

    static String roleOf(String raw) {
        if (raw == null) {
            return null;
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        for (String role : ROLES) {
            if (role.equals(lower)) {
                return role;
            }
        }
        return null;
    }

    /** Localized button texts of a role from the current look and feel and default locale. */
    static List<String> roleTexts(String role) {
        return roleTexts(role, Locale.getDefault());
    }

    /** Localized button texts of a role for the given locales, in order (dialog and component locale first). */
    static List<String> roleTexts(String role, Locale... locales) {
        List<String> out = new ArrayList<>();
        if (role == null) {
            return out;
        }
        for (Locale locale : locales) {
            if (locale == null) {
                continue;
            }
            for (String key : roleKeys(role)) {
                addText(out, UIManager.getString(key, locale));
            }
        }
        if (out.isEmpty()) {
            addText(out, fallbackRoleText(role));
        }
        return out;
    }

    private static String[] roleKeys(String role) {
        if ("ok".equals(role)) {
            return new String[]{"OptionPane.okButtonText"};
        }
        if ("yes".equals(role)) {
            return new String[]{"OptionPane.yesButtonText"};
        }
        if ("no".equals(role)) {
            return new String[]{"OptionPane.noButtonText"};
        }
        if ("cancel".equals(role)) {
            return new String[]{"OptionPane.cancelButtonText", "FileChooser.cancelButtonText"};
        }
        if ("open".equals(role)) {
            return new String[]{"FileChooser.openButtonText"};
        }
        if ("save".equals(role)) {
            return new String[]{"FileChooser.saveButtonText"};
        }
        if ("close".equals(role)) {
            return new String[]{"OptionPane.closeButtonText"};
        }
        return new String[0];
    }

    private static String fallbackRoleText(String role) {
        if ("ok".equals(role)) {
            return "OK";
        }
        if ("yes".equals(role)) {
            return "Yes";
        }
        if ("no".equals(role)) {
            return "No";
        }
        if ("cancel".equals(role)) {
            return "Cancel";
        }
        if ("open".equals(role)) {
            return "Open";
        }
        if ("save".equals(role)) {
            return "Save";
        }
        if ("close".equals(role)) {
            return "Close";
        }
        return role;
    }

    private static void addText(List<String> out, String text) {
        if (text == null) {
            return;
        }
        String trimmed = text.trim();
        if (!trimmed.isEmpty() && !out.contains(trimmed)) {
            out.add(trimmed);
        }
    }

    // ---------------------------------------------------------------- operation dialog

    /** The {@code dialog} operation: answers an open modal dialog. */
    static Map<String, Object> command(final Map<String, String> p) {
        final Plan plan = commandPlan(p);
        long waitMs = timeoutMs(p);
        long end = System.nanoTime() + waitMs * 1000000L;
        while (true) {
            Map<String, Object> info = Edt.query(new Callable<Map<String, Object>>() {
                @Override
                public Map<String, Object> call() {
                    Window w = findOpenDialog(p);
                    if (w == null) {
                        return null;
                    }
                    return answer(w, plan);
                }
            });
            if (info != null) {
                return attach(done(), info);
            }
            long left = millisUntil(end);
            if (left <= 0) {
                throw noOpenDialog(waitMs);
            }
            try {
                Thread.sleep(Math.min(POLL_MS, left));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new SwingPilotException(500, Codes.INTERRUPTED, "interrupted while waiting for a dialog");
            }
        }
    }

    private static long timeoutMs(Map<String, String> p) {
        String raw = p.get("timeoutMs");
        if (raw == null || raw.trim().isEmpty()) {
            raw = p.get("waitMs");
        }
        if (raw == null || raw.trim().isEmpty()) {
            return 0;
        }
        try {
            long value = Long.parseLong(raw.trim());
            return Math.max(0, Math.min(10000, value));
        } catch (NumberFormatException e) {
            throw new SwingPilotException(400, Codes.INVALID_NUMBER, "invalid timeout: " + raw);
        }
    }

    private static long millisUntil(long end) {
        return (end - System.nanoTime() + 999999) / 1000000;
    }

    private static SwingPilotException noOpenDialog(long waitMs) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (waitMs > 0) {
            details.put("waitedMs", Long.valueOf(waitMs));
        }
        details.put("hint", "Open the dialog first or answer it in the same call with dialog=<role or text> on the "
                + "action that opens it.");
        return new SwingPilotException(404, Codes.DIALOG_NOT_FOUND, "no modal dialog is open", details);
    }

    private static Window findOpenDialog(Map<String, String> p) {
        if (Params.has(p, "window")) {
            Window w = Selectors.window(p.get("window"));
            if (!(w instanceof Dialog)) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "window '" + p.get("window")
                        + "' is not a dialog");
            }
            return w;
        }
        if (Params.has(p, "selector")) {
            Component c = Selectors.find(p.get("selector"), p.get("within"), p.get("nth"));
            Window w = c instanceof Window ? (Window) c : javax.swing.SwingUtilities.getWindowAncestor(c);
            if (!(w instanceof Dialog)) {
                throw new SwingPilotException(400, Codes.INVALID_VALUE, "selector '" + p.get("selector")
                        + "' is not inside a dialog");
            }
            return w;
        }
        List<Window> windows = WindowInfo.showingWindows();
        for (int i = windows.size() - 1; i >= 0; i--) {
            Window w = windows.get(i);
            if (w instanceof Dialog && ((Dialog) w).isModal()) {
                return w;
            }
        }
        for (int i = windows.size() - 1; i >= 0; i--) {
            Window w = windows.get(i);
            if (w instanceof Dialog) {
                return w;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- action dialog handling

    /**
     * Answers the first modal dialog opened after {@code before}, on the EDT. Returns null when none is open
     * yet. Called by {@link Edt#interact} for action tools with a {@code dialog} argument.
     */
    static Map<String, Object> answerNewDialog(final Set<Window> before, final Plan plan) {
        return Edt.query(new Callable<Map<String, Object>>() {
            @Override
            public Map<String, Object> call() {
                List<Window> windows = WindowInfo.showingWindows();
                for (int i = windows.size() - 1; i >= 0; i--) {
                    Window w = windows.get(i);
                    if (w instanceof Dialog && ((Dialog) w).isModal()
                            && (before == null || !before.contains(w))) {
                        return answer(w, plan);
                    }
                }
                return null;
            }
        });
    }

    /** True when a modal dialog other than the windows in {@code before} is showing; runs on the EDT. */
    static boolean hasNewDialog(final Set<Window> before) {
        List<Window> windows = WindowInfo.showingWindows();
        for (int i = windows.size() - 1; i >= 0; i--) {
            Window w = windows.get(i);
            if (w instanceof Dialog && ((Dialog) w).isModal()
                    && (before == null || !before.contains(w))) {
                return true;
            }
        }
        return false;
    }

    /** Answers one showing dialog on the EDT and returns its title, message, buttons and the button pressed. */
    static Map<String, Object> answer(Window w, Plan plan) {
        Map<String, Object> info = WindowInfo.dialogInfo(w);
        List<Component> all = new ArrayList<>();
        collect(w, all, 0);
        JFileChooser chooser = findChooser(all);
        String raw = plan.raw;
        AbstractButton target = null;
        boolean closeFallback = false;
        if (raw == null) {
            if (plan.path != null) {
                if (chooser == null) {
                    throw errorWithDialog(400, Codes.UNSUPPORTED_ACTION,
                            "the dialog has no file chooser for path '" + plan.pathRaw + "'", info);
                }
                raw = chooser.getDialogType() == JFileChooser.SAVE_DIALOG ? "save" : "open";
            } else if (plan.text != null) {
                raw = "ok";
            } else {
                JButton def = defaultButton(w);
                if (def != null) {
                    DenyList.checkDenied("dialog button '" + buttonLabel(def) + "'", def);
                    target = def;
                } else {
                    raw = "ok";
                }
            }
        }
        if (target == null && raw != null) {
            String role = roleOf(raw);
            if (role != null) {
                target = findButtonByRole(all, role, w);
                if (target == null && "close".equals(role)) {
                    closeFallback = true;
                } else if (target == null) {
                    throw errorWithDialog(404, Codes.ITEM_NOT_FOUND,
                            "no '" + role + "' button in dialog '" + info.get("title") + "'"
                                    + " (looked for " + roleTexts(role) + "). Buttons: " + info.get("buttons"),
                            info);
                }
            } else {
                target = findButtonByText(all, raw);
                if (target == null) {
                    throw errorWithDialog(404, Codes.ITEM_NOT_FOUND,
                            "no button '" + raw + "' in dialog '" + info.get("title") + "'. Buttons: "
                                    + info.get("buttons"), info);
                }
            }
        }
        // The deny list is checked before the input or path changes the dialog and before any button is pressed.
        if (target != null) {
            DenyList.checkDenied("dialog button '" + buttonLabel(target) + "'", target);
        }
        if (plan.path != null) {
            if (chooser == null) {
                throw errorWithDialog(400, Codes.UNSUPPORTED_ACTION,
                        "the dialog has no file chooser for path '" + plan.pathRaw + "'", info);
            }
            setChooserPath(chooser, plan.path);
        }
        if (plan.text != null) {
            setInputText(all, plan.text, info);
        }
        if (closeFallback) {
            w.dispatchEvent(new WindowEvent(w, WindowEvent.WINDOW_CLOSING));
            if (w.isShowing() && w instanceof Dialog) {
                ((Dialog) w).dispose();
            }
            info.put("button", "close");
            info.put("stillOpen", Boolean.valueOf(w.isShowing()));
            return info;
        }
        Actions.requireEnabled(target);
        target.doClick(0);
        info.put("button", buttonLabel(target));
        info.put("stillOpen", Boolean.valueOf(w.isShowing()));
        return info;
    }

    private static SwingPilotException errorWithDialog(int status, String code, String message,
            Map<String, Object> info) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("title", info.get("title"));
        details.put("message", info.get("message"));
        details.put("buttons", info.get("buttons"));
        details.put("dialog", new LinkedHashMap<>(info));
        return new SwingPilotException(status, code, message, details);
    }

    private static JButton defaultButton(Window w) {
        if (!(w instanceof javax.swing.RootPaneContainer)) {
            return null;
        }
        return ((javax.swing.RootPaneContainer) w).getRootPane().getDefaultButton();
    }

    private static void collect(Component c, List<Component> out, int depth) {
        if (c == null || depth > 30 || !c.isVisible()) {
            return;
        }
        out.add(c);
        if (c instanceof Container && !(c instanceof JTextComponent)) {
            for (Component child : ((Container) c).getComponents()) {
                collect(child, out, depth + 1);
            }
        }
    }

    private static JFileChooser findChooser(List<Component> all) {
        for (Component c : all) {
            if (c instanceof JFileChooser && c.isVisible()) {
                return (JFileChooser) c;
            }
        }
        return null;
    }

    private static AbstractButton findButtonByRole(List<Component> all, String role, Window w) {
        for (Component c : all) {
            if (!(c instanceof AbstractButton) || !c.isVisible()) {
                continue;
            }
            AbstractButton b = (AbstractButton) c;
            List<String> texts = roleTexts(role, b.getLocale(), w.getLocale(), Locale.getDefault());
            for (String text : texts) {
                if (matchesButton(b, text)) {
                    return b;
                }
            }
        }
        return null;
    }

    private static AbstractButton findButtonByText(List<Component> all, String raw) {
        for (Component c : all) {
            if (c instanceof AbstractButton && c.isVisible() && matchesButton((AbstractButton) c, raw)) {
                return (AbstractButton) c;
            }
        }
        return null;
    }

    private static boolean matchesButton(AbstractButton b, String expected) {
        if (expected == null) {
            return false;
        }
        String text = b.getText();
        if (text != null) {
            if (VisibleText.matches(b, text, expected, false)) {
                return true;
            }
            String clean = stripMnemonic(VisibleText.of(b, text)).trim();
            if (clean.equalsIgnoreCase(expected.trim())) {
                return true;
            }
        }
        String command = b.getActionCommand();
        if (command != null && command.trim().equalsIgnoreCase(expected.trim())) {
            return true;
        }
        // icon-only buttons carry their meaning in the tooltip
        if ((text == null || text.trim().isEmpty()) && b.getToolTipText() != null
                && VisibleText.matches(b, b.getToolTipText(), expected, false)) {
            return true;
        }
        return false;
    }

    private static String stripMnemonic(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '&') {
                if (i + 1 < text.length() && text.charAt(i + 1) == '&') {
                    sb.append('&');
                    i++;
                }
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static String buttonLabel(AbstractButton b) {
        String text = b.getText();
        if (text == null || text.trim().isEmpty()) {
            text = b.getToolTipText();
        }
        return text == null ? "" : stripMnemonic(VisibleText.of(b, text)).trim();
    }

    private static void setInputText(List<Component> all, String text, Map<String, Object> info) {
        JTextComponent field = null;
        JComboBox<?> combo = null;
        for (Component c : all) {
            if (!c.isVisible() || !c.isEnabled()) {
                continue;
            }
            if (combo == null && c instanceof JComboBox) {
                combo = (JComboBox<?>) c;
            }
            if (field == null && c instanceof JTextComponent && ((JTextComponent) c).isEditable()) {
                field = (JTextComponent) c;
            }
        }
        if (field != null) {
            Actions.setText(field, text);
            return;
        }
        if (combo != null) {
            if (combo.isEditable()) {
                Component editor = combo.getEditor().getEditorComponent();
                if (editor instanceof JTextComponent && ((JTextComponent) editor).isEditable()) {
                    Actions.setText(editor, text);
                    return;
                }
            }
            Actions.select(combo, text, null);
            return;
        }
        throw errorWithDialog(400, Codes.UNSUPPORTED_ACTION,
                "the dialog has no input field for text", info);
    }

    private static void setChooserPath(JFileChooser chooser, Path path) {
        File file = path.toFile();
        File parent = file.getParentFile();
        if (parent != null && parent.isDirectory()) {
            chooser.setCurrentDirectory(parent);
        }
        chooser.setSelectedFile(file);
    }

    // ---------------------------------------------------------------- path policy

    static Path resolvePath(String raw) {
        Path cwd = FileDrag.workingDirectory();
        Path given;
        try {
            given = Paths.get(raw);
        } catch (InvalidPathException e) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE,
                    "invalid path '" + raw + "': " + e.getMessage());
        }
        Path absolute = given.isAbsolute() ? given.normalize() : cwd.resolve(given).normalize();
        Path real = realPath(absolute);
        if (!Policy.dangerousAllowed() && !real.startsWith(cwd)) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("executed", Boolean.FALSE);
            details.put("file", real.toString());
            details.put("workingDirectory", cwd.toString());
            details.put("hint", "Only paths inside the application working directory can be put into a file "
                    + "chooser unless the endpoint runs with swingpilot.dangerous=true.");
            throw new SwingPilotException(403, Codes.DANGEROUS_DISABLED, "path '" + real
                    + "' is outside the working directory " + cwd + " (swingpilot.dangerous=false)", details);
        }
        return real;
    }

    /** Resolves symbolic links for the part of the path that exists, like a save file may not exist yet. */
    private static Path realPath(Path absolute) {
        Path existing = absolute;
        List<Path> missing = new ArrayList<>();
        while (existing != null && !Files.exists(existing)) {
            Path name = existing.getFileName();
            if (name != null) {
                missing.add(0, name);
            }
            existing = existing.getParent();
        }
        if (existing == null) {
            return absolute;
        }
        try {
            Path real = existing.toRealPath();
            for (Path name : missing) {
                real = real.resolve(name.toString());
            }
            return real.normalize();
        } catch (IOException e) {
            throw new SwingPilotException(404, Codes.FILE_NOT_FOUND,
                    "cannot resolve path '" + absolute + "': " + e.getMessage());
        }
    }

    // ---------------------------------------------------------------- result shape

    private static Map<String, Object> done() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", "done");
        return m;
    }

    /** Adds the dialog's title, message, buttons and answered button to an action answer. */
    static Map<String, Object> attach(Map<String, Object> result, Map<String, Object> info) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (result != null) {
            out.putAll(result);
        }
        if (!out.containsKey("status")) {
            out.put("status", "done");
        }
        out.put("title", info.get("title"));
        out.put("message", info.get("message"));
        out.put("button", info.get("button"));
        if (info.get("buttons") != null) {
            out.put("buttons", info.get("buttons"));
        }
        if (info.get("defaultButton") != null) {
            out.put("defaultButton", info.get("defaultButton"));
        }
        if (info.get("stillOpen") != null) {
            out.put("stillOpen", info.get("stillOpen"));
        }
        out.put("dialog", new LinkedHashMap<>(info));
        return out;
    }
}
