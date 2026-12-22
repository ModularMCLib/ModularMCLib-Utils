package com.modularmc.mmclutils.api.data.bytes;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Decoder;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.Encoder;
import com.mojang.serialization.Lifecycle;
import com.mojang.serialization.ListBuilder;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import it.unimi.dsi.fastutil.objects.ObjectLists;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

/**
 * 将普通 DFU 编解码器使用的值直接写成二进制。
 * 值保留数字类型、集合顺序以及空值、空映射和空列表的区别。
 * 实例及生成的值可以跨线程共享。每个构建器应由发起构建的线程独占。
 */
@NullMarked
public final class ByteOps implements DynamicOps<ByteOps.Value> {

    public static final ByteOps INSTANCE = new ByteOps();

    private static final MapValue EMPTY_MAP = new MapValue(Object2ObjectMaps.emptyMap());
    private static final ListValue EMPTY_LIST = new ListValue(ObjectLists.emptyList());

    private ByteOps() {}

    /**
     * 将编码器生成的值写成一份二进制数据。
     * 需要注册表上下文时，可用包装本实例的 Ops 运行编码器，再调用 {@link #write(Value)}。
     */
    public <A> DataResult<byte[]> encode(Encoder<A> encoder, A input) {
        return encoder.encodeStart(this, input).flatMap(this::write);
    }

    /**
     * 读取一份二进制数据并交给解码器。
     * 需要注册表上下文时，可用 {@link #read(byte[])} 读取值，再交给上下文中的解码器。
     */
    public <A> DataResult<A> decode(Decoder<A> decoder, byte[] input) {
        return read(input).flatMap(value -> decoder.parse(this, value));
    }

    /**
     * 写入带格式版本的单个值。输出最多为 8 MiB，根值的深度为 0，最大深度为 128。
     * 容量、深度或文本编码超出格式约束时返回错误。
     */
    public DataResult<byte[]> write(Value value) {
        return ByteFormat.write(value);
    }

    /**
     * 读取一份完整数据。输入字节仅在调用期间读取，返回值独立持有数据。
     * 格式错误、截断、重复映射键和尾随字节均会返回错误。
     */
    public DataResult<Value> read(byte[] input) {
        return ByteFormat.read(input);
    }

    @Override
    public Value empty() {
        return Literal.EMPTY;
    }

    @Override
    public Value emptyMap() {
        return EMPTY_MAP;
    }

    @Override
    public Value emptyList() {
        return EMPTY_LIST;
    }

    @Override
    public <U> U convertTo(DynamicOps<U> outOps, Value input) {
        if (outOps == this) {
            // 目标与当前 Ops 相同，可以直接复用不可变值。
            @SuppressWarnings("unchecked")
            U unchanged = (U) input;
            return unchanged;
        }
        return switch (input) {
            case Literal literal -> switch (literal) {
                case EMPTY -> outOps.empty();
                case FALSE -> outOps.createBoolean(false);
                case TRUE -> outOps.createBoolean(true);
            };
            case Numeric number -> switch (number.type()) {
                case BYTE -> outOps.createByte((byte) number.bits());
                case SHORT -> outOps.createShort((short) number.bits());
                case INT -> outOps.createInt((int) number.bits());
                case LONG -> outOps.createLong(number.bits());
                case FLOAT -> outOps.createFloat(Float.intBitsToFloat((int) number.bits()));
                case DOUBLE -> outOps.createDouble(Double.longBitsToDouble(number.bits()));
            };
            case Text text -> outOps.createString(text.value());
            case MapValue map -> convertMap(outOps, map);
            case ListValue list -> convertList(outOps, list);
            case ByteArray bytes -> outOps.createByteList(bytes.buffer());
            case IntArray ints -> outOps.createIntList(ints.values().intStream());
            case LongArray longs -> outOps.createLongList(longs.values().longStream());
        };
    }

    @Override
    public DataResult<Number> getNumberValue(Value input) {
        return switch (input) {
            case Numeric number -> DataResult.success(number.boxed());
            case Literal.FALSE -> DataResult.success((byte) 0);
            case Literal.TRUE -> DataResult.success((byte) 1);
            default -> DataResult.error(() -> "Expected a number");
        };
    }

    /**
     * 接受可用原始数值类型表示的六种 Java 包装类型。
     *
     * @throws IllegalArgumentException 输入为其他 Number 类型
     */
    @Override
    public Value createNumeric(Number input) {
        return switch (input) {
            case Byte value -> createByte(value);
            case Short value -> createShort(value);
            case Integer value -> createInt(value);
            case Long value -> createLong(value);
            case Float value -> createFloat(value);
            case Double value -> createDouble(value);
            default -> throw new IllegalArgumentException("Unsupported number type " + input.getClass().getName());
        };
    }

    @Override
    public Value createByte(byte value) {
        return new Numeric(NumberType.BYTE, value);
    }

    @Override
    public Value createShort(short value) {
        return new Numeric(NumberType.SHORT, value);
    }

    @Override
    public Value createInt(int value) {
        return new Numeric(NumberType.INT, value);
    }

    @Override
    public Value createLong(long value) {
        return new Numeric(NumberType.LONG, value);
    }

    @Override
    public Value createFloat(float value) {
        return new Numeric(NumberType.FLOAT, Float.floatToRawIntBits(value));
    }

    @Override
    public Value createDouble(double value) {
        return new Numeric(NumberType.DOUBLE, Double.doubleToRawLongBits(value));
    }

    @Override
    public DataResult<Boolean> getBooleanValue(Value input) {
        return switch (input) {
            case Literal.FALSE -> DataResult.success(false);
            case Literal.TRUE -> DataResult.success(true);
            default -> DynamicOps.super.getBooleanValue(input);
        };
    }

    @Override
    public Value createBoolean(boolean value) {
        return value ? Literal.TRUE : Literal.FALSE;
    }

    @Override
    public DataResult<String> getStringValue(Value input) {
        return input instanceof Text text ? DataResult.success(text.value()) : DataResult.error(() -> "Expected a string");
    }

    @Override
    public Value createString(String value) {
        return new Text(value);
    }

    @Override
    public DataResult<Value> mergeToList(Value prefix, Value value) {
        return mergeToList(prefix, ObjectLists.singleton(value));
    }

    @Override
    public DataResult<Value> mergeToList(Value prefix, List<Value> values) {
        if (prefix == Literal.EMPTY || prefix == EMPTY_LIST) {
            return DataResult.success(listValue(new ObjectArrayList<>(values)));
        }
        if (prefix instanceof ListValue list) {
            if (values.isEmpty()) return DataResult.success(list);
            var merged = new ObjectArrayList<Value>(list.values().size() + values.size());
            merged.addAll(list.values());
            merged.addAll(values);
            return DataResult.success(listValue(merged));
        }
        if (prefix instanceof ByteArray || prefix instanceof IntArray || prefix instanceof LongArray) {
            if (values.isEmpty()) return DataResult.success(prefix);
            var merged = new ObjectArrayList<Value>();
            getStream(prefix).getOrThrow().forEachOrdered(merged::add);
            merged.addAll(values);
            return DataResult.success(listValue(merged));
        }
        return DataResult.error(() -> "Cannot append elements to a non-list value", prefix);
    }

    @Override
    public DataResult<Value> mergeToMap(Value prefix, Value key, Value value) {
        if (prefix != Literal.EMPTY && !(prefix instanceof MapValue)) return invalidMapPrefix(prefix);
        var merged = copyMap(prefix, 1);
        merged.put(key, value);
        return DataResult.success(mapValue(merged));
    }

    @Override
    public DataResult<Value> mergeToMap(Value prefix, Map<Value, Value> values) {
        if (prefix != Literal.EMPTY && !(prefix instanceof MapValue)) return invalidMapPrefix(prefix);
        var merged = copyMap(prefix, values.size());
        merged.putAll(values);
        return DataResult.success(mapValue(merged));
    }

    @Override
    public DataResult<Value> mergeToMap(Value prefix, MapLike<Value> values) {
        if (values instanceof MapValue map) {
            if (prefix == Literal.EMPTY || prefix == EMPTY_MAP) return DataResult.success(map);
            return mergeToMap(prefix, map.values());
        }
        if (prefix != Literal.EMPTY && !(prefix instanceof MapValue)) return invalidMapPrefix(prefix);
        var merged = copyMap(prefix, 0);
        values.entries().sequential().forEachOrdered(pair -> merged.put(pair.getFirst(), pair.getSecond()));
        return DataResult.success(mapValue(merged));
    }

    @Override
    public DataResult<MapLike<Value>> getMap(Value input) {
        return input instanceof MapValue map ? DataResult.success(map) : DataResult.error(() -> "Expected a map");
    }

    @Override
    public DataResult<Stream<Pair<Value, Value>>> getMapValues(Value input) {
        return input instanceof MapValue map ? DataResult.success(map.entries()) : DataResult.error(() -> "Expected a map");
    }

    @Override
    public DataResult<Consumer<BiConsumer<Value, Value>>> getMapEntries(Value input) {
        if (!(input instanceof MapValue map)) return DataResult.error(() -> "Expected a map");
        return DataResult.success(consumer -> Object2ObjectMaps.fastForEach(map.values(),
                entry -> consumer.accept(entry.getKey(), entry.getValue())));
    }

    @Override
    public Value createMap(Stream<Pair<Value, Value>> values) {
        var entries = new Object2ObjectLinkedOpenHashMap<Value, Value>(4);
        values.sequential().forEachOrdered(pair -> entries.put(pair.getFirst(), pair.getSecond()));
        return mapValue(entries);
    }

    @Override
    public Value createMap(Map<Value, Value> values) {
        return values.isEmpty() ? EMPTY_MAP : mapValue(new Object2ObjectLinkedOpenHashMap<>(values));
    }

    @Override
    public DataResult<Stream<Value>> getStream(Value input) {
        return switch (input) {
            case ListValue list -> DataResult.success(list.values().stream());
            case ByteArray bytes -> DataResult.success(IntStream.range(0, bytes.values().size())
                    .mapToObj(index -> createByte(bytes.values().getByte(index))));
            case IntArray ints -> DataResult.success(ints.values().intStream().mapToObj(this::createInt));
            case LongArray longs -> DataResult.success(longs.values().longStream().mapToObj(this::createLong));
            default -> DataResult.error(() -> "Expected a list");
        };
    }

    @Override
    public DataResult<Consumer<Consumer<Value>>> getList(Value input) {
        return input instanceof ListValue list ? DataResult.success(list.values()::forEach) : DynamicOps.super.getList(input);
    }

    @Override
    public Value createList(Stream<Value> input) {
        var values = new ObjectArrayList<Value>();
        input.sequential().forEachOrdered(values::add);
        return listValue(values);
    }

    /** 原始字节数组以独立位置的只读缓冲区返回。 */
    @Override
    public DataResult<ByteBuffer> getByteBuffer(Value input) {
        return input instanceof ByteArray bytes ? DataResult.success(bytes.buffer()) : DynamicOps.super.getByteBuffer(input);
    }

    /** 按 DFU 的约定复制缓冲区的完整容量，保留原缓冲区的位置和界限。 */
    @Override
    public Value createByteList(ByteBuffer input) {
        var bytes = new byte[input.capacity()];
        input.duplicate().clear().get(bytes);
        return new ByteArray(ByteArrayList.wrap(bytes));
    }

    @Override
    public DataResult<IntStream> getIntStream(Value input) {
        return input instanceof IntArray ints ? DataResult.success(ints.values().intStream()) : DynamicOps.super.getIntStream(input);
    }

    @Override
    public Value createIntList(IntStream input) {
        return new IntArray(IntArrayList.wrap(input.toArray()));
    }

    @Override
    public DataResult<LongStream> getLongStream(Value input) {
        return input instanceof LongArray longs ? DataResult.success(longs.values().longStream()) : DynamicOps.super.getLongStream(input);
    }

    @Override
    public Value createLongList(LongStream input) {
        return new LongArray(LongArrayList.wrap(input.toArray()));
    }

    @Override
    public Value remove(Value input, String key) {
        if (!(input instanceof MapValue map)) return input;
        var text = new Text(key);
        if (!map.values().containsKey(text)) return input;
        var entries = new Object2ObjectLinkedOpenHashMap<>(map.values());
        entries.remove(text);
        return mapValue(entries);
    }

    @Override
    public ListBuilder<Value> listBuilder() {
        return new SequenceBuilder(this);
    }

    @Override
    public RecordBuilder<Value> mapBuilder() {
        return new MappingBuilder(this);
    }

    private static DataResult<Value> invalidMapPrefix(Value prefix) {
        return DataResult.error(() -> "Cannot append entries to a non-map value", prefix);
    }

    private static Object2ObjectLinkedOpenHashMap<Value, Value> copyMap(Value prefix, int extra) {
        if (prefix instanceof MapValue map) {
            var entries = new Object2ObjectLinkedOpenHashMap<Value, Value>(map.values().size() + extra);
            entries.putAll(map.values());
            return entries;
        }
        return new Object2ObjectLinkedOpenHashMap<>(extra);
    }

    static Value mapValue(Object2ObjectMap<Value, Value> values) {
        return values.isEmpty() ? EMPTY_MAP : new MapValue(values);
    }

    static Value listValue(ObjectList<Value> values) {
        return values.isEmpty() ? EMPTY_LIST : new ListValue(values);
    }

    /**
     * 统一表示 Codec 使用的标量与容器。实例由此 Ops 创建或读取，构建完成后可跨线程共享。
     * 使用 {@link ByteOps} 访问、转换或写入值。
     */
    public sealed interface Value permits Literal, Numeric, Text, ListValue, MapValue, ByteArray, IntArray, LongArray {}

    enum Literal implements Value {
        EMPTY,
        FALSE,
        TRUE
    }

    enum NumberType {
        BYTE,
        SHORT,
        INT,
        LONG,
        FLOAT,
        DOUBLE
    }

    record Numeric(NumberType type, long bits) implements Value {

        Number boxed() {
            return switch (type) {
                case BYTE -> (byte) bits;
                case SHORT -> (short) bits;
                case INT -> (int) bits;
                case LONG -> bits;
                case FLOAT -> Float.intBitsToFloat((int) bits);
                case DOUBLE -> Double.longBitsToDouble(bits);
            };
        }
    }

    record Text(String value) implements Value {}

    record ListValue(ObjectList<Value> values) implements Value {}

    record MapValue(Object2ObjectMap<Value, Value> values) implements Value, MapLike<Value> {

        @Override
        public @Nullable Value get(Value key) {
            return values.get(key);
        }

        @Override
        public @Nullable Value get(String key) {
            return get(new Text(key));
        }

        @Override
        public Stream<Pair<Value, Value>> entries() {
            return values.object2ObjectEntrySet().stream().map(entry -> Pair.of(entry.getKey(), entry.getValue()));
        }
    }

    record ByteArray(ByteArrayList values) implements Value {

        ByteBuffer buffer() {
            return ByteBuffer.wrap(values.elements(), 0, values.size()).asReadOnlyBuffer();
        }
    }

    record IntArray(IntArrayList values) implements Value {}

    record LongArray(LongArrayList values) implements Value {}

    private static final class MappingBuilder extends RecordBuilder.AbstractUniversalBuilder<Value, Object2ObjectLinkedOpenHashMap<Value, Value>> {

        private MappingBuilder(ByteOps ops) {
            super(ops);
        }

        @Override
        protected Object2ObjectLinkedOpenHashMap<Value, Value> initBuilder() {
            return new Object2ObjectLinkedOpenHashMap<>(4);
        }

        @Override
        protected Object2ObjectLinkedOpenHashMap<Value, Value> append(Value key, Value value, Object2ObjectLinkedOpenHashMap<Value, Value> values) {
            values.put(key, value);
            return values;
        }

        @Override
        protected DataResult<Value> build(Object2ObjectLinkedOpenHashMap<Value, Value> values, Value prefix) {
            if (prefix == Literal.EMPTY || prefix == EMPTY_MAP) return DataResult.success(mapValue(values));
            return ops().mergeToMap(prefix, values);
        }
    }

    private static final class SequenceBuilder implements ListBuilder<Value> {

        private final ByteOps ops;
        private DataResult<ObjectArrayList<Value>> values = DataResult.success(new ObjectArrayList<>(), Lifecycle.stable());

        private SequenceBuilder(ByteOps ops) {
            this.ops = ops;
        }

        @Override
        public ByteOps ops() {
            return ops;
        }

        @Override
        public DataResult<Value> build(Value prefix) {
            var result = values.flatMap(elements -> prefix == Literal.EMPTY || prefix == EMPTY_LIST ? DataResult.success(listValue(elements)) : ops.mergeToList(prefix, elements));
            values = DataResult.success(new ObjectArrayList<>(), Lifecycle.stable());
            return result;
        }

        @Override
        public ListBuilder<Value> add(Value value) {
            values = values.map(elements -> append(elements, value));
            return this;
        }

        @Override
        public ListBuilder<Value> add(DataResult<Value> value) {
            values = values.apply2stable(SequenceBuilder::append, value);
            return this;
        }

        @Override
        public <E> ListBuilder<Value> addAll(Iterable<E> elements, Encoder<E> encoder) {
            elements.forEach(element -> add(element, encoder));
            return this;
        }

        @Override
        public ListBuilder<Value> withErrorsFrom(DataResult<?> result) {
            values = values.flatMap(elements -> result.map(ignored -> elements));
            return this;
        }

        @Override
        public ListBuilder<Value> mapError(UnaryOperator<String> onError) {
            values = values.mapError(onError);
            return this;
        }

        private static ObjectArrayList<Value> append(ObjectArrayList<Value> elements, Value value) {
            elements.add(value);
            return elements;
        }
    }
}
