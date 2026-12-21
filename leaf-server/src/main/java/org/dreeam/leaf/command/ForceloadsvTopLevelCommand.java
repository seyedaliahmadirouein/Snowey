package org.dreeam.leaf.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.jspecify.annotations.Nullable;
import org.bukkit.Location;

import java.util.List;

/**
 * Exposes the first-join warmup as a top-level {@code forceloadsv} command
 * (in addition to {@code /leaf forceloadsv}), so the server console can run
 * {@code forceloadsv} directly. Delegates to the same subcommand logic.
 */
public final class ForceloadsvTopLevelCommand extends Command {

    private final org.dreeam.leaf.command.subcommands.ForceloadsvCommand delegate =
        new org.dreeam.leaf.command.subcommands.ForceloadsvCommand();

    ForceloadsvTopLevelCommand() {
        super(org.dreeam.leaf.command.subcommands.ForceloadsvCommand.LITERAL_ARGUMENT);
        this.description = "Preload everything the first player join loads (classes, recipes, tags, packets, spawn chunks) so the first join does not tank TPS";
        this.usageMessage = "/forceloadsv";
        this.setPermission(org.dreeam.leaf.command.subcommands.ForceloadsvCommand.PERM);
    }

    @Override
    public boolean execute(final CommandSender sender, final String commandLabel, final String[] args) {
        return delegate.execute(sender, this.getName(), args);
    }

    @Override
    public List<String> tabComplete(
        final CommandSender sender,
        final String alias,
        final String[] args,
        final @Nullable Location location
    ) throws IllegalArgumentException {
        return delegate.tabComplete(sender, this.getName(), args);
    }
}
