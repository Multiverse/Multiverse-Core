package org.mvplugins.multiverse.core.utils;

import org.jetbrains.annotations.NotNull;

/**
 * Minimal cancellable-task contract used by Multiverse's command queue and scheduling facade.
 *
 * <p>This is a Multiverse-owned type so the plugin does not depend on any particular server
 * platform's scheduler API jar (or any other server platform). Handles returned by
 * {@link Schedulers} are adapted to this interface.</p>
 */
public interface CancellableTask {

    /** Shared no-op handle for tasks that ran inline and therefore cannot be cancelled. */
    @NotNull
    CancellableTask NONE = new CancellableTask() {
        @Override
        public boolean cancel() {
            return false;
        }

        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public boolean isDone() {
            return true;
        }
    };

    /**
     * Attempts to cancel the task before it starts running.
     *
     * @return True if the task was cancelled by this call.
     */
    boolean cancel();

    /**
     * Whether the task has been cancelled.
     *
     * @return True if cancelled.
     */
    boolean isCancelled();

    /**
     * Whether the task reached a terminal state (done or cancelled).
     *
     * @return True if finished.
     */
    boolean isDone();
}
