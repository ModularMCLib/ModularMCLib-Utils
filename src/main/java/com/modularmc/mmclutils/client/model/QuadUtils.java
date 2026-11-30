package com.modularmc.mmclutils.client.model;

import com.modularmc.mmclutils.client.model.QuadView.MaterialInfo;
import com.modularmc.mmclutils.client.texture.SpriteLookup;
import com.modularmc.mmclutils.utils.ColorUtils;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockElementFace;
import net.minecraft.client.renderer.block.model.BlockFaceUV;
import net.minecraft.client.renderer.block.model.FaceBakery;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.core.Direction;
import net.minecraft.util.FastColor.ARGB32;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.ExtraFaceData;
import net.neoforged.neoforge.client.model.IQuadTransformer;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectImmutableList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import org.apache.commons.lang3.mutable.MutableObject;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/** 构造和变换原版四边形，处理顶点法线、光照方向、颜色插值和图集 UV。 */
public final class QuadUtils {

    private static final FaceBakery FACE_BAKERY = new FaceBakery();
    private static final float BLOCK_MODEL_SCALE = 16.0f;

    private QuadUtils() {}

    /** 使用当前材质生成拥有独立顶点数据的原版烘焙面。 */
    public static BakedQuad bakeQuad(QuadView quad) {
        MaterialInfo material = quad.material();
        return bakeQuad(quad, material, material.sprite());
    }

    /** 使用指定贴图生成烘焙面，保留顶点的图集 UV 和原有材质的其余属性。 */
    public static BakedQuad bakeQuad(QuadView quad, TextureAtlasSprite sprite) {
        return bakeQuad(quad, quad.material(), sprite);
    }

    /** 根据顶点的图集 UV 反查方块贴图并烘焙。调用时须已完成方块图集上传。 */
    public static BakedQuad bakeBlockQuad(QuadView quad) {
        return bakeQuad(quad, SpriteLookup.blockAtlas().find(quad));
    }

    private static BakedQuad bakeQuad(QuadView quad, MaterialInfo material, TextureAtlasSprite sprite) {
        int[] data = new int[QuadView.VERTEX_COUNT * IQuadTransformer.STRIDE];
        for (int vertex = 0; vertex < QuadView.VERTEX_COUNT; vertex++) {
            int offset = vertex * IQuadTransformer.STRIDE;
            Vector3fc position = quad.position(vertex);
            long uv = quad.packedUv(vertex);
            data[offset + IQuadTransformer.POSITION] = Float.floatToRawIntBits(position.x());
            data[offset + IQuadTransformer.POSITION + 1] = Float.floatToRawIntBits(position.y());
            data[offset + IQuadTransformer.POSITION + 2] = Float.floatToRawIntBits(position.z());
            data[offset + IQuadTransformer.UV0] = (int) (uv >>> 32);
            data[offset + IQuadTransformer.UV0 + 1] = (int) uv;
            data[offset + IQuadTransformer.COLOR] = ColorUtils.swapRedBlue(quad.color(vertex));
            data[offset + IQuadTransformer.UV2] = quad.packedLight(vertex);
            data[offset + IQuadTransformer.NORMAL] = quad.packedNormal(vertex);
        }
        return new BakedQuad(data, material.tintIndex(), quad.lightFace(), sprite, material.shade(), material.ambientOcclusion());
    }

    /**
     * 用同一图集索引为一批四边形定位贴图，再按遍历顺序烘焙。quadCount 用于预分配结果空间。
     * forEachQuad 须在当前线程完成遍历，可复用视图。bakeQuad 须在回调内完成读取并返回独立的烘焙面。
     */
    public static <Q extends QuadUvView> ObjectList<BakedQuad> bakeQuads(SpriteLookup lookup, int quadCount,
                                                                         Consumer<Consumer<Q>> forEachQuad,
                                                                         BiFunction<Q, TextureAtlasSprite, BakedQuad> bakeQuad) {
        var output = new ObjectArrayList<BakedQuad>(quadCount);
        forEachQuad.accept(quad -> output.add(bakeQuad.apply(quad, lookup.find(quad))));
        return output;
    }

    /** 逐面应用变换，收集通过变换的烘焙面。变换收到可复用编辑器，应在返回前完成修改。 */
    public static ObjectList<Face> transform(Iterable<Face> source, QuadTransforms.Transform transform) {
        var output = new ObjectArrayList<Face>();
        MutableQuadView editor = null;
        for (Face face : source) {
            QuadView view = QuadView.of(face.quad(), face.cullFace());
            if (editor == null) editor = new MutableQuadView(view);
            else editor.copyFrom(view);
            if (transform.apply(editor)) output.add(new Face(editor.bake(), editor.cullFace()));
        }
        return new ObjectImmutableList<>(output);
    }

    /** 取出同一剔除分组的烘焙面。空值选择无需邻面剔除的分组。 */
    public static ObjectList<BakedQuad> forFace(Iterable<Face> source, @Nullable Direction cullFace) {
        var output = new ObjectArrayList<BakedQuad>();
        for (Face face : source) {
            if (face.cullFace() == cullFace) output.add(face.quad());
        }
        return new ObjectImmutableList<>(output);
    }

    /** 将烘焙面按剔除方向收集为可交给原版模型的四边形集合。各组内保持输入顺序。 */
    public static QuadCollection collect(Iterable<Face> faces) {
        return new QuadCollection(faces);
    }

    /** 以方块单位构造盒子一面。盒子内侧的面不参与邻方块剔除。 */
    public static Face boxFace(AABB box, Direction face, MaterialInfo material) {
        var quad = new MutableQuadView(material).lightFace(face);
        float x0 = (float) box.minX, y0 = (float) box.minY, z0 = (float) box.minZ;
        float x1 = (float) box.maxX, y1 = (float) box.maxY, z1 = (float) box.maxZ;
        boolean onEdge = switch (face) {
            case DOWN -> {
                quad.position(0, x0, y0, z0).position(1, x1, y0, z0).position(2, x1, y0, z1).position(3, x0, y0, z1);
                yield y0 == 0;
            }
            case UP -> {
                quad.position(0, x0, y1, z1).position(1, x1, y1, z1).position(2, x1, y1, z0).position(3, x0, y1, z0);
                yield y1 == 1;
            }
            case NORTH -> {
                quad.position(0, x1, y0, z0).position(1, x0, y0, z0).position(2, x0, y1, z0).position(3, x1, y1, z0);
                yield z0 == 0;
            }
            case SOUTH -> {
                quad.position(0, x0, y0, z1).position(1, x1, y0, z1).position(2, x1, y1, z1).position(3, x0, y1, z1);
                yield z1 == 1;
            }
            case WEST -> {
                quad.position(0, x0, y0, z0).position(1, x0, y0, z1).position(2, x0, y1, z1).position(3, x0, y1, z0);
                yield x0 == 0;
            }
            case EAST -> {
                quad.position(0, x1, y0, z1).position(1, x1, y0, z0).position(2, x1, y1, z0).position(3, x1, y1, z1);
                yield x1 == 1;
            }
        };
        bake(lockToFace(quad, face), material.sprite());
        return new Face(quad.bake(), onEdge ? face : null);
    }

    /**
     * 烘焙给定方向的盒面。包围盒使用方块单位，整张贴图映射到该面，原版烘焙器应用模型变换和 UV 锁定。
     * 开启剔除时，剔除方向随模型变换旋转。
     *
     * @throws IllegalArgumentException 自发光等级不在 0 到 15 内
     */
    public static Face boxFace(AABB box, Direction face, MaterialInfo material, ModelState modelState,
                               int emissivity, boolean cull) {
        if (emissivity < 0 || emissivity > 15) {
            throw new IllegalArgumentException("自发光等级必须在 0 到 15 之间");
        }
        var from = new Vector3f((float) box.minX, (float) box.minY, (float) box.minZ).mul(BLOCK_MODEL_SCALE);
        var to = new Vector3f((float) box.maxX, (float) box.maxY, (float) box.maxZ).mul(BLOCK_MODEL_SCALE);
        var uv = new BlockFaceUV(new float[] { 0, 0, BLOCK_MODEL_SCALE, BLOCK_MODEL_SCALE }, 0);
        var data = new ExtraFaceData(-1, emissivity, emissivity, material.ambientOcclusion());
        var element = new BlockElementFace(cull ? face : null, material.tintIndex(), "", uv, data, new MutableObject<>());
        BakedQuad quad = FACE_BAKERY.bakeQuad(from, to, element, material.sprite(), face, modelState, null, material.shade());
        Direction cullFace = cull ? Direction.rotate(modelState.getRotation().getMatrix(), face) : null;
        return new Face(quad, cullFace);
    }

    /** 用指定材质生成包围盒的六个烘焙面。 */
    public static ObjectList<Face> box(AABB bounds, MaterialInfo material) {
        var faces = new ObjectArrayList<Face>(6);
        for (Direction direction : Direction.values()) faces.add(boxFace(bounds, direction, material));
        return new ObjectImmutableList<>(faces);
    }

    /** 烘焙四边形及其剔除分组。空方向表示通用面。 */
    public record Face(BakedQuad quad, @Nullable Direction cullFace) {}

    /** 使用单个可写视图收集四边形。构建过程由同一线程操作，烘焙后的顶点与编辑器独立。 */
    public static final class Builder {

        private final MutableQuadView editor;
        private final ObjectList<Face> faces = new ObjectArrayList<>();

        /** 创建构建器并指定首个面的材质。 */
        public Builder(MaterialInfo material) {
            editor = new MutableQuadView(material);
        }

        /** 返回当前可写视图，调用 {@link #emit()} 后可继续构造下一面。 */
        public MutableQuadView editor() {
            return editor;
        }

        /** 清空视图并为下一面指定材质。 */
        public MutableQuadView begin(MaterialInfo material) {
            return editor.clear(material);
        }

        /** 从源面复制顶点、材质和剔除方向，返回当前可写视图。 */
        public MutableQuadView begin(QuadView source) {
            return editor.copyFrom(source);
        }

        /** 烘焙当前视图并追加到相应剔除组。 */
        public Builder emit() {
            faces.add(new Face(editor.bake(), editor.cullFace()));
            return this;
        }

        /** 追加已经烘焙的面，保留剔除分组。 */
        public Builder add(Face face) {
            faces.add(face);
            return this;
        }

        /** 返回已提交的原版四边形集合。当前视图须先经 {@link #emit()} 提交。 */
        public QuadCollection build() {
            return collect(faces);
        }
    }

    /** 按相邻面遮挡方向索引的不可变四边形列表。 */
    public static final class QuadCollection {

        private final ObjectList<BakedQuad> unculled;
        private final EnumMap<Direction, ObjectList<BakedQuad>> culled = new EnumMap<>(Direction.class);

        private QuadCollection(Iterable<Face> faces) {
            var unculled = new ObjectArrayList<BakedQuad>();
            for (Face face : faces) {
                Direction direction = face.cullFace();
                if (direction == null) unculled.add(face.quad());
                else culled.computeIfAbsent(direction, ignored -> new ObjectArrayList<>()).add(face.quad());
            }
            this.unculled = new ObjectImmutableList<>(unculled);
            culled.replaceAll((direction, group) -> new ObjectImmutableList<>(group));
        }

        /** 返回指定方向的剔除组。空值选择通用面。 */
        public ObjectList<BakedQuad> getQuads(@Nullable Direction direction) {
            return direction == null ? unculled : culled.getOrDefault(direction, ObjectList.of());
        }
    }

    static int packNormal(Vector3fc normal) {
        return normalByte(normal.x()) | normalByte(normal.y()) << 8 | normalByte(normal.z()) << 16;
    }

    private static int normalByte(float value) {
        return Math.round(Math.clamp(value, -1, 1) * 127) & 255;
    }

    static void unpackNormal(int packed, Vector3f output) {
        output.set((byte) packed / 127f, (byte) (packed >>> 8) / 127f, (byte) (packed >>> 16) / 127f);
    }

    /** 将顶点法线写入调用方的向量。缺少独立法线时使用光照朝向。 */
    public static Vector3f vertexNormal(QuadView quad, int vertex, Vector3f output) {
        int packed = quad.packedNormal(vertex);
        if (packed != 0) {
            unpackNormal(packed, output);
            return output;
        }
        Direction face = quad.lightFace();
        return output.set(face.getStepX(), face.getStepY(), face.getStepZ());
    }

    /** 按顶点顺序计算面法线。退化的面返回零向量。 */
    public static Vector3f normal(QuadView quad, Vector3f result) {
        Vector3fc a = quad.position(0), b = quad.position(1), c = quad.position(2), d = quad.position(3);
        float x = d.x() - b.x(), y = d.y() - b.y(), z = d.z() - b.z();
        result.set(c).sub(a).cross(x, y, z);
        return result.lengthSquared() == 0 ? result : result.normalize();
    }

    /** 按单位法线的主要分量选择用于光照的原版方向。 */
    public static Direction lightFace(Vector3fc normal) {
        float x = Math.abs(normal.x()), y = Math.abs(normal.y()), z = Math.abs(normal.z());
        if (x > y && x >= z) return normal.x() > 0 ? Direction.EAST : Direction.WEST;
        if (z > y) return normal.z() > 0 ? Direction.SOUTH : Direction.NORTH;
        return normal.y() < 0 ? Direction.DOWN : Direction.UP;
    }

    /** 判断四个顶点是否落在垂直于指定轴的同一平面内。 */
    public static boolean isParallel(QuadView quad, Direction.Axis axis, float tolerance) {
        Vector3fc first = quad.position(0);
        double coordinate = axis.choose(first.x(), first.y(), first.z());
        for (int i = 1; i < QuadView.VERTEX_COUNT; i++) {
            Vector3fc point = quad.position(i);
            if (Math.abs(axis.choose(point.x(), point.y(), point.z()) - coordinate) > tolerance) return false;
        }
        return true;
    }

    /** 以源四边形的两个三角形插值颜色、UV 和显式顶点法线。两视图须来自同一平面且相互独立。 */
    public static void interpolate(QuadView source, MutableQuadView target, Direction.Axis droppedAxis) {
        int x = droppedAxis == Direction.Axis.X ? 1 : 0;
        int y = droppedAxis == Direction.Axis.Z ? 1 : 2;
        Vector3f normal = source.hasVertexNormals() ? new Vector3f() : null;
        for (int i = 0; i < QuadView.VERTEX_COUNT; i++) {
            Vector3fc point = target.position(i);
            if (!sample(source, target, i, point.get(x), point.get(y), x, y, 1, 2, false, normal)) {
                sample(source, target, i, point.get(x), point.get(y), x, y, 2, 3, true, normal);
            }
        }
    }

    private static boolean sample(QuadView source, MutableQuadView target, int index, float px, float py,
                                  int axisX, int axisY, int b, int c, boolean extend, @Nullable Vector3f normal) {
        Vector3fc origin = source.position(0), v1 = source.position(b), v2 = source.position(c);
        float x1 = v1.get(axisX) - origin.get(axisX), y1 = v1.get(axisY) - origin.get(axisY);
        float x2 = v2.get(axisX) - origin.get(axisX), y2 = v2.get(axisY) - origin.get(axisY);
        float x = px - origin.get(axisX), y = py - origin.get(axisY);
        float area = x1 * y2 - y1 * x2;
        if (area == 0) return false;
        float w1 = (x * y2 - y * x2) / area, w2 = (x1 * y - y1 * x) / area;
        float w0 = 1 - w1 - w2;
        if (!extend && Math.min(w0, Math.min(w1, w2)) < -0.00001f) return false;
        target.uv(index, w0 * source.u(0) + w1 * source.u(b) + w2 * source.u(c),
                w0 * source.v(0) + w1 * source.v(b) + w2 * source.v(c));
        int aColor = source.color(0), bColor = source.color(b), cColor = source.color(c);
        target.color(index, ARGB32.color(channel(aColor, bColor, cColor, 24, w0, w1, w2),
                channel(aColor, bColor, cColor, 16, w0, w1, w2), channel(aColor, bColor, cColor, 8, w0, w1, w2),
                channel(aColor, bColor, cColor, 0, w0, w1, w2)));
        int aLight = source.packedLight(0), bLight = source.packedLight(b), cLight = source.packedLight(c);
        target.packedLight(index, channel(aLight, bLight, cLight, 0, w0, w1, w2) |
                channel(aLight, bLight, cLight, 16, w0, w1, w2) << 16);
        if (normal != null) {
            vertexNormal(source, 0, normal).mul(w0);
            float nx = normal.x, ny = normal.y, nz = normal.z;
            vertexNormal(source, b, normal).mul(w1).add(nx, ny, nz);
            nx = normal.x;
            ny = normal.y;
            nz = normal.z;
            vertexNormal(source, c, normal).mul(w2).add(nx, ny, nz);
            if (normal.lengthSquared() == 0) target.packedNormal(index, 0);
            else target.normal(index, normal.normalize());
        }
        return true;
    }

    private static int channel(int a, int b, int c, int shift, float w0, float w1, float w2) {
        return Math.clamp(Math.round(w0 * (a >>> shift & 255) + w1 * (b >>> shift & 255) + w2 * (c >>> shift & 255)), 0, 255);
    }

    /** 将图集横坐标转换到贴图以零至一表示的局部坐标。 */
    public static float localU(TextureAtlasSprite sprite, float atlasU) {
        return (atlasU - sprite.getU0()) / (sprite.getU1() - sprite.getU0());
    }

    /** 将图集纵坐标转换到贴图以零至一表示的局部坐标。 */
    public static float localV(TextureAtlasSprite sprite, float atlasV) {
        return (atlasV - sprite.getV0()) / (sprite.getV1() - sprite.getV0());
    }

    /** 将面上的精灵局部 UV 原地换算为图集 UV。 */
    public static MutableQuadView bake(MutableQuadView quad, TextureAtlasSprite sprite) {
        for (int vertex = 0; vertex < QuadView.VERTEX_COUNT; vertex++) {
            quad.uv(vertex, sprite.getU(quad.u(vertex)), sprite.getV(quad.v(vertex)));
        }
        return quad;
    }

    /** 将面上的图集 UV 原地换算为指定精灵的局部 UV。 */
    public static MutableQuadView unbake(MutableQuadView quad, TextureAtlasSprite sprite) {
        for (int vertex = 0; vertex < QuadView.VERTEX_COUNT; vertex++) {
            quad.uv(vertex, localU(sprite, quad.u(vertex)), localV(sprite, quad.v(vertex)));
        }
        return quad;
    }

    /** 替换材质并将旧图集 UV 重映射到新精灵，保留 UV 在精灵内的位置。 */
    public static MutableQuadView replace(MutableQuadView quad, MaterialInfo material) {
        return bake(unbake(quad, quad.material().sprite()), material.sprite()).material(material);
    }

    /** 在局部 UV 中顺时针旋转四分之一圈的整数倍，再按需要翻转横轴和纵轴。 */
    public static MutableQuadView transform(MutableQuadView quad, int turns, boolean flipU, boolean flipV) {
        return transform(quad, turns, flipU, flipV, false);
    }

    /** 撤销使用同样参数的 UV 变换，翻转与旋转按逆序应用。 */
    public static MutableQuadView inverse(MutableQuadView quad, int turns, boolean flipU, boolean flipV) {
        return transform(quad, -turns, flipU, flipV, true);
    }

    private static MutableQuadView transform(MutableQuadView quad, int turns, boolean flipU, boolean flipV, boolean inverse) {
        for (int vertex = 0; vertex < QuadView.VERTEX_COUNT; vertex++) {
            float u = quad.u(vertex), v = quad.v(vertex);
            if (inverse && flipU) u = 1 - u;
            if (inverse && flipV) v = 1 - v;
            float x = u, y = v;
            switch (turns & 3) {
                case 1 -> {
                    x = 1 - v;
                    y = u;
                }
                case 2 -> {
                    x = 1 - u;
                    y = 1 - v;
                }
                case 3 -> {
                    x = v;
                    y = 1 - u;
                }
            }
            quad.uv(vertex, !inverse && flipU ? 1 - x : x, !inverse && flipV ? 1 - y : y);
        }
        return quad;
    }

    /** 根据相对于方块原点的位置生成指定方向的局部 UV。 */
    public static MutableQuadView lockToFace(MutableQuadView quad, Direction face) {
        for (int vertex = 0; vertex < QuadView.VERTEX_COUNT; vertex++) {
            Vector3fc pos = quad.position(vertex);
            switch (face) {
                case DOWN -> quad.uv(vertex, pos.x(), 1 - pos.z());
                case UP -> quad.uv(vertex, pos.x(), pos.z());
                case NORTH -> quad.uv(vertex, 1 - pos.x(), 1 - pos.y());
                case SOUTH -> quad.uv(vertex, pos.x(), 1 - pos.y());
                case WEST -> quad.uv(vertex, pos.z(), 1 - pos.y());
                case EAST -> quad.uv(vertex, 1 - pos.z(), 1 - pos.y());
            }
        }
        return quad;
    }
}
