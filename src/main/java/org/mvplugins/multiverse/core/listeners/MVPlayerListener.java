/******************************************************************************
 * Multiverse 2 Copyright (c) the Multiverse Team 2011.                       *
 * Multiverse 2 is licensed under the BSD License.                            *
 * For more information please check the README.md file included              *
 * with this project.                                                         *
 ******************************************************************************/

package org.mvplugins.multiverse.core.listeners;

import java.util.Objects;

import com.dumptruckman.minecraft.util.Logging;
import io.vavr.control.Option;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;
import org.jvnet.hk2.annotations.Service;

import org.mvplugins.multiverse.core.MultiverseCore;
import org.mvplugins.multiverse.core.command.MVCommandManager;
import org.mvplugins.multiverse.core.config.CoreConfig;
import org.mvplugins.multiverse.core.destination.DestinationInstance;
import org.mvplugins.multiverse.core.destination.DestinationsProvider;
import org.mvplugins.multiverse.core.dynamiclistener.annotations.DefaultEventPriority;
import org.mvplugins.multiverse.core.dynamiclistener.annotations.EventMethod;
import org.mvplugins.multiverse.core.dynamiclistener.annotations.EventPriorityKey;
import org.mvplugins.multiverse.core.dynamiclistener.annotations.IgnoreIfCancelled;
import org.mvplugins.multiverse.core.economy.MVEconomist;
import org.mvplugins.multiverse.core.event.MVRespawnEvent;
import org.mvplugins.multiverse.core.locale.PluginLocales;
import org.mvplugins.multiverse.core.permissions.CorePermissionsChecker;
import org.mvplugins.multiverse.core.teleportation.AsyncSafetyTeleporter;
import org.mvplugins.multiverse.core.teleportation.BlockSafety;
import org.mvplugins.multiverse.core.teleportation.SpawnRadiusLocator;
import org.mvplugins.multiverse.core.teleportation.TeleportQueue;
import org.mvplugins.multiverse.core.utils.Schedulers;
import org.mvplugins.multiverse.core.utils.result.ResultChain;
import org.mvplugins.multiverse.core.world.LoadedMultiverseWorld;
import org.mvplugins.multiverse.core.world.MultiverseWorld;
import org.mvplugins.multiverse.core.world.WorldManager;
import org.mvplugins.multiverse.core.world.entrycheck.EntryFeeResult;
import org.mvplugins.multiverse.core.world.entrycheck.WorldEntryCheckerProvider;
import org.mvplugins.multiverse.core.world.helpers.DimensionFinder;
import org.mvplugins.multiverse.core.world.helpers.EnforcementHandler;

/**
 * Multiverse's Listener for players.
 */
@Service
final class MVPlayerListener implements CoreListener {
    private final Plugin plugin;
    private final CoreConfig config;
    private final Provider<WorldManager> worldManagerProvider;
    private final BlockSafety blockSafety;
    private final Server server;
    private final TeleportQueue teleportQueue;
    private final MVEconomist economist;
    private final WorldEntryCheckerProvider worldEntryCheckerProvider;
    private final Provider<MVCommandManager> commandManagerProvider;
    private final DestinationsProvider destinationsProvider;
    private final EnforcementHandler enforcementHandler;
    private final DimensionFinder dimensionFinder;
    private final CorePermissionsChecker corePermissionsChecker;
    private final AsyncSafetyTeleporter asyncSafetyTeleporter;
    private final SpawnRadiusLocator spawnRadiusLocator;

    @Inject
    MVPlayerListener(
            MultiverseCore plugin,
            CoreConfig config,
            Provider<WorldManager> worldManagerProvider,
            BlockSafety blockSafety,
            Server server,
            TeleportQueue teleportQueue,
            MVEconomist economist,
            WorldEntryCheckerProvider worldEntryCheckerProvider,
            Provider<MVCommandManager> commandManagerProvider,
            DestinationsProvider destinationsProvider,
            EnforcementHandler enforcementHandler,
            DimensionFinder dimensionFinder,
            CorePermissionsChecker corePermissionsChecker,
            AsyncSafetyTeleporter asyncSafetyTeleporter,
            SpawnRadiusLocator spawnRadiusLocator) {
        this.plugin = plugin;
        this.config = config;
        this.worldManagerProvider = worldManagerProvider;
        this.blockSafety = blockSafety;
        this.server = server;
        this.teleportQueue = teleportQueue;
        this.economist = economist;
        this.worldEntryCheckerProvider = worldEntryCheckerProvider;
        this.commandManagerProvider = commandManagerProvider;
        this.destinationsProvider = destinationsProvider;
        this.enforcementHandler = enforcementHandler;
        this.dimensionFinder = dimensionFinder;
        this.corePermissionsChecker = corePermissionsChecker;
        this.asyncSafetyTeleporter = asyncSafetyTeleporter;
        this.spawnRadiusLocator = spawnRadiusLocator;
    }

    private WorldManager getWorldManager() {
        return worldManagerProvider.get();
    }

    private MVCommandManager getCommandManager() {
        return commandManagerProvider.get();
    }

    private PluginLocales getLocales() {
        return getCommandManager().getLocales();
    }

    /**
     * This method is called when a player respawns.
     *
     * @param event The Event that was fired.
     */
    @EventMethod
    @EventPriorityKey("mvcore-player-respawn")
    @DefaultEventPriority(EventPriority.LOW)
    void playerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        LoadedMultiverseWorld mvWorld = getWorldManager().getLoadedWorld(player.getWorld()).getOrNull();
        if (mvWorld == null) {
            Logging.finer("Player '%s' died in a world that is not managed by Multiverse.", player.getName());
            return;
        }

        if (mvWorld.getBedRespawn() && event.isBedSpawn()) {
            Logging.fine("Spawning %s at their bed.", player.getName());
            return;
        }
        if (mvWorld.getAnchorRespawn() && event.isAnchorSpawn()) {
            Logging.fine("Spawning %s at their anchor.", player.getName());
            return;
        }

        getRespawnWorld(mvWorld)
                .onEmpty(() -> Logging.fine("No respawn-world determined for world '%s'.", mvWorld.getName()))
                .flatMap(respawnWorld -> {
                    Logging.finer("Using respawn-world '%s' for world '%s'.", respawnWorld.getName(), mvWorld.getName());
                    return getMostAccurateRespawnLocation(respawnWorld, event.getRespawnLocation())
                            .onEmpty(() -> Logging.finer("No accurate respawn-location determined for world '%s'.",
                                    mvWorld.getName()));
                })
                .peek(newRespawnLocation -> {
                    MVRespawnEvent respawnEvent = new MVRespawnEvent(newRespawnLocation, event.getPlayer());
                    this.server.getPluginManager().callEvent(respawnEvent);
                    if (respawnEvent.isCancelled()) {
                        Logging.fine("Player '%s' cancelled their respawn event.", player.getName());
                        return;
                    }
                    Logging.fine("Overriding respawn location for player '%s' to '%s'.", player.getName(), respawnEvent.getRespawnLocation());
                    event.setRespawnLocation(respawnEvent.getRespawnLocation());
                });
    }

    private Option<LoadedMultiverseWorld> getRespawnWorld(LoadedMultiverseWorld mvWorld) {
        if (!mvWorld.getRespawnWorldName().isEmpty()) {
            Logging.finer("Using configured respawn-world for world '%s'.", mvWorld.getName());
            return getWorldManager().getLoadedWorld(mvWorld.getRespawnWorldName())
                    .onEmpty(() -> {
                        Logging.warning("World '%s' has respawn-world property of '%s' that does not exist!",
                                mvWorld.getName(), mvWorld.getRespawnWorldName());
                    });
        } else if (!dimensionFinder.isOverworld(mvWorld) && config.getDefaultRespawnInOverworld()) {
            Logging.finer("Defaulting to overworld for world '%s'.", mvWorld.getName());
            return dimensionFinder.getOverworldWorld(mvWorld).flatMap(getWorldManager()::getLoadedWorld)
                    .onEmpty(() -> {
                        Logging.warning("World '%s' has no overworld to teleport to!",
                                mvWorld.getName());
                    });
        } else if (config.getDefaultRespawnWithinSameWorld()) {
            Logging.finer("Defaulting to same world for world '%s'.", mvWorld.getName());
            return Option.of(mvWorld);
        }
        return Option.none();
    }

    private Option<Location> getMostAccurateRespawnLocation(LoadedMultiverseWorld mvWorld, Location defaultRespawnLocation) {
        if (!config.getEnforceRespawnAtWorldSpawn() && Objects.equals(defaultRespawnLocation.getWorld(), mvWorld.getBukkitWorld().getOrNull())) {
            Logging.fine("Respawn location is within same world as respawn-world, not overriding.");
            return Option.none();
        }
        if (config.getApplyRespawnRadius()) {
            return Option.of(spawnRadiusLocator.getLocationWithinSpawnRadius(mvWorld));
        }
        return Option.of(mvWorld.getSpawnLocation());
    }

    @EventMethod
    // TODO: Consider if this key is needed anymore, need to remove from config.yml as well
    @EventPriorityKey("mvcore-player-spawn-location")
    void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.hasPlayedBefore()) {
            handleJoinLocation(player);
        } else {
            handleFirstSpawn(player);
        }
        handleGameModeAndFlight(player, player.getWorld());
    }

    private void handleFirstSpawn(Player player) {
        if (!config.getFirstSpawnOverride()) {
            Logging.finer("FirstSpawnOverride is disabled");
            // User has disabled the feature in config
            return;
        }
        Logging.fine("Moving NEW player to(firstspawnoverride): %s", config.getFirstSpawnLocation());
        destinationsProvider.parseDestination(config.getFirstSpawnLocation())
                .peek(destination -> teleportToDestinationOnJoin(player, destination))
                .onFailure(failure -> {
                    Logging.warning("Invalid destination in FirstSpawnLocation in config: %s");
                    Logging.warning(failure.getFailureMessage().formatted(getLocales()));
                });
    }

    private void handleJoinLocation(Player player) {
        if (!config.getEnableJoinDestination()) {
            Logging.finer("JoinDestination is disabled");
            // User has disabled the feature in config
            return;
        }
        if (config.getJoinDestination().isBlank()) {
            Logging.warning("Joindestination is enabled but no destination has been specified in config!");
            return;
        }
        if (corePermissionsChecker.hasJoinLocationBypassPermission(player)) {
            Logging.finer("Player %s has bypass permission for JoinDestination", player.getName());
            return;
        }
        Logging.finer("JoinDestination is " + config.getJoinDestination());
        destinationsProvider.parseDestination(config.getJoinDestination())
                .peek(destination -> teleportToDestinationOnJoin(player, destination))
                .onFailure(failure -> {
                    Logging.warning("Invalid destination in JoinDestination in config: %s");
                    Logging.warning(failure.getFailureMessage().formatted(getLocales()));
                });
    }

    private void teleportToDestinationOnJoin(Player player, DestinationInstance<?, ?> destination) {
        asyncSafetyTeleporter.to(destination).passengerMode(config.getPassengerMode()).teleportSingle(player)
                .onSuccess(result -> Logging.fine("Player %s has been teleported on join",
                        player.getName()))
                .onFailure(failure -> Logging.warning("Failed to teleport player %s on join: %s",
                        player.getName(), failure.get(0)));
    }

    /**
     * This method is called when a player changes worlds.
     * @param event The Event that was fired.
     */
    @EventMethod
    @EventPriorityKey("mvcore-player-changed-world")
    @DefaultEventPriority(EventPriority.NORMAL)
    void playerChangedWorld(PlayerChangedWorldEvent event) {
        this.handleGameModeAndFlight(event.getPlayer(), event.getPlayer().getWorld());
    }

    /**
     * This method is called when a player teleports anywhere.
     * @param event The Event that was fired.
     */
    @EventMethod
    @EventPriorityKey("mvcore-player-teleport")
    @DefaultEventPriority(EventPriority.HIGHEST)
    void playerTeleport(PlayerTeleportEvent event) {
        Player teleportee = event.getPlayer();

        if (event.isCancelled()) {
            Logging.finer("Teleport event for player '" + teleportee.getName() + "' was already cancelled.");
            return;
        }

        Logging.finer("Got teleport event for player '"
                + teleportee.getName() + "' with cause '" + event.getCause() + "'");

        Location fromLocation = event.getFrom();
        if (fromLocation == null || fromLocation.getWorld() == null) { // should never be null, but just in case
            Logging.finer("Teleport event for player '" + teleportee.getName() + "' has null from-location or world.");
            return;
        }

        Location toLocation = event.getTo();
        if (toLocation == null || toLocation.getWorld() == null) { // may be null on spigot
            Logging.finer("Teleport event for player '" + teleportee.getName() + "' has null to-location or world.");
            return;
        }

        Option<String> teleporterName = teleportQueue.popFromQueue(teleportee.getName());
        CommandSender teleporter = teleporterName.map(name -> {
            if (name.equalsIgnoreCase("CONSOLE")) {
                Logging.finer("We know the teleporter is the console! Magical!");
                return this.server.getConsoleSender();
            }
            return this.server.getPlayerExact(teleporterName.get());
        }).getOrNull();

        if (teleporter == null) {
            if (!config.getTeleportIntercept()) {
                Logging.finer("Teleport for %s was not initiated by multiverse and " +
                        "teleport intercept is disabled. Ignoring...", teleportee.getName());
                return;
            }
            Logging.finer("Unknown teleporter for teleport for %s. Using player as teleporter.", teleportee.getName());
            teleporter = teleportee;
        }

        Logging.finer("Teleporter %s is teleporting %s from %s to %s", teleporter.getName(), teleportee.getName(),
                fromLocation, toLocation);

        MultiverseWorld fromWorld = getWorldManager().getLoadedWorld(fromLocation.getWorld()).getOrNull();
        LoadedMultiverseWorld toWorld = getWorldManager().getLoadedWorld(toLocation.getWorld()).getOrNull();
        if (toWorld == null) {
            Logging.fine("Player '" + teleportee.getName() + "' is teleporting to world '"
                    + toLocation.getWorld().getName() + "' which is not managed by Multiverse-Core.  No further "
                    + "actions will be taken by Multiverse-Core.");
            return;
        }
        if (fromLocation.getWorld().equals(toLocation.getWorld())) {
            // The player is Teleporting to the same world.
            Logging.finer("Player '" + teleportee.getName() + "' is teleporting to the same world.");
            this.stateSuccess(teleportee.getName(), toWorld.getName());
            return;
        }

        CommandSender finalTeleporter = teleporter;
        ResultChain entryResult = worldEntryCheckerProvider.forSender(finalTeleporter).canEnterWorld(fromWorld, toWorld)
                .onSuccessReason(EntryFeeResult.Success.class, reason -> {
                    if (reason == EntryFeeResult.Success.ENOUGH_MONEY) {
                        economist.payEntryFee((Player) finalTeleporter, toWorld);
                    }
                })
                .onFailure(results -> {
                    event.setCancelled(true);
                    getCommandManager().getCommandIssuer(finalTeleporter).sendError(results.getLastResultMessage());
                });

        Logging.fine("Teleport result: %s", entryResult);
    }

    private void stateSuccess(String playerName, String worldName) {
        Logging.fine("MV-Core is allowing Player '" + playerName
                + "' to go to '" + worldName + "'.");
    }

    /**
     * This method is called to adjust the portal location to the actual portal location (and not
     * right outside of it.
     * @param event The Event that was fired.
     */
    @EventMethod
    @DefaultEventPriority(EventPriority.LOWEST)
    @IgnoreIfCancelled
    void playerPortalCheck(PlayerPortalEvent event) {
        Location fromLocation = event.getFrom();
        if (fromLocation == null || fromLocation.getWorld() == null) {
            Logging.warning("PlayerPortalEvent's from world is null!");
            return;
        }
        // Block reads must happen on the region thread that owns the chunk. Portal events can be
        // fired from a thread where hopping to a region is not possible; in that case keep the
        // vanilla location instead of failing the event.
        Material blockType = Schedulers.tryOnRegion(
                fromLocation.getWorld(),
                fromLocation,
                () -> fromLocation.getWorld().getBlockAt(fromLocation).getType(),
                () -> Material.AIR);
        if (blockType == Material.NETHER_PORTAL) {
            return;
        }

        // Player was actually outside of the portal, adjust the from location
        Location newLocation = Schedulers.tryOnRegion(
                fromLocation.getWorld(),
                fromLocation,
                () -> blockSafety.findPortalBlockNextTo(fromLocation),
                () -> null);
        if (newLocation != null) {
            event.setFrom(newLocation);
        }
    }

    /**
     * This method is called when a player actually portals via a vanilla style portal.
     * @param event The Event that was fired.
     */
    @EventMethod
    @EventPriorityKey("mvcore-player-portal")
    @DefaultEventPriority(EventPriority.HIGH)
    @IgnoreIfCancelled
    void playerPortal(PlayerPortalEvent event) {
        Location fromLocation = event.getFrom();
        if (fromLocation == null || fromLocation.getWorld() == null) { // should never be null, but just in case
            Logging.finer("PlayerPortalEvent's from world is null!");
            return;
        }

        Location toLocation = event.getTo();
        if (toLocation == null || toLocation.getWorld() == null) { // may be null on spigot
            Logging.finer("PlayerPortalEvent's to world is null!");
            return;
        }
        if (config.isUsingCustomPortalSearch()) {
            event.setSearchRadius(config.getCustomPortalSearchRadius());
        }
        if (Objects.equals(fromLocation.getWorld(), toLocation.getWorld())) {
            // The player is Portaling to the same world.
            Logging.finer("Player '" + event.getPlayer().getName() + "' is portaling to the same world.");
            return;
        }

        MultiverseWorld fromWorld = getWorldManager().getLoadedWorld(fromLocation.getWorld()).getOrNull();
        LoadedMultiverseWorld toWorld = getWorldManager().getLoadedWorld(toLocation.getWorld()).getOrNull();
        if (toWorld == null) {
            Logging.fine("Player '" + event.getPlayer().getName() + "' is portaling to world '"
                    + toLocation.getWorld().getName() + "' which is not managed by Multiverse-Core.  No further "
                    + "actions will be taken by Multiverse-Core.");
            return;
        }
        ResultChain entryResult = worldEntryCheckerProvider.forSender(event.getPlayer()).canEnterWorld(fromWorld, toWorld)
                .onFailure(results -> {
                    event.setCancelled(true);
                    getCommandManager().getCommandIssuer(event.getPlayer()).sendError(results.getLastResultMessage());
                });

        Logging.fine("Teleport result: %s", entryResult);
    }

    /**
     * Handles the gamemode for the specified {@link Player}. Delays the enforcement if configured to do so
     * to ensure multiverse has final say over other plugins changing gamemodes.
     *
     * @param player The {@link Player}.
     * @param world  The {@link World} the player is supposed to be in.
     */
    private void handleGameModeAndFlight(final Player player, World world) {
        if (config.getGamemodeAndFlightEnforceDelay() <= 0) {
            doGameModeAndFlightEnforcement(player, world);
            return;
        }
        Schedulers.delayed(config.getGamemodeAndFlightEnforceDelay(),
                () -> doGameModeAndFlightEnforcement(player, world));
    }

    private void doGameModeAndFlightEnforcement(Player player, World world) {
        if (!player.isOnline() || !player.getWorld().equals(world)) {
            Logging.finer("Player %s is no longer online or not in the expected world '%s'", player.getName(), world.getName());
            return;
        }
        Logging.finer("Handling gamemode and flight for player %s in world '%s'", player.getName(), world.getName());
        enforcementHandler.handleFlightEnforcement(player);
        enforcementHandler.handleGameModeEnforcement(player);
    }
}
