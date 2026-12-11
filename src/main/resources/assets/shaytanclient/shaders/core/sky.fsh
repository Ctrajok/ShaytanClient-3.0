#version 150

// Небо модуля World. Три независимых слоя:
//  1) небо: 0 — ванильное (тогда шейдер рисует только слои 2-3 поверх, аддитивно), 1 — цвета темы,
//     2 — свой цвет, 3 — закат, 4 — космос (млечный путь), 5 — аврора (тёмно-фиолетовое небо с розовым заревом,
//     большие светящиеся шторы сияния днём и ночью);
//  2) северное сияние — висящие "шторы" света (цвет темы / классика / свой);
//  3) звёзды: 0 — ванильные (рисует игра), 1 — яркие, 2 — цветные, 3 — с падающими звёздами, 4 — скрыты.
//
// Производительность. Сияние и туманности — самое дорогое (десятки слоёв шума на пиксель), но они плавные, им не
// нужно полное разрешение. Поэтому рисуем в два прохода:
//   Pass 1 — небо + сияние + туманности в уменьшенную текстуру (1/2..1/2.5 экрана, в 4-6 раз меньше пикселей);
//   Pass 2 — на весь экран: растягиваем эту текстуру (линейно) и сверху чёткие звёзды, кометы, метеоры.
//   Pass 0 — всё сразу в полном разрешении (качество "Красиво").
// Число слоёв сияния и октав шума тоже зависит от качества.

in vec3 RayDir;

uniform sampler2D Sampler0;  // Pass 2: небо, нарисованное в уменьшенном разрешении

uniform vec3 SunDir;
uniform float Time;
uniform vec3 SkyColor;   // ванильный цвет неба (с учётом времени суток и погоды)
uniform vec3 SkyFog;   // цвет тумана — к нему уходим у горизонта, чтобы не было шва с землёй
uniform vec3 Color1;
uniform vec3 Color2;
uniform vec3 CustomSky;
uniform float Rain;
uniform float SkyMode;
uniform float Overlay;       // 1 — рисуем только сияние и звёзды поверх ванильного неба (аддитивно)
uniform float Aurora;        // яркость сияния (0 — выкл)
uniform vec3 AuroraC1;
uniform vec3 AuroraC2;
uniform float StarMode;
uniform float StarDensity;
uniform float StarBrightness; // ванильная яркость звёзд (ночь, погода)
uniform float FogFill;        // 1 — включён свой туман: небо заливается его цветом (градиентом к зениту)
uniform float AuroraDay;      // 0..1 — сияние видно и днём
uniform float EndSky;         // 1 — рисуем небо Энда (солнца нет, всегда "ночь")
uniform float Pass;           // 0 — всё сразу, 1 — только плавное небо, 2 — склейка + звёзды
uniform vec2 ScreenSize;      // размер экрана в пикселях (Pass 2)
uniform float AuroraSteps;    // слоёв сияния (8..32)
uniform float Quality;        // 0 — макс. FPS, 1 — баланс, 2 — красиво
uniform float LiveStars;      // 1 — звёзды мерцают, медленно плывут и чуть отстают при повороте камеры
uniform float Comets;         // 1 — кометы и метеоры в режиме "Космос"
uniform vec3 StarLag;         // инерция звёзд: вектор поворота (ось * угол) от камеры к "отстающей" камере

out vec4 fragColor;

float hash(vec3 p) {
    p = fract(p * 0.3183099 + 0.1);
    p *= 17.0;
    return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
}

float noise(vec3 x) {
    vec3 i = floor(x);
    vec3 f = fract(x);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(mix(hash(i), hash(i + vec3(1, 0, 0)), f.x),
                   mix(hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)), f.x), f.y),
               mix(mix(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), f.x),
                   mix(hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}

// октав: 3 (макс. FPS) .. 5 (красиво)
float fbm(vec3 p) {
    int oct = Quality < 0.5 ? 3 : (Quality < 1.5 ? 4 : 5);
    float a = 0.5, s = 0.0;
    for (int i = 0; i < 5; i++) {
        if (i >= oct) break;
        s += a * noise(p);
        p = p * 2.03 + vec3(1.7, 9.2, 3.1);
        a *= 0.5;
    }
    return s;
}

float luma(vec3 c) {
    return dot(c, vec3(0.299, 0.587, 0.114));
}

vec3 hue(float h) {
    return clamp(abs(fract(h + vec3(0.0, 2.0 / 3.0, 1.0 / 3.0)) * 6.0 - 3.0) - 1.0, 0.0, 1.0);
}

// поворот вектора v вокруг единичной оси k на угол a (формула Родрига)
vec3 rotAxis(vec3 v, vec3 k, float a) {
    float c = cos(a), s = sin(a);
    return v * c + cross(k, v) * s + k * dot(k, v) * (1.0 - c);
}

// направление в системе небосвода: звёзды вращаются вместе с солнцем
vec3 toSky(vec3 d, vec3 sun) {
    return vec3(d.x * sun.y - d.y * sun.x, d.x * sun.x + d.y * sun.y, d.z);
}

const vec3 GALAXY_POLE = vec3(0.3266, 0.5613, 0.7604); // normalize(0.32, 0.55, 0.77)

// Звёзды одного слоя: ячейки на сфере направлений, в части ячеек — точка со своим размером и цветом.
// pixel — угловой размер пикселя (в единицах ячейки), по нему сглаживается край.
vec3 starLayer(vec3 d, float scale, float density, float pixel, float colorful) {
    vec3 p = d * scale;
    vec3 id = floor(p);
    vec3 f = fract(p) - 0.5;
    float h = hash(id);
    if (h < 1.0 - density) return vec3(0.0);
    vec3 off = vec3(hash(id + 3.1), hash(id + 7.7), hash(id + 1.3)) - 0.5;
    float r = length(f - off * 0.55);
    float size = mix(0.035, 0.11, pow(hash(id + 5.3), 3.0));
    float px = pixel * scale;
    float core = 1.0 - smoothstep(size, size + px * 1.2, r);
    float halo = exp(-r * r / (size * size * 9.0 + px * px)) * 0.35;
    if (core + halo < 0.002) return vec3(0.0);
    float tw = 0.8 + 0.2 * sin(Time * (0.6 + h * 1.6) + h * 50.0); // медленное "дыхание"
    vec3 base = mix(vec3(0.75, 0.85, 1.0), vec3(1.0, 0.9, 0.75), hash(id + 9.1)); // от голубоватых до тёплых
    vec3 tint = mix(base, mix(Color1, Color2, hash(id + 2.2)) * 1.2 + 0.15, colorful * 0.7);
    tint = mix(tint, hue(hash(id + 4.4)) * 0.8 + 0.25, colorful * 0.35);
    if (LiveStars > 0.5) {
        // мерцание (как у настоящих звёзд сквозь воздух): быстрые неровные колебания яркости и лёгкий сдвиг цвета;
        // у каждой звезды своя сила мерцания
        float f1 = sin(Time * (2.1 + h * 4.7) + h * 91.0);
        float f2 = sin(Time * (3.3 + h * 2.9) + h * 17.0);
        float amount = smoothstep(0.25, 1.0, hash(id + 6.6));
        tw = mix(tw, 0.45 + 0.75 * (0.5 + 0.5 * f1 * f2), amount * 0.8);
        tint *= 1.0 + vec3(0.12 * f1, 0.04 * f2, -0.12 * f1) * amount;
        // редкие вспышки: звезда на миг ярко разгорается и гаснет
        float flare = pow(max(0.0, sin(Time * 0.31 + h * 230.0)), 80.0) * step(0.82, hash(id + 8.8));
        tw += flare * 2.8;
        halo *= 1.0 + flare * 3.0;
    }
    return tint * (core + halo) * tw;
}

vec3 starfield(vec3 d, vec3 sun, float pixel) {
    float colorful = StarMode > 1.5 && StarMode < 2.5 ? 1.0 : 0.0;
    float dens = StarDensity;
    vec3 s1 = toSky(d, sun), s2 = s1, s3 = s1;
    if (LiveStars > 0.5) {
        // инерция: при повороте камеры ближние (крупные) звёзды чуть отстают и догоняют, дальние почти нет —
        // небо "объёмное", а не нарисованное
        s1 = toSky(normalize(d + cross(StarLag, d)), sun);
        s2 = toSky(normalize(d + cross(StarLag * 0.55, d)), sun);
        s3 = toSky(normalize(d + cross(StarLag * 0.2, d)), sun);
        // медленный дрейф: слои плывут вокруг полюса галактики с разной скоростью
        float w = Time * 0.004;
        s1 = rotAxis(s1, GALAXY_POLE, w * 1.8);
        s2 = rotAxis(s2, GALAXY_POLE, w * 1.35);
        s3 = rotAxis(s3, GALAXY_POLE, w);
    }
    vec3 s = starLayer(s1, 90.0, 0.020 * dens, pixel, colorful) * 1.1;
    s += starLayer(s2, 180.0, 0.030 * dens, pixel, colorful) * 0.75;
    s += starLayer(s3, 320.0, 0.045 * dens, pixel, colorful) * 0.45;
    return s;
}

// Падающие звёзды: несколько "окон" времени, в каждом — короткий росчерк по небу
vec3 shootingStars(vec3 d, float rate) {
    vec3 acc = vec3(0.0);
    for (int k = 0; k < 3; k++) {
        float period = (5.5 + float(k) * 2.3) * rate;
        float tt = Time / period + float(k) * 0.37;
        float epoch = floor(tt);
        float ph = fract(tt);
        float life = 0.16 / rate;          // доля периода, пока звезда летит
        if (ph > life) continue;
        float u = ph / life;
        vec3 e = vec3(epoch, float(k) * 13.1, 7.0);
        // старт высоко на небе, направление — вниз-вбок
        float az = hash(e) * 6.2831;
        float el = mix(0.45, 0.95, hash(e + 1.7));
        vec3 start = normalize(vec3(cos(az) * cos(el), sin(el), sin(az) * cos(el)));
        if (dot(d, start) < 0.75) continue; // пиксель далеко от росчерка
        vec3 side = normalize(cross(start, vec3(0.0, 1.0, 0.0)));
        vec3 dir = normalize(side * (hash(e + 3.3) > 0.5 ? 1.0 : -1.0) + vec3(0.0, -0.55, 0.0));
        float len = mix(0.18, 0.32, hash(e + 5.5));
        vec3 head = normalize(start + dir * u * len * 2.2);
        vec3 tail = normalize(start + dir * max(u * len * 2.2 - len, 0.0));
        // расстояние от луча до отрезка tail-head (хорда на сфере)
        vec3 ab = head - tail;
        float t = clamp(dot(d - tail, ab) / max(dot(ab, ab), 1e-6), 0.0, 1.0);
        // точку хорды возвращаем на сферу: иначе середина росчерка "проваливалась" внутрь и гасла
        float dist = length(d - normalize(tail + ab * t));
        float fade = sin(u * 3.14159);
        float w = 0.0016 + 0.0024 * t;
        float streak = exp(-dist * dist / (w * w)) * t * t * fade;
        acc += mix(vec3(0.8, 0.9, 1.0), mix(Color1, Color2, 0.5) + 0.3, 0.35) * streak * 1.6;
    }
    return acc;
}

// Кометы ("Космос"): яркое ядро в светящейся коме, прямой голубой ионный хвост и изогнутый тёплый пылевой.
// Каждая плывёт по дуге через небо ~10-15 с, потом пауза; хвост всегда за спиной по ходу полёта.
vec3 comets(vec3 d) {
    vec3 acc = vec3(0.0);
    for (int k = 0; k < 2; k++) {
        float period = 24.0 + float(k) * 15.0;
        float tt = Time / period + float(k) * 0.53;
        float epoch = floor(tt);
        float ph = fract(tt);
        float life = 0.45;
        if (ph > life) continue;
        float u = ph / life;
        vec3 e = vec3(epoch * 1.37 + 3.0, float(k) * 7.3 + 2.0, 11.0);
        float az = hash(e) * 6.2831;
        float el = mix(0.30, 0.85, hash(e + 1.9));
        vec3 start = normalize(vec3(cos(az) * cos(el), sin(el), sin(az) * cos(el)));
        vec3 side = normalize(cross(start, vec3(0.0, 1.0, 0.0)));
        vec3 upv = cross(side, start);
        float ang = (hash(e + 3.7) - 0.5) * 1.4;
        vec3 mv = normalize(side * cos(ang) * (hash(e + 4.4) > 0.5 ? 1.0 : -1.0) - upv * (0.2 + 0.4 * abs(sin(ang))));
        float arc = mix(0.45, 0.85, hash(e + 5.1));       // сколько радиан пролетит за жизнь
        float a = u * arc;
        vec3 head = normalize(start * cos(a) + mv * sin(a));
        vec3 tailDir = -normalize(-start * sin(a) + mv * cos(a));
        float len = mix(0.16, 0.30, hash(e + 6.3));
        if (dot(d, head) < cos(len + 0.08)) continue;     // быстрая отсечка: пиксель далеко от кометы
        vec3 rel = d - head;
        rel -= head * dot(rel, head);                      // в плоскость неба у головы — хвост не "уходит" со сферы
        float t = max(dot(rel, tailDir), 0.0);
        float tn = clamp(t / len, 0.0, 1.0);
        vec3 bend = normalize(cross(head, tailDir));
        float perpIon = length(rel - tailDir * t);
        float perpDust = length(rel - tailDir * t - bend * (0.32 * t * t / len));
        float wIon = 0.0022 + tn * 0.010;
        float wDust = 0.0040 + tn * 0.026;
        // хвост чуть колышется
        float flick = 0.85 + 0.15 * sin(Time * 3.0 + tn * 18.0 + float(k) * 4.0);
        float ion = exp(-perpIon * perpIon / (wIon * wIon)) * pow(1.0 - tn, 1.3) * flick;
        float dust = exp(-perpDust * perpDust / (wDust * wDust)) * pow(1.0 - tn, 2.0);
        float r2 = dot(rel, rel);
        float core = exp(-r2 / 0.0000035);
        float coma = exp(-r2 / 0.00012);
        float env = smoothstep(0.0, 0.12, u) * smoothstep(1.0, 0.82, u);
        vec3 ionC = mix(vec3(0.55, 0.80, 1.0), Color1 * 0.6 + 0.4, 0.25);
        vec3 dustC = mix(vec3(1.0, 0.86, 0.62), mix(Color1, Color2, 0.5) * 0.7 + 0.3, 0.3);
        vec3 comaC = vec3(0.70, 1.0, 0.92);
        acc += (ionC * ion * 0.85 + dustC * dust * 0.6 + comaC * coma * 0.55 + vec3(1.0) * core * 2.2) * env;
    }
    return acc;
}

// плавный 2D value noise (интерполяция quintic)
float vnoise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
    float a = hash(vec3(i, 1.7)), b = hash(vec3(i + vec2(1.0, 0.0), 1.7));
    float c = hash(vec3(i + vec2(0.0, 1.0), 1.7)), e = hash(vec3(i + vec2(1.0, 1.0), 1.7));
    return mix(mix(a, b, f.x), mix(c, e, f.x), f.y);
}

float fbm2(vec2 p, int oct) {
    float s = 0.0, a = 0.55;
    for (int i = 0; i < 3; i++) {
        if (i >= oct) break;
        s += a * vnoise(p);
        p = p * 2.07 + vec2(3.1, 1.7);
        a *= 0.5;
    }
    return s;
}

// Северное сияние: луч пересекает стопку тонких слоёв на разной высоте. В каждом слое по изгибистой
// линии шума идёт светящаяся лента; ленты соседних слоёв почти совпадают по горизонтали — вместе они
// складываются в вертикальные "шторы". Внизу — яркий зелёный (или первый цвет), к верху — второй цвет.
// Слоёв — AuroraSteps (раньше всегда 32), старт слоя чуть сдвинут для каждого пикселя: при малом числе слоёв
// вместо "лесенки" полос — мягкий переход.
vec3 aurora(vec3 d, float night) {
    if (d.y <= 0.0 || Aurora <= 0.0) return vec3(0.0);
    float horizon = smoothstep(0.0, 0.18, d.y);
    float vis = horizon * (0.15 + 0.85 * max(night, AuroraDay)) * Aurora;
    if (vis < 0.003) return vec3(0.0);
    float T = Time;
    int N = int(clamp(AuroraSteps, 4.0, 32.0));
    float invN = 1.0 / float(N);
    int warpOct = Quality < 1.5 ? 2 : 3;
    int ribOct = Quality < 0.5 ? 2 : 3;
    float jit = fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715))));
    vec3 acc = vec3(0.0);
    for (int i = 0; i < 32; i++) {
        if (i >= N) break;
        float fi = (float(i) + jit * 0.9) * invN;
        float h = 1.0 + fi * 1.4;                      // высота слоя
        vec2 p = d.xz * (h / max(d.y, 0.04));          // точка луча на слое
        vec2 q = p * 0.055 + vec2(T * 0.010, T * 0.004);
        float warp = fbm2(q * 0.7 + vec2(0.0, T * 0.02), warpOct) * 2.2;   // медленный изгиб лент
        float n = fbm2(vec2(q.x * 1.3 + warp, q.y * 0.45), ribOct);
        float dn = n - 0.52;
        float ribbon = exp(-dn * dn * 121.0);          // тонкая лента вдоль линии шума
        float glow = exp(-dn * dn * 12.96) * 0.22;     // мягкое свечение вокруг ленты
        if (ribbon + glow < 0.01) continue;            // далеко от ленты — шум складок не считаем
        float folds = 0.65 + 0.35 * vnoise(vec2(p.x * 0.9 + T * 0.15, fi * 3.0)); // складки шторы
        // вертикальные лучи: одинаковые во всех слоях — складываются в "струны" шторы
        float rays = 0.55 + 0.45 * vnoise(vec2((p.x - p.y * 0.35) * 2.2 + T * 0.35, T * 0.05));
        float fade = pow(1.0 - fi, 1.45);                         // к верху шторы гаснут
        vec3 col = mix(AuroraC1, AuroraC2, smoothstep(0.0, 0.85, fi));
        acc += col * (ribbon * rays + glow) * folds * fade;
    }
    acc *= 10.0 * invN;
    return acc * vis;
}

// ---------------------------------------------------------------- слой 1 + 2: плавное небо и сияние
vec3 skyBase(vec3 d, vec3 sun, float day, float night, float sunDot, float hz) {
    float up = d.y;
    vec3 base = SkyColor;
    vec3 c1 = Color1, c2 = Color2;
    float T = Time;
    vec3 sd = toSky(d, sun);
    vec3 col = vec3(0.0);
    if (SkyMode < 0.5) {
        col = base; // ванильный цвет неба
    } else if (SkyMode < 1.5 || (SkyMode > 1.5 && SkyMode < 2.5)) {
        // цвета темы или свой цвет: зенит насыщенный, горизонт светлее, мягкое гало у солнца
        vec3 a = SkyMode < 1.5 ? c1 : CustomSky;
        vec3 b = SkyMode < 1.5 ? c2 : mix(CustomSky, vec3(1.0), 0.35);
        vec3 zen = mix(a * 0.10 + vec3(0.005, 0.006, 0.02), mix(base, a, 0.45), day);
        vec3 hor = mix(b * 0.30, mix(base * 1.1, b, 0.40) + 0.06, day);
        col = mix(zen, hor, pow(hz, 2.4));
        col += mix(b, vec3(1.0, 0.86, 0.62), 0.55) * pow(sunDot, 10.0) * 0.32 * day;
    } else if (SkyMode < 3.5) {
        // закат: вечный "золотой час" — тёплый горизонт в тоне темы и прохладный зенит
        vec3 warm = mix(c2, vec3(1.0, 0.52, 0.24), 0.45);
        vec3 zen = mix(c1 * 0.22 + vec3(0.01, 0.01, 0.03), mix(base, c1, 0.30) * 0.85, day);
        col = mix(zen, warm * mix(0.55, 1.05, day), pow(hz, 3.2));
        if (up < 0.5 && up > -0.03) {
            float bands = fbm(vec3(d.x * 3.0 + T * 0.01, up * 28.0, d.z * 3.0));
            col += warm * smoothstep(0.55, 0.8, bands) * smoothstep(0.45, 0.05, up) * smoothstep(-0.02, 0.06, up) * 0.35;
        }
        col += mix(warm, vec3(1.0, 0.9, 0.72), 0.5) * pow(sunDot, 5.0) * 0.45;
    } else if (SkyMode > 4.5) {
        // аврора: глубокий индиго в зените, розово-фиолетовое зарево у горизонта, светящиеся туманности.
        // Днём — светлее, но в тех же тонах (не голубое небо)
        vec3 a = AuroraC2, b = AuroraC1;
        vec3 zen = vec3(0.030, 0.016, 0.075) + a * 0.05;
        vec3 hor = mix(a, b, 0.55) * 0.45 + vec3(0.05, 0.0, 0.07);
        vec3 nightCol = mix(zen, hor, pow(hz, 2.3));
        vec3 dayZen = a * 0.55 + vec3(0.05, 0.04, 0.16);
        vec3 dayHor = mix(a, b, 0.5) * 0.85 + vec3(0.16, 0.10, 0.20);
        vec3 dayCol = mix(dayZen, dayHor, pow(hz, 2.0));
        col = mix(nightCol, dayCol, day * 0.75);
        if (up > -0.05) {
            float neb = fbm(sd * 2.2 + vec3(0.0, T * 0.004, 0.0));
            if (neb > 0.48) {
                float neb2 = fbm(sd * 5.0 + vec3(3.0, 1.0, T * 0.006));
                col += mix(a, b, neb2) * smoothstep(0.48, 0.85, neb) * (0.22 - 0.12 * day) * smoothstep(-0.05, 0.25, up);
            }
        }
        col += mix(b, vec3(1.0, 0.86, 0.95), 0.45) * pow(sunDot, 8.0) * 0.35 * day;
        // зарево у горизонта
        col += b * exp(-max(up, 0.0) * 9.0) * 0.18;
    } else {
        // космос: млечный путь через всё небо и тёмные пылевые полосы (медленно плывёт вместе с дальними звёздами)
        vec3 sg = LiveStars > 0.5 ? rotAxis(sd, GALAXY_POLE, Time * 0.004 * 0.8) : sd;
        float g = 1.0 - abs(dot(sg, GALAXY_POLE));
        float band = pow(g, 7.0);
        vec3 galaxy = vec3(0.0);
        if (band > 0.0005) { // вдали от полосы галактики шум не считаем (там её всё равно не видно)
            float dust = fbm(sg * 6.0 + 2.0);
            galaxy = mix(c1, c2, dust) * band * (0.5 + 0.7 * dust);
            galaxy += vec3(1.0, 0.95, 0.9) * pow(g, 26.0) * 0.35;
            if (band > 0.02) galaxy *= 1.0 - 0.75 * smoothstep(0.52, 0.72, fbm(sg * 13.0 + 7.0)) * band;
        }
        vec3 space = vec3(0.006, 0.008, 0.022) + galaxy;
        col = mix(space, base * 0.92 + galaxy * 0.12, day * 0.88);
    }
    // дождь — серее и темнее (ванильный цвет неба уже учитывает дождь)
    if (SkyMode > 0.5) col = mix(col, vec3(luma(col)) * 0.75, Rain * 0.7);

    // свой туман: небо целиком в его цвете — у горизонта как туман, к зениту глубже и темнее
    if (FogFill > 0.5) {
        vec3 zenith = SkyFog * 0.38 + col * 0.25;
        vec3 fill = mix(zenith, SkyFog, pow(hz, 1.7));
        col = mix(col, fill, 0.9);
    }
    // слой 2: сияние (в дождь почти не видно)
    col += aurora(d, night) * (1.0 - Rain * 0.85);
    return col;
}

// ---------------------------------------------------------------- слой 3: звёзды, метеоры, кометы
vec3 skyStars(vec3 d, vec3 sun, float night, float pixel) {
    float up = d.y;
    vec3 add = vec3(0.0);
    if (up < -0.03) return add;
    bool space = SkyMode > 3.5 && SkyMode < 4.5 && Overlay < 0.5;
    if (StarMode > 0.5 && StarMode < 3.5) {
        float vis = StarBrightness * (StarMode < 1.5 ? 1.6 : 1.3);
        if (SkyMode > 3.5 && Overlay < 0.5) vis = max(vis, night * 0.9); // в "космосе" звёзды есть всегда, кроме дня
        if (vis > 0.002) {
            vec3 st = starfield(d, sun, pixel) * vis;
            if (StarMode > 2.5) st += shootingStars(d, 1.0) * StarBrightness * 1.4;
            add += st;
        }
    }
    if (space && Comets > 0.5) {
        float cv = max(StarBrightness, night * 0.9) * (1.0 - Rain);
        if (cv > 0.01) {
            add += comets(d) * cv;
            if (StarMode < 2.5 || StarMode > 3.5) add += shootingStars(d, 1.7) * cv * 1.2; // редкие метеоры
        }
    }
    return add * smoothstep(-0.02, 0.12, up);
}

void main() {
    vec3 d = normalize(RayDir);
    vec3 sun = normalize(SunDir);
    float up = d.y;
    float day = EndSky > 0.5 ? 0.0 : clamp(sun.y * 2.4 + 0.45, 0.0, 1.0);
    float night = 1.0 - day;
    float sunDot = EndSky > 0.5 ? 0.0 : max(dot(d, sun), 0.0);
    float hz = 1.0 - clamp(up, 0.0, 1.0); // 1 — у горизонта
    float pixel = max(length(fwidth(d)), 1e-5);
    // у горизонта и ниже — в цвет тумана, чтобы небо сходилось с землёй без шва
    // (для ванильного неба — шире, как у купола игры)
    float fogBand = (SkyMode < 0.5 ? smoothstep(0.42, -0.03, up) : smoothstep(0.16, -0.03, up)) * 0.92;

    if (Overlay > 0.5) {
        // поверх ванильного неба: только добавка (смешивание ONE, ONE)
        vec3 add = aurora(d, night) * (1.0 - Rain * 0.85) + skyStars(d, sun, night, pixel);
        add *= 1.0 - smoothstep(0.2, -0.03, up) * 0.9;
        fragColor = vec4(max(add, 0.0), 1.0);
        return;
    }

    if (Pass > 1.5) {
        // склейка: плавное небо из уменьшенной текстуры + чёткие звёзды поверх (туман у горизонта гасит и их)
        vec3 col = texture(Sampler0, gl_FragCoord.xy / ScreenSize).rgb;
        col += skyStars(d, sun, night, pixel) * (1.0 - fogBand);
        // лёгкий дизеринг: растянутая 8-битная текстура не даёт "ступенек" в тёмном градиенте
        col += (fract(52.9829189 * fract(dot(gl_FragCoord.xy, vec2(0.06711056, 0.00583715)))) - 0.5) / 255.0;
        fragColor = vec4(max(col, 0.0), 1.0);
        return;
    }

    vec3 col = skyBase(d, sun, day, night, sunDot, hz);
    col = mix(col, SkyFog, fogBand);
    if (Pass < 0.5) col += skyStars(d, sun, night, pixel) * (1.0 - fogBand);
    fragColor = vec4(max(col, 0.0), 1.0);
}
