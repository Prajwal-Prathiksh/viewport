#version 300 es
precision highp float;
layout(location = 0) in vec3 v;
layout(location = 1) in vec3 norm;
layout(location = 2) in vec4 seed;
uniform vec4 state;
uniform mat3 camera;
uniform vec3 flight;
out vec3 shade;
void main() {
    float ang = state.x * (.13 + fract(seed.x) * .22) + seed.y;
    mat2 rot = mat2(cos(ang), sin(ang), -sin(ang), cos(ang));
    vec3 n = norm, u = v;
    n.xz = rot * n.xz;
    u.xz = rot * u.xz;
    vec3 delta = mod(seed.xyz - flight + 50., 100.) - 50.;
    float range = length(delta);
    vec3 pos = delta + u * seed.w * (1. - smoothstep(41., 50., range));
    pos = transpose(camera) * pos + vec3(0., -1.30, 6.5) * .00008;
    gl_Position = vec4(pos.xy / vec2(.91, .512), pos.z * .998 - .001, pos.z);
    float light = max(0., dot(n, normalize(vec3(-.86, .55, -.19))));
    shade = vec3(.045, .044, .075) + vec3(1.3, .87, .52) * light +
            vec3(.19, .25, .36) * max(0., dot(n, vec3(.84, .52, -.1)));
    shade *= .62 + .42 * fract(seed.y);
    if (seed.w < .085)
        shade = vec3(.9, .82, .66);
}
