package ctr.Shaytan.modules.render;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.PanelStyle;
import ctr.Shaytan.util.render.RenderUtil;

@FunctionAnnotation(name = "Hotbar", desc = "Кастомный хотбар в стиле клиента", type = Type.Render, keywords = {"хотбар", "hotbar", "панель"})
public class Hotbar extends Function {

    private final ModeSetting style = new ModeSetting("Стиль", PanelStyle.GLASS, PanelStyle.GLASS, PanelStyle.DARK, PanelStyle.THEME);
    private final SliderSetting opacity = new SliderSetting("Плотность", 80f, 0f, 100f, 5f);
    private final SliderSetting rounding = new SliderSetting("Закругление", 8f, 0f, 11f, 1f);
    private final SliderSetting spacing = new SliderSetting("Отступ слотов", 1f, 0f, 4f, 1f);
    private final BooleanSetting blur = new BooleanSetting("Размытие", true);
    private final BooleanSetting shadow = new BooleanSetting("Тень", true);
    private final BooleanSetting slots = new BooleanSetting("Ячейки слотов", true);
    private final BooleanSetting smooth = new BooleanSetting("Плавный выбор", true);
    private final BooleanSetting themeSelect = new BooleanSetting("Выделение цветом темы", true);
    private final BooleanSetting numbers = new BooleanSetting("Номера слотов", false);
    private final BooleanSetting offhand = new BooleanSetting("Вторая рука", true);

    /** На сколько наш хотбар выше ванильного (22 px): на столько поднимаются сердца, опыт и подпись предмета. */
    public static final int LIFT = 7;

    private float selectAnim = -1f;
    private long lastFrame = 0L;

    public Hotbar() {
        // вид — общий для всего HUD (стекло и плотность — в настройках HUD)
        addSettings(spacing, slots, smooth, numbers, offhand);
    }

    @Override
    public void onEvent(Event event) {
        // Отрисовка вызывается из MixinInGameHud вместо ванильного хотбара
    }

    public void render(DrawContext ctx, RenderTickCounter tickCounter) {
        if (!(mc.getCameraEntity() instanceof PlayerEntity player)) return;

        int sw = ctx.getScaledWindowWidth();
        int sh = ctx.getScaledWindowHeight();

        // поля вокруг слотов = 4: выделение (радиус 5) и предметы целиком внутри панели,
        // а радиус панели 9 = 5 + 4 — углы выделения концентричны углам панели
        int slot = 20;
        int pad = 4;
        int gap = spacing.get().intValue();
        int barW = 9 * slot + 8 * gap + pad * 2;
        int barH = slot + pad * 2;
        int x = sw / 2 - barW / 2;
        int y = sh - barH - 1;

        float r = ctr.Shaytan.util.render.HudStyle.RADIUS;

        // Сначала сбрасываем то, что игра уже накопила, чтобы панель оказалась под предметами
        ctx.draw();
        MatrixStack m = ctx.getMatrices();

        ctr.Shaytan.util.render.HudStyle.panel(m, x, y, barW, barH, 1f);

        if (slots.get()) {
            for (int i = 0; i < 9; i++) {
                ctr.Shaytan.util.render.HudStyle.slot(m, x + pad + 1 + i * (slot + gap), y + pad + 1, 18);
            }
        }

        // Плавно скользящее выделение выбранного слота
        long now = System.nanoTime();
        float dt = lastFrame == 0L ? 0.016f : Math.min(0.1f, (now - lastFrame) / 1_000_000_000f);
        lastFrame = now;
        int selected = player.getInventory().selectedSlot;
        if (selectAnim < 0f || !smooth.get()) {
            selectAnim = selected;
        } else {
            selectAnim += (selected - selectAnim) * (1f - (float) Math.exp(-22f * dt));
            if (Math.abs(selected - selectAnim) < 0.004f) selectAnim = selected;
        }

        float selX = x + pad + selectAnim * (slot + gap);
        float selR = 5f;
        int c1 = ColorUtil.interpolateColor(ColorUtil.getColorStyle(30) | 0xFF000000, 0xFFFFFFFF, 0.35f);
        // выбранный слот: мягкая светлая плитка и тонкая кромка цвета темы — как подсветка в остальном HUD
        RenderUtil.drawRoundedRect(m, selX, y + pad, 20, 20, selR, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f));
        RenderUtil.drawRoundedBorder(m, selX, y + pad, 20, 20, selR, 0.25f, ColorUtil.applyAlpha(c1, 0.85f));

        // Предметы
        int seed = 1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().main.get(i);
            if (stack.isEmpty()) continue;
            int ix = x + pad + 2 + i * (slot + gap);
            int iy = y + pad + 2;
            ctx.drawItem(player, stack, ix, iy, seed++);
            ctx.drawStackOverlay(mc.textRenderer, stack, ix, iy);
        }

        // Номера слотов — поверх предметов и выделения
        if (numbers.get() && FontUtils.sf_medium[10] != null) {
            ctx.draw();
            m.push();
            m.translate(0, 0, 400);
            for (int i = 0; i < 9; i++) {
                float nx = x + pad + 1.5f + i * (slot + gap);
                float ny = y + pad + 1.5f;
                String n = String.valueOf(i + 1);
                float nw = FontUtils.sf_medium[10].getWidth(n);
                // подложка-капсула под цифрой (сглаженная), выбранный слот — цвет темы
                float bw = Math.max(7f, nw + 3.5f);
                RenderUtil.drawRoundedRect(m, nx, ny, bw, 7f, 3.5f, i == selected ? ColorUtil.applyAlpha(c1, 0.55f) : ColorUtil.applyAlpha(0xFF000000, 0.45f));
                FontUtils.sf_medium[10].drawLeftAligned(m, n, nx + (bw - nw) / 2f, ny + 0.5f, ColorUtil.applyAlpha(0xFFFFFFFF, i == selected ? 1f : 0.75f));
            }
            m.pop();
        }

        // Вторая рука — отдельная ячейка сбоку
        ItemStack off = player.getOffHandStack();
        if (offhand.get() && !off.isEmpty()) {
            boolean left = player.getMainArm().getOpposite() == Arm.LEFT;
            int ox = left ? x - barH - 6 : x + barW + 6;
            ctx.draw();
            ctr.Shaytan.util.render.HudStyle.panel(m, ox, y, barH, barH, 1f);
            ctx.drawItem(player, off, ox + pad + 2, y + pad + 2, seed);
            ctx.drawStackOverlay(mc.textRenderer, off, ox + pad + 2, y + pad + 2);
        }
    }
}
