package ctr.Shaytan.util.render;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.*;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.EntityRenderState;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.AirBlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.util.render.providers.ResourceProvider;

import java.util.*;

@SuppressWarnings("All")
public class RenderAddon implements IMinecraft {
    private static AbstractClientPlayerEntity fakePlayer;

    public static void renderFakePlayer(Vec3d defensivePos, boolean fakelags, boolean isAccumulatingPackets, EventRender3D render) {
        if (defensivePos == null || !fakelags || !isAccumulatingPackets)
            return;

        if (fakePlayer == null) {
            createFakePlayer();
        }

        double x = defensivePos.x;
        double y = defensivePos.y;
        double z = defensivePos.z;
        fakePlayer.updatePosition(x, y, z);
        fakePlayer.prevX = x;
        fakePlayer.prevY = y;
        fakePlayer.prevZ = z;
        fakePlayer.lastRenderX = x;
        fakePlayer.lastRenderY = y;
        fakePlayer.lastRenderZ = z;

        fakePlayer.setYaw(mc.player.getYaw());
        fakePlayer.setPitch(mc.player.getPitch());
        fakePlayer.headYaw = mc.player.headYaw;
        fakePlayer.bodyYaw = mc.player.bodyYaw;

        var dispatcher = mc.getEntityRenderDispatcher();
        var rawRenderer = dispatcher.getRenderer(fakePlayer);
        @SuppressWarnings("unchecked")
        var renderer = (EntityRenderer<AbstractClientPlayerEntity, EntityRenderState>) rawRenderer;

        var state = renderer.createRenderState();
        renderer.updateRenderState(fakePlayer, state, render.getDeltatick().getTickDelta(true));

        var matrices = render.getMatrixStack();
        var vertexConsumers = mc.getBufferBuilders().getEntityVertexConsumers();

        matrices.push();
        matrices.translate(state.x - dispatcher.camera.getPos().x, state.y - dispatcher.camera.getPos().y, state.z - dispatcher.camera.getPos().z);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, 0.35f);

        renderer.render(state, matrices, vertexConsumers, 15728880);

        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();

        vertexConsumers.draw();
        matrices.pop();
    }

    public static void renderDummyPlayer(Vec3d pos, float yaw, float pitch, EventRender3D render) {
        if (pos == null || mc.player == null || mc.world == null) return;

        if (fakePlayer == null) {
            createFakePlayer();
        }

        double x = pos.x;
        double y = pos.y;
        double z = pos.z;
        fakePlayer.updatePosition(x, y, z);
        fakePlayer.prevX = x;
        fakePlayer.prevY = y;
        fakePlayer.prevZ = z;
        fakePlayer.lastRenderX = x;
        fakePlayer.lastRenderY = y;
        fakePlayer.lastRenderZ = z;

        fakePlayer.setYaw(yaw);
        fakePlayer.setPitch(pitch);
        fakePlayer.headYaw = yaw;
        fakePlayer.bodyYaw = yaw;

        var dispatcher = mc.getEntityRenderDispatcher();
        var rawRenderer = dispatcher.getRenderer(fakePlayer);
        @SuppressWarnings("unchecked")
        var renderer = (EntityRenderer<AbstractClientPlayerEntity, EntityRenderState>) rawRenderer;

        var state = renderer.createRenderState();
        renderer.updateRenderState(fakePlayer, state, render.getDeltatick().getTickDelta(true));

        var matrices = render.getMatrixStack();
        var vertexConsumers = mc.getBufferBuilders().getEntityVertexConsumers();

        matrices.push();
        matrices.translate(state.x - dispatcher.camera.getPos().x, state.y - dispatcher.camera.getPos().y, state.z - dispatcher.camera.getPos().z);

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);

        renderer.render(state, matrices, vertexConsumers, 15728880);

        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        RenderSystem.disableBlend();

        vertexConsumers.draw();
        matrices.pop();
    }

    public static void sizeAnimation(MatrixStack matrix, double width, double height, double scale) {
        matrix.translate(width, height, 0);
        matrix.scale((float) scale, (float) scale, (float) scale);
        matrix.translate(-width, -height, 0);
    }

    public static void renderItem(DrawContext drawContext, ItemStack item, float x, float y, float size, boolean stackOverlay) {
        drawContext.getMatrices().push();
        drawContext.getMatrices().translate(x, y, 0);
        drawContext.getMatrices().scale(size, size, 1);
        drawContext.drawItem(item, 0, 0);
        if (stackOverlay) {
            drawContext.drawStackOverlay(mc.textRenderer, item, 0, 0);
        }
        drawContext.getMatrices().pop();
    }

    public static void renderPlayerItems(DrawContext e, float x, float y, LivingEntity player, float scale, float offset) {
        List<ItemStack> stacks = new ArrayList<>();
        stacks.add(player.getMainHandStack());
        player.getArmorItems().forEach(stacks::add);
        stacks.add(player.getOffHandStack());
        stacks.removeIf(i -> i.getItem() instanceof AirBlockItem || i.isEmpty());

        float offset2 = 0;
        for (ItemStack stack : stacks) {
            e.getMatrices().push();
            e.getMatrices().translate(x + offset2, y, 0);
            e.getMatrices().scale(scale, scale, 1.0f);
            e.drawItem(stack, 0, 0, 7, 0);

            e.drawStackOverlay(mc.textRenderer, stack, 0, 0);

            e.getMatrices().pop();

            offset2 += offset;
        }
    }
    public static void drawHead(MatrixStack matrix, Entity entity, float x, float y, float size, float round) {
        if (!(entity instanceof LivingEntity living)) return;
        int color = 0xFFFFFFFF;
        if (living.hurtTime > 0) {
            float hurtPercent = living.hurtTime / (float) living.maxHurtTime;
            int red = 255;
            int green = (int) (255 * (1.0f - hurtPercent));
            int blue = (int) (255 * (1.0f - hurtPercent));
            color = (255 << 24) | (red << 16) | (green << 8) | blue;
        }
        Identifier texture = null;
        float[] uv = PLAYER_FACE;

        if (entity instanceof PlayerEntity player) {
            PlayerListEntry entry = Optional.ofNullable(mc.getNetworkHandler()).map(handler -> handler.getPlayerListEntry(player.getUuid())).orElse(null);
            if (entry != null) {
                texture = entry.getSkinTextures().texture();
            }
        }

        if (texture == null) {
            EntityRenderer<? super LivingEntity, ?> baseRenderer = mc.getEntityRenderDispatcher().getRenderer(living);
            if (baseRenderer instanceof LivingEntityRenderer<?, ?, ?>) {
                @SuppressWarnings("unchecked")
                LivingEntityRenderer<LivingEntity, LivingEntityRenderState, ?> renderer = (LivingEntityRenderer<LivingEntity, LivingEntityRenderState, ?>) baseRenderer;
                LivingEntityRenderState state = renderer.getAndUpdateRenderState(living, IMinecraft.tickCounter().getTickDelta(true));

                texture = renderer.getTexture(state);
                // лицо берём из настоящей модели моба (передняя грань головы) — у крипера, пиглина,
                // жителя, паука и т.д. текстуры разного размера и разметки, "8..16 из 64" там режет мусор
                uv = FACE_CACHE.computeIfAbsent(living.getType(), t -> faceUv(renderer.getModel()));
            }
        }

        if (texture != null && uv != null) {
            drawHeadInternal(matrix, texture, x, y, size, round, color, uv[0], uv[1], uv[2], uv[3]);
        }
    }

    private static final float[] PLAYER_FACE = {8f / 64f, 8f / 64f, 16f / 64f, 16f / 64f};
    private static final Map<net.minecraft.entity.EntityType<?>, float[]> FACE_CACHE = new HashMap<>();

    /**
     * UV передней грани головы модели (нормализованные 0..1, уже с учётом размера текстуры).
     * Если головы нет (слизень и т.п.) — самая крупная передняя грань модели. Не квадратное лицо
     * обрезаем до квадрата по центру (у высоких лиц — ближе к глазам).
     */
    private static float[] faceUv(net.minecraft.client.model.Model model) {
        try {
            net.minecraft.client.model.ModelPart part = model.getPart("head").orElse(model.getRootPart());
            final float[][] best = {null};
            final float[] bestArea = {0f};
            final boolean[] fromHead = {model.getPart("head").isPresent()};
            part.forEachCuboid(new MatrixStack(), (entry, path, index, cuboid) -> {
                if (fromHead[0] && best[0] != null) return; // у головы берём первый (основной) куб
                for (net.minecraft.client.model.ModelPart.Quad q : cuboid.sides) {
                    if (q.direction().z() > -0.5f) continue; // нужна грань, смотрящая вперёд (NORTH)
                    float u0 = 1, v0 = 1, u1 = 0, v1 = 0;
                    for (net.minecraft.client.model.ModelPart.Vertex vx : q.vertices()) {
                        u0 = Math.min(u0, vx.u());
                        v0 = Math.min(v0, vx.v());
                        u1 = Math.max(u1, vx.u());
                        v1 = Math.max(v1, vx.v());
                    }
                    float area = (u1 - u0) * (v1 - v0);
                    if (area > bestArea[0]) {
                        bestArea[0] = area;
                        // размер грани в пикселях = ширина и высота куба
                        best[0] = new float[]{u0, v0, u1, v1, cuboid.maxX - cuboid.minX, cuboid.maxY - cuboid.minY};
                    }
                }
            });
            float[] f = best[0];
            if (f == null) return PLAYER_FACE;
            float pw = Math.abs(f[4]), ph = Math.abs(f[5]);
            float u0 = f[0], v0 = f[1], u1 = f[2], v1 = f[3];
            if (pw > ph + 0.01f && pw > 0) {
                float du = (u1 - u0) * (1f - ph / pw) / 2f;
                u0 += du;
                u1 -= du;
            } else if (ph > pw + 0.01f && ph > 0) {
                float dv = (v1 - v0) * (1f - pw / ph);
                v0 += dv * 0.35f;
                v1 -= dv * 0.65f;
            }
            return new float[]{u0, v0, u1, v1};
        } catch (Throwable t) {
            return PLAYER_FACE;
        }
    }


    private static void drawHeadInternal(MatrixStack matrix, Identifier texture, float x, float y, float size, float rounding, int color) {
        drawHeadInternal(matrix, texture, x, y, size, rounding, color, PLAYER_FACE[0], PLAYER_FACE[1], PLAYER_FACE[2], PLAYER_FACE[3]);
    }

    private static void drawHeadInternal(MatrixStack matrix, Identifier texture, float x, float y, float size, float rounding, int color,
                                         float u1, float v1, float u2, float v2) {
        RenderUtil.enableRender();

        ShaderProgram shader = RenderSystem.setShader(ResourceProvider.TEXTURE_SHADER_KEY);
        RenderSystem.setShaderTexture(0, texture);

        shader.getUniform("Size").set(size, size);
        shader.getUniform("Radius").set(rounding, rounding, rounding, rounding);
        shader.getUniform("Smoothness").set(1.0f);



        var matrix4f = matrix.peek().getPositionMatrix();
        BufferBuilder buffer = IMinecraft.tessellator().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_TEXTURE_COLOR);
        buffer.vertex(matrix4f, x, y, 0).texture(u1, v1).color(color);
        buffer.vertex(matrix4f, x + size, y, 0).texture(u2, v1).color(color);
        buffer.vertex(matrix4f, x + size, y + size, 0).texture(u2, v2).color(color);
        buffer.vertex(matrix4f, x, y + size, 0).texture(u1, v2).color(color);
        RenderUtil.render3D.endBuilding(buffer);

        RenderUtil.disableRender();
    }


    public static void drawStaffHead(MatrixStack matrix, Identifier texture, float x, float y, float size, float round) {
        if (texture != null) {
            drawHeadInternal(matrix, texture, x, y, size, round, 0xFFFFFFFF);
        }
    }
    private static void createFakePlayer() {
        if (mc.player == null || mc.world == null) return;

        fakePlayer = new AbstractClientPlayerEntity(mc.world, mc.player.getGameProfile()) {
            @Override
            public boolean isSpectator() {
                return false;
            }

            @Override
            public boolean isCreative() {
                return false;
            }
        };

        fakePlayer.copyFrom(mc.player);
        fakePlayer.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ());
        fakePlayer.headYaw = mc.player.headYaw;
        fakePlayer.bodyYaw = mc.player.bodyYaw;
    }
}
