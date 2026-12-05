package org.mvplugins.multiverse.core.utils.compatibility;

import javax.annotation.Nullable;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;

import org.mvplugins.multiverse.core.utils.ReflectHelper;

/**
 * Compatibility class for Player methods.
 *
 * @since 5.9
 */
@ApiStatus.AvailableSince("5.9")
public final class PlayerCompatibility {

    private static final boolean HAS_GET_BED_SPAWN_LOCATION_METHOD;
    private static final boolean HAS_GET_RESPAWN_LOCATION_METHOD;

    static {
        HAS_GET_BED_SPAWN_LOCATION_METHOD = ReflectHelper.hasMethod(Player.class, "getBedSpawnLocation");
        HAS_GET_RESPAWN_LOCATION_METHOD = ReflectHelper.hasMethod(Player.class, "getRespawnLocation");
    }

    /**
     * Gets the respawn location of a player, if available. Uses the newer getRespawnLocation() method for 1.21.4+,
     * and falls back to getBedSpawnLocation() for earlier versions.
     *
     * @param player The player to get the respawn location for.
     * @return The respawn location, or null if not available.
     */
    @ApiStatus.AvailableSince("5.9")
    public static @Nullable Location getRespawnLocation(Player player) {
        if (HAS_GET_RESPAWN_LOCATION_METHOD) {
            return player.getRespawnLocation();
        }
        if  (HAS_GET_BED_SPAWN_LOCATION_METHOD) {
            return player.getBedSpawnLocation();
        }
        return null;
    }

    private PlayerCompatibility() {
        throw new UnsupportedOperationException("This is a utility class and cannot be instantiated");
    }
}
