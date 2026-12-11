package ctr.Shaytan.modules.render;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.ContainerComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.entity.Entity;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.*;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.MathHelper;
import org.joml.Vector3d;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.MultiSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventRender2D;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderAddon;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.render.providers.ResourceProvider;
import ctr.Shaytan.util.vector.VectorUtil;

import java.awt.*;
import java.util.*;
import java.util.List;

@FunctionAnnotation(name = "NameTags", desc = "Нейм таги", type = Type.Render)
public class NameTags extends Function {

    public final MultiSetting tags = new MultiSetting("Энтити", Arrays.asList("Игроки"), new String[]{"Игроки", "Предметы на земле"});
    private final BooleanSetting armorRender = new BooleanSetting("Показывать предметы", true, () -> tags.get("Игроки"));
    private final BooleanSetting effectRender = new BooleanSetting("Показывать эффекты", true, () -> tags.get("Игроки"));
    private final BooleanSetting enchantRender = new BooleanSetting("Показывать чары", true, () -> tags.get("Игроки"));
    private final BooleanSetting sphereRender = new BooleanSetting("Показывать Шары/Талисманы", true, () -> tags.get("Игроки"));
    public final BooleanSetting itemDistance = new BooleanSetting("Метры у предметов", true, () -> tags.get("Предметы на земле"));
    private final BooleanSetting shulkerCheck = new BooleanSetting("Показывать содержимое шалкеров", true, () -> tags.get("Предметы на земле"));
    private final SliderSetting itemScale = new SliderSetting("Размер текста предметов", 1.0f, 0.6f, 1.4f, 0.05f, () -> tags.get("Предметы на земле"));
    private final BooleanSetting itemBackground = new BooleanSetting("Фон предметов", true, () -> tags.get("Предметы на земле"));
    private final ModeSetting itemColor = new ModeSetting("Цвет предметов", "HUD", "HUD", "Белый");
    private final ModeSetting position = new ModeSetting(() -> tags.get("Игроки"), "Положение", "Сверху", "Сверху", "Справа", "Слева");
    private final BooleanSetting healthBar = new BooleanSetting("Полоска здоровья", true, () -> tags.get("Игроки"));
    private final BooleanSetting distance = new BooleanSetting("Дистанция", true, () -> tags.get("Игроки"));
    private final SliderSetting scale = new SliderSetting("Размер", 1.0f, 0.7f, 1.5f, 0.05f, () -> tags.get("Игроки"));
    private static final int BG_COLOR = new Color(30, 30, 30, 150).getRGB();
    private final Vector3d screenPos = new Vector3d();
    private final ArrayList<ItemStack> tmpStacks = new ArrayList<>(8);
    private final ArrayList<ItemStack> tmpShulkerStacks = new ArrayList<>(27);

    public NameTags() {
        addSettings(tags, position, healthBar, distance, scale, armorRender, effectRender, enchantRender, sphereRender, shulkerCheck, itemDistance, itemScale, itemBackground, itemColor);
    }

    @Override
    public void onEvent(Event event) {
        if (event instanceof EventRender2D e) {
            if (tags.get("Игроки")) renderPlayers(e);
            if (tags.get("Предметы на земле")) renderItems(e);
        }
    }

    // ===================================================================== игроки

    private final Map<Integer, float[]> anim = new HashMap<>(); // id → {hp, alpha, hurt}
    private long ntLastNanos = 0L;

    private void renderPlayers(EventRender2D e) {
        final int screenW = mc.getWindow().getScaledWidth();
        final int screenH = mc.getWindow().getScaledHeight();
        final float tickDelta = e.getDeltatick().getTickDelta(true);
        long now = System.nanoTime();
        float dt = ntLastNanos == 0L ? 0.016f : Math.min(0.1f, (now - ntLastNanos) / 1e9f);
        ntLastNanos = now;
        Set<Integer> seen = new HashSet<>();

        for (PlayerEntity player : Manager.SYNC_MANAGER.getPlayers()) {
            if (player == null || (player instanceof ClientPlayerEntity && mc.options.getPerspective().isFirstPerson())) continue;
            double wx = player.lastRenderX + (player.getX() - player.lastRenderX) * tickDelta;
            double wy = player.lastRenderY + (player.getY() - player.lastRenderY) * tickDelta;
            double wz = player.lastRenderZ + (player.getZ() - player.lastRenderZ) * tickDelta;

            // экранные точки макушки и ног — по ним считаем рост игрока на экране
            Vector3d head = new Vector3d(), feet = new Vector3d();
            VectorUtil.toScreen(wx, wy + player.getHeight() + 0.25, wz, head);
            VectorUtil.toScreen(wx, wy, wz, feet);
            if (head.z < 0 || head.z > 1 || head.x < -200 || head.x > screenW + 200 || head.y < -100 || head.y > screenH + 100) continue;
            float bodyH = (float) Math.max(10, feet.y - head.y);

            seen.add(player.getId());
            float[] a = anim.computeIfAbsent(player.getId(), k -> new float[]{player.getHealth(), 0f, 0f});
            float k = Math.min(1f, dt * 10f);
            a[0] += (player.getHealth() - a[0]) * k;
            a[1] += (1f - a[1]) * Math.min(1f, dt * 6f);
            a[2] = player.hurtTime > 0 ? 1f : Math.max(0f, a[2] - dt * 3f);
            drawPlayerCard(e, player, (float) head.x, (float) head.y, bodyH, a);
        }
        anim.keySet().removeIf(id -> !seen.contains(id));
    }

    private void drawPlayerCard(EventRender2D e, PlayerEntity player, float hx, float hy, float bodyH, float[] a) {
        MatrixStack m = e.getMatrixStack();
        DrawContext ctx = e.getDrawContext();
        float alpha = a[1];
        float sc = scale.get().floatValue();

        boolean friend = Manager.FRIEND_MANAGER.isFriend(player.getName().getString());
        String name = Manager.FUNCTION_MANAGER.nameProtect.getProtectedName(player.getGameProfile().getName());
        Text prefix = player.getScoreboardTeam() != null ? player.getScoreboardTeam().getPrefix() : Text.empty();
        float max = Math.max(1f, player.getMaxHealth());
        float abs = player.getAbsorptionAmount();
        float hp = a[0];
        float pct = MathHelper.clamp(hp / max, 0f, 1f);
        int hpColor = ColorUtil.interpolateColor(0xFFFF4D4D, 0xFF5CFF8A, pct) | 0xFF000000;
        int accent = friend ? 0xFF5CFF8A : ColorUtil.getColorStyle(30) | 0xFF000000;

        var nameFont = FontUtils.sf_medium[13];
        var small = FontUtils.sf_medium[10];
        if (nameFont == null || small == null) return;
        String hpStr = (hp + abs >= 1000 ? "?" : String.format(Locale.ROOT, abs > 0 ? "%.0f" : "%.1f", hp + abs).replace(".0", ""));
        String dist = distance.get() ? (int) mc.player.distanceTo(player) + "м" : "";
        float prefixW = mc.textRenderer.getWidth(prefix) * 0.7f;
        float badgeW = friend ? 9f : 0f;
        float nameW = nameFont.getWidth(name);
        float hpW = nameFont.getWidth(hpStr);
        float distW = dist.isEmpty() ? 0 : small.getWidth(dist) + 5;
        float padX = 5f, w = padX + badgeW + prefixW + nameW + 6 + hpW + distW + padX;
        float h = healthBar.get() ? 17f : 13f;

        // где карточка: над головой или сбоку от игрока
        float x, y;
        boolean side = !position.is("Сверху");
        if (position.is("Справа")) {
            x = hx + bodyH * 0.28f + 6;
            y = hy + 2;
        } else if (position.is("Слева")) {
            x = hx - bodyH * 0.28f - 6 - w * sc;
            y = hy + 2;
        } else {
            x = hx - w * sc / 2f;
            y = hy - h * sc - 2;
        }

        m.push();
        m.translate(x, y, 0);
        m.scale(sc, sc, 1f);
        // появление: лёгкий подъём + проявление
        m.translate(0, (1f - alpha) * 4f, 0);

        // карточка
        int bg = ColorUtil.applyAlpha(0xFF0D0E13, 0.78f * alpha);
        RenderUtil.drawShadow(m, 0, 1, w, h, 4, 6f, ColorUtil.applyAlpha(0xFF000000, 0.35f * alpha));
        RenderUtil.drawRoundedRect(m, 0, 0, w, h, 4, bg);
        RenderUtil.rectRGB(m, 0, 0, w, h, 4, ColorUtil.applyAlpha(accent, 0.10f * alpha), ColorUtil.applyAlpha(accent, 0.0f),
                ColorUtil.applyAlpha(accent, 0.0f), ColorUtil.applyAlpha(accent, 0.05f * alpha));
        int border = a[2] > 0.01f ? ColorUtil.interpolateColor(ColorUtil.applyAlpha(0xFFFFFFFF, 0.12f), 0xFFFF4040, a[2]) : ColorUtil.applyAlpha(0xFFFFFFFF, 0.12f);
        RenderUtil.drawRoundedBorder(m, 0, 0, w, h, 4, 0.3f, ColorUtil.applyAlpha(border, alpha));
        // цветная полоска слева
        RenderUtil.drawRoundedRect(m, 1.2f, 3, 1.4f, h - 6, 0.7f, ColorUtil.applyAlpha(accent, alpha));

        float tx = padX;
        float ty = 3.2f;
        if (friend) {
            RenderUtil.drawRoundedRect(m, tx, ty + 0.2f, 7, 7, 2, ColorUtil.applyAlpha(0xFF5CFF8A, 0.85f * alpha));
            small.drawLeftAligned(m, "F", tx + (7 - small.getWidth("F")) / 2f, ty + 1.2f, ColorUtil.applyAlpha(0xFF0D0E13, alpha));
            tx += badgeW;
        }
        if (prefixW > 0) {
            m.push();
            m.translate(tx, ty + 1f, 0);
            m.scale(0.7f, 0.7f, 1f);
            ctx.drawText(mc.textRenderer, prefix, 0, 0, ColorUtil.applyAlpha(0xFFFFFFFF, alpha), false);
            m.pop();
            tx += prefixW;
        }
        nameFont.drawLeftAligned(m, name, tx, ty, ColorUtil.applyAlpha(friend ? 0xFFB9FFCF : 0xFFFFFFFF, alpha));
        tx += nameW + 6;
        nameFont.drawLeftAligned(m, hpStr, tx, ty, ColorUtil.applyAlpha(abs > 0 ? 0xFFFFD34D : hpColor, alpha));
        tx += hpW;
        if (!dist.isEmpty()) small.drawLeftAligned(m, dist, tx + 5, ty + 1.5f, ColorUtil.applyAlpha(0xFF9AA0AE, alpha));

        if (healthBar.get()) {
            float bx = padX, by = h - 4.2f, bw = w - padX * 2, bh = 2f;
            RenderUtil.drawRoundedRect(m, bx, by, bw, bh, 1, ColorUtil.applyAlpha(0xFF000000, 0.5f * alpha));
            if (pct > 0.005f) {
                RenderUtil.rectRGB(m, bx, by, Math.max(bh, bw * pct), bh, 1,
                        ColorUtil.applyAlpha(ColorUtil.interpolateColor(hpColor, 0xFF000000, 0.25f) | 0xFF000000, alpha), ColorUtil.applyAlpha(hpColor, alpha),
                        ColorUtil.applyAlpha(hpColor, alpha), ColorUtil.applyAlpha(ColorUtil.interpolateColor(hpColor, 0xFF000000, 0.25f) | 0xFF000000, alpha));
            }
            if (abs > 0) {
                float ap = MathHelper.clamp(abs / max, 0f, 1f);
                RenderUtil.drawRoundedRect(m, bx, by - 0.2f, Math.max(bh, bw * ap), 1.2f, 0.6f, ColorUtil.applyAlpha(0xFFFFD34D, alpha));
            }
        }

        // талисман/шар в левой руке — подпись под карточкой
        float below = h + 2;
        if (sphereRender.get()) {
            ItemStack off = player.getOffHandStack();
            if (!off.isEmpty() && (off.getItem() == Items.TOTEM_OF_UNDYING || off.getItem() instanceof PlayerHeadItem) && off.getCustomName() != null) {
                Text t = off.getCustomName();
                float tw = mc.textRenderer.getWidth(t) * 0.65f + 8;
                RenderUtil.drawRoundedRect(m, (w - tw) / 2f, below, tw, 8, 3, ColorUtil.applyAlpha(0xFF0D0E13, 0.7f * alpha));
                m.push();
                m.translate((w - tw) / 2f + 4, below + 1.6f, 0);
                m.scale(0.65f, 0.65f, 1f);
                ctx.drawText(mc.textRenderer, t, 0, 0, ColorUtil.applyAlpha(0xFFFFFFFF, alpha), false);
                m.pop();
                below += 10;
            }
        }
        if (effectRender.get()) below = drawEffects(m, player, w, below, alpha, small);
        m.pop();

        // предметы: над карточкой (или под ней, если карточка сбоку)
        if (armorRender.get()) {
            float iy = side ? y + below * sc + 1 : y - 2;
            drawPlayerItems(e, player, x + w * sc / 2f, iy, side, alpha);
        }
    }

    private float drawEffects(MatrixStack m, PlayerEntity player, float w, float y, float alpha, ctr.Shaytan.manager.fontManager.RenderFonts f) {
        for (StatusEffectInstance effect : player.getStatusEffects()) {
            String name = I18n.translate(effect.getEffectType().value().getTranslationKey());
            int lvl = effect.getAmplifier() + 1;
            int sec = effect.getDuration() / 20;
            String text = name + (lvl > 1 ? " " + roman(lvl) : "") + "  " + (effect.isInfinite() ? "∞" : sec / 60 + ":" + String.format("%02d", sec % 60));
            int c = effect.getEffectType().value().getColor() | 0xFF000000;
            float tw = f.getWidth(text) + 10;
            float ex = (w - tw) / 2f;
            RenderUtil.drawRoundedRect(m, ex, y, tw, 8.5f, 3, ColorUtil.applyAlpha(0xFF0D0E13, 0.7f * alpha));
            RenderUtil.drawRoundedRect(m, ex + 2.5f, y + 2.75f, 3, 3, 1.5f, ColorUtil.applyAlpha(c, alpha));
            f.drawLeftAligned(m, text, ex + 7.5f, y + 1.6f, ColorUtil.applyAlpha(effect.getEffectType().value().isBeneficial() ? 0xFFE6E8EE : 0xFFFF9A9A, alpha));
            y += 10;
        }
        return y;
    }

    private static String roman(int n) {
        return switch (n) {
            case 1 -> "I"; case 2 -> "II"; case 3 -> "III"; case 4 -> "IV"; case 5 -> "V";
            case 6 -> "VI"; case 7 -> "VII"; case 8 -> "VIII"; case 9 -> "IX"; case 10 -> "X";
            default -> String.valueOf(n);
        };
    }

    private static final Set<String> IMPORTANT_ENCHANTS = Set.of(
            "Protection", "Защита", "Unbreaking", "Прочность", "Looting", "Добыча", "Fortune", "Удача",
            "Efficiency", "Эффективность", "Power", "Сила", "Feather Falling", "Невесомость", "Thorns", "Шипы",
            "Silk Touch", "Шёлковое касание", "Respiration", "Подводное дыхание", "Mending", "Починка",
            "Knockback", "Отдача", "Curse of Vanishing", "Проклятие утраты", "Sharpness", "Острота",
            "Fire Aspect", "Заговор огня", "Sweeping", "Разящий"
    );

    /**
     * Ряд предметов: у каждого слота своя колонка, чары — маленькими плашками над предметом
     * (ширина колонки фиксирована, поэтому подписи больше не налезают друг на друга),
     * под предметом — полоска прочности.
     */
    private void drawPlayerItems(EventRender2D e, PlayerEntity player, float cx, float bottomY, boolean below, float alpha) {
        tmpStacks.clear();
        tmpStacks.add(player.getMainHandStack());
        List<ItemStack> armor = new ArrayList<>();
        for (ItemStack s : player.getArmorItems()) armor.add(s);
        Collections.reverse(armor); // шлем → ботинки
        tmpStacks.addAll(armor);
        tmpStacks.add(player.getOffHandStack());
        tmpStacks.removeIf(st -> st.isEmpty() || st.getItem() instanceof AirBlockItem);
        if (tmpStacks.isEmpty()) return;

        float col = 18f;
        float startX = cx - tmpStacks.size() * col / 2f;
        var f = FontUtils.sf_medium[9];
        MatrixStack m = e.getMatrixStack();

        // высота самой высокой стопки чар — чтобы предметы стояли ровным рядом
        int maxLines = 0;
        List<List<String>> labels = new ArrayList<>();
        for (ItemStack stack : tmpStacks) {
            List<String> l = new ArrayList<>();
            if (enchantRender.get() && f != null) {
                for (Object2IntMap.Entry<RegistryEntry<Enchantment>> entry : stack.getEnchantments().getEnchantmentEntries()) {
                    String full = Enchantment.getName(entry.getKey(), entry.getIntValue()).getString();
                    boolean important = false;
                    for (String imp : IMPORTANT_ENCHANTS) if (full.contains(imp)) important = true;
                    if (important) l.add(getShortName(entry.getKey(), entry.getIntValue()));
                    if (l.size() >= 4) break;
                }
            }
            labels.add(l);
            maxLines = Math.max(maxLines, l.size());
        }
        float lineH = 7f;
        float itemY = below ? bottomY + maxLines * lineH + 1 : bottomY - 16 - 3;
        for (int i = 0; i < tmpStacks.size(); i++) {
            ItemStack stack = tmpStacks.get(i);
            float ix = startX + i * col;
            RenderUtil.drawRoundedRect(m, ix + 0.5f, itemY - 0.5f, col - 1, 17, 3, ColorUtil.applyAlpha(0xFF0D0E13, 0.55f * alpha));
            RenderAddon.renderItem(e.getDrawContext(), stack, ix + 1.5f, itemY, 0.9f, true);
            if (stack.isDamageable() && stack.getMaxDamage() > 0) {
                float d = 1f - stack.getDamage() / (float) stack.getMaxDamage();
                int dc = ColorUtil.interpolateColor(0xFFFF4D4D, 0xFF5CFF8A, d) | 0xFF000000;
                RenderUtil.drawRoundedRect(m, ix + 3, itemY + 15.2f, col - 6, 1.2f, 0.6f, ColorUtil.applyAlpha(0xFF000000, 0.6f * alpha));
                RenderUtil.drawRoundedRect(m, ix + 3, itemY + 15.2f, Math.max(1f, (col - 6) * d), 1.2f, 0.6f, ColorUtil.applyAlpha(dc, alpha));
            }
            List<String> l = labels.get(i);
            float ly = below ? itemY - 1 - l.size() * lineH : itemY - 2 - l.size() * lineH;
            for (String s : l) {
                float tw = f.getWidth(s);
                float sx = ix + (col - tw) / 2f;
                RenderUtil.drawRoundedRect(m, sx - 1.5f, ly, tw + 3, 6.4f, 2, ColorUtil.applyAlpha(0xFF0D0E13, 0.72f * alpha));
                f.drawLeftAligned(m, s, sx, ly + 0.9f, ColorUtil.applyAlpha(s.startsWith("Утр") || s.startsWith("Van") ? 0xFFFF7A7A : 0xFFE9D7FF, alpha));
                ly += lineH;
            }
        }
    }

    /**
     * Автоматическое сокращение чар
     */
    private String getShortName(RegistryEntry<Enchantment> enchantment, int level) {
        String full = Enchantment.getName(enchantment, level).getString();
        if (full == null) full = "";
        full = full.trim();
        full = full.replaceAll("\\s+[IVXLCDM]+$", "");
        full = full.replaceAll("\\s+\\d+$", "");
        full = full.trim();
        if (full.isEmpty()) {
            return level > 0 ? String.valueOf(level) : "";
        }

        String low = full.toLowerCase(Locale.ROOT);
        boolean hasCyr = low.chars().anyMatch(c -> (c >= 0x0410 && c <= 0x044F) || c == 0x0401 || c == 0x0451);
        if (hasCyr) {
            if (low.contains("защита")) return "Защ" + level;
            if (low.contains("прочност")) return "Прч" + level;
            if (low.contains("добыча")) return "Доб" + level;
            if (low.contains("удача")) return "Удч" + level;
            if (low.contains("эффектив")) return "Эфф" + level;
            if (low.contains("сила")) return "Сил" + level;
            if (low.contains("невесом")) return "Нев" + level;
            if (low.contains("шип")) return "Шип" + level;
            if (low.contains("шёлков") || low.contains("шелков")) return "Шёл" + level;
            if (low.contains("подводн")) return "Пдв" + level;
            if (low.contains("почин")) return "Поч" + level;
            if (low.contains("отдач")) return "Отд" + level;
            if (low.contains("утрат")) return "Утр" + level;
        } else {
            if (low.contains("protection")) return "Prot" + level;
            if (low.contains("unbreaking")) return "Unb" + level;
            if (low.contains("looting")) return "Loot" + level;
            if (low.contains("fortune")) return "Fort" + level;
            if (low.contains("efficiency")) return "Eff" + level;
            if (low.contains("power")) return "Pow" + level;
            if (low.contains("feather")) return "Fea" + level;
            if (low.contains("thorns")) return "Thor" + level;
            if (low.contains("silk")) return "Silk" + level;
            if (low.contains("respiration")) return "Resp" + level;
            if (low.contains("mending")) return "Mend" + level;
            if (low.contains("knockback")) return "Kb" + level;
            if (low.contains("vanishing")) return "Van" + level;
        }

        String[] words = full.split("\\s+");
        String shortName;
        if (words.length == 1) {
            shortName = words[0].substring(0, Math.min(3, words[0].length()));
        } else if (words.length == 2) {
            String w0 = words[0];
            String w1 = words[1];
            String p0 = w0.substring(0, Math.min(2, w0.length()));
            String p1 = w1.substring(0, Math.min(1, w1.length()));
            shortName = p0 + p1;
        } else {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < words.length && sb.length() < 3; i++) {
                String w = words[i];
                if (!w.isEmpty()) sb.append(w.charAt(0));
            }
            shortName = sb.toString();
        }

        if (shortName.isEmpty()) {
            return level > 0 ? String.valueOf(level) : "";
        }

        String head = shortName.substring(0, 1).toUpperCase(Locale.ROOT);
        String tail = shortName.length() > 1 ? shortName.substring(1).toLowerCase(Locale.ROOT) : "";
        return head + tail + level;
    }

    /** Подписывает ли NameTags предметы вместе с метрами (тогда ItemPhysic не рисует свою метку). */
    public boolean showsItemDistance() {
        return tags.get("Предметы на земле") && itemDistance.get();
    }

    private void renderItems(EventRender2D e) {
        final float tickDelta = e.getDeltatick().getTickDelta(true);
        final int screenW = mc.getWindow().getScaledWidth();
        final int screenH = mc.getWindow().getScaledHeight();
        int accent = ColorUtil.getColorStyle(0) | 0xFF000000;
        // цвет темы бывает тёмным — для текста высветляем, чтобы читалось на любом фоне
        int accentText = ColorUtil.interpolateColor(accent, 0xFFFFFFFF, 0.55f) | 0xFF000000;
        var font = FontUtils.sf_bold[15];
        if (font == null) return;

        for (Entity entity : Manager.SYNC_MANAGER.getEntities()) {
            if (!(entity instanceof ItemEntity itemEntity)) continue;

            ItemStack stack = itemEntity.getStack();
            // подобранный предмет ещё пару кадров летит к игроку, но стопка у него уже пустая — "Воздух"
            if (stack.isEmpty() || itemEntity.isRemoved()) continue;
            // лежащий предмет — подпись над поверхностью, без подскоков
            float rest = ctr.Shaytan.util.world.ItemRestTracker.restOffset(itemEntity, tickDelta);
            float restOff = Float.isNaN(rest) ? 0f : rest;

            double wx2 = entity.lastRenderX + (entity.getX() - entity.lastRenderX) * tickDelta;
            double wy2 = entity.lastRenderY + (entity.getY() - entity.lastRenderY) * tickDelta + 0.6f + restOff;
            double wz2 = entity.lastRenderZ + (entity.getZ() - entity.lastRenderZ) * tickDelta;
            VectorUtil.toScreen(wx2, wy2, wz2, screenPos);
            if (screenPos.z < 0 || screenPos.x < -100 || screenPos.x > screenW + 100 || screenPos.y < -100 || screenPos.y > screenH + 100) continue;
            float sx = (float) screenPos.x, sy = (float) screenPos.y;
            double dist = mc.player.getCameraPosVec(tickDelta).distanceTo(new net.minecraft.util.math.Vec3d(wx2, wy2 - 0.6f, wz2));

            // название белым, количество — цветом темы (высветленным), метры — светло-серым
            String name = itemEntity.getName().getString();
            int count = stack.getCount();
            String countStr = count > 1 ? " ×" + count : "";
            String distStr = itemDistance.get() ? "  " + (dist < 10 ? String.format(Locale.US, "%.1f", dist) : String.valueOf(Math.round(dist))) + "м" : "";

            float scale = itemScale.get().floatValue();
            float nw = font.getWidth(name), cw = font.getWidth(countStr), dw = font.getWidth(distStr);
            float textW = (nw + cw + dw) * scale;
            float textH = font.getHeight() * scale;
            float padX = 6f * scale, padY = 2.5f * scale;
            float bw = textW + padX * 2, bh = textH + padY * 2;
            float bx = sx - bw / 2f, by = sy;
            MatrixStack m = e.getDrawContext().getMatrices();
            float fade = (float) MathHelper.clamp(1.0 - (dist - 24.0) / 24.0, 0.35, 1.0);

            if (itemBackground.get()) {
                RenderUtil.drawRoundedRect(m, bx, by, bw, bh, bh / 2f, ColorUtil.applyAlpha(0xFF0B0B12, 0.62f * fade));
                RenderUtil.drawRoundedBorder(m, bx, by, bw, bh, bh / 2f, 0.3f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.10f * fade));
            }
            int nameColor = itemColor.is("HUD") ? ColorUtil.interpolateColor(accentText, 0xFFFFFFFF, 0.6f) | 0xFF000000 : 0xFFFFFFFF;
            m.push();
            m.translate(bx + padX, by + padY + 0.3f, 0);
            m.scale(scale, scale, 1f);
            font.drawLeftAligned(m, name, 0, 0, ColorUtil.applyAlpha(nameColor, fade));
            if (!countStr.isEmpty()) font.drawLeftAligned(m, countStr, nw, 0, ColorUtil.applyAlpha(accentText, fade));
            if (!distStr.isEmpty()) font.drawLeftAligned(m, distStr, nw + cw, 0, ColorUtil.applyAlpha(0xFFB9BCC6, 0.9f * fade));
            m.pop();

            // содержимое шалкера — стеклянное окошко ровно по центру над подписью
            if (shulkerCheck.get() && stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof ShulkerBoxBlock box && dist < 16) {
                renderShulkerAbove(e.getDrawContext(), sx, by - 4f, stack, box.getColor(), fade);
            }
        }
    }

    public boolean renderShulkerToolTip(DrawContext context, int offsetX, int offsetY, ItemStack stack) {
        return renderShulkerAbove(context, offsetX, offsetY, stack, null, 1f);
    }

    /** Окошко 9×3 с содержимым шалкера: низ окна по центру точки (cx, bottom). */
    private boolean renderShulkerAbove(DrawContext context, float cx, float bottom, ItemStack stack, net.minecraft.util.DyeColor color, float fade) {
        ContainerComponent comp = stack.get(DataComponentTypes.CONTAINER);
        if (comp == null || comp.copyFirstStack().isEmpty()) return false;
        tmpShulkerStacks.clear();
        var all = net.minecraft.util.collection.DefaultedList.ofSize(27, ItemStack.EMPTY);
        comp.copyTo(all);
        tmpShulkerStacks.addAll(all);

        final float cell = 16f, pad = 5f;
        float w = 9 * cell + pad * 2, h = 3 * cell + pad * 2;
        float x = cx - w / 2f, y = bottom - h;
        MatrixStack m = context.getMatrices();
        int tint = color != null ? 0xFF000000 | (color.getEntityColor() & 0xFFFFFF) : ColorUtil.getColorStyle(30) | 0xFF000000;
        context.draw();
        ctr.Shaytan.util.render.GlassUI.panel(m, x, y, w, h, 7f, 0.9f, fade);
        RenderUtil.rectRGB(m, x, y, w, h, 7f, ColorUtil.applyAlpha(tint, 0.14f * fade), ColorUtil.applyAlpha(tint, 0f),
                ColorUtil.applyAlpha(tint, 0f), ColorUtil.applyAlpha(tint, 0.08f * fade));
        for (int i = 0; i < 27; i++) {
            float ix = x + pad + (i % 9) * cell, iy = y + pad + (i / 9) * cell;
            RenderUtil.drawRoundedRect(m, ix + 0.5f, iy + 0.5f, cell - 1, cell - 1, 2.5f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.04f * fade));
        }
        for (int i = 0; i < 27; i++) {
            ItemStack st = tmpShulkerStacks.get(i);
            if (st.isEmpty()) continue;
            float ix = x + pad + (i % 9) * cell, iy = y + pad + (i / 9) * cell;
            RenderAddon.renderItem(context, st, ix + 1f, iy + 1f, 0.85f, true);
        }
        return true;
    }
}
