package ctr.Shaytan.modules.render;

import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.AxeItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.MaceItem;
import net.minecraft.item.SwordItem;
import net.minecraft.util.Arm;
import net.minecraft.util.math.MathHelper;
import org.joml.Matrix4f;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.Function;
import ctr.Shaytan.modules.FunctionAnnotation;
import ctr.Shaytan.modules.Type;
import ctr.Shaytan.modules.render.cosmetics.CosmeticLayers;
import ctr.Shaytan.modules.render.cosmetics.HandGear;
import ctr.Shaytan.modules.render.cosmetics.Mesh;
import ctr.Shaytan.modules.render.cosmetics.PixelMasks;
import ctr.Shaytan.modules.setting.BooleanSetting;
import ctr.Shaytan.modules.setting.ColorSetting;
import ctr.Shaytan.modules.setting.ModeSetting;
import ctr.Shaytan.modules.setting.SliderSetting;
import ctr.Shaytan.util.color.ColorUtil;

import static ctr.Shaytan.modules.render.cosmetics.Mesh.p;

/**
 * Косметика: головной убор, маска на лицо, предмет в руке и крылья на спине.
 *
 * Рисуется слоем модели игрока (CosmeticFeatureRenderer) и привязана к костям головы, тела и руки,
 * поэтому сидит на месте в любой позе: плавание, ползание, элитры, присед, сон.
 *
 * Все головные уборы при размере 1.0 сидят по обхвату головы (обруч ≈ 0.29 блока), а масштаб
 * считается от макушки — при увеличении убор растёт вверх и в стороны, но не отрывается от головы.
 * Крылья масштабируются от точки крепления на спине отдельным ползунком.
 */
@FunctionAnnotation(name = "Cosmetics", desc = "Косметика: шляпы, корона, нимб, рога, маски, когти и крылья", type = Type.Render,
        keywords = {"шляпа", "корона", "нимб", "рога", "косметика", "hat", "chinahat", "маска", "крылья", "когти", "нож", "wings"})
public class Cosmetics extends Function {
    public static Cosmetics INSTANCE;

    private final ModeSetting renderMode = new ModeSetting("Голова", "Корона",
            "Нет", "Китайская шляпа", "Корона", "Нимб", "Рога демона", "Ведьмина шляпа", "Шапка Санты");
    private final SliderSetting size = new SliderSetting("Размер головного убора", 1.0f, 0.6f, 1.8f, 0.05f, () -> !renderMode.is("Нет"));
    private final ModeSetting maskMode = new ModeSetting("Маска", "Нет", "Нет", "Фредди", "Вурхиз", "Крик");
    private final ModeSetting handMode = new ModeSetting("Рука", "Нет", "Нет", "Когти", "Нож");
    private final BooleanSetting slashFx = new BooleanSetting("Разрез воздуха", true,
            "При ударе когтями/ножом перед тобой проносятся светящиеся росчерки лезвий", () -> !handMode.is("Нет"));
    private final BooleanSetting slashPlayersOnly = new BooleanSetting("Разрез только по игрокам", true,
            "Росчерки — только при ударе по игроку (не при ломании/установке блоков и не по мобам)", () -> !handMode.is("Нет") && slashFx.get());
    private final BooleanSetting replaceWeapon = new BooleanSetting("Вместо оружия", true,
            "Меч/топор в руке не рисуется — вместо него когти или нож (и от первого лица). Выключи — косметика только в пустой руке",
            () -> !handMode.is("Нет"));
    private final ModeSetting backMode = new ModeSetting("Спина", "Нет", "Нет", "Крылья ангела", "Крылья демона");
    private final SliderSetting wingSize = new SliderSetting("Размер крыльев", 2.0f, 0.8f, 3.5f, 0.1f, () -> !backMode.is("Нет"));
    private final BooleanSetting animations = new BooleanSetting("Анимации", true);
    private final ModeSetting colorMode = new ModeSetting("Цвет", "Натуральный", "Натуральный", "Тема", "Пикер");
    private final ColorSetting color = new ColorSetting("Пикер", 0xFFFFFFFF, () -> colorMode.is("Пикер"));
    private final ModeSetting who = new ModeSetting("Кому", "Только я", "Только я", "Я+друзья");
    private final SliderSetting alpha = new SliderSetting("Прозрачность", 1.0f, 0.2f, 1.0f, 0.05f);

    private final Mesh mesh = new Mesh();
    private final PixelMasks masks = new PixelMasks();
    private final HandGear gear = new HandGear();

    public Cosmetics() {
        INSTANCE = this;
        addSettings(renderMode, size, maskMode, handMode, slashFx, slashPlayersOnly, replaceWeapon, backMode, wingSize, animations, colorMode, color, who, alpha);
    }

    @Override
    public void onEvent(Event event) {
        // модель — в CosmeticFeatureRenderer (слой игрока) и MixinPlayerArm (рука от первого лица); здесь — росчерки ударов
        if (mc.player == null || mc.world == null) return;
        if (event instanceof ctr.Shaytan.events.impl.player.EventAttack a && a.getAttacker() == mc.player) {
            // росчерк — только на настоящий удар по сущности (раньше — на любой взмах руки: ломание и установка блоков тоже)
            var t = a.getTarget();
            boolean ok = slashPlayersOnly.get() ? t instanceof net.minecraft.entity.player.PlayerEntity : t instanceof net.minecraft.entity.LivingEntity;
            if (ok) spawnSlash();
        } else if (event instanceof ctr.Shaytan.events.impl.render.EventRender3D) {
            renderSlashes();
        }
    }

    // ================================================================== разрез воздуха

    /** Один удар: дуги-росчерки в плоскости перед игроком. */
    private static final class Slash {
        net.minecraft.util.math.Vec3d center, fwd, along, across;
        long start;
        int blades;
        int color;
    }

    private final java.util.List<Slash> slashes = new java.util.ArrayList<>();
    private boolean lastSwinging = false;
    private int lastSwingTicks = 0, slashSide = 1;
    private static final float SLASH_REVEAL = 0.09f, SLASH_LIFE = 0.34f;

    /** Удар по сущности — когти/нож активны, оружие заменено (или рука пустая). */
    private void spawnSlash() {
        var pl = mc.player;
        if (!state || !slashFx.get() || handMode.is("Нет")) return;
        ItemStack st = pl.getMainHandStack();
        if (!(st.isEmpty() || (replaceWeapon.get() && isWeapon(st)))) return;
        float yaw = pl.getYaw(), pitch = pl.getPitch();
        net.minecraft.util.math.Vec3d fwd = net.minecraft.util.math.Vec3d.fromPolar(pitch, yaw);
        net.minecraft.util.math.Vec3d right = net.minecraft.util.math.Vec3d.fromPolar(0, yaw + 90);
        net.minecraft.util.math.Vec3d up = right.crossProduct(fwd).normalize().multiply(-1);
        if (up.y < 0) up = up.multiply(-1);
        // удар по диагонали, сторона чередуется (справа-налево / слева-направо), наклон немного случайный
        slashSide = -slashSide;
        double tilt = Math.toRadians(slashSide * (28 + Math.random() * 18));
        Slash sl = new Slash();
        sl.fwd = fwd;
        sl.along = right.multiply(Math.cos(tilt)).add(up.multiply(Math.sin(tilt))).normalize();
        sl.across = right.multiply(-Math.sin(tilt)).add(up.multiply(Math.cos(tilt))).normalize();
        sl.center = pl.getEyePos().add(fwd.multiply(1.05)).add(up.multiply(-0.12));
        sl.start = System.nanoTime();
        sl.blades = handMode.is("Когти") ? 4 : 1;
        sl.color = colorMode.is("Натуральный") ? 0xFFB8C6FF : main(0xFFB8C6FF, 0);
        if (slashes.size() > 8) slashes.remove(0);
        slashes.add(sl);
    }

    private void renderSlashes() {
        if (slashes.isEmpty()) return;
        var cam = mc.gameRenderer.getCamera();
        net.minecraft.util.math.Vec3d c = cam.getPos();
        long now = System.nanoTime();
        ctr.Shaytan.util.render.ProcFx.begin(cam, true);
        var it = slashes.iterator();
        while (it.hasNext()) {
            Slash sl = it.next();
            float age = (now - sl.start) / 1e9f;
            if (age > SLASH_LIFE) {
                it.remove();
                continue;
            }
            // голова дуги пролетает от -60° до +60° за SLASH_REVEAL, потом росчерк тает
            float rev = MathHelper.clamp(age / SLASH_REVEAL, 0f, 1f);
            rev = 1f - (1f - rev) * (1f - rev);
            float fade = age < SLASH_REVEAL ? 1f : 1f - (age - SLASH_REVEAL) / (SLASH_LIFE - SLASH_REVEAL);
            fade = fade * fade;
            double a0 = Math.toRadians(-62), a1 = Math.toRadians(62);
            double head = a0 + (a1 - a0) * rev;
            double tail = Math.max(a0, head - Math.toRadians(age < SLASH_REVEAL ? 95 : 124));
            int n = 22;
            double rad = 0.95;
            for (int b = 0; b < sl.blades; b++) {
                double off = sl.blades == 1 ? 0 : (b - (sl.blades - 1) / 2.0) * 0.075;
                double[][] pts = new double[n][3];
                for (int i = 0; i < n; i++) {
                    // от головы к хвосту
                    double th = head + (tail - head) * i / (n - 1.0);
                    double r = rad + off;
                    double sx = Math.sin(th) * r, bend = (Math.cos(th) - 1) * r * 0.55;
                    net.minecraft.util.math.Vec3d pnt = sl.center.add(sl.along.multiply(sx)).add(sl.fwd.multiply(bend)).add(sl.across.multiply(off * 0.6));
                    pts[i][0] = pnt.x - c.x;
                    pts[i][1] = pnt.y - c.y;
                    pts[i][2] = pnt.z - c.z;
                }
                float w = sl.blades == 1 ? 0.06f : 0.03f;
                // мягкий ореол "разрезанного воздуха" цвета темы
                ctr.Shaytan.util.render.ProcFx.ribbon(pts, n, w * 3.2f, 0.004f, ColorUtil.applyAlpha(sl.color, 0.20f * fade), ColorUtil.applyAlpha(sl.color, 0f));
                // сам росчерк — яркий серебристый у головы, к хвосту в цвет и в ноль
                ctr.Shaytan.util.render.ProcFx.ribbon(pts, n, w, 0.002f, ColorUtil.applyAlpha(0xFFF4F7FF, 0.95f * fade), ColorUtil.applyAlpha(sl.color, 0f));
                // искра на острие
                if (age < SLASH_REVEAL * 1.4f) {
                    ctr.Shaytan.util.render.ProcFx.glow(pts[0][0], pts[0][1], pts[0][2], 0.09f, ColorUtil.applyAlpha(0xFFFFFFFF, 0.7f * fade));
                }
            }
        }
        ctr.Shaytan.util.render.ProcFx.end();
    }

    public boolean shouldRender(PlayerEntityRenderState s) {
        if (!state || s.invisible || mc.player == null) return false;
        if (s.id == mc.player.getId()) return true;
        return who.is("Я+друзья") && s.name != null && Manager.FRIEND_MANAGER != null && Manager.FRIEND_MANAGER.isFriend(s.name);
    }

    // ------------------------------------------------------------------ рука

    public static boolean isWeapon(ItemStack s) {
        return s != null && !s.isEmpty() && (s.getItem() instanceof SwordItem || s.getItem() instanceof AxeItem || s.getItem() instanceof MaceItem);
    }

    private ItemStack mainStack(int id) {
        if (mc.world == null) return ItemStack.EMPTY;
        Entity e = mc.world.getEntityById(id);
        return e instanceof PlayerEntity pl ? pl.getMainHandStack() : ItemStack.EMPTY;
    }

    /** Рисовать ли косметику руки у этого игрока: пустая рука, или оружие при включённой замене. */
    public boolean handActive(PlayerEntityRenderState s) {
        if (handMode.is("Нет") || !shouldRender(s)) return false;
        ItemStack st = mainStack(s.id);
        return st.isEmpty() || (replaceWeapon.get() && isWeapon(st));
    }

    /** Прятать ли предмет в руке (вызывается из миксина HeldItemFeatureRenderer). */
    public boolean hidesItem(PlayerEntityRenderState s, Arm arm) {
        if (handMode.is("Нет") || !replaceWeapon.get() || arm != s.mainArm || !shouldRender(s)) return false;
        return isWeapon(mainStack(s.id));
    }

    /** От первого лица: заменить оружие в главной руке на косметику. */
    public boolean replacesFirstPerson(ItemStack stack, boolean mainHand) {
        return state && mainHand && !handMode.is("Нет") && replaceWeapon.get() && isWeapon(stack) && mc.player != null
                && !ctr.Shaytan.manager.ClientManager.legitMode;
    }

    // ------------------------------------------------------------------ цвета

    private int main(int natural, int idx) {
        if (colorMode.is("Тема")) return ColorUtil.getColorHud(idx) | 0xFF000000;
        if (colorMode.is("Пикер")) return color.get() | 0xFF000000;
        return natural;
    }

    /** Акцент (камни, лента...): в "натуральном" — свой цвет, иначе светлый оттенок основного. */
    private int accent(int natural, int idx) {
        if (colorMode.is("Натуральный")) return natural;
        return ColorUtil.interpolateColor(main(natural, idx), 0xFFFFFFFF, 0.55f) | 0xFF000000;
    }

    private static int dark(int c, float f) {
        return (c & 0xFF000000) | ((int) (((c >> 16) & 0xFF) * f) << 16) | ((int) (((c >> 8) & 0xFF) * f) << 8) | (int) ((c & 0xFF) * f);
    }

    private void setup(Matrix4f m, VertexConsumerProvider vcp) {
        mesh.m = new Matrix4f(m);
        mesh.direct = false;
        mesh.alpha = MathHelper.clamp(alpha.get().floatValue(), 0f, 1f);
        mesh.ambient = 0.5f;
        mesh.specular = 0.45f;
        mesh.vcp = vcp;
        // непрозрачную геометрию разводит буфер глубины — сортировать тысячи квадов крыльев каждый кадр незачем;
        // полупрозрачную ("Прозрачность" < 1) по-прежнему сортируем от дальних к ближним
        mesh.layer = mesh.alpha >= 0.999f ? CosmeticLayers.SOLID_OPAQUE : CosmeticLayers.SOLID;
    }

    private float time() {
        return animations.get() ? (System.currentTimeMillis() % 1_000_000L) / 1000f : 0f;
    }

    // ------------------------------------------------------------------ рендер

    /** Вызывается из CosmeticFeatureRenderer уже в системе координат головы модели. */
    public void draw(Matrix4f m, VertexConsumerProvider vcp, PlayerEntityRenderState s, float limbDistance) {
        float t = time();
        boolean helmet = s.equippedHeadStack != null && !s.equippedHeadStack.isEmpty();

        // маска — прямо на лице, без покачивания (она часть головы). Со шлемом — поверх шлема:
        // шлем шире головы на пиксель с каждой стороны, поэтому маску раздуваем от центра головы
        if (!maskMode.is("Нет")) {
            setup(m, vcp);
            if (helmet) mesh.m.translate(0, -0.25f, 0).scale(1.17f, 1.13f, 1.17f).translate(0, 0.25f, 0);
            mesh.lift = 0f;
            mesh.ambient = 0.62f;
            mesh.specular = 0.25f;
            masks.draw(mesh, maskMode.get());
        }
        if (renderMode.is("Нет")) return;

        setup(m, vcp);
        // масштаб от макушки (y модели = -0.5): увеличенный убор растёт вверх и вширь, но остаётся на голове
        float sc = size.get().floatValue();
        mesh.m.translate(0, -0.5f, 0).scale(sc, sc, sc).translate(0, 0.5f, 0);
        // поверх шлема/капюшона — чуть выше. Делим на масштаб, чтобы зазор не рос вместе с убором
        boolean hood = !helmet && masks.coversTop(maskMode.get());
        mesh.lift = (helmet ? 0.07f : hood ? 0.05f : 0.025f) / sc;
        int seg = 32;
        // при беге косметика отклоняется назад и пружинит, в покое — едва заметно "дышит"
        if (animations.get()) {
            float tilt = sway(limbDistance) + (float) Math.sin(t * 1.3f) * 0.6f;
            mesh.m.translate(0, -0.5f, 0).rotateX((float) Math.toRadians(-tilt)).translate(0, 0.5f, 0);
        }

        switch (renderMode.get()) {
            case "Шапка Санты" -> santaHat(seg, t, limbDistance);
            case "Китайская шляпа" -> cone(seg);
            case "Нимб" -> halo(vcp, seg, t);
            case "Рога демона" -> horns(seg, t);
            case "Ведьмина шляпа" -> witchHat(seg);
            default -> crown(seg, t);
        }
        flushGlow();
    }

    /** Косметика руки от третьего лица: матрица уже в системе кости главной руки. */
    public void drawArm(Matrix4f m, VertexConsumerProvider vcp, PlayerEntityRenderState s) {
        if (!handActive(s)) return;
        setup(m, vcp);
        mesh.direct = true;
        mesh.ambient = 0.55f;
        boolean left = s.mainArm == Arm.LEFT;
        gear.drawThirdPerson(mesh, handMode.get(), left, time(), s.handSwingProgress);
    }

    /** Сейчас рисуется рука от первого лица вместо оружия — на неё надеваем перчатку/нож. */
    public static boolean firstPersonArm = false, firstPersonLeft = false;

    /**
     * От первого лица: игра рисует настоящую руку (как с пустой рукой — замах, удары, ходьба), а мы
     * надеваем на неё ту же перчатку, что и от третьего лица. Матрица — уже в системе кости руки.
     */
    public void drawArmFirstPerson(MatrixStack matrices, VertexConsumerProvider vcp, boolean left) {
        if (ctr.Shaytan.util.render.SilhouetteFx.maskPass) return; // в маску силуэта не попадает (см. CosmeticFeatureRenderer)
        setup(matrices.peek().getPositionMatrix(), vcp);
        mesh.direct = true;
        mesh.ambient = 0.62f;
        try {
            gear.drawThirdPerson(mesh, handMode.get(), left, time(), 0f);
        } catch (Throwable ignored) {
        }
    }

    /** Косметика руки от первого лица: вместо отрисовки оружия, матрицы — как перед renderItem. */
    public void drawFirstPerson(MatrixStack matrices, VertexConsumerProvider vcp, boolean leftHanded) {
        if (ctr.Shaytan.util.render.SilhouetteFx.maskPass) return; // в маску силуэта не попадает (см. CosmeticFeatureRenderer)
        setup(matrices.peek().getPositionMatrix(), vcp);
        mesh.direct = true;
        mesh.ambient = 0.6f;
        try {
            gear.drawFirstPerson(mesh, handMode.get(), leftHanded, time());
        } catch (Throwable ignored) {
        }
    }

    // ================================================================== Конус (китайская шляпа)

    private void cone(int seg) {
        float r = 0.46f, h = 0.3f;
        int n = 8;
        float[][] prof = new float[n + 1][2];
        for (int j = 0; j <= n; j++) {
            float u = j / (float) n;                  // 0 — вершина, 1 — край
            prof[j][0] = r * u;
            prof[j][1] = -0.03f + h * (float) Math.pow(1f - u, 1.25f);
        }
        mesh.revolve(0, 0, 0, prof, seg * 2, (a, b) -> ColorUtil.interpolateColor(main(0xFFE8C77E, (int) (a * 360)), 0xFFFFFFFF, (1 - b) * 0.15f));
        // нижняя сторона темнее
        float[][] under = new float[n + 1][2];
        for (int j = 0; j <= n; j++) {
            under[j][0] = prof[j][0];
            under[j][1] = prof[j][1] - 0.008f;
        }
        mesh.revolve(0, 0, 0, under, seg * 2, (a, b) -> dark(main(0xFFE8C77E, (int) (a * 360)), 0.55f));
        // плетёные рёбра от вершины к краю
        int ribs = 16;
        for (int i = 0; i < ribs; i++) {
            double ang = Math.PI * 2 * i / ribs;
            float cs = (float) Math.cos(ang), sn = (float) Math.sin(ang), px = -sn * 0.006f, pz = cs * 0.006f;
            for (int j = 0; j < n; j++) {
                float r0 = prof[j][0], y0 = prof[j][1] + 0.003f, r1 = prof[j + 1][0], y1 = prof[j + 1][1] + 0.003f;
                mesh.quad(p(cs * r0 - px, y0, sn * r0 - pz), p(cs * r0 + px, y0, sn * r0 + pz),
                        p(cs * r1 + px, y1, sn * r1 + pz), p(cs * r1 - px, y1, sn * r1 - pz), dark(main(0xFFE8C77E, i * 22), 0.72f));
            }
        }
        // кант по краю
        float[][] ring = new float[seg * 2][3];
        float[] rr = new float[seg * 2];
        for (int i = 0; i < ring.length; i++) {
            double a = Math.PI * 2 * i / ring.length;
            ring[i] = p((float) Math.cos(a) * r, -0.03f, (float) Math.sin(a) * r);
            rr[i] = 0.011f;
        }
        mesh.tube(ring, rr, 6, true, (a, b) -> dark(main(0xFFB98A3E, (int) (b * 360)), 0.9f));
    }

    // ================================================================== Корона

    private void crown(int seg, float t) {
        int gold = main(0xFFFFCF3F, 0), goldDark = dark(gold, 0.78f);
        float R = 0.282f, top = 0.085f;
        mesh.specular = 0.7f;
        // обруч с выпуклыми кантами сверху и снизу
        float[][] band = {{R, -0.055f}, {R + 0.013f, -0.046f}, {R + 0.013f, -0.034f}, {R, -0.028f}, {R, 0.055f},
                {R + 0.014f, 0.064f}, {R + 0.014f, 0.078f}, {R, top}, {R - 0.012f, top}, {R - 0.012f, -0.055f}, {R, -0.055f}};
        mesh.revolve(0, 0, 0, band, seg * 2, (a, b) -> b > 0.15f && b < 0.6f ? gold : goldDark);

        // бархатная шапочка внутри
        int velvet = accent(0xFF8E1230, 90);
        float[][] dome = new float[9][2];
        for (int j = 0; j <= 8; j++) {
            double q = Math.PI / 2 * j / 8;
            dome[j][0] = (float) Math.cos(q) * (R - 0.014f);
            dome[j][1] = 0.02f + (float) Math.sin(q) * 0.15f;
        }
        mesh.specular = 0.15f;
        mesh.revolve(0, 0, 0, dome, seg, (a, b) -> ColorUtil.interpolateColor(velvet, dark(velvet, 0.6f), (float) Math.abs(Math.sin(a * Math.PI * 8)) * 0.35f));
        mesh.specular = 0.7f;

        // зубцы: высокие с жемчугом и низкие с шариками, внутри — тонкая пластина
        int spikes = 8;
        float half = (float) (Math.PI / spikes);
        int[] gems = {0xFFE0115F, 0xFF1E5BFF, 0xFF16C060, 0xFFA43CFF};
        for (int k = 0; k < spikes; k++) {
            float a = (float) (Math.PI * 2 * k / spikes);
            boolean tall = k % 2 == 0;
            float H = tall ? 0.17f : 0.10f;
            int arcN = 4;
            float tipR = R * 0.97f;
            for (int layer = 0; layer < 2; layer++) {
                float rad = layer == 0 ? R : R - 0.012f;
                float[] tip = p((float) Math.cos(a) * tipR * (layer == 0 ? 1f : 0.96f), top + H, (float) Math.sin(a) * tipR * (layer == 0 ? 1f : 0.96f));
                for (int i = 0; i < arcN; i++) {
                    float q0 = a - half + 2 * half * i / arcN, q1 = a - half + 2 * half * (i + 1) / arcN;
                    mesh.tri(tip, p((float) Math.cos(q0) * rad, top, (float) Math.sin(q0) * rad), p((float) Math.cos(q1) * rad, top, (float) Math.sin(q1) * rad), layer == 0 ? gold : goldDark);
                }
            }
            if (tall) {
                mesh.specular = 0.9f;
                mesh.sphere((float) Math.cos(a) * tipR, top + H + 0.022f, (float) Math.sin(a) * tipR, 0.024f, 12, accent(0xFFF7F3EA, 0));
                mesh.specular = 0.7f;
            } else {
                mesh.sphere((float) Math.cos(a) * tipR, top + H + 0.014f, (float) Math.sin(a) * tipR, 0.015f, 10, gold);
            }
            // камни на обруче — под каждым зубцом, слегка мерцают
            float ox = (float) Math.cos(a), oz = (float) Math.sin(a);
            int gem = colorMode.is("Натуральный") ? gems[k % gems.length] : accent(gems[k % gems.length], k * 45);
            float sparkle = 0.85f + 0.15f * (float) Math.sin(t * 3 + k * 1.7f);
            mesh.specular = 1.0f;
            mesh.gem(ox * (R + 0.012f), 0.015f, oz * (R + 0.012f), ox, oz, 0.026f * sparkle + 0.004f, gem);
            mesh.specular = 0.7f;
        }

        // держава с крестом на макушке
        mesh.sphere(0, 0.19f, 0, 0.034f, 14, gold);
        mesh.box(0, 0.255f, 0, 0.007f, 0.036f, 0.007f, gold);
        mesh.box(0, 0.262f, 0, 0.022f, 0.007f, 0.007f, gold);
    }




    // ================================================================== Нимб

    private void halo(VertexConsumerProvider vcp, int seg, float t) {
        int gold = main(0xFFFFE07A, 0);
        float y = 0.2f + 0.018f * (float) Math.sin(t * 2f);
        float tilt = (float) Math.toRadians(12);
        int n = seg * 2;
        float R = 0.2f;
        float[][] ring = new float[n][];
        float[] rr = new float[n];
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n;
            ring[i] = tilted((float) Math.cos(a) * R, 0, (float) Math.sin(a) * R, tilt, y);
            rr[i] = 0.016f;
        }
        mesh.ambient = 0.85f;
        mesh.specular = 0.8f;
        mesh.tube(ring, rr, 8, true, (a, b) -> colorMode.is("Тема") ? ColorUtil.getColorHud((int) (b * 360)) | 0xFF000000 : gold);
        // свечение — аддитивный слой
        Mesh glow = glowMesh(vcp);
        float pulse = 0.75f + 0.25f * (float) Math.sin(t * 3f);
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            int c = colorMode.is("Тема") ? ColorUtil.getColorHud(i * 360 / n) | 0xFF000000 : gold;
            int mid = ColorUtil.applyAlpha(c, 0.55f * pulse), clear = c & 0x00FFFFFF;
            float[][] radii = {{R - 0.07f, R}, {R, R + 0.09f}};
            int[][] cols = {{clear, mid}, {mid, clear}};
            for (int k = 0; k < 2; k++) {
                float r0 = radii[k][0], r1 = radii[k][1];
                glow.quad4(tilted((float) Math.cos(a0) * r0, 0, (float) Math.sin(a0) * r0, tilt, y), tilted((float) Math.cos(a1) * r0, 0, (float) Math.sin(a1) * r0, tilt, y),
                        tilted((float) Math.cos(a1) * r1, 0, (float) Math.sin(a1) * r1, tilt, y), tilted((float) Math.cos(a0) * r1, 0, (float) Math.sin(a0) * r1, tilt, y),
                        cols[k][0], cols[k][0], cols[k][1], cols[k][1]);
            }
        }
        // искорки, бегущие по нимбу
        for (int k = 0; k < 5; k++) {
            double a = t * 1.3 + k * Math.PI * 2 / 5;
            float[] c = tilted((float) Math.cos(a) * R, 0.02f, (float) Math.sin(a) * R, tilt, y);
            float s = 0.022f;
            glow.quad4(p(c[0] - s, c[1], c[2]), p(c[0], c[1] + s, c[2]), p(c[0] + s, c[1], c[2]), p(c[0], c[1] - s, c[2]),
                    0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF);
        }
    }

    private static float[] tilted(float x, float y, float z, float tilt, float dy) {
        float c = (float) Math.cos(tilt), s = (float) Math.sin(tilt);
        return p(x, dy + y * c - z * s, y * s + z * c);
    }

    // ================================================================== Рога демона

    /**
     * Рога демона: растут из висков, сначала в стороны и назад, потом загибаются вверх и вперёд.
     * Толстое ребристое основание (годовые кольца), к кончику — тонкое и тёмное, кончик тлеет.
     */
    private void horns(int seg, float t) {
        boolean nat = colorMode.is("Натуральный");
        int base = nat ? 0xFF3A1414 : dark(main(0xFF3A1414, 0), 0.55f);
        int mid = nat ? 0xFF6E1B1B : main(0xFF6E1B1B, 90);
        int tipC = nat ? 0xFF120606 : dark(main(0xFF120606, 180), 0.3f);
        int ember = nat ? 0xFFFF5A2A : accent(0xFFFF5A2A, 30);
        mesh.specular = 0.6f;
        int n = 26;
        Mesh glow = glowMesh(mesh.vcp);
        for (int s = -1; s <= 1; s += 2) {
            // кривая Безье: висок → в сторону-назад → вверх → кончик вперёд
            float[] p0 = {s * 0.17f, -0.045f, -0.10f}, p1 = {s * 0.33f, 0.02f, -0.02f}, p2 = {s * 0.38f, 0.20f, 0.06f}, p3 = {s * 0.27f, 0.33f, -0.06f};
            float[][] path = new float[n][];
            float[] rad = new float[n];
            for (int i = 0; i < n; i++) {
                float u = i / (float) (n - 1), v = 1 - u;
                float b0 = v * v * v, b1 = 3 * v * v * u, b2 = 3 * v * u * u, b3 = u * u * u;
                path[i] = p(b0 * p0[0] + b1 * p1[0] + b2 * p2[0] + b3 * p3[0], b0 * p0[1] + b1 * p1[1] + b2 * p2[1] + b3 * p3[1],
                        b0 * p0[2] + b1 * p1[2] + b2 * p2[2] + b3 * p3[2]);
                // кольцевые наросты у основания чуть толще
                float ridge = u < 0.6f && i % 2 == 0 ? 0.006f * (1f - u / 0.6f) : 0f;
                rad[i] = 0.058f * (float) Math.pow(1 - u, 0.8f) + 0.0025f + ridge;
            }
            mesh.tube(path, rad, 10, false, (a, along) -> {
                int c = along < 0.5f ? ColorUtil.interpolateColor(base, mid, along * 2f) : ColorUtil.interpolateColor(mid, tipC, (along - 0.5f) * 2f);
                c |= 0xFF000000;
                return ((int) (along * (n - 1))) % 2 == 0 ? c : dark(c, 0.8f);
            });
            // тлеющий кончик
            float pulse = 0.55f + 0.45f * (float) Math.sin(t * 2.4f + s);
            star(glow, path[n - 1], 0.028f * pulse + 0.01f, ColorUtil.applyAlpha(ember, 0.75f * pulse));
        }
    }

    // ================================================================== Ведьмина шляпа

    private void witchHat(int seg) {
        int hat = main(0xFF2E1A47, 0), band = accent(0xFF8A3FFC, 90), buckle = colorMode.is("Натуральный") ? 0xFFFFC94D : accent(0xFFFFC94D, 180);
        mesh.specular = 0.2f;
        // тулья по обхвату головы (как у короны и шапки), поля — шире
        float R = 0.285f;
        int n = seg * 2;
        float r0 = R - 0.01f, r1 = 0.56f;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            float w0 = 0.024f * (float) Math.sin(a0 * 5), w1 = 0.024f * (float) Math.sin(a1 * 5);
            for (int k = 0; k < 3; k++) {
                float ra = r0 + (r1 - r0) * k / 3f, rb = r0 + (r1 - r0) * (k + 1) / 3f;
                float fa = (k / 3f) * (k / 3f), fb = ((k + 1) / 3f) * ((k + 1) / 3f);
                mesh.quad(p((float) Math.cos(a0) * ra, -0.03f + w0 * fa, (float) Math.sin(a0) * ra), p((float) Math.cos(a1) * ra, -0.03f + w1 * fa, (float) Math.sin(a1) * ra),
                        p((float) Math.cos(a1) * rb, -0.03f + w1 * fb, (float) Math.sin(a1) * rb), p((float) Math.cos(a0) * rb, -0.03f + w0 * fb, (float) Math.sin(a0) * rb), hat);
            }
        }
        // конус с заломленной назад верхушкой
        int m = 18;
        float[][] path = new float[m][];
        float[] rad = new float[m];
        for (int i = 0; i < m; i++) {
            float u = i / (float) (m - 1);
            path[i] = p(0, -0.03f + 0.52f * u - 0.07f * u * u * u, 0.03f * u + 0.22f * u * u * u);
            rad[i] = R * (float) Math.pow(1 - u, 1.15f) + 0.003f;
        }
        mesh.tube(path, rad, seg, false, (a, b) -> ColorUtil.interpolateColor(hat, dark(hat, 0.75f), b * 0.5f));
        // лента и пряжка спереди
        mesh.specular = 0.4f;
        mesh.revolve(0, 0, 0, new float[][]{{R + 0.004f, -0.02f}, {R - 0.02f, 0.05f}}, seg, (a, b) -> band);
        mesh.specular = 0.9f;
        float fz = -R - 0.002f;
        mesh.box(0, 0.0f, fz, 0.036f, 0.006f, 0.006f, buckle);
        mesh.box(0, 0.03f, fz + 0.012f, 0.036f, 0.006f, 0.006f, buckle);
        mesh.box(-0.032f, 0.015f, fz + 0.006f, 0.006f, 0.019f, 0.006f, buckle);
        mesh.box(0.032f, 0.015f, fz + 0.006f, 0.006f, 0.019f, 0.006f, buckle);
    }

    // ================================================================== покачивание от движения

    private float swayTilt = 0f, swayVel = 0f;
    private long swayNanos = 0L;

    /** Пружинное покачивание косметики: при беге шляпа отклоняется назад и пружинит. */
    private float sway(float limbDistance) {
        long now = System.nanoTime();
        float dt = swayNanos == 0L ? 0.016f : Math.min(0.05f, (now - swayNanos) / 1e9f);
        swayNanos = now;
        float target = MathHelper.clamp(limbDistance, 0f, 1f) * 9f;
        swayVel += (target - swayTilt) * 60f * dt;
        swayVel *= (float) Math.exp(-dt * 7f);
        swayTilt += swayVel * dt;
        return swayTilt;
    }





    // ================================================================== Крылья (спина)

    /** Вызывается из слоя модели уже в системе координат тела (0 — плечи, вниз — минус). */
    private final java.util.Map<Integer, double[]> flapPhases = new java.util.HashMap<>(); // id → {фаза, время}

    private float flapPhase(int id, float speed) {
        long now = System.nanoTime();
        double[] ph = flapPhases.computeIfAbsent(id, k -> new double[]{0, now});
        double dt = Math.min(0.1, (now - ph[1]) / 1e9);
        if (dt > 0) {
            ph[0] = (ph[0] + dt * speed) % (Math.PI * 2000);
            ph[1] = now;
        }
        if (flapPhases.size() > 64) flapPhases.clear();
        return (float) ph[0];
    }

    public void drawBack(Matrix4f m, VertexConsumerProvider vcp, PlayerEntityRenderState s, float limbDistance) {
        if (backMode.is("Нет")) return;
        // крылья не зависят от размера головного убора: свой ползунок, масштаб — от точки крепления (wing())
        setup(m, vcp);
        mesh.lift = -0.5f; // локальный Y = -Y модели: верх тела 0, низ −0.75
        mesh.ambient = 0.55f;
        mesh.specular = 0.3f;
        float t = (System.currentTimeMillis() % 1_000_000L) / 1000f;
        boolean anim = animations.get();
        // в лодке / на лошади / в вагонетке крылья плавно складываются и замирают — раньше они дёргались туда-сюда
        float rideFold = smoothFold(s.id, s.hasVehicle || s.isInSneakingPose);
        float still = s.hasVehicle ? smoothRide(s.id) : 0f;
        float limb = s.hasVehicle ? 0f : MathHelper.clamp(limbDistance, 0f, 1f);

        // анимации переключаются сами по ситуации и времени (плавно смешиваются), выбирать ничего не нужно
        float[] w = wingDirector(s.id, limb, t);
        float speedBase = w[0], speedRun = w[1], amp = w[2], skew = w[3], bias = w[4], lag = w[5], stretchEvery = 9f;
        float calm = 1f - still; // в транспорте взмахи затухают
        // взмахи: в покое — медленно "дышат", на бегу — чаще, в полёте на элитрах — раскрыты
        // фаза взмаха накапливается плавно: скорость меняется (идёшь/бежишь), а крыло не дёргается
        float speed = speedBase + limb * speedRun;
        float ph = anim ? flapPhase(s.id, speed) : 0f;
        // удар вниз быстрый, подъём медленный (как у птицы): искажаем фазу синуса
        float flap = anim ? (float) Math.sin(ph - skew * Math.sin(ph)) * amp * calm : 0f;
        float flapOuter = anim ? (float) Math.sin(ph - 0.75f - skew * Math.sin(ph - 0.75f)) * amp * calm : 0f;
        flapVel = anim ? (float) Math.cos(ph - skew * Math.sin(ph)) * amp * calm : 0f;
        // время от времени крылья "потягиваются" — раскрываются во всю ширь
        float st = anim ? (t % stretchEvery) : stretchEvery;
        stretch = st < 1.6f ? (float) Math.sin(st / 1.6f * Math.PI) : 0f;
        stretch = stretch * stretch * (3 - 2 * stretch) * calm;
        // при приседании и сидя — плотно сложены (плавно)
        sneakFold = rideFold;
        openBias = bias * calm;
        outerDelta = lag * (flapOuter - flap) + 0.06f * stretch;
        // за нагрудником (он толще тела на 1 пиксель) — иначе основание крыла прячется в броне
        float zOff = s.equippedChestStack != null && !s.equippedChestStack.isEmpty() ? 0.215f : 0.155f;
        wingScale = wingSize.get().floatValue();
        switch (backMode.get()) {
            case "Крылья демона" -> voxelDemon(vcp, t, flap, s.isGliding, zOff);
            default -> voxelAngel(vcp, t, flap, s.isGliding, zOff);
        }
        flushGlow();
    }

    private static float wingScale = 2f;
    /** Насколько внешняя часть крыла (кисть) раскрыта сильнее/слабее внутренней — даёт изгиб и волну. */
    private static float outerDelta = 0f;
    private static float flapVel = 0f, stretch = 0f, sneakFold = 0f, openBias = 0f;

    private final java.util.Map<Integer, float[]> folds = new java.util.HashMap<>(); // id → {сложенность, в транспорте, время}

    /** Плавно 0→1, когда игрок сел/присел, и обратно — без рывка крыльев. */
    // ------------------------------------------------------- "режиссёр" анимаций крыльев
    // {скорость в покое, прибавка на бегу, амплитуда, острота удара вниз, раскрытие, отставание кончика}
    private static final float[][] MOODS = {
            {1.6f, 4.5f, 1.0f, 0.38f, 0.00f, 0.14f},   // 0 обычные взмахи
            {0.9f, 1.6f, 0.35f, 0.38f, 0.32f, 0.22f},  // 1 парение
            {2.1f, 3.6f, 1.7f, 0.62f, 0.00f, 0.20f},   // 2 мощные взмахи
            {13f, 17f, 0.42f, 0.10f, 0.18f, 0.05f},    // 3 колибри (короткая дрожь)
            {1.4f, 3.2f, 0.9f, 0.38f, 0.00f, 0.40f},   // 4 волна
            {0.7f, 1.4f, 0.28f, 0.38f, -0.18f, 0.06f}, // 5 дыхание
            {2.4f, 5.5f, 1.25f, 0.50f, 0.12f, 0.18f},  // 6 взлёт
    };
    private static final int[] IDLE_MOODS = {0, 5, 4, 1, 5, 0};
    private final java.util.Map<Integer, float[]> directors = new java.util.HashMap<>(); // id → {6 параметров, настроение, до, время}
    private final java.util.Random moodRnd = new java.util.Random();

    /** Текущие параметры анимации крыльев: по ситуации (бег, прыжок, падение) или сменяющиеся настроения в покое. */
    private float[] wingDirector(int id, float limb, float t) {
        long nowNs = System.nanoTime();
        float[] d = directors.computeIfAbsent(id, k -> {
            float[] n = new float[9];
            System.arraycopy(MOODS[0], 0, n, 0, 6);
            n[6] = 0;
            n[7] = t + 4f;
            n[8] = nowNs / 1e9f;
            return n;
        });
        float now = nowNs / 1e9f;
        float dt = MathHelper.clamp(now - d[8], 0f, 0.1f);
        d[8] = now;
        int mood;
        net.minecraft.entity.Entity e = mc.world == null ? null : mc.world.getEntityById(id);
        if (e instanceof net.minecraft.entity.LivingEntity le && le.isGliding()) mood = 1;
        else if (e != null && !e.isOnGround() && e.getVelocity().y > 0.12) mood = 6;
        else if (e != null && !e.isOnGround() && e.getVelocity().y < -0.35) mood = 1;
        else if (e != null && e.isSprinting() && limb > 0.45f) mood = 2;
        else {
            // в покое настроения меняются сами: обычные, дыхание, волна, парение, иногда короткая дрожь "колибри"
            if (t > d[7] || t < d[7] - 30f) {
                boolean burst = moodRnd.nextFloat() < 0.12f && (int) d[6] != 3;
                d[6] = burst ? 3 : IDLE_MOODS[moodRnd.nextInt(IDLE_MOODS.length)];
                d[7] = t + (burst ? 1.1f : 5f + moodRnd.nextFloat() * 6f);
            }
            mood = (int) d[6];
        }
        float k = 1f - (float) Math.exp(-(mood == 3 ? 6f : 2.5f) * dt);
        float[] target = MOODS[mood];
        for (int i = 0; i < 6; i++) d[i] += (target[i] - d[i]) * k;
        if (directors.size() > 64) directors.clear();
        return d;
    }

    private float smoothFold(int id, boolean folded) {
        float[] f = foldState(id);
        f[0] += ((folded ? 1f : 0f) - f[0]) * f[3];
        return f[0];
    }

    private float smoothRide(int id) {
        float[] f = foldState(id);
        return f[1];
    }

    private float[] foldState(int id) {
        long now = System.nanoTime();
        float[] f = folds.computeIfAbsent(id, k -> new float[]{0f, 0f, now / 1e6f, 0f});
        float ms = now / 1e6f;
        float dt = Math.min(0.1f, Math.max(0f, (ms - f[2]) / 1000f));
        if (dt > 0f) {
            f[2] = ms;
            f[3] = 1f - (float) Math.exp(-7f * dt);
            boolean riding = mc.world != null && mc.world.getEntityById(id) instanceof net.minecraft.entity.Entity e && e.hasVehicle();
            f[1] += ((riding ? 1f : 0f) - f[1]) * f[3];
        }
        if (folds.size() > 64) folds.clear();
        return f;
    }

    /**
     * Перевод точки крыла в координаты тела. u — от тела наружу, v — вверх, w — смещение слоя
     * по нормали к плоскости крыла (чтобы перья лежали друг на друге, а не в одной плоскости).
     * open: 0 — крыло сложено назад вдоль спины, 1 — раскрыто в стороны.
     */
    private static float[] wing(float u, float v, float w, int side, float open, float zOff) {
        // плавный "сустав": после запястья (u≈0.4) крыло дополнительно отгибается — живой изгиб
        float k = MathHelper.clamp((u - 0.28f) / 0.3f, 0f, 1f);
        k = k * k * (3 - 2 * k);
        open = open + outerDelta * k + openBias;
        open = open * (1f - 0.85f * sneakFold) + stretch * (1f - open) * 0.9f;
        open = MathHelper.clamp(open, -0.15f, 1.3f);
        u *= wingScale;
        v *= wingScale;
        float ang = (float) Math.toRadians(70 - 52 * open);
        float cs = (float) Math.cos(ang), sn = (float) Math.sin(ang);
        float x = side * (0.06f + u * cs) - side * sn * w;
        float z = zOff + u * sn + v * 0.12f + cs * w;
        return p(x, -0.16f + v, z);
    }

    // ------------------------------------------------------------------ помощники крыльев


    /** Кружок в плоскости крыла. */
    private void wingDisk(Mesh ms, float cu, float cv, float r, float layer, int side, float open, float zOff, int cIn, int cOut) {
        int n = 12;
        for (int i = 0; i < n; i++) {
            double a0 = Math.PI * 2 * i / n, a1 = Math.PI * 2 * (i + 1) / n;
            float[] c = wing(cu, cv, layer, side, open, zOff);
            ms.quad4(c, wing(cu + (float) Math.cos(a0) * r, cv + (float) Math.sin(a0) * r, layer, side, open, zOff),
                    wing(cu + (float) Math.cos(a1) * r, cv + (float) Math.sin(a1) * r, layer, side, open, zOff), c, cIn, cOut, cOut, cIn);
        }
    }





    /** Контрольные точки контуров крыльев бабочки (u — наружу, v — вверх); первая — корень. */




    // ------------------------------------------------------------------ свечение

    private Mesh glowBatch;

    /**
     * Свечение копится в одну отложенную пачку и отправляется после всей основной геометрии
     * (flushGlow). Чередование слоёв квад за квадом давало тысячи отрисовок за кадр.
     */
    private Mesh glowMesh(VertexConsumerProvider vcp) {
        if (glowBatch == null) glowBatch = new Mesh();
        Mesh glow = glowBatch;
        glow.deferred = true;
        glow.vcp = vcp;
        glow.layer = ctr.Shaytan.modules.render.cosmetics.CosmeticLayers.GLOW;
        glow.m = mesh.m;
        glow.lift = mesh.lift;
        glow.alpha = mesh.alpha;
        glow.ambient = 1f;
        glow.specular = 0f;
        return glow;
    }

    private void flushGlow() {
        if (glowBatch != null) glowBatch.flush();
    }

    /** Далеко от камеры — без свечения и искр (их всё равно не видно), только сами крылья. */
    private boolean far() {
        Matrix4f m = mesh.m;
        float d2 = m.m30() * m.m30() + m.m31() * m.m31() + m.m32() * m.m32();
        return d2 > 22f * 22f;
    }

    /** Мягкая четырёхлучевая звёздочка (аддитивно). */
    private static void star(Mesh glow, float[] c, float s, int color) {
        int clear = color & 0x00FFFFFF;
        glow.quad4(p(c[0] - s, c[1], c[2]), p(c[0], c[1] + s * 2.2f, c[2]), p(c[0] + s, c[1], c[2]), p(c[0], c[1], c[2]), clear, clear, clear, color);
        glow.quad4(p(c[0] - s, c[1], c[2]), p(c[0], c[1] - s * 2.2f, c[2]), p(c[0] + s, c[1], c[2]), p(c[0], c[1], c[2]), clear, clear, clear, color);
        glow.quad4(p(c[0], c[1] - s, c[2]), p(c[0] + s * 2.2f, c[1], c[2]), p(c[0], c[1] + s, c[2]), p(c[0], c[1], c[2]), clear, clear, clear, color);
        glow.quad4(p(c[0], c[1] - s, c[2]), p(c[0] - s * 2.2f, c[1], c[2]), p(c[0], c[1] + s, c[2]), p(c[0], c[1], c[2]), clear, clear, clear, color);
    }
    // ================================================================== Шапка Санты

    private void santaHat(int seg, float t, float limbDistance) {
        int red = main(0xFFD3122A, 0), fur = accent(0xFFFAFAF7, 90);
        mesh.specular = 0.15f;
        // мягкий колпак, кончик свисает назад и покачивается при ходьбе
        int n = 16;
        float swing = (float) Math.sin(t * 2.4f) * 0.025f + limbDistance * 0.04f;
        float[][] path = new float[n][];
        float[] rad = new float[n];
        for (int i = 0; i < n; i++) {
            float u = i / (float) (n - 1);
            path[i] = p((float) Math.sin(u * 3) * swing, 0.02f + 0.30f * u - 0.16f * u * u * u, 0.02f + 0.24f * u * u);
            rad[i] = 0.258f * (float) Math.pow(1 - u, 0.9f) + 0.012f;
        }
        mesh.tube(path, rad, seg, false, (a, b) -> ColorUtil.interpolateColor(red, dark(red, 0.75f), b * 0.4f) | 0xFF000000);
        // пушистый отворот — "мохнатый" тор с неровной поверхностью
        int m = seg * 2;
        float[][] ring = new float[m][];
        float[] rr = new float[m];
        for (int i = 0; i < m; i++) {
            double a = Math.PI * 2 * i / m;
            ring[i] = p((float) Math.cos(a) * 0.272f, 0.02f, (float) Math.sin(a) * 0.272f);
            rr[i] = 0.036f + 0.005f * (float) Math.sin(a * 9);
        }
        mesh.tube(ring, rr, 9, true, (a, b) -> fur);
        // помпон
        float[] tip = path[n - 1];
        mesh.sphere(tip[0], tip[1] - 0.01f, tip[2] + 0.02f, 0.055f, 12, fur);
    }



    // ================================================================== воксельные крылья (по референсу)

    private final ctr.Shaytan.modules.render.cosmetics.VoxelWings vox = new ctr.Shaytan.modules.render.cosmetics.VoxelWings();
    private long voxBuiltAt = 0L;
    private int voxKind = 0;

    /**
     * Рисует сетку вокселей как кубики в плоскости крыла. Грани между соседями одного слоя
     * не рисуются (меньше геометрии, чистый силуэт), слои стоят на разной глубине.
     */
    private void renderVoxels(int side, float open, float zOff) {
        renderVoxels(side, open, zOff, null, 0, 0f);
    }

    // кэш узлов сетки: каждый угол кубика считается один раз за кадр (раньше — до 8 раз)
    private static final int GW = ctr.Shaytan.modules.render.cosmetics.VoxelWings.W + 1, GH = ctr.Shaytan.modules.render.cosmetics.VoxelWings.H + 1, GL = 8;
    private final float[][] ptCache = new float[GW * GH * GL][];
    private final int[] ptStamp = new int[GW * GH * GL];
    private int stamp = 0;

    private float[] node(int gi, int gj, int level, float w, int side, float open, float zOff) {
        int k = ((gi - ctr.Shaytan.modules.render.cosmetics.VoxelWings.I0) * GH + (gj - ctr.Shaytan.modules.render.cosmetics.VoxelWings.J0)) * GL + level;
        if (ptStamp[k] == stamp) return ptCache[k];
        float c = ctr.Shaytan.modules.render.cosmetics.VoxelWings.C;
        float[] p = wing(gi * c, gj * c, w, side, open, zOff);
        ptCache[k] = p;
        ptStamp[k] = stamp;
        return p;
    }

    /**
     * Сетка вокселей как кубики. Грани между соседями одного слоя не рисуются, узлы сетки
     * кэшируются, ореол — одна полоса на открытую грань силуэта (а не 6-угольник на воксель).
     */
    private void renderVoxels(int side, float open, float zOff, Mesh glow, int glowColor, float glowAlpha) {
        stamp++;
        float c = ctr.Shaytan.modules.render.cosmetics.VoxelWings.C;
        float th = c * wingScale * 0.8f;
        int gc = glow != null ? ColorUtil.applyAlpha(glowColor, glowAlpha) : 0, clear = glowColor & 0x00FFFFFF;
        float fr = c * 2.4f; // ширина ореола
        for (int i = ctr.Shaytan.modules.render.cosmetics.VoxelWings.I0; i <= ctr.Shaytan.modules.render.cosmetics.VoxelWings.I1; i++) {
            for (int j = ctr.Shaytan.modules.render.cosmetics.VoxelWings.J0; j <= ctr.Shaytan.modules.render.cosmetics.VoxelWings.J1; j++) {
                int k = ctr.Shaytan.modules.render.cosmetics.VoxelWings.idx(i, j);
                int col = vox.color[k];
                if (col == 0) continue;
                int lay = vox.layer[k];
                float wc = lay * c * wingScale * 0.55f;
                float wa = wc - th / 2f, wb = wc + th / 2f;
                int la = lay * 2, lb = lay * 2 + 1;
                float[] a0 = node(i, j, la, wa, side, open, zOff), a1 = node(i + 1, j, la, wa, side, open, zOff), a2 = node(i + 1, j + 1, la, wa, side, open, zOff), a3 = node(i, j + 1, la, wa, side, open, zOff);
                float[] b0 = node(i, j, lb, wb, side, open, zOff), b1 = node(i + 1, j, lb, wb, side, open, zOff), b2 = node(i + 1, j + 1, lb, wb, side, open, zOff), b3 = node(i, j + 1, lb, wb, side, open, zOff);
                mesh.quad(b0, b1, b2, b3, col);                       // спинка (видна сзади)
                mesh.quad(a0, a1, a2, a3, dark(col, 0.86f));          // брюшная сторона
                boolean eL = !vox.has(i - 1, j), eR = !vox.has(i + 1, j), eD = !vox.has(i, j - 1), eU = !vox.has(i, j + 1);
                if (eL || !sameLayer(i - 1, j, lay)) mesh.quad(a0, a3, b3, b0, dark(col, 0.78f));
                if (eR || !sameLayer(i + 1, j, lay)) mesh.quad(a1, a2, b2, b1, dark(col, 0.78f));
                if (eD || !sameLayer(i, j - 1, lay)) mesh.quad(a0, a1, b1, b0, dark(col, 0.7f));
                if (eU || !sameLayer(i, j + 1, lay)) mesh.quad(a3, a2, b2, b3, ColorUtil.interpolateColor(col, 0xFFFFFFFF, 0.15f) | 0xFF000000);
                if (glow == null) continue;
                // ореол наружу от каждой открытой грани силуэта
                float u0 = i * c, u1 = (i + 1) * c, v0 = j * c, v1 = (j + 1) * c, wg = wb + 0.004f;
                if (eL) glow.quad4(b0, b3, wing(u0 - fr, v1, wg, side, open, zOff), wing(u0 - fr, v0, wg, side, open, zOff), gc, gc, clear, clear);
                if (eR) glow.quad4(b1, b2, wing(u1 + fr, v1, wg, side, open, zOff), wing(u1 + fr, v0, wg, side, open, zOff), gc, gc, clear, clear);
                if (eD) glow.quad4(b0, b1, wing(u1, v0 - fr, wg, side, open, zOff), wing(u0, v0 - fr, wg, side, open, zOff), gc, gc, clear, clear);
                if (eU) glow.quad4(b3, b2, wing(u1, v1 + fr, wg, side, open, zOff), wing(u0, v1 + fr, wg, side, open, zOff), gc, gc, clear, clear);
            }
        }
    }


    private boolean sameLayer(int i, int j, int lay) {
        if (!vox.has(i, j)) return false;
        return vox.layer[ctr.Shaytan.modules.render.cosmetics.VoxelWings.idx(i, j)] == lay;
    }

    private void voxelAngel(VertexConsumerProvider vcp, float t, float flap, boolean gliding, float zOff) {
        boolean anim = animations.get();
        boolean nat = colorMode.is("Натуральный");
        int white = nat ? 0xFFF4F6FF : ColorUtil.interpolateColor(main(0, 0), 0xFFFFFFFF, 0.75f) | 0xFF000000;
        int lav = nat ? 0xFFAAB4EC : ColorUtil.interpolateColor(main(0, 0), 0xFFFFFFFF, 0.35f) | 0xFF000000;
        int deep = nat ? 0xFF7F8AD0 : dark(main(0, 0), 0.75f);
        int gold = nat ? 0xFFF0D6A0 : accent(0xFFF0D6A0, 140);
        float open = gliding ? 1f : 0.38f + 0.2f * flap;
        long nowMs = System.currentTimeMillis();
        if (nowMs - voxBuiltAt > 50L || voxKind != 1) {
            vox.buildAngel(anim ? t : 0f, open, white, lav, deep, gold);
            voxBuiltAt = nowMs;
            voxKind = 1;
        }
        mesh.specular = 0.22f;
        mesh.ambient = 0.72f; // перья словно светятся изнутри
        Mesh glow = glowMesh(vcp);
        float unit = 1f / wingScale;
        for (int side = -1; side <= 1; side += 2) {
            // мягкое свечение за крылом
            wingDisk(glow, 0.32f, 0.08f, 0.62f, -0.03f, side, open, zOff, ColorUtil.applyAlpha(lav, 0.10f + 0.05f * (float) Math.sin(t * 1.7f)), lav & 0xFFFFFF);
            float halo = 0.16f + (anim ? 0.06f * (float) Math.sin(t * 2.2f) : 0f);
            boolean farAway = far();
            renderVoxels(side, open, zOff, farAway ? null : glow, nat ? 0xFFCFDBFF : ColorUtil.interpolateColor(main(0, 0), 0xFFFFFFFF, 0.5f) | 0xFF000000, halo);
            if (farAway) continue;
            // большое мягкое сияние вокруг всего крыла
            wingDisk(glow, 0.38f, -0.05f, 0.95f, -0.05f, side, open, zOff, ColorUtil.applyAlpha(0xFFDCE4FF, 0.07f + 0.03f * (float) Math.sin(t * 1.3f)), 0x00DCE4FF);
            if (!anim) continue;
            // искры на кончиках маховых — мерцают
            for (int k = 0; k < 6; k++) {
                float f = k / 5f;
                float[] a = ctr.Shaytan.modules.render.cosmetics.VoxelWings.angelArm(0.45f + 0.55f * f);
                double ang = Math.toRadians(-98 + 38 * f * (0.8f + 0.4f * open));
                float len = 0.62f + 0.30f * f;
                float tw = (float) Math.pow(Math.max(0, Math.sin(t * 2.5f + k * 1.9f + side)), 6);
                if (tw < 0.05f) continue;
                star(glow, wing(a[0] + (float) Math.cos(ang) * len, a[1] + (float) Math.sin(ang) * len, 0.03f, side, open, zOff),
                        0.035f * tw, ColorUtil.applyAlpha(0xFFFFFFFF, tw));
            }
            // при ударе вниз срываются искры, отдельные пёрышки медленно падают
            if (flapVel < -0.2f) {
                for (int k = 0; k < 4; k++) {
                    float ph2 = (t * 2.2f + k / 4f) % 1f;
                    float[] a = ctr.Shaytan.modules.render.cosmetics.VoxelWings.angelArm(0.7f + 0.07f * k);
                    star(glow, wing(a[0] + 0.3f + ph2 * 0.1f, a[1] - 0.8f - ph2 * 0.25f, 0.03f, side, open, zOff),
                            0.025f * (1 - ph2) * -flapVel, ColorUtil.applyAlpha(white, 0.9f * (1 - ph2)));
                }
            }
            for (int k = 0; k < 3; k++) {
                float ph = (t * 0.3f + k / 3f + (side > 0 ? 0.17f : 0)) % 1f;
                float u = 0.15f + 0.4f * ((k * 0.37f) % 1f) + (float) Math.sin(t * 2 + k) * 0.04f;
                float v = -0.55f - ph * 0.6f;
                // маленькое падающее пёрышко — 2 вокселя, кружится
                float sz = ctr.Shaytan.modules.render.cosmetics.VoxelWings.C * 1.2f;
                float rot = t * 3 + k;
                float cr = (float) Math.cos(rot) * sz, sr = (float) Math.sin(rot) * sz;
                int fc = ColorUtil.applyAlpha(white, 1f - ph * ph);
                glow.quad4(wing(u - cr, v - sr, 0.02f, side, open, zOff), wing(u - sr * 0.3f, v + cr * 0.3f, 0.02f, side, open, zOff),
                        wing(u + cr, v + sr, 0.02f, side, open, zOff), wing(u + sr * 0.3f, v - cr * 0.3f, 0.02f, side, open, zOff), fc, fc, fc, fc);
            }
        }
    }

    private void voxelDemon(VertexConsumerProvider vcp, float t, float flap, boolean gliding, float zOff) {
        boolean anim = animations.get();
        boolean nat = colorMode.is("Натуральный");
        int memHi = nat ? 0xFFD72446 : accent(0xFFD72446, 0);
        int mem = nat ? 0xFF96102E : main(0xFF96102E, 0);
        int memDark = nat ? 0xFF2E0A22 : dark(main(0xFF96102E, 0), 0.3f);
        int bone = 0xFF1E1422, boneHi = 0xFF46344E;
        int claw = nat ? 0xFFFF465F : accent(0xFFFF465F, 30);
        float open = gliding ? 1f : 0.42f + 0.22f * flap;
        // перепонка натягивается при ударе вниз и провисает при подъёме
        long nowMs = System.currentTimeMillis();
        if (nowMs - voxBuiltAt > 50L || voxKind != 2) {
            vox.buildDemon(0.13f + (anim ? 0.05f * flapVel : 0f), memDark, mem, memHi, bone, boneHi, claw);
            voxBuiltAt = nowMs;
            voxKind = 2;
        }
        mesh.specular = 0.45f;
        mesh.ambient = 0.55f;
        Mesh glow = glowMesh(vcp);
        for (int side = -1; side <= 1; side += 2) {
            wingDisk(glow, 0.36f, 0.05f, 0.6f, -0.03f, side, open, zOff, ColorUtil.applyAlpha(mem, 0.10f + 0.04f * (float) Math.sin(t * 2.1f)), mem & 0xFFFFFF);
            float ember = 0.14f + (anim ? 0.08f * (float) Math.sin(t * 3.1f) : 0f);
            boolean farAway = far();
            renderVoxels(side, open, zOff, farAway ? null : glow, memHi, ember);
            if (farAway) continue;
            // светящиеся когти
            for (int k = 0; k < ctr.Shaytan.modules.render.cosmetics.VoxelWings.D_TIPS.length; k++) {
                float[] tp = ctr.Shaytan.modules.render.cosmetics.VoxelWings.D_TIPS[k];
                float pulse = anim ? 0.6f + 0.4f * (float) Math.sin(t * 3 + k) : 0.8f;
                star(glow, wing(tp[0], tp[1], 0.03f, side, open, zOff), 0.03f * pulse, ColorUtil.applyAlpha(claw, 0.8f * pulse));
            }
            // тлеющие искры, поднимающиеся с рваного края
            if (anim) {
                for (int k = 0; k < 5; k++) {
                    float ph = (t * 0.5f + k / 5f + (side > 0 ? 0.13f : 0)) % 1f;
                    float[] tp = ctr.Shaytan.modules.render.cosmetics.VoxelWings.D_TIPS[k % ctr.Shaytan.modules.render.cosmetics.VoxelWings.D_TIPS.length];
                    star(glow, wing(tp[0] - 0.08f, tp[1] + 0.1f + ph * 0.5f, 0.03f, side, open, zOff), 0.02f * (1 - ph), ColorUtil.applyAlpha(memHi, 0.9f * (1 - ph)));
                }
            }
        }
    }
}
