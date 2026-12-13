#version 300 es
// A pin of light follows the interpolated media clock along a graduated hairline.
precision highp float;
in vec2 vP;
uniform vec4 uRect;
uniform float amount, lit;
uniform vec3 a, b;
out vec4 o;
void main() {
    vec2 p = vP - uRect.xy - vec2(26., 28.);
    float span = uRect.z - 52.;
    vec2 h = p - vec2(span * amount, 0.);
    float u = clamp(p.x / span, 0., 1.);
    float range = step(0., p.x) * step(p.x, span);
    float line = 1. - smoothstep(1., 2.1, abs(p.y));
    float tick =
        (1. - smoothstep(.25, 1.6, abs(fract(u * 40. + .5) - .5) * span / 40.)) * (1. - smoothstep(3., 5., abs(p.y)));
    vec3 color = mix(a, b, u);
    vec3 c = range * (line * mix(.55 * color + .44, vec3(.19), step(0., h.x)) + .14 * tick);
    c += color * .6 * exp(-dot(h, h) / 170.) + vec3(1. - smoothstep(4., 5.5, length(h)));
    o = vec4(c * lit, 1.);
}
