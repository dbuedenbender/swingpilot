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

import io.github.dbuedenbender.swingpilot.springtest.SpringApp;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** Reflection-only Spring context discovery: sources, limits, weak references, multiple contexts and no Spring. */
public class SpringContextsTest {

    @Before
    public void clearFixture() {
        SpringApp.clear();
    }

    @After
    public void cleanUp() {
        SpringApp.clear();
    }

    private static SpringContexts.Result discover(final int maxDepth, final int maxObjects) {
        final SpringContexts.Result[] out = new SpringContexts.Result[1];
        SpringApp.onStack(new Runnable() {
            @Override
            public void run() {
                out[0] = SpringContexts.find(maxDepth, maxObjects);
            }
        });
        return out[0];
    }

    private static org.springframework.context.support.GenericApplicationContext generic(Object context) {
        return (org.springframework.context.support.GenericApplicationContext) context;
    }

    @Test
    public void demoApplicationWithSpringContextInAStaticFieldIsRecognised() {
        Object context = SpringApp.newContext("static-demo");
        SpringApp.contextA = context;
        SpringContexts.Result result = discover(8, 5000);
        assertTrue(result.springPresent);
        assertNotNull(result.message, result.message);
        assertSame(context, result.chosen.get());
        assertEquals("static-field", result.chosen.source);
        assertTrue(result.chosen.where, result.chosen.where.contains("SpringApp.contextA"));
        assertEquals(Boolean.TRUE, result.chosen.active);
        Map<String, Object> map = result.toMap();
        assertEquals(Boolean.TRUE, map.get("found"));
        assertEquals(Boolean.TRUE, map.get("springPresent"));
        assertEquals(1, map.get("count"));
        assertEquals(1, ((List<?>) map.get("contexts")).size());
        assertEquals(Boolean.TRUE, ((Map<?, ?>) map.get("chosen")).get("chosen"));
        assertTrue(String.valueOf(map.get("message")).contains("Spring ApplicationContext"));
        assertTrue(String.valueOf(map.get("message")).contains("static-field"));
        assertEquals(Boolean.FALSE, map.get("truncated"));
    }

    @Test
    public void applicationWithoutSpringGetsAClearAnswerAndNoError() {
        SpringApp.contextA = SpringApp.newContext("hidden-by-loader");
        final SpringContexts.Result[] out = new SpringContexts.Result[1];
        ClassLoader hiding = new ClassLoader(SpringContextsTest.class.getClassLoader()) {
            @Override
            public Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.startsWith("org.springframework.")) {
                    throw new ClassNotFoundException(name);
                }
                return super.loadClass(name, resolve);
            }
        };
        final ClassLoader loader = hiding;
        SpringApp.onStack(new Runnable() {
            @Override
            public void run() {
                out[0] = SpringContexts.find(loader, 8, 5000);
            }
        });
        SpringContexts.Result result = out[0];
        assertFalse(result.springPresent);
        assertNull(result.chosen);
        assertTrue(result.contexts.isEmpty());
        assertTrue(result.message, result.message.contains("No Spring"));
        Map<String, Object> map = result.toMap();
        assertEquals(Boolean.FALSE, map.get("found"));
        assertEquals(Boolean.FALSE, map.get("springPresent"));
        assertEquals(0, map.get("count"));
        assertFalse("no error field", map.containsKey("error"));
        assertFalse("no error code field", map.containsKey("code"));
        assertFalse(map.containsKey("chosen"));
        assertFalse(map.containsKey("chosenReason"));
    }

    @Test
    public void springOnClasspathWithoutContextGetsAClearAnswer() {
        SpringContexts.Result result = discover(8, 5000);
        assertTrue(result.springPresent);
        assertNull(result.chosen);
        assertTrue(result.contexts.isEmpty());
        assertTrue(result.message, result.message.contains("no ApplicationContext"));
        Map<String, Object> map = result.toMap();
        assertEquals(Boolean.FALSE, map.get("found"));
        assertEquals(Boolean.TRUE, map.get("springPresent"));
        assertEquals(0, map.get("count"));
        assertFalse(map.containsKey("chosen"));
        assertFalse(map.containsKey("chosenReason"));
    }

    @Test
    public void contextInAShutdownHookIsFound() throws Exception {
        final Object context = SpringApp.newContext("hook-demo");
        Thread hook = new Thread(new SpringApp.HookTask(context), "spring-context-test-hook");
        Runtime.getRuntime().addShutdownHook(hook);
        try {
            SpringContexts.Result result = discover(8, 5000);
            assertNotNull(result.message, result.message);
            assertSame(context, result.chosen.get());
            assertEquals("shutdown-hook", result.chosen.source);
            assertTrue(result.chosen.where, result.chosen.where.contains("spring-context-test-hook"));
            assertTrue(result.chosen.where, result.chosen.where.contains("thread target"));
        } finally {
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (IllegalStateException ignored) {
                // JVM already shutting down
            }
        }
    }

    @Test
    public void searchStopsAtTheConfiguredDepth() {
        Object context = SpringApp.newContext("deep");
        SpringApp.root = SpringApp.chain(5, context);
        SpringContexts.Result tooShallow = discover(4, 1000);
        assertNull(tooShallow.chosen);
        assertTrue(tooShallow.message, tooShallow.message.contains("no ApplicationContext"));
        SpringContexts.Result deepEnough = discover(5, 1000);
        assertSame(context, deepEnough.chosen.get());
        assertEquals(Boolean.TRUE, deepEnough.toMap().get("found"));
    }

    @Test
    public void searchStopsAtTheConfiguredObjectLimit() {
        Object context = SpringApp.newContext("many");
        SpringApp.root = SpringApp.chain(10, context);
        SpringContexts.Result limited = discover(32, 5);
        assertNull(limited.chosen);
        assertTrue(limited.truncated);
        assertTrue(limited.message, limited.message.contains("stopped at the configured limit"));
        assertEquals(Boolean.TRUE, limited.toMap().get("truncated"));
        // the result reports the clamped limits, not raw values
        SpringContexts.Result clamped = SpringContexts.find(0, 0);
        assertEquals(1, clamped.maxDepth);
        assertEquals(1, clamped.maxObjects);
        SpringContexts.Result full = discover(32, 10000);
        assertSame(context, full.chosen.get());
        assertFalse(full.truncated);
    }

    @Test
    public void contextsInsideArraysCollectionsMapsAndAtomicReferencesAreFound() {
        Object context = SpringApp.newContext("containers");
        SpringApp.root = new Object[]{null, context};
        SpringContexts.Result array = discover(8, 5000);
        assertSame(context, array.chosen.get());
        assertEquals("static-field", array.chosen.source);
        assertTrue(array.chosen.where, array.chosen.where.contains("array[1]"));

        java.util.List<Object> list = new java.util.ArrayList<Object>();
        list.add("label");
        list.add(context);
        SpringApp.root = list;
        SpringContexts.Result collection = discover(8, 5000);
        assertSame(context, collection.chosen.get());
        assertTrue(collection.chosen.where, collection.chosen.where.contains("item[1]"));

        java.util.Map<String, Object> map = new java.util.LinkedHashMap<String, Object>();
        map.put("context", context);
        SpringApp.root = map;
        SpringContexts.Result mapResult = discover(8, 5000);
        assertSame(context, mapResult.chosen.get());
        assertTrue(mapResult.chosen.where, mapResult.chosen.where.contains("value[0]"));

        SpringApp.root = new java.util.concurrent.atomic.AtomicReference<Object>(context);
        SpringContexts.Result atomic = discover(8, 5000);
        assertSame(context, atomic.chosen.get());
        assertTrue(atomic.chosen.where, atomic.chosen.where.contains("reference"));

        SpringApp.root = new int[]{1, 2, 3};
        assertNull(discover(8, 5000).chosen);
    }

    @Test
    public void severalContextsAreAllReportedAndTheActiveOneIsChosen() {
        Object first = SpringApp.newContext("first");
        Object second = SpringApp.newContext("second");
        SpringApp.contextA = first;
        SpringApp.contextB = second;
        SpringContexts.Result bothActive = discover(8, 5000);
        assertEquals(2, bothActive.contexts.size());
        assertSame(first, bothActive.chosen.get());
        assertTrue(bothActive.message, bothActive.message.contains("Found 2"));
        assertTrue(bothActive.chosenReason, bothActive.chosenReason.contains("first active"));
        Map<String, Object> map = bothActive.toMap();
        List<?> contexts = (List<?>) map.get("contexts");
        assertEquals(2, contexts.size());
        int chosenCount = 0;
        for (Object item : contexts) {
            if (Boolean.TRUE.equals(((Map<?, ?>) item).get("chosen"))) {
                chosenCount++;
            }
        }
        assertEquals(1, chosenCount);

        generic(first).close();
        SpringContexts.Result secondActive = discover(8, 5000);
        assertSame(second, secondActive.chosen.get());
        assertTrue(secondActive.chosen.where, secondActive.chosen.where.contains("contextB"));
        assertTrue(secondActive.message, secondActive.message.contains("Found 2"));
        boolean sawInactive = false;
        for (Object item : (List<?>) secondActive.toMap().get("contexts")) {
            Map<?, ?> entry = (Map<?, ?>) item;
            if (String.valueOf(entry.get("where")).endsWith("SpringApp.contextA")) {
                assertEquals(Boolean.FALSE, entry.get("active"));
                sawInactive = true;
            }
        }
        assertTrue(sawInactive);

        generic(second).close();
        SpringContexts.Result noneActive = discover(8, 5000);
        assertNotNull(noneActive.chosen);
        assertSame(first, noneActive.chosen.get());
        assertTrue(noneActive.chosenReason, noneActive.chosenReason.contains("none reported active"));
    }

    @Test
    public void discoveredContextIsHeldOnlyWeaklySoAClosedContextCanBeFreed() throws Exception {
        SpringContexts.Result result = createDiscoverAndForget();
        assertNotNull(result.chosen);
        assertTrue(result.chosen.where, result.chosen.where.contains("SpringApp.contextA"));
        for (int i = 0; i < 100 && result.chosen.get() != null; i++) {
            System.gc();
            System.runFinalization();
            byte[] pressure = new byte[1 << 20];
            pressure[0] = 1;
            Thread.sleep(20);
        }
        assertEquals(1, result.contexts.size());
        assertNull("the weak reference was cleared", result.chosen.get());
        assertNull(result.contexts.get(0).get());
    }

    private static SpringContexts.Result createDiscoverAndForget() {
        SpringApp.contextA = SpringApp.newContext("weak");
        final SpringContexts.Result[] out = new SpringContexts.Result[1];
        SpringApp.onStack(new Runnable() {
            @Override
            public void run() {
                out[0] = SpringContexts.find(8, 5000);
            }
        });
        SpringApp.contextA = null;
        return out[0];
    }
}
