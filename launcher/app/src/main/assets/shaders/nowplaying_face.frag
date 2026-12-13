#version 300 es
// The rounded sleeve: a bevel lit in the cover's colours, a soft contact shadow, and a glint that sweeps across it on a
// track change. box: centre x, y, half size, opacity; corner: the radius, which flies from the Home card's.
precision highp float;
uniform sampler2D oldArt, newArt;
uniform float fade, lit, flip, t, corner;
uniform vec4 box;
uniform vec3 a, b;
in vec2 vP;
out vec4 o;
void main() {
    vec2 d = vP - box.xy;
    float r = box.z;
    vec2 q = d;
    q.x += d.y * (.008 * sin(t * .29) + .042 * flip);
    q.y *= 1. + q.x / r * (.009 * sin(t * .3) + .068 * flip);
    vec2 e = abs(q) - r + corner;
    float sd = length(max(e, 0.)) + min(max(e.x, e.y), 0.) - corner;
    float shadow = .63 * exp(-max(sd - 8., 0.) * .04) * smoothstep(-r, r, d.y);
    vec2 uv = q / (2. * r) + .5;
    vec3 pic = mix(texture(oldArt, (uv - .5) * (1. - .11 * fade) + .5).rgb,
                   texture(newArt, (uv - .5) * (.89 + .11 * fade) + .5).rgb, fade);
    float line = uv.x + .34 * uv.y;
    float sweep = (line - 1.67 * fade + .16) * 6.;
    pic += vec3(.20 * flip * exp(-sweep * sweep) + .065 * pow(max(1. - line, 0.), 3.));
    float rim = smoothstep(-2.7, -.7, sd);
    vec3 edge = mix(a, b, uv.x) * .5 + vec3(.55 - .36 * uv.y + .16 * sin(line * 13. + t * .4));
    pic = mix(pic, edge, rim * .84);
    float cover = 1. - smoothstep(-.9, .9, sd);
    o = vec4(pic * lit * cover, mix(shadow, 1., cover) * box.w);
}
