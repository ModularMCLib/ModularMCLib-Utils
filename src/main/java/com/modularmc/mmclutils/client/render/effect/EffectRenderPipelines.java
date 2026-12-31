package com.modularmc.mmclutils.client.render.effect;

import com.modularmc.mmclutils.ModularMCLibUtils;
import com.modularmc.mmclutils.client.texture.ImageTextures;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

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
    private static @Nullable ImageTextures textures;

    private EffectRenderPipelines() {}

    static void init(RegisterRenderPipelinesEvent event) {
        for (RenderPipeline pipeline : new RenderPipeline[] { VOXEL, GLOW, HIGHLIGHT, GLOW_THROUGH, ATLAS, ATLAS_THROUGH }) {
            event.registerStaticPipeline(pipeline, RenderPassLayouts.COLOR_DEPTH);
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
        for (var pipeline : pipelines) {
            if (RenderSystem.getCompiledPipelineNullable(pipeline, RenderPassLayouts.COLOR_DEPTH.subpass(0)) == null) return false;
        }
        return true;
    }

    private static RenderPipeline.Builder pipeline(String path, @Nullable BlendFunction blend, boolean writeDepth, boolean throughWalls) {
        return RenderPipeline.builder(RenderPipelines.GLOBALS_SNIPPET)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withLocation(ModularMCLibUtils.id("pipeline/effect/" + path))
                .withFragmentShader("core/position_tex_color")
                .withBindGroupLayout(BindGroupLayouts.SAMPLER0)
                .withCull(false)
                .withDepthStencilState(throughWalls ? Optional.empty() : Optional.of(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, writeDepth)))
                .withColorTargetState(blend == null ? ColorTargetState.DEFAULT : new ColorTargetState(blend))
                .withPrimitiveTopology(PrimitiveTopology.QUADS);
    }

    static void bind(RenderPass pass, RenderPipeline pipeline, Identifier textureId, GpuBufferSlice transform) {
        var texture = Minecraft.getInstance().getTextureManager().getTexture(textureId);
        pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
        pass.setUniform("DynamicTransforms", transform);
        pass.setUniform("Sampler0", texture.textureView(), texture.sampler());
    }

    static void ensureTextures() {
        if (textures != null) return;
        int size = 16;
        var cache = new ImageTextures(Minecraft.getInstance().getTextureManager(), 3);
        try (var glow = new NativeImage(size, size, false);
                var mote = new NativeImage(size, size, false);
                var white = new NativeImage(1, 1, false)) {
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
            white.setPixel(0, 0, -1);
            cache.upload(GLOW_TEXTURE, glow);
            cache.upload(MOTE_TEXTURE, mote);
            cache.upload(WHITE_TEXTURE, white);
        } catch (RuntimeException | Error failure) {
            cache.close();
            throw failure;
        }
        textures = cache;
    }

    static void releaseTextures() {
        if (textures == null) return;
        textures.close();
        textures = null;
    }
}
