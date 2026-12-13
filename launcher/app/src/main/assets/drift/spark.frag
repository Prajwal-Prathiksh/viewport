#version 300 es
precision mediump float;
in vec2 uv;
in float heat;
out vec4 color;
void main() {
    color = vec4(vec3(1., .38 * heat, .07) * heat * 2. * max(0., 1. - dot(uv, uv)), 1.);
}
