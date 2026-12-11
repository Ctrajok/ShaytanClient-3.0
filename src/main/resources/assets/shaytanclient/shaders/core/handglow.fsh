#version 150

// ItemGlow: сборка свечения поверх кадра.
// Sampler1 — чёткая маска предмета (полное разрешение), Sampler0 — она же, размытая (уменьшенная).
// Свечение рисуется только СНАРУЖИ силуэта (предмет остаётся читаемым), плюс тонкий яркий контур по краю
// и лёгкая подсветка изнутри у кромки. Цвет — плавный перелив Color1 -> Color2.
in vec2 TexCoord;

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform vec3 Color1;
uniform vec3 Color2;
uniform float Strength;  // яркость свечения
uniform float Time;
uniform float Inner;     // подсветка изнутри у края (0..1)
uniform float Outline;   // толщина чёткого контура в пикселях (0 — нет)
uniform vec2 Px;         // размер пикселя маски в UV

out vec4 OutColor;

void main() {
    float m = texture(Sampler1, TexCoord).r;
    float b = texture(Sampler0, TexCoord).r;
    float outside = 1.0 - m;

    float line = 0.0;
    if (Outline > 0.01) {
        vec2 o = Px * Outline;
        float d = texture(Sampler1, TexCoord + vec2(o.x, 0.0)).r;
        d = max(d, texture(Sampler1, TexCoord - vec2(o.x, 0.0)).r);
        d = max(d, texture(Sampler1, TexCoord + vec2(0.0, o.y)).r);
        d = max(d, texture(Sampler1, TexCoord - vec2(0.0, o.y)).r);
        vec2 q = o * 0.7071;
        d = max(d, texture(Sampler1, TexCoord + q).r);
        d = max(d, texture(Sampler1, TexCoord - q).r);
        d = max(d, texture(Sampler1, TexCoord + vec2(q.x, -q.y)).r);
        d = max(d, texture(Sampler1, TexCoord + vec2(-q.x, q.y)).r);
        line = d * outside;
    }

    float glow = (1.0 - exp(-b * Strength * 3.0)) * outside;
    float rim = m * clamp((1.0 - b) * 2.2, 0.0, 1.0) * Inner;

    float t = 0.5 + 0.5 * sin((TexCoord.x * 1.6 + TexCoord.y * 2.3) * 3.14159 - Time * 1.4);
    vec3 col = mix(Color1, Color2, t);
    // у самого края свечение "горячее" — ближе к белому, как у неоновой трубки
    vec3 hot = mix(col, vec3(1.0), 0.35);
    float a = clamp(glow + line * 0.95 + rim * 0.55, 0.0, 1.0);
    vec3 c = mix(col, hot, clamp(line + b * 0.4 * outside, 0.0, 1.0));
    OutColor = vec4(c * a, a);
}
