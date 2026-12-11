package ctr.Shaytan.mixin.display;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.Fog;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.events.Event;
import ctr.Shaytan.events.impl.render.EventRender3D;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.modules.render.AspectRatio;
import ctr.Shaytan.modules.render.Zoom;
import ctr.Shaytan.util.math.RayTraceUtil;
import ctr.Shaytan.util.render.Render3DUtil;
import ctr.Shaytan.util.render.RenderUtil;
import ctr.Shaytan.util.vector.VectorUtil;

import java.util.function.Predicate;

@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer implements IMinecraft {

    @Shadow public abstract float getViewDistance();

	@Shadow private float fovMultiplier;
	@Shadow private float lastFovMultiplier;

    @Inject(method = "renderWorld", at = @At(value = "FIELD", target = "Lnet/minecraft/client/render/GameRenderer;renderHand:Z", opcode = Opcodes.GETFIELD, ordinal = 0))
    private void renderWorld(RenderTickCounter tickCounter, CallbackInfo callbackInfo, @Local(ordinal = 2) Matrix4f matrix4f) {
        MatrixStack matrixStack = new MatrixStack();
        matrixStack.multiplyPositionMatrix(matrix4f);
        matrixStack.translate(mc.getEntityRenderDispatcher().camera.getPos().negate());
        VectorUtil.previousProjectionMatrix = RenderSystem.getProjectionMatrix();
        VectorUtil.lastWorldSpaceMatrix = matrixStack.peek();

        Render3DUtil.setLastProjMat(RenderSystem.getProjectionMatrix());
        Render3DUtil.setLastWorldSpaceMatrix(matrixStack.peek());
        EventRender3D event = new EventRender3D(matrixStack, tickCounter);
        Event.call(event);
        Render3DUtil.onWorldRender(event);
    }

    @Inject(at = @At(value = "FIELD", target = "Lnet/minecraft/client/render/GameRenderer;renderHand:Z", opcode = Opcodes.GETFIELD, ordinal = 0), method = "renderWorld")
    private void render3dHook(RenderTickCounter tickCounter, CallbackInfo ci) {
        MatrixStack matrixStack = new MatrixStack();
        Camera camera = mc.gameRenderer.getCamera();
        RenderSystem.getModelViewStack().pushMatrix().mul(matrixStack.peek().getPositionMatrix());
        matrixStack.multiply(RotationAxis.POSITIVE_X.rotationDegrees(camera.getPitch()));
        matrixStack.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(camera.getYaw() + 180.0f));
        RenderSystem.setShaderFog(Fog.DUMMY);
        RenderUtil.render3D.setTranslation(matrixStack);
        Event.call(new EventRender3D(matrixStack, tickCounter));
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.getModelViewMatrix();
    }

    @Inject(method = "getBasicProjectionMatrix", at = @At("TAIL"), cancellable = true)
    private void getBasicProjectionMatrixHook(float fov, CallbackInfoReturnable<Matrix4f> cir) {
        AspectRatio aspectRatio = Manager.FUNCTION_MANAGER.aspectRatio;
        if (aspectRatio.state) {
            float aspect = 1.0f;
            String mode = aspectRatio.mods.get();

            switch (mode) {
                case "4:3":
                    aspect = 4f / 3f;
                    break;
                case "16:9":
                    aspect = 16f / 9f;
                    break;
                case "1:1":
                    aspect = 1f;
                    break;
                case "16:10":
                    aspect = 16f / 10f;
                    break;
                case "Кастомный":
                    aspect = aspectRatio.slider.get().floatValue();
                    break;
            }

            MatrixStack matrixStack = new MatrixStack();
            matrixStack.peek().getPositionMatrix().identity();
            matrixStack.peek().getPositionMatrix().mul(new Matrix4f().setPerspective((float) (fov * (Math.PI / 180.0)), aspect, 0.05f, getViewDistance() * 4.0f));

            cir.setReturnValue(matrixStack.peek().getPositionMatrix());
        }
    }

	@Inject(method = "updateFovMultiplier", at = @At("HEAD"), cancellable = true)
	private void onUpdateFovMultiplier(CallbackInfo ci) {
		this.lastFovMultiplier = 1.0F;
		this.fovMultiplier = 1.0F;
		ci.cancel();
	}


    @Inject(method = "findCrosshairTarget", at = @At("HEAD"), cancellable = true)
    private void onFindCrosshairTarget(Entity camera, double blockRange, double entityRange, float tickDelta, CallbackInfoReturnable<HitResult> cir) {
        float yaw = mc.player.getYaw();
        float pitch = mc.player.getPitch();

        double maxRange = Math.max(blockRange, entityRange);
        Vec3d cameraPos = camera.getCameraPosVec(tickDelta);

        EntityHitResult entityHit = RayTraceUtil.rayCastEntity(maxRange, yaw, pitch, e -> !e.isSpectator() && e.canHit());
        BlockHitResult blockHit = RayTraceUtil.rayCast(maxRange, yaw, pitch, false);
        if (entityHit != null) {
            double entityDistSq = entityHit.getPos().squaredDistanceTo(cameraPos);
            double blockDistSq = blockHit != null ? blockHit.getPos().squaredDistanceTo(cameraPos) : Double.MAX_VALUE;

            if (entityDistSq <= entityRange * entityRange && entityDistSq < blockDistSq) {
                cir.setReturnValue(entityHit);
                return;
            }
        }

        if (blockHit != null && blockHit.getPos().squaredDistanceTo(cameraPos) <= blockRange * blockRange) {
            cir.setReturnValue(blockHit);
        } else {
            cir.setReturnValue(BlockHitResult.createMissed(cameraPos, null, null));
        }
    }


    @Redirect(method = "findCrosshairTarget", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/projectile/ProjectileUtil;raycast(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/math/Vec3d;Lnet/minecraft/util/math/Vec3d;Lnet/minecraft/util/math/Box;Ljava/util/function/Predicate;D)Lnet/minecraft/util/hit/EntityHitResult;"))
    private EntityHitResult findCrosshairTarget(Entity entity, Vec3d start, Vec3d end, Box box, Predicate<Entity> predicate, double maxDistance) {
        if (true) {
            return ProjectileUtil.raycast(entity, start, end, box, predicate, maxDistance);
        }
        return null;
    }


    @Inject(method = "renderHand", at = @At("HEAD"), cancellable = true)
    private void shaytan$hideHandInFreecam(Camera camera, float tickDelta, Matrix4f matrix4f, CallbackInfo ci) {
        if (ctr.Shaytan.modules.movement.Freecam.active) ci.cancel();
    }

    /**
     * ItemGlow и HandAura: обычные руки, затем те же руки силуэтом в маску и эффект поверх.
     * renderItem крутит MatrixStack без push/pop (покачивание), поэтому каждый вызов — в своём push/pop.
     */
    @com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "renderHand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/item/HeldItemRenderer;renderItem(FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider$Immediate;Lnet/minecraft/client/network/ClientPlayerEntity;I)V"))
    private void shaytan$itemGlow(net.minecraft.client.render.item.HeldItemRenderer renderer, float tickDelta, MatrixStack matrices,
                                  net.minecraft.client.render.VertexConsumerProvider.Immediate consumers,
                                  net.minecraft.client.network.ClientPlayerEntity player, int light,
                                  com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
        ctr.Shaytan.modules.render.ItemGlow glow = ctr.Shaytan.modules.render.ItemGlow.INSTANCE;
        ctr.Shaytan.modules.render.HandAura aura = ctr.Shaytan.modules.render.HandAura.INSTANCE;
        boolean g = glow != null && glow.wantsFrame(player);
        boolean a = aura != null && aura.wantsHands(player);
        if (!g && !a) {
            original.call(renderer, tickDelta, matrices, consumers, player, light);
            return;
        }
        matrices.push();
        original.call(renderer, tickDelta, matrices, consumers, player, light);
        matrices.pop();
        Runnable mask = () -> {
            matrices.push();
            try {
                original.call(renderer, tickDelta, matrices, ctr.Shaytan.util.render.SilhouetteFx.consumers(), player, light);
            } finally {
                matrices.pop();
            }
        };
        // сначала туман (под ним предмет), потом неоновый контур — поверх
        if (a) aura.renderHands(mask);
        if (g) glow.render(mask);
    }

    @Inject(method = "tiltViewWhenHurt", at = @At("HEAD"), cancellable = true)
    private void tiltViewWhenHurtHook(MatrixStack matrices, float tickDelta, CallbackInfo ci) {
        if (Manager.FUNCTION_MANAGER.noRender.state && Manager.FUNCTION_MANAGER.noRender.mods.get("Тряска камеры"))
            ci.cancel();
    }
    @Redirect(method = "renderWorld", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/math/MathHelper;lerp(FFF)F"))
    private float badEffects(float delta, float first, float second) {
        if (Manager.FUNCTION_MANAGER.noRender.state && Manager.FUNCTION_MANAGER.noRender.mods.get("Плохие эффекты")) return 0;
        return MathHelper.lerp(delta, first, second);
    }

    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void applyZoomFov(Camera camera, float tickDelta, boolean changingFov, CallbackInfoReturnable<Float> cir) {
        if (Manager.FUNCTION_MANAGER == null) return;
        Zoom zoom = Manager.FUNCTION_MANAGER.zoom;
        if (zoom == null) return;

        float vanillaFov = cir.getReturnValue();
        float modified = zoom.getSmoothedFov(vanillaFov, tickDelta);
        cir.setReturnValue(modified);
    }
}