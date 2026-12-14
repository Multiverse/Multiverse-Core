package org.mvplugins.multiverse.core.command;

import co.aikar.commands.BaseCommand;
import co.aikar.commands.BukkitCommandManager;
import co.aikar.commands.BukkitRootCommand;
import co.aikar.commands.CommandIssuer;
import org.mvplugins.multiverse.core.utils.Schedulers;
import org.mvplugins.multiverse.core.utils.StringFormatter;

import java.util.List;

public class MVRootCommand extends BukkitRootCommand {
    protected MVRootCommand(BukkitCommandManager manager, String name) {
        super(manager, name);
    }

    @Override
    public BaseCommand execute(CommandIssuer sender, String commandLabel, String[] args) {
        String[] quoteFormatedArgs = StringFormatter.parseQuotesInArgs(args).toArray(String[]::new);
        // In-game chat commands run on the player's region thread, where world creation is rejected
        // and blocking hops to another region can stall the scheduler. Defer the whole command to
        // the global tick thread, which is exactly the context console and rcon commands already use.
        if (Schedulers.isRegionTickThread()) {
            Schedulers.submit(() -> super.execute(sender, commandLabel, quoteFormatedArgs));
            return getDefCommand();
        }
        return super.execute(sender, commandLabel, quoteFormatedArgs);
    }

    @Override
    public List<String> getTabCompletions(CommandIssuer sender, String alias, String[] args, boolean commandsOnly, boolean isAsync) {
        String[] quoteFormatedArgs = StringFormatter.parseQuotesInArgs(args).toArray(String[]::new);
        return super.getTabCompletions(sender, alias, quoteFormatedArgs, commandsOnly, isAsync)
                .stream()
                .map(StringFormatter::quoteMultiWordString)
                .toList();
    }
}
