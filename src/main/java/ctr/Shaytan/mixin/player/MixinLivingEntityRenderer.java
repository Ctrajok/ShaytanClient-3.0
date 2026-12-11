package ctr.Shaytan.mixin.player;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.state.LivingEntityRenderState;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventPlayerRender;
import ctr.Shaytan.manager.IMinecraft;

@Mixin(LivingEntityRenderer.class)
public abstract class MixinLivingEntityRenderer<T extends LivingEntity, S extends LivingEntityRenderState> implements IMinecraft {
    @Unique
    private float originalPrevHeadYaw, originalHeadYaw, originalPrevHeadPitch, originalHeadPitch, originalBodyYaw, originalPrevBodyYaw;
    @Unique
    private boolean replaced;

    @Inject(method = "updateRenderState(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;F)V", at = @At("HEAD"))
    private void onUpdateRenderStatePre(T livingEntity, S state, float tickDelta, CallbackInfo ci) {
        if (mc == null || mc.player == null || livingEntity != mc.player) return;

        if (mc.currentScreen instanceof InventoryScreen) return;

        EventPlayerRender playerRender = new EventPlayerRender(livingEntity);
        Event.call(playerRender);

        originalPrevHeadYaw = livingEntity.prevHeadYaw;
        originalHeadYaw = livingEntity.headYaw;
        originalPrevHeadPitch = livingEntity.prevPitch;
        originalHeadPitch = livingEntity.getPitch();
        originalBodyYaw = livingEntity.bodyYaw;
        originalPrevBodyYaw = livingEntity.prevBodyYaw;

        livingEntity.prevHeadYaw = playerRender.getPrevYaw();
        livingEntity.headYaw = playerRender.getYaw();
        livingEntity.prevPitch = playerRender.getPrevPitch();
        livingEntity.setPitch(playerRender.getPitch());
        livingEntity.prevBodyYaw = playerRender.getPrevBodyYaw();
        livingEntity.bodyYaw = playerRender.getBodyYaw();

        replaced = true;
    }

    @Inject(method = "updateRenderState(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void onUpdateRenderStatePost(T livingEntity, S state, float tickDelta, CallbackInfo ci) {
        if (!replaced || mc == null || mc.player == null || livingEntity != mc.player) return;

        livingEntity.prevHeadYaw = originalPrevHeadYaw;
        livingEntity.headYaw = originalHeadYaw;
        livingEntity.prevPitch = originalPrevHeadPitch;
        livingEntity.setPitch(originalHeadPitch);
        livingEntity.prevBodyYaw = originalPrevBodyYaw;
        livingEntity.bodyYaw = originalBodyYaw;

        replaced = false;
    }

    // ---- HitColor: свой цвет вспышки урона
    @Inject(method = "updateRenderState(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void shaytan$tagHurtColor(T livingEntity, S state, float tickDelta, CallbackInfo ci) {
        ((ctr.Shaytan.util.render.HurtColorState) state).shaytan$setCustomHurt(ctr.Shaytan.modules.render.HitColor.applies(livingEntity));
    }

    // ---- Chams: метка на состоянии + своя оболочка после обычной модели
    @Inject(method = "updateRenderState(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void shaytan$tagChams(T livingEntity, S state, float tickDelta, CallbackInfo ci) {
        boolean on = ctr.Shaytan.modules.render.Chams.applies(livingEntity);
        int seed = on ? (livingEntity.getId() * 0x9E3779B1) >>> 24 : 0;
        ((ctr.Shaytan.util.render.ChamsState) state).shaytan$setChams(on, seed);
    }

    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "render(Lnet/minecraft/client/render/entity/state/LivingEntityRenderState;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/model/EntityModel;render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;III)V"),
            require = 0)
    private void shaytan$chamsModel(net.minecraft.client.render.entity.model.EntityModel<?> model, net.minecraft.client.util.math.MatrixStack matrices,
                                    net.minecraft.client.render.VertexConsumer consumer, int light, int overlay, int color,
                                    com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original,
                                    @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) LivingEntityRenderState state) {
        ctr.Shaytan.modules.render.Chams chams = ctr.Shaytan.modules.render.Chams.INSTANCE;
        ctr.Shaytan.util.render.ChamsState cs = (ctr.Shaytan.util.render.ChamsState) state;
        boolean on = chams != null && chams.state && cs.shaytan$chams() && ctr.Shaytan.modules.render.Chams.inWorld;
        if (!on || !chams.hideSkin.get()) original.call(model, matrices, consumer, light, overlay, color);
        if (on) {
            try {
                chams.capture(model, matrices, state, cs.shaytan$chamsSeed());
            } catch (Throwable ignored) {
            }
        }
    }

    @Inject(method = "getOverlay", at = @At("RETURN"), cancellable = true)
    private static void shaytan$hurtOverlay(LivingEntityRenderState state, float whiteOverlayProgress, CallbackInfoReturnable<Integer> cir) {
        if (state.hurt && ((ctr.Shaytan.util.render.HurtColorState) state).shaytan$customHurt()) {
            cir.setReturnValue(net.minecraft.client.render.OverlayTexture.packUv(net.minecraft.client.render.OverlayTexture.getU(whiteOverlayProgress),
                    ctr.Shaytan.modules.render.HitColor.ROW));
        }
    }
}
