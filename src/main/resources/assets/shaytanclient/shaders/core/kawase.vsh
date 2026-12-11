#version 150

// Полноэкранный проход: квадрат уже в координатах экрана (-1..1).
in vec3 Position;

out vec2 TexCoord;

void main() {
    gl_Position = vec4(Position.xy, 0.0, 1.0);
    TexCoord = Position.xy * 0.5 + 0.5;
}
