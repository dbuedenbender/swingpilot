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

import io.github.dbuedenbender.swingpilot.RecorderLog.Step;
import io.github.dbuedenbender.swingpilot.RecorderSelector.Target;

import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.KeyStroke;
import javax.swing.text.DefaultEditorKit;
import javax.swing.text.JTextComponent;

/** Turns typing into one step per edit: only the text before and after counts. */
final class RecorderText {

    static final int MAX_LENGTH = 100000;
    private static final KeyStroke ENTER = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);

    private final UserRecorder recorder;
    private Edit edit;
    private Step lastStep;
    private Component lastField;
    /** Digests of the texts at a pause, and of the fields that changed until the recording resumed. */
    private Map<JTextComponent, String> atPause;
    private final Map<JTextComponent, String> changedInPause = new WeakHashMap<>();

    /** The open edit. {@code before} is a digest for sensitive fields. */
    private static final class Edit {
        final Component component;
        final JTextComponent field;
        final Target target;
        final boolean sensitive;
        final int index;
        String before;
        /** Input that can change the text really arrived. */
        boolean typed;
        /** The text can contain what was entered while the recording was paused. */
        boolean paused;
        String warning;
        boolean cancelled;

        Edit(Component component, JTextComponent field, Target target) {
            this.component = component;
            this.field = field;
            this.target = target;
            this.sensitive = target == null || target.sensitive || Sensitive.isSensitive(field);
            this.index = component instanceof JComboBox ? ((JComboBox<?>) component).getSelectedIndex() : -1;
        }

        /** Null for a text that is too long. */
        String read(RecorderSecrets secrets) {
            return field.getDocument().getLength() > MAX_LENGTH ? null
                    : sensitive ? secrets.digest(field) : field.getText();
        }
    }

    RecorderText(UserRecorder recorder) {
        this.recorder = recorder;
    }

    /** The text component behind {@code c}: itself, or the editor of an editable combo box. */
    static JTextComponent field(Component c) {
        if (c instanceof JTextComponent) {
            return (JTextComponent) c;
        }
        if (c instanceof JComboBox && ((JComboBox<?>) c).isEditable() && ((JComboBox<?>) c).getEditor() != null) {
            Component editor = ((JComboBox<?>) c).getEditor().getEditorComponent();
            return editor instanceof JTextComponent ? (JTextComponent) editor : null;
        }
        return null;
    }

    /** Remembers the text before the first key or click; {@code typed} says that input really arrived. */
    void open(Component component, boolean typed) {
        JTextComponent field = field(component);
        if (field == null) {
            return;
        }
        if (edit == null || edit.field != field) {
            close(null);
            if (!field.isEnabled() || !field.isEditable()) {
                return;
            }
            Edit e = new Edit(component, field, recorder.target(component));
            e.before = e.read(recorder.secrets());
            e.paused = isChangedInPause(field);
            edit = e;
        } else if (typed && !edit.typed) {
            edit.before = edit.read(recorder.secrets()); // the application may have loaded a text since the click
        }
        edit.typed |= typed;
    }

    boolean isTyped() {
        return edit != null && edit.typed;
    }

    // ---------------------------------------------------------------- pause

    void paused(List<Component> all) {
        atPause = new WeakHashMap<>();
        for (Component c : all) {
            if (c instanceof JTextComponent) {
                atPause.put((JTextComponent) c, digest((JTextComponent) c));
            }
        }
    }

    void resumed(List<Component> all) {
        for (Component c : all) {
            if (atPause != null && c instanceof JTextComponent && ((JTextComponent) c).getDocument().getLength() > 0) {
                JTextComponent field = (JTextComponent) c;
                String before = atPause.get(field);
                if (!digest(field).equals(before) && !changedInPause.containsKey(field)) {
                    changedInPause.put(field, before == null ? "" : before);
                }
            }
        }
        atPause = null;
    }

    void forgetPauses() {
        atPause = null;
        changedInPause.clear();
    }

    private String digest(JTextComponent field) {
        return field.getDocument().getLength() > MAX_LENGTH ? "too long" : recorder.secrets().digest(field);
    }

    private boolean isChangedInPause(JTextComponent field) {
        String before = changedInPause.get(field);
        if (before != null && (field.getDocument().getLength() == 0 || digest(field).equals(before))) {
            changedInPause.remove(field);
            return false;
        }
        return before != null;
    }

    // ---------------------------------------------------------------- menus

    /**
     * Before the action of a menu entry that acts on the field. {@code asText}: a changed text replaces the menu step,
     * because the entry may have pasted what is in the clipboard only now.
     */
    void menuFired(Component component, final Step step, final boolean asText) {
        open(component, false);
        final Edit e = edit;
        final String before = e == null ? null : e.read(recorder.secrets());
        if (before == null) {
            return;
        }
        recorder.schedule(new UserRecorder.Check() {
            @Override
            void run() {
                if (edit != e || before.equals(e.read(recorder.secrets()))) {
                    return;
                }
                if (asText) {
                    if (step != null && recorder.last() == step) {
                        recorder.removeLast();
                    }
                    e.typed = true;
                    e.warning = "changed by a menu entry, recorded as text; a replay does not call the entry";
                } else if (step != null) {
                    step.warn("the menu entry changed the text of the focused field; if it reads the clipboard, a replay does too");
                    if (!e.typed) {
                        edit = null;
                    }
                }
            }
        });
    }

    // ---------------------------------------------------------------- end of an edit

    void drop() {
        edit = null;
        lastStep = null;
        lastField = null;
    }

    /** After ESCAPE: a dialog that closes discards the text, otherwise the edit goes on. */
    void escaped() {
        if (edit != null) {
            edit.cancelled = true;
        }
    }

    /** Ends the edit; {@code commit} is enter, tab, focus or null. Returns whether the text had changed. */
    boolean close(String commit) {
        Edit e = edit;
        edit = null;
        if (e == null) {
            return false;
        }
        if (e.before == null || e.field.getDocument().getLength() > MAX_LENGTH) {
            if (e.typed) {
                recorder.skip("text", "text longer than " + MAX_LENGTH + " characters", e.component, e.target);
            }
            return e.typed;
        }
        String text = e.sensitive ? null : e.field.getText();
        String digest = e.sensitive ? recorder.secrets().digest(e.field) : null;
        if (e.before.equals(e.sensitive ? digest : text)) {
            return false;
        }
        if (!e.typed) {
            recorder.skip("text", "the text changed without typing, by the application or by dropping text on the field",
                    e.component, e.target);
            return false;
        }
        if (e.sensitive) {
            recorder.secrets().remember(digest);
        }
        if (!recorder.showing(e.component)) {
            if (!e.cancelled) {
                recorder.skip("text", "the field was closed before the edit ended", e.component, e.target);
            }
            return true;
        }
        if (e.target == null) {
            recorder.skip("text", "no selector for the component", e.component, null);
            return true;
        }
        if (!recorder.allowed("text", e.target, e.component)) {
            return true;
        }
        Step s = e.component instanceof JComboBox && !e.sensitive ? itemStep(e, text) : null;
        boolean item = s != null;
        if (!item && e.paused && e.field.getDocument().getLength() > 0) {
            recorder.skip("text", "the text can contain what was entered while the recording was paused", e.component, e.target);
            return false;
        }
        if (!item) {
            s = e.target.step("text", "swing_set_text", e.component).warn(e.warning);
            put(s, "text", e.component, e.component.getName(), text, digest);
            // the endpoint selects the text of a combo box without a commit, but only ENTER presses the default button
            if (commit != null && (e.component instanceof JTextComponent || "enter".equals(commit))
                    && (!"enter".equals(commit) || recorder.keyAllowed(e.target, e.component, ENTER))) {
                s.with("commit", commit);
            }
        }
        if (recorder.add(s)) {
            lastStep = s;
            lastField = e.field;
        }
        // the selection does not press the default button either
        return !item || !"enter".equals(commit);
    }

    /** Sets {@code name} to the text, or to a variable for a digest or for a secret that was typed before. */
    void put(Step s, String name, Component c, String variableBase, String text, String digest) {
        String variable = null;
        boolean sensitive = digest != null;
        if (sensitive) {
            variable = recorder.secrets().isEmpty(digest) ? null : recorder.secrets().variable(c, variableBase, digest);
        } else {
            variable = recorder.secrets().known(text);
            sensitive = variable != null;
        }
        s.variable = variable != null;
        s.with(name, variable != null ? "${" + variable + "}" : sensitive ? "" : text);
        if (sensitive) {
            s.with("sensitive", true);
        }
    }

    /** An entry picked from the list of an editable combo box; setting its text would lose the item object. */
    private Step itemStep(Edit e, String text) {
        JComboBox<?> combo = (JComboBox<?>) e.component;
        int index = combo.getSelectedIndex();
        if (index < 0 || index == e.index || !text.equals(String.valueOf(combo.getItemAt(index)))) {
            return null;
        }
        return RecorderChoices.selectStep(combo, e.target, index);
    }

    /** Also completes a step that was written before the click that took the focus had finished. */
    void focusLost(Component field) {
        if (edit != null && edit.field == field) {
            close("focus");
        } else if (lastStep != null && lastField == field && lastStep.gesture == recorder.gesture()
                && "swing_set_text".equals(lastStep.tool) && lastStep.component.get() instanceof JTextComponent
                && !lastStep.args.containsKey("commit")) {
            lastStep.with("commit", "focus");
        }
    }

    /** ENTER starts a new line instead of submitting the field. */
    static boolean isMultiLine(JTextComponent t) {
        Object binding = t.getInputMap(JComponent.WHEN_FOCUSED).get(ENTER);
        return DefaultEditorKit.insertBreakAction.equals(binding);
    }

    /** TAB leaves the field; a text area inserts it. */
    static boolean tabLeaves(Component c) {
        return c.getFocusTraversalKeysEnabled() && c.getFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS)
                .contains(KeyStroke.getKeyStroke(KeyEvent.VK_TAB, 0));
    }
}
