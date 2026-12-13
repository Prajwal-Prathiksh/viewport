#version 300 es
// Orbit (variant 0) sweeps the spectrum around a tilted ring; Tide (variant 1) across a travelling sheet of silk.
// One instance per filament, a strip of 384 segments each; with dust 1 the same curves seed the drifting particles
// instead.
uniform float gain, t, amp[64], energy, lit;
uniform vec3 a, b;
uniform int variant, dust;
out vec3 col;
out float side;
float noise1(float x) {
    return fract(sin(x * 78.233) * 43758.5453);
}
float sampleBand(float u) {
    float f = clamp(u, 0., .999) * 60. + 1.;
    int k = int(f);
    float t0 = fract(f);
    float left = mix(amp[k - 1], amp[k], t0);
    float center = mix(amp[k], amp[k + 1], t0);
    float right = mix(amp[k + 1], amp[k + 2], t0);
    return mix(center, mix(left, right, t0), .5);
}
vec2 curve(float u, float z, float level) {
    if (variant == 0) {
        float angle = u * 6.2831853;
        float pitch = .26 * sin(t * .42 + angle * 3. + z * 2.) + .13 * cos(angle * 5. - t * .57 + z);
        float radius = 590. + z * 241. + pitch * 103. + level * (38. + z * 58.);
        float x = radius * cos(angle);
        float y = (.25 + .062 * sin(t * .2)) * radius * sin(angle) - x * .205;
        y += sin(angle * 3. + t * .76 + z * 3.) * (24. + level * 61.) + z * 46.;
        vec2 orbit = vec2(x, y);
        float idleX = (635. + z * 86.) * cos(angle);
        vec2 idle = vec2(idleX, 148. * sin(angle) - idleX * .205 + z * 12.);
        return vec2(960., 412.) + mix(idle, orbit, min(1.12, gain));
    }
    float x = 360. + u * 1610.;
    float ph = u * 9.2 - t * .94 + z * 3.8;
    float y = 642. + (z - .5) * 137. + sin(ph) * (74. + energy * 37.) + sin(u * 16. + t * .57 - z * 2.) * 28.;
    y += (level - .26) * (105. + 85. * sin(u * 6. + z * 2.)) * cos(ph * .6 + z);
    float idle = 642. + (z - .5) * 51. + 21. * sin(ph + t * .33);
    return vec2(x, mix(idle, y, min(1.14, gain)));
}
void main() {
    int id = gl_VertexID;
    float seed = float(id);
    float z = float(gl_InstanceID) / 35.;
    float u = float(id / 2) / 384.;
    side = float(id % 2) * 2. - 1.;
    if (dust == 1) {
        u = fract(noise1(seed + 4.) + t * (.007 + .011 * noise1(seed + 8.)));
        z = noise1(seed + 32.);
    }
    float level = sampleBand(variant == 0 ? .5 - .5 * cos(12.566 * u) : abs(u * 2. - 1.));
    vec2 p = curve(u, z, level);
    float shine = pow(.5 + .5 * cos(u * 18.85 - t * 1.2 + z * 1.7), 8.);
    float power = .10 + .21 * shine + .09 * level;
    if (dust == 1) {
        float scatter = noise1(seed + 12.);
        p.y += (noise1(seed + 15.) - .5) * scatter * scatter * 480.;
        p.x += (noise1(seed + 17.) - .5) * scatter * 170.;
        gl_PointSize = 1.7 + pow(noise1(seed + 23.), 6.) * 5.5 + level * 1.8;
        power = (.19 + .75 * shine + .36 * level) * (.45 + .55 * noise1(seed + 21.));
    } else {
        vec2 dir = normalize(curve(u + .001, z, level) - p);
        p += vec2(-dir.y, dir.x) * side * (gl_InstanceID % 9 == 0 ? 2.2 : 1.33);
        if (gl_InstanceID % 9 == 0)
            power *= 2.2;
    }
    vec3 tint = mix(a, b, .5 + .5 * sin(u * 6.283 + z * 2. - t * .33));
    float safe = variant == 0 ? 1. - smoothstep(642., 740., p.y)
                              : smoothstep(383., 477., p.y) * (1. - smoothstep(810., 895., p.y));
    float strength = mix(dust == 1 ? .018 : .138, 1., min(1., gain));
    col = safe * strength * mix(tint, vec3(1.), .095 + .29 * shine + .09 * level) * power * lit;
    gl_Position = vec4(p.x / 960. - 1., 1. - p.y / 540., 0., 1.);
}
