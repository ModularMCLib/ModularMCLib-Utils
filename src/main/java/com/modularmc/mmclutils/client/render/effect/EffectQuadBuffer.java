package com.modularmc.mmclutils.client.render.effect;

import net.minecraft.client.renderer.DynamicUniforms;
import net.minecraft.resources.Identifier;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.opengl.GlBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;

/** 变换反馈和普通顶点写入共享相同的缓冲布局。 */
final class EffectQuadBuffer implements AutoCloseable {

    static final int VERTEX_BYTES = 9 * Float.BYTES;
    private static final Vector4f WHITE = new Vector4f(1);
    private static final Vector3f ZERO = new Vector3f();
    private static final Matrix4f IDENTITY = new Matrix4f();

    private @Nullable GpuBuffer verticesBuffer;
    int buffer;
    int vertices;

    void reserve(int vertexCapacity) {
        long bytes = (long) vertexCapacity * VERTEX_BYTES;
        if (verticesBuffer != null && verticesBuffer.size() >= bytes) return;
        close();
        verticesBuffer = RenderSystem.getDevice().createBuffer(
                () -> "mmclutils-effects", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, Math.max(bytes, VERTEX_BYTES));
        if (verticesBuffer instanceof GlBuffer glBuffer) buffer = glBuffer.handle();
    }

    void upload(ByteBuffer bytes) {
        int count = bytes.remaining() / VERTEX_BYTES;
        if (count != 0) {
            reserve(count);
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(verticesBuffer.slice(0, bytes.remaining()), bytes);
        }
        vertices = count;
    }

    void draw(RenderPipeline pipeline, Identifier textureId) {
        draw(pipeline, textureId, EffectRenderer.modelView(), WHITE);
    }

    void draw(RenderPipeline pipeline, Identifier textureId, Matrix4fc pose) {
        draw(pipeline, textureId, pose, WHITE);
    }

    void draw(RenderPipeline pipeline, Identifier textureId, Matrix4fc pose, Vector4fc tint) {
        if (vertices == 0) return;
        int indexCount = vertices / 4 * 6;
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        var indexBuffer = indices.getBuffer(indexCount);
        var transform = RenderSystem.getDynamicUniforms().writeTransform(new DynamicUniforms.Transform(pose, tint, ZERO, IDENTITY));
        try (var pass = EffectRenderPipelines.beginPass()) {
            EffectRenderPipelines.bind(pass, pipeline, textureId, transform);
            pass.setVertexBuffer(0, verticesBuffer.slice());
            pass.setIndexBuffer(indexBuffer, indices.type());
            pass.drawIndexed(indexCount, 1, 0, 0, 0);
        }
    }

    @Override
    public void close() {
        if (verticesBuffer != null) {
            verticesBuffer.close();
            verticesBuffer = null;
        }
        buffer = 0;
        vertices = 0;
    }
}
