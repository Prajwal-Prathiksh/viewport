#version 300 es
// Refracted edge light and a narrow silver cap. Reflections lose contrast with distance.
precision highp float;
in vec2 uv;
in vec3 hue;
in float strength, depth;
out vec4 o;
void main() {
    float y = abs(uv.y);
    float edge = 1. - smoothstep(.0, .22, uv.x);
    float shine = 1. - smoothstep(.0, .13, abs(uv.x - .87));
    float cap = smoothstep(.976, .999, y);
    float level = (.12 + .41 * y * y + .27 * edge + .095 * shine + .1 * uv.x);
    vec3 body = hue * level + mix(hue, vec3(1.), .72) * (.19 * edge * y + .95 * cap);
    body += hue * .38 * exp(-y * 18.);
    if (uv.y < 0.)
        body *= .52 * exp(-y * 3.8);
    o = vec4(body * strength, 1.);
}
