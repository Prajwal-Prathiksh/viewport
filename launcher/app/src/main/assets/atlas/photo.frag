#version 300 es
precision highp float;
in vec2 uv;
uniform sampler2D photo;
uniform vec4 rect, pose;
uniform vec4 crop;
uniform vec2 glassTime;
out vec4 color;
void main() {
    vec2 edge = min(uv, 1. - uv) * rect.zw;
    float d = min(edge.x, edge.y);
    vec2 coord = (uv - .5) * crop.xy + .5 + crop.zw;
    vec3 c = texture(photo, coord).rgb;
    float alpha = pose.z * smoothstep(0., 1., d);
    if (glassTime.x == 1.) {
        vec2 q = vec2(26.) - edge;
        float sdf = length(max(q, 0.)) + min(max(q.x, q.y), 0.) - 26.;
        alpha *= 1. - smoothstep(-1., 1., sdf);
        if (pose.w < 0.) {
            if (uv.y > .34)
                discard;
            c = texture(photo, vec2(coord.x, 1. - coord.y)).rgb * vec3(.44, .69, .84);
            alpha *= .46 * pow(1. - uv.y / .34, 2.);
        } else {
            float sweep = abs(uv.x + .23 * uv.y - .62 - .86 * sin(glassTime.y * .45));
            float shine = exp(-sweep * 9.);
            c += vec3(.10, .16, .19) * shine * .48;
            c += vec3(.43, .97, .98) * (.38 + shine) * exp(-abs(sdf) * .41);
        }
    } else {
        if (pose.w > 0.)
            c = mix(vec3(.89, .865, .79), c, smoothstep(pose.w - 1., pose.w, d));
        if (pose.w < 0.)
            c *= 1. - .76 * smoothstep(.55, 1., uv.y);
    }
    color = vec4(c, alpha);
}
