#version 300 es
// The progress bar as liquid glass: a thin glass groove (the pills' recipe at a smaller scale) holding the played part
// in the album's colours, and the head as a glass bead that magnifies what is under it like a lens, with a lit upper
// edge, a specular spot and a soft shadow. The groove is drawn as a function, so the bead can look through it at any
// point; only the glass reads the backdrop, so strings beside the bar show through. Premultiplied.
precision highp float;
in vec2 vP; out vec4 o;
uniform sampler2D uBg; uniform vec4 uLine; uniform float uNow, uPause; uniform vec3 uC1, uC2, uC3;
#include "grade.glsl"
const float GH=7., BR=15., HR=BR+24.;
float sdR(vec2 p, vec2 b, float r){ vec2 q=abs(p)-b+r; return length(max(q,0.))+min(max(q.x,q.y),0.)-r; }
vec3 back(vec2 p){ vec2 uv=p/vec2(1920.,1080.); uv.y=1.-uv.y; return texture(uBg,uv).rgb; }
float lit(vec2 t, float bottom, float ends){
  float v = t.y<.38 ? mix(1.,0.,t.y/.38) : (t.y<.66 ? 0. : mix(0.,bottom,(t.y-.66)/.34));
  float h = t.x<.3 ? mix(ends,1.,t.x/.3) : (t.x>.7 ? mix(1.,ends,(t.x-.7)/.3) : 1.);
  return v*h; }
vec3 fillCol(float x){ float g=x/1920.; return g<.5 ? mix(uC2,uC1,g*2.) : mix(uC1,uC3,(g-.5)*2.); }
// The groove and its fill at p, premultiplied over nothing: shadow outside, glass inside.
vec4 groove(vec2 p){
  float L=uLine.x, Y=uLine.y, R=uLine.z, hx=uLine.w;
  vec2 gc=vec2((L+R)*.5,Y), gb=vec2((R-L)*.5+GH,GH);
  float sd=sdR(p-gc,gb,GH);
  float sl=sdR(p-gc-vec2(0.,1.5),gb,GH);
  float sh=max(.10*max(0.,1.-max(sl,0.)/6.), .16*clamp(1.-abs(sd-.5)/.8,0.,1.))*step(0.,sd);
  float cov=clamp(.5-sd,0.,1.);
  if (cov<=0.) return vec4(0.,0.,0.,sh);
  float d=-sd;
  vec2 t=clamp(vec2((p.x-L+GH)/(R-L+2.*GH),(p.y-Y+GH)/(2.*GH)),0.,1.);
  vec3 g=mix(back(p)*.8, vec3(1.), mix(.10,.04,t.y));
  float fsd=sdR(p-vec2((L+hx)*.5,Y), vec2(max((hx-L)*.5,0.)+4.,4.), 4.);
  g=mix(g, fillCol(p.x), clamp(.5-fsd,0.,1.)*.95);
  g=mix(g, vec3(1.), .22*max(0.,1.-d/4.)*lit(t,.5,.6));
  float e=clamp(1.-abs(d-.8)/.9,0.,1.);
  g=mix(g, vec3(1.), e*(.08+.8*lit(t,.4,.5)));
  return vec4(g*cov,cov)+vec4(0.,0.,0.,sh)*(1.-cov);
}
void main(){
  vec2 hc=vec2(uLine.w,uLine.y), v=vP-hc; float dist=length(v);
  // Most of the strip is empty: away from the groove's band and the bead, stop before any glass maths.
  if (abs(v.y)>GH+9. && dist>HR) { o=vec4(0.); return; }
  vec4 col=groove(vP);
  // Under the bead's edge: its soft shadow, a faint halo in the album's colour, and a dark hairline.
  if (dist>BR) {
    float sb=length(v-vec2(0.,3.))-BR;
    float a=.3*clamp(1.-max(sb,0.)/9.,0.,1.) + .18*clamp(1.-abs(dist-BR-.5)/.8,0.,1.);
    col=vec4(0.,0.,0.,a)+col*(1.-a);
    // The halo reaches exactly zero at HR, inside the quad and the early-out, so neither leaves an edge.
    float halo=.22*exp(-(dist-BR)/7.)*smoothstep(HR,BR,dist)*(1.-.6*uPause);
    col+=vec4(uC1*halo,halo);
  }
  if (dist<BR+.5) {
    float cov=clamp(BR+.5-dist,0.,1.), rr=dist/BR;
    // The lens: the middle looks at a point 0.55x as far out (magnified), easing to 1x at the rim.
    vec2 q=hc+v*mix(.55,1.,rr*rr);
    vec4 s=groove(q);
    vec3 b=back(q)*(1.-s.a)+s.rgb;
    b=mix(b, vec3(1.), .12);
    vec2 tt=.5+v/(2.*BR); float d=BR-dist;
    b=mix(b, vec3(1.), .3*max(0.,1.-d/5.)*lit(tt,.5,.5));
    b=mix(b, vec3(1.), clamp(1.-abs(d-1.)/1.1,0.,1.)*(.1+.85*lit(tt,.45,.5)));
    vec2 w=v-vec2(-5.,-6.);
    b+=.45*exp(-dot(w,w)/9.)*(1.-uPause*(.3+.3*sin(uNow*2.6)));
    col=vec4(b*cov,cov)+col*(1.-cov);
  }
  o=vec4(grade(col.rgb),col.a);
}
