package org.mvplugins.multiverse.core.world;

import io.vavr.control.Option;
import org.bukkit.NamespacedKey;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import org.mvplugins.multiverse.core.world.key.WorldKeyOrName;

/**
 * A reference to a world by its key that can be stored and used to retrieve the current world instance at runtime.
 * <br />
 * Stored {@link MultiverseWorld} and {@link LoadedMultiverseWorld} instances become stale when a world is reloaded
 * or regenerated. This reference looks up the world on each call to {@link #get()} or {@link #getLoaded()}, allowing
 * callers to keep the reference across those operations and retrieve the current instance when needed.
 * Store this reference rather than caching the world instances returned by its methods.
 * <br />
 * Obtain a reference using {@link MultiverseWorld#asRef()}. Resolving a reference does not load the world.
 *
 * @since 5.9
 */
@ApiStatus.AvailableSince("5.9")
public class MultiverseWorldRef {

    private final WorldKeyOrName keyOrName;
    private final WorldStore worldStore;

    MultiverseWorldRef(@NotNull WorldKeyOrName keyOrName, @NotNull WorldStore worldStore) {
        this.keyOrName = keyOrName;
        this.worldStore = worldStore;
    }

    /**
     * Gets the key or name of the world this reference points to.
     *
     * @return The key or name of the world.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public @NotNull WorldKeyOrName getKeyOrName() {
        return keyOrName;
    }

    /**
     * Gets the key of the world this reference points to.
     *
     * @return The key of the world.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public @NotNull NamespacedKey getKey() {
        return keyOrName.usableKey();
    }

    /**
     * Gets the name of the world this reference points to.
     *
     * @return The name of the world.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public @NotNull String getName() {
        return keyOrName.usableName();
    }

    /**
     * Gets the current world instance for this reference's key, whether loaded or unloaded.
     * The world is looked up on each call so the returned instance reflects reloads and regeneration.
     *
     * @return The current world instance wrapped in an Option, or None if the world is no longer managed by Multiverse.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public Option<MultiverseWorld> get() {
        return worldStore.getWorld(keyOrName.usableKey());
    }

    /**
     * Gets the current loaded world instance for this reference's key without loading the world.
     * The world is looked up on each call so the returned instance reflects reloads and regeneration.
     *
     * @return The current loaded world instance wrapped in an Option, or None if the world is unloaded or no longer
     *         managed by Multiverse.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public Option<LoadedMultiverseWorld> getLoaded() {
        return worldStore.getLoadedWorld(keyOrName.usableKey());
    }
}
