#version 300 es
precision highp float;
layout(location = 0) in vec4 point;
uniform vec4 helm;
uniform float age;
out vec3 pos;
out vec3 local;
flat out float material;
mat2 spin(float a) {
    return mat2(cos(a), sin(a), -sin(a), cos(a));
}
void main() {
    vec3 v = point.xyz;
    local = v;
    gl_PointSize = 122. + helm.w * 80.;
    material = point.w;
    v.xy = spin(helm.x) * v.xy;
    v.xz = spin(helm.y) * v.xz;
    v.yz = spin(-.34 - helm.z) * v.yz;
    pos = v + vec3(-.52 * helm.y, -1.30 + helm.z * .65, 6.5 + helm.w * .83);
    if (age >= 0.) {
        float id = float(gl_VertexID / 3);
        vec3 rnd = fract(sin(vec3(id + 1., id + 45., id + 77.)) * 4137.1) - .5;
        pos += rnd * vec3(12., 9., 8.) * (1. - exp(-age * 1.8));
        pos.y -= age * age * .46;
        if (age > 1.35 + rnd.z)
            pos.z = -2.;
    }
    gl_Position = vec4(pos.xy / vec2(.91, .512), pos.z * .998 - .15, pos.z);
}
