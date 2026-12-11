#version 150

#moj_import <shaytanclient:common.glsl>

in vec2 FragCoord;
in vec4 FragColor;

uniform vec2 Size;
uniform vec4 Radius;
uniform float Smoothness;
uniform float Strength;
uniform float Softness;

out vec4 OutColor;

void main() {
    float mask = ralpha(Size, FragCoord, Radius, Smoothness);
    if (mask < 0.001) discard;

    vec2 p = FragCoord * 2.0 - 1.0;
    float d = length(p);
    float v = smoothstep(Softness, 1.0, d);

    float a = clamp(v * Strength, 0.0, 1.0) * FragColor.a * mask;
    if (a < 0.001) discard;

    OutColor = vec4(0.0, 0.0, 0.0, a);
}
