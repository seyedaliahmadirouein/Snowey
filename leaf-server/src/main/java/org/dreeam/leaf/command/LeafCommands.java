package org.dreeam.leaf.command;

import net.minecraft.server.MinecraftServer;
import org.bukkit.command.Command;
import org.bukkit.craftbukkit.util.permissions.CraftDefaultPermissions;
import org.dreeam.leaf.command.subcommands.ForceloadsvCommand;

import java.util.HashMap;
import java.util.Map;

public final class LeafCommands {

    public static final String COMMAND_BASE_PERM = CraftDefaultPermissions.LEAF_ROOT + ".command";

    private LeafCommands() {
    }

    private static final Map<String, Command> COMMANDS = new HashMap<>();

    static {
        COMMANDS.put(LeafCommand.COMMAND_LABEL, new LeafCommand());
        // Leaf - first-join warmup: also expose as a top-level command so the
        // console (and ops) can type `forceloadsv` directly, per user request.
        COMMANDS.put(ForceloadsvCommand.LITERAL_ARGUMENT, new ForceloadsvTopLevelCommand());
    }

    public static void registerCommands(final MinecraftServer server) {
        COMMANDS.forEach((s, command) -> server.server.getCommandMap().register(s, "Leaf", command));
    }
}
