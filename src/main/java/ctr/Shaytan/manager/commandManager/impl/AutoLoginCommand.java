package ctr.Shaytan.manager.commandManager.impl;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.command.CommandSource;
import net.minecraft.util.Formatting;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.commandManager.Command;
import ctr.Shaytan.modules.misc.AutoLogin;

import static com.mojang.brigadier.Command.SINGLE_SUCCESS;

/**
 * .autologin set <пароль>      — пароль для текущего сервера и ника
 * .autologin default <пароль>  — общий пароль для серверов без своего
 * .autologin remove [default]  — удалить
 * .autologin list              — список (пароли скрыты)
 */
public class AutoLoginCommand extends Command {

    public AutoLoginCommand() {
        super("autologin");
    }

    @Override
    public void execute(LiteralArgumentBuilder<CommandSource> builder) {
        builder.then(literal("set").then(arg("password", StringArgumentType.word()).executes(ctx -> {
            String key = AutoLogin.serverKey();
            if (key == null) {
                ClientManager.message(Formatting.RED + "Зайди на сервер, или задай общий: .autologin default <пароль>");
                return SINGLE_SUCCESS;
            }
            AutoLogin.setPassword(key, StringArgumentType.getString(ctx, "password"));
            ClientManager.message(Formatting.GREEN + "Пароль сохранён для " + Formatting.WHITE + key);
            return SINGLE_SUCCESS;
        })));

        builder.then(literal("default").then(arg("password", StringArgumentType.word()).executes(ctx -> {
            AutoLogin.setPassword(null, StringArgumentType.getString(ctx, "password"));
            ClientManager.message(Formatting.GREEN + "Общий пароль сохранён (для серверов без своего)");
            return SINGLE_SUCCESS;
        })));

        builder.then(literal("remove")
                .executes(ctx -> {
                    String key = AutoLogin.serverKey();
                    boolean ok = key != null && AutoLogin.removePassword(key);
                    ClientManager.message(ok ? Formatting.GREEN + "Пароль для " + key + " удалён" : Formatting.RED + "Для этого сервера пароля нет");
                    return SINGLE_SUCCESS;
                })
                .then(literal("default").executes(ctx -> {
                    boolean ok = AutoLogin.removePassword(null);
                    ClientManager.message(ok ? Formatting.GREEN + "Общий пароль удалён" : Formatting.RED + "Общего пароля нет");
                    return SINGLE_SUCCESS;
                })));

        builder.then(literal("list").executes(ctx -> {
            if (AutoLogin.getPasswords().isEmpty()) {
                ClientManager.message("Сохранённых паролей нет. .autologin set <пароль>");
                return SINGLE_SUCCESS;
            }
            ClientManager.message(Formatting.GREEN + "AutoLogin:");
            AutoLogin.getPasswords().forEach((k, v) -> {
                String name = k.equals(AutoLogin.defaultKey()) ? "общий" : k;
                String masked = v.length() <= 2 ? "**" : v.charAt(0) + "*".repeat(v.length() - 2) + v.charAt(v.length() - 1);
                ClientManager.message(Formatting.WHITE + name + Formatting.GRAY + " — " + masked);
            });
            return SINGLE_SUCCESS;
        }));
    }
}
