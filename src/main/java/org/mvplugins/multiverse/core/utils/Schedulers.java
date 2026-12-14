package org.mvplugins.multiverse.core.utils;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Supplier;

import com.dumptruckman.minecraft.util.Logging;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Multiverse's single entry point for scheduling work.
 *
 * <p>Folia and its derivatives have no plugin-visible "main thread": the only global serial point
 * is the global tick thread, and anything touching worlds or entities must run there, on the owning region
 * thread, or on a dedicated asynchronous worker. This facade keeps the legacy Bukkit semantics the
 * plugin was written against while delegating to the platform's own schedulers:</p>
 * <ul>
 *   <li>{@link #sync(Runnable)} and {@link #delayed(long, Runnable)} execute on the global tick
 *       thread through the server's legacy {@code CraftScheduler} bridge, which is where Folia-based
 *       servers dispatch synchronous tasks, exactly like Paper's "main thread" did.</li>
 *   <li>{@link #async(Runnable)} executes on the platform's {@code AsyncScheduler}; never touch
 *       Bukkit state from such a task.</li>
 *   <li>{@link #onRegion(World, Location, Supplier)} runs a value-producing task on the region thread
 *       that owns an anchor chunk via {@code Bukkit.getRegionScheduler()} and hands the result back
 *       to the caller.</li>
 * </ul>
 *
 * <p>Submitted tasks are tracked so that {@link #cancelAll()} can drop still-pending work when the
 * plugin is disabled. This set is a safety net for tasks that were never admitted.</p>
 */
public final class Schedulers {

    /** Tracked handles, used only by {@link #cancelAll()}. */
    private static final Set<CancellableTask> TRACKED = ConcurrentHashMap.newKeySet();

    /** Upper bound for waiting on the global tick thread or a region thread, in seconds. */
    private static final long REGION_TASK_TIMEOUT_SECONDS = 60L;

    /** The plugin instance tasks are submitted for. */
    @Nullable
    private static Plugin plugin;

    /** Cached result of the Folia scheduler availability probe. */
    @Nullable
    private static Boolean foliaSchedulerReady;

    private Schedulers() {
    }

    /**
     * Initialises the facade with the plugin instance used for submissions.
     *
     * @param plugin The plugin instance.
     */
    public static void init(@NotNull Plugin plugin) {
        Schedulers.plugin = plugin;
    }

    /**
     * Runs a task on the global tick thread (Paper's "main thread") as soon as possible.
     *
     * @param task The task to run.
     * @return A handle that cancels the submission if it has not started yet.
     */
    @NotNull
    public static CancellableTask sync(@NotNull Runnable task) {
        if (!isInitialised() || isGlobalTickThread()) {
            task.run();
            return CancellableTask.NONE;
        }
        return track(new ScheduledTaskHandle(Bukkit.getGlobalRegionScheduler().runDelayed(
                requirePlugin(), scheduled -> task.run(), 1L)));
    }

    /**
     * Submits a task to run on the global tick thread as soon as possible without waiting for it.
     *
     * <p>Use this from code that runs on the global tick thread itself but outside the tick body
     * (plugin enable, event callbacks): waiting for a scheduled task there would deadlock, because
     * the only thread that can run the task is blocked waiting for the result.</p>
     *
     * @param task The task to run.
     * @return A handle that cancels the submission while it is still pending.
     */
    @NotNull
    public static CancellableTask submit(@NotNull Runnable task) {
        if (!isInitialised() || isGlobalTickThread()) {
            task.run();
            return CancellableTask.NONE;
        }
        return track(new ScheduledTaskHandle(Bukkit.getGlobalRegionScheduler().runDelayed(
                requirePlugin(), scheduled -> task.run(), 1L)));
    }

    /**
     * Runs a value-producing task on the global tick thread and waits for its result.
     *
     * <p>Use this instead of {@link #sync(Runnable)} when the caller needs the value (or needs the
     * side effect to have happened) before continuing, such as applying world settings during a
     * configuration load. The wait is bounded so a stalled global tick thread cannot hang the
     * caller forever.</p>
     *
     * @param task The task to run.
     * @param <T>  The result type.
     * @return The value produced by the task.
     */
    @NotNull
    public static <T> T sync(@NotNull Supplier<T> task) {
        if (!isInitialised() || isGlobalTickThread()) {
            return task.get();
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        track(new ScheduledTaskHandle(Bukkit.getGlobalRegionScheduler().runDelayed(
                requirePlugin(), scheduled -> {
                    try {
                        result.complete(task.get());
                    } catch (Throwable throwable) {
                        result.completeExceptionally(throwable);
                    }
                }, 1L)));
        try {
            return result.get(REGION_TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the global tick thread", e);
        } catch (ExecutionException e) {
            throw propagate(e.getCause());
        } catch (TimeoutException e) {
            throw new IllegalStateException("Timed out waiting for the global tick thread", e);
        }
    }

    /**
     * Runs a task on the global tick thread after the given delay.
     *
     * @param delayTicks The delay in ticks.
     * @param task       The task to run.
     * @return A handle that cancels the submission while it is still pending.
     */
    @NotNull
    public static CancellableTask delayed(long delayTicks, @NotNull Runnable task) {
        if (!isInitialised() || (delayTicks <= 0L && isGlobalTickThread())) {
            task.run();
            return CancellableTask.NONE;
        }
        // The legacy CraftScheduler on Folia-based servers rejects all synchronous submissions
        // outright (CraftScheduler.handle throws), so the platform's global region scheduler is the
        // only way to get work onto the global tick thread.
        return track(new ScheduledTaskHandle(Bukkit.getGlobalRegionScheduler().runDelayed(
                requirePlugin(), scheduled -> task.run(), Math.max(1L, delayTicks))));
    }

    /**
     * Runs a task on the platform's asynchronous scheduler.
     *
     * @param task The task to run. Must not touch Bukkit state.
     * @return A handle that cancels the submission while it is still pending.
     */
    @NotNull
    public static CancellableTask async(@NotNull Runnable task) {
        if (!isInitialised()) {
            task.run();
            return CancellableTask.NONE;
        }
        if (isFoliaSchedulerReady()) {
            return track(new ScheduledTaskHandle(Bukkit.getAsyncScheduler().runNow(
                    requirePlugin(),
                    (io.papermc.paper.threadedregions.scheduler.ScheduledTask scheduled) -> task.run())));
        }
        return track(new BukkitTaskHandle(
                Bukkit.getScheduler().runTaskAsynchronously(requirePlugin(), task)));
    }

    /**
     * Runs a value-producing task on the region thread that owns the anchor chunk and waits for its
     * result.
     *
     * <p>Folia-based servers forbid reading or modifying a world from a thread that does not own the
     * relevant region: the platform's tick-thread check only lets the owning region thread
     * (or a shutdown thread) through, so the global tick thread and plugin-created threads
     * cannot touch blocks directly. This method hands the work to the owning region thread via
     * {@code Bukkit.getRegionScheduler()} and blocks until it answers, preserving the synchronous
     * shape the original Paper code expects.</p>
     *
     * <p>The chunk must belong to a loaded world; if the caller already is the owning region thread,
     * the call would wait for itself, so callers should avoid using this from inside region-bound
     * work for the very same chunk.</p>
     *
     * @param world  The world whose region thread should run the task.
     * @param anchor A location inside the chunk the region is chosen by.
     * @param task   The task to run. It may touch the world's blocks and entities.
     * @param <T>    The result type.
     * @return The value produced by the task.
     */
    @NotNull
    public static <T> T onRegion(@NotNull World world, @NotNull Location anchor, @NotNull Supplier<T> task) {
        if (isGlobalTickThread()) {
            throw new IllegalStateException("Schedulers.onRegion must not be called on the global tick thread"
                    + ": it blocks until the region answers and would stall the server");
        }
        if (!isInitialised() || !isFoliaSchedulerReady() || ownsChunk(world, anchor)) {
            return task.get();
        }
        CompletableFuture<T> result = new CompletableFuture<>();
        Bukkit.getRegionScheduler().execute(
                requirePlugin(),
                world,
                anchor.getBlockX() >> 4,
                anchor.getBlockZ() >> 4,
                () -> {
                    try {
                        result.complete(task.get());
                    } catch (Throwable throwable) {
                        result.completeExceptionally(throwable);
                    }
                });
        try {
            return result.get(REGION_TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for the " + world.getName()
                    + " region thread", e);
        } catch (ExecutionException e) {
            throw propagate(e.getCause());
        } catch (TimeoutException e) {
            throw new IllegalStateException("Timed out waiting for the " + world.getName()
                    + " region thread", e);
        }
    }

    /**
     * Runs a value-producing task on the owning region thread and reports the result to a callback,
     * without blocking the calling thread.
     *
     * <p>This is the safe form for callers that may themselves run on the global tick thread
     * (scheduled retries, event callbacks): waiting inside such a task deadlocks the server when the
     * region scheduler has no spare worker.</p>
     *
     * @param world   The world whose region thread should run the task.
     * @param anchor  A location inside the chunk the region is chosen by.
     * @param task    The task to run. It may touch the world's blocks and entities.
     * @param success Called with the produced value on the region thread.
     * @param failure Called on the submitting thread if the region could not run the task.
     * @param <T>     The result type.
     */
    public static <T> void onRegionAsync(@NotNull World world, @NotNull Location anchor, @NotNull Supplier<T> task,
                                        @NotNull Consumer<T> success, @NotNull Runnable failure) {
        final CompletableFuture<T> result = new CompletableFuture<>();
        result.thenAccept(success);
        Bukkit.getRegionScheduler().execute(
                requirePlugin(),
                world,
                anchor.getBlockX() >> 4,
                anchor.getBlockZ() >> 4,
                () -> {
                    try {
                        result.complete(task.get());
                    } catch (Throwable throwable) {
                        result.completeExceptionally(throwable);
                    }
                });
        // Do not block the caller; report a missing/unrunnable region asynchronously.
        result.orTimeout(REGION_TASK_TIMEOUT_SECONDS, TimeUnit.SECONDS).exceptionally(throwable -> {
            if (!result.isDone()) {
                result.cancel(false);
            }
            failure.run();
            return null;
        });
    }

    /**
     * Runs a task on the region thread that owns the given entity, without waiting for it.
     *
     * <p>Used after teleports to adjust entity state (mounting passengers, velocity) where the
     * caller is a command thread or an asynchronous completion callback: waiting there would stall
     * the calling thread, and on the global tick thread it would stall the whole server.</p>
     *
     * @param entity The entity whose region thread should run the task.
     * @param task   The task to run. It may touch the entity's state.
     */
    public static boolean onEntity(@NotNull Entity entity, @NotNull Runnable task) {
        if (!isInitialised()) {
            runGuarded(task);
            return true;
        }
        io.papermc.paper.threadedregions.scheduler.EntityScheduler scheduler = null;
        try {
            scheduler = entity.getScheduler();
        } catch (RuntimeException | LinkageError e) {
            Logging.fine("Entity %s has no per-entity scheduler: %s", entity.getType(), e.getMessage());
        }
        if (scheduler == null) {
            // Platform without per-entity scheduling: fall back to the chunk's region thread.
            return hopToRegion(entity.getWorld(), entity.getLocation(), task);
        }
        try {
            final io.papermc.paper.threadedregions.scheduler.ScheduledTask handle =
                    scheduler.run(requirePlugin(), scheduled -> runGuarded(task), null);
            if (handle != null) {
                track(new ScheduledTaskHandle(handle));
                return true;
            }
            Logging.fine("Entity %s is retired; dropping region task", entity.getType());
            return false;
        } catch (RuntimeException | LinkageError e) {
            Logging.fine("Could not schedule work on the region thread of %s: %s",
                    entity.getType(), e.getMessage());
            return false;
        }
    }

    /**
     * Runs a value-producing task on the owning region thread, falling back to a value when the hop
     * is impossible or fails.
     *
     * <p>Event handlers and command callbacks can run on the global tick thread, where
     * {@link #onRegion} deliberately refuses to run because it would block the only thread that could
     * answer. This variant keeps such callers working instead of aborting the surrounding event.</p>
     *
     * @param world    The world whose region thread should run the task.
     * @param anchor   A location inside the chunk the region is chosen by.
     * @param task     The task to run. It may touch the world's blocks and entities.
     * @param fallback Supplies the value used when the region cannot be reached.
     * @param <T>      The result type.
     * @return The value produced by the task, or by {@code fallback}.
     */
    public static <T> T tryOnRegion(@NotNull World world, @NotNull Location anchor,
                                   @NotNull Supplier<T> task, @NotNull Supplier<T> fallback) {
        if (!isInitialised() || !isFoliaSchedulerReady()) {
            return task.get();
        }
        if (isGlobalTickThread()) {
            Logging.fine("Skipping region task for %s: already on the global tick thread", world.getName());
            return fallback.get();
        }
        try {
            return onRegion(world, anchor, task);
        } catch (RuntimeException e) {
            Logging.fine("Region task for %s failed (%s); using fallback", world.getName(), e.getMessage());
            return fallback.get();
        }
    }

    /**
     * Hands a task to the region thread owning the given chunk without waiting for it.
     *
     * @param world  The world the chunk belongs to.
     * @param anchor A location inside the chunk.
     * @param task   The task to run.
     */
    private static boolean hopToRegion(@NotNull World world, @NotNull Location anchor, @NotNull Runnable task) {
        if (!isFoliaSchedulerReady()) {
            runGuarded(task);
            return true;
        }
        Bukkit.getRegionScheduler().execute(
                requirePlugin(),
                world,
                anchor.getBlockX() >> 4,
                anchor.getBlockZ() >> 4,
                () -> runGuarded(task));
        return true;
    }

    /**
     * Runs a task and reports any failure instead of letting it escape into the platform scheduler.
     *
     * @param task The task to run.
     */
    private static void runGuarded(@NotNull Runnable task) {
        try {
            task.run();
        } catch (Throwable throwable) {
            Logging.warning("Scheduled task failed: %s", throwable.getMessage());
        }
    }

    /**
     * Cancels every task this plugin submitted through the facade that is still pending.
     */
    public static void cancelAll() {
        for (CancellableTask handle : TRACKED) {
            try {
                handle.cancel();
            } catch (RuntimeException ignored) {
                // The handle already reached a terminal state, nothing to do.
            }
        }
        TRACKED.clear();
    }

    /**
     * Whether the facade has been initialised from the plugin's onEnable.
     *
     * <p>Before that point (for example in unit tests that never start a server) submissions run
     * inline instead of being queued.</p>
     *
     * @return True once {@link #init(Plugin)} has been called.
     */
    public static boolean isInitialised() {
        return plugin != null;
    }

    /**
     * Whether the platform's Folia-style region schedulers are available to this plugin.
     *
     * <p>Detected reflectively so the plugin keeps one code path and simply falls back to the legacy
     * Bukkit scheduler when running on plain Paper/Spigot.</p>
     *
     * @return True if {@code io.papermc.paper.threadedregions.RegionizedServer} is present.
     */
    public static boolean isFoliaSchedulerReady() {
        Boolean cached = foliaSchedulerReady;
        if (cached == null) {
            cached = probeFolia();
            foliaSchedulerReady = cached;
        }
        return cached;
    }

    /**
     * Probes for the Folia region-threading classes on the running server.
     *
     * @return True if the region threading infrastructure is loaded.
     */
    private static boolean probeFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    /**
     * Whether the calling thread is the platform's global tick thread.
     *
     * <p>{@code Bukkit.isPrimaryThread()} on Folia means "any tick thread", including region
     * threads. That is too weak for this facade: work that requires the global serial point (world
     * creation, world settings, game rules) would run inline on a region thread and trip
     * {@code ensureGlobalTickThread}. So on Folia-like servers we use the stricter
     * {@code RegionizedServer.isGlobalTickThread()} probe.</p>
     *
     * @return True only when the caller is the global tick thread.
     */
    private static boolean isGlobalTickThread() {
        if (isFoliaSchedulerReady()) {
            try {
                // Reflected: some Paper API builds ship without the Folia region-threading classes.
                final Object result = Class.forName("io.papermc.paper.threadedregions.RegionizedServer")
                        .getMethod("isGlobalTickThread")
                        .invoke(null);
                return (result instanceof Boolean) && (Boolean) result;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return false;
            }
        }
        return Bukkit.isPrimaryThread();
    }

    /**
     * Whether the calling thread is a region tick thread, that is any tick thread other than the
     * global one.
     *
     * <p>In-game chat commands execute on the player's region thread. Work that needs the global
     * serial point cannot run there, and blocking such a thread while waiting for the global tick
     * stalls the scheduler, so callers must defer instead of waiting.</p>
     *
     * @return True when the caller is a non-global tick thread.
     */
    public static boolean isRegionTickThread() {
        return !isGlobalTickThread() && Bukkit.isPrimaryThread();
    }

    /**
     * Returns the plugin instance used for submissions.
     *
     * @return The plugin instance.
     */
    @NotNull
    private static Plugin requirePlugin() {
        Plugin current = plugin;
        if (current == null) {
            throw new IllegalStateException("Schedulers.init(plugin) must be called from onEnable");
        }
        return current;
    }

    /**
     * Best-effort check whether the calling thread already owns the region of the anchor chunk.
     *
     * <p>Region objects are server internals, so this is resolved reflectively; any failure simply
     * reports "not the owner" and lets the caller hop to the region thread instead.</p>
     *
     * @param world  The world the chunk belongs to.
     * @param anchor A location inside the chunk.
     * @return True only when it is certain that the current thread owns the chunk's region.
     */
    private static boolean ownsChunk(@NotNull World world, @NotNull Location anchor) {
        try {
            Class<?> schedulerClass = Class.forName("io.papermc.paper.threadedregions.TickRegionScheduler");
            Object currentRegion = schedulerClass.getMethod("getCurrentRegion").invoke(null);
            if (currentRegion == null) {
                return false;
            }
            Object serverLevel = world.getClass().getMethod("getHandle").invoke(world);
            Object regioniser = serverLevel.getClass().getField("regioniser").get(serverLevel);
            Object owningRegion = regioniser.getClass()
                    .getMethod("getRegionAtUnsynchronised", int.class, int.class)
                    .invoke(regioniser, anchor.getBlockX() >> 4, anchor.getBlockZ() >> 4);
            return owningRegion == currentRegion;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Re-throws a task failure as-is when possible.
     *
     * @param throwable The failure to re-throw.
     * @return Never returns normally; declared as {@link RuntimeException} for call-site typing.
     */
    @NotNull
    private static RuntimeException propagate(@NotNull Throwable throwable) {
        if (throwable instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        if (throwable instanceof Error error) {
            throw error;
        }
        return new IllegalStateException(throwable);
    }

    /**
     * Records a handle and prunes finished entries once the set grows large.
     *
     * @param handle The handle to record.
     * @return The same handle, for chaining.
     */
    @NotNull
    private static CancellableTask track(@NotNull CancellableTask handle) {
        if (handle == CancellableTask.NONE) {
            return handle;
        }
        TRACKED.add(handle);
        if (TRACKED.size() >= 64) {
            TRACKED.removeIf(CancellableTask::isDone);
        }
        return handle;
    }

    /**
     * Adapts a Folia {@code ScheduledTask} to Multiverse's {@link CancellableTask} contract.
     */
    private static final class ScheduledTaskHandle implements CancellableTask {

        /** The wrapped platform task. */
        @NotNull
        private final io.papermc.paper.threadedregions.scheduler.ScheduledTask task;

        private ScheduledTaskHandle(@NotNull io.papermc.paper.threadedregions.scheduler.ScheduledTask task) {
            this.task = task;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean cancel() {
            return task.cancel() == io.papermc.paper.threadedregions.scheduler.ScheduledTask.CancelledState.CANCELLED_BY_CALLER;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean isCancelled() {
            return task.isCancelled();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean isDone() {
            io.papermc.paper.threadedregions.scheduler.ScheduledTask.ExecutionState state = task.getExecutionState();
            return state == io.papermc.paper.threadedregions.scheduler.ScheduledTask.ExecutionState.FINISHED
                    || state == io.papermc.paper.threadedregions.scheduler.ScheduledTask.ExecutionState.CANCELLED
                    || state == io.papermc.paper.threadedregions.scheduler.ScheduledTask.ExecutionState.CANCELLED_RUNNING;
        }
    }

    /**
     * Adapts a legacy {@link BukkitTask} to Multiverse's {@link CancellableTask} contract.
     */
    private static final class BukkitTaskHandle implements CancellableTask {

        /** The wrapped legacy task. */
        @NotNull
        private final BukkitTask task;

        private BukkitTaskHandle(@NotNull BukkitTask task) {
            this.task = task;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean cancel() {
            task.cancel();
            return task.isCancelled();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean isCancelled() {
            return task.isCancelled();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean isDone() {
            return task.isCancelled();
        }
    }
}
