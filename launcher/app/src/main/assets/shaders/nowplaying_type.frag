#version 300 es
// Lettering: dissolves through a brief vertical shift on a track change, using premultiplied glyphs. A line that
// overflows its box slides left by its own offset and fades at whichever box edge still hides text.
precision highp float;
in vec2 vP;
uniform sampler2D oldArt, newArt;
uniform vec4 uRect;
out vec4 o;
uniform float fade, mode, lit;
uniform vec2 uBox;            // the box's left and right edge, in sheet px
uniform vec4 uOver;           // overflow: new title, new artist, old title, old artist
uniform vec4 uTitle, uArtist; // the new track's lines: offset A, alpha A, offset B, alpha B
const float SHEET = 2048., FADE_L = 32., FADE_R = 64.;

vec4 line(sampler2D t, float px, float y, float off, float over) {
    vec4 c = texture(t, vec2((px + off) / SHEET, y));
    if (over <= 0.)
        return c;
    float m = step(uBox.x, px) * step(px, uBox.y);
    float l = FADE_L * clamp(off / FADE_L, 0., 1.), r = FADE_R * clamp((over - off) / FADE_R, 0., 1.);
    if (l > 0.)
        m *= clamp((px - uBox.x) / l, 0., 1.);
    if (r > 0.)
        m *= clamp((uBox.y - px) / r, 0., 1.);
    return c * m;
}

void main() {
    vec2 uv = (vP - uRect.xy) / uRect.zw;
    float px = uv.x * 1280., y = (uv.y + mode) * .5;
    bool title = uv.y * 200. < 124.;
    float oldY = y + .065 * fade, newY = y - .065 * (1. - fade);
    vec4 was = line(oldArt, px, oldY, 0., title ? uOver.z : uOver.w);
    vec4 l = title ? uTitle : uArtist;
    float over = title ? uOver.x : uOver.y;
    vec4 now = line(newArt, px, newY, l.x, over) * l.y;
    if (l.w > 0.)
        now += line(newArt, px, newY, l.z, over) * l.w;
    vec4 c = was * (1. - smoothstep(.0, .52, fade)) + now * smoothstep(.48, 1., fade);
    o = c * lit * smoothstep(0., .07, min(uv.y, 1. - uv.y));
}
