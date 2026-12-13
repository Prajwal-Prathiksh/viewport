#version 300 es
precision highp float;
uniform float age;
out vec2 uv;
out float heat;
void main() {
    int j = gl_VertexID % 6;
    float id = float(gl_VertexID / 6 + 1);
    vec3 g = fract(sin(vec3(id, id + 73., id + 7.)) * 4313.17);
    vec2 v = vec2(cos(6.283 * g.x), sin(6.283 * g.x));
    uv = vec2(j == 0 || j == 3 || j == 5 ? -1. : 1., j == 0 || j == 1 || j == 3 ? -1. : 1.);
    float s = age * (1.1 + g.z * 2.6);
    float r = (.26 + g.y * 2.3) * (1. - exp(-s));
    vec2 p = v * (r + uv.x * (.004 + .095 * exp(-s))) + vec2(v.y, -v.x) * uv.y * .005;
    p.y -= age * age * .17;
    heat = max(0., 1. - age / (.45 + g.z * 1.85));
    gl_Position = vec4(p.x / 1.77778, p.y - .414, 0., 1.);
}
