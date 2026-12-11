#version 150

// Размытие маски силуэта (ItemGlow, HandAura), один проход по оси (сначала X, потом Y).
// Размываются r (силуэт) и g (данные эффекта: у пара — высота струи, умноженная на силуэт).
// Смесь двух гауссиан: узкая даёт плотное свечение у края, широкая — длинный мягкий хвост "неона".
in vec2 TexCoord;

uniform sampler2D Sampler0;
uniform vec2 Step;     // шаг в UV на один тексель результата вдоль оси размытия
uniform float Radius;  // радиус свечения в текселях результата

out vec4 OutColor;

void main() {
    float r = max(Radius, 1.0);
    float s1 = r * 0.38;
    float s2 = r * 0.9;
    float spacing = r / 8.0;
    vec2 sum = vec2(0.0);
    float wsum = 0.0;
    for (int i = -10; i <= 10; i++) {
        float x = float(i) * spacing;
        float w = exp(-0.5 * x * x / (s1 * s1)) + 0.45 * exp(-0.5 * x * x / (s2 * s2));
        sum += texture(Sampler0, TexCoord + Step * x).rg * w;
        wsum += w;
    }
    vec2 v = sum / wsum;
    OutColor = vec4(v, 0.0, 1.0);
}
