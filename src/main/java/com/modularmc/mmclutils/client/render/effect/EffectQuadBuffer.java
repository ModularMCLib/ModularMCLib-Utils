package com.modularmc.mmclutils.client.render.effect;

import net.minecraft.resources.Identifier;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;

/** 上传实体附着、高亮和普通顶点路径的四边形。 */
final class EffectQuadBuffer implements AutoCloseable {

    static final int VERTEX_BYTES = 9 * Float.BYTES;

    private @Nullable GpuBuffer verticesBuffer;
    int vertices;

    private void reserve(int vertexCapacity) {
        long bytes = (long) vertexCapacity * VERTEX_BYTES;
        if (verticesBuffer != null && verticesBuffer.size() >= bytes) return;
        close();
        verticesBuffer = RenderSystem.getDevice().createBuffer(
                () -> "mmclutils-effects", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, Math.max(bytes, VERTEX_BYTES));
    }

    void upload(ByteBuffer bytes) {
        int count = bytes.remaining() / VERTEX_BYTES;
        if (count != 0) {
            reserve(count);
            RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(count / 4 * 6);
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(verticesBuffer.slice(0, bytes.remaining()), bytes);
        }
        vertices = count;
    }

    void draw(RenderPass pass, RenderPipeline pipeline, Identifier textureId, GpuBufferSlice transform) {
        if (vertices == 0) return;
        EffectRenderPipelines.bind(pass, pipeline, textureId, transform);
        pass.setVertexBuffer(0, verticesBuffer.slice());
        pass.drawIndexed(vertices / 4 * 6, 1, 0, 0, 0);
    }

    @Override
    public void close() {
        if (verticesBuffer != null) {
            verticesBuffer.close();
            verticesBuffer = null;
        }
        vertices = 0;
    }
}
