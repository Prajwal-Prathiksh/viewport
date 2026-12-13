#version 300 es
// One oversized triangle covering the screen; uv runs 0..1 top to bottom.
out highp vec2 uv;
void main() {
    vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
    uv = vec2(p.x, 1. - p.y);
    gl_Position = vec4(p * 2. - 1., 0., 1.);
}
