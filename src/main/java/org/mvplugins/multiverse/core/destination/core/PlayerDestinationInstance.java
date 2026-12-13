package org.mvplugins.multiverse.core.destination.core;

import io.vavr.control.Option;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import org.mvplugins.multiverse.core.destination.DestinationInstance;
import org.mvplugins.multiverse.core.locale.message.Message;
import org.mvplugins.multiverse.core.utils.player.PlayerRef;

/**
 * Destination instance implementation for the {@link PlayerDestination}.
 */
public final class PlayerDestinationInstance extends DestinationInstance<PlayerDestinationInstance, PlayerDestination> {

    private final PlayerRef playerRef;

    /**
     * Constructor.
     *
     * @param playerRef The player reference for the player to teleport to.
     */
    PlayerDestinationInstance(@NotNull PlayerDestination destination, @NotNull PlayerRef playerRef) {
        super(destination);
        this.playerRef = playerRef;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Option<Location> getLocation(@NotNull Entity teleportee) {
        return playerRef.getPlayer()
                .filter(Player::isOnline)
                .map(Player::getLocation);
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
        return Option.of(playerRef.getName());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Message getDisplayMessage() {
        return Message.of(playerRef.getName());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull String serialise() {
        return playerRef.getName();
    }
}
