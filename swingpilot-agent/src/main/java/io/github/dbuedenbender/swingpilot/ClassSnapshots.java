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
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Remembers the class bytes that were loaded when the agent started and finds the original bytes of
 * classes loaded later. The snapshot is taken in a background daemon thread so startup is not delayed.
 * When a class has no recorded state, its original class file is read from the location it was loaded
 * from (normally its jar) or from its class loader, as a fallback.
 */
final class ClassSnapshots {

    private static final Map<String, byte[]> RECORDED = new LinkedHashMap<String, byte[]>();
    private static long generation;
    private static Thread snapshotThread;

    private ClassSnapshots() {
    }

    /** Starts the one-time snapshot of all application classes loaded at agent start. */
    static void startBackgroundSnapshot(final Instrumentation inst) {
        if (inst == null) {
            return;
        }
        final long startGeneration;
        synchronized (ClassSnapshots.class) {
            startGeneration = generation;
            if (snapshotThread != null) {
                snapshotThread.interrupt();
            }
        }
        final Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                Class<?>[] loaded;
                try {
                    loaded = inst.getAllLoadedClasses();
                } catch (RuntimeException e) {
                    return;
                }
                snapshotClasses(loaded, startGeneration);
            }
        }, "swingpilot-class-state");
        thread.setDaemon(true);
        synchronized (ClassSnapshots.class) {
            if (generation != startGeneration) {
                return;
            }
            snapshotThread = thread;
        }
        thread.start();
    }

    /** Records the currently loaded classes synchronously; package-private for tests. */
    static void snapshotNow(Class<?>... types) {
        long current;
        synchronized (ClassSnapshots.class) {
            current = generation;
        }
        snapshotClasses(types, current);
    }

    private static void snapshotClasses(Class<?>[] types, long expectedGeneration) {
        if (types == null) {
            return;
        }
        for (Class<?> type : types) {
            if (Thread.currentThread().isInterrupted() || currentGeneration() != expectedGeneration) {
                return;
            }
            if (type == null || type.isArray() || type.isPrimitive() || type.getClassLoader() == null) {
                continue;
            }
            String name = type.getName();
            if (name.startsWith("io.github.dbuedenbender.swingpilot.")) {
                continue;
            }
            byte[] bytes = readFromLocation(type);
            if (bytes == null) {
                bytes = fromResource(type.getClassLoader(), name);
            }
            if (bytes == null) {
                continue;
            }
            synchronized (ClassSnapshots.class) {
                if (generation != expectedGeneration) {
                    return;
                }
                if (!RECORDED.containsKey(name)) {
                    RECORDED.put(name, bytes);
                }
            }
        }
    }

    private static synchronized long currentGeneration() {
        return generation;
    }

    static synchronized void record(String className, byte[] bytes) {
        if (className != null && bytes != null) {
            RECORDED.put(className, bytes.clone());
        }
    }

    static synchronized boolean isRecorded(String className) {
        return RECORDED.containsKey(className);
    }

    static synchronized byte[] recorded(String className) {
        byte[] bytes = RECORDED.get(className);
        return bytes == null ? null : bytes.clone();
    }

    static void clear() {
        Thread thread;
        synchronized (ClassSnapshots.class) {
            generation++;
            RECORDED.clear();
            thread = snapshotThread;
            snapshotThread = null;
        }
        if (thread != null) {
            thread.interrupt();
        }
    }

    /**
     * Returns the recorded original bytes of the class, or reads the class from the jar or class folder it
     * was loaded from when no earlier state was recorded. Returns null when no original can be found.
     */
    static byte[] originalBytes(String className) {
        byte[] recorded = recorded(className);
        if (recorded != null) {
            return recorded;
        }
        Class<?> loaded = findLoaded(className);
        if (loaded != null) {
            byte[] bytes = readFromLocation(loaded);
            if (bytes != null) {
                return bytes;
            }
            bytes = fromResource(loaded.getClassLoader(), className);
            if (bytes != null) {
                return bytes;
            }
        }
        byte[] bytes = fromResource(Thread.currentThread().getContextClassLoader(), className);
        if (bytes != null) {
            return bytes;
        }
        return fromResource(ClassSnapshots.class.getClassLoader(), className);
    }

    private static Class<?> findLoaded(String className) {
        Instrumentation inst = JdkAccess.instrumentation();
        if (inst != null) {
            try {
                for (Class<?> type : inst.getAllLoadedClasses()) {
                    if (type != null && !type.isArray() && className.equals(type.getName())) {
                        return type;
                    }
                }
            } catch (RuntimeException e) {
                // fall back to the class loader lookup below
            }
        }
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = ClassSnapshots.class.getClassLoader();
        }
        try {
            return Class.forName(className, false, loader);
        } catch (ClassNotFoundException e) {
            return null;
        } catch (LinkageError e) {
            return null;
        }
    }

    private static byte[] readFromLocation(Class<?> type) {
        try {
            ProtectionDomain domain = type.getProtectionDomain();
            CodeSource source = domain == null ? null : domain.getCodeSource();
            URL location = source == null ? null : source.getLocation();
            if (location == null || !"file".equals(location.getProtocol())) {
                return null;
            }
            File file = new File(location.toURI());
            if (file.isFile()) {
                return readFromJar(file, type.getName());
            }
            if (file.isDirectory()) {
                Path classFile = file.toPath().resolve(type.getName().replace('.', File.separatorChar) + ".class");
                if (Files.isRegularFile(classFile)) {
                    return Files.readAllBytes(classFile);
                }
            }
        } catch (Exception e) {
            return null;
        }
        return null;
    }

    private static byte[] readFromJar(File jarFile, String className) throws IOException {
        JarFile jar = new JarFile(jarFile);
        try {
            JarEntry entry = jar.getJarEntry(className.replace('.', '/') + ".class");
            if (entry == null) {
                return null;
            }
            return readAll(jar.getInputStream(entry));
        } finally {
            jar.close();
        }
    }

    private static byte[] fromResource(ClassLoader loader, String className) {
        if (loader == null) {
            return null;
        }
        InputStream stream = loader.getResourceAsStream(className.replace('.', '/') + ".class");
        if (stream == null) {
            return null;
        }
        try {
            return readAll(stream);
        } catch (IOException e) {
            return null;
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
