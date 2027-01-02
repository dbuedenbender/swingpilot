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

import io.github.dbuedenbender.swingpilot.screentest.ScreenFixture;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.experimental.categories.Category;
import org.junit.rules.TemporaryFolder;

import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.swing.JFrame;
import javax.swing.JTextField;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

/** Rebuilding open screens after hot reload on an event dispatch thread with real windows. */
@Category(UiTest.class)
public class ScreenRebuildUiTest {

    private static final String PKG = "io.github.dbuedenbender.swingpilot.screentest.ScreenFixture$";
    private static final String PANEL = PKG + "PanelScreen";
    private static final String OTHER_PANEL = PKG + "OtherPanelScreen";
    private static final String WINDOW = PKG + "WindowScreen";
    private static final String INIT_ONLY = PKG + "InitOnlyFrame";
    private static final String UNBUILDABLE = PKG + "UnbuildableFrame";

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private final List<Window> before = new ArrayList<Window>();

    @Before
    public void setUp() {
        assumeFalse("needs a display; run with -Dtest.headless=false", GraphicsEnvironment.isHeadless());
        before.clear();
        for (Window window : Window.getWindows()) {
            before.add(window);
        }
        HotReload.clear();
        Policy.setHotReloadAllowed(false);
        Policy.setReadOnly(true);
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        ScreenFixture.reset();
    }

    @After
    public void tearDown() {
        HotReload.clear();
        Policy.setHotReloadAllowed(false);
        Policy.setReadOnly(true);
        DenyList.setDenyPatterns(Collections.<String>emptyList());
        ScreenFixture.reset();
        final List<Window> extra = new ArrayList<Window>();
        for (Window window : Window.getWindows()) {
            if (!containsIdentity(before, window)) {
                extra.add(window);
            }
        }
        try {
            EventQueue.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    for (Window window : extra) {
                        window.dispose();
                    }
                }
            });
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static boolean containsIdentity(List<Window> windows, Window target) {
        for (Window window : windows) {
            if (window == target) {
                return true;
            }
        }
        return false;
    }

    private static List<String> classes(String... names) {
        return Arrays.asList(names);
    }

    private void allow(Path folder) {
        Policy.setHotReloadAllowed(true);
        Policy.setReadOnly(false);
        HotReload.setClassFolders(Collections.singletonList(folder));
    }

    private static void writeClass(Path folder, String className, byte[] bytes) throws IOException {
        Path file = folder.resolve(className.replace('.', File.separatorChar) + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }

    /** Synthetic class file with a constructor, optional init method, listener, paint and business method. */
    private static byte[] screenBytes(String className, String ctorDescriptor, int ctorValue, int listenerValue,
            boolean withInit, int initValue, boolean staticCtor) {
        TestClassFiles.Builder b = TestClassFiles.builder(className);
        TestClassFiles.Code ctor = b.code();
        if (!staticCtor) {
            ctor.op(TestClassFiles.ALOAD_0);
            ctor.invokespecial("java.lang.Object", "<init>", "()V");
        }
        ctor.iconst(ctorValue);
        ctor.op(TestClassFiles.POP);
        ctor.op(TestClassFiles.RETURN);
        int flags = TestClassFiles.ACC_PUBLIC | (staticCtor ? TestClassFiles.ACC_STATIC : 0);
        b.method("<init>", ctorDescriptor, flags, ctor);
        if (withInit) {
            TestClassFiles.Code init = b.code();
            init.iconst(initValue);
            init.op(TestClassFiles.POP);
            init.op(TestClassFiles.RETURN);
            b.method("init", "()V", TestClassFiles.ACC_PUBLIC, init);
        }
        TestClassFiles.Code listener = b.code();
        listener.iconst(listenerValue);
        listener.op(TestClassFiles.POP);
        listener.op(TestClassFiles.RETURN);
        b.method("actionPerformed", "()V", TestClassFiles.ACC_PUBLIC, listener);
        TestClassFiles.Code paint = b.code();
        paint.op(TestClassFiles.RETURN);
        b.method("paintComponent", "()V", TestClassFiles.ACC_PUBLIC, paint);
        return b.build();
    }

    private static HotReload.Redefiner recording(final List<String> seen) {
        return new HotReload.Redefiner() {
            @Override
            public void redefine(Map<String, byte[]> classes) {
                seen.addAll(classes.keySet());
            }
        };
    }

    private static Component findByName(Component root, String name) {
        if (root == null) {
            return null;
        }
        if (name.equals(root.getName())) {
            return root;
        }
        if (root instanceof Container) {
            for (Component child : ((Container) root).getComponents()) {
                Component found = findByName(child, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Component tracked(String name) {
        for (OpenScreen.Tracked tracked : OpenScreen.trackedScreens()) {
            Component component = tracked.component();
            if (component != null && name.equals(component.getName())) {
                return component;
            }
        }
        return null;
    }

    private static void setText(final Component field, final String text) throws Exception {
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                ((JTextField) field).setText(text);
            }
        });
    }

    private static String text(final Component field) throws Exception {
        final String[] value = new String[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                value[0] = ((JTextField) field).getText();
            }
        });
        return value[0];
    }

    private static void install(Path folder, String className, byte[] baseline, byte[] current) throws IOException {
        writeClass(folder, className, current);
        ClassSnapshots.record(className, baseline);
        // Other screens read their original bytes from the loaded class location.
        ClassSnapshots.record(OTHER_PANEL, originalBytes(OTHER_PANEL));
        ClassSnapshots.record(WINDOW, originalBytes(WINDOW));
    }

    private static byte[] originalBytes(String className) {
        byte[] bytes = ClassSnapshots.originalBytes(className);
        assertNotNull("original bytes for " + className, bytes);
        return bytes;
    }

    @Test
    public void listenerChangeLeavesScreenAndTypedTextAlone() throws Exception {
        Path folder = temp.newFolder("listener").toPath();
        OpenScreen.open(null, PANEL, 8, 5000);
        final Component panel = tracked("rebuildPanel");
        assertNotNull("panel screen opened", panel);
        setText(findByName(panel, "rebuildField"), "typed text");

        byte[] baseline = screenBytes(PANEL, "()V", 1, 1, false, 1, false);
        byte[] listenerChanged = screenBytes(PANEL, "()V", 1, 2, false, 1, false);
        install(folder, PANEL, baseline, listenerChanged);
        allow(folder);
        List<String> applied = new ArrayList<String>();
        Map<String, Object> result = HotReload.applyChanges(classes(PANEL), recording(applied), "automatic");

        assertEquals("applied", result.get("outcome"));
        assertEquals(Collections.singletonList(PANEL), result.get("changed"));
        assertTrue(((List<?>) result.get("rebuilt")).isEmpty());
        assertTrue(((List<?>) result.get("unaffected")).contains(PANEL));
        assertEquals(1, ScreenFixture.panelCreated);
        assertSame("the open screen is left alone", panel, tracked("rebuildPanel"));
        assertEquals("typed text", text(findByName(panel, "rebuildField")));
        Map<?, ?> detail = (Map<?, ?>) ((List<?>) result.get("screens")).get(0);
        assertEquals("unaffected", detail.get("status"));
        assertEquals(Boolean.FALSE, detail.get("rebuilt"));
    }

    @Test
    public void layoutChangeRebuildsOnlyTheAffectedScreenAndKeepsTheOther() throws Exception {
        Path folder = temp.newFolder("layout").toPath();
        OpenScreen.open(null, PANEL, 8, 5000);
        OpenScreen.open(null, OTHER_PANEL, 8, 5000);
        Component panel = tracked("rebuildPanel");
        Component other = tracked("otherRebuildPanel");
        assertNotNull(panel);
        assertNotNull(other);
        setText(findByName(panel, "rebuildField"), "old value");
        setText(findByName(other, "otherRebuildField"), "keep me");

        byte[] baseline = screenBytes(PANEL, "()V", 1, 1, false, 1, false);
        byte[] layoutChanged = screenBytes(PANEL, "()V", 2, 1, false, 1, false);
        install(folder, PANEL, baseline, layoutChanged);
        allow(folder);
        List<String> applied = new ArrayList<String>();
        Map<String, Object> result = HotReload.applyChanges(classes(PANEL), recording(applied), "automatic");

        assertEquals("applied", result.get("outcome"));
        assertEquals(Collections.singletonList(PANEL), result.get("changed"));
        assertEquals(Collections.singletonList(PANEL), result.get("rebuilt"));
        assertTrue(((List<?>) result.get("unaffected")).contains(OTHER_PANEL));
        assertEquals(1, ((Number) result.get("rebuiltCount")).intValue());
        assertEquals(Boolean.TRUE, result.get("message").toString().contains("Rebuilt 1 affected screen"));
        assertNotNull("rebuild warning about listeners", result.get("warning"));
        assertTrue(result.get("warning").toString().contains("registered twice"));
        assertEquals(2, ScreenFixture.panelCreated);
        assertEquals("the other screen is left alone", 1, ScreenFixture.otherCreated);

        final Component rebuilt = tracked("rebuildPanel");
        assertNotNull(rebuilt);
        assertNotSame("the affected screen was replaced", panel, rebuilt);
        assertEquals("", text(findByName(rebuilt, "rebuildField")));
        final Component otherAfter = tracked("otherRebuildPanel");
        assertSame(other, otherAfter);
        assertEquals("keep me", text(findByName(otherAfter, "otherRebuildField")));
        Map<?, ?> detail = (Map<?, ?>) ((List<?>) result.get("rebuiltScreens")).get(0);
        assertEquals(PANEL, detail.get("className"));
        assertEquals("constructor", detail.get("method"));
        assertEquals("rebuilt", detail.get("status"));
    }

    @Test
    public void windowScreenIsRebuiltWithItsBoundsAndOtherScreenKeepsInput() throws Exception {
        Path folder = temp.newFolder("window").toPath();
        OpenScreen.open(null, WINDOW, 8, 5000);
        OpenScreen.open(null, OTHER_PANEL, 8, 5000);
        final Component window = tracked("rebuildWindow");
        final Component other = tracked("otherRebuildPanel");
        assertNotNull(window);
        assertNotNull(other);
        final Rectangle bounds = new Rectangle(140, 120, 320, 180);
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                ((JFrame) window).setBounds(bounds);
                ((JTextField) findByName(window, "windowRebuildField")).setText("old");
                ((JTextField) findByName(other, "otherRebuildField")).setText("other text");
            }
        });

        byte[] baseline = screenBytes(WINDOW, "()V", 1, 1, false, 1, false);
        byte[] layoutChanged = screenBytes(WINDOW, "()V", 2, 1, false, 1, false);
        install(folder, WINDOW, baseline, layoutChanged);
        allow(folder);
        Map<String, Object> result = HotReload.applyChanges(classes(WINDOW), recording(new ArrayList<String>()),
                "automatic");

        assertEquals("applied", result.get("outcome"));
        assertEquals(Collections.singletonList(WINDOW), result.get("rebuilt"));
        assertTrue(((List<?>) result.get("unaffected")).contains(OTHER_PANEL));
        assertEquals(2, ScreenFixture.windowCreated);
        final Component rebuilt = tracked("rebuildWindow");
        assertNotNull(rebuilt);
        assertNotSame(window, rebuilt);
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                assertTrue("rebuilt window is showing", ((Window) rebuilt).isShowing());
                assertFalse("old window was disposed", ((Window) window).isDisplayable());
                assertEquals(bounds, ((Window) rebuilt).getBounds());
            }
        });
        assertEquals("", text(findByName(rebuilt, "windowRebuildField")));
        assertEquals("other text", text(findByName(other, "otherRebuildField")));
        assertEquals(1, ScreenFixture.otherCreated);
    }

    @Test
    public void screenWithoutNoArgConstructorIsRebuiltThroughItsInitMethod() throws Exception {
        final Path folder = temp.newFolder("init-only").toPath();
        final ScreenFixture.InitOnlyFrame[] holder = new ScreenFixture.InitOnlyFrame[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                holder[0] = new ScreenFixture.InitOnlyFrame("Init Only");
                holder[0].setVisible(true);
            }
        });
        byte[] baseline = screenBytes(INIT_ONLY, "(Ljava/lang/String;)V", 1, 1, true, 1, false);
        byte[] layoutChanged = screenBytes(INIT_ONLY, "(Ljava/lang/String;)V", 2, 1, true, 1, false);
        writeClass(folder, INIT_ONLY, layoutChanged);
        ClassSnapshots.record(INIT_ONLY, baseline);
        allow(folder);
        Map<String, Object> result = HotReload.applyChanges(classes(INIT_ONLY), recording(new ArrayList<String>()),
                "automatic");

        assertEquals("applied", result.get("outcome"));
        assertEquals(Collections.singletonList(INIT_ONLY), result.get("rebuilt"));
        assertEquals(1, ScreenFixture.initCalls);
        assertEquals(1, ScreenFixture.initOnlyCreated);
        final ScreenFixture.InitOnlyFrame frame = holder[0];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                assertTrue(frame.isShowing());
            }
        });
        Map<?, ?> detail = (Map<?, ?>) ((List<?>) result.get("rebuiltScreens")).get(0);
        assertEquals("init", detail.get("method"));
        assertTrue(detail.get("message").toString().contains("init()"));
    }

    @Test
    public void unrebuildableScreenIsReportedWithReopenHint() throws Exception {
        final Path folder = temp.newFolder("unrebuildable").toPath();
        final ScreenFixture.UnbuildableFrame[] holder = new ScreenFixture.UnbuildableFrame[1];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                holder[0] = new ScreenFixture.UnbuildableFrame("Cannot Rebuild");
                holder[0].setVisible(true);
            }
        });
        byte[] baseline = screenBytes(UNBUILDABLE, "(Ljava/lang/String;)V", 1, 1, false, 1, false);
        byte[] layoutChanged = screenBytes(UNBUILDABLE, "(Ljava/lang/String;)V", 2, 1, false, 1, false);
        writeClass(folder, UNBUILDABLE, layoutChanged);
        ClassSnapshots.record(UNBUILDABLE, baseline);
        allow(folder);
        Map<String, Object> result = HotReload.applyChanges(classes(UNBUILDABLE), recording(new ArrayList<String>()),
                "automatic");

        assertEquals("applied", result.get("outcome"));
        assertTrue(((List<?>) result.get("rebuilt")).isEmpty());
        assertEquals(Collections.singletonList(UNBUILDABLE), result.get("unrebuildable"));
        assertTrue(result.get("message").toString().contains("cannot be rebuilt"));
        assertTrue(result.get("message").toString().contains("open it again"));
        Map<?, ?> detail = (Map<?, ?>) ((List<?>) result.get("unrebuildableScreens")).get(0);
        assertEquals(UNBUILDABLE, detail.get("className"));
        assertEquals("noConstructorOrInit", detail.get("reason"));
        assertEquals("unrebuildable", detail.get("status"));
        assertTrue(detail.get("message").toString().contains("cannot be rebuilt"));
        assertTrue(detail.get("message").toString().contains("opened again"));
        final ScreenFixture.UnbuildableFrame frame = holder[0];
        EventQueue.invokeAndWait(new Runnable() {
            @Override
            public void run() {
                assertTrue("screen stays open until the user opens it again", frame.isShowing());
            }
        });
        assertEquals(1, ScreenFixture.unbuildableCreated);
    }

    @Test
    public void modeNeverSkipsAndModeAllRebuildsEveryOpenScreen() throws Exception {
        Path folder = temp.newFolder("modes").toPath();
        OpenScreen.open(null, PANEL, 8, 5000);
        OpenScreen.open(null, OTHER_PANEL, 8, 5000);
        Component panel = tracked("rebuildPanel");
        Component other = tracked("otherRebuildPanel");
        setText(findByName(panel, "rebuildField"), "panel text");
        setText(findByName(other, "otherRebuildField"), "other text");

        byte[] baseline = screenBytes(PANEL, "()V", 1, 1, false, 1, false);
        byte[] layoutChanged = screenBytes(PANEL, "()V", 2, 1, false, 1, false);
        install(folder, PANEL, baseline, layoutChanged);
        allow(folder);
        Map<String, Object> never = HotReload.applyChanges(classes(PANEL), recording(new ArrayList<String>()), "never");
        assertEquals("applied", never.get("outcome"));
        assertEquals("never", never.get("mode"));
        assertTrue(((List<?>) never.get("rebuilt")).isEmpty());
        assertEquals(1, ScreenFixture.panelCreated);
        assertEquals(1, ScreenFixture.otherCreated);
        Map<?, ?> skipped = (Map<?, ?>) ((List<?>) never.get("screens")).get(0);
        assertEquals("skipped", skipped.get("status"));
        assertEquals("modeNever", skipped.get("reason"));
        assertSame(panel, tracked("rebuildPanel"));
        assertEquals("panel text", text(findByName(panel, "rebuildField")));

        ClassSnapshots.record(PANEL, baseline);
        Map<String, Object> all = HotReload.applyChanges(classes(PANEL), recording(new ArrayList<String>()), "all");
        assertEquals("applied", all.get("outcome"));
        assertEquals("all", all.get("mode"));
        assertEquals(2, ScreenFixture.panelCreated);
        assertEquals("all mode rebuilds every open screen", 2, ScreenFixture.otherCreated);
        assertTrue(((List<?>) all.get("rebuilt")).contains(PANEL));
        assertTrue(((List<?>) all.get("rebuilt")).contains(OTHER_PANEL));
        assertNotSame(panel, tracked("rebuildPanel"));
        assertNotSame(other, tracked("otherRebuildPanel"));
    }
}
