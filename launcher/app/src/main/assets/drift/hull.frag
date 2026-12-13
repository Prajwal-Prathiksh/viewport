#version 300 es
precision highp float;
in vec3 pos;
in vec3 local;
uniform mat3 camera;
flat in float material;
out vec4 color;
uniform vec4 music;
uniform vec3 lamps[3];
vec3 neon(float h) {
    return mix(lamps[0], lamps[1], .5 - .5 * cos(6.28318 * h));
}
void main() {
    vec3 n = normalize(cross(dFdx(pos), dFdy(pos)));
    vec3 eye = -normalize(pos);
    if (dot(n, eye) < 0.)
        n = -n;
    vec3 r = reflect(-eye, n);
    vec3 key = transpose(camera) * normalize(vec3(-.86, .55, -.19));
    float f = pow(1. - max(dot(n, eye), 0.), 3.);
    vec3 c = material < .5    ? vec3(.076, .103, .15)
             : material < 1.5 ? vec3(.78, .85, .93)
             : material < 2.5 ? vec3(1., .37, .045)
                              : vec3(.021, .125, .20);
    c *= vec3(.23, .29, .39) + max(n.y, 0.) * .17 + vec3(1., .78, .5) * max(dot(n, key), 0.);
    c += vec3(1., .76, .46) * pow(max(dot(key, r), 0.), 24.) + vec3(.12, .28, .42) * f;
    c += vec3(.2, .43, .75) * pow(max(r.y, 0.), 8.) * (material == 3. ? 1.4 : .27);
    if (material == 1.) {
        c *= .68;
        float panel = abs(fract((abs(local.x) * 1.7 + local.z * .37) * 3.) - .5);
        c *= .96 + .04 * sin(32. * local.z) - .22 * (1. - smoothstep(.008, .041, panel));
    }
    if (material > 3.5)
        c = material > 4.5 ? vec3(.89, 1., 1.) : vec3(.02, .79, 1.);
    if (music.x + music.y + music.z > 0.) {
        vec3 interior = neon(music.w + .19 * local.z);
        vec3 accent = neon(music.w + .38);
        float rows = smoothstep(.15, .25, abs(sin(local.z * 34.)));
        if (material == 3.)
            c += interior * (music.x * 1.16 + music.y * .55 * rows) + lamps[2] * music.z * .24;
        if (material == 2.)
            c = mix(c, accent * (.48 + music.y * .85), min(1., music.y * 2. + music.x));
        if (material == 4.)
            c = mix(c, interior * 1.8, min(1., music.x * 1.5 + music.z));
        float line = abs(local.z + .79 * abs(local.x) - .57);
        if (material == 1.)
            c += accent * (music.z + .43 * music.y) * 1.6 * exp(-line * 43.);
        c += interior * music.x * .53 * exp(-length(local.xy - vec2(0., .18)) * 3.);
    }
    color = vec4(c, 1);
}
