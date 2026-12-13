#version 300 es
// Prism: two ranks of glass fins recede on either side of the sleeve. Each fin and its reflection share a footprint.
layout(location = 0) in vec2 aQ;
uniform float amp[64], gain, t, lit;
uniform vec3 a, b;
out vec2 uv;
out vec3 hue;
out float strength, depth;
void main() {
    int i = gl_InstanceID / 2;
    float side = gl_InstanceID % 2 == 0 ? -1. : 1.;
    float f = float(i) / 55.;
    float z = (exp(1.48 * f) - 1.) / .779;
    float x = 157. + 201. * z;
    float bottom = 528. + 44. * z;
    float phase = 7. * f - t * .86;
    int bin = clamp(int((1. - f) * 48.) + (side > 0. ? 6 : 0), 0, 61);
    float sound = amp[bin] * .5 + amp[bin + 1] * .33 + amp[bin + 2] * .17;
    float roll = .5 + .5 * cos(phase + side * .64);
    float elevation = 38. + 18. * sin(f * 6. + t * .4) + min(gain, 1.1) * (52. + 125. * roll) + sound * 206.;
    float h = elevation * (.53 + .23 * z);
    float width = (3.6 + z * 2.9);
    uv = vec2(aQ.x, 1. - aQ.y * 2.);
    float px = 960. + side * (x + width * (aQ.x - .5));
    float py = bottom - h * uv.y + side * uv.x * width * .21;
    gl_Position = vec4(px / 960. - 1., 1. - py / 540., 0., 1.);
    depth = f;
    strength = lit * (.38 + .48 * sound + .32 * roll) * (.39 + .61 * f);
    hue = mix(a, b, .5 + .46 * sin(f * 4. + side * 1.27 + t * .22));
}
