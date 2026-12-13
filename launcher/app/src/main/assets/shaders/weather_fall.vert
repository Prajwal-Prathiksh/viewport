#version 300 es
// One instance per drop or flake: its seed gives depth, phase and drift, so positions never leave the GPU.
layout(location = 0) in vec4 seed;
uniform float time;
uniform int kind;
out mediump vec2 local;
out mediump vec2 optics;
void main() {
    vec2 q = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2. - 1.;
    float z = seed.z * seed.z;
    float phase = seed.w * 6.283185;
    float speed, wind;
    vec2 offset;
    if (kind == 3) {
        speed = 38. + z * 129. + seed.w * 22.;
        wind = 19. + z * 39.;
        float flutter = sin(time * (.57 + seed.w * .64) + phase);
        offset = q * (1.6 + z * z * 8.) + vec2(flutter * (12. + z * 26.), sin(time + phase) * 5.);
        optics = vec2(.44 + seed.w * .43, z);
    } else {
        float scale = kind == 1 ? .44 : 1.;
        speed = scale * (560. + z * 915. + seed.w * 190.);
        wind = -speed * .185;
        float dy = q.y * (6. + z * 25.) * scale;
        offset = vec2(q.x * (.65 + z * .84) - .185 * dy, dy);
        optics = vec2((.14 + z * .34) * (.65 + seed.w * .35) * (kind == 1 ? .73 : 1.), -1.);
    }
    vec2 pos = fract(seed.xy + vec2(wind, speed) * time / vec2(2048., 1180.)) * vec2(2048., 1180.) - vec2(64., 50.);
    gl_Position = vec4((pos + offset) / vec2(960., -540.) + vec2(-1., 1.), 0., 1.);
    local = q;
}
