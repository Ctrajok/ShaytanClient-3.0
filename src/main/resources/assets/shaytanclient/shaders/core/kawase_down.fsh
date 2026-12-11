#version 150

// Dual Kawase, уменьшение: центр x4 + четыре диагональных соседа на полтекселя, /8.
// Линейная фильтрация текстуры делает каждую выборку средним 2x2 — получается гладкий широкий фильтр без шума.
in vec2 TexCoord;

uniform sampler2D Sampler0;
uniform vec2 HalfPixel;   // половина текселя ИСХОДНОЙ текстуры
uniform float Offset;

out vec4 OutColor;

void main() {
    vec2 o = HalfPixel * Offset;
    vec4 sum = texture(Sampler0, TexCoord) * 4.0;
    sum += texture(Sampler0, TexCoord - o);
    sum += texture(Sampler0, TexCoord + o);
    sum += texture(Sampler0, TexCoord + vec2(o.x, -o.y));
    sum += texture(Sampler0, TexCoord - vec2(o.x, -o.y));
    OutColor = vec4((sum / 8.0).rgb, 1.0);
}
