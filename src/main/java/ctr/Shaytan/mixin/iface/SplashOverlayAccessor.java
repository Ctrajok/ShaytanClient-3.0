package ctr.Shaytan.mixin.iface;

import net.minecraft.client.gui.screen.SplashOverlay;
import net.minecraft.resource.ResourceReload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SplashOverlay.class)
public interface SplashOverlayAccessor {

    @Accessor("progress")
    float shaytan$getProgress();

    @Accessor("reloadCompleteTime")
    long shaytan$getReloadCompleteTime();

    @Accessor("reloadStartTime")
    long shaytan$getReloadStartTime();

    @Accessor("reloading")
    boolean shaytan$isReloading();

    @Accessor("reload")
    ResourceReload shaytan$getReload();
}
