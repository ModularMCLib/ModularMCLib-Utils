package com.modularmc.mmclutils.utils;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.ObjectList;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.RandomAccess;
import java.util.function.Function;

/**
 * 把带坐标的对象排成原版逐格遍历的顺序，用索引替代逐格扫描时保持"先找到谁"的结果不变。功能：
 * <ul>
 * <li>{@link #betweenClosed}/{@link #sortBetweenClosed}：{@code BlockPos.betweenClosed} 的顺序，x 最快、其次 y、z 最慢，都从小到大</li>
 * <li>{@link #withinManhattan}/{@link #sortWithinManhattan}：{@code BlockPos.withinManhattan} 的顺序，先按到中心的曼哈顿距离，
 * 再按 x、y 从小到大，z 偏移为正的排在为负的前面</li>
 * <li>{@link #sortWithinManhattan} 在条目不超过 2^20 个且坐标都在中心 ±63 格内时用打包长整数排序，不比较对象；
 * {@link #sortBetweenClosed} 在条目不超过 2^20 个且三轴跨度合计不超过 43 位时同样打包排序；其余情况退回比较器</li>
 * <li>排序稳定性：坐标相同的条目保持原有相对顺序</li>
 * </ul>
 */
public final class BlockPosUtils {

    private BlockPosUtils() {}

    /** 按原版闭合区间的遍历顺序比较元素坐标。 */
    public static <T> Comparator<T> betweenClosed(Function<? super T, ? extends BlockPos> pos) {
        return (a, b) -> {
            BlockPos pa = pos.apply(a), pb = pos.apply(b);
            int c = Integer.compare(pa.getZ(), pb.getZ());
            if (c != 0) return c;
            c = Integer.compare(pa.getY(), pb.getY());
            if (c != 0) return c;
            return Integer.compare(pa.getX(), pb.getX());
        };
    }

    /** 原地稳定排序。排序期间坐标提取函数应对同一个元素返回相同坐标。 */
    public static <T> void sortBetweenClosed(List<T> list, Function<? super T, ? extends BlockPos> pos) {
        int n = list.size();
        if (n < 2) return;
        if (!(list instanceof RandomAccess) || n > (1 << 20) || !sortClosedPacked(list, pos)) list.sort(betweenClosed(pos));
    }

    @SuppressWarnings("unchecked")
    private static <T> boolean sortClosedPacked(List<T> list, Function<? super T, ? extends BlockPos> pos) {
        int n = list.size();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (T t : list) {
            BlockPos p = pos.apply(t);
            minX = Math.min(minX, p.getX());
            minY = Math.min(minY, p.getY());
            minZ = Math.min(minZ, p.getZ());
            maxX = Math.max(maxX, p.getX());
            maxY = Math.max(maxY, p.getY());
            maxZ = Math.max(maxZ, p.getZ());
        }
        int bx = bits((long) maxX - minX), by = bits((long) maxY - minY), bz = bits((long) maxZ - minZ);
        if (bx + by + bz > 43) return false;
        long[] keys = new long[n];
        for (int i = 0; i < n; i++) {
            BlockPos p = pos.apply(list.get(i));
            long k = (((long) p.getZ() - minZ) << (by + bx)) | (((long) p.getY() - minY) << bx) | ((long) p.getX() - minX);
            keys[i] = k << 20 | i;
        }
        Arrays.sort(keys);
        Object[] items = list.toArray();
        for (int i = 0; i < n; i++) {
            list.set(i, (T) items[(int) (keys[i] & 0xFFFFF)]);
        }
        return true;
    }

    private static int bits(long span) {
        return 64 - Long.numberOfLeadingZeros(span);
    }

    /** 按相对中心坐标的曼哈顿距离及原版遍历顺序比较元素。 */
    public static <T> Comparator<T> withinManhattan(BlockPos center, Function<? super T, ? extends BlockPos> pos) {
        long cx = center.getX(), cy = center.getY(), cz = center.getZ();
        return (a, b) -> {
            BlockPos pa = pos.apply(a), pb = pos.apply(b);
            long ax = pa.getX() - cx, ay = pa.getY() - cy, az = pa.getZ() - cz;
            long bx = pb.getX() - cx, by = pb.getY() - cy, bz = pb.getZ() - cz;
            int c = Long.compare(Math.abs(ax) + Math.abs(ay) + Math.abs(az), Math.abs(bx) + Math.abs(by) + Math.abs(bz));
            if (c != 0) return c;
            c = Long.compare(ax, bx);
            if (c != 0) return c;
            c = Long.compare(ay, by);
            if (c != 0) return c;
            return Long.compare(bz, az);
        };
    }

    /** 以指定坐标为中心原地稳定排序，使元素顺序与原版曼哈顿遍历一致。 */
    public static <T> void sortWithinManhattan(List<T> list, BlockPos center, Function<? super T, ? extends BlockPos> pos) {
        int n = list.size();
        if (n < 2) return;
        if (list instanceof RandomAccess && n <= (1 << 20) && withinPackedRange(list, center, pos)) {
            sortPacked(list, center, pos);
        } else {
            list.sort(withinManhattan(center, pos));
        }
    }

    private static <T> boolean withinPackedRange(List<T> list, BlockPos center, Function<? super T, ? extends BlockPos> pos) {
        int cx = center.getX(), cy = center.getY(), cz = center.getZ();
        for (T t : list) {
            BlockPos p = pos.apply(t);
            if (Math.abs((long) p.getX() - cx) > 63 || Math.abs((long) p.getY() - cy) > 63 || Math.abs((long) p.getZ() - cz) > 63) {
                return false;
            }
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    private static <T> void sortPacked(List<T> list, BlockPos center, Function<? super T, ? extends BlockPos> pos) {
        int n = list.size();
        int cx = center.getX(), cy = center.getY(), cz = center.getZ();
        long[] keys = new long[n];
        for (int i = 0; i < n; i++) {
            BlockPos p = pos.apply(list.get(i));
            int dx = p.getX() - cx, dy = p.getY() - cy, dz = p.getZ() - cz;
            long d = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
            keys[i] = d << 41 | (long) (dx + 64) << 34 | (long) (dy + 64) << 27 | (long) (64 - dz) << 20 | i;
        }
        Arrays.sort(keys);
        Object[] items = list.toArray();
        for (int i = 0; i < n; i++) {
            list.set(i, (T) items[(int) (keys[i] & 0xFFFFF)]);
        }
    }

    /** 计算两个打包坐标的平方距离，中间乘积使用 long。 */
    public static long distanceSquared(long first, long second) {
        long dx = BlockPos.getX(first) - BlockPos.getX(second);
        long dy = BlockPos.getY(first) - BlockPos.getY(second);
        long dz = BlockPos.getZ(first) - BlockPos.getZ(second);
        return dx * dx + dy * dy + dz * dz;
    }

    /** 返回两个打包方块坐标之间的欧氏距离，单位为方块。 */
    public static double distance(long first, long second) {
        return Math.sqrt(distanceSquared(first, second));
    }

    /** 按 {@link ChunkPos#asLong(BlockPos)} 分组，保留每组内的坐标和值。 */
    public static <T> Long2ObjectMap<Object2ObjectMap<BlockPos, T>> groupByChunks(Object2ObjectMap<BlockPos, T> positions) {
        var chunks = new Long2ObjectOpenHashMap<Object2ObjectMap<BlockPos, T>>();
        var entries = Object2ObjectMaps.fastIterator(positions);
        while (entries.hasNext()) {
            var entry = entries.next();
            BlockPos pos = entry.getKey();
            chunks.computeIfAbsent(ChunkPos.asLong(pos), chunk -> new Object2ObjectOpenHashMap<>())
                    .putIfAbsent(pos, entry.getValue());
        }
        return chunks;
    }

    /** 按 {@link ChunkPos#asLong(BlockPos)} 分组，保留每组内的输入顺序和重复坐标。 */
    public static Long2ObjectMap<ObjectList<BlockPos>> groupByChunks(ObjectCollection<? extends BlockPos> positions) {
        var chunks = new Long2ObjectOpenHashMap<ObjectList<BlockPos>>();
        for (BlockPos pos : positions) {
            chunks.computeIfAbsent(ChunkPos.asLong(pos), chunk -> new ObjectArrayList<>()).add(pos);
        }
        return chunks;
    }

    /** 收集坐标所在区块的打包值，每个区块只出现一次。 */
    public static LongSet getChunks(ObjectCollection<? extends BlockPos> positions) {
        var chunks = new LongOpenHashSet();
        for (BlockPos pos : positions) chunks.add(ChunkPos.asLong(pos));
        return chunks;
    }

    /** 用维度标识和原版打包坐标构建全局位置。坐标为零时表示该维度的原点。 */
    public static GlobalPos globalPos(ResourceLocation dimension, long packedPos) {
        return GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension), BlockPos.of(packedPos));
    }
}
