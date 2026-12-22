package com.modularmc.mmclutils.api.data.bytes;

import com.modularmc.mmclutils.api.data.bytes.ByteOps.ByteArray;
import com.modularmc.mmclutils.api.data.bytes.ByteOps.IntArray;
import com.modularmc.mmclutils.api.data.bytes.ByteOps.ListValue;
import com.modularmc.mmclutils.api.data.bytes.ByteOps.Literal;
import com.modularmc.mmclutils.api.data.bytes.ByteOps.LongArray;
import com.modularmc.mmclutils.api.data.bytes.ByteOps.MapValue;
import com.modularmc.mmclutils.api.data.bytes.ByteOps.NumberType;
import com.modularmc.mmclutils.api.data.bytes.ByteOps.Numeric;
import com.modularmc.mmclutils.api.data.bytes.ByteOps.Text;
import com.modularmc.mmclutils.api.data.bytes.ByteOps.Value;

import net.minecraft.network.VarInt;
import net.minecraft.network.VarLong;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.Lifecycle;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.jspecify.annotations.NullMarked;

import java.nio.charset.StandardCharsets;

/**
 * 格式版本后跟一个带类型编号的值。集合计数与字符串字节数使用无符号 VarInt。
 * int 和 long 使用 ZigZag 变长编码。其余定宽数值及原始数组元素按大端序写入。
 */
@NullMarked
final class ByteFormat {

    private static final int VERSION = 1;
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_DEPTH = 128;
    private static final int EMPTY = 0;
    private static final int FALSE = 1;
    private static final int TRUE = 2;
    private static final int BYTE = 3;
    private static final int SHORT = 4;
    private static final int INT = 5;
    private static final int LONG = 6;
    private static final int FLOAT = 7;
    private static final int DOUBLE = 8;
    private static final int TEXT = 9;
    private static final int LIST = 10;
    private static final int MAP = 11;
    private static final int BYTE_ARRAY = 12;
    private static final int INT_ARRAY = 13;
    private static final int LONG_ARRAY = 14;

    private ByteFormat() {}

    static DataResult<byte[]> write(Value value) {
        ByteBuf output = Unpooled.buffer(256, MAX_BYTES);
        try {
            output.writeByte(VERSION);
            writeValue(output, value, 0);
            return DataResult.success(ByteBufUtil.getBytes(output), Lifecycle.stable());
        } catch (IndexOutOfBoundsException failure) {
            return DataResult.error(() -> "Encoded data exceeds " + MAX_BYTES + " bytes");
        } catch (IllegalArgumentException failure) {
            return DataResult.error(failure::getMessage);
        } finally {
            output.release();
        }
    }

    static DataResult<Value> read(byte[] bytes) {
        if (bytes.length > MAX_BYTES) return DataResult.error(() -> "Encoded data exceeds " + MAX_BYTES + " bytes");
        if (bytes.length == 0) return DataResult.error(() -> "Missing byte format version");
        ByteBuf input = Unpooled.wrappedBuffer(bytes);
        try {
            int version = input.readUnsignedByte();
            if (version != VERSION) return DataResult.error(() -> "Unsupported byte format version " + version);
            Value result = readValue(input, 0);
            if (input.isReadable()) return DataResult.error(() -> "Trailing bytes after encoded value");
            return DataResult.success(result, Lifecycle.stable());
        } catch (IndexOutOfBoundsException failure) {
            int offset = input.readerIndex();
            return DataResult.error(() -> "Truncated data at byte " + offset);
        } catch (IllegalArgumentException failure) {
            int offset = input.readerIndex();
            return DataResult.error(() -> "Invalid data at byte " + offset + ": " + failure.getMessage());
        } finally {
            input.release();
        }
    }

    private static void writeValue(ByteBuf output, Value value, int depth) {
        checkDepth(depth);
        switch (value) {
            case Literal literal -> output.writeByte(switch (literal) {
                case EMPTY -> EMPTY;
                case FALSE -> FALSE;
                case TRUE -> TRUE;
            });
            case Numeric number -> writeNumber(output, number);
            case Text text -> {
                output.writeByte(TEXT);
                writeString(output, text.value());
            }
            case ListValue list -> {
                output.writeByte(LIST);
                VarInt.write(output, list.values().size());
                for (Value element : list.values()) writeValue(output, element, depth + 1);
            }
            case MapValue map -> {
                output.writeByte(MAP);
                VarInt.write(output, map.values().size());
                var entries = Object2ObjectMaps.fastIterator(map.values());
                while (entries.hasNext()) {
                    var entry = entries.next();
                    writeValue(output, entry.getKey(), depth + 1);
                    writeValue(output, entry.getValue(), depth + 1);
                }
            }
            case ByteArray bytes -> {
                output.writeByte(BYTE_ARRAY);
                int size = bytes.values().size();
                VarInt.write(output, size);
                output.writeBytes(bytes.values().elements(), 0, size);
            }
            case IntArray ints -> {
                output.writeByte(INT_ARRAY);
                int size = ints.values().size();
                VarInt.write(output, size);
                for (int i = 0; i < size; i++) output.writeInt(ints.values().getInt(i));
            }
            case LongArray longs -> {
                output.writeByte(LONG_ARRAY);
                int size = longs.values().size();
                VarInt.write(output, size);
                for (int i = 0; i < size; i++) output.writeLong(longs.values().getLong(i));
            }
        }
    }

    private static void writeNumber(ByteBuf output, Numeric number) {
        long bits = number.bits();
        switch (number.type()) {
            case BYTE -> output.writeByte(BYTE).writeByte((int) bits);
            case SHORT -> output.writeByte(SHORT).writeShort((int) bits);
            case INT -> {
                output.writeByte(INT);
                int value = (int) bits;
                VarInt.write(output, (value << 1) ^ (value >> 31));
            }
            case LONG -> {
                output.writeByte(LONG);
                VarLong.write(output, (bits << 1) ^ (bits >> 63));
            }
            case FLOAT -> output.writeByte(FLOAT).writeInt((int) bits);
            case DOUBLE -> output.writeByte(DOUBLE).writeLong(bits);
        }
    }

    private static Value readValue(ByteBuf input, int depth) {
        checkDepth(depth);
        return switch (input.readUnsignedByte()) {
            case EMPTY -> Literal.EMPTY;
            case FALSE -> Literal.FALSE;
            case TRUE -> Literal.TRUE;
            case BYTE -> ByteOps.INSTANCE.createByte(input.readByte());
            case SHORT -> ByteOps.INSTANCE.createShort(input.readShort());
            case INT -> {
                int bits = (int) readUnsigned(input, Integer.SIZE);
                yield ByteOps.INSTANCE.createInt((bits >>> 1) ^ -(bits & 1));
            }
            case LONG -> {
                long bits = readUnsigned(input, Long.SIZE);
                yield ByteOps.INSTANCE.createLong((bits >>> 1) ^ -(bits & 1L));
            }
            case FLOAT -> new Numeric(NumberType.FLOAT, input.readInt());
            case DOUBLE -> new Numeric(NumberType.DOUBLE, input.readLong());
            case TEXT -> new Text(readString(input));
            case LIST -> readList(input, depth);
            case MAP -> readMap(input, depth);
            case BYTE_ARRAY -> {
                var bytes = new byte[readCount(input, Byte.BYTES)];
                input.readBytes(bytes);
                yield new ByteArray(ByteArrayList.wrap(bytes));
            }
            case INT_ARRAY -> {
                var ints = new int[readCount(input, Integer.BYTES)];
                for (int i = 0; i < ints.length; i++) ints[i] = input.readInt();
                yield new IntArray(IntArrayList.wrap(ints));
            }
            case LONG_ARRAY -> {
                var longs = new long[readCount(input, Long.BYTES)];
                for (int i = 0; i < longs.length; i++) longs[i] = input.readLong();
                yield new LongArray(LongArrayList.wrap(longs));
            }
            default -> throw new IllegalArgumentException("Unknown value type");
        };
    }

    private static Value readList(ByteBuf input, int depth) {
        int count = readCount(input, 1);
        var values = new ObjectArrayList<Value>(count);
        for (int i = 0; i < count; i++) values.add(readValue(input, depth + 1));
        return ByteOps.listValue(values);
    }

    private static Value readMap(ByteBuf input, int depth) {
        int count = readCount(input, 2);
        // 大映射按已读条目扩容，避免仅凭长度前缀预分配完整哈希表。
        var values = new Object2ObjectLinkedOpenHashMap<Value, Value>(Math.min(count, 1024));
        for (int i = 0; i < count; i++) {
            Value key = readValue(input, depth + 1);
            Value value = readValue(input, depth + 1);
            if (values.putIfAbsent(key, value) != null) throw new IllegalArgumentException("Duplicate map key");
        }
        return ByteOps.mapValue(values);
    }

    private static void writeString(ByteBuf output, String value) {
        if (value.length() > MAX_BYTES) throw new IllegalArgumentException("String exceeds the encoded size limit");
        int count = utf8Length(value);
        VarInt.write(output, count);
        ByteBufUtil.reserveAndWriteUtf8(output, value, count);
    }

    private static String readString(ByteBuf input) {
        int length = readCount(input, 1);
        int start = input.readerIndex();
        if (!ByteBufUtil.isText(input, start, length, StandardCharsets.UTF_8)) {
            throw new IllegalArgumentException("Malformed UTF-8 string");
        }
        String value = input.toString(start, length, StandardCharsets.UTF_8);
        input.skipBytes(length);
        return value;
    }

    private static int utf8Length(String value) {
        int length = value.length();
        int bytes = length;
        for (int index = 0; index < length; index++) {
            char character = value.charAt(index);
            if (character < 0x80) continue;
            if (character < 0x800) {
                bytes++;
            } else if (!Character.isSurrogate(character)) {
                bytes += 2;
            } else {
                if (!Character.isHighSurrogate(character) || ++index == length || !Character.isLowSurrogate(value.charAt(index))) {
                    throw new IllegalArgumentException("Unpaired surrogate in string");
                }
                bytes += 2;
            }
        }
        return bytes;
    }

    private static int readCount(ByteBuf input, int minBytesPerElement) {
        int count = (int) readUnsigned(input, Integer.SIZE - 1);
        if (count > input.readableBytes() / minBytesPerElement) {
            throw new IllegalArgumentException("Length exceeds the remaining data");
        }
        return count;
    }

    private static long readUnsigned(ByteBuf input, int bits) {
        long value = 0;
        for (int shift = 0; shift < bits; shift += 7) {
            int next = input.readUnsignedByte();
            int payload = next & 0x7f;
            if (bits - shift < 7 && payload >= (1 << (bits - shift))) {
                throw new IllegalArgumentException("Variable-length integer overflow");
            }
            value |= (long) payload << shift;
            if ((next & 0x80) == 0) {
                if (shift != 0 && payload == 0) throw new IllegalArgumentException("Overlong variable-length integer");
                return value;
            }
        }
        throw new IllegalArgumentException("Variable-length integer overflow");
    }

    private static void checkDepth(int depth) {
        if (depth > MAX_DEPTH) throw new IllegalArgumentException("Encoded value exceeds depth " + MAX_DEPTH);
    }
}
