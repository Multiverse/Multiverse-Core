package org.mvplugins.multiverse.core.teleportation;

import co.aikar.commands.BukkitCommandIssuer;
import com.dumptruckman.minecraft.util.Logging;
import io.vavr.control.Either;
import io.vavr.control.Try;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.PluginManager;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.mvplugins.multiverse.core.MultiverseCore;
import org.mvplugins.multiverse.core.destination.DestinationInstance;
import org.mvplugins.multiverse.core.event.MVTeleportDestinationEvent;
import org.mvplugins.multiverse.core.utils.Schedulers;
import org.mvplugins.multiverse.core.utils.result.AsyncAttempt;
import org.mvplugins.multiverse.core.utils.result.AsyncAttemptsAggregate;
import org.mvplugins.multiverse.core.utils.result.Attempt;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Teleports one or more entity safely to a location.
 */
public final class AsyncSafetyTeleporterAction {

    @NotNull
    private final MultiverseCore multiverseCore;
    private final BlockSafety blockSafety;
    private final TeleportQueue teleportQueue;
    private final PluginManager pluginManager;

    private final @NotNull Either<Location, DestinationInstance<?, ?>> locationOrDestination;
    private boolean checkSafety;
    private PassengerMode passengerMode = PassengerModes.DEFAULT;
    private @Nullable CommandSender teleporter = null;

    AsyncSafetyTeleporterAction(
            @NotNull MultiverseCore multiverseCore,
            @NotNull BlockSafety blockSafety,
            @NotNull TeleportQueue teleportQueue,
            @NotNull PluginManager pluginManager,
            @NotNull Either<Location, DestinationInstance<?, ?>> locationOrDestination) {
        this.multiverseCore = multiverseCore;
        this.blockSafety = blockSafety;
        this.teleportQueue = teleportQueue;
        this.pluginManager = pluginManager;
        this.locationOrDestination = locationOrDestination;
        this.checkSafety = locationOrDestination.fold(
                location -> true,
                destination -> destination != null && destination.checkTeleportSafety()
        );
    }

    /**
     * Sets whether to check for safe location before teleport.
     *
     * @param checkSafety Whether to check for safe location
     * @return The same {@link AsyncSafetyTeleporterAction} to be chained
     */
    public AsyncSafetyTeleporterAction checkSafety(boolean checkSafety) {
        this.checkSafety = checkSafety;
        return this;
    }

    /**
     * Sets the passenger mode
     *
     * @param passengerMode The passenger mode
     * @return The same {@link AsyncSafetyTeleporterAction} to be chained
     * 
     * @since 5.1
     */
    @ApiStatus.AvailableSince("5.1")
    public AsyncSafetyTeleporterAction passengerMode(@NotNull PassengerMode passengerMode) {
        this.passengerMode = passengerMode;
        return this;
    }

    /**
     * Sets the teleporter.
     *
     * @param issuer The issuer
     * @return The same {@link AsyncSafetyTeleporterAction} to be chained
     */
    public AsyncSafetyTeleporterAction by(@NotNull BukkitCommandIssuer issuer) {
        return by(issuer.getIssuer());
    }

    /**
     * Sets the teleporter.
     *
     * @param teleporter The teleporter
     * @return The same {@link AsyncSafetyTeleporterAction} to be chained
     */
    public AsyncSafetyTeleporterAction by(@NotNull CommandSender teleporter) {
        this.teleporter = teleporter;
        return this;
    }

    /**
     * Teleport multiple entities
     *
     * @param teleportees The entities to teleport
     * @param <T>   The entity type
     * @return A list of async futures that represent the teleportation result of each entity
     */
    public <T extends Entity> AsyncAttemptsAggregate<Void, TeleportFailureReason> teleport(@NotNull List<T> teleportees) {
        return AsyncAttemptsAggregate.allOfAggregate(teleportees.stream().map(this::teleportSingle).toList());
    }

    /**
     * Teleports one parent entity. Multiple entities may be teleported depending on {@link #passengerMode(PassengerMode)}.
     *
     * @param teleportee The entity to teleport
     * @return A list of async future that represents the teleportation result
     *
     * @since 5.1
     */
    @ApiStatus.AvailableSince("5.1")
    public AsyncAttemptsAggregate<Void, TeleportFailureReason> teleportSingle(@NotNull Entity teleportee) {
        var localTeleporter = this.teleporter == null ? teleportee : this.teleporter;

        Attempt<Location, TeleportFailureReason> located = getLocation(teleportee);
        if (!located.isSuccess()) {
            return AsyncAttemptsAggregate.allOf(
                    AsyncAttempt.failure(located.getFailureReason()));
        }

        Location requested = located.get();
        CompletableFuture<List<AsyncAttempt<Void, TeleportFailureReason>>> attemptsFuture =
                new CompletableFuture<>();

        if (!this.checkSafety) {
            continueTeleport(teleportee, localTeleporter, requested, attemptsFuture);
            return AsyncAttemptsAggregate.fromAttemptsFuture(attemptsFuture);
        }

        // The safety check reads blocks of the destination world, so it must run on that world's
        // region thread. Waiting for it from a region thread would stall a single-worker scheduler,
        // so the rest of the teleport continues from the callback instead of blocking the caller.
        // If the destination region cannot run the check the requested location is kept.
        Schedulers.onRegionAsync(
                requested.getWorld(),
                requested,
                () -> {
                    Location safeLocation = blockSafety.findSafeSpawnLocation(requested);
                    return safeLocation == null ? requested : safeLocation;
                },
                safeLocation -> continueTeleport(teleportee, localTeleporter, safeLocation, attemptsFuture),
                () -> continueTeleport(teleportee, localTeleporter, requested, attemptsFuture));

        return AsyncAttemptsAggregate.fromAttemptsFuture(attemptsFuture);
    }

    /**
     * Continues a teleport once the target location is known.
     *
     * <p>The remaining steps touch the teleportee's state, so they run on the entity's own region
     * thread through the entity scheduler.</p>
     *
     * @param teleportee    The entity being teleported.
     * @param localTeleporter The sender to use for teleport queue bookkeeping.
     * @param location      The resolved target location.
     * @param attemptsFuture Completed with the resulting attempts, or with a failure if the entity
     *                       can no longer be scheduled.
     */
    private void continueTeleport(
            @NotNull Entity teleportee,
            @NotNull CommandSender localTeleporter,
            @NotNull Location location,
            @NotNull CompletableFuture<List<AsyncAttempt<Void, TeleportFailureReason>>> attemptsFuture
    ) {
        boolean handedOff = Schedulers.onEntity(teleportee, () -> {
            try {
                attemptsFuture.complete(doTeleport(teleportee, localTeleporter, location).getAttempts());
            } catch (Throwable throwable) {
                Logging.warning("Failed to teleport %s to %s: %s",
                        teleportee.getName(), location, throwable.getMessage());
                attemptsFuture.complete(List.of(
                        AsyncAttempt.failure(TeleportFailureReason.TELEPORT_FAILED_EXCEPTION)));
            }
        });
        if (!handedOff) {
            attemptsFuture.complete(List.of(
                    AsyncAttempt.failure(TeleportFailureReason.TELEPORT_FAILED)));
        }
    }

    /**
     * Runs the teleport pipeline after the target location has been resolved.
     *
     * @param teleportee      The entity being teleported.
     * @param localTeleporter The sender to use for teleport queue bookkeeping.
     * @param location        The resolved target location.
     * @return The aggregate representing the teleport outcome.
     */
    private AsyncAttemptsAggregate<Void, TeleportFailureReason> doTeleport(
            @NotNull Entity teleportee,
            @NotNull CommandSender localTeleporter,
            @NotNull Location location
    ) {
        return Attempt.<Location, TeleportFailureReason>success(location)
                .onSuccess(() -> {
                    if (teleportee instanceof Player player) {
                        this.teleportQueue.addToQueue(localTeleporter, player);
                    }
                })
                .transform(
                        loc -> doAsyncTeleport(teleportee, loc),
                        failure -> AsyncAttemptsAggregate.allOf(AsyncAttempt.failure(failure)))
                .thenRun(() -> {
                    if (teleportee instanceof Player player) {
                        this.teleportQueue.popFromQueue(player.getName());
                    }
                });
    }

    /**
     * Teleports one entity
     *
     * @param teleportee The entity to teleport
     * @return An async future that represents the teleportation result
     *
     * @deprecated Use {@link #teleportSingle(Entity)} instead, as teleport of single entity may result in multiple
     *             teleports due to vehicle and passengers based on {@link #passengerMode(PassengerMode)}.
     */
    @Deprecated(forRemoval = true, since = "5.1")
    @ApiStatus.ScheduledForRemoval(inVersion = "6.0")
    public AsyncAttempt<Void, TeleportFailureReason> teleport(@NotNull Entity teleportee) {
        return teleportSingle(teleportee).getAttempts().get(0);
    }

    private Attempt<Location, TeleportFailureReason> getLocation(@NotNull Entity teleportee) {
        return this.locationOrDestination.fold(
                this::parseLocation,
                destination -> parseDestination(teleportee, destination)
        );
    }

    private Attempt<Location, TeleportFailureReason> parseLocation(@Nullable Location location) {
        if (location == null) {
            return Attempt.failure(TeleportFailureReason.NULL_LOCATION);
        }
        //todo: if its a UnloadedWorldLocation, check worldManager if it an unloadedWorld
        return Try.of(() -> location.getWorld().getName())
                .map(ignore -> Attempt.<Location, TeleportFailureReason>success(location))
                .getOrElse(Attempt.failure(TeleportFailureReason.NULL_WORLD));
    }

    private Attempt<Location, TeleportFailureReason> parseDestination(
            @NotNull Entity teleportee, @Nullable DestinationInstance<?, ?> destination) {
        if (destination == null) {
            return Attempt.failure(TeleportFailureReason.NULL_DESTINATION);
        }
        MVTeleportDestinationEvent event = new MVTeleportDestinationEvent(destination, teleportee, teleporter);
        this.pluginManager.callEvent(event);
        if (event.isCancelled()) {
            return Attempt.failure(TeleportFailureReason.EVENT_CANCELLED);
        }
        return parseLocation(destination.getLocation(teleportee).getOrNull());
    }

    private AsyncAttemptsAggregate<Void, TeleportFailureReason> doAsyncTeleport(
            @NotNull Entity teleportee,
            @NotNull Location location
    ) {
        if (passengerMode.isDismountVehicle() && teleportee.isInsideVehicle()) {
            Entity vehicle = teleportee.getVehicle();
            if (vehicle != null) {
                return doVehicleTeleport(teleportee, location, vehicle);
            }
        }

        List<Entity> passengers = teleportee.getPassengers();
        if (passengerMode.isDismountPassengers() && !passengers.isEmpty()) {
            passengers.forEach(teleportee::removePassenger);
            if (passengerMode.isPassengersFollow()) {
                return doPassengersTeleport(teleportee, location, passengers);
            }
        }

        return AsyncAttemptsAggregate.allOf(doSingleTeleport(teleportee, location));
    }

    private AsyncAttemptsAggregate<Void, TeleportFailureReason> doVehicleTeleport(
            @NotNull Entity teleportee,
            @NotNull Location location,
            @NotNull Entity vehicle
    ) {
        if (passengerMode.isVehicleFollow()) {
            return doPassengersTeleport(vehicle, location, vehicle.getPassengers());
        }
        teleportee.leaveVehicle();
        return doAsyncTeleport(teleportee, location);
    }

    private AsyncAttemptsAggregate<Void, TeleportFailureReason> doPassengersTeleport(
            @NotNull Entity teleportee,
            @NotNull Location location,
            @NotNull List<Entity> passengers
    ) {
        List<Entity> toTeleport = new ArrayList<>(passengers);
        toTeleport.addFirst(teleportee);

        return AsyncAttemptsAggregate.allOfAggregate(toTeleport.stream()
                        .map(passenger -> doAsyncTeleport(passenger, location))
                        .toList())
                .onSuccess(() -> {
                    // Remounting touches the entity's passenger list, so it has to happen on the
                    // region thread that owns the teleportee - never from an arbitrary callback
                    // thread. The task keeps the original passenger order.
                    Schedulers.onEntity(teleportee, () -> {
                        passengers.forEach(teleportee::addPassenger);
                        Logging.finer("Mounted %d passengers to %s", passengers.size(), teleportee.getName());
                    });
                });
    }

    private AsyncAttempt<Void, TeleportFailureReason> doSingleTeleport(
            @NotNull Entity teleportee,
            @NotNull Location location
    ) {
        return AsyncAttempt.of(
                teleportee.teleportAsync(location, PlayerTeleportEvent.TeleportCause.PLUGIN),
                exception -> {
                    Logging.warning("Failed to teleport %s to %s: %s",
                            teleportee.getName(), location, exception.getMessage());
                    return Attempt.failure(TeleportFailureReason.TELEPORT_FAILED_EXCEPTION);
                }).mapAttempt(success -> {
            if (success) {
                applyPostTeleportVelocity(teleportee);
                Logging.finer("Teleported async %s to %s", teleportee.getName(), location);
                return Attempt.success(null);
            }
            Logging.warning("Failed to async teleport %s to %s. This is usually caused by another " +
                    "plugin canceling the teleport event and not a bug with Multiverse.", teleportee.getName(), location);
            return Attempt.failure(TeleportFailureReason.TELEPORT_FAILED);
        });
    }

    private void applyPostTeleportVelocity(@NotNull Entity teleportee) {
        locationOrDestination.peek(destination ->
                destination.getVelocity(teleportee).peek(velocity ->
                        // Setting velocity touches entity state, so it runs on the entity's own region
                        // thread. The entity scheduler already defers by one tick, which preserves the
                        // original post-teleport delay.
                        Schedulers.onEntity(teleportee, () -> teleportee.setVelocity(velocity))));
    }
}
