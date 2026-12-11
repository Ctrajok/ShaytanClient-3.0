#version 150

// HandAura: пар над силуэтом, считается в уменьшенном разрешении (он мягкий, полное не нужно).
// Sampler0 — размытая маска: r — силуэт, g — силуэт * высота струи этого силуэта (доля высоты экрана).
// Точка парит, если ПОД ней есть силуэт: собираем его вниз по экрану, чем дальше — тем слабее (своя высота
// у каждого источника: дальний игрок мал на экране — и пар над ним ниже). Сверху — шум, ползущий вверх:
// он даёт плотные струйки внутри мягкого столба дымки.
in vec2 TexCoord;

uniform sampler2D Sampler0;
uniform float Time;
uniform float Range;   // наибольшая высота пара в кадре (доля высоты экрана)
uniform float Aspect;  // ширина / высота экрана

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
    for (int i = 0; i < 4; i++) {
        s += a * noise(p);
        p = p * 2.02 + vec2(1.7, 9.2);
        a *= 0.5;
    }
    return s;
}

void main() {
    vec2 uv = TexCoord;
    const int N = 14;
    float sum = 0.0;
    for (int k = 1; k <= N; k++) {
        float t = float(k) / float(N);
        float dy = t * Range;
        // струя покачивается, и чем выше — тем сильнее её сносит
        float sway = (noise(vec2(uv.y * 6.0 - Time * 0.8, t * 2.5 + Time * 0.3)) - 0.5) * 0.07 * t;
        vec2 s = texture(Sampler0, uv - vec2(sway / Aspect, dy)).rg;
        if (s.r > 0.003) {
            float h = max(s.g / s.r, 0.02);
            float x = dy / h;
            sum += s.r * exp(-x * x * 2.4);
        }
    }
    float v = sum / (float(N) * 0.45);

    // рваные струйки, бегущие вверх
    vec2 q = vec2(uv.x * Aspect, uv.y);
    float warp = fbm(q * 3.5 + vec2(0.0, -Time * 0.35));
    float w = fbm(vec2(q.x * 8.0 + warp * 1.6, q.y * 3.0 - Time * 0.75));
    // мягкая дымка столбом + плотные струйки внутри неё
    v *= mix(0.38, 1.0, smoothstep(0.26, 0.74, w)) * 1.35;
    OutColor = vec4(clamp(v, 0.0, 1.0), 0.0, 0.0, 1.0);
}
