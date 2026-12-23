package com.gaia3d.converter.gltf;

import com.gaia3d.converter.gltf.tiles.PointCloudGltfWriter;
import com.gaia3d.process.postprocess.batch.GaiaBatchTable;
import com.gaia3d.process.postprocess.instance.GaiaFeatureTable;
import com.gaia3d.process.postprocess.pointcloud.PointCloudBuffer;
import de.javagl.jgltf.impl.v2.BufferView;
import de.javagl.jgltf.impl.v2.GlTF;
import de.javagl.jgltf.model.io.GltfAssetReader;
import de.javagl.jgltf.model.io.v2.GltfAssetV2;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lwjgl.BufferUtils;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.lwjgl.util.meshoptimizer.MeshOptimizer.meshopt_decodeVertexBuffer;

@Tag("default")
class MeshoptCompressorTest {
    private static final int POINTS = 1001;

    @TempDir
    Path tempDir;

    @Test
    void pointTileDecodesToTheSamePointsInZOrder() throws Exception {
        File plainFile = write("plain.glb", false);
        File compressedFile = write("meshopt.glb", true);
        assertTrue(Files.size(compressedFile.toPath()) < Files.size(plainFile.toPath()));

        GltfAssetV2 plain = read(plainFile);
        GltfAssetV2 compressed = read(compressedFile);
        GlTF gltf = compressed.getGltf();
        assertTrue(gltf.getExtensionsUsed().contains(MeshoptCompressor.EXTENSION_NAME));
        assertTrue(gltf.getExtensionsRequired().contains(MeshoptCompressor.EXTENSION_NAME));
        assertTrue(gltf.getExtensionsRequired().contains("KHR_mesh_quantization"));
        assertTrue(gltf.getExtensions().containsKey("EXT_structural_metadata"));

        assertEquals(2, gltf.getBuffers().size());
        assertEquals(compressed.getBinaryData().capacity(), gltf.getBuffers().get(0).getByteLength());
        assertEquals(plain.getGltf().getBuffers().get(0).getByteLength(), gltf.getBuffers().get(1).getByteLength());
        assertEquals(Map.of("fallback", true), gltf.getBuffers().get(1).getExtensions().get(MeshoptCompressor.EXTENSION_NAME));

        List<BufferView> plainViews = plain.getGltf().getBufferViews();
        assertEquals(4, plainViews.size()); // position, color, classification, intensity
        assertEquals(plainViews.size(), gltf.getBufferViews().size());
        List<ByteBuffer> plainData = new ArrayList<>();
        List<ByteBuffer> decodedData = new ArrayList<>();
        for (int i = 0; i < plainViews.size(); i++) {
            BufferView view = gltf.getBufferViews().get(i);
            assertEquals(1, view.getBuffer());
            assertEquals(plainViews.get(i).getByteLength(), view.getByteLength());
            plainData.add(bytes(plain, plainViews.get(i)));
            decodedData.add(decode(compressed, view));
        }
        List<List<ByteBuffer>> plainPoints = points(plainData);
        List<List<ByteBuffer>> decodedPoints = points(decodedData);
        assertNotEquals(plainPoints, decodedPoints);
        plainPoints.sort(Comparator.comparing(point -> zOrderCode(point.getFirst())));
        assertEquals(plainPoints, decodedPoints);
    }

    // the bytes of every attribute, point by point
    private static List<List<ByteBuffer>> points(List<ByteBuffer> views) {
        List<List<ByteBuffer>> points = new ArrayList<>();
        for (int i = 0; i < POINTS; i++) {
            List<ByteBuffer> point = new ArrayList<>();
            for (ByteBuffer view : views) {
                int stride = view.capacity() / POINTS;
                point.add(view.slice(i * stride, stride).order(ByteOrder.LITTLE_ENDIAN));
            }
            points.add(point);
        }
        return points;
    }

    private static long zOrderCode(ByteBuffer position) {
        long code = 0;
        for (int bit = 0; bit < 16; bit++) {
            for (int axis = 0; axis < 3; axis++) {
                code |= (long) (position.getShort(axis * 2) >> bit & 1) << (bit * 3 + axis);
            }
        }
        return code;
    }

    private File write(String name, boolean meshopt) {
        float[] positions = new float[POINTS * 3];
        byte[] colors = new byte[POINTS * 4];
        char[] intensities = new char[POINTS];
        short[] classifications = new short[POINTS];
        for (int i = 0; i < POINTS; i++) {
            positions[i * 3] = i * 0.01f;
            positions[i * 3 + 1] = i % 7;
            positions[i * 3 + 2] = -i * 0.02f;
            colors[i * 4] = (byte) i;
            colors[i * 4 + 3] = -1;
            intensities[i] = (char) (i * 60);
            classifications[i] = (short) (i % 19);
        }
        PointCloudBuffer buffer = new PointCloudBuffer();
        buffer.setPositions(positions);
        buffer.setColors(colors);
        buffer.setIntensities(intensities);
        buffer.setClassifications(classifications);
        buffer.setBatchIds(new float[POINTS]);
        GaiaFeatureTable featureTable = new GaiaFeatureTable();
        featureTable.setRtcCenter(new Double[]{1.5, 2.5, 3.5});
        File file = tempDir.resolve(name).toFile();
        new PointCloudGltfWriter(meshopt).writeGlb(buffer, featureTable, new GaiaBatchTable(), file);
        return file;
    }

    private static GltfAssetV2 read(File file) throws Exception {
        return (GltfAssetV2) new GltfAssetReader().read(file.toURI());
    }

    private static ByteBuffer bytes(GltfAssetV2 asset, BufferView view) {
        int offset = view.getByteOffset() == null ? 0 : view.getByteOffset();
        return asset.getBinaryData().slice(offset, view.getByteLength());
    }

    private static ByteBuffer decode(GltfAssetV2 asset, BufferView view) {
        Map<?, ?> extension = (Map<?, ?>) view.getExtensions().get(MeshoptCompressor.EXTENSION_NAME);
        int offset = (int) extension.get("byteOffset");
        int length = (int) extension.get("byteLength");
        int stride = (int) extension.get("byteStride");
        int count = (int) extension.get("count");
        assertEquals(0, extension.get("buffer"));
        assertEquals("ATTRIBUTES", extension.get("mode"));
        assertEquals(POINTS, count);
        assertEquals(view.getByteStride(), stride);
        ByteBuffer encoded = BufferUtils.createByteBuffer(length).put(asset.getBinaryData().slice(offset, length)).flip();
        assertEquals((byte) 0xa0, encoded.get(0)); // the extension only allows vertex codec version 0
        ByteBuffer decoded = BufferUtils.createByteBuffer(stride * count);
        assertEquals(0, meshopt_decodeVertexBuffer(decoded, count, stride, encoded));
        return decoded;
    }
}
