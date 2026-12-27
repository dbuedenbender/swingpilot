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
import java.text.ParseException;
import java.util.Map;
import javax.swing.JComboBox;
import javax.swing.JMenu;
import javax.swing.JScrollBar;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.MenuSelectionManager;

/** Drop-downs and stepping through values. */
final class WidgetOps {

    private static final int MAX_STEPS = 1000;

    private WidgetOps() {
    }

    /** Opens or closes the list of a combo box or a menu; applications often fill them only when they open. */
    static void popup(Component c, Map<String, String> p) {
        String action = Params.has(p, "action") ? p.get("action").trim() : "open";
        boolean open = "open".equals(action);
        if (!open && !"close".equals(action)) {
            throw new SwingPilotException(400, Codes.INVALID_VALUE, "popup action must be open or close, not '" + action + "'");
        }
        if (!(c instanceof JComboBox || c instanceof JMenu)) {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c)
                    + " has no drop-down; use it on JComboBox or JMenu");
        }
        if (open) {
            Actions.requireEnabled(c);
            if (!c.isShowing()) {
                throw new SwingPilotException(409, Codes.NODE_HIDDEN, Selectors.typeName(c) + " is not on screen");
            }
        }
        if (c instanceof JComboBox) {
            ((JComboBox<?>) c).setPopupVisible(open);
        } else if (open) {
            // through the menu selection, so MenuListeners fire
            ((JMenu) c).doClick(0);
        } else if (((JMenu) c).isPopupMenuVisible()) {
            MenuSelectionManager.defaultManager().clearSelectedPath();
        }
    }

    /** {@code amount} steps up, or down when negative; stops at the end of the range. */
    static void step(Component c, Map<String, String> p) {
        Actions.requireEnabled(c);
        int amount = Params.bounded(p, "amount", 1, -MAX_STEPS, MAX_STEPS);
        if (c instanceof JSpinner) {
            step((JSpinner) c, amount);
        } else if (c instanceof JSlider) {
            JSlider slider = (JSlider) c;
            long value = slider.getValue() + (long) amount * Math.max(1, slider.getMinorTickSpacing());
            slider.setValue((int) Math.max(slider.getMinimum(), Math.min(slider.getMaximum(), value)));
        } else if (c instanceof JScrollBar) {
            JScrollBar bar = (JScrollBar) c;
            long value = bar.getValue() + (long) amount * Math.max(1, bar.getUnitIncrement(amount < 0 ? -1 : 1));
            bar.setValue((int) Math.max(bar.getMinimum(), Math.min(bar.getMaximum() - bar.getVisibleAmount(), value)));
        } else {
            throw new SwingPilotException(400, Codes.UNSUPPORTED_NODE, Selectors.typeName(c)
                    + " cannot step; use it on JSpinner, JSlider or JScrollBar");
        }
    }

    private static void step(JSpinner spinner, int amount) {
        try {
            spinner.commitEdit(); // as the arrow buttons do: step from the text the user sees
        } catch (ParseException e) {
            throw new SwingPilotException(409, Codes.INVALID_VALUE, "the text in the spinner is not a valid value");
        }
        for (int i = 0; i < Math.abs(amount); i++) {
            Object next = amount < 0 ? spinner.getPreviousValue() : spinner.getNextValue();
            if (next == null) {
                return;
            }
            spinner.setValue(next);
        }
    }
}
