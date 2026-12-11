#version 150

in vec2 TexCoord;
in vec4 FragColor;

uniform sampler2D Sampler0;
uniform float Strength;
uniform float Exposure;
uniform float Contrast;
uniform float Saturation;
uniform float Gamma;
uniform vec3 Tint;

out vec4 OutColor;

vec3 saturate(vec3 x) {
    return clamp(x, 0.0, 1.0);
}

void main() {
    vec4 src = texture(Sampler0, TexCoord);
    vec3 col = src.rgb;

    vec3 adj = col;
    adj *= exp2(Exposure);
    adj = (adj - 0.5) * Contrast + 0.5;

    float l = dot(adj, vec3(0.2126, 0.7152, 0.0722));
    adj = mix(vec3(l), adj, Saturation);

    float g = max(0.001, Gamma);
    adj = pow(saturate(adj), vec3(1.0 / g));
    adj *= Tint;

    float s = clamp(Strength, 0.0, 1.0);
    vec3 outRgb = mix(col, adj, s);

    OutColor = vec4(outRgb, 1.0) * vec4(1.0, 1.0, 1.0, FragColor.a);
}
