package ctr.Shaytan.mixin.chat;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import ctr.Shaytan.manager.IMinecraft;
import ctr.Shaytan.manager.ClientManager;
import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.events.impl.render.EventRender2D;

@Mixin(ChatScreen.class)
public abstract class MixinChatScreen implements IMinecraft {

    @Inject(method = "render", at = {@At("HEAD")}, cancellable = true)
    public void render(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (ClientManager.legitMode) return;
        Manager.DRAG_MANAGER.draggables.values().forEach((dragging) -> {
            if (dragging.getModule() != null && dragging.getModule().state) {
                dragging.onDraw(mouseX, mouseY, mc.getWindow());
                dragging.renderGuides(mc.getWindow());
            }
        });
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void renderTail(DrawContext context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (ClientManager.legitMode) return;
        if (Manager.FUNCTION_MANAGER != null && Manager.FUNCTION_MANAGER.itemChecker != null && Manager.FUNCTION_MANAGER.itemChecker.state) {
            RenderSystem.disableScissor();
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            Manager.FUNCTION_MANAGER.itemChecker.onEvent(new EventRender2D(context, context.getMatrices(), mc.getRenderTickCounter()));
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
        }
    }

    @Inject(method = "mouseClicked", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screen/ChatInputSuggestor;mouseClicked(DDI)Z", shift = At.Shift.AFTER), cancellable = true)
    private void afterSuggestionsClick(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (ClientManager.legitMode) return;
        if (!cir.getReturnValueZ()) {
            Manager.DRAG_MANAGER.draggables.values().forEach(dragging -> {
                if (dragging.getModule() != null && dragging.getModule().state) {
                    dragging.onClick(mouseX, mouseY, button);
                }
            });
        }
    }
}