package com.modularmc.mmclutils.client.render.effect;

import com.modularmc.mmclutils.ModularMCLibUtils;

import net.minecraft.client.Camera;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BindGroupLayout;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import it.unimi.dsi.fastutil.objects.Reference2ObjectLinkedOpenHashMap;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;

/** 同一组环共享运动纹理，每个实例仅上传一条环参数记录。 */
final class RingRenderer {

    static final int RIBBON_SEGMENTS = 192;
    private static final int RECORD_BYTES = 112;
    private static final int BATCH_SIZE = 16;
    private static final int DATA_TEXTURE_LIMIT = 64;
    private static final BindGroupLayout PARTICLES = BindGroupLayout.builder().withSampler("ParticleData").withSampler("PaletteAtlas").build();
    private static final RenderPipeline VOXEL = particles("ring_voxel", null);
    private static final RenderPipeline GLOW = particles("ring_glow", BlendFunction.ADDITIVE);
    private static final RenderPipeline RIBBON = EffectRenderPipelines.instances("ring_ribbon", "ring_ribbon", RECORD_BYTES / 16, BlendFunction.ADDITIVE, false)
            .withShaderDefine("SEGMENTS", RIBBON_SEGMENTS).build();
    private static final Reference2ObjectLinkedOpenHashMap<ParticleRing, GpuTextureView> DATA_TEXTURES = new Reference2ObjectLinkedOpenHashMap<>();
    private static final ParticleRing[] GROUP_RING = new ParticleRing[BATCH_SIZE];
    private static final int[] GROUP_FIRST = new int[BATCH_SIZE];
    private static final int[] GROUP_SIZE = new int[BATCH_SIZE];
    private static final GpuTextureView[] GROUP_TEXTURE = new GpuTextureView[BATCH_SIZE];
    private static final int[][] PALETTES = new int[BATCH_SIZE][];
    private static final ByteBuffer PALETTE_PIXELS = MemoryUtil.memAlloc(EffectPalette.SIZE * BATCH_SIZE * 4);
    private static final int[] COMMAND_GROUP = new int[BATCH_SIZE];
    private static final int[] COMMAND_ROW = new int[BATCH_SIZE];
    private static final ByteBuffer TABLE = MemoryUtil.memAlloc(BATCH_SIZE * RECORD_BYTES);
    private static final EffectQuadBuffer VOXELS = new EffectQuadBuffer();
    private static final EffectQuadBuffer GLOWS = new EffectQuadBuffer();
    private static int state = -1;
    private static int groups;
    private static int paletteRows;
    private static @Nullable GpuBuffer tableBuffer;
    private static @Nullable GpuTextureView paletteTexture;

    private RingRenderer() {}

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
            // 26.2 的 OpenGL 直接上传路径按无符号字节解读数据，缓冲复制会保留浮点格式。
            try (var source = device.createBuffer(() -> "mmclutils-ring-upload", GpuBuffer.USAGE_COPY_SRC, data)) {
                device.createCommandEncoder().copyBufferToTexture(source.slice(), 0, 0, width, rows, view.texture(), 0, 0, width, rows, 0, 0);
            } catch (RuntimeException | Error failure) {
                release(view);
                throw failure;
            }
            DATA_TEXTURES.putAndMoveToLast(ring, view);
            if (DATA_TEXTURES.size() > DATA_TEXTURE_LIMIT) release(DATA_TEXTURES.removeFirst());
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

    private static void buildTable(List<EffectRenderer.RingCommand> commands, int offset, int count) {
        groups = 0;
        paletteRows = 0;
        for (int c = 0; c < count; c++) {
            var command = commands.get(offset + c);
            int group = -1;
            for (int g = 0; g < groups; g++) {
                if (GROUP_RING[g] == command.ring) {
                    group = g;
                    break;
                }
            }
            if (group < 0) {
                group = groups++;
                GROUP_RING[group] = command.ring;
                GROUP_SIZE[group] = 0;
            }
            GROUP_SIZE[group]++;
            COMMAND_GROUP[c] = group;
            COMMAND_ROW[c] = paletteRow(command.palette);
        }
        int first = 0;
        for (int g = 0; g < groups; g++) {
            GROUP_FIRST[g] = first;
            first += GROUP_SIZE[g];
            GROUP_SIZE[g] = 0;
            var ring = GROUP_RING[g];
            GROUP_TEXTURE[g] = ring.count() == 0 ? null : dataTexture(ring);
        }
        long base = MemoryUtil.memAddress(TABLE);
        for (int c = 0; c < count; c++) {
            var command = commands.get(offset + c);
            int g = COMMAND_GROUP[c];
            int slot = GROUP_FIRST[g] + GROUP_SIZE[g]++;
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
        var device = RenderSystem.getDevice();
        if (tableBuffer == null) {
            tableBuffer = device.createBuffer(() -> "mmclutils-ring-instances", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, TABLE.capacity());
        }
        if (paletteTexture == null) {
            paletteTexture = texture("mmclutils-ring-palette", GpuFormat.RGBA8_UNORM, EffectPalette.SIZE, BATCH_SIZE);
        }
        var encoder = device.createCommandEncoder();
        encoder.writeToBuffer(tableBuffer.slice(), TABLE.slice(0, count * RECORD_BYTES));
        encoder.writeToTexture(paletteTexture.texture(), PALETTE_PIXELS.slice(0, EffectPalette.SIZE * paletteRows * 4), 0, 0, 0, 0, EffectPalette.SIZE, paletteRows);
    }

    private static void drawBatch(int count) {
        // 每个实例绘制一个完整的环。索引依次覆盖每颗粒子的三个可见面、光点或两层光带。
        int ribbonIndices = RIBBON_SEGMENTS * 2 * 6;
        int maxIndices = ribbonIndices;
        for (int g = 0; g < groups; g++) {
            maxIndices = Math.max(maxIndices, Math.multiplyExact(GROUP_RING[g].count(), 18));
        }
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        var indexBuffer = indices.getBuffer(maxIndices);
        var transform = RenderSystem.getDynamicUniforms().writeTransform(EffectRenderer.modelView());
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (var pass = EffectRenderPipelines.beginPass()) {
            pass.setIndexBuffer(indexBuffer, indices.type());
            pass.bindTexture("PaletteAtlas", paletteTexture, sampler);
            for (int layer = 0; layer < 2; layer++) {
                boolean voxel = layer == 0;
                EffectRenderPipelines.bind(pass, voxel ? VOXEL : GLOW, voxel ? EffectRenderPipelines.WHITE_TEXTURE : EffectRenderPipelines.GLOW_TEXTURE, transform);
                for (int g = 0; g < groups; g++) {
                    int particles = GROUP_RING[g].count();
                    if (particles == 0) continue;
                    pass.bindTexture("ParticleData", GROUP_TEXTURE[g], sampler);
                    pass.setVertexBuffer(0, tableBuffer.slice((long) GROUP_FIRST[g] * RECORD_BYTES, (long) GROUP_SIZE[g] * RECORD_BYTES));
                    pass.drawIndexed(particles * (voxel ? 18 : 6), GROUP_SIZE[g], 0, 0, 0);
                }
            }
            EffectRenderPipelines.bind(pass, RIBBON, EffectRenderPipelines.GLOW_TEXTURE, transform);
            pass.setVertexBuffer(0, tableBuffer.slice());
            pass.drawIndexed(ribbonIndices, count, 0, 0, 0);
        }
    }

    static void draw(List<EffectRenderer.RingCommand> commands, int count, Camera camera) {
        if (count == 0) return;
        if (!available()) {
            RingGeometry.draw(commands, count, camera, VOXELS, GLOWS);
            return;
        }
        for (int first = 0; first < count; first += BATCH_SIZE) {
            int size = Math.min(BATCH_SIZE, count - first);
            buildTable(commands, first, size);
            drawBatch(size);
        }
    }

    static void reload() {
        if (tableBuffer != null) tableBuffer.close();
        if (paletteTexture != null) release(paletteTexture);
        DATA_TEXTURES.values().forEach(RingRenderer::release);
        DATA_TEXTURES.clear();
        Arrays.fill(GROUP_RING, null);
        Arrays.fill(GROUP_TEXTURE, null);
        Arrays.fill(PALETTES, null);
        tableBuffer = null;
        paletteTexture = null;
        state = -1;
        VOXELS.close();
        GLOWS.close();
        RingGeometry.release();
    }
}
