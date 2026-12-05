package org.mvplugins.multiverse.core.utils.player;

import java.util.UUID;

import io.vavr.control.Option;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A reference to a player by their UUID that can be stored and used to retrieve the current player instance at runtime.
 * <br />
 * Stored {@link Player} instances become stale when the player logs out and back in, since Bukkit creates a new
 * instance for each session. This reference looks up the player on each call to {@link #getPlayer()}, allowing
 * callers to keep the reference across sessions and retrieve the current instance when needed.
 * Store this reference rather than caching the player instances returned by its methods.
 * <br />
 * The name is captured when the reference is created and is not updated if the player changes their name.
 *
 * @since 5.9
 */
@ApiStatus.AvailableSince("5.9")
public final class PlayerRef {

    /**
     * Creates a new reference from the given player, using their current UUID and name.
     *
     * @param player The player to create the reference from. May be an online {@link Player}.
     * @return A new PlayerRef instance.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public static @NotNull PlayerRef of(@NotNull OfflinePlayer player) {
        return new PlayerRef(player.getUniqueId(), player.getName());
    }

    private final UUID playerUUID;
    private final String playerName;

    private PlayerRef(@NotNull UUID playerUUID, @Nullable String playerName) {
        this.playerUUID = playerUUID;
        this.playerName = playerName;
    }

    /**
     * Gets the UUID of the player this reference points to.
     *
     * @return The UUID of the player.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public @NotNull UUID getUniqueId() {
        return playerUUID;
    }

    /**
     * Gets the name of the player as it was when this reference was created. The name is not looked up again,
     * so it may be outdated if the player has since changed their name.
     *
     * @return The name of the player, or null if it was unknown when the reference was created.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public @Nullable String getName() {
        return playerName;
    }

    /**
     * Checks whether the player this reference points to is currently online on this server.
     *
     * @return True if the player is online, false otherwise.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public boolean isOnline() {
        return getPlayer().map(Player::isOnline).getOrElse(false);
    }

    /**
     * Gets the current online player instance for this reference's UUID.
     * The player is looked up on each call so the returned instance reflects their current session.
     *
     * @return The online player wrapped in an Option, or None if the player is not online.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public Option<Player> getPlayer() {
        return Option.of(Bukkit.getPlayer(playerUUID));
    }

    /**
     * Gets the offline player for this reference's UUID, whether or not they are online.
     * <br />
     * Bukkit always returns an offline player for a UUID, even one that has never joined the server, so this is
     * not a reliable way to check whether a player exists. Use {@link OfflinePlayer#hasPlayedBefore()} for that.
     *
     * @return The offline player wrapped in an Option.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public Option<OfflinePlayer> getOfflinePlayer() {
        return Option.of(Bukkit.getOfflinePlayer(playerUUID));
    }
}
