#version 300 es
// Filaments and particulate highlights accumulate in the same colour space.
precision mediump float;
in vec3 col;
in float side;
uniform highp int dust;
out vec4 o;
void main() {
    float d = dust == 1 ? length(gl_PointCoord * 2. - 1.) : abs(side);
    o = vec4(col * (1. - smoothstep(.08, 1., d)), 1.);
}
