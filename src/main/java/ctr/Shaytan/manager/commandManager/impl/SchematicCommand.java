package ctr.Shaytan.manager.commandManager.impl;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.commandManager.Command;
import ctr.Shaytan.modules.player.AutoSchematica;
import ctr.Shaytan.modules.player.schematica.Schematic;
import net.minecraft.command.CommandSource;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static com.mojang.brigadier.Command.SINGLE_SUCCESS;

/**
 * .schem — схемы для AutoSchematica.
 *   wand                  — топор выделения: ЛКМ/ПКМ — углы области
 *   save имя              — сохранить выделенное (вместе с мобами внутри)
 *   load имя              — загрузить и поставить от своих ног
 *   list                  — какие схемы есть
 *   here                  — перенести схему к себе
 *   move dx dy dz         — сдвинуть
 *   rotate [cw|ccw|180]   — повернуть, mirror [x|z] — отразить
 *   materials / info      — материалы и сведения
 *   unload, clear         — убрать схему / сбросить выделение
 *   delete имя            — удалить файл схемы
 */
public class SchematicCommand extends Command {

    public SchematicCommand() {
        super("schem");
    }

    @Override
    public void execute(LiteralArgumentBuilder<CommandSource> root) {
        root.executes(ctx -> {
            help();
            return SINGLE_SUCCESS;
        });
        root.then(literal("wand").executes(ctx -> {
            if (ctr.Shaytan.modules.player.schematica.SelectionWand.active && ctr.Shaytan.modules.player.schematica.SelectionWand.holding()) {
                ctr.Shaytan.modules.player.schematica.SelectionWand.take();
                ClientManager.message("§7Топор выделения убран");
                return SINGLE_SUCCESS;
            }
            if (ctr.Shaytan.modules.player.schematica.SelectionWand.give()) {
                AutoSchematica m = module();
                if (m != null && !m.state) m.setState(true); // без модуля выделение не видно
                ClientManager.message("§aТопор выделения в руке §7(виден только тебе): §fЛКМ§7 — точка 1, §fПКМ§7 — точка 2, потом §f.schem save <имя>");
            }
            return SINGLE_SUCCESS;
        }));
        root.then(literal("clear").executes(ctx -> {
            AutoSchematica.pos1 = AutoSchematica.pos2 = null;
            ClientManager.message("§7Выделение сброшено");
            return SINGLE_SUCCESS;
        }));
        root.then(literal("save").then(arg("name", StringArgumentType.word()).executes(ctx -> {
            save(StringArgumentType.getString(ctx, "name"));
            return SINGLE_SUCCESS;
        })));
        root.then(literal("load").then(arg("name", StringArgumentType.word())
                .suggests((ctx, b) -> {
                    for (String n : names()) b.suggest(n);
                    return b.buildFuture();
                })
                .executes(ctx -> {
                    load(StringArgumentType.getString(ctx, "name"));
                    return SINGLE_SUCCESS;
                })));
        root.then(literal("delete").then(arg("name", StringArgumentType.word())
                .suggests((ctx, b) -> {
                    for (String n : names()) b.suggest(n);
                    return b.buildFuture();
                })
                .executes(ctx -> {
                    delete(StringArgumentType.getString(ctx, "name"));
                    return SINGLE_SUCCESS;
                })));
        root.then(literal("list").executes(ctx -> {
            List<String> n = names();
            if (n.isEmpty()) ClientManager.message("§7Схем пока нет. Папка: §f" + AutoSchematica.folder());
            else ClientManager.message("§fСхемы: §b" + String.join("§7, §b", n));
            return SINGLE_SUCCESS;
        }));
        root.then(literal("here").executes(ctx -> {
            if (!loaded()) return SINGLE_SUCCESS;
            AutoSchematica.origin = AutoSchematica.schematic.originFor(feet(), mc.player.getHorizontalFacing());
            changed("Схема перенесена: §f" + fmt(AutoSchematica.origin));
            return SINGLE_SUCCESS;
        }));
        root.then(literal("move")
                .then(arg("dx", IntegerArgumentType.integer())
                        .then(arg("dy", IntegerArgumentType.integer())
                                .then(arg("dz", IntegerArgumentType.integer()).executes(ctx -> {
                                    if (!loaded()) return SINGLE_SUCCESS;
                                    AutoSchematica.origin = AutoSchematica.origin.add(IntegerArgumentType.getInteger(ctx, "dx"),
                                            IntegerArgumentType.getInteger(ctx, "dy"), IntegerArgumentType.getInteger(ctx, "dz"));
                                    changed("Схема сдвинута: §f" + fmt(AutoSchematica.origin));
                                    return SINGLE_SUCCESS;
                                })))));
        root.then(literal("rotate")
                .executes(ctx -> rotate(BlockRotation.CLOCKWISE_90))
                .then(literal("cw").executes(ctx -> rotate(BlockRotation.CLOCKWISE_90)))
                .then(literal("ccw").executes(ctx -> rotate(BlockRotation.COUNTERCLOCKWISE_90)))
                .then(literal("180").executes(ctx -> rotate(BlockRotation.CLOCKWISE_180))));
        root.then(literal("mirror")
                .executes(ctx -> mirror(BlockMirror.FRONT_BACK))
                .then(literal("x").executes(ctx -> mirror(BlockMirror.FRONT_BACK)))
                .then(literal("z").executes(ctx -> mirror(BlockMirror.LEFT_RIGHT))));
        root.then(literal("unload").executes(ctx -> {
            AutoSchematica.schematic = null;
            AutoSchematica.origin = null;
            changed("Схема убрана");
            return SINGLE_SUCCESS;
        }));
        root.then(literal("materials").executes(ctx -> {
            AutoSchematica m = module();
            if (m != null) m.printMaterials();
            return SINGLE_SUCCESS;
        }));
        root.then(literal("info").executes(ctx -> {
            if (!loaded()) return SINGLE_SUCCESS;
            Schematic s = AutoSchematica.schematic;
            ClientManager.message("§fСхема §b" + s.name + "§f: " + s.sizeX + "×" + s.sizeY + "×" + s.sizeZ
                    + ", блоков §b" + s.blocks.size() + "§f, мобов §b" + s.mobs.size() + "§f, начало §b" + fmt(AutoSchematica.origin));
            return SINGLE_SUCCESS;
        }));
    }

    private static void help() {
        ClientManager.message("§bAutoSchematica§f — схемы построек:");
        ClientManager.message("§7.schem wand §f— топор выделения (виден только тебе): ЛКМ/ПКМ — углы области");
        ClientManager.message("§7.schem save <имя> §f— сохранить выделенное топором");
        ClientManager.message("§7.schem load <имя> §f— поставить как при сохранении относительно тебя (с поворотом), §7here / move dx dy dz / rotate / mirror");
        ClientManager.message("§7.schem materials §f— ресурсы, §7list§f, §7info§f, §7unload§f, §7delete <имя>§f — удалить файл");
        ClientManager.message("§7Постройка — модуль §fAutoSchematica§7: ПКМ по проекции или Авто. Форматы: .nbt, .litematic, .schem");
    }

    /** Клетка ног (с запасом: на почве душ/плите getBlockPos даёт блок ниже). */
    private static BlockPos feet() {
        return BlockPos.ofFloored(mc.player.getX(), mc.player.getY() + 0.2, mc.player.getZ());
    }

    /** Блок под прицелом, иначе — под ногами. */
    private static BlockPos aimed() {
        HitResult hr = mc.crosshairTarget;
        if (hr instanceof BlockHitResult bh && hr.getType() == HitResult.Type.BLOCK) return bh.getBlockPos();
        return mc.player.getBlockPos();
    }

    private static String selectionSize() {
        BlockPos a = AutoSchematica.pos1, b = AutoSchematica.pos2;
        if (a == null || b == null) return "";
        int x = Math.abs(a.getX() - b.getX()) + 1, y = Math.abs(a.getY() - b.getY()) + 1, z = Math.abs(a.getZ() - b.getZ()) + 1;
        return " §7(область " + x + "×" + y + "×" + z + ")";
    }

    private static void save(String name) {
        if (AutoSchematica.pos1 == null || AutoSchematica.pos2 == null) {
            ClientManager.message("§cСначала выдели область: §f.schem wand§c — топор, ЛКМ и ПКМ по углам");
            return;
        }
        BlockPos a = AutoSchematica.pos1, b = AutoSchematica.pos2;
        long volume = (long) (Math.abs(a.getX() - b.getX()) + 1) * (Math.abs(a.getY() - b.getY()) + 1) * (Math.abs(a.getZ() - b.getZ()) + 1);
        if (volume > 4_000_000L) {
            ClientManager.message("§cСлишком большая область (" + volume + " блоков). Максимум — 4 млн.");
            return;
        }
        if (!mc.isInSingleplayer()) {
            ClientManager.message("§eСохраняю с сервера: видны только загруженные чанки, содержимое сундуков не сохраняется.");
        }
        try {
            Schematic s = Schematic.capture(mc.world, name, a, b);
            // где ты стоишь и куда смотришь относительно постройки — при загрузке схема встанет так же
            BlockPos min = new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
            s.anchor = feet().subtract(min);
            s.anchorFacing = mc.player.getHorizontalFacing();
            Path file = AutoSchematica.folder().resolve(name + ".nbt");
            s.save(file);
            ClientManager.message("§aСохранено: §f" + name + " §7(" + s.blocks.size() + " блоков, мобов: " + s.mobs.size() + ") → " + file.getFileName());
            // выделение закончено: рамка и топор больше не нужны
            AutoSchematica.pos1 = AutoSchematica.pos2 = null;
            ctr.Shaytan.modules.player.schematica.SelectionWand.take();
        } catch (Exception e) {
            ClientManager.message("§cНе удалось сохранить: " + e.getMessage());
        }
    }

    private static void load(String name) {
        Path file = find(name);
        if (file == null) {
            ClientManager.message("§cСхема §f" + name + "§c не найдена. §7.schem list");
            return;
        }
        try {
            Schematic s = Schematic.load(file);
            net.minecraft.util.math.Direction facing = mc.player.getHorizontalFacing();
            // схема знает, как ты стоял при сохранении — поворачиваем её под твой текущий взгляд
            if (s.anchor != null && s.anchorFacing != null && s.anchorFacing != facing) {
                s = s.rotated(Schematic.rotationBetween(s.anchorFacing, facing));
            }
            AutoSchematica.schematic = s;
            AutoSchematica.origin = s.originFor(feet(), facing);
            changed("§aЗагружена §f" + s.name + " §7(" + s.sizeX + "×" + s.sizeY + "×" + s.sizeZ + ", блоков " + s.blocks.size()
                    + (s.mobs.isEmpty() ? "" : ", мобов " + s.mobs.size()) + ") "
                    + (s.anchor != null ? "§aкак при сохранении, относительно тебя" : "§aперед тобой") + ": §f" + fmt(AutoSchematica.origin));
            AutoSchematica m = module();
            if (m != null && !m.state) ClientManager.message("§7Включи модуль §fAutoSchematica§7, чтобы видеть проекцию и строить.");
        } catch (Exception e) {
            ClientManager.message("§cНе удалось прочитать схему: " + e.getMessage());
        }
    }

    /** Удалить файл схемы (из папки клиента или Litematica). Загруженная в мир копия убирается тоже. */
    private static void delete(String name) {
        Path file = find(name);
        if (file == null) {
            ClientManager.message("§cСхема §f" + name + "§c не найдена. §7.schem list");
            return;
        }
        try {
            Files.delete(file);
            if (AutoSchematica.schematic != null && AutoSchematica.schematic.name.equals(name)) {
                AutoSchematica.schematic = null;
                AutoSchematica.origin = null;
                AutoSchematica m = module();
                if (m != null) m.invalidate();
            }
            ClientManager.message("§aСхема удалена: §f" + file.getFileName());
        } catch (IOException e) {
            ClientManager.message("§cНе удалось удалить: " + e.getMessage());
        }
    }

    private static int rotate(BlockRotation rot) {
        if (!loaded()) return SINGLE_SUCCESS;
        AutoSchematica.schematic = AutoSchematica.schematic.rotated(rot);
        changed("Схема повёрнута");
        return SINGLE_SUCCESS;
    }

    private static int mirror(BlockMirror mirror) {
        if (!loaded()) return SINGLE_SUCCESS;
        AutoSchematica.schematic = AutoSchematica.schematic.mirrored(mirror);
        changed("Схема отражена");
        return SINGLE_SUCCESS;
    }

    private static boolean loaded() {
        if (AutoSchematica.schematic == null || AutoSchematica.origin == null) {
            ClientManager.message("§cСхема не загружена: §f.schem load <имя>");
            return false;
        }
        return true;
    }

    private static void changed(String msg) {
        AutoSchematica m = module();
        if (m != null) m.invalidate();
        ClientManager.message(msg.startsWith("§") ? msg : "§a" + msg);
    }

    private static AutoSchematica module() {
        return Manager.FUNCTION_MANAGER == null ? null : Manager.FUNCTION_MANAGER.autoSchematica;
    }

    private static String fmt(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private static final String[] EXT = {".nbt", ".litematic", ".schem", ".schematic"};

    private static Path find(String name) {
        for (Path dir : new Path[]{AutoSchematica.folder(), AutoSchematica.litematicaFolder()}) {
            for (String ext : EXT) {
                Path p = dir.resolve(name + ext);
                if (Files.isRegularFile(p)) return p;
            }
        }
        return null;
    }

    private static List<String> names() {
        List<String> out = new ArrayList<>();
        for (Path dir : new Path[]{AutoSchematica.folder(), AutoSchematica.litematicaFolder()}) {
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> files = Files.list(dir)) {
                files.forEach(p -> {
                    String fn = p.getFileName().toString();
                    for (String ext : EXT) {
                        if (fn.endsWith(ext)) {
                            String n = fn.substring(0, fn.length() - ext.length());
                            if (!n.contains(" ") && !out.contains(n)) out.add(n);
                        }
                    }
                });
            } catch (IOException ignored) {
            }
        }
        return out;
    }
}
