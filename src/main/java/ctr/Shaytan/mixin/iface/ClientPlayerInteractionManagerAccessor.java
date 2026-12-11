package ctr.Shaytan.mixin.iface;

import net.minecraft.client.network.ClientPlayerInteractionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ClientPlayerInteractionManager.class)
public interface ClientPlayerInteractionManagerAccessor {
    @Invoker(value = "syncSelectedSlot")
    void syncSlot();

    @Accessor("currentBreakingProgress")
    float shaytan$getBreakingProgress();

    @Accessor("currentBreakingProgress")
    void shaytan$setBreakingProgress(float progress);

    @Accessor("blockBreakingCooldown")
    int shaytan$getBreakingCooldown();

    @Accessor("blockBreakingCooldown")
    void shaytan$setBreakingCooldown(int cooldown);

    @Accessor("currentBreakingPos")
    net.minecraft.util.math.BlockPos shaytan$getBreakingPos();
}