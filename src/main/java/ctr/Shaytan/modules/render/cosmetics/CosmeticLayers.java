package ctr.Shaytan.modules.render.cosmetics;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gl.ShaderProgramKeys;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import org.lwjgl.opengl.GL11;

/**
 * Свои слои рендера для косметики.
 *
 * SOLID — цветная геометрия с записью глубины: перекрывающиеся перья/лепестки сортируются
 * буфером глубины, а не порядком квадов, поэтому ничего не мигает при движении камеры.
 * SOLID_OPAQUE — то же для непрозрачной косметики, но без сортировки квадов: при альфе 1 порядок не важен,
 * всё разводит буфер глубины (сортировка тысяч квадов крыльев каждый кадр была самой дорогой частью игрока).
 * GLOW — аддитивное свечение без записи глубины (не загораживает то, что за ним). Сложение не зависит
 * от порядка, поэтому и его не сортируем.
 */
public final class CosmeticLayers {
    private CosmeticLayers() {
    }

    public static final RenderLayer SOLID = new RenderLayer("shaytan_cosmetic_solid", VertexFormats.POSITION_COLOR,
            VertexFormat.DrawMode.QUADS, 1 << 18, false, true,
            () -> {
                RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableCull();
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.depthMask(true);
            },
            () -> {
                RenderSystem.enableCull();
                RenderSystem.disableBlend();
            }) {
    };

    public static final RenderLayer SOLID_OPAQUE = new RenderLayer("shaytan_cosmetic_solid_opaque", VertexFormats.POSITION_COLOR,
            VertexFormat.DrawMode.QUADS, 1 << 18, false, false,
            () -> {
                RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
                RenderSystem.enableBlend();
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableCull();
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.depthMask(true);
            },
            () -> {
                RenderSystem.enableCull();
                RenderSystem.disableBlend();
            }) {
    };

    public static final RenderLayer GLOW = new RenderLayer("shaytan_cosmetic_glow", VertexFormats.POSITION_COLOR,
            VertexFormat.DrawMode.QUADS, 1 << 16, false, false,
            () -> {
                RenderSystem.setShader(ShaderProgramKeys.POSITION_COLOR);
                RenderSystem.enableBlend();
                RenderSystem.blendFunc(GlStateManager.SrcFactor.SRC_ALPHA, GlStateManager.DstFactor.ONE);
                RenderSystem.disableCull();
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.depthMask(false);
            },
            () -> {
                RenderSystem.depthMask(true);
                RenderSystem.defaultBlendFunc();
                RenderSystem.disableBlend();
                RenderSystem.enableCull();
            }) {
    };
}
