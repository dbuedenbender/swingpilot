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

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import javax.swing.TransferHandler;

/**
 * Access to the protected source side of {@link TransferHandler} ({@code createTransferable} and
 * {@code exportDone}) and the drop target context peer. Java 7 and 8 allow reflection with
 * {@code setAccessible}; from Java 9 on the agent opens {@code javax.swing} and {@code java.awt.dnd} in
 * {@code java.desktop} to its own unnamed module with the public {@link Instrumentation#redefineModule} method
 * of the Java 9 API (called by reflection, so the agent still compiles and runs on Java 7). Without an agent on
 * Java 16+, start the JVM with {@code --add-opens java.desktop/javax.swing=ALL-UNNAMED} and
 * {@code --add-opens java.desktop/java.awt.dnd=ALL-UNNAMED}.
 */
final class JdkAccess {

    private static volatile Instrumentation instrumentation;
    private static volatile boolean swingOpened;
    private static volatile boolean langOpened;
    private static volatile Method createTransferable;
    private static volatile Method exportDone;

    private JdkAccess() {
    }

    static void install(Instrumentation inst) {
        instrumentation = inst;
        openSwing();
        openLang();
    }

    /** The instrumentation instance of the agent, or null when the endpoint runs as a library. */
    static Instrumentation instrumentation() {
        return instrumentation;
    }

    /**
     * Java 9+ module access to {@code java.lang.Thread.target}, which {@link SpringContexts} reads to inspect
     * shutdown hooks and their runnables. On Java 7 and 8 reflection needs no opening.
     */
    static synchronized void openLang() {
        if (langOpened) {
            return;
        }
        Instrumentation inst = instrumentation;
        if (inst == null) {
            return;
        }
        try {
            Class<?> moduleClass = Class.forName("java.lang.Module");
            Method getModule = Class.class.getMethod("getModule");
            Object target = getModule.invoke(Runtime.class);
            Object ours = getModule.invoke(JdkAccess.class);
            if (!moduleClass.isInstance(target) || !moduleClass.isInstance(ours)) {
                langOpened = true;
                return;
            }
            Map<String, Set<Object>> opens = new HashMap<>();
            opens.put("java.lang", Collections.singleton(ours));
            Method redefine = Instrumentation.class.getMethod("redefineModule", moduleClass, Set.class, Map.class,
                    Map.class, Set.class, Map.class);
            redefine.invoke(inst, target, Collections.emptySet(), Collections.emptyMap(), opens,
                    Collections.emptySet(), Collections.emptyMap());
            langOpened = true;
        } catch (ClassNotFoundException e) {
            langOpened = true;
        } catch (NoSuchMethodException e) {
            // Java 7 and 8 have no module system
            langOpened = true;
        } catch (Exception e) {
            // leave langOpened false: Spring context discovery reports that hooks cannot be inspected
        }
    }

    private static synchronized void openSwing() {
        if (swingOpened) {
            return;
        }
        Instrumentation inst = instrumentation;
        if (inst == null) {
            return;
        }
        try {
            Class<?> moduleClass = Class.forName("java.lang.Module");
            Method getModule = Class.class.getMethod("getModule");
            Object target = getModule.invoke(TransferHandler.class);
            Object ours = getModule.invoke(JdkAccess.class);
            if (!moduleClass.isInstance(target) || !moduleClass.isInstance(ours)) {
                swingOpened = true;
                return;
            }
            Map<String, Set<Object>> opens = new HashMap<>();
            opens.put("javax.swing", Collections.singleton(ours));
            opens.put("java.awt.dnd", Collections.singleton(ours));
            Method redefine = Instrumentation.class.getMethod("redefineModule", moduleClass, Set.class, Map.class,
                    Map.class, Set.class, Map.class);
            redefine.invoke(inst, target, Collections.emptySet(), Collections.emptyMap(), opens,
                    Collections.emptySet(), Collections.emptyMap());
            swingOpened = true;
        } catch (ClassNotFoundException e) {
            swingOpened = true;
        } catch (NoSuchMethodException e) {
            // Java 7 and 8 have no module system; reflection needs no opening there
            swingOpened = true;
        } catch (Exception e) {
            // leave swingOpened false: the caller reports the missing access with a hint
        }
    }

    static Method createTransferable() {
        Method m = createTransferable;
        if (m == null) {
            m = lookup("createTransferable", javax.swing.JComponent.class);
            createTransferable = m;
        }
        return m;
    }

    static Method exportDone() {
        Method m = exportDone;
        if (m == null) {
            m = lookup("exportDone", javax.swing.JComponent.class, java.awt.datatransfer.Transferable.class,
                    Integer.TYPE);
            exportDone = m;
        }
        return m;
    }

    static void setAccessible(Method method) {
        openSwing();
        try {
            method.setAccessible(true);
        } catch (RuntimeException e) {
            throw inaccessible(e);
        }
    }

    private static Method lookup(String name, Class<?>... types) {
        openSwing();
        try {
            Method method = TransferHandler.class.getDeclaredMethod(name, types);
            setAccessible(method);
            return method;
        } catch (NoSuchMethodException e) {
            throw new SwingPilotException(500, Codes.INTERNAL_ERROR,
                    "TransferHandler." + name + " not found on this Java runtime");
        }
    }

    private static SwingPilotException inaccessible(RuntimeException cause) {
        Map<String, Object> details = new java.util.LinkedHashMap<>();
        details.put("executed", Boolean.FALSE);
        details.put("hint", "Start the application with -javaagent:swingpilot-agent.jar=port=8766, or add "
                + "--add-opens java.desktop/javax.swing=ALL-UNNAMED --add-opens"
                + " java.desktop/java.awt.dnd=ALL-UNNAMED to the Java command line.");
        return new SwingPilotException(500, Codes.INTERNAL_ERROR,
                "Cannot access Swing drag and drop methods on this Java runtime: " + cause.getMessage(), details);
    }
}
