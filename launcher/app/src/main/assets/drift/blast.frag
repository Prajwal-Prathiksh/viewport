#version 300 es
precision highp float;
uniform sampler2D cloud;
uniform float age;
in vec2 p;
out vec4 color;
void main() {
    vec2 q = p * vec2(1.77778, 1.) + vec2(0., .414);
    float t = age;
    float radius = .09 + .91 * (1. - exp(-3.7 * t));
    vec2 uv = q / radius;
    vec3 m = texture(cloud, uv * .31 + vec2(.25, .65 + t * .034)).rgb;
    vec3 n = texture(cloud, uv * .48 + m.rg * .085 - t * .057).rgb;
    float d = length(uv) + .48 * (m.g - .5) + .27 * (n.b - .5);
    float f = 1. - smoothstep(.52, 1.04, d);
    float heat = max(0., 1.46 - .87 * t - .77 * d + .92 * (n.g - .5) + .59 * (m.b - .5));
    vec3 fire = vec3(1.8 * heat, 1.12 * pow(heat, 2.4), .65 * pow(heat, 4.));
    float r = length(q);
    float shock = exp(-abs(r - 1.55 * (1. - exp(-3. * t))) * 75.) * exp(-3. * t);
    vec3 bloom = vec3(1., .45, .12) * (shock + .85 * exp(-r * 2.5 - t * 2.) + 2. * exp(-t * 10. - abs(q.y) * 23.));
    float opacity = f * (1. - smoothstep(1., 2.48, t));
    float fade = smoothstep(2.05, 2.64, t);
    color = vec4((bloom + opacity * (fire + vec3(.07, .058, .055) * m.r)) * (1. - fade), mix(opacity, 1., fade));
}
