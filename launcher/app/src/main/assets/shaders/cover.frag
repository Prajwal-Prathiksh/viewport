#version 300 es
// The cover in a rounded box, from its signed distance: soft shadow, picture, diagonal sheen, change sweep, rim.
precision highp float;
in vec2 vP; out vec4 o;
uniform sampler2D uTex, uBackTex; uniform vec3 uBox;
uniform float uAlpha, uSweep, uHas, uAngle, uRad, uShadow;
#include "grade.glsl"
float sdBox(vec2 p, float b, float r){ vec2 q=abs(p)-b+r; return length(max(q,0.))+min(max(q.x,q.y),0.)-r; }
void main(){
  float h=uBox.z, s=2.*h, rad=uRad;
  vec2 p=vP-uBox.xy;
  // The turn, undone per pixel: the point on the cover's plane that projects to this pixel, for a turn about
  // the vertical axis seen from D away. depth > 1 is further away, and the edges are widened by it so the
  // anti-aliasing stays one screen pixel wide.
  float ca=cos(uAngle), sa=sin(uAngle), D=4.*s;
  float den=D*ca-p.x*sa;
  if (abs(den)<1e-3) { o=vec4(0.); return; }
  float lx=p.x*D/den, depth=(D+lx*sa)/D;
  if (depth<=0.) { o=vec4(0.); return; }
  p=vec2(lx, p.y*depth);
  float aa=max(1., depth/max(abs(ca),.08));
  vec2 q=p+h;
  float sd=sdBox(p,h,rad);
  float sh=.45*(1.-smoothstep(-20.,30.,sdBox(p-vec2(6.,24.),h,rad)))*uAlpha*uShadow*ca*ca;
  vec4 col=vec4(0.,0.,0.,sh);
  float inside=clamp(.5-sd/aa,0.,1.)*uAlpha;
  // The back face: the cover's own colours, blurred and mirrored, under a little glass light.
  if (ca<0.) {
    vec3 c=grade(texture(uBackTex,clamp(vec2(1.-q.x/s,q.y/s),0.,1.)).rgb)*.8+.06;
    c*=.6+.4*abs(ca);
    col=col*(1.-inside)+vec4(c,1.)*inside;
    float rb=clamp(1.75-abs(sd)/aa,0.,1.)*.35*uAlpha;
    o=col*(1.-rb)+vec4(rb); return;
  }
  if (inside>0.) {
    vec3 c = grade(uHas>.5 ? texture(uTex,clamp(q/s,0.,1.)).rgb : vec3(.13));
    // Turning, it catches the light: a gloss that peaks edge-on.
    c = mix(c, vec3(1.), .3*smoothstep(.35,1.,abs(sa))*(1.-q.x/s));
    c *= .7+.3*abs(ca);
    float g=(q.x+q.y)/(1.4*s);
    c = mix(c, vec3(1.), g<.45 ? mix(.19,.04,g/.45) : mix(.04,0.,clamp((g-.45)/.55,0.,1.)));
    if (uSweep>=0.) { float gs=(q.x-(-s+uSweep*3.*s)+q.y)/s;
      if (gs>0. && gs<1.) c = mix(c, vec3(1.), (1.-abs(gs-.5)*2.)*.33*(1.-uSweep)); }
    col = col*(1.-inside) + vec4(c,1.)*inside;
  }
  float gr=(q.x+q.y)/(2.*s);
  float rim=clamp(1.75-abs(sd)/aa,0.,1.)*(gr<.5 ? mix(.7,.1,gr*2.) : mix(.1,.3,(gr-.5)*2.))*uAlpha;
  o = col*(1.-rim) + vec4(rim);
}
