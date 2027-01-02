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
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Mode parsing and affected-screen analysis without a display. */
public class ScreenRebuildTest {

    private static final String SCREEN = "example.Screen";
    private static final String HELPER = "example.Helper";

    @Before
    public void reset() {
        HotReload.clear();
    }

    @After
    public void cleanup() {
        HotReload.clear();
    }

    @Test
    public void parsesModesAndAcceptsAliases() {
        assertEquals(ScreenRebuild.Mode.AUTOMATIC, ScreenRebuild.parseMode(null));
        assertEquals(ScreenRebuild.Mode.AUTOMATIC, ScreenRebuild.parseMode(" "));
        assertEquals(ScreenRebuild.Mode.AUTOMATIC, ScreenRebuild.parseMode(" Automatic "));
        assertEquals(ScreenRebuild.Mode.AUTOMATIC, ScreenRebuild.parseMode("auto"));
        assertEquals(ScreenRebuild.Mode.NEVER, ScreenRebuild.parseMode("NEVER"));
        assertEquals(ScreenRebuild.Mode.ALL, ScreenRebuild.parseMode("all"));
        try {
            ScreenRebuild.parseMode("sometimes");
            fail("unknown mode must be rejected");
        } catch (SwingPilotException e) {
            assertEquals(400, e.status);
            assertEquals(Codes.INVALID_VALUE, e.code);
            assertTrue(e.getMessage(), e.getMessage().contains("automatic"));
            assertTrue(e.getMessage(), e.getMessage().contains("never"));
            assertTrue(e.getMessage(), e.getMessage().contains("all"));
        }
        Map<String, String> params = new HashMap<String, String>();
        assertEquals(ScreenRebuild.Mode.AUTOMATIC, ScreenRebuild.requestedMode(params));
        params.put("rebuild", "never");
        assertEquals(ScreenRebuild.Mode.NEVER, ScreenRebuild.requestedMode(params));
        params.remove("rebuild");
        params.put("screens", "all");
        assertEquals(ScreenRebuild.Mode.ALL, ScreenRebuild.requestedMode(params));
    }

    private static byte[] screenClass(int constructorValue, boolean withHelperCall, boolean withInit) {
        TestClassFiles.Builder b = TestClassFiles.builder(SCREEN);
        TestClassFiles.Code init = b.code();
        init.op(TestClassFiles.ALOAD_0);
        init.invokespecial("java.lang.Object", "<init>", "()V");
        if (withHelperCall) {
            init.invokestatic(HELPER, "build", "()V");
        }
        init.iconst(constructorValue);
        init.op(TestClassFiles.POP);
        init.op(TestClassFiles.RETURN);
        b.method("<init>", "()V", TestClassFiles.ACC_PUBLIC, init);
        if (withInit) {
            TestClassFiles.Code initMethod = b.code();
            initMethod.invokestatic(HELPER, "build", "()V");
            initMethod.op(TestClassFiles.RETURN);
            b.method("init", "()V", TestClassFiles.ACC_PUBLIC, initMethod);
        }
        TestClassFiles.Code listener = b.code();
        listener.iconst(1);
        listener.op(TestClassFiles.POP);
        listener.op(TestClassFiles.RETURN);
        b.method("actionPerformed", "()V", TestClassFiles.ACC_PUBLIC, listener);
        TestClassFiles.Code paint = b.code();
        paint.op(TestClassFiles.RETURN);
        b.method("paintComponent", "()V", TestClassFiles.ACC_PUBLIC, paint);
        TestClassFiles.Code business = b.code();
        business.iconst(3);
        business.op(TestClassFiles.POP);
        business.op(TestClassFiles.RETURN);
        b.method("save", "()V", TestClassFiles.ACC_PUBLIC, business);
        return b.build();
    }

    private static byte[] helperClass(int value) {
        TestClassFiles.Builder b = TestClassFiles.builder(HELPER);
        TestClassFiles.Code build = b.code();
        build.iconst(value);
        build.op(TestClassFiles.POP);
        build.op(TestClassFiles.RETURN);
        b.method("build", "()V", TestClassFiles.ACC_STATIC | TestClassFiles.ACC_PUBLIC, build);
        return b.build();
    }

    private static ClassChanges.Diff diff(String className, String method, String descriptor) {
        List<ClassChanges.MethodChange> methods = new ArrayList<ClassChanges.MethodChange>();
        methods.add(new ClassChanges.MethodChange(method, descriptor));
        return new ClassChanges.Diff(className, ClassChanges.Kind.METHOD_BODY_CHANGED, methods,
                Collections.<String>emptyList());
    }

    @Test
    public void constructorInitHelpersAndCalledCodeAffectTheScreen() {
        ClassSnapshots.record(SCREEN, screenClass(1, true, true));
        ClassSnapshots.record(HELPER, helperClass(1));

        assertTrue(ScreenRebuild.affected(SCREEN, Collections.singletonList(diff(SCREEN, "<init>", "()V"))));
        assertTrue(ScreenRebuild.affected(SCREEN, Collections.singletonList(diff(SCREEN, "init", "()V"))));
        assertTrue(ScreenRebuild.affected(SCREEN, Collections.singletonList(diff(HELPER, "build", "()V"))));
    }

    @Test
    public void listenersPaintingAndBusinessLogicDoNotAffectTheScreen() {
        ClassSnapshots.record(SCREEN, screenClass(1, false, false));

        assertFalse("listener callback must leave the screen alone",
                ScreenRebuild.affected(SCREEN, Collections.singletonList(diff(SCREEN, "actionPerformed", "()V"))));
        assertFalse("painting must leave the screen alone",
                ScreenRebuild.affected(SCREEN, Collections.singletonList(diff(SCREEN, "paintComponent", "()V"))));
        assertFalse("business logic must leave the screen alone",
                ScreenRebuild.affected(SCREEN, Collections.singletonList(diff(SCREEN, "save", "()V"))));
        assertFalse("an unrelated class must leave the screen alone",
                ScreenRebuild.affected(SCREEN, Collections.singletonList(diff("example.Unrelated", "run", "()V"))));
    }

    @Test
    public void helperCalledOnlyThroughInitMethodAffectsTheScreen() {
        ClassSnapshots.record(SCREEN, screenClass(1, false, true));
        ClassSnapshots.record(HELPER, helperClass(1));
        assertTrue(ScreenRebuild.affected(SCREEN, Collections.singletonList(diff(HELPER, "build", "()V"))));

        // Without the init method the same helper is not called during construction.
        ClassSnapshots.record(SCREEN, screenClass(1, false, false));
        assertFalse(ScreenRebuild.affected(SCREEN, Collections.singletonList(diff(HELPER, "build", "()V"))));
    }

    @Test
    public void missingClassFileNeverMarksAScreenAffected() {
        assertFalse(ScreenRebuild.affected("example.NotRecorded",
                Collections.singletonList(diff("example.NotRecorded", "<init>", "()V"))));
    }

    @Test
    public void realCompiledScreenConstructorIsRecognised() {
        ClassSnapshots.snapshotNow(ScreenFixture.PanelScreen.class);
        String name = ScreenFixture.PanelScreen.class.getName();
        assertTrue(ScreenRebuild.affected(name, Collections.singletonList(diff(name, "<init>", "()V"))));
        assertFalse(ScreenRebuild.affected(name, Collections.singletonList(diff(name, "actionPerformed", "()V"))));
    }
}
