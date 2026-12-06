#version 300 es
// The cover's halo: its blurred colours, solid in the middle and gone at the edge. Premultiplied.
precision mediump float;
in vec2 vP; out vec4 o;
uniform sampler2D uA, uB; uniform float uGMix, uGlowA; uniform highp vec3 uGlow;
#include "grade.glsl"
void main(){
  vec2 r = (vP-uGlow.xy)/uGlow.z; float gd = length(r);
  float m = gd<.45 ? mix(1.,.6,gd/.45) : mix(.6,0.,clamp((gd-.45)/.55,0.,1.));
  vec2 uv = r*.5+.5;
  float a = uGlowA*m;
  o = vec4(grade(mix(texture(uA,uv).rgb, texture(uB,uv).rgb, uGMix))*a, a);
}
