#version 150

// Chams: модель игрока (формат ENTITY — как у ванили, так её пишет и Sodium).
// Свет и оверлей вершины нам не нужны — в них Chams кладёт начало координат сущности (относительно камеры,
// шаг 1/256 блока) и её "семя": так узор привязан к телу и не съезжает, когда игрок бежит.
in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;

out vec3 vLocal;
out vec3 vNormal;
out vec3 vView;
out float vSeed;

void main() {
    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
    vec3 origin = vec3(float(UV1.x), float(UV1.y), float(UV2.x)) / 256.0;
    vLocal = Position - origin;
    vSeed = float(UV2.y & 255) / 255.0;
    vView = (ModelViewMat * vec4(Position, 1.0)).xyz;
    vNormal = mat3(ModelViewMat) * Normal;
}
