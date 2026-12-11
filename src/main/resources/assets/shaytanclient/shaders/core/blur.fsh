#version 150

#moj_import <shaytanclient:common.glsl>

// Размытая подложка: фон уже размыт многопроходным Dual Kawase (KawaseBlur.java),
// здесь только выбор силы (среднее/сильное) и скругление. Никакого шума и случайных выборок.

in vec2 FragCoord;
in vec2 TexCoord;
in vec4 FragColor;

uniform sampler2D Sampler0; // среднее размытие
uniform sampler2D Sampler1; // сильное размытие
uniform vec2 Size;
uniform vec4 Radius;
uniform float Smoothness;
uniform float BlurRadius;

out vec4 OutColor;

void main() {
    float k = smoothstep(4.0, 12.0, BlurRadius);
    vec3 col = mix(texture(Sampler0, TexCoord).rgb, texture(Sampler1, TexCoord).rgb, k);
    vec4 color = vec4(col, 1.0) * FragColor;
    color.a *= ralpha(Size, FragCoord, Radius, Smoothness);
    if (color.a < 0.001) discard;
    OutColor = color;
}
