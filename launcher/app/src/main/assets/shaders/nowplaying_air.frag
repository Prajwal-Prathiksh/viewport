#version 300 es
// Low resolution pools of reflected light behind the sleeve and the filaments.
precision highp float;
in vec2 vP;
uniform vec3 a, b;
uniform float t, energy, mode, lit;
out vec4 o;
float pool(vec2 p) {
    return exp(-dot(p, p));
}
void main() {
    vec2 p = (vP - vec2(960., 540.)) / 540.;
    vec2 center = mix(vec2(0., -.22), vec2(-.94, -.03), mode);
    vec2 d = p - center;
    float w = .12 * sin(t * .31 + p.x * 1.6);
    vec3 c = vec3(.012, .016, .032);
    c += a * .27 * pool((d + vec2(.64, .53 + w)) * vec2(.82, 1.3));
    c += b * .31 * pool((d - vec2(.68, .17 + w)) * vec2(1., 1.28));
    c += mix(a, b, .36) * pool(d * 1.46) * (.35 + energy * .16);
    float lane = mix(-.14 - .19 * p.x, .29 + .1 * sin(3. * p.x + t * .63), mode);
    c += mix(a, b, smoothstep(-1., 1., p.x)) * (.16 + energy * .08) * pool(vec2(p.x * .55, (p.y - lane + w * .5) * 4.));
    c += b * .115 * pool((p - vec2(1.44, -.85)) * 1.1);
    c *= 1. - .4 * smoothstep(.68, 1.8, length(p * vec2(.73, 1.)));
    c *= 1. - .66 * smoothstep(.09, .78, p.y) * (1. - mode);
    o = vec4(c * lit, 1.);
}
