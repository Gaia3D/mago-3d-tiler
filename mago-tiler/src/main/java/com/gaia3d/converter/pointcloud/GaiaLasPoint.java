package com.gaia3d.converter.pointcloud;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;
import org.joml.Vector3d;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

@Getter
@Setter
@Builder
public class GaiaLasPoint {
    public static final int BYTES_SIZE = 32;
    private static final ThreadLocal<ByteBuffer> DIRECT_BUFFER = ThreadLocal.withInitial(() ->
            ByteBuffer.allocateDirect(32).order(ByteOrder.BIG_ENDIAN)
    );
    private double x, y, z; // 24 bytes
    private byte r, g, b, a; // 4 bytes
    private char intensity; // 2 bytes
    private short classification; // 2 bytes

    public static GaiaLasPoint fromBytes(byte[] bytes) {
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        //ByteBuffer buf = DIRECT_BUFFER.get();
        //buf.clear();
        //buf.put(bytes);

        double x = buf.getDouble();
        double y = buf.getDouble();
        double z = buf.getDouble();

        byte r = buf.get();
        byte g = buf.get();
        byte b = buf.get();
        byte a = buf.get();

        char intensity = buf.getChar();
        short classification = buf.getShort();

        return GaiaLasPoint.builder()
                .x(x)
                .y(y)
                .z(z)
                .r(r)
                .g(g)
                .b(b)
                .a(a)
                .intensity(intensity)
                .classification(classification)
                .build();
    }

    public double[] getPosition() {
        return new double[]{x, y, z};
    }

    public void setPosition(double[] position) {
        this.x = position[0];
        this.y = position[1];
        this.z = position[2];
    }

    public Vector3d getVec3Position() {
        return new Vector3d(x, y, z);
    }

    public byte[] getRgb() {
        return new byte[]{r, g, b};
    }

    // ByteBuffer.allocateDirect(32)
    public byte[] toBytes() {
        ByteBuffer buf = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN);
        //ByteBuffer buf = DIRECT_BUFFER.get();

        buf.putDouble(x);
        buf.putDouble(y);
        buf.putDouble(z);

        buf.put(r);
        buf.put(g);
        buf.put(b);
        buf.put(a);

        buf.putChar(intensity);
        buf.putShort(classification);

        return buf.array();
    }
}
