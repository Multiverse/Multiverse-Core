/******************************************************************************
 * Multiverse 2 Copyright (c) the Multiverse Team 2020.                       *
 * Multiverse 2 is licensed under the BSD License.                            *
 * For more information please check the README.md file included              *
 * with this project.                                                         *
 ******************************************************************************/

package org.mvplugins.multiverse.core.command.queue;

import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

import com.dumptruckman.minecraft.util.Logging;
import org.mvplugins.multiverse.core.utils.CancellableTask;
import io.vavr.control.Option;
import jakarta.inject.Inject;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.CommandBlock;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;
import org.jvnet.hk2.annotations.Service;

import org.mvplugins.multiverse.core.MultiverseCore;
import org.mvplugins.multiverse.core.command.MVCommandIssuer;
import org.mvplugins.multiverse.core.config.CoreConfig;
import org.mvplugins.multiverse.core.locale.MVCorei18n;
import org.mvplugins.multiverse.core.utils.Schedulers;
import org.mvplugins.multiverse.core.utils.result.Attempt;

import static org.mvplugins.multiverse.core.locale.message.MessageReplacement.*;

/**
 * <p>Manages the queuing of dangerous commands that require {@code /mv confirm} before executing.</p>
 *
 * <p>Each sender can only have one command in queue at any given time. When a queued command is added
 * for a sender that already has a command in queue, it will replace the old queued command.</p>
 */
@Service
public class CommandQueueManager {

    private static final String CONSOLE_NAME = "@console";
    private static final String COMMAND_BLOCK_NAME = "@commandblock";
    private static final long TICKS_PER_SECOND = 20;

    private final Plugin plugin;
    private final CoreConfig config;
    private final Map<String, CommandQueuePayload> queuedCommandMap;

    @Inject
    CommandQueueManager(@NotNull MultiverseCore plugin, @NotNull CoreConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.queuedCommandMap = new WeakHashMap<>();
    }

    /**
     * Adds a {@link CommandQueuePayload} into queue.
     *
     * @param payload The command queue payload to add.
     */
    public void addToQueue(CommandQueuePayload payload) {
        String senderName = parseSenderName(payload.issuer());
        if (canRunImmediately(senderName)) {
            payload.action().run();
            return;
        }

        this.removeFromQueue(senderName);

        Logging.finer("Add new command to queue for sender %s.", senderName);
        this.queuedCommandMap.put(senderName, payload);
        payload.expireTask(runExpireLater(senderName, config.getConfirmTimeout()));

        payload.issuer().sendInfo(payload.prompt());
        var confirmCommand = "/mv confirm";
        if (config.getUseConfirmOtp()) {
            confirmCommand += " " + payload.otp();
        }
        payload.issuer().sendMessage(MVCorei18n.QUEUECOMMAND_PROMPT,
                replace("{command}").with(confirmCommand),
                replace("{timeout}").with(config.getConfirmTimeout()));
    }

    /**
     * Check if sender does not need to queue before running.
     *
     * @param senderName    The name of sender.
     * @return True if sender does not need to queue before running.
     */
    private boolean canRunImmediately(@NotNull String senderName) {
        return switch (config.getConfirmMode()) {
            case ENABLE -> false;
            case PLAYER_ONLY -> senderName.equals(CONSOLE_NAME) || senderName.equals(COMMAND_BLOCK_NAME);
            case DISABLE_COMMAND_BLOCKS -> senderName.equals(COMMAND_BLOCK_NAME);
            case DISABLE_CONSOLE -> senderName.equals(CONSOLE_NAME);
            case DISABLE -> true;
        };
    }

    /**
     * Expire task that removes a {@link CommandQueuePayload} from queue after valid duration defined.
     *
     * @param senderName    The name of the sender.
     * @return The expire task handle.
     */
    @NotNull
    private CancellableTask runExpireLater(@NotNull String senderName, int validDuration) {
        return Schedulers.delayed(validDuration * TICKS_PER_SECOND, expireRunnable(senderName));
    }

    /**
     * Runnable responsible for expiring the queued command.
     *
     * @param senderName    The name of the sender.
     * @return The expire runnable.
     */
    @NotNull
    private Runnable expireRunnable(@NotNull String senderName) {
        return () -> {
            CommandQueuePayload payload = this.queuedCommandMap.remove(senderName);
            if (payload == null) {
                // Payload already removed
                return;
            }
            payload.issuer().sendMessage(MVCorei18n.QUEUECOMMAND_EXPIRED);
        };
    }

    /**
     * Runs the command in queue for the given sender, if any.
     *
     * @param issuer    Sender that confirmed the command.
     * @return True if queued command ran successfully, else false.
     */
    public Attempt<Void, RunQueuedFailedReason> runQueuedCommand(@NotNull MVCommandIssuer issuer, String otpInput) {
        String senderName = parseSenderName(issuer);
        return Option.of(this.queuedCommandMap.get(senderName)).fold(
                () -> Attempt.failure(RunQueuedFailedReason.NO_COMMAND_IN_QUEUE),
                payload -> runPayload(senderName, otpInput, payload));
    }

    private Attempt<Void, RunQueuedFailedReason> runPayload(String senderName, String otpInput, CommandQueuePayload payload) {
        if (config.getUseConfirmOtp() && !Objects.equals(payload.otp(), otpInput)) {
            return Attempt.failure(RunQueuedFailedReason.INVALID_OTP, replace("{otp}").with(otpInput));
        }
        this.removeFromQueue(senderName);
        Logging.finer("Running queued command...");
        payload.action().run();
        return Attempt.success(null);
    }

    /**
     * Since only one command is stored in queue per sender, we remove the old one.
     *
     * @param senderName    The sender that executed the command.
     */
    public void removeFromQueue(@NotNull String senderName) {
        CommandQueuePayload payload = this.queuedCommandMap.remove(senderName);
        if (payload == null) {
            Logging.finer("No queue command to remove for sender %s.", senderName);
            return;
        }
        Option.of(payload.expireTask()).peek(CancellableTask::cancel);
        Logging.finer("Removed queue command for sender %s.", senderName);
    }

    private String parseSenderName(MVCommandIssuer issuer) {
        CommandSender sender = issuer.getIssuer();
        if (isCommandBlock(sender)) {
            return COMMAND_BLOCK_NAME;
        } else if (sender instanceof ConsoleCommandSender) {
            return CONSOLE_NAME;
        }
        return sender.getName();
    }

    /**
     * Checks if the sender is a command block.
     *
     * @param sender    The sender to check.
     * @return True if sender is a command block, else false.
     */
    private boolean isCommandBlock(@NotNull CommandSender sender) {
        if (!(sender instanceof BlockCommandSender blockSender)) {
            return false;
        }
        Block block = blockSender.getBlock();
        Location location = block.getLocation();
        // Reading the command block's data must happen on the region thread that owns it. When that
        // hop is not possible (global tick thread) fall back to "not a command block" rather than
        // failing the command queue lookup.
        return Boolean.TRUE.equals(Schedulers.tryOnRegion(
                location.getWorld(),
                location,
                () -> block.getBlockData() instanceof CommandBlock,
                () -> Boolean.FALSE));
    }
}
