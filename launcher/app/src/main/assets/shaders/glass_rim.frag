#version 300 es
// The edge of the glass the scene grows in: a thin lip lit from above (brightest along the top and its corners, dim
// down the sides) over a faint inner bevel, tinted a little by the album's colour. Premultiplied.
precision highp float;
in vec2 vP; out vec4 o;
uniform vec4 uBox; uniform float uRad, uA; uniform vec3 uTint;
float sd(vec2 p){ vec2 h=uBox.zw*.5; vec2 q=abs(p-uBox.xy-h)-h+uRad; return length(max(q,0.))+min(max(q.x,q.y),0.)-uRad; }
void main(){
  float d = sd(vP);
  float inside = clamp(.5-d, 0., 1.);
  float lip = clamp(1.-abs(d+1.)/1.3, 0., 1.);
  float bevel = (1.-smoothstep(0., 22., -d))*inside;
  vec2 q = (vP-uBox.xy-uBox.zw*.5)/(uBox.zw*.5);
  float lit = .22+.78*pow(clamp(-q.y, 0., 1.), 1.6);
  float a = (lip*.8 + bevel*.12)*lit*uA;
  o = vec4(mix(vec3(1.), uTint, .3)*a, a);
}
