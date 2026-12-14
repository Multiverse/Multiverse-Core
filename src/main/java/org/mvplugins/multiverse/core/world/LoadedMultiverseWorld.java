package org.mvplugins.multiverse.core.world;

import java.util.List;
import java.util.UUID;

import com.dumptruckman.minecraft.util.Logging;
import io.vavr.control.Option;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.WorldType;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import org.mvplugins.multiverse.core.MultiverseCore;
import org.mvplugins.multiverse.core.teleportation.BlockSafety;
import org.mvplugins.multiverse.core.teleportation.LocationManipulation;
import org.mvplugins.multiverse.core.utils.Schedulers;
import org.mvplugins.multiverse.core.world.entity.EntityPurger;
import org.mvplugins.multiverse.core.world.location.NullSpawnLocation;
import org.mvplugins.multiverse.core.world.location.SpawnLocation;

/**
 * Extension of {@link MultiverseWorld} that represents a world that is currently loaded with bukkit world object.
 * <br />
 * Do not store instances of this class for future use during runtime. Worlds can be unloaded, removed, reloaded,
 * or regenerated, making stored instances stale. Instead, store a {@link MultiverseWorldRef} obtained from
 * {@link #asRef()} and call {@link MultiverseWorldRef#getLoaded()} when a loaded world is needed. The reference
 * returns an empty Option when the world is unloaded or no longer managed by Multiverse.
 */
public final class LoadedMultiverseWorld extends MultiverseWorld {

    /** Backoff delays (in ticks) for re-checking a spawn whose regions were not available yet. */
    private static final long[] SPAWN_RECHECK_DELAYS = {200L, 600L, 1800L, 3600L};

    private final UUID worldUid;

    private final BlockSafety blockSafety;
    private final LocationManipulation locationManipulation;
    private final EntityPurger entityPurger;

    LoadedMultiverseWorld(
            @NotNull World world,
            @NotNull WorldConfig worldConfig,
            @NotNull MultiverseCore multiverseCore
            ) {
        super(worldConfig, multiverseCore);
        this.worldUid = world.getUID();
        this.blockSafety = multiverseCore.getServiceLocator().getService(BlockSafety.class);
        this.locationManipulation = multiverseCore.getServiceLocator().getService(LocationManipulation.class);
        this.entityPurger = multiverseCore.getServiceLocator().getService(EntityPurger.class);

        setupWorldConfig(world);
        setupSpawnLocation(world);
        purgeEntitiesOnLoad();
    }

    private void setupWorldConfig(World world) {
        worldConfig.setMVWorld(this);
        worldConfig.load();
        worldConfig.setEnvironment(world.getEnvironment());
        worldConfig.setSeed(world.getSeed());
        worldConfig.setLegacyWorldName(world.getName());
    }

    private void setupSpawnLocation(World world) {
        Location spawnLocation = worldConfig.getSpawnLocation();
        if (spawnLocation == null || spawnLocation instanceof NullSpawnLocation) {
            SpawnLocation newLocation = new SpawnLocation(readSpawnFromWorld(world));
            worldConfig.setSpawnLocation(newLocation);
        }
    }

    private Location readSpawnFromWorld(World world) {
        Location location = world.getSpawnLocation();
        // The safety check touches world data and therefore must run on the owning region thread.
        // It is scheduled asynchronously: the caller runs during plugin enable on a thread where
        // waiting for a region would stall the server.
        scheduleSpawnRecheck(world, location, 0);
        return location;
    }

    private void scheduleSpawnRecheck(World world, Location fallback, int attempt) {
        if (attempt >= SPAWN_RECHECK_DELAYS.length) {
            Logging.warning("Could not verify the spawn of '%s' on its region thread after"
                    + " %d attempts. Keeping the stored spawn.", getName(), SPAWN_RECHECK_DELAYS.length);
            return;
        }
        long delayTicks = SPAWN_RECHECK_DELAYS[attempt];
        Schedulers.delayed(delayTicks, () -> retrySpawnAdjustment(world, fallback, attempt + 1));
    }

    private void retrySpawnAdjustment(World world, Location fallback, int nextAttempt) {
        Schedulers.onRegionAsync(
                world,
                fallback,
                () -> adjustSpawnIfNeeded(world, fallback),
                adjusted -> {
                    if (adjusted.equals(fallback)) {
                        return;
                    }
                    Logging.info("Adjusted spawn for '%s' to %s",
                            getName(), locationManipulation.locationToString(adjusted));
                    // Both the world's stored spawn and the in-memory config belong to the global tick
                    // thread; apply them there without blocking the region that computed the location.
                    Schedulers.submit(() -> {
                        world.setSpawnLocation(adjusted);
                        worldConfig.setSpawnLocation(new SpawnLocation(adjusted));
                    });
                },
                () -> {
                    Logging.fine("Spawn re-check for '%s' still unavailable", getName());
                    scheduleSpawnRecheck(world, fallback, nextAttempt);
                });
    }

    private Location adjustSpawnIfNeeded(World world, Location location) {
        // Verify that location was safe
        if (blockSafety.canSpawnAtLocationSafely(location)) {
            return location;
        }

        if (!this.getAdjustSpawn()) {
            Logging.fine("Spawn location from world.dat file was unsafe!!");
            Logging.fine("NOT adjusting spawn for '" + this.getAliasOrName() + "' because you told me not to.");
            Logging.fine("To turn on spawn adjustment for this world simply type:");
            Logging.fine("/mv modify %s set adjust-spawn true", getName());
            return location;
        }

        // The location is not safe, so we need to find a better one.
        Logging.warning("Spawn location from world.dat file was unsafe. Adjusting...");
        Logging.warning("Original Location: " + locationManipulation.strCoordsRaw(location));
        Location newSpawn = blockSafety.findSafeSpawnLocation(location);
        // I think we could also do this, as I think this is what Notch does.
        // Not sure how it will work in the nether...
        //Location newSpawn = this.spawnLocation.getWorld().getHighestBlockAt(this.spawnLocation).getLocation();
        if (newSpawn != null) {
            Logging.info("New Spawn for '%s' is located at: %s",
                    this.getName(), locationManipulation.locationToString(newSpawn));
            return newSpawn;
        }

        // If it's a standard end world, let's check in a better place:
        Logging.fine("Checking for a safe location using top block...");
        Location newerSpawn;
        newerSpawn = blockSafety.getTopBlock(new Location(world, 0, 0, 0));
        if (newerSpawn != null) {
            Logging.info("New Spawn for '%s' is located at: %s",
                    this.getName(), locationManipulation.locationToString(newerSpawn));
            return newerSpawn;
        }

        Logging.severe("Safe spawn NOT found!!!");
        return location;
    }

    private void purgeEntitiesOnLoad() {
        if (config.isAutoPurgeEntities()) {
            entityPurger.purgeEntities(this);
        }
    }

    /**
     * Gets the Unique ID of this world.
     *
     * @return Unique ID of this world.
     */
    public UUID getUID() {
        return worldUid;
    }

    /**
     * Gets the Bukkit world object that this world describes.
     *
     * @return Bukkit world object.
     */
    public Option<World> getBukkitWorld() {
        return Option.of(Bukkit.getWorld(worldUid));
    }

    /**
     * Gets the type of this world.
     *
     * @return Type of this world.
     */
    public Option<WorldType> getWorldType() {
        //noinspection deprecation
        return getBukkitWorld().map(World::getWorldType);
    }

    /**
     * Gets whether or not structures are being generated.
     *
     * @return True if structures are being generated.
     */
    public Option<Boolean> canGenerateStructures() {
        return getBukkitWorld().map(World::canGenerateStructures);
    }

    /**
     * Get a list of all players in this World.
     *
     * @return A list of all Players currently residing in this world
     */
    public Option<List<Player>> getPlayers() {
        return getBukkitWorld().map(World::getPlayers);
    }

    /**
     * Get the world border configuration for this world.
     *
     * @return World border configuration
     */
    public Option<WorldBorder> getWorldBorder() {
        return getBukkitWorld().map(World::getWorldBorder);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    void setWorldConfig(@NotNull WorldConfig worldConfig) {
        super.setWorldConfig(worldConfig);
        setupWorldConfig(getBukkitWorld().get());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String toString() {
        return "LoadedMultiverseWorld{"
                + "key='" + getKey() + "', "
                + "name='" + getName() + "', "
                + "env='" + getEnvironment() + "', "
                + "type='" + getWorldType().getOrNull() + "', "
                + "gen='" + getGenerator() + "'"
                + '}';
    }
}
