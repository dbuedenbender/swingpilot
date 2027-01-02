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

import org.junit.After;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.UIManager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Dialog roles, localized button texts and file chooser path confinement without a display. */
public class DialogsTest {

    private final List<Path> cleanup = new ArrayList<>();

    @After
    public void restore() throws IOException {
        Policy.setDangerousAllowed(false);
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        for (int i = cleanup.size() - 1; i >= 0; i--) {
            Files.deleteIfExists(cleanup.get(i));
        }
        cleanup.clear();
    }

    @Test
    public void recognizesRolesRegardlessOfCaseAndKeepsCustomText() {
        assertEquals("ok", Dialogs.roleOf("OK"));
        assertEquals("yes", Dialogs.roleOf(" yes "));
        assertEquals("close", Dialogs.roleOf("Close"));
        assertNull(Dialogs.roleOf("Confirm"));
        assertNull(Dialogs.roleOf(null));
        for (String role : Dialogs.ROLES) {
            assertEquals(role, Dialogs.roleOf(role.toUpperCase(Locale.ROOT)));
        }
    }

    @Test
    public void roleTextsComeFromTheLookAndFeel() {
        String yes = UIManager.getString("OptionPane.yesButtonText", Locale.getDefault());
        assertTrue(Dialogs.roleTexts("yes").contains(yes.trim()));
        assertTrue(Dialogs.roleTexts("yes", Locale.ENGLISH).contains(
                UIManager.getString("OptionPane.yesButtonText", Locale.ENGLISH).trim()));
        String save = UIManager.getString("FileChooser.saveButtonText", Locale.getDefault());
        assertTrue(Dialogs.roleTexts("save").contains(save.trim()));
        assertFalse(Dialogs.roleTexts("close").isEmpty());
        assertFalse(Dialogs.roleTexts("cancel", Locale.GERMAN).isEmpty());
    }

    @Test
    public void actionPlanCarriesRoleTextAndPath() throws Exception {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("dialog", "yes");
        Dialogs.Plan plan = Dialogs.actionPlan(p);
        assertEquals("yes", plan.role);
        assertNull(plan.text);
        assertNull(plan.path);
        assertNull(Dialogs.actionPlan(new LinkedHashMap<String, String>()));

        Path inside = insideFile();
        Map<String, String> other = new LinkedHashMap<>();
        other.put("dialog", "Save");
        other.put("dialogText", "answer");
        other.put("dialogPath", inside.toString());
        Dialogs.Plan full = Dialogs.actionPlan(other);
        assertEquals("save", full.role);
        assertEquals("answer", full.text);
        assertEquals(inside.toRealPath(), full.path);
    }

    @Test
    public void precheckRejectsADeniedPredictedDialogButton() {
        String yes = Dialogs.roleTexts("yes").get(0);
        DenyList.setDenyPatterns(Collections.singletonList("text=" + yes));
        try {
            Dialogs.precheck(new Dialogs.Plan("yes", null, null));
            fail("a denied yes button must be rejected before the action starts");
        } catch (SwingPilotException e) {
            assertEquals(403, e.status);
            assertEquals(Codes.NODE_DENIED, e.code);
            assertTrue(e.getMessage(), e.getMessage().contains("text=" + yes));
        }
        Dialogs.precheck(new Dialogs.Plan("no", null, null));
    }

    @Test
    public void chooserPathOutsideTheWorkingDirectoryNeedsDangerous() throws Exception {
        Path outsideDir = Files.createTempDirectory("swingpilot-dialog-path-");
        cleanup.add(outsideDir);
        Path outside = outsideDir.resolve("file.txt");
        Files.write(outside, "x".getBytes(StandardCharsets.UTF_8));
        cleanup.add(outside);
        try {
            Dialogs.resolvePath(outside.toString());
            fail("outside path must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(403, e.status);
            assertEquals(Codes.DANGEROUS_DISABLED, e.code);
            assertEquals(Boolean.FALSE, e.details.get("executed"));
        }
        Policy.setDangerousAllowed(true);
        assertEquals(outside.toRealPath(), Dialogs.resolvePath(outside.toString()));
        Path missing = outsideDir.resolve("new-file.txt");
        assertEquals(outsideDir.toRealPath().resolve("new-file.txt"), Dialogs.resolvePath(missing.toString()));
    }

    @Test
    public void chooserPathInsideTheWorkingDirectoryIsAllowed() throws Exception {
        Path inside = insideFile();
        assertEquals(inside.toRealPath(), Dialogs.resolvePath(inside.toString()));
    }

    private Path insideFile() throws IOException {
        Path cwd = Paths.get("").toAbsolutePath();
        Path file = Files.createTempFile(cwd, "swingpilot-dialog-", ".txt");
        cleanup.add(file);
        return file;
    }
}
