#version 300 es
// A drop's soft streak or a flake's round glow, faded by depth.
precision mediump float;
in vec2 local, optics;
out vec4 color;
void main() {
    if (optics.y >= 0.) {
        float a = 1. - smoothstep(.0, 1., dot(local, local));
        color = vec4(.96, .98, 1., optics.x * mix(a, a * a * a, optics.y));
    } else {
        float a = (1. - abs(local.x)) * (1. - abs(local.y)) * (1. + local.y * .66);
        color = vec4(.8, .9, 1., optics.x * a);
    }
}
