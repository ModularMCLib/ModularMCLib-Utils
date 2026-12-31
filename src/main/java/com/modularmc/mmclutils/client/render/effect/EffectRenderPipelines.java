package com.modularmc.mmclutils.client.render.effect;

import com.modularmc.mmclutils.ModularMCLibUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

import com.mojang.blaze3d.GpuFormat;
import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.ColorTargetState;
import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.OptionalDouble;

/** 环、光点和实体附着共用的原版绘制状态与纹理。 */
public final class EffectRenderPipelines {

    /** 渐隐的环形光带纹理。 */
    public static final Identifier GLOW_TEXTURE = ModularMCLibUtils.id("effect/glow");
    /** 绘制纯色几何时使用的白色纹理。 */
    public static final Identifier WHITE_TEXTURE = ModularMCLibUtils.id("effect/white");
    /** RGB 已按透明度渐变的光点纹理，供加法混合使用。 */
    public static final Identifier MOTE_TEXTURE = ModularMCLibUtils.id("effect/mote");

    private static final VertexFormat FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA32_FLOAT)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .build();

    /** 使用场景深度测试与深度写入绘制实体四边形。 */
    public static final RenderPipeline VOXEL = program("voxel", null, true, false);
    /** 使用场景深度测试，以加法混合写入颜色。 */
    public static final RenderPipeline GLOW = program("glow", BlendFunction.ADDITIVE, false, false);
    /** 以透明度混合绘制穿过场景的高亮。 */
    public static final RenderPipeline HIGHLIGHT = program("highlight", BlendFunction.TRANSLUCENT, false, true);
    private static final RenderPipeline GLOW_THROUGH = program("glow_through", BlendFunction.ADDITIVE, false, true);
    private static final RenderPipeline ATLAS = program("particle", BlendFunction.TRANSLUCENT, false, false);
    private static final RenderPipeline ATLAS_THROUGH = program("particle_through", BlendFunction.TRANSLUCENT, false, true);
    private static boolean texturesReady;

    private EffectRenderPipelines() {}

    static void init(RegisterRenderPipelinesEvent event) {
        for (RenderPipeline pipeline : new RenderPipeline[] { VOXEL, GLOW, HIGHLIGHT, GLOW_THROUGH, ATLAS, ATLAS_THROUGH }) {
            event.registerPipeline(pipeline);
        }
    }

    /** 选择对应遮挡规则的加法混合管线。传入真时跳过场景深度测试。 */
    public static RenderPipeline glow(boolean throughWalls) {
        return throughWalls ? GLOW_THROUGH : GLOW;
    }

    /** 选择对应遮挡规则的粒子图集管线，颜色按透明度混合。 */
    public static RenderPipeline atlas(boolean throughWalls) {
        return throughWalls ? ATLAS_THROUGH : ATLAS;
    }

    private static RenderPipeline program(String path, @Nullable BlendFunction blend, boolean writeDepth, boolean throughWalls) {
        return pipeline(path, blend, writeDepth, throughWalls)
                .withVertexShader("core/position_tex_color")
                .withVertexBinding(0, FORMAT)
                .build();
    }

    static RenderPipeline.Builder instances(String path, String shader, int vectors, @Nullable BlendFunction blend, boolean throughWalls) {
        var format = VertexFormat.builder(1);
        for (int i = 0; i < vectors; i++) format.addAttribute("Ring" + i, GpuFormat.RGBA32_FLOAT);
        return pipeline(path, blend, blend == null, throughWalls)
                .withVertexShader(ModularMCLibUtils.id("effect/" + shader))
                .withVertexBinding(0, format.build());
    }

    // 按需编译可选的实例化着色器，失败时仍可用普通顶点管线绘制。
    static boolean available(RenderPipeline... pipelines) {
        var device = RenderSystem.getDevice();
        for (var pipeline : pipelines) {
            if (!device.precompilePipeline(pipeline).isValid()) return false;
        }
        return true;
    }

    private static RenderPipeline.Builder pipeline(String path, @Nullable BlendFunction blend, boolean writeDepth, boolean throughWalls) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)
                .withLocation(ModularMCLibUtils.id("pipeline/effect/" + path))
                .withFragmentShader("core/position_tex_color")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(false)
                .withDepthStencilState(throughWalls ? Optional.empty() : Optional.of(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, writeDepth)))
                .withColorTargetState(blend == null ? ColorTargetState.DEFAULT : new ColorTargetState(blend))
                .withPrimitiveTopology(PrimitiveTopology.QUADS);
    }

    static RenderPass beginPass() {
        var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
        var color = RenderSystem.outputColorTextureOverride != null ? RenderSystem.outputColorTextureOverride : target.getColorTextureView();
        var depth = RenderSystem.outputDepthTextureOverride != null ? RenderSystem.outputDepthTextureOverride : target.getDepthTextureView();
        var indices = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
        var indexBuffer = indices.getBuffer(6);
        var pass = RenderSystem.getDevice().createCommandEncoder()
                .createRenderPass(() -> "mmclutils-effects", color, Optional.empty(), depth, OptionalDouble.empty());
        RenderSystem.bindDefaultUniforms(pass);
        pass.setIndexBuffer(indexBuffer, indices.type());
        return pass;
    }

    static void bind(RenderPass pass, RenderPipeline pipeline, Identifier textureId, GpuBufferSlice transform) {
        var texture = Minecraft.getInstance().getTextureManager().getTexture(textureId);
        pass.setPipeline(pipeline);
        pass.setUniform("DynamicTransforms", transform);
        pass.bindTexture("Sampler0", texture.getTextureView(), texture.getSampler());
    }

    static void ensureTextures() {
        if (texturesReady) return;
        int size = 16;
        var glow = new NativeImage(size, size, false);
        var mote = new NativeImage(size, size, false);
        float center = (size - 1) / 2f;
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                float dx = (x - center) / (size / 2f);
                float dy = (y - center) / (size / 2f);
                float fade = Math.max(0, 1 - (float) Math.sqrt(dx * dx + dy * dy));
                int alpha = Math.round((float) Math.ceil(fade * fade * 5) * 51);
                glow.setPixel(x, y, alpha << 24 | 0xFFFFFF);
                mote.setPixel(x, y, alpha * 0x01010101);
            }
        }
        var white = new NativeImage(1, 1, false);
        white.setPixel(0, 0, -1);
        var textures = Minecraft.getInstance().getTextureManager();
        textures.register(GLOW_TEXTURE, new DynamicTexture(GLOW_TEXTURE::toString, glow));
        textures.register(MOTE_TEXTURE, new DynamicTexture(MOTE_TEXTURE::toString, mote));
        textures.register(WHITE_TEXTURE, new DynamicTexture(WHITE_TEXTURE::toString, white));
        texturesReady = true;
    }

    static void releaseTextures() {
        if (!texturesReady) return;
        var textures = Minecraft.getInstance().getTextureManager();
        textures.release(GLOW_TEXTURE);
        textures.release(WHITE_TEXTURE);
        textures.release(MOTE_TEXTURE);
        texturesReady = false;
    }
}
