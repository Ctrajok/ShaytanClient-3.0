package ctr.Shaytan.util.render.providers;
import net.minecraft.client.gl.Defines;
import net.minecraft.client.gl.ShaderProgramKey;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;

public final class ResourceProvider {
	public static final ShaderProgramKey TEXTURE_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("texture"), VertexFormats.POSITION_TEXTURE_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey RECTANGLE_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("rectangle"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey BLUR_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("blur"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey RECTANGLE_BORDER_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("border"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey GRAIN_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("grain"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey VIGNETTE_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("vignette"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey COLORGRADE_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("colorgrade"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey KAWASE_DOWN_KEY = new ShaderProgramKey(getShaderIdentifier("kawase_down"), VertexFormats.POSITION, Defines.EMPTY);
	public static final ShaderProgramKey KAWASE_UP_KEY = new ShaderProgramKey(getShaderIdentifier("kawase_up"), VertexFormats.POSITION, Defines.EMPTY);
	public static final ShaderProgramKey LIQUIDGLASS_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("liquidglass"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey FROSTED_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("frosted"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey GLOWBORDER_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("glowborder"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey RING_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("ring"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey MENUIMAGE_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("menuimage"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey SKY_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("sky"), VertexFormats.POSITION, Defines.EMPTY);
	public static final ShaderProgramKey FLOW_SHADER_KEY = new ShaderProgramKey(getShaderIdentifier("flow"), VertexFormats.POSITION_COLOR, Defines.EMPTY);
	public static final ShaderProgramKey HANDGLOW_BLUR_KEY = new ShaderProgramKey(getShaderIdentifier("handglow_blur"), VertexFormats.POSITION, Defines.EMPTY);
	public static final ShaderProgramKey HANDGLOW_KEY = new ShaderProgramKey(getShaderIdentifier("handglow"), VertexFormats.POSITION, Defines.EMPTY);
	public static final ShaderProgramKey STEAM_VAPOR_KEY = new ShaderProgramKey(getShaderIdentifier("steam_vapor"), VertexFormats.POSITION, Defines.EMPTY);
	public static final ShaderProgramKey STEAM_KEY = new ShaderProgramKey(getShaderIdentifier("steam"), VertexFormats.POSITION, Defines.EMPTY);
	public static final ShaderProgramKey CHAMS_KEY = new ShaderProgramKey(getShaderIdentifier("chams"), VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL, Defines.EMPTY);
	public static final ShaderProgramKey GLASS_SHADER_KEY = new ShaderProgramKey(getGlass("data"), VertexFormats.POSITION_TEXTURE_COLOR, Defines.EMPTY);

	public static final Identifier firefly = Identifier.of("shaytanclient", "images/particles/firefly.png");
	public static final Identifier bloom = Identifier.of("shaytanclient", "images/particles/bloom.png");
	public static final Identifier snowflake = Identifier.of("shaytanclient", "images/particles/snowflake.png");
	public static final Identifier dollar = Identifier.of("shaytanclient", "images/particles/dollar.png");
	public static final Identifier heart = Identifier.of("shaytanclient", "images/particles/heart.png");
	public static final Identifier star = Identifier.of("shaytanclient", "images/particles/star.png");
	public static final Identifier spark = Identifier.of("shaytanclient", "images/particles/spark.png");
	public static final Identifier crown = Identifier.of("shaytanclient", "images/particles/crown.png");
	public static final Identifier lightning = Identifier.of("shaytanclient", "images/particles/lightning.png");
	public static final Identifier line = Identifier.of("shaytanclient", "images/particles/line.png");
	public static final Identifier point = Identifier.of("shaytanclient", "images/particles/point.png");
	public static final Identifier rhombus = Identifier.of("shaytanclient", "images/particles/rhombus.png");


	public static final Identifier marker = Identifier.of("shaytanclient", "images/targetesp/target.png");
	public static final Identifier marker2 = Identifier.of("shaytanclient", "images/targetesp/target2.png");


	public static final Identifier CUSTOM_CAPE = Identifier.of("shaytanclient", "cape/cape.png");
	public static final Identifier CUSTOM_ELYTRA = Identifier.of("shaytanclient", "cape/elytra.png");

	public static final Identifier container = Identifier.of("shaytanclient", "images/hud/container.png");

	public static final Identifier color_image = Identifier.of("shaytanclient", "images/gui/pick.png");


	private static Identifier getGlass(String name) {
		return Identifier.of("shaytanclient", "core/glass/" + name);
	}
	private static Identifier getShaderIdentifier(String name) {
		return Identifier.of("shaytanclient", "core/" + name);
	}
}