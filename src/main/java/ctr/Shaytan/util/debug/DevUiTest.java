package ctr.Shaytan.util.debug;

import ctr.Shaytan.manager.dragManager.DragManager;
import ctr.Shaytan.manager.dragManager.Dragging;
import net.minecraft.client.MinecraftClient;

import java.util.Locale;

/**
 * Только для разработки (-Dshaytan.devui=true, одиночная игра через quickPlay): снимает с кадра игры HUD и открытое
 * RShift-меню (run/screenshots/devui_*.png) и печатает, где стоят элементы HUD.
 */
public final class DevUiTest {
    private DevUiTest() {
    }

    private static int step = -1;
    private static long t0;

    public static void tick(MinecraftClient mc) {
        if (!Boolean.getBoolean("shaytan.devui")) return;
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
                DevVisualTest.setupWorld(mc);
                mc.player.setYaw(0f);
                mc.player.setPitch(-8f);
                next(now);
            }
            case 1 -> {
                if (el < 5000) return;
                DevVisualTest.shot(mc, "devui_hud");
                for (String n : new String[]{"WaterMark", "FpsHUD", "InfoHUD", "CoordinatesHUD", "TpsHUD"}) {
                    Dragging d = DragManager.draggables.get(n);
                    if (d != null) say(String.format(Locale.ROOT, "%s: x=%.1f y=%.1f w=%.1f h=%.1f", n, d.getX(), d.getY(), d.getWidth(), d.getHeight()));
                }
                var hud = ctr.Shaytan.manager.Manager.FUNCTION_MANAGER.hud;
                say("Элементы = " + hud.setting.getConfigValue());
                mc.setScreen(new ctr.Shaytan.screens.dropdown.ClickGUI());
                next(now);
            }
            case 2 -> {
                if (el < 2500) return;
                DevVisualTest.shot(mc, "devui_gui");
                gui().devOpenConfigs();
                next(now);
            }
            case 3 -> { if (el < 100) return; DevVisualTest.shot(mc, "devui_cfg_100ms"); next(now - el + 100); }
            case 4 -> { if (el < 150) return; DevVisualTest.shot(mc, "devui_cfg_250ms"); next(now - el + 150); }
            case 5 -> {
                if (el < 1500) return;
                DevVisualTest.shot(mc, "devui_cfg");
                gui().devCloseModals();
                next(now);
            }
            case 6 -> { if (el < 80) return; DevVisualTest.shot(mc, "devui_cfg_closing"); next(now); }
            case 7 -> {
                if (el < 600) return;
                gui().devOpenTheme();
                next(now);
            }
            case 8 -> { if (el < 150) return; DevVisualTest.shot(mc, "devui_theme_150ms"); next(now - el + 150); }
            case 9 -> {
                if (el < 1500) return;
                DevVisualTest.shot(mc, "devui_theme");
                mc.setScreen(null);
                next(now);
            }
            case 10 -> {
                if (el < 800) return;
                ctr.Shaytan.modules.render.Xray xray = null;
                for (var f : ctr.Shaytan.manager.Manager.FUNCTION_MANAGER.getFunctions())
                    if (f instanceof ctr.Shaytan.modules.render.Xray x) xray = x;
                var xs = new ctr.Shaytan.screens.xray.XrayScreen(xray);
                mc.setScreen(xs);
                xs.devSearchMode();
                for (char c : "diamond".toCharArray()) xs.charTyped(c, 0);
                xs.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_A, 0, org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL);
                next(now);
            }
            case 11 -> {
                if (el < 700) return;
                var xs = (ctr.Shaytan.screens.xray.XrayScreen) mc.currentScreen;
                DevVisualTest.shot(mc, "devui_xray_selall");
                say("XRay до удаления: '" + xs.devQuery() + "'");
                xs.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0, 0);
                say("XRay после Ctrl+A и Backspace: '" + xs.devQuery() + "'");
                for (char c : "gold".toCharArray()) xs.charTyped(c, 0);
                xs.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_A, 0, org.lwjgl.glfw.GLFW.GLFW_MOD_CONTROL);
                xs.charTyped('i', 0);
                say("XRay после Ctrl+A и ввода 'i': '" + xs.devQuery() + "'");
                xs.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE, 0, 0);
                say("XRay после обычного Backspace: '" + xs.devQuery() + "'");
                mc.setScreen(null);
                next(now);
            }
            case 12 -> {
                if (el < 800) return;
                DevVisualTest.shot(mc, "devui_hud_small");
                say("готово");
                step = 99;
            }
            default -> {
            }
        }
    }

    private static ctr.Shaytan.screens.dropdown.ClickGUI gui() {
        return (ctr.Shaytan.screens.dropdown.ClickGUI) MinecraftClient.getInstance().currentScreen;
    }

    private static void next(long now) {
        step++;
        t0 = now;
    }

    private static void say(String s) {
        System.out.println("[DevUi] " + s);
    }
}
