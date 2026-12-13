#version 300 es
// Upscales the cloud target to the screen; on clear and partly cloudy nights, the baked stars shimmer through it.
precision mediump float;
in highp vec2 uv;
uniform sampler2D field, base;
uniform bool stars;
uniform vec2 shimmer;
out vec4 color;
void main() {
    vec4 cloud = texture(field, vec2(uv.x, 1. - uv.y));
    if (stars) {
        vec3 sky = texture(base, uv).rgb;
        sky += max(0., sky.r - .30) * dot(shimmer, fract(uv * vec2(46., 31.)) - .5);
        cloud.rgb += sky * cloud.a;
    }
    color = vec4(cloud.rgb, 1.);
}
