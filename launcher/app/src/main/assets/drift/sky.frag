#version 300 es
precision highp float;
in vec2 p;
uniform samplerCube sky;
uniform sampler2D cloud;
uniform vec4 state;
uniform float year;
uniform mat3 camera;
uniform vec3 center;
uniform vec4 moons[6];
out vec4 color;
const vec3 axis = vec3(-.246, .948, .202);
// Worley distances to the two nearest cells form fractures and impact basins.
vec2 cells(vec2 p) {
    vec2 id = floor(p), f = fract(p);
    vec2 best = vec2(5.);
    for (int y = -1; y <= 1; y++)
        for (int x = -1; x <= 1; x++) {
            vec2 o = vec2(x, y);
            vec2 q = o + .18 + .64 * fract(sin(mat2(17.3, 93.2, 61.3, 41.1) * (id + o)) * 4831.) - f;
            float r = dot(q, q);
            best = r < best.x ? vec2(r, best.x) : vec2(best.x, min(best.y, r));
        }
    return sqrt(best);
}
vec3 mineral(int kind, vec3 n, vec2 st, vec3 m, vec3 f, float sun, float rim, float t) {
    vec2 p = st * vec2(2., 1.);
    vec2 cell = cells(p * 9. + .46 * m.gb);
    float fault = cell.y - cell.x;
    float day = .105 + 1.09 * smoothstep(-.23, .9, sun);
    if (kind == 1) {
        // Hot basalt plates with molten seams and incandescent pools.
        float heat = exp(-fault * 26.) + .9 * smoothstep(.56, .84, m.r + .18 * f.g);
        heat *= .81 + .19 * sin(2. * t + 13. * f.r);
        return vec3(.16, .095, .09) * day * (.25 + f.g) + vec3(1.5, .22, .018) * heat +
               vec3(.45, .64, .09) * pow(heat, 3.) + vec3(1., .145, .01) * (.37 * rim + .18 * exp(-fault * 6.));
    }
    if (kind == 2) {
        float r = cell.x;
        float lip = exp(-abs(r - .293) * 43.);
        float pits = 1. - smoothstep(.21, .29, r);
        float relief = .26 + .72 * f.b + .42 * lip - .34 * pits;
        float scar = abs(n.y + .31 * n.x - .13 + .09 * m.g);
        return mix(vec3(.13, .088, .19), vec3(.55, .41, .62), m.g) * relief * day +
               vec3(.51, .055, .99) * (exp(-scar * 172.) + .22 * exp(-scar * 32.) + .28 * rim);
    }
    if (kind == 3) {
        float crack = exp(-fault * 19.);
        vec3 ice = mix(vec3(.038, .25, .49), vec3(.92, 1., 1.), smoothstep(.12, .87, m.r + .31 * f.b));
        float glint = pow(max(0., dot(n, normalize(vec3(-.52, .52, -.69)))), 44.);
        return ice * day * (1. - .91 * crack) + vec3(.06, .67, 1.) * (.34 * crack + .52 * rim) + glint;
    }
    if (kind == 4) {
        float vent = exp(-35. * abs(sin(32. * n.x + 4. * m.g))) * smoothstep(.5, .96, abs(n.y));
        return mix(vec3(.036, .27, .25), vec3(1., .98, .81), smoothstep(.19, .85, m.g + .26 * f.r)) * day +
               vec3(.1, 1., .77) * (vent + .49 * rim + .13 * m.r);
    }
    // Districts connected by luminous transit lines. Night lighting remains emissive.
    vec2 grid = fract(p * vec2(180., 140.)) - .5;
    float roads = exp(-fault * 56.) + .46 * exp(-abs(cell.x - .21) * 60.);
    float windows = step(.57, f.b + .28 * m.r) * step(.22, min(abs(grid.x), abs(grid.y)));
    float hub = exp(-cell.x * 20.);
    float density = smoothstep(.23, .61, m.g + .12 * f.r);
    vec3 steel = vec3(.12, .165, .255) * (.28 + f.g + .32 * step(.44, abs(grid.x)));
    return steel * day + vec3(1., .52, .15) * (windows * .86 + hub * 3.) * density +
           vec3(.085, .77, 1.) * (roads * (.3 + density) + rim * .6) + vec3(1., .085, .55) * exp(-abs(n.y) * 136.);
}
void main() {
    float t = state.x;
    vec2 uv = p * vec2(.91, .512);
    vec3 d = camera * normalize(vec3(uv, 1));
    vec3 light = normalize(vec3(-.86, .55, -.19));
    light.xz = mat2(cos(year), sin(year), -sin(year), cos(year)) * light.xz;
    vec3 a = texture(sky, d).rgb;
    float r = 1.;
    float b = dot(center, d);
    vec3 off = d * b - center;
    float h = length(off) / r;
    float hit = 1e6;
    float glow = max(0., dot(off / max(length(off), .00001), light));
    if (b > 0. && h < 1.) {
        hit = b - r * sqrt(1. - h * h);
        vec3 n = (d * hit - center) / r;
        float lat = dot(n, axis);
        vec2 st = vec2(atan(n.x, -n.z) * .159 + t / 38520., lat * .67);
        vec3 turb = textureLod(cloud, st, 0.).rgb;
        st.y += .041 * (turb.g - .5) + .009 * turb.b;
        vec3 m = textureLod(cloud, st * vec2(1., 7.), 0.).rgb;
        float bands = .49 + .22 * sin(st.y * 64.) + .09 * sin(st.y * 173.) + .48 * (m.g - .5) + .28 * (m.b - .5);
        vec3 gas = mix(vec3(.22, .065, .055), vec3(1., .55, .27), smoothstep(.1, .65, bands));
        gas = mix(gas, vec3(1., .91, .71), smoothstep(.57, .88, bands));
        float lit = dot(n, light);
        float limb = pow(1. - max(0., dot(n, -d)), 3.);
        a = vec3(.026, .023, .056) + gas * (.045 + 1.13 * smoothstep(-.16, .64, lit)) +
            vec3(1., .38, .14) * exp(-abs(lit) * 12.) * .20 + limb * vec3(1., .74, .5) * (.15 + glow);
    } else if (b > 0.)
        a += vec3(1., .45, .16) * (.08 + glow) * (.58 * exp(-44. * (h - 1.)) + .17 * exp(-6. * (h - 1.)));
    // Reject distant fragments before sampling the detailed materials.
    for (int i = 0; i < 6; i++) {
        vec3 moon = moons[i].xyz;
        float radius = moons[i].w;
        float along = dot(d, moon);
        vec3 e = (d * along - moon) / radius;
        float l2 = dot(e, e);
        if (along <= 0. || along - radius > hit || l2 > 4.)
            continue;
        float l = sqrt(l2);
        float depth = sqrt(max(0., 1. - l2));
        if (along - radius * depth >= hit)
            continue;
        if (l < 1.) {
            hit = along - radius * depth;
            vec3 n = e - d * depth;
            vec2 st = vec2(atan(n.x, -n.z) * .15915494 + t / 1375200., asin(clamp(n.y, -1., 1.)) * .31831);
            vec3 land = textureLod(cloud, st * vec2(2., 1.3), 0.).rgb;
            vec3 clouds = textureLod(cloud, st * vec2(6., 3.) + vec2(t * .000003, 0.), 0.).rgb;
            if (i != 0)
                a = mineral(i, n, st, land, clouds, dot(n, light), pow(l, 7.), t);
            else {
                float coast = land.r + .27 * (land.b - .5);
                vec3 sea = mix(vec3(.008, .075, .43), vec3(.015, .52, .67), smoothstep(.24, .53, coast));
                vec3 island = mix(vec3(.015, .26, .17), vec3(.36, .52, .27), land.g);
                vec3 surface = mix(sea, island, smoothstep(.52, .555, coast));
                surface = mix(surface, vec3(.92, .97, 1.), smoothstep(.52, .84, clouds.g + .19 * (clouds.b - .5)));
                float lit = dot(n, light);
                float rim = pow(l, 6.);
                a = surface * (.10 + 1.13 * smoothstep(-.33, .73, lit)) + vec3(.005, .014, .04) +
                    vec3(.14, .48, .86) * rim * (.38 + .6 * max(lit, 0.));
            }
        } else {
            vec3 halo = i == 1   ? vec3(1., .22, .01)
                        : i == 2 ? vec3(.51, .09, 1.)
                        : i == 4 ? vec3(.24, 1., .78)
                                 : vec3(.08, .52, 1.);
            a += halo * (.5 * exp(-35. * (l - 1.)) + .12 * exp(-7. * (l - 1.)));
            if (i == 4) {
                // Several expanding, drifting jets erupt above the polar vents.
                float h = abs(e.y) - .94;
                if (h > 0.) {
                    float vapor = textureLod(cloud, vec2(e.x * 1.8, h * .78 - t * .19), 0.).g;
                    float jets = 0.;
                    for (int j = -2; j <= 2; j++) {
                        float offset = e.x - float(j) * (.108 + h * .24) - .05 * h * sin(3. * h + t + float(j));
                        jets += exp(-abs(offset) / (.018 + h * .093));
                    }
                    a += vec3(.57, 1., .92) * jets * (.42 + vapor) * exp(-h * 2.85) * (1. - smoothstep(.69, .91, h));
                }
            }
        }
        if (i == 5) {
            vec3 axis2 = normalize(vec3(.38, .83, -.39));
            float plane = dot(moon, axis2) / dot(d, axis2);
            vec3 point = (d * plane - moon) / radius;
            float belt = length(point);
            if (plane > 0. && plane < hit && abs(belt - 1.23) < .045) {
                float strip = fract(atan(point.x, point.z) * 15.);
                a = mix(vec3(.02, .04, .085), vec3(1., .33, .65), step(.73, strip)) +
                    vec3(.18, .77, 1.) * exp(-abs(belt - 1.23) * 105.);
                hit = plane;
            }
        }
    }
    float k = dot(center, axis) / dot(d, axis);
    vec3 q = k * d - center;
    float dist = length(q) / r;
    if (k > 0. && k < hit && dist > 1.11 && dist < 2.27) {
        vec3 m = textureLod(cloud, vec2(.25, dist * .86), 0.).rgb;
        float f = smoothstep(1.11, 1.56, dist) * (1. - smoothstep(2.13, 2.27, dist));
        f *= 1. - .94 * smoothstep(.009, .019, .03 - abs(dist - 1.92));
        float shadow = smoothstep(.93, 1.04, length(q - light * min(0., dot(q, light))) / r);
        a = mix(a, vec3(.065, .05, .075) + shadow * vec3(1., .78, .54) * (.35 + .83 * m.r + .13 * sin(480. * dist)),
                f * (.47 + .5 * m.b));
    }
    float s = length(d - light);
    a += vec3(1., .69, .36) * (.021 / (s + .006) + .39 * exp(-10. * s) + 2. * exp(-1900. * s * s));
    a += vec3(.32, .51, .78) * exp(-150. * abs(d.y - light.y)) * exp(-4. * s);
    color = vec4(mix(a, vec3(dot(a, vec3(.2126, .7152, .0722))), .14) * (1. - .21 * dot(uv, uv)), 1);
}
