#version 150

// Dual Kawase, увеличение: 4 точки на рёбрах (x1) + 4 диагонали (x2), /12 — мягкий "тент", без лесенки.
in vec2 TexCoord;

uniform sampler2D Sampler0;
uniform vec2 HalfPixel;   // половина текселя ИСХОДНОЙ (меньшей) текстуры
uniform float Offset;

out vec4 OutColor;

void main() {
    vec2 o = HalfPixel * Offset;
    vec4 sum = texture(Sampler0, TexCoord + vec2(-o.x * 2.0, 0.0));
    sum += texture(Sampler0, TexCoord + vec2(-o.x, o.y)) * 2.0;
    sum += texture(Sampler0, TexCoord + vec2(0.0, o.y * 2.0));
    sum += texture(Sampler0, TexCoord + vec2(o.x, o.y)) * 2.0;
    sum += texture(Sampler0, TexCoord + vec2(o.x * 2.0, 0.0));
    sum += texture(Sampler0, TexCoord + vec2(o.x, -o.y)) * 2.0;
    sum += texture(Sampler0, TexCoord + vec2(0.0, -o.y * 2.0));
    sum += texture(Sampler0, TexCoord + vec2(-o.x, -o.y)) * 2.0;
    OutColor = vec4((sum / 12.0).rgb, 1.0);
}
