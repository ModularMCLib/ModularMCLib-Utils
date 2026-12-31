package com.modularmc.mmclutils.client.render.effect;

import com.modularmc.mmclutils.ModularMCLibUtils;

import net.minecraft.client.Camera;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ObjectLinkedOpenHashMap;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

/** 同一组环共享运动纹理，每个实例仅上传一条环参数记录。 */
final class RingRenderer {

    static final int RIBBON_SEGMENTS = 192;
    private static final int RIBBON_INDICES = RIBBON_SEGMENTS * 2 * 6;
    private static final int RECORD_BYTES = 112;
    private static final int BATCH_SIZE = 16;
    private static final int DATA_TEXTURE_LIMIT = 64;
    private static final BindGroupLayout PARTICLES = BindGroupLayout.builder()
            .withUniform("ParticleData", UniformType.COMBINED_IMAGE_SAMPLER)
            .withUniform("PaletteAtlas", UniformType.COMBINED_IMAGE_SAMPLER).build();
    private static final RenderPipeline VOXEL = particles("ring_voxel", null);
    private static final RenderPipeline GLOW = particles("ring_glow", BlendFunction.ADDITIVE);
    private static final RenderPipeline RIBBON = EffectRenderPipelines.instances("ring_ribbon", "ring_ribbon", RECORD_BYTES / 16, BlendFunction.ADDITIVE, false)
            .withShaderDefine("SEGMENTS", RIBBON_SEGMENTS).build();
    private static final Reference2ObjectLinkedOpenHashMap<ParticleRing, GpuTextureView> DATA_TEXTURES = new Reference2ObjectLinkedOpenHashMap<>();
    private static final ObjectArrayList<Batch> BATCHES = new ObjectArrayList<>();
    private static final int[][] PALETTES = new int[BATCH_SIZE][];
    private static final ByteBuffer PALETTE_PIXELS = MemoryUtil.memAlloc(EffectPalette.SIZE * BATCH_SIZE * 4);
    private static final int[] COMMAND_GROUP = new int[BATCH_SIZE];
    private static final int[] COMMAND_ROW = new int[BATCH_SIZE];
    private static final ByteBuffer TABLE = MemoryUtil.memAlloc(BATCH_SIZE * RECORD_BYTES);
    private static final EffectQuadBuffer VOXELS = new EffectQuadBuffer();
    private static final EffectQuadBuffer GLOWS = new EffectQuadBuffer();
    private static int state = -1;
    private static int paletteRows;

    private RingRenderer() {}

    // 所有批次都要在绘制前上传。临时写入区可复用，实例和色板须保留到这一帧绘制完成。
    private static final class Batch {

        private final ParticleRing[] rings = new ParticleRing[BATCH_SIZE];
        private final int[] first = new int[BATCH_SIZE];
        private final int[] sizes = new int[BATCH_SIZE];
        private final GpuTextureView[] textures = new GpuTextureView[BATCH_SIZE];
        private final GpuBuffer table;
        private final GpuTextureView palette;
        private int groups;

        private Batch() {
            table = RenderSystem.getDevice().createBuffer(() -> "mmclutils-ring-instances", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, TABLE.capacity());
            try {
                palette = texture("mmclutils-ring-palette", GpuFormat.RGBA8_UNORM, EffectPalette.SIZE, BATCH_SIZE);
            } catch (RuntimeException | Error failure) {
                table.close();
                throw failure;
            }
        }

        private void releaseBuffers() {
            table.close();
            release(palette);
        }
    }

    private static RenderPipeline particles(String shader, @Nullable BlendFunction blend) {
        return EffectRenderPipelines.instances(shader, shader, RECORD_BYTES / 16, blend, false)
                .withBindGroupLayout(PARTICLES)
                .withShaderDefine("DATA_WIDTH", ParticleRing.DATA_WIDTH)
                .build();
    }

    private static boolean available() {
        if (state < 0) {
            state = EffectRenderPipelines.available(VOXEL, GLOW, RIBBON) ? 1 : 0;
            if (state == 0) ModularMCLibUtils.LOGGER.info("环效果采用普通顶点绘制");
        }
        return state == 1;
    }

    private static GpuTextureView texture(String label, GpuFormat format, int width, int height) {
        var device = RenderSystem.getDevice();
        var texture = device.createTexture(label, GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST, format, width, height, 1, 1);
        try {
            return device.createTextureView(texture);
        } catch (RuntimeException | Error failure) {
            texture.close();
            throw failure;
        }
    }

    private static void release(GpuTextureView view) {
        var texture = view.texture();
        view.close();
        texture.close();
    }

    private static GpuTextureView dataTexture(ParticleRing ring) {
        var cached = DATA_TEXTURES.getAndMoveToLast(ring);
        if (cached != null) return cached;
        var data = ring.createData();
        try {
            var device = RenderSystem.getDevice();
            int width = ParticleRing.DATA_WIDTH;
            int rows = ring.dataRows();
            var view = texture("mmclutils-ring-particles", GpuFormat.RGBA32_FLOAT, width, rows);
            // 从缓冲复制，保留运动纹理中每个分量的浮点精度。
            try (var source = device.createBuffer(() -> "mmclutils-ring-upload", GpuBuffer.USAGE_COPY_SRC, data)) {
                device.createCommandEncoder().copyBufferToTexture(source.slice(), 0, 0, width, rows, view.texture(), 0, 0, width, rows, 0, 0);
            } catch (RuntimeException | Error failure) {
                release(view);
                throw failure;
            }
            DATA_TEXTURES.putAndMoveToLast(ring, view);
            return view;
        } finally {
            MemoryUtil.memFree(data);
        }
    }

    private static int paletteRow(int[] palette) {
        for (int i = 0; i < paletteRows; i++) {
            if (PALETTES[i] == palette) return i;
        }
        int row = paletteRows++;
        PALETTES[row] = palette;
        int base = row * EffectPalette.SIZE * 4;
        for (int i = 0; i < EffectPalette.SIZE; i++) {
            int rgb = palette[i];
            PALETTE_PIXELS.put(base + i * 4, (byte) (rgb >> 16));
            PALETTE_PIXELS.put(base + i * 4 + 1, (byte) (rgb >> 8));
            PALETTE_PIXELS.put(base + i * 4 + 2, (byte) rgb);
            PALETTE_PIXELS.put(base + i * 4 + 3, (byte) 0xFF);
        }
        return row;
    }

    private static void putColor(long address, int rgb, int strength) {
        MemoryUtil.memPutFloat(address, (rgb >> 16 & 0xFF) * strength / 65025F);
        MemoryUtil.memPutFloat(address + 4, (rgb >> 8 & 0xFF) * strength / 65025F);
        MemoryUtil.memPutFloat(address + 8, (rgb & 0xFF) * strength / 65025F);
        MemoryUtil.memPutFloat(address + 12, 0);
    }

    private static void buildTable(Batch batch, List<EffectRenderer.RingCommand> commands, int offset, int count) {
        batch.groups = 0;
        paletteRows = 0;
        for (int c = 0; c < count; c++) {
            var command = commands.get(offset + c);
            int group = -1;
            for (int g = 0; g < batch.groups; g++) {
                if (batch.rings[g] == command.ring) {
                    group = g;
                    break;
                }
            }
            if (group < 0) {
                group = batch.groups++;
                batch.rings[group] = command.ring;
                batch.sizes[group] = 0;
            }
            batch.sizes[group]++;
            COMMAND_GROUP[c] = group;
            COMMAND_ROW[c] = paletteRow(command.palette);
        }
        int first = 0;
        int maxIndices = RIBBON_INDICES;
        for (int g = 0; g < batch.groups; g++) {
            batch.first[g] = first;
            first += batch.sizes[g];
            batch.sizes[g] = 0;
            var ring = batch.rings[g];
            batch.textures[g] = ring.count() == 0 ? null : dataTexture(ring);
            maxIndices = Math.max(maxIndices, Math.multiplyExact(ring.count(), 18));
        }
        RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(maxIndices);
        long base = MemoryUtil.memAddress(TABLE);
        for (int c = 0; c < count; c++) {
            var command = commands.get(offset + c);
            int g = COMMAND_GROUP[c];
            int slot = batch.first[g] + batch.sizes[g]++;
            long address = base + (long) slot * RECORD_BYTES;
            var style = command.style;
            float breathe = EffectRenderer.breathe(command);
            MemoryUtil.memPutFloat(address, command.x);
            MemoryUtil.memPutFloat(address + 4, command.y);
            MemoryUtil.memPutFloat(address + 8, command.z);
            MemoryUtil.memPutFloat(address + 12, (float) command.time);
            MemoryUtil.memPutFloat(address + 16, command.ring.half() * command.scale);
            MemoryUtil.memPutFloat(address + 20, command.spriteSize);
            MemoryUtil.memPutFloat(address + 24, command.spriteStrength / 255F);
            MemoryUtil.memPutFloat(address + 28, COMMAND_ROW[c]);
            MemoryUtil.memPutFloat(address + 32, command.axis.ordinal());
            MemoryUtil.memPutFloat(address + 36, command.ring.majorRadius());
            MemoryUtil.memPutFloat(address + 40, style.hazeWidth());
            MemoryUtil.memPutFloat(address + 44, style.coreWidth());
            putColor(address + 48, command.baseColor, (int) (style.hazeStrength() * command.intensity * breathe));
            putColor(address + 64, command.baseColor, (int) (style.coreStrength() * command.intensity * breathe));
            var shape = command.shape;
            MemoryUtil.memPutFloat(address + 80, shape.strands());
            MemoryUtil.memPutFloat(address + 84, shape.height());
            MemoryUtil.memPutFloat(address + 88, shape.turns());
            MemoryUtil.memPutFloat(address + 92, shape.taper());
            MemoryUtil.memPutFloat(address + 96, shape.fadeIn());
            MemoryUtil.memPutFloat(address + 100, shape.fadeOut());
            MemoryUtil.memPutFloat(address + 104, 0);
            MemoryUtil.memPutFloat(address + 108, 0);
        }
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.writeToBuffer(batch.table.slice(0, count * RECORD_BYTES), TABLE.slice(0, count * RECORD_BYTES));
        encoder.writeToTexture(batch.palette.texture(), PALETTE_PIXELS.slice(0, EffectPalette.SIZE * paletteRows * 4), 0, 0, 0, 0, EffectPalette.SIZE, paletteRows);
    }

    static void prepare(List<EffectRenderer.RingCommand> commands, int count, Camera camera) {
        // 上一帧的所有批次都已提交，此时才可淘汰它们引用的运动纹理。
        while (DATA_TEXTURES.size() > DATA_TEXTURE_LIMIT) release(DATA_TEXTURES.removeFirst());
        if (count == 0) return;
        if (!available()) {
            RingGeometry.generate(commands, count, camera, VOXELS, GLOWS);
            return;
        }
        for (int first = 0; first < count; first += BATCH_SIZE) {
            int index = first / BATCH_SIZE;
            if (index == BATCHES.size()) BATCHES.add(new Batch());
            buildTable(BATCHES.get(index), commands, first, Math.min(BATCH_SIZE, count - first));
        }
    }

    static void draw(RenderPass pass, int count, GpuBufferSlice transform) {
        if (state != 1) {
            VOXELS.draw(pass, EffectRenderPipelines.VOXEL, EffectRenderPipelines.WHITE_TEXTURE, transform);
            GLOWS.draw(pass, EffectRenderPipelines.GLOW, EffectRenderPipelines.GLOW_TEXTURE, transform);
            return;
        }
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        for (int first = 0; first < count; first += BATCH_SIZE) {
            Batch batch = BATCHES.get(first / BATCH_SIZE);
            pass.setUniform("PaletteAtlas", batch.palette, sampler);
            for (int layer = 0; layer < 2; layer++) {
                boolean voxel = layer == 0;
                EffectRenderPipelines.bind(pass, voxel ? VOXEL : GLOW, voxel ? EffectRenderPipelines.WHITE_TEXTURE : EffectRenderPipelines.GLOW_TEXTURE, transform);
                for (int g = 0; g < batch.groups; g++) {
                    int particles = batch.rings[g].count();
                    if (particles == 0) continue;
                    pass.setUniform("ParticleData", batch.textures[g], sampler);
                    pass.setVertexBuffer(0, batch.table.slice((long) batch.first[g] * RECORD_BYTES, (long) batch.sizes[g] * RECORD_BYTES));
                    pass.drawIndexed(particles * (voxel ? 18 : 6), batch.sizes[g], 0, 0, 0);
                }
            }
            EffectRenderPipelines.bind(pass, RIBBON, EffectRenderPipelines.GLOW_TEXTURE, transform);
            pass.setVertexBuffer(0, batch.table.slice());
            pass.drawIndexed(RIBBON_INDICES, Math.min(BATCH_SIZE, count - first), 0, 0, 0);
        }
    }

    static void reload() {
        BATCHES.forEach(Batch::releaseBuffers);
        BATCHES.clear();
        DATA_TEXTURES.values().forEach(RingRenderer::release);
        DATA_TEXTURES.clear();
        Arrays.fill(PALETTES, null);
        state = -1;
        VOXELS.close();
        GLOWS.close();
        RingGeometry.release();
    }
}
