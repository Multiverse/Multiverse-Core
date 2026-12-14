package org.mvplugins.multiverse.core.world;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.dumptruckman.minecraft.util.Logging;
import io.vavr.control.Option;
import io.vavr.control.Try;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Difficulty;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.jetbrains.annotations.NotNull;

import org.mvplugins.multiverse.core.MultiverseCore;
import org.mvplugins.multiverse.core.command.MVCommandManager;
import org.mvplugins.multiverse.core.config.CoreConfig;
import org.mvplugins.multiverse.core.config.node.MapConfigNode;
import org.mvplugins.multiverse.core.config.node.serializer.NodeSerializer;
import org.mvplugins.multiverse.core.event.world.MVWorldPropertyChangedEvent;
import org.mvplugins.multiverse.core.config.node.ConfigNode;
import org.mvplugins.multiverse.core.config.node.ListConfigNode;
import org.mvplugins.multiverse.core.config.node.NodeGroup;
import org.mvplugins.multiverse.core.economy.MVEconomist;
import org.mvplugins.multiverse.core.exceptions.MultiverseException;
import org.mvplugins.multiverse.core.locale.MVCorei18n;
import org.mvplugins.multiverse.core.locale.message.Message;
import org.mvplugins.multiverse.core.utils.MaterialConverter;
import org.mvplugins.multiverse.core.utils.Schedulers;
import org.mvplugins.multiverse.core.utils.text.ChatTextFormatter;
import org.mvplugins.multiverse.core.world.helpers.AliasNameConflictChecker;
import org.mvplugins.multiverse.core.world.helpers.EnforcementHandler;
import org.mvplugins.multiverse.core.world.key.WorldKeyOrName;
import org.mvplugins.multiverse.core.world.location.NullSpawnLocation;
import org.mvplugins.multiverse.core.world.location.SpawnLocation;
import org.mvplugins.multiverse.core.world.entity.EntitySpawnConfig;

import static org.mvplugins.multiverse.core.locale.message.MessageReplacement.replace;

/**
 * Represents nodes in a world configuration.
 */
final class WorldConfigNodes {
    private static final double CONFIG_VERSION = 1.0;

    private final NodeGroup nodes = new NodeGroup();
    private WorldManager worldManager;
    private WorldStore worldStore;
    private EnforcementHandler enforcementHandler;
    private CoreConfig config;
    private AliasNameConflictChecker aliasNameConflictChecker;
    private MVCommandManager commandManager;
    private WorldKeyOrName keyOrName;
    private MultiverseWorld world = null;

    WorldConfigNodes(@NotNull MultiverseCore multiverseCore, @NotNull WorldKeyOrName keyOrName) {
        this.worldManager = multiverseCore.getServiceLocator().getService(WorldManager.class);
        this.worldStore = multiverseCore.getServiceLocator().getService(WorldStore.class);
        this.enforcementHandler = multiverseCore.getServiceLocator().getService(EnforcementHandler.class);
        this.config = multiverseCore.getServiceLocator().getService(CoreConfig.class);
        this.aliasNameConflictChecker = multiverseCore.getServiceLocator().getService(AliasNameConflictChecker.class);
        this.commandManager  = multiverseCore.getServiceLocator().getService(MVCommandManager.class);
        this.keyOrName = keyOrName;
    }

    MultiverseWorld getWorld() {
        return world;
    }

    void setWorld(MultiverseWorld world) {
        this.world = world;
    }

    NodeGroup getNodes() {
        return nodes;
    }

    private <T> ConfigNode<T> node(ConfigNode.Builder<T, ?> nodeBuilder) {
        nodeBuilder.onChange((oldValue, newValue) -> {
            if (Objects.equals(oldValue, newValue)) return;
            if (world == null) return;
            MVWorldPropertyChangedEvent<?> mvWorldPropertyChangeEvent = new MVWorldPropertyChangedEvent<>(
                    world,
                    Option.of(nodeBuilder.name()).getOrElse(nodeBuilder.path()),
                    oldValue,
                    newValue
            );
            Bukkit.getPluginManager().callEvent(mvWorldPropertyChangeEvent);
            Logging.finer("MVWorldPropertyChangeEvent fired for world '%s' with name '%s' and value '%s'",
                    world.getName(), nodeBuilder.path(), newValue);
        });

        ConfigNode<T> node = nodeBuilder.build();
        nodes.add(node);
        return node;
    }

    // BEGIN CHECKSTYLE-SUPPRESSION: Javadoc
    // BEGIN CHECKSTYLE-SUPPRESSION: VisibilityModifier

    final ConfigNode<Boolean> adjustSpawn = node(ConfigNode.builder("adjust-spawn", Boolean.class)
            .defaultValue(false));

    final ConfigNode<String> alias = node(ConfigNode.builder("alias", String.class)
            .defaultValue("")
            .onLoadAndChange((sender, oldValue, newValue) -> {
                worldStore.changeAlias(
                        ChatTextFormatter.removeColor(oldValue),
                        ChatTextFormatter.removeColor(newValue),
                        keyOrName.usableKey()
                );
                if (world == null) return;
                world.updateColourlessAlias();
                if (config.getWarnAliasConflicts()) {
                    aliasNameConflictChecker.checkDuplicateFor(world)
                            .sendConflictMessage(commandManager.getCommandIssuer(sender));
                }
            }));

    final ConfigNode<Boolean> allowAdvancementGrant = node(ConfigNode.builder("allow-advancement-grant", Boolean.class)
            .defaultValue(true));

    final ConfigNode<Boolean> allowFlight = node(ConfigNode.builder("allow-flight", Boolean.class)
            .defaultValue(false)
            .onLoadAndChange((oldValue, newValue) -> {
                if (!(world instanceof LoadedMultiverseWorld loadedWorld)) return;
                enforcementHandler.handleAllFlightEnforcement(loadedWorld);
            }));

    final ConfigNode<Boolean> allowWeather = node(ConfigNode.builder("allow-weather", Boolean.class)
            .defaultValue(true)
            .onLoadAndChange((oldValue, newValue) -> {
                if (!(world instanceof LoadedMultiverseWorld loadedWorld)) return;
                // World settings may only be changed on the global tick thread of Folia-based servers.
                Schedulers.submit(() -> {
                    loadedWorld.getBukkitWorld().peek(world -> {
                        if (!world.isClearWeather() && !newValue) {
                            world.setThundering(false);
                            world.setStorm(false);
                        }
                    });
                });
            }));

    final ConfigNode<Boolean> anchorRespawn = node(ConfigNode.builder("anchor-respawn", Boolean.class)
            .defaultValue(true));

    final ConfigNode<Boolean> autoHeal = node(ConfigNode.builder("auto-heal", Boolean.class)
            .defaultValue(true));

    final ConfigNode<Boolean> autoLoad = node(ConfigNode.builder("auto-load", Boolean.class)
            .defaultValue(true));

    final ConfigNode<Boolean> bedRespawn = node(ConfigNode.builder("bed-respawn", Boolean.class)
            .defaultValue(true));

    final ConfigNode<String> biome = node(ConfigNode.builder("biome", String.class)
            .defaultValue("@error")
            .hidden());

    final ConfigNode<Difficulty> difficulty = node(ConfigNode.builder("difficulty", Difficulty.class)
            .defaultValue(Difficulty.NORMAL)
            .onLoadAndChange((oldValue, newValue) -> {
                if (!(world instanceof LoadedMultiverseWorld loadedWorld)) return;
                // World settings may only be changed on the global tick thread of Folia-based servers.
                Schedulers.submit(() -> loadedWorld.getBukkitWorld().peek(
                        bukkitWorld -> bukkitWorld.setDifficulty(newValue)));
            }));

    final ConfigNode<Boolean> entryFeeEnabled = node(ConfigNode.builder("entry-fee.enabled", Boolean.class)
            .defaultValue(false)
            .name("entryfee-enabled"));

    final ConfigNode<Double> entryFeeAmount = node(ConfigNode.builder("entry-fee.amount", Double.class)
            .defaultValue(0.0)
            .name("entryfee-amount"));

    final ConfigNode<Material> entryFeeCurrency = node(ConfigNode.builder("entry-fee.currency", Material.class)
            .defaultValue(MVEconomist.VAULT_ECONOMY_MATERIAL)
            .name("entryfee-currency")
            .stringParser((value, clazz) -> {
                if (value != null && value.equalsIgnoreCase(MVEconomist.VAULT_ECONOMY_CODE)) {
                    return Try.success(MVEconomist.VAULT_ECONOMY_MATERIAL);
                }
                return Try.of(() -> MaterialConverter.stringToMaterial(value))
                        .filter(Objects::nonNull)
                        .orElse(Try.failure(new MultiverseException(Message.of(
                                MVCorei18n.CONFIG_STRING_PARSER_INVALIDMATERIAL,
                                replace("{input}").with(value)))));
            })
            .serializer(new NodeSerializer<>() {
                @Override
                public Material deserialize(Object object, Class<Material> type) {
                    return Option.of(object)
                            .map(String::valueOf)
                            .filter(s -> !s.isBlank())
                            .map(materialStr -> {
                                if (materialStr.equalsIgnoreCase(MVEconomist.VAULT_ECONOMY_CODE)) {
                                    return MVEconomist.VAULT_ECONOMY_MATERIAL;
                                }
                                return MaterialConverter.stringToMaterial(materialStr);
                            })
                            .getOrElse(MVEconomist.VAULT_ECONOMY_MATERIAL);
                }

                @Override
                public Object serialize(Material object, Class<Material> type) {
                    return Option.of(object)
                            .map(material -> material == MVEconomist.VAULT_ECONOMY_MATERIAL
                                    ? MVEconomist.VAULT_ECONOMY_CODE
                                    : material.name())
                            .getOrElse(MVEconomist.VAULT_ECONOMY_CODE);
                }
            }));

    final ConfigNode<GameMode> gamemode = node(ConfigNode.builder("gamemode", GameMode.class)
            .defaultValue(GameMode.SURVIVAL)
            .onLoadAndChange((oldValue, newValue) -> {
                if (!(world instanceof LoadedMultiverseWorld loadedWorld)) return;
                enforcementHandler.handleAllGameModeEnforcement(loadedWorld);
            }));

    final ConfigNode<String> generator = node(ConfigNode.builder("generator", String.class)
            // this should be set on world creation, if @error is shown in config, something went wrong
            .defaultValue("@error")
            .hidden());

    final ConfigNode<Boolean> hidden = node(ConfigNode.builder("hidden", Boolean.class)
            .defaultValue(false));

    final ConfigNode<Boolean> hunger = node(ConfigNode.builder("hunger", Boolean.class)
            .defaultValue(true));

    final ConfigNode<Boolean> keepSpawnInMemory = node(ConfigNode
            .builder("keep-spawn-in-memory", Boolean.class)
            .defaultValue(true)
            .onLoadAndChange((sender, oldValue, newValue) -> {
                if (!(world instanceof LoadedMultiverseWorld loadedWorld)) return;
                // World settings may only be changed on the global tick thread of Folia-based servers.
                Schedulers.submit(() -> loadedWorld.getBukkitWorld().peek(bukkitWorld -> {
                    bukkitWorld.setKeepSpawnInMemory(newValue);
                    if (bukkitWorld.getKeepSpawnInMemory() != newValue) {
                        sender.sendMessage(ChatColor.RED + "Keep spawn in memory feature has been removed by " +
                                "Minecraft in 1.21.9+ and will no longer have any effect when set to true.");
                    }
                }));
            }));

    final MapConfigNode<String, String> meta = (MapConfigNode<String, String>) node(MapConfigNode
            .mapBuilder("meta", String.class, String.class)
            .hidden());

    final ConfigNode<Integer> playerLimit = node(ConfigNode.builder("player-limit", Integer.class)
            .defaultValue(-1));

    final ConfigNode<AllowedPortalType> portalForm = node(ConfigNode
            .builder("portal-form", AllowedPortalType.class)
            .defaultValue(AllowedPortalType.ALL));

    final ConfigNode<Boolean> pvp = node(ConfigNode.builder("pvp", Boolean.class)
            .defaultValue(true)
            .onLoadAndChange((oldValue, newValue) -> {
                if (!(world instanceof LoadedMultiverseWorld loadedWorld)) return;
                // World settings may only be changed on the global tick thread of Folia-based servers.
                Schedulers.submit(() -> loadedWorld.getBukkitWorld().peek(
                        bukkitWorld -> bukkitWorld.setPVP(newValue)));
            }));

    final ConfigNode<String> respawnWorld = node(ConfigNode.builder("respawn-world", String.class)
            .defaultValue("")
            .suggester(input -> {
                if (worldManager == null) return Collections.emptyList();
                return worldManager.getWorlds().stream().map(MultiverseWorld::getName).toList();
            }));

    final ConfigNode<Double> scale = node(ConfigNode.builder("scale", Double.class)
            .defaultValue(() -> {
                if (world == null) return 1.0;
                return switch (world.getEnvironment()) {
                    case NETHER -> 8.0;
                    case THE_END -> 16.0;
                    default -> 1.0;
                };
            }));

    final ConfigNode<SpawnLocation> spawnLocation = node(ConfigNode.builder("spawn-location", SpawnLocation.class)
            .defaultValue(NullSpawnLocation.get())
            .hidden()
            .onLoadAndChange((oldValue, newValue) -> {
                if (!(world instanceof LoadedMultiverseWorld loadedWorld)) return;
                if (newValue == null || newValue instanceof NullSpawnLocation) return;
                // World settings may only be changed on the global tick thread of Folia-based servers.
                Schedulers.submit(() -> loadedWorld.getBukkitWorld().peek(bukkitWorld -> {
                    newValue.setWorld(bukkitWorld);
                    bukkitWorld.setSpawnLocation(newValue);
                }));
            }));

    final ConfigNode<EntitySpawnConfig> enititySpawnConfig = node(ConfigNode.builder("spawning", EntitySpawnConfig.class)
            .defaultValue(() -> EntitySpawnConfig.fromSection(config, new MemoryConfiguration()))
            .hidden()
            .serializer(new NodeSerializer<>() {
                @Override
                public EntitySpawnConfig deserialize(Object object, Class<EntitySpawnConfig> type) {
                    ConfigurationSection spawnSection = (object instanceof ConfigurationSection section)
                            ? section
                            : new MemoryConfiguration();
                    return EntitySpawnConfig.fromSection(config, spawnSection);
                }

                @Override
                public Object serialize(EntitySpawnConfig object, Class<EntitySpawnConfig> type) {
                    return object.toSection();
                }
            })
            .onLoadAndChange((oldValue, newValue) -> {
                newValue.setWorldRef(world);
                newValue.applyConfigToWorld();
            }));

    final ConfigNode<List<String>> worldBlacklist = node(ListConfigNode.listBuilder("world-blacklist", String.class));

    final ConfigNode<World.Environment> environment = node(ConfigNode
            .builder("read-only.environment", World.Environment.class)
            .defaultValue(World.Environment.NORMAL)
            .hidden());

    final ConfigNode<String> generatorSettings = node(ConfigNode.builder("read-only.generator-settings", String.class)
            .defaultValue("")
            .hidden());

    final ConfigNode<String> legacyWorldName = node(ConfigNode.builder("read-only.legacy-world-name", String.class)
            .onLoadAndChange((oldValue, newValue) -> worldStore.changeLegacyWorldName(
                    oldValue, newValue, keyOrName.usableKey()))
            .hidden());

    final ConfigNode<Long> seed = node(ConfigNode.builder("read-only.seed", Long.class)
            .defaultValue(Long.MIN_VALUE)
            .hidden());

    final ConfigNode<Double> version = node(ConfigNode.builder("version", Double.class)
            .defaultValue(CONFIG_VERSION)
            .hidden());

    // END CHECKSTYLE-SUPPRESSION: Javadoc
    // END CHECKSTYLE-SUPPRESSION: VisibilityModifier
}
