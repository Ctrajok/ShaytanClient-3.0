#version 150

// Фон ShaytanClient: "шёлковый" поток — domain-warped fbm в цветах темы,
// с тонкими светящимися изолиниями и мягкой глубиной.

in vec2 FragCoord;
in vec4 FragColor;

uniform vec2 Size;
uniform float Time;
uniform vec3 Color1;
uniform vec3 Color2;
uniform vec3 Color3;
uniform vec2 Mouse;
uniform float Intensity;

out vec4 OutColor;

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    vec2 u = f * f * (3.0 - 2.0 * f);
    float a = hash(i);
    float b = hash(i + vec2(1.0, 0.0));
    float c = hash(i + vec2(0.0, 1.0));
    float d = hash(i + vec2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    mat2 m = mat2(1.6, 1.2, -1.2, 1.6);
    for (int i = 0; i < 5; i++) {
        v += a * noise(p);
        p = m * p;
        a *= 0.5;
    }
    return v;
}

void main() {
    vec2 uv = FragCoord;
    float aspect = Size.x / max(Size.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5) * 2.2;
    p += (Mouse - 0.5) * 0.16;
    float t = Time * 0.045;

    vec2 q = vec2(fbm(p + vec2(0.0, t)), fbm(p + vec2(5.2, 1.3) - t));
    vec2 r = vec2(fbm(p + 3.5 * q + vec2(1.7, 9.2) + 0.7 * t),
                  fbm(p + 3.5 * q + vec2(8.3, 2.8) - 0.5 * t));
    float f = fbm(p + 3.0 * r);

    vec3 col = vec3(0.026, 0.025, 0.037);
    col = mix(col, Color1, clamp(f * f * 1.7, 0.0, 1.0) * 0.60);
    col = mix(col, Color2, clamp(dot(q, q) * 0.55, 0.0, 1.0) * 0.45);
    col = mix(col, Color3, clamp(r.x * r.x, 0.0, 1.0) * 0.22);

    // тонкие светящиеся нити по изолиниям поля
    float iso = abs(fract(f * 7.0 - Time * 0.035) - 0.5);
    float silk = smoothstep(0.05, 0.0, iso) * smoothstep(0.35, 0.78, f);
    col += mix(Color1, Color2, uv.x) * silk * 0.20;

    // глубина: тени во "впадинах" поля и мягкое затемнение к краям
    col *= 0.30 + 0.95 * f * f;
    float vig = smoothstep(1.30, 0.20, length((uv - vec2(0.55, 0.5)) * vec2(aspect * 0.75, 1.0)));
    col *= mix(0.40, 1.0, vig);

    col *= Intensity;
    OutColor = vec4(col, FragColor.a);
}
