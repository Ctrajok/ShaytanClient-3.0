package ctr.Shaytan.manager.commandManager.impl;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.command.CommandSource;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.commandManager.Command;

import static com.mojang.brigadier.Command.SINGLE_SUCCESS;

public class IrcCommand extends Command {

    public IrcCommand() {
        super("irc");
    }

    @Override
    public void execute(LiteralArgumentBuilder<CommandSource> builder) {
        builder.executes(context -> {
            ClientManager.message("IRC-чат отключён в ShaytanClient.");
            return SINGLE_SUCCESS;
        });
    }

}
