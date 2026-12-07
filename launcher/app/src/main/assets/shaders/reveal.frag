#version 300 es
// The scene's opening from the Home card: everything drawn so far is kept inside a rounded rect (uBox, uRad, design
// pixels) and scaled by uA, and cleared outside it. Drawn with glBlendFunc(ZERO, SRC_ALPHA) over the whole screen.
precision highp float;
in vec2 vP; out vec4 o;
uniform vec4 uBox; uniform float uRad, uA;
float sd(vec2 p){ vec2 h=uBox.zw*.5; vec2 q=abs(p-uBox.xy-h)-h+uRad; return length(max(q,0.))+min(max(q.x,q.y),0.)-uRad; }
void main(){ o = vec4(0., 0., 0., clamp(.5-sd(vP), 0., 1.)*uA); }
