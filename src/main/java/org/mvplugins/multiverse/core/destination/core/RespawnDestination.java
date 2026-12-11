package org.mvplugins.multiverse.core.destination.core;

import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

import co.aikar.locales.MessageKey;
import co.aikar.locales.MessageKeyProvider;
import jakarta.inject.Inject;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jvnet.hk2.annotations.Service;

import org.mvplugins.multiverse.core.destination.Destination;
import org.mvplugins.multiverse.core.destination.DestinationSuggestionPacket;
import org.mvplugins.multiverse.core.locale.MVCorei18n;
import org.mvplugins.multiverse.core.locale.message.MessageReplacement.Replace;
import org.mvplugins.multiverse.core.utils.PlayerFinder;
import org.mvplugins.multiverse.core.utils.player.PlayerRef;
import org.mvplugins.multiverse.core.utils.result.Attempt;
import org.mvplugins.multiverse.core.utils.result.FailureReason;
import org.mvplugins.multiverse.core.world.helpers.ConcurrentPlayerWorldTracker;

/**
 * {@link Destination} implementation for a player's respawn location, such as a bed or respawn anchor.
 *
 * @since 5.9
 */
@ApiStatus.AvailableSince("5.9")
@Service
public final class RespawnDestination
        implements Destination<RespawnDestination, RespawnDestinationInstance, RespawnDestination.InstanceFailureReason> {

    static final String OWN_RESPAWN_STRING = "@self";

    private final ConcurrentPlayerWorldTracker worldTracker;

    @Inject
    RespawnDestination(@NotNull ConcurrentPlayerWorldTracker worldTracker) {
        this.worldTracker = worldTracker;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull String getIdentifier() {
        return "r";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Attempt<RespawnDestinationInstance, InstanceFailureReason> getDestinationInstance(
            @NotNull CommandSender sender,
            @NotNull String destinationParams
    ) {
        if (OWN_RESPAWN_STRING.equals(destinationParams)) {
            return Attempt.success(new RespawnDestinationInstance(this, null));
        }

        Player player = PlayerFinder.get(destinationParams);
        if (player == null) {
            return Attempt.failure(InstanceFailureReason.PLAYER_NOT_FOUND, Replace.PLAYER.with(destinationParams));
        }
        return Attempt.success(new RespawnDestinationInstance(this, PlayerRef.of(player)));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public @NotNull Collection<DestinationSuggestionPacket> suggestDestinations(
            @NotNull CommandSender sender, @Nullable String destinationParams) {
        List<DestinationSuggestionPacket> collect = worldTracker.getOnlinePlayers().stream()
                .map(player -> new DestinationSuggestionPacket(this, player, player))
                .collect(Collectors.toList());
        if (sender instanceof Player) {
            collect.add(new DestinationSuggestionPacket(this, OWN_RESPAWN_STRING, OWN_RESPAWN_STRING));
        }
        return collect;
    }

    /**
     * Failure reasons for parsing a {@link RespawnDestinationInstance}.
     *
     * @since 5.9
     */
    @ApiStatus.AvailableSince("5.9")
    public enum InstanceFailureReason implements FailureReason {
        PLAYER_NOT_FOUND(MVCorei18n.DESTINATION_RESPAWN_FAILUREREASON_PLAYERNOTFOUND),
        ;

        private final MessageKeyProvider messageKey;

        InstanceFailureReason(MessageKeyProvider message) {
            this.messageKey = message;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public MessageKey getMessageKey() {
            return messageKey.getMessageKey();
        }
    }
}
