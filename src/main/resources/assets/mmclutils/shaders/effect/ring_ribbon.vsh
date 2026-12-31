#version 330
#extension GL_ARB_separate_shader_objects : require

#include <mmclutils:ring_common.glsl>

vec3 ribbonPoint(mat3 basis, int segment, out vec3 side, float width) {
    float angle = TAU * float(segment) / float(SEGMENTS);
    vec3 point = Ring0.xyz + basis * vec3(cos(angle) * Ring2.y, 0.0, sin(angle) * Ring2.y);
    vec3 tangent = basis * vec3(-sin(angle), 0.0, cos(angle));
    side = cross(tangent, point);
    side *= width / max(length(side), 0.0001);
    return point;
}

vec3 helixRibbonPoint(float strand, float sweep, out vec3 side, float width) {
    vec3 point = helixPoint(strand, sweep, Ring2.y, 0.0);
    vec3 ahead = helixPoint(strand, sweep + 0.001, Ring2.y, 0.0);
    side = cross(ahead - point, point);
    side *= width * helixFade(helixAlong(sweep)) / max(length(side), 0.0001);
    return point;
}

void main() {
    int local = gl_VertexIndex / 4;
    int layer = local / SEGMENTS;
    int segment = local - layer * SEGMENTS;
    float width = layer == 0 ? Ring2.z : Ring2.w;
    vec3 sideA;
    vec3 sideB;
    vec3 a;
    vec3 b;
    if (Ring5.x < 0.5) {
        mat3 basis = ringBasis(Ring2.x);
        a = ribbonPoint(basis, segment, sideA, width);
        b = ribbonPoint(basis, segment + 1, sideB, width);
    } else {
        int strands = int(Ring5.x + 0.5);
        int base = SEGMENTS / strands;
        int extra = SEGMENTS % strands;
        int boundary = extra * (base + 1);
        bool longer = segment < boundary;
        int count = longer ? base + 1 : base;
        int offset = longer ? segment : segment - boundary;
        int strand = offset / count + (longer ? 0 : extra);
        int piece = offset % count;
        a = helixRibbonPoint(float(strand), float(piece) / float(count), sideA, width);
        b = helixRibbonPoint(float(strand), float(piece + 1) / float(count), sideB, width);
    }
    vec3 quad[4] = vec3[](a + sideA, a - sideA, b - sideB, b + sideB);
    vec2 uv[4] = vec2[](vec2(0.0, 0.5), vec2(1.0, 0.5), vec2(1.0, 0.5), vec2(0.0, 0.5));
    int corner = gl_VertexIndex % 4;
    if (dot(cross(quad[1] - quad[0], quad[2] - quad[0]), quad[0]) > 0.0) corner = 3 - corner;
    gl_Position = ProjMat * ModelViewMat * vec4(quad[corner], 1.0);
    texCoord0 = uv[corner];
    vertexColor = vec4(layer == 0 ? Ring3.rgb : Ring4.rgb, 1.0);
}
