package ctr.Shaytan.manager.commandManager.impl;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.commandManager.Command;
import ctr.Shaytan.modules.misc.PlayerFinder;
import net.minecraft.command.CommandSource;

import java.util.ArrayList;
import java.util.List;

import static com.mojang.brigadier.Command.SINGLE_SUCCESS;

/** .find Ник | .find track Ник | .find gps Ник | .find list */
public class FindCommand extends Command {

    public FindCommand() {
        super("find");
    }

    private static List<String> names() {
        List<String> l = new ArrayList<>(PlayerFinder.knownNames());
        if (mc.getNetworkHandler() != null) mc.getNetworkHandler().getPlayerList().forEach(e -> {
            if (!l.contains(e.getProfile().getName())) l.add(e.getProfile().getName());
        });
        return l;
    }

    @Override
    public void execute(LiteralArgumentBuilder<CommandSource> builder) {
        builder.then(literal("list").executes(c -> {
            var l = PlayerFinder.recent(15);
            if (l.isEmpty()) ClientManager.message("§7Пока никого не видели (включи модуль PlayerFinder)");
            for (var s : l) ClientManager.message("§f" + s.name + " §7" + PlayerFinder.ago(s.time) + ": §f" + s.x + " " + s.y + " " + s.z + " §7(" + s.dim + ")");
            return SINGLE_SUCCESS;
        }));
        builder.then(literal("track").then(arg("name", StringArgumentType.word())
                .suggests((c, b) -> CommandSource.suggestMatching(names(), b))
                .executes(c -> {
                    String n = StringArgumentType.getString(c, "name");
                    boolean on = PlayerFinder.toggleTrack(n);
                    ClientManager.message(on ? "§aСлежка за " + n + ": сообщу, как только появится рядом (модуль PlayerFinder должен быть включён)"
                            : "§7Слежка за " + n + " снята");
                    return SINGLE_SUCCESS;
                })));
        builder.then(literal("gps").then(arg("name", StringArgumentType.word())
                .suggests((c, b) -> CommandSource.suggestMatching(names(), b))
                .executes(c -> {
                    String n = StringArgumentType.getString(c, "name");
                    var s = PlayerFinder.get(n);
                    if (s == null) ClientManager.message("§7" + n + " ещё не попадался в прорисовку");
                    else GpsCommand.setGps(s.x, s.z);
                    return SINGLE_SUCCESS;
                })));
        builder.then(arg("name", StringArgumentType.word())
                .suggests((c, b) -> CommandSource.suggestMatching(names(), b))
                .executes(c -> {
                    ClientManager.message(PlayerFinder.describe(StringArgumentType.getString(c, "name")));
                    return SINGLE_SUCCESS;
                }));
    }
}
