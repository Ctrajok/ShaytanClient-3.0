#version 150

#moj_import <shaytanclient:common.glsl>

// Живая кромка: тонкая линия по краю скруглённого прямоугольника, цвет перетекает по кругу
// (градиент темы вращается со временем), снаружи — мягкое свечение.

in vec2 FragCoord;
in vec2 TexCoord;
in vec4 FragColor;

uniform vec2 Size;      // весь квад (с полями под свечение)
uniform vec2 Inner;     // сам прямоугольник
uniform vec4 Radius;
uniform float Thickness;
uniform float Glow;
uniform float GlowStrength;
uniform vec4 Color1;
uniform vec4 Color2;
uniform float Time;
uniform float Speed;

out vec4 OutColor;

void main() {
    vec2 c = 0.5 * Size;
    vec2 p = FragCoord * Size;
    float d = rdist(c - p, 0.5 * Inner, Radius);
    float half_t = 0.5 * Thickness;
    float line = 1.0 - smoothstep(half_t - 0.6, half_t + 0.6, abs(d + half_t));
    float glow = d > 0.0 ? exp(-d / max(Glow, 0.001)) * GlowStrength : 0.0;
    float ang = atan(p.y - c.y, p.x - c.x);
    float k = 0.5 + 0.5 * sin(ang + Time * Speed);
    vec4 col = mix(Color1, Color2, k);
    float a = col.a * max(line, glow) * FragColor.a;
    if (a < 0.002) discard;
    OutColor = vec4(col.rgb, a);
}
