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

import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Differences between two compact text views: added, removed, changed, windows, dialogs and focus. */
public class ScreenDiffTest {

    private static List<?> list(Map<String, Object> diff, String key) {
        return (List<?>) diff.get(key);
    }

    private static String initial() {
        return "window \"Demo\" JFrame window=0 focused uid=c1\n"
                + "  label status text=\"Ready\" uid=c2\n"
                + "  table ordersTable 3x4 uid=c3\n"
                + "    cols [4]: Order | Item | Quantity | Status\n"
                + "    row 0: 1001 | Gearbox | 2 | Open\n"
                + "    row 1: 1002 | Bearing | 10 | Shipped\n"
                + "  button saveButton text=\"Save\" uid=c4\n";
    }

    @Test
    public void addedRemovedAndChangedEntriesArePairedByUid() {
        String after = "window \"Demo\" JFrame window=0 focused uid=c1\n"
                + "  label status text=\"Saved Ada\" uid=c2\n"
                + "  table ordersTable 4x4 uid=c3\n"
                + "    cols [4]: Order | Item | Quantity | Status\n"
                + "    row 0: 1001 | Gearbox | 2 | Open\n"
                + "    row 1: 1002 | Bearing | 10 | Shipped\n"
                + "    row 2: 1003 | Ada | 1 | Open\n"
                + "  button clearButton text=\"Clear\" uid=c5\n";
        Map<String, Object> diff = ScreenDiff.diff(initial(), after);
        assertEquals(2, list(diff, "new").size());
        assertTrue(list(diff, "new").contains("row 2: 1003 | Ada | 1 | Open"));
        assertTrue(list(diff, "new").contains("button clearButton text=\"Clear\" uid=c5"));
        assertTrue(list(diff, "removed").contains("button saveButton text=\"Save\" uid=c4"));
        assertEquals(1, list(diff, "removed").size());
        List<?> changed = list(diff, "changed");
        assertTrue(changed.toString().contains("text=\"Ready\" uid=c2"));
        assertTrue(changed.toString().contains("text=\"Saved Ada\" uid=c2"));
        assertTrue(changed.toString().contains("ordersTable 3x4 uid=c3"));
        assertTrue(changed.toString().contains("ordersTable 4x4 uid=c3"));
    }

    @Test
    public void aNewDialogAndAChangedFocusAreIncluded() {
        String withDialog = initial()
                + "modal dialog \"Confirm\" JDialog window=1 uid=c9 (blocks the other windows until closed)\n"
                + "  button okButton text=\"OK\" uid=c10 focused\n";
        Map<String, Object> diff = ScreenDiff.diff(initial(), withDialog);
        assertTrue(list(diff, "new").toString().contains("modal dialog \"Confirm\""));
        assertTrue(list(diff, "new").contains("button okButton text=\"OK\" uid=c10 focused"));

        String focused = initial().replace("  button saveButton text=\"Save\" uid=c4\n",
                "  button saveButton text=\"Save\" uid=c4 focused\n");
        Map<String, Object> focusDiff = ScreenDiff.diff(initial(), focused);
        assertTrue(focusDiff.toString().contains("button saveButton text=\"Save\" uid=c4"));
        assertTrue(focusDiff.toString().contains("focused"));
    }

    @Test
    public void quotedUidTextDoesNotBreakPairingAndUnchangedViewsAreEmpty() {
        String unchanged = "  label text=\"see uid=c99 here\" uid=c2\n";
        Map<String, Object> diff = ScreenDiff.diff(unchanged, unchanged);
        assertTrue(list(diff, "new").isEmpty());
        assertTrue(list(diff, "removed").isEmpty());
        assertTrue(list(diff, "changed").isEmpty());

        String changed = "  label text=\"see uid=c99 there\" uid=c2\n";
        Map<String, Object> changedDiff = ScreenDiff.diff(unchanged, changed);
        assertTrue(list(changedDiff, "new").isEmpty());
        assertEquals(1, list(changedDiff, "changed").size());
    }

    @Test
    public void duplicateRowsAreCountedAndBothNewAndAddedAreAvailable() {
        String first = "  table t 2x1 uid=c1\n    row 0: same\n    row 1: same\n";
        String second = "  table t 1x1 uid=c1\n    row 0: same\n";
        Map<String, Object> diff = ScreenDiff.diff(first, second);
        assertEquals(1, list(diff, "removed").size());
        assertEquals(list(diff, "new"), list(diff, "added"));
        assertEquals(1, list(diff, "changed").size());
    }
}
