package ctr.Shaytan.mixin.display;

import net.minecraft.client.render.*;
import net.minecraft.util.profiler.Profiler;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.manager.Manager;

@Mixin(WorldRenderer.class)
public abstract class MixinWorldRenderer {

    @Shadow protected abstract void renderMain(FrameGraphBuilder frameGraphBuilder, Frustum frustum, Camera camera, Matrix4f positionMatrix, Matrix4f projectionMatrix, Fog fog, boolean renderBlockOutline, boolean hasEntitiesToRender, RenderTickCounter renderTickCounter, Profiler profiler);

    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/WorldRenderer;renderMain(Lnet/minecraft/client/render/FrameGraphBuilder;Lnet/minecraft/client/render/Frustum;Lnet/minecraft/client/render/Camera;Lorg/joml/Matrix4f;Lorg/joml/Matrix4f;Lnet/minecraft/client/render/Fog;ZZLnet/minecraft/client/render/RenderTickCounter;Lnet/minecraft/util/profiler/Profiler;)V"))
    private void onRender(WorldRenderer instance, FrameGraphBuilder frameGraphBuilder, Frustum frustum, Camera camera, Matrix4f positionMatrix, Matrix4f projectionMatrix, Fog fog, boolean renderBlockOutline, boolean hasEntitiesToRender, RenderTickCounter renderTickCounter, Profiler profiler) {
        this.renderMain(frameGraphBuilder, frustum, camera, positionMatrix, projectionMatrix, fog, !Manager.FUNCTION_MANAGER.blockHighLight.isState(), hasEntitiesToRender, renderTickCounter, profiler);
    }

    /** ItemGlow/HandAura: на время прохода маски ванильный OUTLINE_TARGET пишет в нашу маску, а не в контуры мобов. */
    @Inject(method = "getEntityOutlinesFramebuffer", at = @At("HEAD"), cancellable = true)
    private void shaytan$silhouetteMask(CallbackInfoReturnable<net.minecraft.client.gl.Framebuffer> cir) {
        net.minecraft.client.gl.Framebuffer fb = ctr.Shaytan.util.render.SilhouetteFx.maskTarget;
        if (fb != null) cir.setReturnValue(fb);
    }

    /** Chams: собираем модели игроков только пока рисуется мир, а рисуем всё разом в конце. HandAura — так же силуэты. */
    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void shaytan$chamsBegin(net.minecraft.client.util.ObjectAllocator allocator, RenderTickCounter tickCounter, boolean renderBlockOutline,
                                    Camera camera, GameRenderer gameRenderer, Matrix4f positionMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        ctr.Shaytan.util.debug.DevGpuProf.frame();
        ctr.Shaytan.util.debug.DevGpuProf.begin("world");
        ctr.Shaytan.modules.render.Chams c = ctr.Shaytan.modules.render.Chams.INSTANCE;
        if (c != null && c.state) c.beginFrame();
        ctr.Shaytan.modules.render.HandAura aura = ctr.Shaytan.modules.render.HandAura.INSTANCE;
        if (aura != null) aura.beginWorld(positionMatrix, projectionMatrix);
    }

    /** HandAura: проход сущностей начался — силуэты целей пойдут из него (см. shaytan$auraCapture). */
    @Inject(method = "renderEntities", at = @At("HEAD"), require = 0)
    private void shaytan$auraEntitiesBegin(CallbackInfo ci) {
        ctr.Shaytan.modules.render.HandAura aura = ctr.Shaytan.modules.render.HandAura.INSTANCE;
        if (aura != null) aura.entitiesBegin();
    }

    /**
     * HandAura: цель рисуется один раз — через провайдер, который заодно копит её силуэт для маски пара
     * (как ванилла рисует контур светящихся мобов). Раньше игрок перерисовывался в маску ещё раз целиком.
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "renderEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/WorldRenderer;renderEntity(Lnet/minecraft/entity/Entity;DDDFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;)V"),
            require = 0)
    private void shaytan$auraCapture(WorldRenderer self, net.minecraft.entity.Entity entity, double camX, double camY, double camZ, float tickDelta,
                                     net.minecraft.client.util.math.MatrixStack matrices, VertexConsumerProvider vertexConsumers,
                                     com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        ctr.Shaytan.modules.render.HandAura aura = ctr.Shaytan.modules.render.HandAura.INSTANCE;
        VertexConsumerProvider tee = aura != null ? aura.captureProvider(entity, camX, camY, camZ, tickDelta, vertexConsumers) : null;
        if (tee == null) {
            original.call(self, entity, camX, camY, camZ, tickDelta, matrices, vertexConsumers);
            return;
        }
        try {
            original.call(self, entity, camX, camY, camZ, tickDelta, matrices, tee);
        } finally {
            aura.endCapture();
        }
    }

    @Inject(method = "render", at = @At("RETURN"), require = 0)
    private void shaytan$chamsFlush(net.minecraft.client.util.ObjectAllocator allocator, RenderTickCounter tickCounter, boolean renderBlockOutline,
                                    Camera camera, GameRenderer gameRenderer, Matrix4f positionMatrix, Matrix4f projectionMatrix, CallbackInfo ci) {
        ctr.Shaytan.modules.render.Chams c = ctr.Shaytan.modules.render.Chams.INSTANCE;
        ctr.Shaytan.modules.render.Chams.inWorld = false;
        ctr.Shaytan.util.debug.DevGpuProf.end("world");
        if (c != null && c.state) c.flush();
        // HandAura: пар на игроках — после chams, до рук
        ctr.Shaytan.modules.render.HandAura aura = ctr.Shaytan.modules.render.HandAura.INSTANCE;
        if (aura != null) aura.renderWorld(tickCounter, camera, positionMatrix, projectionMatrix);
    }
}
