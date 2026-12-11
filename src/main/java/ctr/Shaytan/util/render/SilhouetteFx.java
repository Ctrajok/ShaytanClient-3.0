package ctr.Shaytan.util.render;

import com.mojang.blaze3d.platform.GlConst;
import com.mojang.blaze3d.systems.RenderSystem;
import ctr.Shaytan.util.render.providers.ResourceProvider;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.gl.GlUniform;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gl.SimpleFramebuffer;
import net.minecraft.client.render.BufferBuilder;
import net.minecraft.client.render.BufferRenderer;
import net.minecraft.client.render.OutlineVertexConsumerProvider;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.Tessellator;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.client.util.BufferAllocator;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;

import java.util.LinkedHashMap;
import java.util.function.BiPredicate;

/**
 * Общая маска силуэта для эффектов вокруг рук и игроков (ItemGlow, HandAura).
 *
 * Силуэт рисует ванильный {@link OutlineVertexConsumerProvider} — им игра рисует контуры светящихся мобов, он
 * повторяет всю геометрию модели (броня, предметы, косметика) и сам вырезает прозрачные пиксели текстур. На время
 * прохода его цель подменяется на нашу маску (MixinWorldRenderer#getEntityOutlinesFramebuffer), а обычные слои
 * выбрасываются. Цвет силуэта эффект выбирает сам: r — сам силуэт, g/b — свои данные (HandAura хранит в g высоту пара).
 *
 * Эффекты идут по очереди в потоке отрисовки и дорисовывают всё до выхода, поэтому буферы одни на всех.
 *
 * Игроков (HandAura) повторно не рисуем: в основном проходе сущностей их провайдер вершин оборачивается {@link #tee} —
 * игрок рисуется как обычно, а силуэт той же геометрии ещё и копится в отложенном буфере ({@link DeferredImmediate});
 * в конце мира он рисуется в маску так же, как раньше рисовалась повторная отрисовка (те же матрицы и проверка глубины).
 * Так ванилла рисует контуры светящихся мобов — только её буфер рисует каждый слой сразу, а наш ждёт конца мира.
 */
public final class SilhouetteFx {
    private SilhouetteFx() {
    }

    /** Идёт проход маски: MixinHeldItemRenderer спрашивает {@link #handFilter}, какие руки рисовать. */
    public static boolean maskPass;
    /** Цель для ванильного OUTLINE_TARGET на время прохода маски (null — обычная игра). */
    public static Framebuffer maskTarget;
    /** Проход маски рук от первого лица: какие руки рисовать (null — никакие). */
    public static BiPredicate<Hand, ItemStack> handFilter;

    private static SimpleFramebuffer mask, blurA, blurB;
    /**
     * Пары буферов размытия — свои для каждого уменьшения. HandAura и ItemGlow могут стоять на разном качестве
     * (div 4 и 2) и идут в одном кадре: с общей парой буферы пересоздавались бы дважды за кадр.
     */
    private static final SimpleFramebuffer[][] BLUR_SETS = new SimpleFramebuffer[9][];
    private static OutlineVertexConsumerProvider outline;
    private static MaskImmediate immediate;
    /** Родитель провайдера контуров: куда идёт обычная геометрия (в проходе маски — никуда, в основном — в игру). */
    private static SwitchImmediate parent;
    /** Отложенные силуэты (null — аксессор не применился, работаем старым способом: повторной отрисовкой). */
    private static DeferredImmediate deferred;
    private static final SinkImmediate SINK = new SinkImmediate();

    public static SimpleFramebuffer mask() {
        return mask;
    }

    /** Размытая маска (после {@link #blur}). */
    public static SimpleFramebuffer blurred() {
        return blurB;
    }

    /** Свободный буфер размера размытия (после {@link #blur} его можно занять своим проходом). */
    public static SimpleFramebuffer spare() {
        return blurA;
    }

    /** Поставщик вершин для прохода маски: всё, что умеет контур, идёт в маску; остальное — никуда. */
    public static VertexConsumerProvider.Immediate consumers() {
        ensureProviders();
        return immediate;
    }

    /** Цвет силуэта для следующих моделей (0..255). */
    public static void color(int r, int g, int b) {
        ensureProviders();
        outline.setColor(r, g, b, 255);
    }

    private static void ensureProviders() {
        if (immediate != null) return;
        parent = new SwitchImmediate();
        outline = new OutlineVertexConsumerProvider(parent);
        try {
            DeferredImmediate d = new DeferredImmediate();
            ((ctr.Shaytan.mixin.iface.OutlineVertexConsumerProviderAccessor) outline).shaytan$setPlainDrawer(d);
            deferred = d;
        } catch (Throwable t) {
            deferred = null;
            System.err.println("[Shaytan] SilhouetteFx: силуэты из основного прохода недоступны (" + t + "), маска — повторной отрисовкой");
        }
        immediate = new MaskImmediate(outline);
    }

    /** Можно ли собирать силуэты игроков прямо из основного прохода сущностей (без повторной отрисовки). */
    public static boolean canCapture() {
        ensureProviders();
        return deferred != null;
    }

    /**
     * Провайдер для основного прохода цели: всё рисуется в игру как обычно, а силуэт (цветом {@link #color}) ещё и
     * копится до {@link #drawMask}. Обязательно закрыть {@link #endTee()}.
     */
    public static VertexConsumerProvider tee(VertexConsumerProvider real) {
        ensureProviders();
        parent.target = real;
        return outline;
    }

    public static void endTee() {
        if (parent != null) parent.target = SINK;
    }

    /** Выбросить накопленные силуэты (начало кадра мира, ошибка). */
    public static void discardDeferred() {
        if (deferred != null) deferred.discard();
    }

    /** Буферы под размер кадра; размытие — в div раз меньше. */
    public static void fit(int w, int h, int div) {
        int d = Math.max(1, Math.min(BLUR_SETS.length - 1, div));
        int lw = Math.max(1, w / d), lh = Math.max(1, h / d);
        mask = fit(mask, w, h, true);
        SimpleFramebuffer[] set = BLUR_SETS[d];
        if (set == null) set = BLUR_SETS[d] = new SimpleFramebuffer[2];
        set[0] = fit(set[0], lw, lh, false);
        set[1] = fit(set[1], lw, lh, false);
        blurA = set[0];
        blurB = set[1];
    }

    /**
     * Нарисовать силуэт в маску. drawMask рисует модели в {@link #consumers()} (и сам вызывает draw, если это не
     * HeldItemRenderer). depthTest — силуэт прячется за блоками (глубина кадра копируется в маску).
     */
    public static void drawMask(Framebuffer main, Runnable drawMask, BiPredicate<Hand, ItemStack> hands, boolean depthTest) {
        mask.setClearColor(0f, 0f, 0f, 0f);
        mask.clear();
        if (depthTest) mask.copyDepthFrom(main);
        main.beginWrite(false);
        maskPass = true;
        maskTarget = mask;
        handFilter = hands;
        try {
            // слой контура сам глубину не трогает ("always") — включаем свою проверку на время прохода
            if (depthTest) {
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GlConst.GL_LEQUAL);
                RenderSystem.enablePolygonOffset();
                RenderSystem.polygonOffset(-1f, -10f);
            } else {
                RenderSystem.disableDepthTest();
            }
            drawMask.run();
        } finally {
            maskPass = false;
            maskTarget = null;
            handFilter = null;
            if (depthTest) {
                RenderSystem.polygonOffset(0f, 0f);
                RenderSystem.disablePolygonOffset();
            }
            RenderSystem.depthFunc(GlConst.GL_LEQUAL);
            main.beginWrite(false);
        }
    }

    /** Размыть маску (r — радиус в текселях уменьшенного буфера): mask → blurA (X) → blurB (Y). */
    public static void blur(float r) {
        RenderSystem.disableBlend();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        blurPass(mask, blurA, 1f / blurA.textureWidth, 0f, r);
        blurPass(blurA, blurB, 0f, 1f / blurB.textureHeight, r);
    }

    private static void blurPass(SimpleFramebuffer src, SimpleFramebuffer dst, float sx, float sy, float r) {
        ShaderProgram sh = RenderSystem.setShader(ResourceProvider.HANDGLOW_BLUR_KEY);
        if (sh == null) throw new IllegalStateException("handglow_blur shader missing");
        dst.beginWrite(true);
        RenderSystem.setShaderTexture(0, src.getColorAttachment());
        set(sh, "Step", sx, sy);
        set(sh, "Radius", r);
        quad();
    }

    /** Полноэкранный квадрат в координатах -1..1 (вершинный шейдер kawase). */
    public static void quad() {
        BufferBuilder bb = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION);
        bb.vertex(-1f, -1f, 0f);
        bb.vertex(1f, -1f, 0f);
        bb.vertex(1f, 1f, 0f);
        bb.vertex(-1f, 1f, 0f);
        BufferRenderer.drawWithGlobalProgram(bb.end());
    }

    public static void set(ShaderProgram sh, String name, float... v) {
        GlUniform u = sh.getUniform(name);
        if (u == null) return;
        if (v.length == 1) u.set(v[0]);
        else if (v.length == 2) u.set(v[0], v[1]);
        else u.set(v[0], v[1], v[2]);
    }

    /** Вернуть состояние после сборки поверх кадра. */
    public static void restore(Framebuffer main) {
        maskPass = false;
        maskTarget = null;
        handFilter = null;
        endTee();
        RenderSystem.setShaderTexture(2, 0);
        RenderSystem.setShaderTexture(1, 0);
        RenderSystem.setShaderTexture(0, 0);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
        main.beginWrite(true);
    }

    private static SimpleFramebuffer fit(SimpleFramebuffer fb, int w, int h, boolean depth) {
        if (fb == null) {
            fb = new SimpleFramebuffer(w, h, depth);
            fb.setTexFilter(GlConst.GL_LINEAR);
        } else if (fb.textureWidth != w || fb.textureHeight != h) {
            fb.resize(w, h);
            fb.setTexFilter(GlConst.GL_LINEAR);
        }
        return fb;
    }

    /** Буфер, который всё выбрасывает: обычные слои модели во время прохода маски. */
    private static final VertexConsumer NOOP = new VertexConsumer() {
        @Override public VertexConsumer vertex(float x, float y, float z) { return this; }
        @Override public VertexConsumer color(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer texture(float u, float v) { return this; }
        @Override public VertexConsumer overlay(int u, int v) { return this; }
        @Override public VertexConsumer light(int u, int v) { return this; }
        @Override public VertexConsumer normal(float x, float y, float z) { return this; }
    };

    private static final class SinkImmediate extends VertexConsumerProvider.Immediate {
        SinkImmediate() {
            super(new BufferAllocator(256), new LinkedHashMap<>());
        }

        @Override public VertexConsumer getBuffer(RenderLayer layer) { return NOOP; }
        @Override public void drawCurrentLayer() { }
        @Override public void draw() { }
        @Override public void draw(RenderLayer layer) { }
    }

    /** Родитель провайдера контуров с переключаемой целью (по умолчанию — никуда). */
    private static final class SwitchImmediate extends VertexConsumerProvider.Immediate {
        VertexConsumerProvider target = SINK;

        SwitchImmediate() {
            super(new BufferAllocator(256), new LinkedHashMap<>());
        }

        @Override public VertexConsumer getBuffer(RenderLayer layer) { return target.getBuffer(layer); }
        @Override public void drawCurrentLayer() { }
        @Override public void draw() { }
        @Override public void draw(RenderLayer layer) { }
    }

    /**
     * Рисовальщик силуэтов, который ничего не рисует до {@link #draw()}: у каждого слоя (текстуры) свой буфер, смена слоя
     * не вызывает отрисовку. Так силуэты всех целей за проход сущностей рисуются в маску разом, в конце мира.
     */
    private static final class DeferredImmediate extends VertexConsumerProvider.Immediate {
        private final java.util.Map<RenderLayer, BufferAllocator> allocators = new java.util.HashMap<>();
        private final java.util.LinkedHashMap<RenderLayer, net.minecraft.client.render.BufferBuilder> open = new java.util.LinkedHashMap<>();

        DeferredImmediate() {
            super(new BufferAllocator(256), new LinkedHashMap<>());
        }

        @Override
        public VertexConsumer getBuffer(RenderLayer layer) {
            net.minecraft.client.render.BufferBuilder b = open.get(layer);
            if (b != null) return b;
            BufferAllocator a = allocators.get(layer);
            if (a == null) {
                // слоёв (текстур скинов, брони, атласа) немного; если их набралось слишком много — начинаем заново
                if (allocators.size() >= 64 && open.isEmpty()) release();
                a = new BufferAllocator(Math.max(1536, layer.getExpectedBufferSize()));
                allocators.put(layer, a);
            }
            b = new net.minecraft.client.render.BufferBuilder(a, layer.getDrawMode(), layer.getVertexFormat());
            open.put(layer, b);
            return b;
        }

        @Override public void drawCurrentLayer() { }

        @Override
        public void draw() {
            for (java.util.Map.Entry<RenderLayer, net.minecraft.client.render.BufferBuilder> e : open.entrySet()) {
                net.minecraft.client.render.BuiltBuffer built = e.getValue().endNullable();
                if (built != null) e.getKey().draw(built);
            }
            open.clear();
        }

        @Override
        public void draw(RenderLayer layer) {
            net.minecraft.client.render.BufferBuilder b = open.remove(layer);
            if (b == null) return;
            net.minecraft.client.render.BuiltBuffer built = b.endNullable();
            if (built != null) layer.draw(built);
        }

        void discard() {
            for (net.minecraft.client.render.BufferBuilder b : open.values()) {
                net.minecraft.client.render.BuiltBuffer built = b.endNullable();
                if (built != null) built.close();
            }
            open.clear();
        }

        private void release() {
            for (BufferAllocator a : allocators.values()) a.close();
            allocators.clear();
        }
    }

    /** То, что получает отрисовка во втором проходе: силуэт идёт в маску. */
    private static final class MaskImmediate extends VertexConsumerProvider.Immediate {
        private final OutlineVertexConsumerProvider outline;

        MaskImmediate(OutlineVertexConsumerProvider outline) {
            super(new BufferAllocator(256), new LinkedHashMap<>());
            this.outline = outline;
        }

        @Override public VertexConsumer getBuffer(RenderLayer layer) { return outline.getBuffer(layer); }
        @Override public void drawCurrentLayer() { }
        @Override public void draw() { outline.draw(); }
        @Override public void draw(RenderLayer layer) { outline.draw(); }
    }
}
