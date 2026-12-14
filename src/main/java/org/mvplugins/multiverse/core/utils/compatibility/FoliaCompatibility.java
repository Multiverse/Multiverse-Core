package org.mvplugins.multiverse.core.utils.compatibility;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import com.dumptruckman.minecraft.util.Logging;
import io.papermc.lib.PaperLib;
import io.vavr.control.Try;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import org.mvplugins.multiverse.core.utils.ReflectHelper;

/**
 * Compatibility utility for Folia and Folia forks (such as Canvas, Haybale, and Luminol)
 * while retaining full compatibility with Paper and Spigot servers.
 */
@ApiStatus.Experimental
public final class FoliaCompatibility {

    private static final boolean IS_FOLIA;
    private static final boolean HAS_GLOBAL_REGION_SCHEDULER;
    private static final boolean HAS_REGION_SCHEDULER;
    private static final boolean HAS_ASYNC_SCHEDULER;
    private static final boolean HAS_ENTITY_SCHEDULER;
    private static final boolean HAS_IS_GLOBAL_TICK_THREAD;
    private static final boolean HAS_IS_OWNED_BY_CURRENT_REGION;
    private static final boolean HAS_DIRECT_TELEPORT_ASYNC;
    private static final Try<Method> CANVAS_UNLOAD_WORLD_ASYNC_METHOD;

    static {
        IS_FOLIA = ReflectHelper.hasClass("io.papermc.paper.threadedregions.RegionizedServer");
        HAS_GLOBAL_REGION_SCHEDULER = ReflectHelper.hasMethod(Server.class, "getGlobalRegionScheduler");
        HAS_REGION_SCHEDULER = ReflectHelper.hasMethod(Server.class, "getRegionScheduler");
        HAS_ASYNC_SCHEDULER = ReflectHelper.hasMethod(Server.class, "getAsyncScheduler");
        HAS_ENTITY_SCHEDULER = ReflectHelper.hasMethod(Entity.class, "getScheduler");
        HAS_IS_GLOBAL_TICK_THREAD = ReflectHelper.hasMethod(Server.class, "isGlobalTickThread");
        HAS_IS_OWNED_BY_CURRENT_REGION = ReflectHelper.hasMethod(
                Server.class, "isOwnedByCurrentRegion", Location.class);
        HAS_DIRECT_TELEPORT_ASYNC = ReflectHelper.hasMethod(Entity.class, "teleportAsync", Location.class);
        CANVAS_UNLOAD_WORLD_ASYNC_METHOD = ReflectHelper.tryGetMethod(
                Server.class, "unloadWorldAsync", World.class, boolean.class, Consumer.class);
    }

    /**
     * Checks whether the server is running Folia or a regionized Folia fork (such as Canvas, Haybale, or Luminol).
     *
     * @return True if running on Folia or a Folia fork.
     */
    public static boolean isFolia() {
        return IS_FOLIA;
    }

    /**
     * Checks whether the server exposes Canvas's {@code Server#unloadWorldAsync} API.
     *
     * @return True if Canvas-style async world unloading is supported.
     */
    public static boolean hasCanvasAsyncWorldUnload() {
        return CANVAS_UNLOAD_WORLD_ASYNC_METHOD.isSuccess();
    }

    /**
     * Checks whether the current thread is Folia's global tick thread.
     * On non-Folia servers, returns {@link Bukkit#isPrimaryThread()}.
     *
     * @return True if running on the global tick thread (or primary thread on non-Folia).
     */
    public static boolean isGlobalTickThread() {
        if (IS_FOLIA && HAS_IS_GLOBAL_TICK_THREAD) {
            return Bukkit.getServer().isGlobalTickThread();
        }
        return Bukkit.isPrimaryThread();
    }

    /**
     * Checks whether the current thread owns the region for the given location.
     * Always returns true on non-Folia servers.
     *
     * @param location The location to check.
     * @return True if owned by current region (or not running on Folia).
     */
    public static boolean isOwnedByCurrentRegion(@NotNull Location location) {
        if (!IS_FOLIA || !HAS_IS_OWNED_BY_CURRENT_REGION || location.getWorld() == null) {
            return true;
        }
        return Bukkit.getServer().isOwnedByCurrentRegion(location);
    }

    /**
     * Checks whether the current thread owns the region for the given chunk coordinates.
     * Always returns true on non-Folia servers.
     *
     * @param world  The world.
     * @param chunkX The chunk X coordinate.
     * @param chunkZ The chunk Z coordinate.
     * @return True if owned by current region (or not running on Folia).
     */
    public static boolean isOwnedByCurrentRegion(@NotNull World world, int chunkX, int chunkZ) {
        if (!IS_FOLIA || !HAS_IS_OWNED_BY_CURRENT_REGION) {
            return true;
        }
        return Bukkit.getServer().isOwnedByCurrentRegion(world, chunkX, chunkZ);
    }

    /**
     * Checks whether the current thread owns the region for the given entity.
     * Always returns true on non-Folia servers.
     *
     * @param entity The entity to check.
     * @return True if owned by current region (or not running on Folia).
     */
    public static boolean isOwnedByCurrentRegion(@NotNull Entity entity) {
        if (!IS_FOLIA || !HAS_IS_OWNED_BY_CURRENT_REGION) {
            return true;
        }
        return Bukkit.getServer().isOwnedByCurrentRegion(entity);
    }

    /**
     * Runs the given task on the global tick thread (or immediately if already on it, or on non-Folia servers).
     *
     * @param plugin The owning plugin.
     * @param task   The task to execute.
     */
    public static void runGlobal(@NotNull Plugin plugin, @NotNull Runnable task) {
        if (!IS_FOLIA) {
            runOnPrimaryThread(plugin, task);
        } else if (isGlobalTickThread() || !HAS_GLOBAL_REGION_SCHEDULER) {
            task.run();
        } else {
            Bukkit.getServer().getGlobalRegionScheduler().run(plugin, scheduledTask -> task.run());
        }
    }

    /**
     * Schedules a task to run on the global tick thread after the specified delay in ticks.
     *
     * @param plugin     The owning plugin.
     * @param task       The task to execute.
     * @param delayTicks Delay in ticks (clamped to >= 1 on Folia).
     * @return A handle that can cancel the scheduled task.
     */
    public static @NotNull TaskHandle runGlobalLater(@NotNull Plugin plugin, @NotNull Runnable task, long delayTicks) {
        if (IS_FOLIA && HAS_GLOBAL_REGION_SCHEDULER) {
            var scheduled = Bukkit.getServer().getGlobalRegionScheduler()
                    .runDelayed(plugin, t -> task.run(), Math.max(1L, delayTicks));
            return scheduled::cancel;
        }
        BukkitTask bukkitTask = Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(0L, delayTicks));
        return bukkitTask::cancel;
    }

    /**
     * Runs a task asynchronously using Folia's AsyncScheduler when on Folia, or Bukkit's async scheduler otherwise.
     *
     * @param plugin The owning plugin.
     * @param task   The task to execute.
     */
    public static void runAsync(@NotNull Plugin plugin, @NotNull Runnable task) {
        if (IS_FOLIA && HAS_ASYNC_SCHEDULER) {
            Bukkit.getServer().getAsyncScheduler().runNow(plugin, scheduledTask -> task.run());
        } else {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
        }
    }

    /**
     * Runs a task on the region thread owning the given entity.
     *
     * @param plugin The owning plugin.
     * @param entity The target entity.
     * @param task   The task to execute.
     */
    public static void runAtEntity(@NotNull Plugin plugin, @NotNull Entity entity, @NotNull Runnable task) {
        runAtEntity(plugin, entity, task, null);
    }

    /**
     * Runs a task on the region thread owning the given entity, with an optional retired callback if the entity
     * is removed before execution.
     *
     * @param plugin  The owning plugin.
     * @param entity  The target entity.
     * @param task    The task to execute.
     * @param retired Optional callback if the entity is retired before execution.
     */
    public static void runAtEntity(
            @NotNull Plugin plugin,
            @NotNull Entity entity,
            @NotNull Runnable task,
            @Nullable Runnable retired) {
        if (IS_FOLIA && HAS_ENTITY_SCHEDULER) {
            var scheduled = entity.getScheduler().run(plugin, scheduledTask -> task.run(), retired);
            if (scheduled == null && retired != null) {
                retired.run();
            }
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    /**
     * Runs a task immediately if the current thread owns the entity (or on non-Folia servers on primary thread),
     * otherwise schedules it on the entity's owning region thread.
     *
     * @param plugin The owning plugin.
     * @param entity The target entity.
     * @param task   The task to execute.
     */
    public static void runAtEntityNowOrSchedule(
            @NotNull Plugin plugin,
            @NotNull Entity entity,
            @NotNull Runnable task) {
        if (!IS_FOLIA) {
            runOnPrimaryThread(plugin, task);
        } else if (isOwnedByCurrentRegion(entity)) {
            task.run();
        } else {
            runAtEntity(plugin, entity, task);
        }
    }

    /**
     * Schedules a delayed task on the region thread owning the given entity.
     *
     * @param plugin     The owning plugin.
     * @param entity     The target entity.
     * @param task       The task to execute.
     * @param delayTicks Delay in ticks (clamped to >= 1 on Folia).
     * @return A handle that can cancel the scheduled task.
     */
    public static @NotNull TaskHandle runAtEntityLater(
            @NotNull Plugin plugin,
            @NotNull Entity entity,
            @NotNull Runnable task,
            long delayTicks) {
        if (IS_FOLIA && HAS_ENTITY_SCHEDULER) {
            var scheduled = entity.getScheduler().runDelayed(
                    plugin, t -> task.run(), null, Math.max(1L, delayTicks));
            return scheduled != null ? scheduled::cancel : TaskHandle.NO_OP;
        }
        BukkitTask bukkitTask = Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(0L, delayTicks));
        return bukkitTask::cancel;
    }

    /**
     * Runs a task on the region thread owning the given location.
     *
     * @param plugin   The owning plugin.
     * @param location The target location.
     * @param task     The task to execute.
     */
    public static void runAtLocation(@NotNull Plugin plugin, @NotNull Location location, @NotNull Runnable task) {
        if (IS_FOLIA && HAS_REGION_SCHEDULER && location.getWorld() != null) {
            Bukkit.getServer().getRegionScheduler().run(plugin, location, scheduledTask -> task.run());
        } else {
            runOnPrimaryThread(plugin, task);
        }
    }

    /**
     * Runs a task immediately if the current thread owns the location's region,
     * otherwise schedules it on the region thread owning the location.
     *
     * @param plugin   The owning plugin.
     * @param location The target location.
     * @param task     The task to execute.
     */
    public static void runAtLocationNowOrSchedule(
            @NotNull Plugin plugin,
            @NotNull Location location,
            @NotNull Runnable task) {
        if (!IS_FOLIA) {
            runOnPrimaryThread(plugin, task);
        } else if (isOwnedByCurrentRegion(location)) {
            task.run();
        } else {
            runAtLocation(plugin, location, task);
        }
    }

    /**
     * Teleports an entity asynchronously using native {@link Entity#teleportAsync(Location)} when available,
     * bypassing PaperLib's legacy 1.x version regex that fails on Minecraft 26.x+.
     *
     * @param entity   The entity to teleport.
     * @param location The destination location.
     * @return A future completing with whether the teleport succeeded.
     */
    public static @NotNull CompletableFuture<Boolean> teleportAsync(
            @NotNull Entity entity,
            @NotNull Location location) {
        if (HAS_DIRECT_TELEPORT_ASYNC && (IS_FOLIA || !isMockEntity(entity))) {
            try {
                return entity.teleportAsync(location);
            } catch (UnsupportedOperationException ex) {
                if (IS_FOLIA) {
                    throw ex;
                }
            }
        }
        return PaperLib.teleportAsync(entity, location);
    }

    /**
     * Unloads a world asynchronously using Canvas's {@code Server#unloadWorldAsync(World, boolean, Consumer)} API.
     * Must be called on the global tick thread (this method will automatically hop to it if needed).
     *
     * @param plugin   The owning plugin.
     * @param world    The world to unload.
     * @param save     Whether to save chunks before unloading.
     * @param callback Callback receiving the normalized {@link WorldUnloadOutcome} on the global tick thread.
     * @return True if Canvas async world unload was dispatched, false if the server does not support it.
     */
    public static boolean unloadWorldAsyncCanvas(
            @NotNull Plugin plugin,
            @NotNull World world,
            boolean save,
            @NotNull Consumer<WorldUnloadOutcome> callback) {
        if (CANVAS_UNLOAD_WORLD_ASYNC_METHOD.isFailure()) {
            return false;
        }
        Method method = CANVAS_UNLOAD_WORLD_ASYNC_METHOD.get();
        runGlobal(plugin, () -> {
            Consumer<Object> rawCallback = result -> callback.accept(WorldUnloadOutcome.fromCanvasResult(result));
            ReflectHelper.tryInvokeMethod(Bukkit.getServer(), method, world, save, rawCallback)
                    .onFailure(ex -> {
                        Logging.severe("Failed to invoke Canvas unloadWorldAsync for world %s: %s",
                                world.getName(), ex.getMessage());
                        callback.accept(WorldUnloadOutcome.UNKNOWN);
                    });
        });
        return true;
    }

    private static void runOnPrimaryThread(@NotNull Plugin plugin, @NotNull Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    private static boolean isMockEntity(@NotNull Entity entity) {
        return entity.getClass().getName().startsWith("org.mockbukkit.");
    }

    private FoliaCompatibility() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }

    /**
     * Cancellable task handle abstracting over Folia's {@code ScheduledTask} and Bukkit's {@code BukkitTask}.
     */
    @FunctionalInterface
    public interface TaskHandle {
        /**
         * A no-op handle used when a task was not scheduled (for example, entity already retired).
         */
        TaskHandle NO_OP = () -> {};

        /**
         * Cancels this scheduled task if it has not already run.
         */
        void cancel();
    }

    /**
     * Normalized outcome of a Canvas/Folia-fork asynchronous world unload call.
     */
    public enum WorldUnloadOutcome {
        /** World was successfully unloaded. */
        SUCCESS,
        /** Unload failed because players are still in the world. */
        PLAYERS_PRESENT,
        /** Unload failed because players are currently joining the world. */
        PLAYERS_JOINING,
        /** Unload failed because the world is already unloading. */
        ALREADY_UNLOADING,
        /** Unload failed because the target is the default overworld. */
        IS_OVERWORLD,
        /** Unload failed because the unload event was cancelled. */
        UNLOAD_EVENT_CANCELLED,
        /** Unload failed because the server is shutting down. */
        IS_SHUTDOWN,
        /** Unload failed for an unknown reason. */
        UNKNOWN;

        private static final Map<String, WorldUnloadOutcome> CANVAS_RESULT_MAP = Map.of(
                "SUCCESS", SUCCESS,
                "FAIL_PLAYERS_PRESENT", PLAYERS_PRESENT,
                "FAIL_PLAYERS_JOINING", PLAYERS_JOINING,
                "FAIL_ALREADY_UNLOADING", ALREADY_UNLOADING,
                "FAIL_IS_OVERWORLD", IS_OVERWORLD,
                "FAIL_UNLOAD_EVENT", UNLOAD_EVENT_CANCELLED,
                "FAIL_IS_SHUTDOWN", IS_SHUTDOWN);

        /**
         * Checks whether this outcome represents a successful unload.
         *
         * @return True if {@link #SUCCESS}.
         */
        public boolean isSuccess() {
            return this == SUCCESS;
        }

        /**
         * Maps a raw Canvas {@code WorldUnloadResult} enum instance (or name) to a {@link WorldUnloadOutcome}.
         *
         * @param result The raw Canvas result object.
         * @return The normalized outcome.
         */
        public static WorldUnloadOutcome fromCanvasResult(@Nullable Object result) {
            if (result == null) {
                return UNKNOWN;
            }
            return CANVAS_RESULT_MAP.getOrDefault(result.toString(), UNKNOWN);
        }
    }
}
