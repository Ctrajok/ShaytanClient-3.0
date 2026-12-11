#version 150

// Chams — три стиля:
//  0 "Шёлк"       — тягучие складки цветного шёлка/дыма, медленно текут вверх по телу, с бликами на гребнях;
//  1 "Плазма"     — тёмная энергия с яркими бегущими прожилками;
//  2 "Голограмма" — строки развёртки, бегущая полоса и лёгкое мерцание.
// Поверх — френелевский ободок по силуэту (Rim). Hidden = 1 — проход "сквозь стены": площе и тусклее.
in vec3 vLocal;
in vec3 vNormal;
in vec3 vView;
in float vSeed;

uniform float Time;
uniform vec3 Color1;
uniform vec3 Color2;
uniform float Alpha;
uniform float Style;
uniform float Rim;
uniform float Hidden;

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

float fbm(vec3 p) {
    float s = 0.0, a = 0.5;
    for (int i = 0; i < 4; i++) {
        s += a * noise(p);
        p = p * 2.02 + vec3(1.7, 9.2, 4.3);
        a *= 0.5;
    }
    return s;
}

void main() {
    vec3 N = normalize(vNormal);
    vec3 V = normalize(-vView);
    float fres = pow(1.0 - clamp(abs(dot(N, V)), 0.0, 1.0), 2.0);
    float t = Time;
    vec3 p = vLocal * 2.4 + vec3(vSeed * 17.0, vSeed * 5.0, vSeed * 11.0);

    vec3 col;
    float a;
    if (Style < 0.5) {
        vec3 flow = vec3(0.0, -t * 0.55, 0.0);
        vec3 q = vec3(fbm(p + flow), fbm(p + vec3(5.2, 1.3, 2.8) + flow * 1.3), 0.0);
        float n = fbm(p * 1.3 + vec3(q.x, q.y, q.x) * 2.4 + vec3(0.0, -t * 0.8, 0.0));
        float folds = 0.5 + 0.5 * sin(n * 11.0 + q.y * 4.0 - t * 1.6);
        float sheen = folds * folds * folds;
        vec3 base = mix(Color1, Color2, smoothstep(0.3, 0.7, q.x + 0.2 * sin(t * 0.7 + vSeed * 6.0)));
        col = mix(base * 0.5, base, smoothstep(0.3, 0.75, n)) + sheen * 0.4 * mix(Color2, vec3(1.0), 0.45);
        a = Alpha * (0.42 + 0.5 * smoothstep(0.25, 0.8, n) + 0.3 * sheen);
    } else if (Style < 1.5) {
        float n = fbm(p * 1.1 + vec3(0.0, -t * 0.9, t * 0.3));
        float n2 = fbm(p * 2.3 - vec3(t * 0.4, 0.0, 0.0));
        float veins = pow(1.0 - abs(sin((n * 6.0 + n2 * 2.0) * 3.14159 - t * 2.0)), 10.0);
        col = mix(Color1, Color2, n2) * (0.3 + 0.45 * n) + veins * mix(Color2, vec3(1.0), 0.5) * 1.3;
        a = Alpha * (0.3 + 0.45 * n + 0.9 * veins);
    } else {
        float scan = 0.5 + 0.5 * sin(vLocal.y * 90.0 - t * 6.0);
        float band = smoothstep(0.9, 1.0, 0.5 + 0.5 * sin(vLocal.y * 3.0 - t * 2.2));
        float flick = 0.92 + 0.08 * sin(t * 37.0 + vSeed * 50.0);
        col = mix(Color1, Color2, clamp(vLocal.y * 0.55, 0.0, 1.0)) * (0.55 + 0.45 * scan) + band * 0.6;
        a = Alpha * (0.35 + 0.3 * scan + 0.6 * band) * flick;
    }

    col += mix(Color2, vec3(1.0), 0.3) * fres * Rim * 0.9;
    a += fres * Rim * 0.55;
    if (Hidden > 0.5) {
        col = mix(col, Color1, 0.3);
        a *= 0.55;
    }
    fragColor = vec4(col, clamp(a, 0.0, 1.0));
}
