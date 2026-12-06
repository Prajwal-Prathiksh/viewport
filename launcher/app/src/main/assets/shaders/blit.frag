#version 300 es
// Copies the baked backdrop; the FBO's rows run bottom-up, hence the flip.
precision mediump float;
in vec2 vP; out vec4 o; uniform sampler2D uTex;
void main(){ o = texture(uTex, vec2(vP.x/1920., 1.-vP.y/1080.)); }
