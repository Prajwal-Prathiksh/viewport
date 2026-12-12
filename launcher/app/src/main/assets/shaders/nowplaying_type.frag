#version 300 es
// Dissolve lettering through a brief vertical shift, using premultiplied glyphs.
precision highp float;
in vec2 vP;
uniform sampler2D oldArt,newArt;
uniform vec4 uRect;
uniform float fade,mode,lit;
out vec4 o;
void main(){
    vec2 uv=(vP-uRect.xy)/uRect.zw;
    vec2 st=vec2(uv.x,(uv.y+mode)*.5);
    vec4 c=texture(oldArt,st+vec2(0.,.065*fade))*(1.-smoothstep(.0,.52,fade))
          +texture(newArt,st-vec2(0.,.065*(1.-fade)))*smoothstep(.48,1.,fade);
    o=c*lit*smoothstep(0.,.07,min(uv.y,1.-uv.y));
}
