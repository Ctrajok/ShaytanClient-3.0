package ctr.Shaytan.screens.mainmenu;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.PlayerSkinDrawer;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.multiplayer.MultiplayerScreen;
import net.minecraft.client.gui.screen.option.OptionsScreen;
import net.minecraft.client.gui.screen.world.SelectWorldScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.util.SkinTextures;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.fontManager.FontUtils;
import ctr.Shaytan.manager.fontManager.RenderFonts;
import ctr.Shaytan.util.color.ColorUtil;
import ctr.Shaytan.util.render.RenderUtil;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Главный экран ShaytanClient.
 * Вёрстка "по левому краю": логотип | S H A Y T A N, список разделов с иконками, тонкая нить слева,
 * справа — часы и стеклянная карточка профиля. Фон — картинка, перекрашенная под тему (см. {@link MenuStyle}).
 */
public class MainMenu extends Screen {
    private static boolean glassWarmed = false;
    private static final int WHITE = 0xFFF6F7F9;
    private static final int MUTED = 0xFFA9AEBB;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.forLanguageTag("ru"));

    private static boolean auditDone = false;
    private boolean rounded;
    private boolean compact;
    private int margin;
    private int titleY;
    private int titleSize;
    private long openedAt = System.currentTimeMillis();
    private String accountError = "";
    private long errorUntil;
    private Supplier<SkinTextures> skin;
    private boolean accounts;
    private int listBottom;

    public MainMenu() {
        super(Text.literal("ShaytanClient — главное меню"));
    }

    @Override
    protected void init() {
        // Диагностика для разработки: -Dshaytan.mixinaudit=true проверяет применение всех миксинов
        if (Boolean.getBoolean("shaytan.mixinaudit") && !auditDone) {
            auditDone = true;
            try {
                org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().audit();
                System.out.println("[ShaytanAudit] mixin audit finished");
            } catch (Throwable t) {
                System.err.println("[ShaytanAudit] mixin audit FAILED");
                t.printStackTrace();
            }
        }
        accounts = !ClientManager.legitMode;
        int n = accounts ? 5 : 4;
        compact = height < 320;
        margin = (int) MathHelper.clamp(width * 0.075f, 20f, 96f);

        titleSize = compact ? 22 : (int) MathHelper.clamp(height * 0.055f, 22f, 34f);
        int itemH = compact ? 22 : 30;
        int gap = compact ? 4 : 8;
        int itemW = Math.min(240, width - margin * 2);
        int listH = n * itemH + (n - 1) * gap;
        int headH = compact ? 62 : 96;
        int blockH = headH + listH;
        int top = Math.max(compact ? 18 : 30, (height - blockH) / 2 - (compact ? 0 : 10));
        titleY = top;
        int y = top + headH;

        int index = 0;
        addDrawableChild(new MenuItem(margin, y, itemW, itemH, index++, "Сетевая игра", "play", b -> client.setScreen(new MultiplayerScreen(this))));
        y += itemH + gap;
        addDrawableChild(new MenuItem(margin, y, itemW, itemH, index++, "Одиночная игра", "user", b -> client.setScreen(new SelectWorldScreen(this))));
        y += itemH + gap;
        if (accounts) {
            addDrawableChild(new MenuItem(margin, y, itemW, itemH, index++, "Аккаунты", "bars", b -> openAccounts()));
            y += itemH + gap;
        }
        addDrawableChild(new MenuItem(margin, y, itemW, itemH, index++, "Настройки", "gear", b -> client.setScreen(new OptionsScreen(this, client.options))));
        y += itemH + gap;
        addDrawableChild(new MenuItem(margin, y, itemW, itemH, index, "Выход", "exit", b -> client.scheduleStop()));
        listBottom = y + itemH;

        if (width >= 380 && height >= 220) {
            int cardW = compact ? 150 : 176;
            int cardH = compact ? 34 : 42;
            addDrawableChild(new ProfileCard(width - margin - cardW, height - margin * 2 / 3 - cardH, cardW, cardH));
        }

        try {
            skin = client.getSkinProvider().getSkinTexturesSupplier(profile());
        } catch (Throwable t) {
            skin = null;
        }
    }

    private GameProfile profile() {
        String name = client.getSession().getUsername();
        GameProfile own = client.getGameProfile();
        if (own != null && name.equals(own.getName())) return own;
        UUID id = client.getSession().getUuidOrNull();
        return new GameProfile(id != null ? id : UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes()), name);
    }

    private float intro(int index) {
        float t = (System.currentTimeMillis() - openedAt - index * 65L) / 520f;
        t = MathHelper.clamp(t, 0f, 1f);
        float inv = 1f - t;
        return 1f - inv * inv * inv * inv;
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // прогрев шейдера стекла: собирается на титульном экране, а не посреди боя
        if (!glassWarmed && MenuStyle.ready()) {
            glassWarmed = true;
            ctr.Shaytan.util.render.GlassUI.panel(context.getMatrices(), -40, -40, 8, 8, 4, 0.5f, 1f);
            boolean lg = RenderUtil.drawLiquidGlass(context.getMatrices(), -40, -40, 8, 8, 4, 0f, 0f, 0f, 0f, 0xFF000000, 0f, -1, 1f);
            System.out.println("[Shaytan] шейдер жидкого стекла: " + (lg ? "ok" : "FAIL"));
            boolean gb = ctr.Shaytan.util.render.RenderUtil.drawGlowBorder(context.getMatrices(), -60, -60, 8, 8, 4, 1f, 2f, 0.5f, -1, -1, 1f);
            boolean rg = ctr.Shaytan.util.render.RenderUtil.drawRing(context.getMatrices(), -60, -60, 8, 2f, 0.5f, -1, -1, -1);
            boolean sky;
            try {
                sky = com.mojang.blaze3d.systems.RenderSystem.setShader(ctr.Shaytan.util.render.providers.ResourceProvider.SKY_SHADER_KEY) != null;
            } catch (Throwable t) {
                sky = false;
            }
            System.out.println("[Shaytan] шейдеры: glowborder=" + (gb ? "ok" : "FAIL") + " ring=" + (rg ? "ok" : "FAIL") + " sky=" + (sky ? "ok" : "FAIL"));
        }
        ShaytanLoadingOverlay.onReloadFinished();
        rounded = ShaytanLoadingOverlay.shadersReadyForLegacyUse();
        super.render(context, mouseX, mouseY, delta);

        MatrixStack m = context.getMatrices();
        float head = intro(0);
        int c1 = MenuStyle.accent1();
        int c2 = MenuStyle.accent2();
        if (rounded) {
            // ---------- логотип | разделитель | S H A Y T A N
            float logo = compact ? 34f : 50f;
            float lp = intro(1);
            ctr.Shaytan.util.render.ShaytanLogo.draw(m, margin - (1f - head) * 14f, titleY, logo * (0.9f + 0.1f * lp), head * lp, 0.7f);
            float divX = margin + logo + (compact ? 10f : 16f);
            RenderUtil.drawRoundedRect(m, divX, titleY + 4f, 0.7f, logo - 8f, 0f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.18f * head));
            float tx = divX + (compact ? 12f : 20f);
            RenderFonts tf = font(titleSize, false);
            if (tf != null) {
                String word = "SHAYTAN";
                float spacing = titleSize * 0.62f;
                float cx = tx;
                float ty = titleY + logo * 0.5f - tf.getHeight() * 0.95f;
                for (int i = 0; i < word.length(); i++) {
                    String ch = String.valueOf(word.charAt(i));
                    float li = intro(1 + i / 2);
                    tf.drawLeftAligned(m, ch, cx, ty + (1f - li) * 6f, ColorUtil.applyAlpha(WHITE, 0.94f * li));
                    cx += tf.getWidth(ch) + spacing;
                }
                RenderFonts sf = font(compact ? 10 : 11, false);
                if (sf != null) {
                    String sub = "C L I E N T   3 . 0     •     M I N E C R A F T   1 . 2 1 . 4";
                    sf.drawLeftAligned(m, sub, tx + 1f, ty + tf.getHeight() + (compact ? 5f : 9f), ColorUtil.applyAlpha(MUTED, 0.75f * head));
                }
            }

            // ---------- часы и дата справа сверху
            if (width >= 380) {
                String time = LocalTime.now().format(CLOCK);
                String date = LocalDate.now().format(DATE);
                date = date.isEmpty() ? date : Character.toUpperCase(date.charAt(0)) + date.substring(1);
                int clockSize = compact ? 22 : 30;
                float tw = textWidth(time, clockSize, false);
                float cy = compact ? 14f : 26f;
                float cxr = width - margin - Math.max(tw, textWidth(date, 11, false));
                label(context, time, cxr, cy, clockSize, ColorUtil.applyAlpha(WHITE, 0.95f * head), false);
                label(context, date, cxr, cy + clockSize * 0.55f + 4f, 11, ColorUtil.applyAlpha(MUTED, 0.75f * head), false);
            }

        } else {
            label(context, "SHAYTAN", margin, titleY, 20, WHITE, true);
        }

        if (!accountError.isEmpty() && System.currentTimeMillis() < errorUntil) {
            float ew = textWidth(accountError, 14, false) + 28f;
            float ex = (width - ew) / 2f;
            float ey = height - 48;
            if (rounded) {
                RenderUtil.drawRoundedRect(m, ex, ey, ew, 20, 6, 0xEE14151C);
                RenderUtil.drawRoundedBorder(m, ex, ey, ew, 20, 6, 0.4f, 0xCCFF6B6B);
            } else {
                context.fill((int) ex, (int) ey, (int) (ex + ew), (int) ey + 20, 0xEE14151C);
            }
            label(context, accountError, ex + 14, ey + 5.5f, 14, 0xFFFF8A8A, false);
        }
        // плавное появление экрана из темноты
        float fade = 1f - MathHelper.clamp((System.currentTimeMillis() - openedAt) / 450f, 0f, 1f);
        if (fade > 0.01f) {
            context.draw();
            if (rounded) RenderUtil.drawRoundedRect(m, -2, -2, width + 4, height + 4, 0, ColorUtil.applyAlpha(0xFF050608, fade * fade));
            else context.fill(0, 0, width, height, ColorUtil.applyAlpha(0xFF050608, fade * fade));
        }
        context.draw();
    }

    /** "SHAYTAN" с разрядкой: у каждой буквы свой оттенок градиента, по слову бежит блик. */
    private void drawWordmark(DrawContext context, float x, float y, float alpha) {
        String title = "SHAYTAN";
        RenderFonts font = fontOf(FontUtils.gilroy_bold, titleSize);
        if (!rounded || font == null) {
            label(context, title, x, y, titleSize, WHITE, true);
            return;
        }
        MatrixStack m = context.getMatrices();
        int c1 = MenuStyle.accent1();
        int c2 = MenuStyle.accent2();
        float t = MenuStyle.time();
        float spacing = titleSize * 0.06f;

        float total = 0f;
        for (int i = 0; i < title.length(); i++) total += font.getWidth(String.valueOf(title.charAt(i))) + (i > 0 ? spacing : 0f);

        // мягкое свечение позади слова
        RenderUtil.drawGlow(m, x + total * 0.05f, y + titleSize * 0.16f, total * 0.9f, titleSize * 0.22f, titleSize * 0.11f,
                titleSize * 0.42f, ColorUtil.applyAlpha(c1, 0.22f * alpha), ColorUtil.applyAlpha(c2, 0.22f * alpha));

        // блик проходит по слову раз в несколько секунд
        float sweep = ((t % 5.5f) / 5.5f) * 1.8f - 0.4f;
        float cx = x;
        for (int i = 0; i < title.length(); i++) {
            String ch = String.valueOf(title.charAt(i));
            float pos = i / (float) (title.length() - 1);
            float wave = 0.5f + 0.5f * MathHelper.sin(t * 0.9f + pos * 2.4f);
            int col = ColorUtil.interpolateColor(c1, c2, wave);
            col = ColorUtil.interpolateColor(col, 0xFFFFFFFF, 0.28f);
            float shine = MathHelper.clamp(1f - Math.abs(pos - sweep) * 4f, 0f, 1f);
            col = ColorUtil.interpolateColor(col, 0xFFFFFFFF, shine * 0.6f);
            // буквы появляются снизу и потом еле заметно "дышат" волной
            float lift = (1f - intro(1 + i / 2)) * 10f + MathHelper.sin(t * 1.6f + i * 0.7f) * titleSize * 0.012f;
            font.drawLeftAligned(m, ch, cx, y + lift, ColorUtil.applyAlpha(col, alpha));
            cx += font.getWidth(ch) + spacing;
        }
    }

    /** Четырёхлучевая искра (как в макете у нити слева). */
    private static void sparkle(MatrixStack m, float cx, float cy, float r, int color, float a) {
        RenderUtil.drawShadow(m, cx - 1.5f, cy - 1.5f, 3f, 3f, 1.5f, r * 1.6f, ColorUtil.applyAlpha(color, 0.5f * a));
        MenuStyle.line(m, cx - r, cy, cx + r, cy, 0.8f, ColorUtil.applyAlpha(color, 0.9f * a));
        MenuStyle.line(m, cx, cy - r, cx, cy + r, 0.8f, ColorUtil.applyAlpha(color, 0.9f * a));
        RenderUtil.drawRoundedRect(m, cx - 1f, cy - 1f, 2f, 2f, 1f, ColorUtil.applyAlpha(0xFFFFFFFF, a));
    }

    private static String greeting() {
        int h = LocalTime.now().getHour();
        if (h < 5) return "Доброй ночи";
        if (h < 12) return "Доброе утро";
        if (h < 18) return "Добрый день";
        return "Добрый вечер";
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        if (ShaytanLoadingOverlay.shadersReadyForLegacyUse()) {
            MenuStyle.drawBackground(context, width, height, 0.0f);
            // лёгкое затемнение слева, под текстом — для читаемости
            context.draw();
            RenderUtil.rectRGB(context.getMatrices(), 0, 0, Math.min(width, margin + 320), height, 0f,
                    ColorUtil.applyAlpha(0xFF050409, 0.35f), ColorUtil.applyAlpha(0xFF050409, 0.35f), 0x00050409, 0x00050409);
            return;
        }
        // Шейдеры ещё не готовы — безопасный запасной вариант
        ROTATING_PANORAMA_RENDERER.render(context, width, height, 1.0f, delta);
        context.fill(0, 0, width, height, 0xB80B0C11);
        context.draw();
    }

    private void openAccounts() {
        try {
            Class<?> type = Class.forName("ru.vidtu.ias.screen.AccountScreen");
            client.setScreen((Screen) type.getConstructor(Screen.class).newInstance(this));
        } catch (ReflectiveOperationException | LinkageError exception) {
            accountError = "Не удалось открыть аккаунты. Проверь мод IAS.";
            errorUntil = System.currentTimeMillis() + 6000;
        }
    }

    private static RenderFonts fontOf(RenderFonts[] arr, int size) {
        if (arr == null) return null;
        return arr[MathHelper.clamp(size, 1, arr.length - 1)];
    }

    private static RenderFonts font(int size, boolean bold) {
        return fontOf(bold ? FontUtils.sf_bold : FontUtils.sf_medium, size);
    }

    private float textWidth(String text, int size, boolean bold) {
        RenderFonts font = font(size, bold);
        return font == null || !rounded ? textRenderer.getWidth(text) : font.getWidth(text);
    }

    private void label(DrawContext context, String text, float x, float y, int size, int color, boolean bold) {
        RenderFonts font = font(size, bold);
        if (font == null || !rounded) context.drawTextWithShadow(textRenderer, text, (int) x, (int) y, color);
        else font.drawLeftAligned(context.getMatrices(), text, x, y, color);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    /** Плавный прогресс наведения/фокуса для виджетов. */
    private static final class Ease {
        private float value;
        private long last = System.nanoTime();

        float update(boolean on, float speed) {
            long now = System.nanoTime();
            float dt = Math.min(0.1f, (now - last) / 1_000_000_000f);
            last = now;
            value += ((on ? 1f : 0f) - value) * (1f - (float) Math.exp(-speed * dt));
            return value;
        }
    }

    /** Пункт меню: иконка и название; под курсором — подложка с акцентной полосой слева и точкой справа. */
    private final class MenuItem extends ButtonWidget {
        private final int index;
        private final String icon;
        private final Ease ease = new Ease();
        private long pressedAt = 0L;

        private MenuItem(int x, int y, int width, int height, int index, String label, String icon, PressAction action) {
            super(x, y, width, height, Text.literal(label), action, DEFAULT_NARRATION_SUPPLIER);
            this.index = index;
            this.icon = icon;
        }

        @Override
        public void onPress() {
            pressedAt = System.currentTimeMillis();
            super.onPress();
        }

        @Override
        protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
            float e = ease.update(isHovered() || isFocused(), 10f);
            e = e * e * (3f - 2f * e);
            float in = intro(index + 3);
            float w = getWidth();
            float h = getHeight();
            float x = getX() - (1f - in) * 24f;
            float y = getY();
            String text = getMessage().getString();
            context.draw();

            if (!rounded) {
                int col = isHovered() ? WHITE : 0xFFC8CBD3;
                context.drawTextWithShadow(textRenderer, text, (int) x + 6, (int) (y + (h - 8) / 2), col);
                return;
            }

            MatrixStack m = context.getMatrices();
            int c1 = MenuStyle.accent1();
            int c2 = MenuStyle.accent2();
            float a = in;
            float r = h / 2f;

            // Liquid Glass: вся капсула — одна стеклянная линза. При наведении плавно приподнимается и
            // увеличивается до 1.03 (вместе с иконкой и текстом), преломление на фаске и блик кромки — сильнее.
            boolean hovered = isHovered() || isFocused();
            float[] light = MenuStyle.lens(getX(), getY(), w, h, hovered);
            float press = MathHelper.clamp(1f - (System.currentTimeMillis() - pressedAt) / 300f, 0f, 1f) * e;
            float sc = 1f + 0.03f * e - 0.015f * press;
            float pcx = x + w / 2f, pcy = y + h / 2f;
            m.push();
            m.translate(pcx, pcy - e * 1.2f, 0f);
            m.scale(sc, sc, 1f);
            m.translate(-pcx, -pcy, 0f);
            RenderUtil.drawShadow(m, x, y + 2f + e * 1.5f, w, h, r, 7f + 4f * e, ColorUtil.applyAlpha(0xFF000000, (0.20f + 0.12f * e) * a));
            boolean liquid = MenuStyle.liquid(m, x, y, w, h, r, light[0] - (x - getX()), light[1], e, press, 0.30f + 0.10f * e, (0.80f + 0.20f * e) * a);
            if (!liquid) {
                RenderUtil.drawRoundedRect(m, x, y, w, h, r, ColorUtil.applyAlpha(0xFF0E0B18, (0.35f + 0.25f * e) * a));
                RenderUtil.drawRoundedBorder(m, x, y, w, h, r, 0.3f, ColorUtil.applyAlpha(0xFFFFFFFF, (0.12f + 0.2f * e) * a));
            }

            // иконка
            float is = compact ? 12f : 15f;
            float ix = x + (compact ? 14f : 20f), iy = y + (h - is) / 2f;
            int iconCol = ColorUtil.interpolateColor(ColorUtil.applyAlpha(0xFFFFFFFF, 0.72f * a),
                    ColorUtil.applyAlpha(ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.55f), a), e);
            RenderUtil.drawTexture(m, "images/menu/" + icon + ".png", ix, iy, is, is, 0, iconCol);

            int labelSize = compact ? 15 : 18;
            RenderFonts lf = font(labelSize, false);
            if (lf == null) return;
            float lx = ix + is + (compact ? 12f : 18f);
            float ly = y + (h - lf.getHeight()) / 2f;
            lf.drawLeftAligned(m, text, lx, ly, ColorUtil.applyAlpha(WHITE, (0.80f + 0.20f * e) * a));
            m.pop();
        }
    }

    /** Карточка профиля: голова скина, ник, клик открывает менеджер аккаунтов. */
    private final class ProfileCard extends ButtonWidget {
        private final Ease ease = new Ease();

        private ProfileCard(int x, int y, int w, int h) {
            super(x, y, w, h, Text.literal("Профиль"), b -> {
                if (accounts) openAccounts();
            }, DEFAULT_NARRATION_SUPPLIER);
        }

        @Override
        protected void renderWidget(DrawContext context, int mouseX, int mouseY, float delta) {
            float e = ease.update(accounts && (isHovered() || isFocused()), 12f);
            float a = intro(8);
            float x = getX() + (1f - a) * 20f;
            float y = getY();
            float w = getWidth();
            float h = getHeight();
            String name = client.getSession().getUsername();
            if (name.length() > 14) name = name.substring(0, 14) + "...";
            context.draw();

            if (!rounded) {
                context.drawTextWithShadow(textRenderer, name, (int) x + 6, (int) (y + (h - 8) / 2), WHITE);
                return;
            }
            MatrixStack m = context.getMatrices();
            int c1 = MenuStyle.accent1();
            int c2 = MenuStyle.accent2();
            float[] light = MenuStyle.lens(getX(), y, w, h, isHovered());
            if (!MenuStyle.liquid(m, x, y, w, h, 12f, light[0] - (x - getX()), light[1], e, 0f, 0.45f, a)) {
                ctr.Shaytan.util.render.GlassUI.panel(m, x, y, w, h, 12f, 0.6f, a);
            }

            int head = (int) (h - 14f);
            int hx = (int) (x + 8f);
            int hy = (int) (y + 7f);
            context.draw();
            if (skin != null) {
                try {
                    PlayerSkinDrawer.draw(context, skin.get(), hx, hy, head);
                    context.draw();
                } catch (Throwable ignored) {
                }
            }

            float tx = hx + head + 10f;
            label(context, name, tx, y + (compact ? 6f : 8f), compact ? 14 : 16, ColorUtil.applyAlpha(WHITE, 0.95f * a), false);
            String status = accounts ? "Сменить аккаунт" : "В сети";
            int stc = ColorUtil.applyAlpha(e > 0.5f ? ColorUtil.interpolateColor(c1, 0xFFFFFFFF, 0.4f) : MUTED, 0.8f * a);
            float sy = y + h - (compact ? 14f : 17f);
            label(context, status, tx, sy, 11, stc, false);
            if (accounts) RenderUtil.drawTexture(m, "images/menu/chevron.png", tx + textWidth(status, 11, false) + 3f + e * 2f, sy + 0.5f, 7f, 7f, 0, stc);
            // индикатор "в сети"
            RenderUtil.drawGlow(m, x + w - 12f, y + h / 2f - 2f, 4f, 4f, 2f, 3f, ColorUtil.applyAlpha(0xFF4ADE80, 0.5f * a), ColorUtil.applyAlpha(0xFF4ADE80, 0.5f * a));
            RenderUtil.drawRoundedRect(m, x + w - 12f, y + h / 2f - 2f, 4f, 4f, 2f, ColorUtil.applyAlpha(0xFF4ADE80, a));
        }
    }
}
