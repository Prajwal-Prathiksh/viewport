#version 300 es
// The weather level's sky at cloud resolution: the baked day or night sky, three drifting samples of the cloud
// volume and the storm's discharge, written to a small target that weather_present.frag upscales.
precision mediump float;
in highp vec2 uv;
uniform sampler2D base, clouds, bolt;
uniform highp vec3 drift;
uniform vec2 tile;
uniform vec3 zenith, horizon;
uniform vec4 flash;
uniform float contrast;
uniform int code;
uniform bool night;
out vec4 outColor;
// Coverage and scattered sunlight come from a periodic volume integrated offline.
vec3 cloudLight(vec3 layer, float solar) {
    float light = layer.g;
    float rim = (1. - layer.r) * solar;
    if (night)
        return vec3(.095, .125, .21) + vec3(.24, .265, .32) * light + rim * .12;
    return vec3(.48, .56, .67) + vec3(.63, .55, .46) * light + rim * .44 + solar * .08;
}
void main() {
    highp vec2 p = uv;
    if (code == 45)
        p.x *= .31;
    vec3 farBank = texture(clouds, vec2(p.x * 1.42 - drift.x + .38, p.y * .88 + .10)).rgb;
    vec3 middle = texture(clouds, vec2(p.x - drift.y + .11, p.y * .87 + .115)).rgb;
    vec3 nearBank = texture(clouds, vec2(.735 - p.x * .67 + drift.z, .205 + p.y * .62)).rgb;
    float side = smoothstep(.0, .37, uv.x);
    vec2 d = (vec2(uv) - vec2(.418, .205)) * vec2(1.78, 1.);
    float radiance = max(0., 1. - dot(d, d) * 2.6);
    float solar = radiance * radiance;
    float a = middle.r, b = nearBank.r;
    vec3 sky;
    float transmission = 0.;
    if (code == 0 || code == 2 || (night && code == 3)) {
        sky = night ? vec3(0.) : texture(base, uv).rgb;
        float cover =
            code == 3 ? .92 : (code == 2 ? (night ? .56 : .87) : (night ? 0. : .48 * smoothstep(.39, .9, uv.y)));
        float opening = code == 2 ? 1. - .5 * solar : 1.;
        sky = mix(sky, cloudLight(farBank, solar), farBank.r * cover * .45 * opening);
        sky = mix(sky, cloudLight(middle, solar), a * cover * opening);
        sky = mix(sky, cloudLight(nearBank, solar), b * cover * .9 * opening);
        if (night)
            transmission =
                (1. - farBank.r * cover * .45 * opening) * (1. - a * cover * opening) * (1. - b * cover * .9 * opening);
        if (!night)
            sky *= .83 + .17 * side;
    } else {
        sky = mix(zenith, horizon, smoothstep(-.17, 1., uv.y));
        if (code == 45) {
            float bands = smoothstep(.0, .28, uv.y) * (1. - smoothstep(.67, .96, uv.y));
            sky += contrast * (.45 - .61 * middle.b - .75 * nearBank.b) * bands + .08 * radiance;
        } else {
            float light = code == 3 ? .26 : (night ? .045 : .115);
            float deck = .32 * farBank.b + .39 * middle.b + .34 * nearBank.b;
            float shadows = mix(.33, farBank.g, farBank.r);
            shadows = mix(shadows, middle.g, a * .83);
            shadows = mix(shadows, nearBank.g, b * .88);
            sky += light * solar * (1. - .55 * b) + contrast * (.14 - deck * .68 + shadows - .38);
        }
        sky = max(sky, zenith * .65);
        if (flash.x > .001) {
            vec2 q = (vec2(uv) - vec2(flash.y, .16)) * vec2(1.78, 1.);
            float glow = 1. / (1. + dot(q, q) * 11.);
            float inside = glow * (.48 + .78 * a) * (1. - .68 * b);
            sky += vec3(.63, .71, 1.) * flash.x * (inside + .085);
            if (flash.z > 0.) {
                highp vec2 pos = vec2((uv.x - flash.y) * flash.w + .5, (uv.y - .06) * 1.46);
                float channel = texture(bolt, (tile + clamp(pos, .002, .998)) * .5).r;
                sky += vec3(.78, .86, 1.) * channel * flash.z * (1.8 - .68 * b);
            }
        }
        sky *= .74 + .26 * side;
    }
    // Keep white type legible as bright cloud edges cross the left column.
    if (!night && (code == 2 || code == 73 || code == 45 || code == 3)) {
        float shade = (1. - smoothstep(.19, .42, uv.x)) * (1. - smoothstep(.52, .83, uv.y));
        sky = mix(sky, vec3(.065, .15, .255), shade * (code == 2 ? .36 : .23));
    }
    outColor = vec4(sky, transmission);
}
