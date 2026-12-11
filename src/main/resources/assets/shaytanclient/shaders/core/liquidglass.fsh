#version 150

#moj_import <shaytanclient:common.glsl>

// Liquid Glass для кнопок: вся кнопка — одна линза (скруглённый прямоугольник по SDF).
//  - Центр почти прозрачный: лёгкое размытие фона (Dual Kawase) и чуть-чуть оптического увеличения.
//  - Фаска вдоль всей кромки (последние 4-8 px): высота — четверть окружности, фон по ней
//    нелинейно изгибается наружу, и только здесь — тонкое расхождение R/G/B (дисперсия).
//  - Острый блик 1-1.5 px по самому контуру: свет идёт со стороны курсора, поэтому ближняя к курсору
//    сторона и противоположная ей грань загораются, остальная кромка — едва заметная (~12%).
//  - Объём на тёмном фоне: светлый градиент на фаске, чистый блик сверху, лёгкая внутренняя тень снизу.
// Никакого шума и случайных выборок — гладко.

in vec2 FragCoord;
in vec2 TexCoord;
in vec4 FragColor;

uniform sampler2D Sampler0; // чёткая копия кадра
uniform sampler2D Sampler1; // среднее размытие (Dual Kawase)
uniform vec2 Size;
uniform vec4 Radius;
uniform float Smoothness;
uniform float PxScale;
uniform vec2 Mouse;    // курсор относительно угла кнопки (единицы GUI), может быть снаружи
uniform float Hover;
uniform float Press;
uniform vec4 Tint;
uniform vec3 Accent;
uniform float Opacity;

out vec4 OutColor;

float shape(vec2 p) {
    vec2 c = 0.5 * Size;
    return rdist(c - p, c - 1.0, Radius);
}

vec3 glassSample(vec2 uv, float frost) {
    return mix(texture(Sampler0, uv).rgb, texture(Sampler1, uv).rgb, frost);
}

void main() {
    vec2 p = FragCoord * Size;
    float d = shape(p);
    float alpha = 1.0 - smoothstep(1.0 - Smoothness, 1.0, d);
    if (alpha < 0.001) discard;

    // нормаль к кромке (наружу), из градиента SDF
    float e = 0.5;
    vec2 g = vec2(shape(p + vec2(e, 0.0)) - shape(p - vec2(e, 0.0)), shape(p + vec2(0.0, e)) - shape(p - vec2(0.0, e)));
    vec2 n = dot(g, g) > 1e-6 ? normalize(g) : vec2(0.0);

    // фаска: ширина 4..8 px экрана; t = 0 на кромке, 1 там, где стекло уже плоское
    float bevelPx = mix(6.0, 8.0, Hover);
    float bevel = min(bevelPx / max(PxScale, 1.0), min(Size.x, Size.y) * 0.45);
    float t = clamp(-d / bevel, 0.0, 1.0);
    float h = sqrt(max(0.0, 2.0 * t - t * t)); // профиль четверти окружности
    float bend = (1.0 - h) * (1.0 - h);        // нелинейно: резко у самого края, плавно к центру

    vec2 texel = 1.0 / vec2(textureSize(Sampler0, 0));
    vec2 toUV = vec2(PxScale, -PxScale) * texel; // единицы GUI -> UV кадра

    // 1) изгиб фона на фаске (наружу) + лёгкое увеличение в центре
    vec2 center = 0.5 * Size;
    float mag = 0.035 + 0.025 * Hover + 0.02 * Press;
    vec2 offGui = n * bend * (bevel * (1.6 + 0.8 * Hover)) + (center - p) * mag * h;
    vec2 off = offGui * toUV;

    // 2) дисперсия — только на фаске, тонко
    vec2 ca = n * bend * (0.9 + 0.7 * Hover) * toUV;

    // 3) лёгкое матирование: центр почти чистый, при наведении ещё прозрачнее
    float frost = 0.45 - 0.15 * Hover;
    vec2 uv = TexCoord + off;
    vec3 col;
    if (bend > 0.01) {
        col = vec3(glassSample(uv + ca, frost).r, glassSample(uv, frost).g, glassSample(uv - ca, frost).b);
    } else {
        col = glassSample(uv, frost);
    }

    // живость цвета
    float l = dot(col, vec3(0.2126, 0.7152, 0.0722));
    col = mix(vec3(l), col, 1.2);
    // лёгкая тонировка (стекло, а не дымка); при наведении — прозрачнее
    col = mix(col, Tint.rgb, Tint.a * (1.0 - 0.3 * Hover));

    // 4) объём: свет на фаске (ловит даже слабые звёзды и отсветы), блик сверху, тень снизу
    vec2 lightDefault = normalize(vec2(-0.45, -0.89));
    vec2 toMouse = Mouse - center;
    vec2 L = length(toMouse) > 1e-3 ? normalize(mix(lightDefault, normalize(toMouse), clamp(Hover, 0.0, 1.0))) : lightDefault;
    float facing = dot(n, L);
    col += vec3(0.05 + 0.05 * Hover) * bend * (0.6 + 0.4 * max(facing, 0.0));
    col += Accent * 0.05 * bend * Hover;
    col += vec3(0.05 + 0.02 * Hover) * pow(1.0 - FragCoord.y, 6.0) * h;
    col *= 1.0 - 0.20 * bend * smoothstep(0.35, 1.0, FragCoord.y);

    // 5) острый блик по контуру ~1.2 px экрана
    float rimW = 1.25 / max(PxScale, 1.0);
    float rimLine = 1.0 - smoothstep(rimW * 0.35, rimW * 1.35, -d);
    float spec = pow(abs(facing), 8.0);            // сторона к курсору и противоположная грань
    float key = pow(max(facing, 0.0), 14.0);         // ближняя к курсору — ярче
    float rimA = 0.12 + spec * (0.38 + 0.30 * Hover) + key * (0.25 + 0.25 * Hover);
    col = mix(col, vec3(1.0), clamp(rimLine * rimA, 0.0, 1.0));

    OutColor = vec4(clamp(col, 0.0, 1.0), alpha * Opacity * FragColor.a);
}
