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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ClassFileTest {

    private static TestClassFiles.Builder sample() {
        TestClassFiles.Builder b = TestClassFiles.builder("example.Sample");
        b.field("value", "I", TestClassFiles.ACC_PRIVATE);
        b.constantField("LIMIT", "I", TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_STATIC
                | TestClassFiles.ACC_FINAL, Integer.valueOf(42));
        TestClassFiles.Code add = b.code();
        add.iload(1);
        add.iconst(1);
        add.op(0x60);
        add.ireturn();
        add.lineNumber(10);
        b.method("add", "(I)I", TestClassFiles.ACC_PUBLIC, add);
        TestClassFiles.Code init = b.code();
        init.op(TestClassFiles.ALOAD_0);
        init.invokespecial("java.lang.Object", "<init>", "()V");
        init.op(TestClassFiles.RETURN);
        b.method("<init>", "()V", TestClassFiles.ACC_PUBLIC, init);
        return b;
    }

    private static byte[] readResource(String name) throws IOException {
        InputStream in = ClassFileTest.class.getResourceAsStream(name);
        assertNotNull("missing resource " + name, in);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    private static ClassFile.MethodInfo method(ClassFile file, String name) {
        for (ClassFile.MethodInfo method : file.methods) {
            if (method.name.equals(name)) {
                return method;
            }
        }
        return null;
    }

    private static ClassFile.FieldInfo field(ClassFile file, String name) {
        for (ClassFile.FieldInfo field : file.fields) {
            if (field.name.equals(name)) {
                return field;
            }
        }
        return null;
    }

    @Test
    public void parsesHeaderFieldsAndMethods() {
        ClassFile file = ClassFile.parse(sample().build());
        assertEquals("example.Sample", file.name);
        assertEquals("java.lang.Object", file.superName);
        assertEquals(TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_SUPER, file.accessFlags);
        assertEquals(51, file.majorVersion);
        assertTrue(file.interfaces.isEmpty());
        assertEquals(2, file.fields.size());
        ClassFile.FieldInfo value = field(file, "value");
        assertNotNull(value);
        assertEquals("I", value.descriptor);
        assertEquals("value:I", value.display());
        assertNull(value.constant);
        ClassFile.FieldInfo limit = field(file, "LIMIT");
        assertNotNull(limit);
        assertEquals("int:42", limit.constant);
        assertEquals("LIMIT:I", limit.display());

        assertEquals(2, file.methods.size());
        ClassFile.MethodInfo add = method(file, "add");
        assertNotNull(add);
        assertEquals("add(I)I", add.display());
        assertTrue(add.body.contains("iload 1"));
        assertTrue(add.body.contains("iconst_1"));
        assertTrue(add.body.contains("ireturn"));
        ClassFile.MethodInfo init = method(file, "<init>");
        assertNotNull(init);
        assertTrue(init.body.contains("invokespecial method:java.lang.Object.<init>:()V"));
        assertTrue(init.body.contains("return"));
    }

    @Test
    public void parsesRealCompiledClassFile() throws Exception {
        ClassFile file = ClassFile.parse(readResource("ClassFile.class"));
        assertEquals("io.github.dbuedenbender.swingpilot.ClassFile", file.name);
        assertEquals("java.lang.Object", file.superName);
        assertFalse(file.fields.isEmpty());
        assertTrue(file.methods.size() > 10);
        assertNotNull(method(file, "parse"));
        assertNotNull(method(file, "decode"));
        assertTrue(method(file, "decode").body.contains("switch"));
    }

    @Test
    public void ignoresLineNumbersConstantPoolOrderAndLdcWidth() {
        TestClassFiles.Builder base = TestClassFiles.builder("example.Same");
        TestClassFiles.Code code = base.code();
        code.getstatic("java.lang.System", "out", "Ljava/io/PrintStream;");
        code.ldcString("hello");
        code.invokevirtual("java.io.PrintStream", "println", "(Ljava/lang/String;)V");
        code.op(TestClassFiles.RETURN);
        code.lineNumber(10);
        base.method("run", "()V", TestClassFiles.ACC_PUBLIC, code);

        TestClassFiles.Builder variant = TestClassFiles.builder("example.Same");
        variant.preloadMethod("java.io.PrintStream", "println", "(Ljava/lang/String;)V");
        variant.preloadField("java.lang.System", "out", "Ljava/io/PrintStream;");
        variant.preloadString("hello");
        variant.wideLdc(true);
        TestClassFiles.Code other = variant.code();
        other.getstatic("java.lang.System", "out", "Ljava/io/PrintStream;");
        other.ldcString("hello");
        other.invokevirtual("java.io.PrintStream", "println", "(Ljava/lang/String;)V");
        other.op(TestClassFiles.RETURN);
        other.lineNumber(999);
        variant.method("run", "()V", TestClassFiles.ACC_PUBLIC, other);

        byte[] firstBytes = base.build();
        byte[] secondBytes = variant.build();
        assertFalse(Arrays.equals(firstBytes, secondBytes));
        ClassFile first = ClassFile.parse(firstBytes);
        ClassFile second = ClassFile.parse(secondBytes);
        ClassChanges.Diff diff = ClassChanges.compare(first, second);
        assertEquals(ClassChanges.Kind.UNCHANGED, diff.kind);
        assertTrue(diff.structuralChanges.isEmpty());
        assertTrue(diff.changedMethods.isEmpty());
        assertEquals(first.methods.get(0).body, second.methods.get(0).body);
    }

    @Test
    public void parsesAllConstantKindsAndInvokeDynamicBootstrap() {
        TestClassFiles.Builder b = TestClassFiles.builder("example.Sample");
        b.superName("java.lang.Object");
        b.interfaces("java.io.Serializable", "java.lang.Runnable");
        b.constantField("I", "I", TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_STATIC
                | TestClassFiles.ACC_FINAL, Integer.valueOf(7));
        b.constantField("J", "J", TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_STATIC
                | TestClassFiles.ACC_FINAL, Long.valueOf(1234567890123L));
        b.constantField("F", "F", TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_STATIC
                | TestClassFiles.ACC_FINAL, Float.valueOf(1.5f));
        b.constantField("D", "D", TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_STATIC
                | TestClassFiles.ACC_FINAL, Double.valueOf(2.5d));
        b.constantField("S", "Ljava/lang/String;", TestClassFiles.ACC_PUBLIC | TestClassFiles.ACC_STATIC
                | TestClassFiles.ACC_FINAL, "text");

        int handle = b.methodHandle(6, "example.Sample", "lambda$run$0", "()V");
        int methodType = b.methodType("()V");
        int bootstrap = b.bootstrap(handle, methodType);
        TestClassFiles.Code run = b.code();
        run.invokedynamic("run", "()Ljava/lang/Runnable;", bootstrap);
        run.op(TestClassFiles.POP);
        run.op(TestClassFiles.RETURN);
        b.method("run", "()Ljava/lang/Runnable;", TestClassFiles.ACC_PUBLIC, run);

        TestClassFiles.Code lambda = b.code();
        lambda.op(TestClassFiles.RETURN);
        b.method("lambda$run$0", "()V", TestClassFiles.ACC_STATIC | TestClassFiles.ACC_SYNTHETIC, lambda);

        ClassFile file = ClassFile.parse(b.build());
        assertEquals(Arrays.asList("java.io.Serializable", "java.lang.Runnable"), file.interfaces);
        assertEquals("int:7", field(file, "I").constant);
        assertEquals("long:1234567890123", field(file, "J").constant);
        assertTrue(field(file, "F").constant.startsWith("float:"));
        assertTrue(field(file, "D").constant.startsWith("double:"));
        assertEquals("string:text", field(file, "S").constant);
        String body = method(file, "run").body;
        assertTrue(body, body.contains("invokedynamic indy:run:()Ljava/lang/Runnable;|bsm(handle(6,method:example.Sample.lambda$run$0:()V),methodtype:()V)"));
    }

    @Test
    public void parsesWideInstructionsSwitchesExceptionsAndOpcodeFamilies() {
        TestClassFiles.Builder b = TestClassFiles.builder("example.Opcodes");
        TestClassFiles.Code c = b.code();
        c.nop();
        c.iconst(1);
        c.istore(0);
        c.iload(0);
        c.iinc(0, 1);
        c.iinc(300, 1000);
        c.iload(300);
        c.istore(300);
        c.tableswitchToNext(0, 2);
        c.lookupswitchToNext(10, 20);
        c.newObject("java.lang.Object");
        c.op(TestClassFiles.POP);
        c.ldcClass("java.lang.String");
        c.checkcast("java.lang.String");
        c.op(TestClassFiles.POP);
        c.iconst(1);
        c.newarray(10);
        c.op(TestClassFiles.POP);
        c.iconst(1);
        c.anewarray("java.lang.String");
        c.op(TestClassFiles.POP);
        c.iconst(1);
        c.iconst(1);
        c.multianewarray("[[Ljava/lang/String;", 2);
        c.op(TestClassFiles.POP);
        c.ldcLong(1234567890123L);
        c.op(0x58);
        c.ldcDouble(3.5d);
        c.op(0x58);
        c.ldcFloat(1.5f);
        c.iconst(0);
        c.invokevirtual("java.lang.String", "length", "()I");
        c.invokestatic("java.lang.Math", "abs", "(I)I");
        c.invokeinterface("java.util.List", "size", "()I", 1);
        c.ldcInt(100000);
        c.iconst(0);
        c.branch(0x99, 3);
        c.branch(0xa7, 3);
        c.branch(0xc6, 3);
        c.iconst(0);
        c.op(0x74);
        c.exception(0, c.position(), 0, "java.lang.Exception");
        c.op(TestClassFiles.RETURN);
        b.method("run", "()V", TestClassFiles.ACC_PUBLIC, c);

        ClassFile file = ClassFile.parse(b.build());
        String body = method(file, "run").body;
        assertTrue(body, body.contains("iinc 300 1000"));
        assertTrue(body, body.contains("iload 300"));
        assertTrue(body, body.contains("switch default:"));
        assertTrue(body, body.contains("invokeinterface imethod:java.util.List.size:()I"));
        assertTrue(body, body.contains("ifnull "));
        assertTrue(body, body.contains("exceptions: [0,"));
        assertTrue(body, body.contains("java.lang.Exception"));
    }

    @Test
    public void abstractAndNativeMethodsHaveNoBody() {
        TestClassFiles.Builder b = TestClassFiles.builder("example.AbstractSample");
        b.access(TestClassFiles.ACC_PUBLIC | 0x0400);
        b.method("missing", "()V", TestClassFiles.ACC_PUBLIC | 0x0400, null);
        b.method("nativeCall", "()V", TestClassFiles.ACC_PUBLIC | 0x0100, null);
        ClassFile file = ClassFile.parse(b.build());
        assertNull(method(file, "missing").body);
        assertNull(method(file, "nativeCall").body);
    }

    @Test
    public void parsesClassWithDirectMethodReferencesAndFields() {
        TestClassFiles.Builder b = TestClassFiles.builder("example.Fields");
        b.field("value", "I", TestClassFiles.ACC_PRIVATE);
        TestClassFiles.Code c = b.code();
        c.getstatic("example.Fields", "value", "I");
        c.putstatic("example.Fields", "value", "I");
        c.getfield("example.Fields", "value", "I");
        c.putfield("example.Fields", "value", "I");
        c.iconst(1);
        c.iconst(2);
        c.op(0xb6);
        c.u2(b.pool.methodRef("example.Fields", "run", "()V"));
        c.op(TestClassFiles.RETURN);
        b.method("run", "()V", TestClassFiles.ACC_PUBLIC, c);
        ClassFile file = ClassFile.parse(b.build());
        String body = method(file, "run").body;
        assertTrue(body, body.contains("getstatic field:example.Fields.value:I"));
        assertTrue(body, body.contains("putstatic field:example.Fields.value:I"));
        assertTrue(body, body.contains("getfield field:example.Fields.value:I"));
        assertTrue(body, body.contains("putfield field:example.Fields.value:I"));
    }

    @Test
    public void malformedClassFilesAreRejectedWithFormatException() {
        expectFormat(null);
        expectFormat(new byte[0]);
        expectFormat(new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
        byte[] valid = sample().build();
        byte[] wrongMagic = valid.clone();
        wrongMagic[0] = 0;
        expectFormat(wrongMagic);
        for (int cut : new int[]{0, 4, 9, 11, valid.length / 2, valid.length - 1}) {
            expectFormat(Arrays.copyOf(valid, cut));
        }
        byte[] trailing = Arrays.copyOf(valid, valid.length + 1);
        expectFormat(trailing);

        byte[] badTag = new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 51, 0, 2, 99};
        expectFormat(badTag);
        byte[] badUtf8 = new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 51, 0, 2, 1, 0, 1,
                (byte) 0x80, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};
        expectFormat(badUtf8);

        TestClassFiles.Builder invalidOpcode = TestClassFiles.builder("example.Bad");
        TestClassFiles.Code bad = invalidOpcode.code();
        bad.op(0xfe);
        invalidOpcode.method("run", "()V", TestClassFiles.ACC_PUBLIC, bad);
        expectFormat(invalidOpcode.build());

        TestClassFiles.Builder badTargetBuilder = TestClassFiles.builder("example.BadTarget");
        TestClassFiles.Code target = badTargetBuilder.code();
        target.branch(0xa7, 100);
        target.op(TestClassFiles.RETURN);
        badTargetBuilder.method("run", "()V", TestClassFiles.ACC_PUBLIC, target);
        expectFormat(badTargetBuilder.build());

        TestClassFiles.Builder badSwitchBuilder = TestClassFiles.builder("example.BadSwitch");
        TestClassFiles.Code sw = badSwitchBuilder.code();
        sw.op(0xaa);
        sw.u1(0);
        sw.u1(0);
        sw.u1(0);
        sw.s4(0);
        sw.s4(5);
        sw.s4(1);
        badSwitchBuilder.method("run", "()V", TestClassFiles.ACC_PUBLIC, sw);
        expectFormat(badSwitchBuilder.build());

        TestClassFiles.Builder badArrayBuilder = TestClassFiles.builder("example.BadArray");
        TestClassFiles.Code array = badArrayBuilder.code();
        array.iconst(1);
        array.newarray(99);
        array.op(TestClassFiles.RETURN);
        badArrayBuilder.method("run", "()V", TestClassFiles.ACC_PUBLIC, array);
        expectFormat(badArrayBuilder.build());

        TestClassFiles.Builder badWideBuilder = TestClassFiles.builder("example.BadWide");
        TestClassFiles.Code wide = badWideBuilder.code();
        wide.op(0xc4);
        wide.u1(0);
        wide.op(TestClassFiles.RETURN);
        badWideBuilder.method("run", "()V", TestClassFiles.ACC_PUBLIC, wide);
        expectFormat(badWideBuilder.build());

        TestClassFiles.Builder badLookupBuilder = TestClassFiles.builder("example.BadLookup");
        TestClassFiles.Code lookup = badLookupBuilder.code();
        lookup.op(0xab);
        lookup.u1(0);
        lookup.u1(0);
        lookup.u1(0);
        lookup.s4(0);
        lookup.s4(-1);
        badLookupBuilder.method("run", "()V", TestClassFiles.ACC_PUBLIC, lookup);
        expectFormat(badLookupBuilder.build());
    }

    private static void expectFormat(byte[] bytes) {
        try {
            ClassFile.parse(bytes);
            fail("expected FormatException");
        } catch (ClassFile.FormatException e) {
            assertTrue(e.getMessage().startsWith("Invalid class file:"));
        }
    }
}
