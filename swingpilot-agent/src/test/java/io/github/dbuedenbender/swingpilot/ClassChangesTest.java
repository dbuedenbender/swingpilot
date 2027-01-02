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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ClassChangesTest {

    private static TestClassFiles.Builder classWithReturn(String className, int value) {
        TestClassFiles.Builder b = TestClassFiles.builder(className);
        TestClassFiles.Code run = b.code();
        run.iconst(value);
        run.ireturn();
        b.method("run", "()I", TestClassFiles.ACC_PUBLIC, run);
        return b;
    }

    private static ClassChanges.Diff compare(TestClassFiles.Builder original, TestClassFiles.Builder current) {
        return ClassChanges.compare(ClassFile.parse(original.build()), ClassFile.parse(current.build()));
    }

    @Test
    public void reportsUnchangedForSameClass() {
        ClassChanges.Diff diff = compare(classWithReturn("example.Same", 1), classWithReturn("example.Same", 1));
        assertEquals(ClassChanges.Kind.UNCHANGED, diff.kind);
        assertFalse(diff.changed());
        assertEquals("unchanged", diff.kind.wire);
        assertTrue(diff.changedMethods.isEmpty());
        assertTrue(diff.structuralChanges.isEmpty());
        assertEquals("No changes in class 'example.Same'.", diff.message());
        Map<String, Object> map = diff.toMap();
        assertEquals("example.Same", map.get("className"));
        assertEquals("unchanged", map.get("status"));
        assertTrue(((List<?>) map.get("changedMethods")).isEmpty());
        assertTrue(((List<?>) map.get("structuralChanges")).isEmpty());
    }

    @Test
    public void reportsMethodBodyChangeWithMethodSignature() {
        ClassChanges.Diff diff = compare(classWithReturn("example.Body", 1), classWithReturn("example.Body", 2));
        assertEquals(ClassChanges.Kind.METHOD_BODY_CHANGED, diff.kind);
        assertEquals("methodBodyChanged", diff.kind.wire);
        assertTrue(diff.structuralChanges.isEmpty());
        assertEquals(1, diff.changedMethods.size());
        ClassChanges.MethodChange change = diff.changedMethods.get(0);
        assertEquals("run", change.name);
        assertEquals("()I", change.descriptor);
        assertEquals("run()I", change.display());
        assertTrue(diff.message().contains("Method body changed"));
        assertTrue(diff.message().contains("run()I"));
        Map<String, Object> map = diff.toMap();
        assertEquals("methodBodyChanged", map.get("status"));
        Map<?, ?> method = (Map<?, ?>) ((List<?>) map.get("changedMethods")).get(0);
        assertEquals("run", method.get("name"));
        assertEquals("()I", method.get("descriptor"));
        assertEquals("run()I", method.get("display"));
        assertTrue(((String) map.get("message")).contains("run()I"));
    }

    @Test
    public void reportsAddedAndRemovedFieldsAsStructural() {
        TestClassFiles.Builder withField = classWithReturn("example.Fields", 1);
        withField.field("count", "I", TestClassFiles.ACC_PRIVATE);
        ClassChanges.Diff added = compare(classWithReturn("example.Fields", 1), withField);
        assertEquals(ClassChanges.Kind.STRUCTURE_CHANGED, added.kind);
        assertTrue(added.structuralChanges.contains("added field count:I"));
        assertTrue(added.message().contains("added field count:I"));

        ClassChanges.Diff removed = compare(withField, classWithReturn("example.Fields", 1));
        assertEquals(ClassChanges.Kind.STRUCTURE_CHANGED, removed.kind);
        assertTrue(removed.structuralChanges.contains("removed field count:I"));
    }

    @Test
    public void reportsFieldConstantAndModifierChangesAsStructural() {
        TestClassFiles.Builder first = classWithReturn("example.Constants", 1);
        first.constantField("LIMIT", "I", TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_STATIC
                | TestClassFiles.ACC_FINAL, Integer.valueOf(1));
        first.field("mutable", "I", TestClassFiles.ACC_PRIVATE);

        TestClassFiles.Builder second = classWithReturn("example.Constants", 1);
        second.constantField("LIMIT", "I", TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_STATIC
                | TestClassFiles.ACC_FINAL, Integer.valueOf(2));
        second.field("mutable", "I", TestClassFiles.ACC_PUBLIC);

        ClassChanges.Diff diff = compare(first, second);
        assertEquals(ClassChanges.Kind.STRUCTURE_CHANGED, diff.kind);
        assertTrue(diff.structuralChanges.contains("constant of field LIMIT:I changed"));
        assertTrue(diff.structuralChanges.contains("modifiers of field mutable:I changed"));
    }

    @Test
    public void reportsAddedRemovedAndModifiedMethodsAsStructural() {
        TestClassFiles.Builder first = classWithReturn("example.Methods", 1);
        TestClassFiles.Builder second = classWithReturn("example.Methods", 2);
        TestClassFiles.Code extra = second.code();
        extra.op(TestClassFiles.RETURN);
        second.method("extra", "()V", TestClassFiles.ACC_PUBLIC, extra);

        ClassChanges.Diff diff = compare(first, second);
        assertEquals(ClassChanges.Kind.STRUCTURE_CHANGED, diff.kind);
        assertTrue(diff.structuralChanges.contains("added method extra()V"));
        assertEquals(1, diff.changedMethods.size());
        assertEquals("run()I", diff.changedMethods.get(0).display());
        assertTrue(diff.message().contains("Structure changed"));
        assertTrue(diff.message().contains("added method extra()V"));
        assertTrue(diff.message().contains("method body changed: run()I"));

        ClassChanges.Diff removedDiff = compare(second, classWithReturn("example.Methods", 1));
        assertTrue(removedDiff.structuralChanges.contains("removed method extra()V"));

        TestClassFiles.Builder staticVersion = TestClassFiles.builder("example.Methods");
        TestClassFiles.Code staticRun = staticVersion.code();
        staticRun.iconst(1);
        staticRun.ireturn();
        staticVersion.method("run", "()I", TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_STATIC, staticRun);
        ClassChanges.Diff modifierDiff = compare(first, staticVersion);
        assertTrue(modifierDiff.structuralChanges.contains("modifiers of method run()I changed"));
    }

    @Test
    public void reportsNewLambdaSyntheticMethodAsStructural() {
        TestClassFiles.Builder baseline = classWithReturn("example.Lambda", 1);
        TestClassFiles.Builder withLambda = TestClassFiles.builder("example.Lambda");
        int handle = withLambda.methodHandle(6, "example.Lambda", "lambda$run$0", "()V");
        assertTrue(handle > 0);
        int methodType = withLambda.methodType("()V");
        int bootstrap = withLambda.bootstrap(handle, methodType);
        TestClassFiles.Code run = withLambda.code();
        run.invokedynamic("run", "()Ljava/lang/Runnable;", bootstrap);
        run.op(TestClassFiles.POP);
        run.iconst(1);
        run.ireturn();
        withLambda.method("run", "()I", TestClassFiles.ACC_PUBLIC, run);
        TestClassFiles.Code lambda = withLambda.code();
        lambda.op(TestClassFiles.RETURN);
        withLambda.method("lambda$run$0", "()V", TestClassFiles.ACC_STATIC | TestClassFiles.ACC_SYNTHETIC, lambda);

        ClassChanges.Diff diff = compare(baseline, withLambda);
        assertEquals(ClassChanges.Kind.STRUCTURE_CHANGED, diff.kind);
        assertTrue(diff.structuralChanges.contains("added method lambda$run$0()V"));
        assertEquals(1, diff.changedMethods.size());
        assertEquals("run()I", diff.changedMethods.get(0).display());
        assertTrue(diff.message().contains("lambda$run$0()V"));
    }

    @Test
    public void reportsClassHeaderChangesAsStructural() {
        TestClassFiles.Builder baseline = classWithReturn("example.Header", 1);
        TestClassFiles.Builder changed = classWithReturn("example.Header", 1);
        changed.superName("java.util.ArrayList");
        changed.interfaces("java.io.Serializable");
        changed.access(TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_FINAL);
        ClassChanges.Diff diff = compare(baseline, changed);
        assertEquals(ClassChanges.Kind.STRUCTURE_CHANGED, diff.kind);
        assertTrue(diff.structuralChanges.contains("superclass changed from java.lang.Object to java.util.ArrayList"));
        assertTrue(diff.structuralChanges.contains("interfaces changed from [] to [java.io.Serializable]"));
        assertTrue(diff.structuralChanges.contains("class modifiers changed from 0x21 to 0x11"));

        TestClassFiles.Builder renamed = classWithReturn("example.OtherName", 1);
        ClassChanges.Diff renamedDiff = ClassChanges.compare(
                ClassFile.parse(baseline.build()), ClassFile.parse(renamed.build()));
        assertEquals(ClassChanges.Kind.STRUCTURE_CHANGED, renamedDiff.kind);
        assertTrue(renamedDiff.structuralChanges.contains("class name changed from example.Header to example.OtherName"));
    }
}
