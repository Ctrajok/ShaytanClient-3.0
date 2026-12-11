#version 150

#moj_import <shaytanclient:common.glsl>

// Liquid Glass панелей (HUD, меню, контейнеры) — ближе к настоящему стеклу iOS 26:
//  1) форма — "непрерывные" углы как у Apple (сглаженный суперэллипс, а не дуга окружности);
//  2) тело — матовое: гладкий Dual Kawase + живость цвета (vibrancy); над светлым фоном стекло само
//     притемняется мягким "коленом", сохраняя оттенок (а не превращаясь в серую плашку) — белый текст читается;
//  3) фаска-линза у кромки (~13 px): фон по ней заметно изгибается наружу, и здесь берётся ПОЧТИ ЧЁТКИЙ кадр —
//     поэтому изгиб реально видно (на одном размытии он пропадал), плюс тонкая дисперсия R/G/B у самого края;
//  4) свет: френелевская светлая кромка по фаске, тонкий острый блик 1 px — ярче сверху-слева (свет),
//     слабее снизу-справа (отражение), мягкое внутреннее свечение вдоль освещённой кромки, лёгкая тень у низа.
// Без шума и случайных выборок — гладко.

in vec2 FragCoord;
in vec2 TexCoord;
in vec4 FragColor;

uniform sampler2D Sampler0; // среднее размытие (половина разрешения)
uniform sampler2D Sampler1; // сильное размытие (половина разрешения)
uniform sampler2D Sampler2; // чёткая копия кадра (полное разрешение) — для преломления у кромки
uniform vec2 Size;
uniform vec4 Radius;
uniform float Smoothness;
uniform float BlurRadius;
uniform float PxScale;
uniform vec4 Tint;
uniform float Saturation;
uniform float Refraction;
uniform float Chroma;
uniform float Rim;
uniform float Sheen;
uniform float Opacity;
uniform float LumaCap; // предельная яркость тела стекла (читаемость белого текста)
uniform float Lens;    // насколько чётким видно преломление у кромки (0 — только размытие)

out vec4 OutColor;

float luma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

// скруглённый прямоугольник с "непрерывными" углами (p-норма в углу вместо окружности)
float shape(vec2 p) {
    vec2 b = 0.5 * Size - 1.0;
    vec2 q = abs(p - 0.5 * Size);
    float r = min(Radius.x * 1.2, min(b.x, b.y));
    vec2 d = q - b + r;
    vec2 m = max(d, 0.0);
    const float n = 2.6;
    float l = pow(pow(m.x, n) + pow(m.y, n), 1.0 / n);
    return min(max(d.x, d.y), 0.0) + l - r;
}

void main() {
    vec2 p = FragCoord * Size;
    float d = shape(p);
    float px = 1.0 / max(PxScale, 1.0); // один пиксель экрана в единицах GUI
    float alpha = clamp(0.5 - d / (px * 1.25 * max(Smoothness, 0.05)), 0.0, 1.0);
    if (alpha < 0.001) discard;

    float e = 0.35;
    vec2 g = vec2(shape(p + vec2(e, 0.0)) - shape(p - vec2(e, 0.0)), shape(p + vec2(0.0, e)) - shape(p - vec2(0.0, e)));
    vec2 n = dot(g, g) > 1e-8 ? normalize(g) : vec2(0.0, -1.0);

    // фаска: t = 0 на кромке, 1 там, где стекло уже плоское; профиль — четверть окружности
    float band = min(13.0 * px, min(Size.x, Size.y) * 0.32);
    float t = clamp(-d / band, 0.0, 1.0);
    float h = sqrt(max(0.0, 2.0 * t - t * t));
    float slope = 1.0 - h;
    float s2 = slope * slope;

    vec2 texel = 1.0 / vec2(textureSize(Sampler2, 0));
    vec2 guiToUV = vec2(PxScale, -PxScale) * texel;

    // 1) преломление: фон на фаске изгибается наружу, резко у края и плавно к центру
    vec2 uv = TexCoord + n * band * Refraction * pow(slope, 2.2) * 1.1 * guiToUV;
    vec2 ca = n * Chroma * slope * s2 * 1.6 * guiToUV;

    // 2) тело — матовое стекло
    float k = smoothstep(4.0, 12.0, BlurRadius);
    vec3 col = mix(texture(Sampler0, uv).rgb, texture(Sampler1, uv).rgb, k);

    // 3) у кромки — почти чёткий изогнутый фон с лёгкой дисперсией (видно, что это линза)
    if (slope > 0.02 && Lens > 0.0) {
        vec3 sharpC = vec3(texture(Sampler2, uv + ca).r, texture(Sampler2, uv).g, texture(Sampler2, uv - ca).b);
        vec3 lensC = mix(texture(Sampler0, uv).rgb, sharpC, 0.6);
        col = mix(col, lensC, Lens * smoothstep(0.05, 0.8, slope));
    }

    // 4) живость цвета (размытие "сереет")
    float l = luma(col);
    col = max(mix(vec3(l), col, Saturation), 0.0);

    // 5) адаптивное притемнение с мягким коленом: оттенок сохраняется, яркость не выше LumaCap
    float cap = LumaCap * (1.0 + 0.35 * s2); // на фаске стекло может быть чуть светлее — там играет свет
    float knee = cap * 0.55;
    float lc = max(luma(col), 1e-4);
    float target = lc <= knee ? lc : knee + (cap - knee) * (1.0 - exp(-(lc - knee) / max(cap - knee, 1e-3)));
    col *= target / lc;

    // 6) тонировка + молочная дымка (стекло читается как стекло даже над чёрным)
    col = mix(col, Tint.rgb, Tint.a);
    col += vec3(0.022);

    // 7) объём: френелевская светлая фаска, мягкий свет сверху, тень у нижней кромки
    vec2 L = normalize(vec2(-0.6, -0.8));
    float ndl = dot(n, L);
    col += vec3(0.075 * Rim) * s2 * (0.55 + 0.45 * max(ndl, 0.0));
    col += vec3(Sheen) * pow(1.0 - FragCoord.y, 2.5) * (0.6 + 0.4 * h);
    col *= 1.0 - 0.20 * s2 * smoothstep(0.35, 1.0, FragCoord.y);

    // 8) блик по кромке: тонкая линия 1 px + мягкое свечение внутрь вдоль освещённой стороны
    float dIn = max(-d, 0.0);
    float line = 1.0 - smoothstep(px * 0.55, px * 1.7, dIn);
    float glowIn = exp(-dIn / (px * 4.0));
    float lit = pow(max(ndl, 0.0), 2.0);
    float back = pow(max(-ndl, 0.0), 3.0) * 0.5;
    float spec = lit + back;
    col += vec3(Rim) * (line * (0.12 + 0.78 * spec) + glowIn * 0.14 * spec);

    OutColor = vec4(clamp(col, 0.0, 1.0), alpha * Opacity * FragColor.a);
}
