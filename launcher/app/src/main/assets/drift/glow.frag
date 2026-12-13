#version 300 es
precision highp float;
uniform vec4 helm;
out vec4 color;
void main() {
    vec2 v = gl_PointCoord * 2. - 1.;
    float q = dot(v, v);
    float beam = exp(-abs(v.x) * 16. - abs(v.y) * 2.) * smoothstep(0., .14, v.y);
    float a = exp(-q * 6.) * .62 + exp(-abs(v.y) * 52. - abs(v.x) * 3.) + .95 * beam;
    // The exhaust follows thrust alone; the hull's trim carries the music.
    color = vec4(vec3(.11, .57, 1.) * a * (1. + helm.w), 1);
}
