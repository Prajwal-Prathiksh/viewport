#version 300 es
// A brief message in the safe top-right corner: the design's name after Left or Right, the sync delay after Up or Down.
precision highp float;
in vec2 vP;
uniform vec4 uRect;
uniform sampler2D image;
uniform float lit;
out vec4 o;
void main() {
    o = texture(image, (vP - uRect.xy) / uRect.zw) * lit;
}
