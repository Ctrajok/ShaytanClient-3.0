package ctr.Shaytan.modules.render.cosmetics;

import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.feature.FeatureRendererContext;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.util.math.MatrixStack;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.render.Cosmetics;

/**
 * Слой модели игрока для косметики: берём трансформ кости головы модели, поэтому
 * шляпа/корона/ушки повторяют голову при плавании, ползании, полёте на элитрах и приседе.
 */
public class CosmeticFeatureRenderer extends FeatureRenderer<PlayerEntityRenderState, PlayerEntityModel> {

    public CosmeticFeatureRenderer(FeatureRendererContext<PlayerEntityRenderState, PlayerEntityModel> context) {
        super(context);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void register() {
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (renderer instanceof PlayerEntityRenderer player) {
                helper.register((FeatureRenderer) new CosmeticFeatureRenderer(player));
            }
        });
    }

    @Override
    public void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, PlayerEntityRenderState state, float headYaw, float headPitch) {
        // в 1.21.4 последние два аргумента — поворот и наклон головы, а не шаг! Берём амплитуду шага из состояния
        float limbDistance = state.limbAmplitudeMultiplier;
        Cosmetics hat = Cosmetics.INSTANCE;
        if (hat == null || ClientManager.legitMode || !hat.shouldRender(state)) return;
        // проход маски силуэта (HandAura, ItemGlow): косметика рисуется своими слоями без контура и в маску не
        // попадает никогда — считать её второй раз за кадр незачем (крылья — самая тяжёлая часть игрока)
        if (ctr.Shaytan.util.render.SilhouetteFx.maskPass) return;
        matrices.push();
        getContextModel().head.rotate(matrices);
        try {
            hat.draw(matrices.peek().getPositionMatrix(), vertexConsumers, state, limbDistance);
        } catch (Throwable ignored) {
            // косметика никогда не должна ронять рендер игрока
        }
        matrices.pop();
        // когти / нож — на кости главной руки (замах при ударе, бег, присед)
        matrices.push();
        (state.mainArm == net.minecraft.util.Arm.LEFT ? getContextModel().leftArm : getContextModel().rightArm).rotate(matrices);
        try {
            hat.drawArm(matrices.peek().getPositionMatrix(), vertexConsumers, state);
        } catch (Throwable ignored) {
        }
        matrices.pop();
        // крылья и прочее на спине — привязаны к кости тела (наклон при беге, плавании, полёте)
        matrices.push();
        getContextModel().body.rotate(matrices);
        try {
            hat.drawBack(matrices.peek().getPositionMatrix(), vertexConsumers, state, limbDistance);
        } catch (Throwable ignored) {
        }
        matrices.pop();
    }
}
