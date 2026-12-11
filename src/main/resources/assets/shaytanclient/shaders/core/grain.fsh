#version 150

#moj_import <shaytanclient:common.glsl>

in vec2 FragCoord;
in vec4 FragColor;

uniform vec2 Size;
uniform vec4 Radius;
uniform float Smoothness;
uniform float Time;
uniform float Strength;

out vec4 OutColor;

float rand(vec2 co) {
    return fract(sin(dot(co, vec2(12.9898, 78.233))) * 43758.5453);
}

void main() {
    float alpha = ralpha(Size, FragCoord, Radius, Smoothness) * FragColor.a;
    if (alpha < 0.001) discard;

    vec2 p = FragCoord * Size;
    float n = rand(p + vec2(Time * 12.0, Time * 7.0));
    float g = (n - 0.5) * Strength;

    vec3 rgb = vec3(0.5 + g);
    OutColor = vec4(rgb, alpha);
}
