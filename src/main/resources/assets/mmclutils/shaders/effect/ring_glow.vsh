#version 330
#extension GL_ARB_separate_shader_objects : require

#include <mmclutils:ring_common.glsl>

const vec2 CORNERS[4] = vec2[](vec2(1.0, -1.0), vec2(-1.0, -1.0), vec2(-1.0, 1.0), vec2(1.0, 1.0));

void main() {
    int index = gl_VertexIndex / 4;
    vec4 motion = particle(index, 0);
    vec4 drift = particle(index, 1);
    vec4 spin = particle(index, 2);
    vec2 corner = CORNERS[gl_VertexIndex % 4];
    vec3 center = ringPoint(motion, drift);
    vec4 view = ModelViewMat * vec4(center, 1.0);
    view.xy += vec2(-corner.x, corner.y) * Ring1.y * pathScale;
    gl_Position = ProjMat * view;
    vertexColor = vec4(paletteColor(spin.z) * Ring1.z * pathScale, 1.0);
    texCoord0 = vec2(corner.x > 0.0 ? 0.0 : 1.0, corner.y > 0.0 ? 0.0 : 1.0);
}
