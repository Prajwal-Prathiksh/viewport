#version 300 es
// Upscales the quarter-resolution atmosphere to the screen at brightness lit, premultiplied by alpha: the scene's own
// fade over Home, which reaches 1 once it is open. A fixed fine grain prevents banding in the long fades.
precision highp float;
in vec2 vP;
uniform sampler2D image;
uniform float lit, alpha;
out vec4 o;
void main() {
    float grain = fract(52.982 * fract(dot(gl_FragCoord.xy, vec2(.06711056, .00583715)))) - .5;
    o = vec4((texture(image, vec2(vP.x / 1920., 1. - vP.y / 1080.)).rgb + grain * .011) * lit * alpha, alpha);
}
