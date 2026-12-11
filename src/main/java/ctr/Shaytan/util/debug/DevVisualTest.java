package ctr.Shaytan.util.debug;

import com.mojang.authlib.GameProfile;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.OtherClientPlayerEntity;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.io.File;
import java.util.Locale;
import java.util.UUID;

/**
 * Только для разработки (-Dshaytan.devvisual=true, одиночная игра через quickPlay).
 * Проверяет без рук: ItemGlow / HandAura / Chams (кадр игры сохраняется в run/screenshots/devvisual_*.png),
 * окно конфигов в ClickGUI и Scaffold (жмёт S, D, W на платформе в воздухе и печатает, что вышло).
 */
public final class DevVisualTest {
    private DevVisualTest() {
    }

    private static int step = -1;
    private static long t0;
    private static double x0, y0, z0;
    private static int baseX, baseY, baseZ;
    private static int placedBefore;
    private static OtherClientPlayerEntity dummy;

    public static void tick(MinecraftClient mc) {
        if (!Boolean.getBoolean("shaytan.devvisual")) return;
        if (mc.player == null || mc.world == null || mc.getServer() == null || step >= 99) return;
        long now = System.currentTimeMillis();
        if (step == -1) {
            step = 0;
            t0 = now;
            return;
        }
        mc.options.pauseOnLostFocus = false;
        long el = now - t0;
        switch (step) {
            case 0 -> {
                if (el < 5000) return;
                if (mc.currentScreen != null) mc.setScreen(null);
                // косметика "Вместо оружия" подменяет меч — для проверки свечения/пара она мешает
                enable("Cosmetics", false);
                setupWorld(mc);
                next(now);
            }
            case 1 -> {
                if (el < 2000) return;
                mc.player.getInventory().selectedSlot = 0;
                mc.player.setYaw(0f);
                mc.player.setPitch(12f);
                // манекен-игрок перед нами — для Chams
                dummy = new OtherClientPlayerEntity(mc.world, new GameProfile(UUID.randomUUID(), "DevDummy"));
                dummy.refreshPositionAndAngles(mc.player.getX(), mc.player.getY(), mc.player.getZ() + 3.2, 180f, 0f);
                dummy.setHeadYaw(180f);
                dummy.setBodyYaw(180f);
                for (var slot : new net.minecraft.entity.EquipmentSlot[]{net.minecraft.entity.EquipmentSlot.HEAD, net.minecraft.entity.EquipmentSlot.CHEST,
                        net.minecraft.entity.EquipmentSlot.LEGS, net.minecraft.entity.EquipmentSlot.FEET, net.minecraft.entity.EquipmentSlot.MAINHAND})
                    dummy.equipStack(slot, mc.player.getEquippedStack(slot).copy());
                mc.world.addEntity(dummy);
                enable("ItemGlow", true);
                enable("HandAura", true);
                enable("Chams", true);
                say("модули включены, манекен на " + pos(dummy.getX(), dummy.getY(), dummy.getZ()));
                next(now);
            }
            case 2 -> {
                if (el < 3500) return;
                shot(mc, "devvisual_hand");
                say("ItemGlow: пикселей в маске = " + ctr.Shaytan.modules.render.ItemGlow.devMaskPixels);
                enable("TargetESP", false);
                setting("Chams", "Скрыть скин", true);
                step = 20;
                t0 = now;
            }
            case 20 -> {
                if (el < 1200) return;
                shot(mc, "devvisual_chams_hide");
                setting("Chams", "Скрыть скин", false);
                enable("Chams", false);
                step = 21;
                t0 = now;
            }
            case 21 -> {
                if (el < 1200) return;
                shot(mc, "devvisual_chams_off");
                enable("Chams", true);
                step = 22;
                t0 = now;
            }
            case 22 -> {
                if (el < 1200) return;
                shot(mc, "devvisual_chams_on");
                enable("Chams", false);
                enable("EnchantGlint", true);
                step = 30;
                t0 = now;
            }
            case 30 -> {
                if (el < 1200) return;
                shot(mc, "devvisual_glint_on");
                enable("EnchantGlint", false);
                step = 31;
                t0 = now;
            }
            case 31 -> {
                if (el < 1200) return;
                shot(mc, "devvisual_glint_off");
                enable("EnchantGlint", true);
                enable("ItemGlow", false);
                setting("HandAura", "Где", "Руки,Я,Игроки");
                step = 32;
                t0 = now;
            }
            case 32 -> {
                if (el < 1500) return;
                shot(mc, "devvisual_steam_dummy");
                setting("HandAura", "Где", "Руки,Я");
                if (dummy != null) dummy.discard();
                mc.player.setPitch(4f);
                step = 23;
                t0 = now;
            }
            case 23 -> {
                if (el < 2500) return;
                shot(mc, "devvisual_steam_dark");
                mc.player.setYaw(180f);
                mc.player.setPitch(-25f);
                step = 24;
                t0 = now;
            }
            case 24 -> {
                if (el < 2500) return;
                shot(mc, "devvisual_steam_sky");
                mc.player.setYaw(0f);
                mc.player.setPitch(8f);
                mc.options.setPerspective(Perspective.THIRD_PERSON_BACK);
                step = 26;
                t0 = now;
            }
            case 26 -> {
                if (el < 2500) return;
                shot(mc, "devvisual_steam_f5_back");
                mc.options.setPerspective(Perspective.THIRD_PERSON_FRONT);
                step = 27;
                t0 = now;
            }
            case 27 -> {
                if (el < 2500) return;
                shot(mc, "devvisual_steam_f5_front");
                mc.options.setPerspective(Perspective.FIRST_PERSON);
                mc.player.setYaw(180f);
                mc.player.setPitch(-25f);
                enable("HandAura", false);
                step = 25;
                t0 = now;
            }
            case 25 -> {
                if (el < 1000) return;
                shot(mc, "devvisual_baseline_sky");
                mc.player.setYaw(0f);
                step = 3;
                t0 = now;
            }
            case 3 -> {
                if (el < 500) return;
                var gui = new ctr.Shaytan.screens.dropdown.ClickGUI();
                mc.setScreen(gui);
                gui.devOpenConfigs();
                next(now);
            }
            case 4 -> {
                if (el < 1800) return;
                shot(mc, "devvisual_configs");
                mc.setScreen(null);
                next(now);
            }
            case 5 -> {
                if (el < 800) return;
                if (dummy != null) dummy.discard();
                enable("ItemGlow", false);
                enable("HandAura", false);
                enable("Chams", false);
                mc.player.setYaw(0f);
                mc.player.setPitch(30f);
                enable("Scaffold", true);
                placedBefore = countPlaced(mc);
                mark(mc);
                mc.options.backKey.setPressed(true);
                say("Scaffold: жму S (назад, к обрыву), старт " + pos(x0, y0, z0));
                next(now);
            }
            case 6 -> {
                if (el < 3000) return;
                mc.options.backKey.setPressed(false);
                report(mc, "S 3с");
                mark(mc);
                placedBefore = countPlaced(mc);
                mc.options.rightKey.setPressed(true);
                next(now);
            }
            case 7 -> {
                if (el < 2000) return;
                mc.options.rightKey.setPressed(false);
                report(mc, "D 2с (вбок с края)");
                mark(mc);
                placedBefore = countPlaced(mc);
                mc.options.forwardKey.setPressed(true);
                next(now);
            }
            case 8 -> {
                if (el < 1500) return;
                mc.options.forwardKey.setPressed(false);
                report(mc, "W 1.5с (по мосту обратно)");
                mc.options.setPerspective(Perspective.THIRD_PERSON_BACK);
                next(now);
            }
            case 9 -> {
                if (el < 1200) return;
                shot(mc, "devvisual_scaffold");
                mc.options.setPerspective(Perspective.FIRST_PERSON);
                enable("Scaffold", false);
                say("готово");
                step = 99;
            }
            default -> {
            }
        }
    }

    private static void report(MinecraftClient mc, String what) {
        double dx = mc.player.getX() - x0, dz = mc.player.getZ() - z0, dy = mc.player.getY() - y0;
        int placed = countPlaced(mc) - placedBefore;
        say(String.format(Locale.ROOT, "Scaffold %s: сдвиг по X %.2f, по Z %.2f, по высоте %.2f, поставлено блоков %d, на земле=%s, сейчас %s",
                what, dx, dz, dy, placed, mc.player.isOnGround(), pos(mc.player.getX(), mc.player.getY(), mc.player.getZ())));
    }

    static void setupWorld(MinecraftClient mc) {
        MinecraftServer srv = mc.getServer();
        UUID id = mc.player.getUuid();
        // каждый запуск — новое место: мосты прошлых проверок не мешают считать блоки
        baseX = mc.player.getBlockX() + 64;
        baseZ = mc.player.getBlockZ();
        baseY = 150;
        srv.execute(() -> {
            ServerPlayerEntity sp = srv.getPlayerManager().getPlayer(id);
            if (sp == null) return;
            ServerWorld sw = sp.getServerWorld();
            // в dev-мире игрок может сидеть в лодке от прошлых проверок
            var vehicle = sp.getVehicle();
            sp.stopRiding();
            if (vehicle != null) vehicle.discard();
            sw.setTimeOfDay(6000);
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) sw.setBlockState(new BlockPos(baseX + x, baseY - 1, baseZ + z), Blocks.STONE.getDefaultState());
            // тёмная стена впереди: на ней виден светлый пар и контур Chams
            for (int x = -5; x <= 5; x++)
                for (int y = -1; y <= 5; y++) sw.setBlockState(new BlockPos(baseX + x, baseY + y, baseZ + 7), Blocks.BLACK_CONCRETE.getDefaultState());
            sp.getInventory().clear();
            sp.getInventory().setStack(0, new ItemStack(Items.DIAMOND_SWORD));
            sp.getInventory().setStack(8, new ItemStack(Items.STONE, 64));
            sp.getInventory().selectedSlot = 0;
            sp.changeGameMode(net.minecraft.world.GameMode.SURVIVAL);
            // зачарованная броня с отделкой — проверка EnchantGlint (узоры должны читаться сквозь блеск)
            var src = sp.getCommandSource().withLevel(4).withSilent();
            String ench = "minecraft:enchantments={levels:{\"minecraft:protection\":4}}";
            String[] cmds = {
                    "item replace entity @s armor.head with diamond_helmet[minecraft:trim={pattern:\"minecraft:eye\",material:\"minecraft:redstone\"}," + ench + "]",
                    "item replace entity @s armor.chest with diamond_chestplate[minecraft:trim={pattern:\"minecraft:sentry\",material:\"minecraft:gold\"}," + ench + "]",
                    "item replace entity @s armor.legs with netherite_leggings[minecraft:trim={pattern:\"minecraft:coast\",material:\"minecraft:amethyst\"}," + ench + "]",
                    "item replace entity @s armor.feet with diamond_boots[minecraft:trim={pattern:\"minecraft:rib\",material:\"minecraft:emerald\"}," + ench + "]",
                    "item replace entity @s hotbar.0 with diamond_sword[minecraft:enchantments={levels:{\"minecraft:sharpness\":5}}]"};
            for (String c : cmds) srv.getCommandManager().executeWithPrefix(src, c);
            sp.requestTeleport(baseX + 0.5, baseY, baseZ + 0.5);
            sp.setYaw(0f);
            System.out.println("[DevVisual] платформа и предметы готовы");
        });
    }

    /** Блоки камня в слое под ногами вокруг платформы (кроме самой платформы 3x3). */
    private static int countPlaced(MinecraftClient mc) {
        int n = 0;
        for (int x = -40; x <= 40; x++) {
            for (int z = -40; z <= 40; z++) {
                if (Math.abs(x) <= 1 && Math.abs(z) <= 1) continue;
                if (mc.world.getBlockState(new BlockPos(baseX + x, baseY - 1, baseZ + z)).isOf(Blocks.STONE)) n++;
            }
        }
        return n;
    }

    private static void setTime(MinecraftClient mc, long time) {
        MinecraftServer srv = mc.getServer();
        srv.execute(() -> {
            for (ServerWorld w : srv.getWorlds()) w.setTimeOfDay(time);
        });
    }

    static void setting(String module, String name, Object value) {
        for (Function f : Manager.FUNCTION_MANAGER.getFunctions()) {
            if (!f.name.equals(module)) continue;
            for (var st : f.getSettings()) {
                if (!st.getName().equals(name)) continue;
                if (st instanceof ctr.Shaytan.modules.setting.BooleanSetting b) b.set((Boolean) value);
                else if (st instanceof ctr.Shaytan.modules.setting.SliderSetting sl) sl.set(((Number) value).doubleValue());
                else if (st instanceof ctr.Shaytan.modules.setting.ModeSetting md) md.set((String) value);
                else if (st instanceof ctr.Shaytan.modules.setting.MultiSetting ms) ms.setSelected(java.util.Arrays.asList(((String) value).split(",")));
                return;
            }
        }
        say("нет настройки " + module + "." + name);
    }

    static void enable(String name, boolean on) {
        for (Function f : Manager.FUNCTION_MANAGER.getFunctions()) {
            if (f.name.equals(name)) {
                if (f.state != on) f.setState(on);
                return;
            }
        }
        say("нет модуля " + name);
    }

    static void shot(MinecraftClient mc, String name) {
        try (NativeImage img = ScreenshotRecorder.takeScreenshot(mc.getFramebuffer())) {
            File dir = new File(mc.runDirectory, "screenshots");
            dir.mkdirs();
            File f = new File(dir, name + ".png");
            img.writeTo(f);
            say("кадр сохранён: " + f.getAbsolutePath());
        } catch (Throwable t) {
            say("кадр не сохранился: " + t);
        }
    }

    private static void next(long now) {
        step++;
        t0 = now;
    }

    private static void mark(MinecraftClient mc) {
        x0 = mc.player.getX();
        y0 = mc.player.getY();
        z0 = mc.player.getZ();
    }

    private static String pos(double x, double y, double z) {
        return String.format(Locale.ROOT, "%.2f,%.2f,%.2f", x, y, z);
    }

    private static void say(String s) {
        System.out.println("[DevVisual] " + s);
    }
}
