#version 300 es
precision highp float;
uniform sampler2D daymap, nightmap, sky, marks;
uniform mat3 basis;
uniform float fade;
uniform float t;
uniform vec3 target;
in vec2 uv;
out vec4 color;
void main() {
    vec2 px = uv * vec2(1920., 1080.);

    float radius = 404.;
    vec2 center = vec2(474., 541.);
    vec2 p = (px - center) * vec2(1., -1.) / radius;
    float r = length(p);
    vec3 c = vec3(.008, .017, .047) + texture(sky, uv * .72).rgb * vec3(.23, .32, .47);
    if (r < 1.) {
        float z = sqrt(1. - r * r);
        vec3 n = vec3(p, z);
        float scale = radius;
        vec3 w = basis * n;
        vec2 st = vec2(.5 + atan(w.x, w.z) * .15915494, .5 - asin(clamp(w.y, -1., 1.)) * .31830989);
        vec3 land = textureLod(daymap, st, 0.).rgb;
        vec3 city = textureLod(nightmap, st, 0.).rgb;
        vec2 ink = textureLod(marks, st, 0.).rg;
        float dry = 1. - smoothstep(.028, .116, land.b - land.r);
        float halo = pow(1. - z, 2.3);
        c = vec3(.009, .041, .09) + city * vec3(.93, .89, .86) +
            vec3(.06, .14, .25) * dry * dot(land, vec3(.31, .58, .11));
        c += vec3(.035, .31, .73) * halo;
        c += vec3(1., .37, .06) * ink.r * (.60);
        c = mix(c, vec3(1., .76, .31), smoothstep(.16, .79, ink.g));
        float d = length(w - target) * scale;
        float ring = 15. + 2.2 * sin(t * 2.);
        c = mix(c, vec3(.02, .045, .07), 1. - smoothstep(7., 9., d));
        c = mix(c, vec3(1., .8, .39), max(1. - smoothstep(3., 5., d), 1. - smoothstep(.9, 2.8, abs(d - ring))));
    } else
        c += vec3(.16, .51, 1.) * (.12 * exp(-8. * (r - 1.)) + .47 * exp(-108. * (r - 1.)));
    {
        // A moving curtain of light skims the northern limb.
        float u = uv.x;
        float wave =
            .195 + .13 * sin(u * 5.4 + t * .08) + .037 * sin(u * 17. - t * .19) + .012 * sin(38. * u + t * .36);
        float v = uv.y - wave;
        float rays = texture(sky, vec2(1.7 * u + .028 * sin(4. * uv.y + .24 * t), .43 + uv.y * .08)).b;
        float band = exp(-abs(v) * mix(8., 49., smoothstep(-.07, .0, v)));
        vec3 aurora = mix(vec3(.06, .94, .71), vec3(.51, .18, .93), .5 + .5 * sin(10. * u + .28 * t));
        c += aurora * (.20 + 1.8 * rays) * band * smoothstep(.98, 1.03, r);
        c += vec3(.018, .23, .18) * exp(-abs(r - 1.) * 23.);
        c += vec3(.086, .035, .16) * smoothstep(.52, 1., uv.y);
        c *= 1. - .4 * smoothstep(.4, .8, uv.x);
    }
    color = vec4(mix(c, vec3(.027, .035, .045), fade), 1.);
}
