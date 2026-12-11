#version 150

// Небо на весь экран: квадрат уже в координатах экрана (-1..1), а направление взгляда для
// каждого пикселя восстанавливаем обратной матрицей камеры.

in vec3 Position;

uniform mat4 InvViewProj;

out vec3 RayDir;

void main() {
    gl_Position = vec4(Position.xy, 0.0, 1.0);
    vec4 p = InvViewProj * vec4(Position.xy, 0.0, 1.0);
    RayDir = p.xyz / p.w;
}
