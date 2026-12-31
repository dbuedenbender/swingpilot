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

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One piece of work for the event dispatch thread. Either the EDT starts it or the waiting thread cancels it,
 * never both: a caller that was told "not executed" must not see the work happen later.
 */
final class EdtTask<T> implements Runnable {

    enum State { QUEUED, RUNNING, DONE, FAILED, CANCELLED }

    private final Callable<T> work;
    private final AtomicReference<State> state = new AtomicReference<>(State.QUEUED);
    private final CountDownLatch finished = new CountDownLatch(1);
    private T result;
    private Throwable failure;
    private PendingActions.Entry pending;

    EdtTask(Callable<T> work) {
        this.work = work;
    }

    @Override
    public void run() {
        if (!state.compareAndSet(State.QUEUED, State.RUNNING)) {
            return;
        }
        T value = null;
        Throwable thrown = null;
        try {
            value = work.call();
        } catch (Throwable t) {
            thrown = t;
        }
        finish(value, thrown);
    }

    private synchronized void finish(T value, Throwable thrown) {
        result = value;
        failure = thrown;
        state.set(thrown == null ? State.DONE : State.FAILED);
        if (pending != null) {
            pending.finish(value, thrown);
        }
        finished.countDown();
    }

    boolean await(long timeoutMs) throws InterruptedException {
        return finished.await(timeoutMs, TimeUnit.MILLISECONDS);
    }

    /** True if the work had not started; it never will then. */
    boolean cancel() {
        return state.compareAndSet(State.QUEUED, State.CANCELLED);
    }

    /** Id under which the outcome of the running work can be asked for, or null if it has just finished. */
    synchronized String follow() {
        if (isFinished()) {
            return null;
        }
        if (pending == null) {
            pending = PendingActions.add();
        }
        return pending.id;
    }

    boolean isFinished() {
        return finished.getCount() == 0;
    }

    synchronized T result() {
        return result;
    }

    synchronized Throwable failure() {
        return failure;
    }
}
