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

/**
 * Destination instance implementation for the {@link BedDestination}.
 *
 * @deprecated Use {@link RespawnDestinationInstance} instead.
 */
@Deprecated(forRemoval = true, since = "5.9")
@ApiStatus.ScheduledForRemoval(inVersion = "6.0")
public final class BedDestinationInstance extends DestinationInstance<BedDestinationInstance, BedDestination> {
    private final @Nullable Player player;

    /**
     * Constructor.
     *
     * @param player The player whose bed to use.
     */
    BedDestinationInstance(@NotNull BedDestination destination, @Nullable Player player) {
        super(destination);
        this.player = player;
    }

    /**
     * {@inheritDoc}
     * <br/>
     * The message includes the equivalent {@link RespawnDestination} string to replace this destination with.
     */
    @Override
    public Option<Message> getDeprecationMessage() {
        return Option.of(Message.of(
                MVCorei18n.DESTINATION_BED_DEPRECATED,
                Replace.DESTINATION.with(getRespawnDestinationString())));
    }

    /**
     * Gets the equivalent {@link RespawnDestination} string for this bed destination, e.g. "r:@self".
     */
    private @NotNull String getRespawnDestinationString() {
        return "r:" + (player != null ? player.getName() : RespawnDestination.OWN_RESPAWN_STRING);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Option<Location> getLocation(@NotNull Entity teleportee) {
        if (player != null) {
            return Option.of(player.getBedSpawnLocation());
        }
        if (teleportee instanceof Player) {
            return Option.of(((Player) teleportee).getBedSpawnLocation());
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
        return Option.of(player != null ? player.getName() : BedDestination.OWN_BED_STRING);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Message getDisplayMessage() {
        return player == null
                ? Message.of(MVCorei18n.DESTINATION_BED_DISPLAY_OWN)
                : Message.of(MVCorei18n.DESTINATION_BED_DISPLAY_OTHER, Replace.PLAYER.with(player.getName()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull String serialise() {
        return player != null ? player.getName() : BedDestination.OWN_BED_STRING;
    }
}
