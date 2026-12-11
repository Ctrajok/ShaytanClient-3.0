package ctr.Shaytan.modules.render;

import com.mojang.blaze3d.systems.RenderSystem;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.EventUpdate;
import ctr.Shaytan.events.impl.player.EventAttack;
import ctr.Shaytan.mixin.iface.OverlayTextureAccessor;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ColorSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import org.lwjgl.opengl.GL13;

/**
 * Свой цвет вспышки урона на модельке (вместо ванильного красного).
 *
 * Как устроено: вспышка урона — это строка в маленькой текстуре OverlayTexture (16×16): строки 0–7 красные,
 * ваниль берёт строку 3. Мы перекрашиваем свободную строку {@link #ROW} в выбранный цвет, а для нужных
 * сущностей подменяем номер строки (MixinLivingEntityRenderer.getOverlay). Шейдер сущностей сам смешивает
 * цвет модели с цветом строки — так что красится именно моделька (и броня), как ванильная вспышка.
 */
@FunctionAnnotation(name = "HitColor", desc = "Свой цвет вспышки урона на модельке игрока/моба", type = Type.Render,
        keywords = {"урон", "hurt", "damage", "цвет удара", "вспышка", "hit color", "красный"})
public class HitColor extends Function {
    /** Строка OverlayTexture, которую красим (ванильные вспышки её не используют). */
    public static final int ROW = 6;
    private static HitColor instance;

    private final ModeSetting who = new ModeSetting("Кого красить", "Игроки", "Игроки", "Моя цель", "Все существа");
    private final BooleanSetting self = new BooleanSetting("И себя", false, "Вспышка на тебе (в F5) тоже своего цвета");
    private final ModeSetting colorMode = new ModeSetting("Цвет", "Свой", "Свой", "Тема", "Радуга");
    private final ColorSetting color = new ColorSetting("Цвет урона", 0xFF8A5CFF, () -> colorMode.is("Свой"));
    private final SliderSetting strength = new SliderSetting("Сила цвета", 0.55f, 0.1f, 0.95f, 0.05f);

    private int targetId = -1;
    private long targetMs = 0L;
    private int uploadedArgb = 0, ticks = 0;

    public HitColor() {
        instance = this;
        addSettings(who, self, colorMode, color, strength);
    }

    /** Красить ли вспышку урона этой сущности своим цветом. */
    public static boolean applies(LivingEntity e) {
        HitColor h = instance;
        if (h == null || !h.state || e == null || mc.player == null) return false;
        if (e == mc.player) return h.self.get();
        if (h.who.is("Все существа")) return true;
        if (h.who.is("Игроки")) return e instanceof PlayerEntity;
        return e.getId() == h.targetId && System.currentTimeMillis() - h.targetMs < 15_000L;
    }

    @Override
    protected void onEnable() {
        uploadedArgb = 0;
        super.onEnable();
    }

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventAttack e && e.getAttacker() == mc.player && e.getTarget() instanceof LivingEntity t) {
            targetId = t.getId();
            targetMs = System.currentTimeMillis();
        }
        if (event instanceof EventUpdate) {
            int rgb = switch (colorMode.get()) {
                case "Тема" -> ColorUtil.getColorStyle(0);
                case "Радуга" -> java.awt.Color.HSBtoRGB((System.currentTimeMillis() % 3000L) / 3000f, 0.75f, 1f);
                default -> color.get();
            };
            // в шейдере: итог = mix(цвет_вспышки, цвет_модели, альфа) — чем меньше альфа, тем сильнее наш цвет
            int a = Math.round(255f * (1f - strength.get().floatValue()));
            int argb = (a << 24) | (rgb & 0xFFFFFF);
            // раз в 2 секунды — заново (текстуру могли пересоздать при перезагрузке ресурсов)
            if (argb != uploadedArgb || ++ticks % 40 == 0) upload(argb);
        }
    }

    private void upload(int argb) {
        if (mc.gameRenderer == null) return;
        try {
            NativeImageBackedTexture tex = ((OverlayTextureAccessor) mc.gameRenderer.getOverlayTexture()).shaytan$getTexture();
            NativeImage img = tex.getImage();
            if (img == null) return;
            for (int u = 0; u < 16; u++) img.setColorArgb(u, ROW, argb);
            // как в конструкторе OverlayTexture: эта текстура живёт на втором текстурном блоке
            RenderSystem.activeTexture(GL13.GL_TEXTURE1);
            tex.upload();
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            uploadedArgb = argb;
        } catch (Throwable ignored) {
        }
    }
}
