#version 300 es
precision highp float;
uniform vec4 rect;
uniform vec4 pose;
out vec2 uv;
void main() {
    int i = gl_VertexID;
    uv = vec2(i == 1 || i == 3 ? 1. : 0., i >= 2 ? 1. : 0.);
    vec2 xy = (uv - .5) * rect.zw;
    float z = xy.x * sin(pose.x);
    xy.x *= cos(pose.x);
    xy = mat2(cos(pose.y), sin(pose.y), -sin(pose.y), cos(pose.y)) * xy;
    float w = 1. + z / 1850.;
    vec2 screen = ((rect.xy - vec2(960, 540)) * w + xy) / vec2(960, -540);
    gl_Position = vec4(screen, 0, w);
}
