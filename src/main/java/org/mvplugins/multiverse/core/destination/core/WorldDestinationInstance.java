package org.mvplugins.multiverse.core.destination.core;

import io.vavr.control.Option;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import org.mvplugins.multiverse.core.destination.DestinationInstance;
import org.mvplugins.multiverse.core.locale.message.Message;
import org.mvplugins.multiverse.core.world.MultiverseWorld;
import org.mvplugins.multiverse.core.world.MultiverseWorldRef;

/**
 * Destination instance implementation for the {@link WorldDestination}.
 */
public final class WorldDestinationInstance extends DestinationInstance<WorldDestinationInstance, WorldDestination> {
    private final MultiverseWorldRef worldRef;
    private final String direction;
    private final float yaw;

    /**
     * Constructor.
     *
     * @param destination   The destination.
     * @param worldRef      The reference of the world to teleport to.
     * @param direction     The direction to face.
     * @param yaw           The yaw to face.
     */
    WorldDestinationInstance(
            @NotNull WorldDestination destination,
            @NotNull MultiverseWorldRef worldRef,
            @Nullable String direction,
            float yaw
    ) {
        super(destination);
        this.worldRef = worldRef;
        this.direction = direction;
        this.yaw = yaw;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Option<Location> getLocation(@NotNull Entity teleportee) {
        return worldRef.getLoaded()
                .map(MultiverseWorld::getSpawnLocation)
                .filter(Location::isWorldLoaded)
                .peek(location -> {
                    if (this.yaw >= 0) {
                        location.setYaw(yaw);
                    }
                });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Option<Vector> getVelocity(@NotNull Entity teleportee) {
        return Option.none();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean checkTeleportSafety() {
        return true;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Option<String> getFinerPermissionSuffix() {
        return Option.of(worldRef.getName());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Message getDisplayMessage() {
        return Message.of(worldRef.getName());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull String serialise() {
        if (this.direction != null) {
            return this.worldRef.getName() + ":" + this.direction;
        }
        return this.worldRef.getName();
    }
}
