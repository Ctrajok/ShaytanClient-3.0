package ctr.Shaytan.mixin.menu;

import ctr.Shaytan.modules.render.CustomInventory;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.CreativeInventoryScreen;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Игрок в инвентаре — чуть меньше, чтобы скин и крылья не залезали на слоты брони. */
@Mixin({InventoryScreen.class, CreativeInventoryScreen.class})
public class MixinInventoryStyle {
    @Redirect(method = "drawBackground", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screen/ingame/InventoryScreen;drawEntity(Lnet/minecraft/client/gui/DrawContext;IIIIIFFFLnet/minecraft/entity/LivingEntity;)V"))
    private void shaytan$drawEntity(DrawContext ctx, int x1, int y1, int x2, int y2, int size, float scale, float mouseX, float mouseY, LivingEntity entity) {
        if (CustomInventory.styleActive()) size = Math.max(10, Math.round(size * 0.86f));
        InventoryScreen.drawEntity(ctx, x1, y1, x2, y2, size, scale, mouseX, mouseY, entity);
    }
}
