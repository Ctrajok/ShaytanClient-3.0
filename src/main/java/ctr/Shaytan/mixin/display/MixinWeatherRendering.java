package ctr.Shaytan.mixin.display;

import net.minecraft.client.render.Camera;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.WeatherRendering;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.particle.ParticlesMode;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;

/** NoRender → "Дождь и снег": не рисуем осадки, брызги и не играем звук дождя. */
@Mixin(WeatherRendering.class)
public class MixinWeatherRendering {

    @org.spongepowered.asm.mixin.Unique
    private static boolean shaytan$hide() {
        return !ClientManager.legitMode && Manager.FUNCTION_MANAGER != null && Manager.FUNCTION_MANAGER.noRender != null
                && Manager.FUNCTION_MANAGER.noRender.state && Manager.FUNCTION_MANAGER.noRender.mods.get("Дождь и снег");
    }

    @Inject(method = "renderPrecipitation(Lnet/minecraft/world/World;Lnet/minecraft/client/render/VertexConsumerProvider;IFLnet/minecraft/util/math/Vec3d;)V", at = @At("HEAD"), cancellable = true)
    private void shaytan$noPrecipitation(World world, VertexConsumerProvider vertexConsumers, int ticks, float tickDelta, Vec3d cameraPos, CallbackInfo ci) {
        if (shaytan$hide()) ci.cancel();
    }

    @Inject(method = "addParticlesAndSound", at = @At("HEAD"), cancellable = true)
    private void shaytan$noRainParticles(ClientWorld world, Camera camera, int ticks, ParticlesMode particlesMode, CallbackInfo ci) {
        if (shaytan$hide()) ci.cancel();
    }
}
