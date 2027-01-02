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

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Small class file writer for tests, compiled for Java 7 and dependent only on the JDK. */
final class TestClassFiles {

    static final int ACC_PUBLIC = 0x0001;
    static final int ACC_PRIVATE = 0x0002;
    static final int ACC_STATIC = 0x0008;
    static final int ACC_FINAL = 0x0010;
    static final int ACC_SUPER = 0x0020;
    static final int ACC_SYNTHETIC = 0x1000;

    static final int NOP = 0x00;
    static final int ICONST_0 = 0x03;
    static final int RETURN = 0xb1;
    static final int IRETURN = 0xac;
    static final int POP = 0x57;
    static final int DUP = 0x59;
    static final int ALOAD_0 = 0x2a;

    private TestClassFiles() {
    }

    static Builder builder(String className) {
        return new Builder(className);
    }

    static final class Entry {
        final int tag;
        final int a;
        final int b;
        final Object value;

        Entry(int tag, int a, int b, Object value) {
            this.tag = tag;
            this.a = a;
            this.b = b;
            this.value = value;
        }

        void write(DataOutputStream out) throws IOException {
            out.writeByte(tag);
            switch (tag) {
                case 1:
                    out.writeUTF((String) value);
                    break;
                case 3:
                    out.writeInt(((Integer) value).intValue());
                    break;
                case 4:
                    out.writeFloat(((Float) value).floatValue());
                    break;
                case 5:
                    out.writeLong(((Long) value).longValue());
                    break;
                case 6:
                    out.writeDouble(((Double) value).doubleValue());
                    break;
                case 7:
                case 8:
                case 16:
                case 19:
                case 20:
                    out.writeShort(a);
                    break;
                case 9:
                case 10:
                case 11:
                case 12:
                case 17:
                case 18:
                    out.writeShort(a);
                    out.writeShort(b);
                    break;
                case 15:
                    out.writeByte(a);
                    out.writeShort(b);
                    break;
                default:
                    throw new IllegalStateException("unsupported tag " + tag);
            }
        }
    }

    static final class Pool {
        private final List<Entry> entries = new ArrayList<Entry>();
        private final Map<String, Integer> cache = new HashMap<String, Integer>();

        Pool() {
            entries.add(null);
        }

        int size() {
            return entries.size();
        }

        Entry at(int index) {
            return entries.get(index);
        }

        private int add(String key, Entry entry) {
            Integer existing = cache.get(key);
            if (existing != null) {
                return existing.intValue();
            }
            entries.add(entry);
            int index = entries.size() - 1;
            cache.put(key, Integer.valueOf(index));
            if (entry.tag == 5 || entry.tag == 6) {
                entries.add(null);
            }
            return index;
        }

        int utf8(String value) {
            return add("U:" + value, new Entry(1, 0, 0, value));
        }

        int integerRef(int value) {
            return add("I:" + value, new Entry(3, 0, 0, Integer.valueOf(value)));
        }

        int floatRef(float value) {
            return add("F:" + Float.floatToRawIntBits(value),
                    new Entry(4, 0, 0, Float.valueOf(value)));
        }

        int longRef(long value) {
            return add("J:" + value, new Entry(5, 0, 0, Long.valueOf(value)));
        }

        int doubleRef(double value) {
            return add("D:" + Double.doubleToRawLongBits(value),
                    new Entry(6, 0, 0, Double.valueOf(value)));
        }

        private static String internal(String name) {
            return name.replace('.', '/');
        }

        int classRef(String name) {
            String internalName = internal(name);
            int nameIndex = utf8(internalName);
            return add("C:" + internalName, new Entry(7, nameIndex, 0, null));
        }

        int stringRef(String value) {
            int index = utf8(value);
            return add("S:" + value, new Entry(8, index, 0, null));
        }

        int nameAndType(String name, String descriptor) {
            int nameIndex = utf8(name);
            int descIndex = utf8(descriptor);
            return add("N:" + name + ":" + descriptor, new Entry(12, nameIndex, descIndex, null));
        }

        int fieldRef(String owner, String name, String descriptor) {
            String internalOwner = internal(owner);
            int classIndex = classRef(internalOwner);
            int nat = nameAndType(name, descriptor);
            return add("FD:" + internalOwner + "." + name + ":" + descriptor, new Entry(9, classIndex, nat, null));
        }

        int methodRef(String owner, String name, String descriptor) {
            String internalOwner = internal(owner);
            int classIndex = classRef(internalOwner);
            int nat = nameAndType(name, descriptor);
            return add("ME:" + internalOwner + "." + name + ":" + descriptor, new Entry(10, classIndex, nat, null));
        }

        int interfaceMethodRef(String owner, String name, String descriptor) {
            String internalOwner = internal(owner);
            int classIndex = classRef(internalOwner);
            int nat = nameAndType(name, descriptor);
            return add("IM:" + internalOwner + "." + name + ":" + descriptor, new Entry(11, classIndex, nat, null));
        }

        int methodHandle(int kind, int referenceIndex) {
            return add("H:" + kind + ":" + referenceIndex, new Entry(15, kind, referenceIndex, null));
        }

        int methodType(String descriptor) {
            int index = utf8(descriptor);
            return add("T:" + descriptor, new Entry(16, index, 0, null));
        }

        int invokeDynamic(String name, String descriptor, int bootstrapIndex) {
            int nat = nameAndType(name, descriptor);
            return add("DY:" + name + ":" + descriptor + ":" + bootstrapIndex,
                    new Entry(18, bootstrapIndex, nat, null));
        }

        int constantIndex(Object value) {
            if (value instanceof Integer) {
                return integerRef(((Integer) value).intValue());
            }
            if (value instanceof Long) {
                return longRef(((Long) value).longValue());
            }
            if (value instanceof Float) {
                return floatRef(((Float) value).floatValue());
            }
            if (value instanceof Double) {
                return doubleRef(((Double) value).doubleValue());
            }
            if (value instanceof String) {
                return stringRef((String) value);
            }
            throw new IllegalArgumentException("unsupported constant " + value);
        }
    }

    static final class ExceptionSpec {
        final int start;
        final int end;
        final int handler;
        final int catchType;

        ExceptionSpec(int start, int end, int handler, int catchType) {
            this.start = start;
            this.end = end;
            this.handler = handler;
            this.catchType = catchType;
        }
    }

    static final class Code {
        private final Builder builder;
        private final Pool pool;
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final List<ExceptionSpec> exceptions = new ArrayList<ExceptionSpec>();
        int lineNumber = -1;

        Code(Builder builder, Pool pool) {
            this.builder = builder;
            this.pool = pool;
        }

        int position() {
            return out.size();
        }

        void u1(int value) {
            out.write(value & 0xff);
        }

        void u2(int value) {
            out.write((value >>> 8) & 0xff);
            out.write(value & 0xff);
        }

        void s2(int value) {
            u2(value & 0xffff);
        }

        void s4(int value) {
            out.write((value >>> 24) & 0xff);
            out.write((value >>> 16) & 0xff);
            out.write((value >>> 8) & 0xff);
            out.write(value & 0xff);
        }

        void raw(int... bytes) {
            for (int b : bytes) {
                u1(b);
            }
        }

        void op(int opcode) {
            u1(opcode);
        }

        void nop() {
            op(NOP);
        }

        void ireturn() {
            op(IRETURN);
        }

        void returnVoid() {
            op(RETURN);
        }

        void iconst(int value) {
            if (value >= -1 && value <= 5) {
                op(value + 3);
            } else if (value >= -128 && value <= 127) {
                op(0x10);
                u1(value);
            } else if (value >= -32768 && value <= 32767) {
                op(0x11);
                s2(value);
            } else {
                ldcInt(value);
            }
        }

        void ldcString(String value) {
            emitLdc(pool.stringRef(value));
        }

        void ldcInt(int value) {
            emitLdc(pool.integerRef(value));
        }

        void ldcClass(String internalName) {
            emitLdc(pool.classRef(internalName));
        }

        void ldcFloat(float value) {
            emitLdc(pool.floatRef(value));
        }

        void ldcLong(long value) {
            op(0x14);
            u2(pool.longRef(value));
        }

        void ldcDouble(double value) {
            op(0x14);
            u2(pool.doubleRef(value));
        }

        private void emitLdc(int index) {
            if (index <= 255 && !builder.wideLdc) {
                op(0x12);
                u1(index);
            } else {
                op(0x13);
                u2(index);
            }
        }

        void getstatic(String owner, String name, String descriptor) {
            op(0xb2);
            u2(pool.fieldRef(owner, name, descriptor));
        }

        void putstatic(String owner, String name, String descriptor) {
            op(0xb3);
            u2(pool.fieldRef(owner, name, descriptor));
        }

        void getfield(String owner, String name, String descriptor) {
            op(0xb4);
            u2(pool.fieldRef(owner, name, descriptor));
        }

        void putfield(String owner, String name, String descriptor) {
            op(0xb5);
            u2(pool.fieldRef(owner, name, descriptor));
        }

        void invokevirtual(String owner, String name, String descriptor) {
            op(0xb6);
            u2(pool.methodRef(owner, name, descriptor));
        }

        void invokespecial(String owner, String name, String descriptor) {
            op(0xb7);
            u2(pool.methodRef(owner, name, descriptor));
        }

        void invokestatic(String owner, String name, String descriptor) {
            op(0xb8);
            u2(pool.methodRef(owner, name, descriptor));
        }

        void invokeinterface(String owner, String name, String descriptor, int count) {
            op(0xb9);
            u2(pool.interfaceMethodRef(owner, name, descriptor));
            u1(count);
            u1(0);
        }

        void invokedynamic(String name, String descriptor, int bootstrapIndex) {
            op(0xba);
            u2(pool.invokeDynamic(name, descriptor, bootstrapIndex));
            u2(0);
        }

        void newObject(String internalName) {
            op(0xbb);
            u2(pool.classRef(internalName));
        }

        void newarray(int typeCode) {
            op(0xbc);
            u1(typeCode);
        }

        void anewarray(String internalName) {
            op(0xbd);
            u2(pool.classRef(internalName));
        }

        void checkcast(String internalName) {
            op(0xc0);
            u2(pool.classRef(internalName));
        }

        void instanceofType(String internalName) {
            op(0xc1);
            u2(pool.classRef(internalName));
        }

        void multianewarray(String internalName, int dimensions) {
            op(0xc5);
            u2(pool.classRef(internalName));
            u1(dimensions);
        }

        void iload(int index) {
            if (index <= 255) {
                op(0x15);
                u1(index);
            } else {
                op(0xc4);
                op(0x15);
                u2(index);
            }
        }

        void istore(int index) {
            if (index <= 255) {
                op(0x36);
                u1(index);
            } else {
                op(0xc4);
                op(0x36);
                u2(index);
            }
        }

        void iinc(int index, int constant) {
            if (index <= 255 && constant >= -128 && constant <= 127) {
                op(0x84);
                u1(index);
                u1(constant);
            } else {
                op(0xc4);
                op(0x84);
                u2(index);
                s2(constant);
            }
        }

        void branch(int opcode, int relativeOffset) {
            op(opcode);
            s2(relativeOffset);
        }

        void tableswitchToNext(int low, int high) {
            int start = position();
            int count = high - low + 1;
            int padding = (4 - ((start + 1) % 4)) % 4;
            int size = 1 + padding + 4 + 4 + 4 + count * 4;
            op(0xaa);
            for (int i = 0; i < padding; i++) {
                u1(0);
            }
            s4(size);
            s4(low);
            s4(high);
            for (int i = 0; i < count; i++) {
                s4(size);
            }
        }

        void lookupswitchToNext(int... keys) {
            int start = position();
            int padding = (4 - ((start + 1) % 4)) % 4;
            int size = 1 + padding + 4 + 4 + keys.length * 8;
            op(0xab);
            for (int i = 0; i < padding; i++) {
                u1(0);
            }
            s4(size);
            s4(keys.length);
            for (int key : keys) {
                s4(key);
                s4(size);
            }
        }

        void exception(int startPc, int endPc, int handlerPc, String catchTypeInternalName) {
            exceptions.add(new ExceptionSpec(startPc, endPc, handlerPc,
                    catchTypeInternalName == null ? 0 : pool.classRef(catchTypeInternalName)));
        }

        Code lineNumber(int line) {
            this.lineNumber = line;
            return this;
        }
    }

    static final class FieldSpec {
        final String name;
        final String descriptor;
        final int access;
        final int constant;

        FieldSpec(String name, String descriptor, int access, int constant) {
            this.name = name;
            this.descriptor = descriptor;
            this.access = access;
            this.constant = constant;
        }
    }

    static final class MethodSpec {
        final String name;
        final String descriptor;
        final int access;
        final Code code;

        MethodSpec(String name, String descriptor, int access, Code code) {
            this.name = name;
            this.descriptor = descriptor;
            this.access = access;
            this.code = code;
        }
    }

    static final class BootstrapSpec {
        final int methodRef;
        final int[] args;

        BootstrapSpec(int methodRef, int[] args) {
            this.methodRef = methodRef;
            this.args = args;
        }
    }

    static final class Builder {
        private final String internalName;
        private String superName = "java/lang/Object";
        private int access = ACC_PUBLIC | ACC_SUPER;
        private int majorVersion = 51;
        private final List<String> interfaces = new ArrayList<String>();
        private final List<FieldSpec> fields = new ArrayList<FieldSpec>();
        private final List<MethodSpec> methods = new ArrayList<MethodSpec>();
        private final List<BootstrapSpec> bootstraps = new ArrayList<BootstrapSpec>();
        final Pool pool = new Pool();
        boolean wideLdc;

        Builder(String className) {
            this.internalName = className.replace('.', '/');
        }

        Builder superName(String name) {
            this.superName = name.replace('.', '/');
            return this;
        }

        Builder access(int flags) {
            this.access = flags;
            return this;
        }

        Builder majorVersion(int version) {
            this.majorVersion = version;
            return this;
        }

        Builder interfaces(String... names) {
            for (String name : names) {
                interfaces.add(name.replace('.', '/'));
            }
            return this;
        }

        Builder wideLdc(boolean value) {
            this.wideLdc = value;
            return this;
        }

        Builder preloadString(String value) {
            pool.stringRef(value);
            return this;
        }

        Builder preloadField(String owner, String name, String descriptor) {
            pool.fieldRef(owner.replace('.', '/'), name, descriptor);
            return this;
        }

        Builder preloadMethod(String owner, String name, String descriptor) {
            pool.methodRef(owner.replace('.', '/'), name, descriptor);
            return this;
        }

        Builder field(String name, String descriptor) {
            return constantField(name, descriptor, ACC_PUBLIC, null);
        }

        Builder field(String name, String descriptor, int flags) {
            return constantField(name, descriptor, flags, null);
        }

        Builder constantField(String name, String descriptor, int flags, Object value) {
            int index = value == null ? 0 : pool.constantIndex(value);
            fields.add(new FieldSpec(name, descriptor, flags, index));
            return this;
        }

        Code code() {
            return new Code(this, pool);
        }

        Builder method(String name, String descriptor, int flags, Code code) {
            methods.add(new MethodSpec(name, descriptor, flags, code));
            return this;
        }

        int methodHandle(int kind, String owner, String name, String descriptor) {
            int reference = pool.methodRef(owner.replace('.', '/'), name, descriptor);
            return pool.methodHandle(kind, reference);
        }

        int methodType(String descriptor) {
            return pool.methodType(descriptor);
        }

        int bootstrap(int methodRef, int... args) {
            int index = bootstraps.size();
            bootstraps.add(new BootstrapSpec(methodRef, args));
            return index;
        }

        byte[] build() {
            try {
                int thisClass = pool.classRef(internalName);
                int superClass = superName == null ? 0 : pool.classRef(superName);
                int[] interfaceIndexes = new int[interfaces.size()];
                for (int i = 0; i < interfaces.size(); i++) {
                    interfaceIndexes[i] = pool.classRef(interfaces.get(i));
                }
                for (FieldSpec field : fields) {
                    pool.utf8(field.name);
                    pool.utf8(field.descriptor);
                    if (field.constant != 0) {
                        pool.utf8("ConstantValue");
                    }
                }
                for (MethodSpec method : methods) {
                    pool.utf8(method.name);
                    pool.utf8(method.descriptor);
                    if (method.code != null) {
                        pool.utf8("Code");
                        if (method.code.lineNumber >= 0) {
                            pool.utf8("LineNumberTable");
                        }
                    }
                }
                if (!bootstraps.isEmpty()) {
                    pool.utf8("BootstrapMethods");
                }

                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(bytes);
                out.writeInt(0xCAFEBABE);
                out.writeShort(0);
                out.writeShort(majorVersion);
                out.writeShort(pool.size());
                for (int i = 1; i < pool.size(); i++) {
                    Entry entry = pool.at(i);
                    if (entry != null) {
                        entry.write(out);
                    }
                }
                out.writeShort(access);
                out.writeShort(thisClass);
                out.writeShort(superClass);
                out.writeShort(interfaceIndexes.length);
                for (int index : interfaceIndexes) {
                    out.writeShort(index);
                }
                out.writeShort(fields.size());
                for (FieldSpec field : fields) {
                    out.writeShort(field.access);
                    out.writeShort(pool.utf8(field.name));
                    out.writeShort(pool.utf8(field.descriptor));
                    if (field.constant != 0) {
                        out.writeShort(1);
                        out.writeShort(pool.utf8("ConstantValue"));
                        out.writeInt(2);
                        out.writeShort(field.constant);
                    } else {
                        out.writeShort(0);
                    }
                }
                out.writeShort(methods.size());
                for (MethodSpec method : methods) {
                    out.writeShort(method.access);
                    out.writeShort(pool.utf8(method.name));
                    out.writeShort(pool.utf8(method.descriptor));
                    if (method.code == null) {
                        out.writeShort(0);
                    } else {
                        out.writeShort(1);
                        out.writeShort(pool.utf8("Code"));
                        byte[] code = codeAttribute(method.code);
                        out.writeInt(code.length);
                        out.write(code);
                    }
                }
                if (bootstraps.isEmpty()) {
                    out.writeShort(0);
                } else {
                    out.writeShort(1);
                    out.writeShort(pool.utf8("BootstrapMethods"));
                    byte[] attributes = bootstrapAttribute();
                    out.writeInt(attributes.length);
                    out.write(attributes);
                }
                out.flush();
                return bytes.toByteArray();
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        private byte[] codeAttribute(Code code) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeShort(16);
            out.writeShort(16);
            byte[] instructions = code.out.toByteArray();
            out.writeInt(instructions.length);
            out.write(instructions);
            out.writeShort(code.exceptions.size());
            for (ExceptionSpec exception : code.exceptions) {
                out.writeShort(exception.start);
                out.writeShort(exception.end);
                out.writeShort(exception.handler);
                out.writeShort(exception.catchType);
            }
            if (code.lineNumber < 0) {
                out.writeShort(0);
            } else {
                out.writeShort(1);
                out.writeShort(pool.utf8("LineNumberTable"));
                out.writeInt(6);
                out.writeShort(1);
                out.writeShort(0);
                out.writeShort(code.lineNumber);
            }
            out.flush();
            return bytes.toByteArray();
        }

        private byte[] bootstrapAttribute() throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeShort(bootstraps.size());
            for (BootstrapSpec bootstrap : bootstraps) {
                out.writeShort(bootstrap.methodRef);
                out.writeShort(bootstrap.args.length);
                for (int arg : bootstrap.args) {
                    out.writeShort(arg);
                }
            }
            out.flush();
            return bytes.toByteArray();
        }
    }
}
