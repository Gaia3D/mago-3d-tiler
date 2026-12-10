package com.gaia3d.converter.pointcloud;

import lombok.extern.slf4j.Slf4j;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

@Slf4j
public class BigEndianByteUtils {

    public static byte[] fromShort(short value) {
        return new byte[]{
                (byte) ((value >> 8) & 0xFF),
                (byte) (value & 0xFF)
        };
    }

    public static short toShort(byte[] bytes, int offset) {
        return (short) (((bytes[offset] & 0xFF) << 8) |
                ((bytes[offset + 1] & 0xFF)));
    }

    public static byte[] fromChar(char value) {
        return new byte[]{
                (byte) ((value >> 8) & 0xFF),
                (byte) (value & 0xFF)
        };
    }

    public static char toChar(byte[] bytes, int offset) {
        return (char) (((bytes[offset] & 0xFF) << 8) |
                ((bytes[offset + 1] & 0xFF)));
    }

    public static byte[] fromDoubles(double[] values) {
        byte[] bytes = new byte[values.length * 8];
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        buffer.order(ByteOrder.BIG_ENDIAN);
        for (double value : values) {
            buffer.putDouble(value);
        }
        return bytes;
    }

    public static double toDouble(byte[] bytes, int offset) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes, offset, 8);
        buffer.order(ByteOrder.BIG_ENDIAN);
        double result = buffer.getDouble();
        buffer.clear();
        return result;
    }
}
