package ctr.Shaytan.mixinplugin;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Совместимость с Sodium: ванильный хук анимации чанков ставим только без Sodium (Sodium полностью
 * переписывает WorldRenderer.renderLayer), а хуки в шейдер и рендер Sodium — только когда он установлен.
 */
public class ShaytanCompatPlugin implements IMixinConfigPlugin {
    private boolean sodium;

    @Override
    public void onLoad(String mixinPackage) {
        try {
            sodium = FabricLoader.getInstance().isModLoaded("sodium");
        } catch (Throwable t) {
            sodium = false;
        }
        System.out.println("[Shaytan] совместимость: Sodium " + (sodium ? "найден — анимация чанков через его шейдер" : "не найден — ванильный рендер чанков"));
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.contains(".compat.sodium.")) return sodium;
        if (mixinClassName.contains(".compat.vanilla.")) return !sodium;
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
