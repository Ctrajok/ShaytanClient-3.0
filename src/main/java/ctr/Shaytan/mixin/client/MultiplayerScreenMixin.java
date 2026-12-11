package ctr.Shaytan.mixin.client;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.util.render.RenderUtil;

import java.awt.*;
import java.lang.reflect.Constructor;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.manager.proxyManager.GuiProxy;
import ctr.Shaytan.manager.proxyManager.Proxy;
import ctr.Shaytan.manager.proxyManager.ProxyManager;
import ctr.Shaytan.mixin.iface.ScreenAccessor;
import ctr.Shaytan.modules.misc.ServerRPSpoff;

@Mixin(MultiplayerScreen.class)
public class MultiplayerScreenMixin {

    @Inject(method = "init()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screen/multiplayer/MultiplayerScreen;updateButtonActivationStates()V"))
    public void multiplayerGuiOpen(CallbackInfo ci) {
        // Кнопку смены аккаунта IAS добавляет сам мод уже после init — просто выключаем её в его конфиге
        try {
            ru.vidtu.ias.config.IASConfig.serversButton = false;
            ru.vidtu.ias.config.IASConfig.titleButton = false;
        } catch (Throwable ignored) {
        }
        ProxyManager pm = Manager.PROXY_MANAGER;
        String playerName = pm.mc.getSession().getUsername();

        if (!playerName.equals(pm.lastPlayerName)) {
            pm.lastPlayerName = playerName;
            pm.proxy = pm.accounts.getOrDefault(playerName, pm.accounts.getOrDefault("", new Proxy()));
        }

        MultiplayerScreen screen = (MultiplayerScreen) (Object) this;
        pm.proxyMenuButton = ButtonWidget.builder(Text.literal("Прокси: " + proxyLabel(pm.getLastUsedProxyIp())), b -> pm.mc.setScreen(new GuiProxy(screen)))
                .dimensions(8, screen.height - 28, 110, 20).build();

        ButtonWidget viaVersionButton = ButtonWidget.builder(Text.literal("Версия"), b -> {
                    try {
                        Screen parent = screen;

                        // Новый способ: напрямую открыть меню выбора версии ViaFabricPlus
                        try {
                            Class<?> protoClass = Class.forName("com.viaversion.viafabricplus.screen.impl.ProtocolSelectionScreen");
                            java.lang.reflect.Field instanceField = protoClass.getDeclaredField("INSTANCE");
                            Object instance = instanceField.get(null);
                            java.lang.reflect.Method openMethod = protoClass.getMethod("open", Screen.class);
                            openMethod.invoke(instance, parent);
                            return;
                        } catch (Throwable ignored) {
                        }

                        Screen viaScreen = null;

                        try {
                            Class<?> clazz = Class.forName("com.viaversion.viafabricplus.screen.VFPScreen");
                            viaScreen = createViaScreen(clazz, parent);
                        } catch (Throwable ignored) {
                        }

                        if (viaScreen == null) {
                            try {
                                Class<?> clazz = Class.forName("com.github.creeper123123321.viafabric.gui.ViaConfigScreen");
                                viaScreen = createViaScreen(clazz, parent);
                            } catch (Throwable ignored) {
                            }
                        }

                        if (viaScreen == null) {
                            try {
                                Class<?> clazz = Class.forName("com.github.creeper123123321.viafabric.gui.VRConfigScreen");
                                viaScreen = createViaScreen(clazz, parent);
                            } catch (Throwable ignored) {
                            }
                        }

                        if (viaScreen != null) {
                            MinecraftClient.getInstance().setScreen(viaScreen);
                        }
                    } catch (Throwable ignored) {
                    }
                })
                .dimensions(8, screen.height - 52, 110, 20).build();

        // Кнопка BypassResourcePack (RP: ON/OFF) в правом верхнем углу
        ServerRPSpoff rpSpoff = Manager.FUNCTION_MANAGER.serverRPSpoff;
        ButtonWidget bypassRpButton = ButtonWidget.builder(rpText(rpSpoff.isState()), b -> {
                    rpSpoff.toggle();
                    b.setMessage(rpText(rpSpoff.isState()));
                })
                .dimensions(screen.width - 118, screen.height - 28, 110, 20).build();
        shaytan$versionButton = viaVersionButton;
        shaytan$rpButton = bypassRpButton;

        ScreenAccessor sa = (ScreenAccessor) screen;
        sa.getDrawables().add(pm.proxyMenuButton);
        sa.getSelectables().add(pm.proxyMenuButton);
        sa.getChildren().add(pm.proxyMenuButton);

        sa.getDrawables().add(viaVersionButton);
        sa.getSelectables().add(viaVersionButton);
        sa.getChildren().add(viaVersionButton);

        sa.getDrawables().add(bypassRpButton);
        sa.getSelectables().add(bypassRpButton);
        sa.getChildren().add(bypassRpButton);
    }

    @org.spongepowered.asm.mixin.Unique
    private ButtonWidget shaytan$versionButton;
    @org.spongepowered.asm.mixin.Unique
    private ButtonWidget shaytan$rpButton;

    @org.spongepowered.asm.mixin.Unique
    private static Text rpText(boolean on) {
        return Text.literal("RP-спуф: " + (on ? "вкл" : "выкл"));
    }

    @org.spongepowered.asm.mixin.Unique
    private static String proxyLabel(String ip) {
        return ip == null || ip.isEmpty() || ip.equalsIgnoreCase("none") ? "нет" : ip;
    }

    @Inject(method = "init()V", at = @At("TAIL"))
    private void removeViaFabricPlusButton(CallbackInfo ci) {
        MultiplayerScreen screen = (MultiplayerScreen) (Object) this;
        ScreenAccessor sa = (ScreenAccessor) screen;

        // Кнопка In-Game Account Switcher дублирует пункт "Аккаунты" главного меню — убираем
        Set<Object> iasButtons = new HashSet<>();
        for (Object d : sa.getDrawables()) {
            if (d != null && d.getClass().getName().toLowerCase(Locale.ROOT).contains(".ias.")) iasButtons.add(d);
        }
        for (Object d : sa.getChildren()) {
            if (d != null && d.getClass().getName().toLowerCase(Locale.ROOT).contains(".ias.")) iasButtons.add(d);
        }
        if (!iasButtons.isEmpty()) {
            sa.getDrawables().removeIf(iasButtons::contains);
            sa.getChildren().removeIf(iasButtons::contains);
            sa.getSelectables().removeIf(iasButtons::contains);
        }

        // Наши кнопки — ровно на уровне рядов ванильных кнопок снизу
        int lower = -1, upper = -1;
        for (Object d : sa.getDrawables()) {
            if (!(d instanceof ButtonWidget b) || b == Manager.PROXY_MANAGER.proxyMenuButton || b == shaytan$versionButton || b == shaytan$rpButton) continue;
            if (b.getY() < screen.height - 70) continue;
            if (b.getY() > lower) lower = b.getY();
        }
        for (Object d : sa.getDrawables()) {
            if (!(d instanceof ButtonWidget b) || b == Manager.PROXY_MANAGER.proxyMenuButton || b == shaytan$versionButton || b == shaytan$rpButton) continue;
            if (b.getY() < screen.height - 70 || b.getY() >= lower) continue;
            if (b.getY() > upper) upper = b.getY();
        }
        if (lower > 0) {
            if (upper < 0) upper = lower - 24;
            if (Manager.PROXY_MANAGER.proxyMenuButton != null) Manager.PROXY_MANAGER.proxyMenuButton.setY(lower);
            if (shaytan$versionButton != null) shaytan$versionButton.setY(upper);
            if (shaytan$rpButton != null) shaytan$rpButton.setY(lower);
        }

        Set<Object> removedButtons = new HashSet<>();
        sa.getDrawables().removeIf(d -> {
            if (!(d instanceof ButtonWidget b)) return false;
            if (b.getMessage() != null) {
                String msg = b.getMessage().getString().toLowerCase(Locale.ROOT);
                if (msg.contains("viafabricplus") || msg.contains("via fabric plus")) {
                    removedButtons.add(b);
                    return true;
                }
            }
            return false;
        });

        if (!removedButtons.isEmpty()) {
            sa.getChildren().removeIf(removedButtons::contains);
            sa.getSelectables().removeIf(removedButtons::contains);
        }
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void renderBypassRpIcon(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        MultiplayerScreen screen = (MultiplayerScreen) (Object) this;
        ServerRPSpoff rpSpoff = Manager.FUNCTION_MANAGER.serverRPSpoff;

        ScreenAccessor sa = (ScreenAccessor) screen;
        Set<Object> removedButtons = new HashSet<>();
        sa.getDrawables().removeIf(d -> {
            if (!(d instanceof ButtonWidget b)) return false;
            if (b.getMessage() != null) {
                String msg = b.getMessage().getString().toLowerCase(Locale.ROOT);
                if (msg.contains("viafabricplus") || msg.contains("via fabric plus")) {
                    removedButtons.add(b);
                    return true;
                }
            }
            return false;
        });

        if (!removedButtons.isEmpty()) {
            sa.getChildren().removeIf(removedButtons::contains);
            sa.getSelectables().removeIf(removedButtons::contains);
        }

        // цветная точка-индикатор состояния RP-спуфа
        if (shaytan$rpButton != null && ctr.Shaytan.screens.mainmenu.MenuStyle.ready()) {
            int col = rpSpoff.isState() ? 0xFF4ADE80 : 0xFFFF6B6B;
            float dx = shaytan$rpButton.getX() + 8f;
            float dy = shaytan$rpButton.getY() + shaytan$rpButton.getHeight() / 2f - 2f;
            RenderUtil.drawGlow(context.getMatrices(), dx, dy, 4f, 4f, 2f, 3f, ctr.Shaytan.util.color.ColorUtil.applyAlpha(col, 0.5f), ctr.Shaytan.util.color.ColorUtil.applyAlpha(col, 0.5f));
            RenderUtil.drawRoundedRect(context.getMatrices(), dx, dy, 4f, 4f, 2f, col);
        }
    }

    private static Screen createViaScreen(Class<?> clazz, Screen parent) {
        try {
            Constructor<?>[] constructors = clazz.getDeclaredConstructors();
            for (Constructor<?> c : constructors) {
                try {
                    c.setAccessible(true);
                    Class<?>[] types = c.getParameterTypes();
                    Object[] args = new Object[types.length];
                    for (int i = 0; i < types.length; i++) {
                        Class<?> t = types[i];
                        if (Screen.class.isAssignableFrom(t)) {
                            args[i] = parent;
                        } else if (t == MinecraftClient.class) {
                            args[i] = MinecraftClient.getInstance();
                        } else if (t == boolean.class || t == Boolean.class) {
                            args[i] = false;
                        } else if (t == int.class || t == Integer.class
                                || t == long.class || t == Long.class
                                || t == float.class || t == Float.class
                                || t == double.class || t == Double.class) {
                            args[i] = 0;
                        } else if (t == String.class) {
                            args[i] = "";
                        } else {
                            args[i] = null;
                        }
                    }
                    Object instance = c.newInstance(args);
                    if (instance instanceof Screen s) {
                        return s;
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
