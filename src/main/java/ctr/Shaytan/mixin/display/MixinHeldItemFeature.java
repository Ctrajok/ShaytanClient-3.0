package ctr.Shaytan.mixin.display;

import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.modules.render.Cosmetics;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.feature.HeldItemFeatureRenderer;
import net.minecraft.client.render.entity.state.ArmedEntityRenderState;
import net.minecraft.client.render.entity.state.PlayerEntityRenderState;
import net.minecraft.client.render.item.ItemRenderState;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Arm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Косметика "Вместо оружия": меч/топор в руке игрока от третьего лица не рисуется (вместо него когти/нож). */
@Mixin(HeldItemFeatureRenderer.class)
public abstract class MixinHeldItemFeature {
    @Inject(method = "renderItem", at = @At("HEAD"), cancellable = true)
    private void shaytan$hideWeapon(ArmedEntityRenderState state, ItemRenderState item, Arm arm, MatrixStack matrices,
                                    VertexConsumerProvider vertexConsumers, int light, CallbackInfo ci) {
        Cosmetics cos = Cosmetics.INSTANCE;
        if (cos == null || ClientManager.legitMode || !(state instanceof PlayerEntityRenderState ps)) return;
        try {
            if (cos.hidesItem(ps, arm)) ci.cancel();
        } catch (Throwable ignored) {
        }
    }
}
