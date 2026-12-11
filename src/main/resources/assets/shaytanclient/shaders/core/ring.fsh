#version 150

// Кольцо-прогресс со сглаживанием: дорожка + дуга с градиентом по ходу (от верха по часовой).

in vec2 FragCoord;
in vec2 TexCoord;
in vec4 FragColor;

uniform vec2 Size;
uniform float Thickness;
uniform float Progress;
uniform vec4 Color1;
uniform vec4 Color2;
uniform vec4 Track;

out vec4 OutColor;

void main() {
    vec2 p = (FragCoord - 0.5) * Size;
    float r = length(p);
    float R = 0.5 * min(Size.x, Size.y) - 1.0 - 0.5 * Thickness;
    float band = 1.0 - smoothstep(0.5 * Thickness - 0.7, 0.5 * Thickness + 0.7, abs(r - R));
    if (band < 0.002) discard;
    float t = atan(p.x, -p.y) / 6.28318530718;
    if (t < 0.0) t += 1.0;
    // мягкий край конца дуги (~1.5 px)
    float edge = 1.5 / max(6.28318530718 * R, 1.0);
    float arc = 1.0 - smoothstep(Progress - edge, Progress + edge, t);
    if (Progress >= 0.999) arc = 1.0;
    vec4 col = mix(Color1, Color2, clamp(t / max(Progress, 0.001), 0.0, 1.0));
    vec4 o = mix(Track, col, arc);
    OutColor = vec4(o.rgb, o.a * band * FragColor.a);
}
