package ctr.Shaytan.mixin.via;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ctr.Shaytan.mixin.iface.ScreenAccessor;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

@Mixin(com.viaversion.viafabricplus.screen.VFPScreen.class)
public abstract class MixinVFPScreen extends Screen {

    protected MixinVFPScreen(Text title) {
        super(title);
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void onInit(CallbackInfo ci) {
        ScreenAccessor sa = (ScreenAccessor) (Object) this;
        Set<Object> removed = new HashSet<>();

        sa.getDrawables().removeIf(d -> {
            if (!(d instanceof ButtonWidget b)) return false;
            if (isGithubButton(b)) {
                removed.add(b);
                return true;
            }
            return false;
        });

        if (!removed.isEmpty()) {
            sa.getChildren().removeIf(removed::contains);
            sa.getSelectables().removeIf(removed::contains);
        }
    }

    private boolean isGithubButton(ButtonWidget b) {
        String s = b.getMessage().getString().toLowerCase(Locale.ROOT);
        return s.contains("github")
                || s.contains("issue")
                || s.contains("ошибк")
                || s.contains("предложить")
                || s.contains("report");
    }
}
