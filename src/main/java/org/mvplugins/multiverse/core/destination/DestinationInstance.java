package org.mvplugins.multiverse.core.destination;

import io.vavr.control.Option;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.mvplugins.multiverse.core.locale.message.Message;
import org.mvplugins.multiverse.core.world.location.UnloadedWorldLocation;

/**
 * Instance of a specific {@link Destination}. This class may be persisted through the lifetime of the server. Thus,
 * you should ensure location stored will still work after world unload and loads again. See {@link UnloadedWorldLocation}
 * for a possible implementation of such location.
 *
 * @param <I>   The type of the instance.
 * @param <T>   The type of the destination.
 */
public abstract class DestinationInstance<I extends  DestinationInstance<I, T>, T extends Destination<T, I, ?>> {

    protected final T destination;

    protected DestinationInstance(@NotNull T destination) {
        this.destination = destination;
    }

    /**
     * Gets the destination that created this instance.
     *
     * @return The destination.
     */
    public final @NotNull T getDestination() {
        return this.destination;
    }

    /**
     * Gets the {@link Destination#getIdentifier()} for this instance.
     *
     * @return The identifier.
     */
    public final @NotNull String getIdentifier() {
        return this.destination.getIdentifier();
    }

    /**
     * Returns whether this destination instance is deprecated.
     *
     * @return Whether this destination instance is deprecated.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public final boolean isDeprecated() {
        return this.destination.isDeprecated();
    }

    /**
     * Gets the deprecation message for this destination instance to include reasoning and/or instructions for the user
     * on how to update their configuration to move away from this deprecated destination instance. This method will
     * only be called if {@link #isDeprecated()} is set to true.
     *
     * @return The deprecation message.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public Option<Message> getDeprecationMessage() {
        return Option.none();
    }

    /**
     * Gets the exact location to teleport an entity to. It is recommended return a copy of the location, as
     * the returned location may be modified by other api's that calls this method.
     *
     * @param teleportee The entity to teleport.
     * @return The location to teleport to.
     */
    public abstract @NotNull Option<Location> getLocation(@NotNull Entity teleportee);

    /**
     * Gets the velocity to apply to an entity after teleporting. It is recommended return a copy of the vector, as
     * the returned vector may be modified by other api's that calls this method.
     *
     * @param teleportee The entity to teleport.
     * @return A vector representing the speed/direction the player should travel when arriving at the destination.
     */
    public abstract @NotNull Option<Vector> getVelocity(@NotNull Entity teleportee);

    /**
     * Should the Multiverse SafeTeleporter be used?
     *
     * <p>If not, MV will blindly take people to the location specified.</p>
     *
     * @return True if the SafeTeleporter will be used, false if not.
     */
    public abstract boolean checkTeleportSafety();

    /**
     * Gets the permission suffix to check for when teleporting to this destination.
     * This is used for finer per world/player permissions, such as "multiverse.teleport.self.worldname".
     *
     * <p>For example, if the destination is "w:world", the permission suffix is "world".</p>
     *
     * @return The permission suffix.
     */
    public abstract @NotNull Option<String> getFinerPermissionSuffix();

    /**
     * Gets a user-friendly display text for this destination instance. This is used when displaying the destination
     * to the player. By default, this returns the same as {@link #toString()}. Override this method to provide a more
     * user-friendly display text with colors, formatting and localization support.
     *
     * @return The display message.
     * @since 5.4
     */
    @ApiStatus.AvailableSince("5.4")
    @NotNull
    public Message getDisplayMessage() {
        return Message.of(this.toString());
    }

    /**
     * Serialises the destination instance to a savable string.
     *
     * <p>This is used when plugins save destinations to configuration,
     * and when the destination is displayed to the user.</p>
     *
     * @return The serialised destination instance.
     */
    @NotNull
    protected abstract String serialise();

    /**
     * String representation of the destination instance that can be deserialised back into the destination instance.
     *
     * @return The string representation of the destination instance.
     */
    @Override
    public String toString() {
        return this.destination.getIdentifier() + ":" + this.serialise();
    }
}
