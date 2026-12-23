package com.gaia3d.converter.gltf;

import de.javagl.jgltf.impl.v2.Buffer;
import de.javagl.jgltf.impl.v2.BufferView;
import de.javagl.jgltf.impl.v2.GlTF;
import de.javagl.jgltf.model.io.v2.GltfAssetV2;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.lwjgl.system.MemoryUtil;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.lwjgl.util.meshoptimizer.MeshOptimizer.meshopt_encodeVertexBuffer;
import static org.lwjgl.util.meshoptimizer.MeshOptimizer.meshopt_encodeVertexBufferBound;

/**
 * Compresses the buffer views of a point cloud GLB losslessly with EXT_meshopt_compression, points sorted in Z-order.
 * Every buffer view must hold one vertex attribute with a byteStride that is a multiple of 4, positions as unsigned shorts.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public class MeshoptCompressor {
    public static final String EXTENSION_NAME = "EXT_meshopt_compression";

    public static GltfAssetV2 compress(GltfAssetV2 asset) {
        GlTF gltf = asset.getGltf();
        int[] order = zOrder(asset);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (BufferView view : gltf.getBufferViews()) {
            int offset = view.getByteOffset() == null ? 0 : view.getByteOffset();
            int stride = view.getByteStride();
            int count = view.getByteLength() / stride;
            byte[] encoded = encode(asset.getBinaryData().slice(offset, view.getByteLength()), order, stride);

            Map<String, Object> extension = new LinkedHashMap<>();
            extension.put("buffer", 0);
            extension.put("byteOffset", body.size());
            extension.put("byteLength", encoded.length);
            extension.put("byteStride", stride);
            extension.put("count", count);
            extension.put("mode", "ATTRIBUTES");
            view.addExtensions(EXTENSION_NAME, extension);
            view.setBuffer(1);

            body.writeBytes(encoded);
            body.writeBytes(new byte[-encoded.length & 3]); // the extension requires 4-byte aligned offsets
        }

        // the uncompressed layout stays as a buffer without data, which decoders fill
        Buffer fallback = gltf.getBuffers().getFirst();
        fallback.addExtensions(EXTENSION_NAME, Map.of("fallback", true));
        Buffer compressed = new Buffer();
        compressed.setByteLength(body.size());
        gltf.setBuffers(List.of(compressed, fallback));
        gltf.addExtensionsUsed(EXTENSION_NAME);
        gltf.addExtensionsRequired(EXTENSION_NAME);
        return new GltfAssetV2(gltf, ByteBuffer.wrap(body.toByteArray()));
    }

    // the encoder stores differences between consecutive points, so neighbors in space should be neighbors in the buffer
    private static int[] zOrder(GltfAssetV2 asset) {
        GlTF gltf = asset.getGltf();
        int accessorId = gltf.getMeshes().getFirst().getPrimitives().getFirst().getAttributes().get("POSITION");
        BufferView view = gltf.getBufferViews().get(gltf.getAccessors().get(accessorId).getBufferView());
        int offset = view.getByteOffset() == null ? 0 : view.getByteOffset();
        ShortBuffer positions = asset.getBinaryData().slice(offset, view.getByteLength()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        int step = view.getByteStride() / Short.BYTES;
        long[] codes = new long[positions.capacity() / step];
        for (int i = 0; i < codes.length; i++) {
            codes[i] = spreadBits(positions.get(i * step)) | spreadBits(positions.get(i * step + 1)) << 1 | spreadBits(positions.get(i * step + 2)) << 2;
        }
        return IntStream.range(0, codes.length).boxed().sorted(Comparator.comparingLong(i -> codes[i])).mapToInt(Integer::intValue).toArray();
    }

    // moves bit n of the unsigned short to bit 3n
    private static long spreadBits(short value) {
        long bits = value & 0xFFFFL;
        bits = (bits | bits << 16) & 0x0000_FF00_00FFL;
        bits = (bits | bits << 8) & 0x00F0_0F00_F00FL;
        bits = (bits | bits << 4) & 0x0C30_C30C_30C3L;
        return (bits | bits << 2) & 0x2492_4924_9249L;
    }

    private static byte[] encode(ByteBuffer vertices, int[] order, int stride) {
        int count = order.length;
        ByteBuffer source = MemoryUtil.memAlloc(vertices.remaining());
        ByteBuffer target = MemoryUtil.memAlloc((int) meshopt_encodeVertexBufferBound(count, stride));
        try {
            for (int i = 0; i < count; i++) {
                source.put(i * stride, vertices, order[i] * stride, stride);
            }
            byte[] encoded = new byte[(int) meshopt_encodeVertexBuffer(target, source, count, stride)];
            target.get(encoded);
            return encoded;
        } finally {
            MemoryUtil.memFree(source);
            MemoryUtil.memFree(target);
        }
    }
}
