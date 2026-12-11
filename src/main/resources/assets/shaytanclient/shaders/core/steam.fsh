#version 150

// HandAura «Пар»: силуэт (руки с предметом или игрок) окутан молочным туманом, по краю — светлый контур
// с мягким свечением наружу, сверху поднимается пар.
// Sampler1 — чёткая маска (полное разрешение), Sampler0 — она же размытая, Sampler2 — пар (steam_vapor).
in vec2 TexCoord;

uniform sampler2D Sampler0;
uniform sampler2D Sampler1;
uniform sampler2D Sampler2;
uniform vec3 MistColor;  // туман и пар (не FogColor: это имя игра сама заполняет цветом тумана, vec4)
uniform vec3 EdgeColor;  // контур и свечение
uniform float Time;
uniform float Fill;      // плотность тумана внутри силуэта
uniform float Glow;      // свечение снаружи
uniform float Outline;   // толщина контура в пикселях (0 — нет)
uniform float Vapor;     // плотность пара сверху
uniform vec2 Px;         // размер пикселя маски в UV
uniform float Aspect;

out vec4 OutColor;

float hash(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash(i), b = hash(i + vec2(1.0, 0.0)), c = hash(i + vec2(0.0, 1.0)), d = hash(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 3; i++) {
        s += a * noise(p);
        p = p * 2.03 + vec2(1.7, 9.2);
        a *= 0.5;
    }
    return s / 0.875;
}

void main() {
    vec2 uv = TexCoord;
    float m = texture(Sampler1, uv).r;
    float b = texture(Sampler0, uv).r;
    float vap = texture(Sampler2, uv).r * Vapor;
    // почти весь экран — пусто: ничего не считаем
    if (m < 0.004 && b < 0.003 && vap < 0.003) discard;
    float outside = 1.0 - m;

    // чёткий контур: маска, расширенная на Outline пикселей, минус сама маска
    float line = 0.0;
    if (Outline > 0.01 && b > 0.003) {
        vec2 o = Px * Outline;
        float d = texture(Sampler1, uv + vec2(o.x, 0.0)).r;
        d = max(d, texture(Sampler1, uv - vec2(o.x, 0.0)).r);
        d = max(d, texture(Sampler1, uv + vec2(0.0, o.y)).r);
        d = max(d, texture(Sampler1, uv - vec2(0.0, o.y)).r);
        vec2 q = o * 0.7071;
        d = max(d, texture(Sampler1, uv + q).r);
        d = max(d, texture(Sampler1, uv - q).r);
        d = max(d, texture(Sampler1, uv + vec2(q.x, -q.y)).r);
        d = max(d, texture(Sampler1, uv + vec2(-q.x, q.y)).r);
        line = d * outside;
    }

    // молочный туман внутри: медленно клубится, у края гуще (как пар, облепивший тело)
    float fill = 0.0;
    if (m > 0.004) {
        vec2 q = vec2(uv.x * Aspect, uv.y);
        float swirl = fbm(q * 7.0 + vec2(Time * 0.06, -Time * 0.28));
        float edge = clamp((1.0 - b) * 1.7, 0.0, 1.0);
        fill = m * Fill * clamp(0.5 + 0.5 * swirl + 0.35 * edge, 0.0, 1.0);
    }

    // мягкое свечение снаружи
    float glow = (1.0 - exp(-b * Glow * 2.2)) * outside;

    vec3 hot = mix(EdgeColor, vec3(1.0), 0.55);
    float aV = clamp(vap, 0.0, 1.0) * 0.6 * (1.0 - 0.6 * m);
    float aG = glow * 0.5;
    float aL = clamp(line, 0.0, 1.0) * 0.95;

    // слои снизу вверх, предумноженная альфа: туман, пар, свечение (светит — цвет ярче альфы), контур
    vec4 acc = vec4(MistColor * fill, fill);
    acc = vec4(MistColor * aV, aV) + acc * (1.0 - aV);
    acc = vec4(EdgeColor * glow * 0.85, aG) + acc * (1.0 - aG);
    acc = vec4(hot * aL, aL) + acc * (1.0 - aL);
    OutColor = acc;
}
