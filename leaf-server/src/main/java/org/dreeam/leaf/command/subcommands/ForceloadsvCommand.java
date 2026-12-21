package org.dreeam.leaf.command.subcommands;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.permissions.PermissionDefault;
import org.dreeam.leaf.command.LeafCommand;
import org.dreeam.leaf.command.PermissionedLeafSubcommand;
import org.dreeam.leaf.util.FirstJoinWarmupRunner;

import java.util.List;

/**
 * {@code /forceloadsv} — preload everything the first player join loads,
 * before anyone joins. Fixes the "first join after restart tanks TPS" dip.
 *
 * <p>Console usage: {@code forceloadsv} (also {@code /leaf forceloadsv}).
 * Run it once after the server finishes booting, or rely on
 * {@code performance.first-join-warmup.auto-run-on-boot: true} (default),
 * which runs the same warmup automatically.
 */
public final class ForceloadsvCommand extends PermissionedLeafSubcommand {

    public static final String LITERAL_ARGUMENT = "forceloadsv";
    public static final String PERM = LeafCommand.BASE_PERM + "." + LITERAL_ARGUMENT;

    public ForceloadsvCommand() {
        super(PERM, PermissionDefault.OP);
    }

    @Override
    public boolean execute(final CommandSender sender, final String subCommand, final String[] args) {
        if (FirstJoinWarmupRunner.isRunning()) {
            sender.sendMessage(Component.text()
                .content("A first-join warmup is already running in the background. "
                    + "It will finish on its own; check the console for the [forceloadsv] lines.")
                .color(NamedTextColor.YELLOW)
                .build());
            return true;
        }

        if (FirstJoinWarmupRunner.hasRun()) {
            sender.sendMessage(Component.text()
                .content("The warmup already ran (" + FirstJoinWarmupRunner.getLastSummary() + "). "
                    + "Re-running to refresh caches...")
                .color(NamedTextColor.GRAY)
                .build());
        }

        sender.sendMessage(Component.text()
            .content("[forceloadsv] Warmup started: preloading join-path classes, recipes, tags, "
                + "packets and spawn chunks in the background. The first join will be warm. "
                + "Watch the console for progress lines.")
            .color(NamedTextColor.GREEN)
            .build());
        FirstJoinWarmupRunner.runWarmup(sender.getName());
        return true;
    }

    @Override
    public List<String> tabComplete(final CommandSender sender, final String subCommand, final String[] args) {
        return List.of();
    }
}
