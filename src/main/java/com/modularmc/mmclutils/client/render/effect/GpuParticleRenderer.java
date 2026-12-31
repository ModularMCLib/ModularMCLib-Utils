package com.modularmc.mmclutils.client.render.effect;

import com.modularmc.mmclutils.ModularMCLibUtils;
import com.modularmc.mmclutils.client.render.effect.ParticleEffects.MoteLook;

import net.minecraft.client.Camera;
import net.minecraft.client.renderer.texture.TextureAtlas;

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
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.SplittableRandom;

/**
 * 每个光点占一个实例。OpenGL 和 Vulkan 共用同一份运动数据和顶点着色器。
 */
final class GpuParticleRenderer {

    static final int BALLISTIC = 0, SLIDE = 1, PULSE = 2, BURST = 3, FLOW = 4;
    static final int FADE = 1;
    private static final int ANIMATED = 4;
    static final int SHRINK = 0, PULSE_SIZE = 1, CONSTANT = 2;
    static final float CULL = (float) ParticleEffects.SPAWN_DISTANCE + 8;
    private static final int RECORD_BYTES = 128;
    private static final int FRAME_COLUMNS = MoteSprite.MAX_FRAMES;
    private static final int FRAME_ROWS = 64;
    private static final int PROBES = 64;

    static final class Pool {

        final boolean atlas, stream;
        private final boolean throughWalls;
        private final int capacity;
        private final ByteBuffer mirror;
        final long address;
        private final float[] ends;
        int highWater, count;
        private int preparedCount;
        private int cursor, dirtyMin = Integer.MAX_VALUE, dirtyMax = -1;
        private double maxEnd;
        private @Nullable GpuBuffer buffer;
        final EffectQuadBuffer out = new EffectQuadBuffer();
        final EffectQuadBuffer coreOut = new EffectQuadBuffer();

        private Pool(int capacity, boolean atlas, boolean throughWalls, boolean stream) {
            this.capacity = capacity;
            this.atlas = atlas;
            this.throughWalls = throughWalls;
            this.stream = stream;
            this.mirror = MemoryUtil.memAlloc(capacity * RECORD_BYTES);
            this.address = MemoryUtil.memAddress(mirror);
            this.ends = new float[capacity];
        }

        private long slot(double now, double end) {
            int slot;
            if (stream) {
                if (count >= capacity) return -1;
                slot = count++;
            } else {
                slot = -1;
                for (int i = 0; i < PROBES && highWater > 0; i++) {
                    if (cursor >= highWater) cursor = 0;
                    int s = cursor++;
                    if (ends[s] <= now) {
                        slot = s;
                        break;
                    }
                }
                if (slot < 0) {
                    if (highWater < capacity) {
                        slot = highWater;
                    } else {
                        if (cursor >= capacity) cursor = 0;
                        slot = cursor++;
                    }
                }
                ends[slot] = (float) end;
                maxEnd = Math.max(maxEnd, end);
                dirtyMin = Math.min(dirtyMin, slot);
                dirtyMax = Math.max(dirtyMax, slot);
            }
            highWater = Math.max(highWater, slot + 1);
            return address + (long) slot * RECORD_BYTES;
        }

        private void trim(double now) {
            while (highWater > 0 && ends[highWater - 1] <= now) highWater--;
        }

        private void clear() {
            cursor = highWater = count = preparedCount = 0;
            maxEnd = 0;
            dirtyMin = Integer.MAX_VALUE;
            dirtyMax = -1;
            Arrays.fill(ends, 0);
        }
    }

    private static final Pool GLOW = new Pool(16384, false, false, false);
    private static final Pool GLOW_X = new Pool(4096, false, true, false);
    private static final Pool ATLAS = new Pool(32768, true, false, false);
    private static final Pool ATLAS_X = new Pool(8192, true, true, false);
    private static final Pool FLOW_GLOW = new Pool(4096, false, false, true);
    private static final Pool FLOW_ATLAS = new Pool(4096, true, false, true);
    private static final Pool[] POOLS = { GLOW, GLOW_X, ATLAS, ATLAS_X, FLOW_GLOW, FLOW_ATLAS };
    private static final SplittableRandom RANDOM = new SplittableRandom(0x6D2B79F5L);
    private static final ByteBuffer FRAME_PIXELS = MemoryUtil.memCalloc(FRAME_COLUMNS * FRAME_ROWS * 16);
    private static final BindGroupLayout MOTE_DATA = BindGroupLayout.builder()
            .withUniform("MoteFrame", UniformType.UNIFORM_BUFFER)
            .withUniform("SpriteFrames", UniformType.TEXEL_BUFFER, GpuFormat.RGBA32_FLOAT).build();
    private static final RenderPipeline HALO = pipeline("halo", false, false, false);
    private static final RenderPipeline HALO_X = pipeline("halo_through", false, false, true);
    private static final RenderPipeline CORE = pipeline("core", false, true, false);
    private static final RenderPipeline CORE_X = pipeline("core_through", false, true, true);
    private static final RenderPipeline SPRITE = pipeline("sprite", true, false, false);
    private static final RenderPipeline SPRITE_X = pipeline("sprite_through", true, false, true);
    private static @Nullable GpuBuffer frameUniform;
    private static @Nullable GpuBuffer spriteFrames;
    private static int programState = -1;
    private static int frameRows;
    private static int frameGeneration = -1;
    private static boolean framesDirty;
    private static double epoch = Double.NaN;
    private static int lastDrawn;

    private GpuParticleRenderer() {}

    private static RenderPipeline pipeline(String path, boolean atlas, boolean core, boolean throughWalls) {
        var builder = EffectRenderPipelines.instances("mote_" + path, "mote", RECORD_BYTES / 16,
                atlas ? BlendFunction.TRANSLUCENT : BlendFunction.ADDITIVE, throughWalls)
                .withBindGroupLayout(MOTE_DATA)
                .withShaderDefine("FRAME_COLUMNS", FRAME_COLUMNS);
        if (atlas) builder.withShaderDefine("MOTE_ATLAS");
        if (core) builder.withShaderDefine("MOTE_CORE");
        return builder.build();
    }

    private static boolean available() {
        if (programState < 0) {
            programState = EffectRenderPipelines.available(HALO, HALO_X, CORE, CORE_X, SPRITE, SPRITE_X) ? 1 : 0;
            if (programState == 0) ModularMCLibUtils.LOGGER.info("光点采用普通顶点绘制");
        }
        return programState == 1;
    }

    static float rel(double time) {
        if (Double.isNaN(epoch)) epoch = Math.floor(time);
        return (float) (time - epoch);
    }

    static void clear() {
        for (var pool : POOLS) pool.clear();
        epoch = Double.NaN;
    }

    static void beginFrame() {
        FLOW_GLOW.clear();
        FLOW_ATLAS.clear();
    }

    static int lastDrawn() {
        return lastDrawn;
    }

    static int live(double now) {
        int n = 0;
        for (var pool : POOLS) {
            if (pool.stream) {
                n += pool.count;
                continue;
            }
            for (int i = 0; i < pool.highWater; i++) {
                if (pool.ends[i] > now) n++;
            }
        }
        return n;
    }

    private static Pool pool(MoteLook look, boolean throughWalls, boolean stream) {
        boolean atlas = look.sprite() != null;
        if (stream) return atlas ? FLOW_ATLAS : FLOW_GLOW;
        if (atlas) return throughWalls ? ATLAS_X : ATLAS;
        return throughWalls ? GLOW_X : GLOW;
    }

    private static int frameRow(MoteSprite sprite) {
        if (frameGeneration != MoteSprite.generation) {
            frameGeneration = MoteSprite.generation;
            frameRows = 0;
        }
        if (sprite.tableRow >= 0 && sprite.tableRow < frameRows) return sprite.tableRow;
        if (frameRows >= FRAME_ROWS) return -1;
        float[] uvs = sprite.uvs();
        int row = frameRows++;
        int frames = Math.min(FRAME_COLUMNS, uvs.length / 4);
        long base = MemoryUtil.memAddress(FRAME_PIXELS) + (long) row * FRAME_COLUMNS * 16;
        for (int i = 0; i < frames * 4; i++) MemoryUtil.memPutFloat(base + i * 4L, uvs[i]);
        sprite.tableRow = row;
        framesDirty = true;
        return row;
    }

    static long write(int motion, double x, double y, double z, double ax, double ay, double az, double start, float life, float drag, float gravity,
                      float size, float alpha, int rgb, int curve, int flags, float roll, float rollSpeed, float e0, float e1, float e2, float e3,
                      MoteLook look, boolean throughWalls) {
        boolean stream = motion == FLOW;
        var pool = pool(look, throughWalls, stream);
        float rectA = 0, rectB = 0, rectC = 1, rectD = 1;
        var sprite = look.sprite();
        if (sprite != null) {
            int frames = sprite.frames();
            if (frames == 0) return -1;
            if (look.animated() && frames > 1) {
                int row = frameRow(sprite);
                if (row < 0) return -1;
                flags |= ANIMATED;
                rectA = row;
                rectB = frames;
            } else {
                float[] uvs = sprite.uvs();
                int f = frames == 1 ? 0 : RANDOM.nextInt(frames);
                rectA = uvs[f * 4];
                rectB = uvs[f * 4 + 1];
                rectC = uvs[f * 4 + 2];
                rectD = uvs[f * 4 + 3];
            }
        }
        long a = pool.slot(start, start + life);
        if (a < 0) return -1;
        double hx = Math.floor(x / 1024) * 1024, hy = Math.floor(y / 1024) * 1024, hz = Math.floor(z / 1024) * 1024;
        MemoryUtil.memPutFloat(a, (float) (x - hx));
        MemoryUtil.memPutFloat(a + 4, (float) (y - hy));
        MemoryUtil.memPutFloat(a + 8, (float) (z - hz));
        MemoryUtil.memPutFloat(a + 12, stream ? 0 : rel(start));
        MemoryUtil.memPutFloat(a + 16, (float) hx);
        MemoryUtil.memPutFloat(a + 20, (float) hy);
        MemoryUtil.memPutFloat(a + 24, (float) hz);
        MemoryUtil.memPutFloat(a + 28, life);
        MemoryUtil.memPutFloat(a + 32, (float) ax);
        MemoryUtil.memPutFloat(a + 36, (float) ay);
        MemoryUtil.memPutFloat(a + 40, (float) az);
        MemoryUtil.memPutFloat(a + 44, motion);
        MemoryUtil.memPutFloat(a + 48, drag);
        MemoryUtil.memPutFloat(a + 52, gravity);
        MemoryUtil.memPutFloat(a + 56, size);
        MemoryUtil.memPutFloat(a + 60, alpha);
        MemoryUtil.memPutFloat(a + 64, (rgb >> 16 & 0xFF) / 255F);
        MemoryUtil.memPutFloat(a + 68, (rgb >> 8 & 0xFF) / 255F);
        MemoryUtil.memPutFloat(a + 72, (rgb & 0xFF) / 255F);
        MemoryUtil.memPutFloat(a + 76, sprite == null ? look.core() : 0);
        MemoryUtil.memPutFloat(a + 80, rectA);
        MemoryUtil.memPutFloat(a + 84, rectB);
        MemoryUtil.memPutFloat(a + 88, rectC);
        MemoryUtil.memPutFloat(a + 92, rectD);
        MemoryUtil.memPutFloat(a + 96, curve);
        MemoryUtil.memPutFloat(a + 100, flags);
        MemoryUtil.memPutFloat(a + 104, roll);
        MemoryUtil.memPutFloat(a + 108, rollSpeed);
        MemoryUtil.memPutFloat(a + 112, e0);
        MemoryUtil.memPutFloat(a + 116, e1);
        MemoryUtil.memPutFloat(a + 120, e2);
        MemoryUtil.memPutFloat(a + 124, e3);
        return a;
    }

    private static void upload(Pool pool) {
        var device = RenderSystem.getDevice();
        if (pool.buffer == null) {
            pool.buffer = device.createBuffer(() -> "mmclutils-motes", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, pool.mirror.capacity());
        }
        int from = pool.stream ? 0 : pool.dirtyMin;
        int to = pool.stream ? pool.count - 1 : pool.dirtyMax;
        if (to < from) return;
        int offset = from * RECORD_BYTES;
        int length = (to - from + 1) * RECORD_BYTES;
        device.createCommandEncoder().writeToBuffer(pool.buffer.slice(offset, length), pool.mirror.slice(offset, length));
        pool.dirtyMin = Integer.MAX_VALUE;
        pool.dirtyMax = -1;
    }

    private static void uploadFrame(double now, Camera camera) {
        var device = RenderSystem.getDevice();
        if (spriteFrames == null) {
            spriteFrames = device.createBuffer(() -> "mmclutils-sprite-frames", GpuBuffer.USAGE_UNIFORM_TEXEL_BUFFER | GpuBuffer.USAGE_COPY_DST,
                    FRAME_PIXELS.capacity());
            framesDirty = true;
        }
        if (framesDirty) {
            device.createCommandEncoder().writeToBuffer(spriteFrames.slice(), FRAME_PIXELS.duplicate());
            framesDirty = false;
        }

        var cam = camera.position();
        double hx = Math.floor(cam.x / 1024) * 1024, hy = Math.floor(cam.y / 1024) * 1024, hz = Math.floor(cam.z / 1024) * 1024;
        try (var stack = MemoryStack.stackPush()) {
            var data = stack.malloc(64);
            data.putFloat((float) hx).putFloat((float) hy).putFloat((float) hz).putFloat(rel(now));
            data.putFloat((float) (cam.x - hx)).putFloat((float) (cam.y - hy)).putFloat((float) (cam.z - hz)).putFloat(CULL);
            camera.leftVector().get(32, data);
            camera.upVector().get(48, data);
            if (frameUniform == null) {
                frameUniform = device.createBuffer(() -> "mmclutils-mote-frame", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, data.capacity());
            }
            device.createCommandEncoder().writeToBuffer(frameUniform.slice(), data.clear());
        }
    }

    private static boolean active(Pool pool, double now) {
        if (pool.stream) return pool.count > 0;
        if (pool.highWater == 0) return false;
        if (pool.maxEnd <= now) {
            pool.clear();
            return false;
        }
        pool.trim(now);
        return pool.highWater > 0;
    }

    static void prepare(double now, Camera camera) {
        lastDrawn = 0;
        for (var pool : POOLS) {
            pool.preparedCount = active(pool, now) ? (pool.stream ? pool.count : pool.highWater) : 0;
            if (pool.preparedCount == 0) continue;
            if (!available()) {
                ParticleGeometry.generate(pool, now, epoch, camera, FRAME_PIXELS, FRAME_COLUMNS);
                lastDrawn += pool.out.vertices / 4;
                continue;
            }
            upload(pool);
            lastDrawn += pool.preparedCount;
        }
        if (lastDrawn != 0 && programState == 1) {
            RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS).requestIndexCount(6);
            uploadFrame(now, camera);
        }
    }

    static void draw(RenderPass pass, GpuBufferSlice transform) {
        for (var pool : POOLS) {
            int instances = pool.preparedCount;
            if (instances == 0) continue;
            if (programState != 1) {
                present(pool, pass, transform);
                continue;
            }
            var pipeline = pool.atlas ? (pool.throughWalls ? SPRITE_X : SPRITE) : (pool.throughWalls ? HALO_X : HALO);
            var texture = pool.atlas ? TextureAtlas.LOCATION_PARTICLES : EffectRenderPipelines.MOTE_TEXTURE;
            EffectRenderPipelines.bind(pass, pipeline, texture, transform);
            pass.setUniform("MoteFrame", frameUniform);
            pass.setUniform("SpriteFrames", spriteFrames);
            pass.setVertexBuffer(0, pool.buffer.slice());
            pass.drawIndexed(6, instances, 0, 0, 0);
            if (!pool.atlas) {
                EffectRenderPipelines.bind(pass, pool.throughWalls ? CORE_X : CORE, EffectRenderPipelines.WHITE_TEXTURE, transform);
                pass.drawIndexed(6, instances, 0, 0, 0);
            }
        }
    }

    private static void present(Pool pool, RenderPass pass, GpuBufferSlice transform) {
        if (pool.atlas) {
            pool.out.draw(pass, EffectRenderPipelines.atlas(pool.throughWalls), TextureAtlas.LOCATION_PARTICLES, transform);
        } else {
            pool.out.draw(pass, EffectRenderPipelines.glow(pool.throughWalls), EffectRenderPipelines.MOTE_TEXTURE, transform);
            pool.coreOut.draw(pass, EffectRenderPipelines.glow(pool.throughWalls), EffectRenderPipelines.WHITE_TEXTURE, transform);
        }
    }

    static void reload() {
        for (var pool : POOLS) {
            pool.out.close();
            pool.coreOut.close();
            if (pool.buffer != null) pool.buffer.close();
            pool.buffer = null;
        }
        if (frameUniform != null) frameUniform.close();
        if (spriteFrames != null) spriteFrames.close();
        frameUniform = spriteFrames = null;
        programState = -1;
        ParticleGeometry.release();
        clear();
    }
}
