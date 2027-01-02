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
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ClassSnapshotsTest {

    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private ClassLoader originalLoader;

    @Before
    public void reset() {
        originalLoader = Thread.currentThread().getContextClassLoader();
        ClassSnapshots.clear();
    }

    @After
    public void cleanup() {
        Thread.currentThread().setContextClassLoader(originalLoader);
        ClassSnapshots.clear();
    }

    private static byte[] simpleClass(String className, int returnValue) {
        TestClassFiles.Builder b = TestClassFiles.builder(className);
        TestClassFiles.Code init = b.code();
        init.op(TestClassFiles.ALOAD_0);
        init.invokespecial("java.lang.Object", "<init>", "()V");
        init.op(TestClassFiles.RETURN);
        b.method("<init>", "()V", TestClassFiles.ACC_PUBLIC, init);
        TestClassFiles.Code value = b.code();
        value.iconst(returnValue);
        value.ireturn();
        b.method("value", "()I", TestClassFiles.ACC_PUBLIC, value);
        return b.build();
    }

    private Path writeJar(String className, byte[] bytes) throws IOException {
        Path jar = temp.newFile(className.replace('.', '_') + ".jar").toPath();
        JarOutputStream out = new JarOutputStream(new FileOutputStream(jar.toFile()));
        try {
            out.putNextEntry(new JarEntry(className.replace('.', '/') + ".class"));
            out.write(bytes);
            out.closeEntry();
        } finally {
            out.close();
        }
        return jar;
    }

    private Path writeClassFolder(String className, byte[] bytes) throws IOException {
        Path folder = temp.newFolder("classes-" + className.replace('.', '_')).toPath();
        Path file = folder.resolve(className.replace('.', File.separatorChar) + ".class");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
        return folder;
    }

    @Test
    public void snapshotRecordsApplicationClassesAndSkipsJdkAndAgentClasses() {
        ClassSnapshots.snapshotNow(org.junit.Assert.class, String.class, HotReload.class);
        assertTrue(ClassSnapshots.isRecorded("org.junit.Assert"));
        byte[] recorded = ClassSnapshots.recorded("org.junit.Assert");
        assertNotNull(recorded);
        assertEquals("org.junit.Assert", ClassFile.parse(recorded).name);
        assertFalse(ClassSnapshots.isRecorded("java.lang.String"));
        assertFalse(ClassSnapshots.isRecorded(HotReload.class.getName()));
    }

    @Test
    public void backgroundSnapshotRunsAsDaemonThread() throws Exception {
        byte[] bytes = simpleClass("example.BgSample", 1);
        final Path jar = writeJar("example.BgSample", bytes);
        final URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, null);
        try {
            final Class<?> loaded = loader.loadClass("example.BgSample");
            InvocationHandler handler = new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method method, Object[] args) {
                    if ("getAllLoadedClasses".equals(method.getName())) {
                        return new Class<?>[]{loaded, String.class};
                    }
                    Class<?> type = method.getReturnType();
                    if (type == Boolean.TYPE) {
                        return Boolean.FALSE;
                    }
                    if (type == Integer.TYPE) {
                        return Integer.valueOf(0);
                    }
                    if (type == Long.TYPE) {
                        return Long.valueOf(0);
                    }
                    return null;
                }
            };
            Instrumentation instrumentation = (Instrumentation) Proxy.newProxyInstance(
                    Instrumentation.class.getClassLoader(), new Class<?>[]{Instrumentation.class}, handler);
            ClassSnapshots.startBackgroundSnapshot(instrumentation);
            long deadline = System.currentTimeMillis() + 5000L;
            while (!ClassSnapshots.isRecorded("example.BgSample") && System.currentTimeMillis() < deadline) {
                Thread.sleep(10L);
            }
            assertTrue("background snapshot did not record the loaded class",
                    ClassSnapshots.isRecorded("example.BgSample"));
            assertArrayEquals(bytes, ClassSnapshots.recorded("example.BgSample"));
        } finally {
            loader.close();
            ClassSnapshots.clear();
        }
    }

    @Test
    public void originalBytesUsesRecordedStateBeforeJar() {
        byte[] custom = new byte[]{9, 8, 7};
        ClassSnapshots.record("example.Recorded", custom);
        assertArrayEquals(custom, ClassSnapshots.originalBytes("example.Recorded"));
        assertTrue(ClassSnapshots.isRecorded("example.Recorded"));
    }

    @Test
    public void originalBytesReadsOriginalClassFromJarWhenNothingWasRecorded() throws Exception {
        byte[] original = simpleClass("example.JarSample", 1);
        Path jar = writeJar("example.JarSample", original);
        URLClassLoader loader = new URLClassLoader(new URL[]{jar.toUri().toURL()}, null);
        try {
            Thread.currentThread().setContextClassLoader(loader);
            Class<?> loaded = Class.forName("example.JarSample", false, loader);
            assertNotNull(loaded);
            assertFalse(ClassSnapshots.isRecorded("example.JarSample"));
            byte[] found = ClassSnapshots.originalBytes("example.JarSample");
            assertArrayEquals(original, found);
        } finally {
            loader.close();
            Thread.currentThread().setContextClassLoader(originalLoader);
        }
    }

    @Test
    public void originalBytesReadsOriginalClassFromDirectoryWhenNothingWasRecorded() throws Exception {
        byte[] original = simpleClass("example.DirSample", 1);
        Path folder = writeClassFolder("example.DirSample", original);
        URLClassLoader loader = new URLClassLoader(new URL[]{folder.toUri().toURL()}, null);
        try {
            Thread.currentThread().setContextClassLoader(loader);
            Class<?> loaded = Class.forName("example.DirSample", false, loader);
            assertNotNull(loaded);
            byte[] found = ClassSnapshots.originalBytes("example.DirSample");
            assertArrayEquals(original, found);
        } finally {
            loader.close();
            Thread.currentThread().setContextClassLoader(originalLoader);
        }
    }

    @Test
    public void originalBytesReturnsNullWhenNothingExists() {
        assertNull(ClassSnapshots.originalBytes("example.NotOnAnyClasspath"));
    }

    @Test
    public void clearRemovesRecordedClasses() {
        ClassSnapshots.record("example.ForgetMe", new byte[]{1});
        assertTrue(ClassSnapshots.isRecorded("example.ForgetMe"));
        ClassSnapshots.clear();
        assertFalse(ClassSnapshots.isRecorded("example.ForgetMe"));
        assertNull(ClassSnapshots.recorded("example.ForgetMe"));
    }

    @Test
    public void recordedBytesAreReturnedAsDefensiveCopy() {
        byte[] original = new byte[]{1, 2, 3};
        ClassSnapshots.record("example.Copy", original);
        original[0] = 99;
        assertArrayEquals(new byte[]{1, 2, 3}, ClassSnapshots.recorded("example.Copy"));
        byte[] returned = ClassSnapshots.recorded("example.Copy");
        returned[0] = 42;
        assertArrayEquals(new byte[]{1, 2, 3}, ClassSnapshots.recorded("example.Copy"));
        assertArrayEquals(new byte[]{1, 2, 3}, ClassSnapshots.originalBytes("example.Copy"));
    }
}
