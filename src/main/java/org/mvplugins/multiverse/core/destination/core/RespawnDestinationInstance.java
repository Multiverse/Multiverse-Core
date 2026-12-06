package org.mvplugins.multiverse.core.destination.core;

import io.vavr.control.Option;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import org.mvplugins.multiverse.core.destination.DestinationInstance;
import org.mvplugins.multiverse.core.locale.MVCorei18n;
import org.mvplugins.multiverse.core.locale.message.Message;
import org.mvplugins.multiverse.core.locale.message.MessageReplacement.Replace;
import org.mvplugins.multiverse.core.utils.compatibility.PlayerCompatibility;
import org.mvplugins.multiverse.core.utils.player.PlayerRef;

/**
 * Destination instance implementation for the {@link RespawnDestination}.
 *
 * @since 5.9
 */
@ApiStatus.AvailableSince("5.9")
public final class RespawnDestinationInstance
        extends DestinationInstance<RespawnDestinationInstance, RespawnDestination> {

    private final @Nullable PlayerRef playerRef;

    /**
     * Constructor.
     *
     * @param destination The destination.
     * @param playerRef   The player reference, or null if the destination is for the executing player.
     */
    RespawnDestinationInstance(@NotNull RespawnDestination destination, @Nullable PlayerRef playerRef) {
        super(destination);
        this.playerRef = playerRef;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Option<Location> getLocation(@NotNull Entity teleportee) {
        if (playerRef != null) {
            return playerRef.getPlayer().map(PlayerCompatibility::getRespawnLocation);
        }
        if (teleportee instanceof Player teleporteePlayer) {
            return Option.of(PlayerCompatibility.getRespawnLocation(teleporteePlayer));
        }
        return Option.none();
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
        return false;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Option<String> getFinerPermissionSuffix() {
        return Option.of(serialise());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Message getDisplayMessage() {
        return playerRef == null
                ? Message.of(MVCorei18n.DESTINATION_RESPAWN_DISPLAY_OWN)
                : Message.of(MVCorei18n.DESTINATION_RESPAWN_DISPLAY_OTHER,
                        Replace.PLAYER.with(playerRef.getName()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull String serialise() {
        return playerRef != null ? playerRef.getName() : RespawnDestination.OWN_RESPAWN_STRING;
    }
}
