#version 300 es
// Ten rounded bars filling left to right with the level; unlit bars stay as faint glass. Premultiplied.
precision mediump float;
in vec2 vP; out vec4 o; uniform float uLevel; uniform vec3 uC1, uC2; uniform highp vec4 uBox;
#include "grade.glsl"
void main(){
  vec2 q = vP-uBox.xy; float slot = uBox.z/10.; float i = floor(q.x/slot); float fx = q.x - i*slot;
  float bar = clamp(min(fx, slot-3.-fx)+.5,0.,1.);
  float h = 6. + 14.*(i/9.);
  float inY = clamp(min(q.y-(uBox.w-h), uBox.w-q.y)+.5,0.,1.);
  float lit = clamp(uLevel*10.-i,0.,1.);
  vec3 c = mix(uC2, uC1, i/9.);
  float a = bar*inY*mix(.2,1.,lit);
  o = vec4(grade(mix(vec3(1.),c,.12*lit))*a, a);
}
