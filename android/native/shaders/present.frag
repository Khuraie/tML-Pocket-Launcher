#version 450

layout(set = 2, binding = 0) uniform sampler2D backbuffer;
layout(location = 0) in vec3 uvLod;
layout(location = 0) out vec4 color;

void main() {
    color = textureLod(backbuffer, uvLod.xy, uvLod.z);
}
