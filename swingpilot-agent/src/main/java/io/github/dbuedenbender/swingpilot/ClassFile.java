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

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Dependency-free reader for the JVM class file format, written for Java 7. It keeps the class header,
 * fields and methods; every method body is normalised into a symbolic instruction listing. Line numbers,
 * local variable tables and other debug attributes are ignored, and constant pool references are resolved
 * to their symbolic names, so the order of the constant pool and the width of a constant instruction
 * ({@code ldc} or {@code ldc_w}) do not affect the comparison.
 */
final class ClassFile {

    /** Malformed or unsupported class file input. */
    static final class FormatException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        FormatException(String message) {
            super("Invalid class file: " + message);
        }
    }

    static final class FieldInfo {
        final String name;
        final String descriptor;
        final int accessFlags;
        final String constant;

        FieldInfo(String name, String descriptor, int accessFlags, String constant) {
            this.name = name;
            this.descriptor = descriptor;
            this.accessFlags = accessFlags;
            this.constant = constant;
        }

        String display() {
            return name + ":" + descriptor;
        }
    }

    static final class MethodInfo {
        final String name;
        final String descriptor;
        final int accessFlags;
        final String body;

        MethodInfo(String name, String descriptor, int accessFlags, String body) {
            this.name = name;
            this.descriptor = descriptor;
            this.accessFlags = accessFlags;
            this.body = body;
        }

        String display() {
            return name + descriptor;
        }
    }

    private static final class Pair {
        final int a;
        final int b;

        Pair(int a, int b) {
            this.a = a;
            this.b = b;
        }
    }

    private static final class Bootstrap {
        final int methodRef;
        final int[] args;

        Bootstrap(int methodRef, int[] args) {
            this.methodRef = methodRef;
            this.args = args;
        }
    }

    private static final class ExceptionEntry {
        final int startPc;
        final int endPc;
        final int handlerPc;
        final int catchType;

        ExceptionEntry(int startPc, int endPc, int handlerPc, int catchType) {
            this.startPc = startPc;
            this.endPc = endPc;
            this.handlerPc = handlerPc;
            this.catchType = catchType;
        }
    }

    private static final class RawCode {
        final byte[] code;
        final List<ExceptionEntry> exceptions;

        RawCode(byte[] code, List<ExceptionEntry> exceptions) {
            this.code = code;
            this.exceptions = exceptions;
        }
    }

    private static final class RawMethod {
        final int accessFlags;
        final String name;
        final String descriptor;
        final RawCode code;

        RawMethod(int accessFlags, String name, String descriptor, RawCode code) {
            this.accessFlags = accessFlags;
            this.name = name;
            this.descriptor = descriptor;
            this.code = code;
        }
    }

    private static final class RawField {
        final int accessFlags;
        final String name;
        final String descriptor;
        final String constant;

        RawField(int accessFlags, String name, String descriptor, String constant) {
            this.accessFlags = accessFlags;
            this.name = name;
            this.descriptor = descriptor;
            this.constant = constant;
        }
    }

    private static final class Instruction {
        final int offset;
        final String name;
        String operand;
        int target = -1;
        int defaultTarget = -1;
        int[] keys;
        int[] targets;

        Instruction(int offset, String name) {
            this.offset = offset;
            this.name = name;
        }
    }

    final int majorVersion;
    final int accessFlags;
    final String name;
    final String superName;
    final List<String> interfaces;
    final List<FieldInfo> fields;
    final List<MethodInfo> methods;

    private final Reader in;
    private final int[] tags;
    private final Object[] cp;
    private final List<Bootstrap> bootstraps = new ArrayList<Bootstrap>();

    private ClassFile(Reader in) {
        this.in = in;
        if (in.u4() != 0xCAFEBABEL) {
            throw fail("bad magic");
        }
        in.u2();
        this.majorVersion = in.u2();
        int cpCount = in.u2();
        if (cpCount <= 0) {
            throw fail("empty constant pool");
        }
        this.tags = new int[cpCount];
        this.cp = new Object[cpCount];
        readConstantPool(cpCount);
        this.accessFlags = in.u2();
        int thisClass = in.u2();
        int superClass = in.u2();
        this.name = className(thisClass);
        this.superName = superClass == 0 ? null : className(superClass);
        int interfaceCount = in.u2();
        List<String> names = new ArrayList<String>(interfaceCount);
        for (int i = 0; i < interfaceCount; i++) {
            names.add(className(in.u2()));
        }
        this.interfaces = Collections.unmodifiableList(names);

        int fieldCount = in.u2();
        List<RawField> rawFields = new ArrayList<RawField>(fieldCount);
        for (int i = 0; i < fieldCount; i++) {
            rawFields.add(readRawField());
        }
        int methodCount = in.u2();
        List<RawMethod> rawMethods = new ArrayList<RawMethod>(methodCount);
        for (int i = 0; i < methodCount; i++) {
            rawMethods.add(readRawMethod());
        }
        readClassAttributes();
        if (in.remaining() != 0) {
            throw fail("trailing bytes after class attributes");
        }

        List<FieldInfo> fieldInfos = new ArrayList<FieldInfo>(rawFields.size());
        for (RawField raw : rawFields) {
            fieldInfos.add(new FieldInfo(raw.name, raw.descriptor, raw.accessFlags, raw.constant));
        }
        this.fields = Collections.unmodifiableList(fieldInfos);

        List<MethodInfo> methodInfos = new ArrayList<MethodInfo>(rawMethods.size());
        for (RawMethod raw : rawMethods) {
            String body = raw.code == null ? null : normalizeCode(raw.code);
            methodInfos.add(new MethodInfo(raw.name, raw.descriptor, raw.accessFlags, body));
        }
        this.methods = Collections.unmodifiableList(methodInfos);
    }

    static ClassFile parse(byte[] bytes) {
        if (bytes == null) {
            throw fail("no bytes");
        }
        return new ClassFile(new Reader(bytes));
    }

    private static FormatException fail(String message) {
        return new FormatException(message);
    }

    private void readConstantPool(int cpCount) {
        for (int i = 1; i < cpCount; i++) {
            int tag = in.u1();
            tags[i] = tag;
            switch (tag) {
                case 1:
                    cp[i] = in.readUtf8();
                    break;
                case 3:
                    cp[i] = Integer.valueOf(in.s4());
                    break;
                case 4:
                    cp[i] = Float.valueOf(Float.intBitsToFloat(in.s4()));
                    break;
                case 5:
                    cp[i] = Long.valueOf(((long) in.s4() << 32) | (in.s4() & 0xffffffffL));
                    i++;
                    if (i >= cpCount) {
                        throw fail("long constant exceeds the constant pool");
                    }
                    break;
                case 6:
                    cp[i] = Double.valueOf(Double.longBitsToDouble(((long) in.s4() << 32) | (in.s4() & 0xffffffffL)));
                    i++;
                    if (i >= cpCount) {
                        throw fail("double constant exceeds the constant pool");
                    }
                    break;
                case 7:
                case 8:
                case 16:
                case 19:
                case 20:
                    cp[i] = Integer.valueOf(in.u2());
                    break;
                case 9:
                case 10:
                case 11:
                case 12:
                case 17:
                case 18:
                    cp[i] = new Pair(in.u2(), in.u2());
                    break;
                case 15:
                    cp[i] = new Pair(in.u1(), in.u2());
                    break;
                default:
                    throw fail("unsupported constant pool tag " + tag);
            }
        }
    }

    private RawField readRawField() {
        int access = in.u2();
        String fieldName = utf8(in.u2());
        String descriptor = utf8(in.u2());
        int attributes = in.u2();
        String constant = null;
        for (int i = 0; i < attributes; i++) {
            String attrName = utf8(in.u2());
            long length = in.u4();
            int end = in.endOf(length);
            if ("ConstantValue".equals(attrName)) {
                if (length != 2) {
                    throw fail("invalid ConstantValue attribute length");
                }
                constant = constant(in.u2(), 0);
            }
            in.pos = end;
        }
        return new RawField(access, fieldName, descriptor, constant);
    }

    private RawMethod readRawMethod() {
        int access = in.u2();
        String methodName = utf8(in.u2());
        String descriptor = utf8(in.u2());
        int attributes = in.u2();
        RawCode code = null;
        for (int i = 0; i < attributes; i++) {
            String attrName = utf8(in.u2());
            long length = in.u4();
            int end = in.endOf(length);
            if ("Code".equals(attrName)) {
                if (code != null) {
                    throw fail("method has more than one Code attribute");
                }
                code = readCode(end);
            }
            in.pos = end;
        }
        return new RawMethod(access, methodName, descriptor, code);
    }

    private RawCode readCode(int attributeEnd) {
        in.u2(); // max_stack, derived from the code
        in.u2(); // max_locals, part of the code layout only
        long codeLength = in.u4();
        if (codeLength < 0 || codeLength > Integer.MAX_VALUE || in.pos + (int) codeLength > attributeEnd) {
            throw fail("invalid code length");
        }
        byte[] code = in.bytes((int) codeLength);
        int exceptionCount = in.u2();
        List<ExceptionEntry> exceptions = new ArrayList<ExceptionEntry>(exceptionCount);
        for (int i = 0; i < exceptionCount; i++) {
            exceptions.add(new ExceptionEntry(in.u2(), in.u2(), in.u2(), in.u2()));
        }
        int attributes = in.u2();
        for (int i = 0; i < attributes; i++) {
            in.u2();
            long length = in.u4();
            in.endOf(length);
            in.skip(length);
        }
        if (in.pos != attributeEnd) {
            throw fail("Code attribute has an invalid length");
        }
        return new RawCode(code, exceptions);
    }

    private void readClassAttributes() {
        int count = in.u2();
        for (int i = 0; i < count; i++) {
            String attrName = utf8(in.u2());
            long length = in.u4();
            int end = in.endOf(length);
            if ("BootstrapMethods".equals(attrName)) {
                int number = in.u2();
                for (int b = 0; b < number; b++) {
                    int methodRef = in.u2();
                    int argCount = in.u2();
                    int[] args = new int[argCount];
                    for (int a = 0; a < argCount; a++) {
                        args[a] = in.u2();
                    }
                    bootstraps.add(new Bootstrap(methodRef, args));
                }
                if (in.pos != end) {
                    throw fail("BootstrapMethods attribute has an invalid length");
                }
            }
            in.pos = end;
        }
    }

    private String utf8(int index) {
        if (index <= 0 || index >= tags.length || tags[index] != 1) {
            throw fail("constant pool entry " + index + " is not UTF-8");
        }
        return (String) cp[index];
    }

    private int cpIndex(int index, int expectedTag) {
        if (index <= 0 || index >= tags.length || tags[index] != expectedTag) {
            throw fail("constant pool entry " + index + " has an unexpected type");
        }
        return ((Integer) cp[index]).intValue();
    }

    private Pair cpPair(int index, int expectedTag) {
        if (index <= 0 || index >= tags.length || tags[index] != expectedTag) {
            throw fail("constant pool entry " + index + " has an unexpected type");
        }
        return (Pair) cp[index];
    }

    private String className(int classIndex) {
        String internal = utf8(cpIndex(classIndex, 7));
        return internal.replace('/', '.');
    }

    private String nameAndType(int index) {
        Pair p = cpPair(index, 12);
        return utf8(p.a) + ":" + utf8(p.b);
    }

    private String memberRef(int index) {
        if (index <= 0 || index >= tags.length) {
            throw fail("invalid member reference " + index);
        }
        int tag = tags[index];
        if (tag != 9 && tag != 10 && tag != 11) {
            throw fail("constant pool entry " + index + " is not a member reference");
        }
        Pair p = (Pair) cp[index];
        String owner = className(p.a);
        Pair nat = cpPair(p.b, 12);
        String prefix = tag == 9 ? "field:" : tag == 10 ? "method:" : "imethod:";
        return prefix + owner + "." + utf8(nat.a) + ":" + utf8(nat.b);
    }

    private String constant(int index, int depth) {
        if (depth > 32) {
            throw fail("constant pool nesting is too deep");
        }
        if (index <= 0 || index >= tags.length) {
            throw fail("invalid constant pool index " + index);
        }
        switch (tags[index]) {
            case 3:
                return "int:" + cp[index];
            case 4:
                return "float:" + Integer.toHexString(Float.floatToRawIntBits(((Float) cp[index]).floatValue()));
            case 5:
                return "long:" + cp[index];
            case 6:
                return "double:" + Long.toHexString(Double.doubleToRawLongBits(((Double) cp[index]).doubleValue()));
            case 7:
                return "class:" + className(index);
            case 8:
                return "string:" + utf8(cpIndex(index, 8));
            case 9:
            case 10:
            case 11:
                return memberRef(index);
            case 12:
                return "nat:" + nameAndType(index);
            case 15: {
                Pair p = cpPair(index, 15);
                return "handle(" + p.a + "," + constant(p.b, depth + 1) + ")";
            }
            case 16:
                return "methodtype:" + utf8(cpIndex(index, 16));
            case 17: {
                Pair p = cpPair(index, 17);
                return "dynamic:" + nameAndType(p.b) + "|" + bootstrap(p.a, depth + 1);
            }
            case 18: {
                Pair p = cpPair(index, 18);
                return "indy:" + nameAndType(p.b) + "|" + bootstrap(p.a, depth + 1);
            }
            case 19:
                return "module:" + utf8(cpIndex(index, 19));
            case 20:
                return "package:" + utf8(cpIndex(index, 20));
            default:
                throw fail("constant pool entry " + index + " is not a loadable constant");
        }
    }

    private String bootstrap(int bootstrapIndex, int depth) {
        if (bootstrapIndex < 0 || bootstrapIndex >= bootstraps.size()) {
            throw fail("invalid bootstrap method index " + bootstrapIndex);
        }
        Bootstrap b = bootstraps.get(bootstrapIndex);
        StringBuilder sb = new StringBuilder("bsm(");
        sb.append(constant(b.methodRef, depth + 1));
        for (int arg : b.args) {
            sb.append(',').append(constant(arg, depth + 1));
        }
        return sb.append(')').toString();
    }

    private String normalizeCode(RawCode raw) {
        List<Instruction> instructions = decode(raw.code);
        Map<Integer, Integer> indexAt = new HashMap<Integer, Integer>();
        for (int i = 0; i < instructions.size(); i++) {
            indexAt.put(Integer.valueOf(instructions.get(i).offset), Integer.valueOf(i));
        }
        indexAt.put(Integer.valueOf(raw.code.length), Integer.valueOf(instructions.size()));
        StringBuilder body = new StringBuilder();
        for (Instruction insn : instructions) {
            body.append(insn.name);
            if (insn.target >= 0) {
                body.append(' ').append(instructionIndex(indexAt, insn.target));
            }
            if (insn.defaultTarget >= 0) {
                body.append(" default:").append(instructionIndex(indexAt, insn.defaultTarget));
                body.append(" cases:");
                for (int i = 0; i < insn.keys.length; i++) {
                    if (i > 0) {
                        body.append(',');
                    }
                    body.append(insn.keys[i]).append(':').append(instructionIndex(indexAt, insn.targets[i]));
                }
            }
            if (insn.operand != null) {
                body.append(' ').append(insn.operand);
            }
            body.append('\n');
        }
        body.append("exceptions:");
        for (ExceptionEntry entry : raw.exceptions) {
            String catchType = entry.catchType == 0 ? "any" : className(entry.catchType);
            body.append(" [")
                    .append(instructionIndex(indexAt, entry.startPc)).append(',')
                    .append(instructionIndex(indexAt, entry.endPc)).append(")->")
                    .append(instructionIndex(indexAt, entry.handlerPc)).append(' ')
                    .append(catchType).append(']');
        }
        return body.toString();
    }

    private static int instructionIndex(Map<Integer, Integer> indexAt, int offset) {
        Integer index = indexAt.get(Integer.valueOf(offset));
        if (index == null) {
            throw fail("invalid bytecode offset " + offset);
        }
        return index.intValue();
    }

    private List<Instruction> decode(byte[] code) {
        List<Instruction> instructions = new ArrayList<Instruction>();
        int pc = 0;
        while (pc < code.length) {
            int start = pc;
            int opcode = code[pc++] & 0xff;
            Instruction insn;
            if (opcode == 0xaa || opcode == 0xab) {
                while (pc % 4 != 0) {
                    ensureCode(code, pc, 1);
                    pc++;
                }
                insn = new Instruction(start, "switch");
                insn.defaultTarget = start + readInt(code, pc);
                pc += 4;
                if (opcode == 0xaa) {
                    int low = readInt(code, pc);
                    int high = readInt(code, pc + 4);
                    pc += 8;
                    if (high < low) {
                        throw fail("invalid tableswitch range");
                    }
                    long count = (long) high - (long) low + 1L;
                    if (count > (code.length - pc) / 4) {
                        throw fail("tableswitch exceeds the method code");
                    }
                    insn.keys = new int[(int) count];
                    insn.targets = new int[(int) count];
                    for (int i = 0; i < count; i++) {
                        insn.keys[i] = low + i;
                        insn.targets[i] = start + readInt(code, pc);
                        pc += 4;
                    }
                } else {
                    int pairs = readInt(code, pc);
                    pc += 4;
                    if (pairs < 0 || pairs > (code.length - pc) / 8) {
                        throw fail("lookupswitch exceeds the method code");
                    }
                    insn.keys = new int[pairs];
                    insn.targets = new int[pairs];
                    for (int i = 0; i < pairs; i++) {
                        insn.keys[i] = readInt(code, pc);
                        insn.targets[i] = start + readInt(code, pc + 4);
                        pc += 8;
                    }
                }
            } else if (opcode == 0xc4) {
                ensureCode(code, pc, 1);
                int wideOpcode = code[pc++] & 0xff;
                if (wideOpcode == 0x84) {
                    ensureCode(code, pc, 4);
                    int index = readUnsignedShort(code, pc);
                    int constant = (short) readUnsignedShort(code, pc + 2);
                    pc += 4;
                    insn = new Instruction(start, "iinc");
                    insn.operand = index + " " + constant;
                } else {
                    ensureCode(code, pc, 2);
                    int index = readUnsignedShort(code, pc);
                    pc += 2;
                    String base = localBase(wideOpcode);
                    if (base == null) {
                        throw fail("invalid wide opcode " + wideOpcode);
                    }
                    insn = new Instruction(start, base);
                    insn.operand = String.valueOf(index);
                }
            } else if (opcode >= 0x99 && opcode <= 0xa8 || opcode == 0xc6 || opcode == 0xc7) {
                ensureCode(code, pc, 2);
                int offset = (short) readUnsignedShort(code, pc);
                pc += 2;
                insn = new Instruction(start, opcodeName(opcode));
                insn.target = start + offset;
            } else if (opcode == 0xc8 || opcode == 0xc9) {
                ensureCode(code, pc, 4);
                int offset = readInt(code, pc);
                pc += 4;
                insn = new Instruction(start, opcode == 0xc8 ? "goto" : "jsr");
                insn.target = start + offset;
            } else if (opcode >= 0x15 && opcode <= 0x19) {
                ensureCode(code, pc, 1);
                int index = code[pc++] & 0xff;
                insn = new Instruction(start, localBase(opcode));
                insn.operand = String.valueOf(index);
            } else if (opcode >= 0x1a && opcode <= 0x2d) {
                int group = (opcode - 0x1a) / 4;
                int index = (opcode - 0x1a) % 4;
                String[] names = {"iload", "lload", "fload", "dload", "aload"};
                insn = new Instruction(start, names[group]);
                insn.operand = String.valueOf(index);
            } else if (opcode >= 0x36 && opcode <= 0x3a) {
                ensureCode(code, pc, 1);
                int index = code[pc++] & 0xff;
                insn = new Instruction(start, localBase(opcode));
                insn.operand = String.valueOf(index);
            } else if (opcode >= 0x3b && opcode <= 0x4e) {
                int group = (opcode - 0x3b) / 4;
                int index = (opcode - 0x3b) % 4;
                String[] names = {"istore", "lstore", "fstore", "dstore", "astore"};
                insn = new Instruction(start, names[group]);
                insn.operand = String.valueOf(index);
            } else if (opcode == 0x10) {
                ensureCode(code, pc, 1);
                insn = new Instruction(start, "bipush");
                insn.operand = String.valueOf(code[pc++]);
            } else if (opcode == 0x11) {
                ensureCode(code, pc, 2);
                insn = new Instruction(start, "sipush");
                insn.operand = String.valueOf((short) readUnsignedShort(code, pc));
                pc += 2;
            } else if (opcode == 0x12) {
                ensureCode(code, pc, 1);
                insn = new Instruction(start, "ldc");
                insn.operand = constant(code[pc++] & 0xff, 0);
            } else if (opcode == 0x13 || opcode == 0x14) {
                ensureCode(code, pc, 2);
                insn = new Instruction(start, opcode == 0x13 ? "ldc" : "ldc2");
                insn.operand = constant(readUnsignedShort(code, pc), 0);
                pc += 2;
            } else if (opcode == 0x84) {
                ensureCode(code, pc, 2);
                int index = code[pc++] & 0xff;
                int constant = code[pc++];
                insn = new Instruction(start, "iinc");
                insn.operand = index + " " + constant;
            } else if (opcode >= 0xb2 && opcode <= 0xb8 || opcode == 0xbb || opcode == 0xbd
                    || opcode == 0xc0 || opcode == 0xc1) {
                ensureCode(code, pc, 2);
                int index = readUnsignedShort(code, pc);
                pc += 2;
                insn = new Instruction(start, opcodeName(opcode));
                insn.operand = constant(index, 0);
            } else if (opcode == 0xb9) {
                ensureCode(code, pc, 4);
                int index = readUnsignedShort(code, pc);
                pc += 4;
                insn = new Instruction(start, "invokeinterface");
                insn.operand = constant(index, 0);
            } else if (opcode == 0xba) {
                ensureCode(code, pc, 4);
                int index = readUnsignedShort(code, pc);
                pc += 4;
                insn = new Instruction(start, "invokedynamic");
                insn.operand = constant(index, 0);
            } else if (opcode == 0xbc) {
                ensureCode(code, pc, 1);
                insn = new Instruction(start, "newarray");
                insn.operand = arrayType(code[pc++] & 0xff);
            } else if (opcode == 0xc5) {
                ensureCode(code, pc, 3);
                int index = readUnsignedShort(code, pc);
                int dimensions = code[pc + 2] & 0xff;
                pc += 3;
                insn = new Instruction(start, "multianewarray");
                insn.operand = constant(index, 0) + " " + dimensions;
            } else if (opcode == 0xa9) {
                ensureCode(code, pc, 1);
                int index = code[pc++] & 0xff;
                insn = new Instruction(start, "ret");
                insn.operand = String.valueOf(index);
            } else {
                String opName = opcodeName(opcode);
                insn = new Instruction(start, opName);
            }
            instructions.add(insn);
        }
        return instructions;
    }

    private static void ensureCode(byte[] code, int pos, int length) {
        if (pos < 0 || length < 0 || pos > code.length - length) {
            throw fail("bytecode ends in the middle of an instruction");
        }
    }

    private static int readUnsignedShort(byte[] code, int pos) {
        ensureCode(code, pos, 2);
        return ((code[pos] & 0xff) << 8) | (code[pos + 1] & 0xff);
    }

    private static int readInt(byte[] code, int pos) {
        ensureCode(code, pos, 4);
        return ((code[pos] & 0xff) << 24)
                | ((code[pos + 1] & 0xff) << 16)
                | ((code[pos + 2] & 0xff) << 8)
                | (code[pos + 3] & 0xff);
    }

    private static String localBase(int opcode) {
        switch (opcode) {
            case 0x15: return "iload";
            case 0x16: return "lload";
            case 0x17: return "fload";
            case 0x18: return "dload";
            case 0x19: return "aload";
            case 0x36: return "istore";
            case 0x37: return "lstore";
            case 0x38: return "fstore";
            case 0x39: return "dstore";
            case 0x3a: return "astore";
            case 0xa9: return "ret";
            default: return null;
        }
    }

    private static String arrayType(int type) {
        switch (type) {
            case 4: return "boolean";
            case 5: return "char";
            case 6: return "float";
            case 7: return "double";
            case 8: return "byte";
            case 9: return "short";
            case 10: return "int";
            case 11: return "long";
            default: throw fail("invalid newarray type " + type);
        }
    }

    private static final String[] OPCODES = {
        "nop", "aconst_null", "iconst_m1", "iconst_0", "iconst_1", "iconst_2", "iconst_3", "iconst_4",
        "iconst_5", "lconst_0", "lconst_1", "fconst_0", "fconst_1", "fconst_2", "dconst_0", "dconst_1",
        "bipush", "sipush", "ldc", "ldc_w", "ldc2_w", "iload", "lload", "fload", "dload", "aload",
        "iload_0", "iload_1", "iload_2", "iload_3", "lload_0", "lload_1", "lload_2", "lload_3",
        "fload_0", "fload_1", "fload_2", "fload_3", "dload_0", "dload_1", "dload_2", "dload_3",
        "aload_0", "aload_1", "aload_2", "aload_3", "iaload", "laload", "faload", "daload", "aaload",
        "baload", "caload", "saload", "istore", "lstore", "fstore", "dstore", "astore",
        "istore_0", "istore_1", "istore_2", "istore_3", "lstore_0", "lstore_1", "lstore_2", "lstore_3",
        "fstore_0", "fstore_1", "fstore_2", "fstore_3", "dstore_0", "dstore_1", "dstore_2", "dstore_3",
        "astore_0", "astore_1", "astore_2", "astore_3", "iastore", "lastore", "fastore", "dastore",
        "aastore", "bastore", "castore", "sastore", "pop", "pop2", "dup", "dup_x1", "dup_x2", "dup2",
        "dup2_x1", "dup2_x2", "swap", "iadd", "ladd", "fadd", "dadd", "isub", "lsub", "fsub", "dsub",
        "imul", "lmul", "fmul", "dmul", "idiv", "ldiv", "fdiv", "ddiv", "irem", "lrem", "frem", "drem",
        "ineg", "lneg", "fneg", "dneg", "ishl", "lshl", "ishr", "lshr", "iushr", "lushr", "iand", "land",
        "ior", "lor", "ixor", "lxor", "iinc", "i2l", "i2f", "i2d", "l2i", "l2f", "l2d", "f2i", "f2l",
        "f2d", "d2i", "d2l", "d2f", "i2b", "i2c", "i2s", "lcmp", "fcmpl", "fcmpg", "dcmpl", "dcmpg",
        "ifeq", "ifne", "iflt", "ifge", "ifgt", "ifle", "if_icmpeq", "if_icmpne", "if_icmplt", "if_icmpge",
        "if_icmpgt", "if_icmple", "if_acmpeq", "if_acmpne", "goto", "jsr", "ret", "tableswitch",
        "lookupswitch", "ireturn", "lreturn", "freturn", "dreturn", "areturn", "return", "getstatic",
        "putstatic", "getfield", "putfield", "invokevirtual", "invokespecial", "invokestatic",
        "invokeinterface", "invokedynamic", "new", "newarray", "anewarray", "arraylength", "athrow",
        "checkcast", "instanceof", "monitorenter", "monitorexit", "wide", "multianewarray", "ifnull",
        "ifnonnull", "goto_w", "jsr_w"
    };

    private static String opcodeName(int opcode) {
        if (opcode < 0 || opcode >= OPCODES.length || OPCODES[opcode] == null) {
            throw fail("invalid opcode " + opcode);
        }
        return OPCODES[opcode];
    }

    private static final class Reader {
        private final byte[] data;
        private int pos;

        Reader(byte[] data) {
            this.data = data;
        }

        int remaining() {
            return data.length - pos;
        }

        private void ensure(int length) {
            if (length < 0 || pos > data.length - length) {
                throw fail("unexpected end of class file");
            }
        }

        int u1() {
            ensure(1);
            return data[pos++] & 0xff;
        }

        int u2() {
            ensure(2);
            int value = ((data[pos] & 0xff) << 8) | (data[pos + 1] & 0xff);
            pos += 2;
            return value;
        }

        int s4() {
            ensure(4);
            int value = ((data[pos] & 0xff) << 24)
                    | ((data[pos + 1] & 0xff) << 16)
                    | ((data[pos + 2] & 0xff) << 8)
                    | (data[pos + 3] & 0xff);
            pos += 4;
            return value;
        }

        long u4() {
            return ((long) s4()) & 0xffffffffL;
        }

        byte[] bytes(int length) {
            ensure(length);
            byte[] copy = new byte[length];
            System.arraycopy(data, pos, copy, 0, length);
            pos += length;
            return copy;
        }

        int endOf(long length) {
            if (length < 0 || length > Integer.MAX_VALUE || length > remaining()) {
                throw fail("attribute exceeds the class file");
            }
            return pos + (int) length;
        }

        void skip(long length) {
            if (length < 0 || length > Integer.MAX_VALUE || length > remaining()) {
                throw fail("attribute exceeds the class file");
            }
            pos += (int) length;
        }

        String readUtf8() {
            int length = u2();
            ensure(length);
            byte[] raw = new byte[length + 2];
            raw[0] = (byte) (length >>> 8);
            raw[1] = (byte) length;
            System.arraycopy(data, pos, raw, 2, length);
            pos += length;
            try {
                return new DataInputStream(new ByteArrayInputStream(raw)).readUTF();
            } catch (IOException e) {
                throw fail("invalid modified UTF-8 string");
            }
        }
    }
}
