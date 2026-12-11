#version 150

// Фон главного меню из картинки: растягивается на весь экран без искажений (cover), слегка
// смещается за мышью (параллакс), перекрашивается под цвета темы — оттенок картинки заменяется
// градиентом темы слева направо (как у логотипа), яркость и насыщенность сохраняются.
// Светлые места мягко "дышат".

in vec2 FragCoord;
in vec2 TexCoord;
in vec4 FragColor;

uniform sampler2D Sampler0;
uniform sampler2D Sampler1; // bg_glow: R,G — путь вдоль контура (16 бит), B — маска свечения
uniform vec2 Size;
uniform vec2 ImageSize;
uniform float Time;
uniform vec2 Mouse;
uniform vec3 Color1;
uniform vec3 Color2;
uniform float SourceHue;   // основной оттенок картинки, 0..1
uniform float Recolor;     // 0 — как есть, 1 — полностью под тему

out vec4 OutColor;

vec3 rgb2hsv(vec3 c) {
    vec4 K = vec4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
    vec4 p = mix(vec4(c.bg, K.wz), vec4(c.gb, K.xy), step(c.b, c.g));
    vec4 q = mix(vec4(p.xyw, c.r), vec4(c.r, p.yzx), step(p.x, c.r));
    float d = q.x - min(q.w, q.y);
    float e = 1.0e-10;
    return vec3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}

vec3 hsv2rgb(vec3 c) {
    vec3 p = abs(fract(c.xxx + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0);
    return c.z * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), c.y);
}

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }

// Фаза "гирлянды" хранится 16 битами в R,G. Аппаратная билинейная фильтрация смешивает старший и младший
// байты по отдельности — на стыках байтов фаза "прыгала", по контуру знака бежали мерцающие искры.
// Поэтому читаем 4 соседних текселя без фильтрации, декодируем каждый и смешиваем уже готовые значения.
float decodePhase(vec4 t) {
    return (floor(t.r * 255.0 + 0.5) * 256.0 + floor(t.g * 255.0 + 0.5)) / 65535.0;
}

void glowAt(vec2 uv, out float phase, out float mask) {
    vec2 sz = vec2(textureSize(Sampler1, 0));
    vec2 p = clamp(uv, 0.0, 1.0) * sz - 0.5;
    ivec2 i0 = ivec2(floor(p));
    vec2 f = fract(p);
    ivec2 mx = ivec2(sz) - 1;
    vec4 a = texelFetch(Sampler1, clamp(i0, ivec2(0), mx), 0);
    vec4 b = texelFetch(Sampler1, clamp(i0 + ivec2(1, 0), ivec2(0), mx), 0);
    vec4 c = texelFetch(Sampler1, clamp(i0 + ivec2(0, 1), ivec2(0), mx), 0);
    vec4 d = texelFetch(Sampler1, clamp(i0 + ivec2(1, 1), ivec2(0), mx), 0);
    float pa = decodePhase(a), pb = decodePhase(b), pc = decodePhase(c), pd = decodePhase(d);
    // на разрезах контура фаза рвётся — там берём ближайший тексель, а не среднее
    float spread = max(max(pa, pb), max(pc, pd)) - min(min(pa, pb), min(pc, pd));
    if (spread > 0.08) {
        vec4 n = f.x < 0.5 ? (f.y < 0.5 ? a : c) : (f.y < 0.5 ? b : d);
        phase = decodePhase(n);
    } else {
        phase = mix(mix(pa, pb, f.x), mix(pc, pd, f.x), f.y);
    }
    mask = mix(mix(a.b, b.b, f.x), mix(c.b, d.b, f.x), f.y);
}

// 4 выборки на пиксель экрана: при параллаксе тонкие светящиеся линии не "дрожат" (нет алиасинга)
vec3 sampleImage(vec2 uv, vec2 px) {
    vec3 s = texture(Sampler0, uv + px * vec2(-0.25, -0.25)).rgb;
    s += texture(Sampler0, uv + px * vec2(0.25, -0.25)).rgb;
    s += texture(Sampler0, uv + px * vec2(-0.25, 0.25)).rgb;
    s += texture(Sampler0, uv + px * vec2(0.25, 0.25)).rgb;
    return s * 0.25;
}

void main() {
    // cover: заполняем экран, лишнее обрезается по центру; запас 4% под параллакс
    vec2 imgSize = vec2(textureSize(Sampler0, 0));
    float sa = Size.x / max(Size.y, 1.0), ia = imgSize.x / max(imgSize.y, 1.0);
    vec2 uv = FragCoord - 0.5;
    vec2 k = vec2(1.0);
    if (sa > ia) k.y = ia / sa; else k.x = sa / ia;
    uv *= k;
    uv /= 1.04;
    uv -= (Mouse - 0.5) * 0.015;
    uv += 0.5;
    // размер одного пикселя экрана в UV картинки
    vec2 px = k / 1.04 / max(Size, vec2(1.0));
    vec3 src = sampleImage(uv, px);

    vec3 hsv = rgb2hsv(src);
    vec3 h1 = rgb2hsv(Color1), h2 = rgb2hsv(Color2);
    // серый цвет темы не имеет оттенка — берём оттенок второго цвета (иначе выходил красный, hue = 0)
    if (h1.y < 0.08 && h2.y >= 0.08) h1.x = h2.x;
    if (h2.y < 0.08 && h1.y >= 0.08) h2.x = h1.x;
    float dh = h2.x - h1.x;
    if (dh > 0.5) dh -= 1.0;
    if (dh < -0.5) dh += 1.0;
    float gx = smoothstep(0.1, 0.95, FragCoord.x);
    float target = fract(h1.x + dh * gx);
    float shift = target - SourceHue;
    // насыщенность — как у темы: серая/белая тема даёт серую картинку, а не красную
    float themeSat = mix(h1.y, h2.y, gx);
    float satK = smoothstep(0.02, 0.55, themeSat);
    // яркость серой темы: тёмно-серая тема — темнее картинка, светлая — как есть
    float themeVal = mix(h1.z, h2.z, gx);
    float valK = mix(mix(0.55, 1.0, smoothstep(0.15, 0.85, themeVal)), 1.0, satK);
    vec3 rec = hsv2rgb(vec3(fract(hsv.x + shift), hsv.y * satK, hsv.z * valK));
    vec3 col = mix(src, rec, Recolor);

    // свечение очень медленно "дышит" (без пульсации всего кадра)
    float glow = smoothstep(0.25, 0.85, hsv.z);
    col *= 1.0 + 0.035 * sin(Time * 0.6) * glow;

    // гирлянда: волны света бегут ВДОЛЬ контуров знака (путь посчитан заранее — tools/icons/make_logo_glow.py),
    // у каждой волны яркая голова и мягкий хвост. Без высокочастотного мерцания "лампочек".
    float path, mask;
    glowAt(uv, path, mask);
    if (mask > 0.004) {
        float waves = 0.0;
        for (int w = 0; w < 3; w++) {
            float d = fract(path * 3.0 - Time * 0.12 + float(w) / 3.0);
            float head = smoothstep(0.0, 0.05, d);
            waves += head * head * exp(-d / 0.14);
        }
        float breathe = 0.15 + 0.04 * sin(Time * 0.9);
        vec3 themeGlow = mix(mix(Color1, Color2, gx), vec3(1.0), 0.3);
        if (satK < 0.5) themeGlow = mix(vec3(0.9), themeGlow, satK * 2.0);
        col += themeGlow * mask * (breathe + waves * 1.2) * Recolor;
    }

    // дизеринг против полос в тёмных градиентах (по пикселю экрана, статичный — не "шумит")
    col += (hash(floor(gl_FragCoord.xy)) - 0.5) / 255.0 * 1.5;
    OutColor = vec4(clamp(col, 0.0, 1.0), FragColor.a);
}
