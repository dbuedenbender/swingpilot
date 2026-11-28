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

import java.awt.Component;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Session-stable component ids. A {@code ref} is positional and changes when a popup or dialog opens; a
 * {@code uid} stays valid for the lifetime of the component. Weak keys and values keep the registry from
 * holding closed windows alive. All access happens on the event dispatch thread.
 */
final class ComponentRegistry {

    private static final Map<Component, String> IDS = new WeakHashMap<>();
    private static final Map<String, WeakReference<Component>> BY_ID = new HashMap<>();
    private static int next = 1;

    private ComponentRegistry() {
    }

    static synchronized String uid(Component c) {
        String id = IDS.get(c);
        if (id != null) {
            return id;
        }
        id = "c" + next++;
        IDS.put(c, id);
        BY_ID.put(id, new WeakReference<>(c));
        if ((next & 0xFF) == 0) {
            cleanup();
        }
        return id;
    }

    static synchronized Component find(String uid) {
        WeakReference<Component> ref = BY_ID.get(uid);
        Component c = ref == null ? null : ref.get();
        if (c == null) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("uid", uid);
            details.put("hint", "The component was closed or re-created. Fetch the tree/view again and use the new uid.");
            throw new SwingPilotException(404, Codes.STALE_UID, "Component uid '" + uid + "' is no longer available", details);
        }
        return c;
    }

    /** For tests: forget all ids so a stale-uid path can be tested deterministically. */
    static synchronized void reset() {
        IDS.clear();
        BY_ID.clear();
        next = 1;
    }

    private static void cleanup() {
        for (Iterator<Map.Entry<String, WeakReference<Component>>> it = BY_ID.entrySet().iterator(); it.hasNext();) {
            if (it.next().getValue().get() == null) {
                it.remove();
            }
        }
    }
}
