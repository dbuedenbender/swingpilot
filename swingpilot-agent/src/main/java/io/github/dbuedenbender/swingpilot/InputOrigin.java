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

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tells SwingPilot's own input from a person's, so the user recorder ignores what the endpoint does. Everything
 * except the robot counter is used on the EDT only.
 */
final class InputOrigin {

    private static final int SIZE = 1024;
    private static final int[] IDS = new int[SIZE];
    private static final long[] TIMES = new long[SIZE];
    private static final int[] DETAILS = new int[SIZE];
    private static int next;
    private static boolean agentTask;

    /** Above 0 while the robot creates real events, which cannot be marked. */
    private static final AtomicInteger ROBOT_DEPTH = new AtomicInteger();
    private static final long ROBOT_SETTLE_MS = 100;
    private static volatile boolean recording;

    private InputOrigin() {
    }

    /**
     * Remembers what stays the same when containers and tables forward a mouse event as a new object.
     */
    static void mark(InputEvent e) {
        int details = details(e);
        int last = (next + SIZE - 1) % SIZE;
        for (int i = 0; i < 4; i++) {
            int at = (last + SIZE - i) % SIZE;
            if (IDS[at] == e.getID() && TIMES[at] == e.getWhen() && DETAILS[at] == details) {
                return;
            }
        }
        IDS[next] = e.getID();
        TIMES[next] = e.getWhen();
        DETAILS[next] = details;
        next = (next + 1) % SIZE;
    }

    /**
     * The time alone does not decide: a person's click in the same millisecond would be lost without a trace. Only
     * while a task runs it does, because the application may forward the event with another position.
     */
    static boolean isOwn(InputEvent e) {
        int details = details(e);
        for (int i = 0; i < SIZE; i++) {
            if (IDS[i] == e.getID() && TIMES[i] == e.getWhen() && (agentTask || DETAILS[i] == details)) {
                return true;
            }
        }
        return false;
    }

    private static int details(InputEvent e) {
        if (e instanceof MouseEvent) {
            MouseEvent m = (MouseEvent) e;
            return Arrays.hashCode(new int[]{m.getXOnScreen(), m.getYOnScreen(), m.getButton(), m.getClickCount()});
        }
        return e instanceof KeyEvent ? 31 * ((KeyEvent) e).getKeyCode() + ((KeyEvent) e).getKeyChar() : 0;
    }

    /** Returns the previous value for {@link #exitTask}; tasks nest when a modal dialog runs its own event loop. */
    static boolean enterTask() {
        boolean previous = agentTask;
        agentTask = true;
        return previous;
    }

    static void exitTask(boolean previous) {
        agentTask = previous;
    }

    /** A person's event arrived, possibly in the dialog of a task that has not returned yet. */
    static void userEvent() {
        agentTask = false;
    }

    static boolean isAgentTask() {
        return agentTask;
    }

    static void setRecording(boolean active) {
        recording = active;
    }

    static void robotStarts() {
        ROBOT_DEPTH.incrementAndGet();
    }

    /** Waits for the robot's native events only while a recording runs. */
    static void robotEnds() {
        try {
            if (recording) {
                Thread.sleep(ROBOT_SETTLE_MS);
                Edt.idle();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SwingPilotException e) {
            // the EDT is busy in a listener; the click itself has been sent
        } finally {
            ROBOT_DEPTH.decrementAndGet();
        }
    }

    static boolean isRobotActive() {
        return ROBOT_DEPTH.get() > 0;
    }
}
