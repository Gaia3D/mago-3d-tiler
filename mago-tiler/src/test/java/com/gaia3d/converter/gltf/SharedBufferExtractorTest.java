package com.gaia3d.converter.gltf;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class SharedBufferExtractorTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final byte[] INDICES = {0, 0, 1, 0, 2, 0};
    private static final byte[] POSITIONS = new byte[36];
    private static final byte[] IMAGE = {9, 8, 7, 6, 5};
    private static final byte[] INSTANCES = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12};

    static {
        Arrays.fill(POSITIONS, (byte) 3);
    }

    @TempDir
    Path tempDir;

    @Test
    void movesMeshAndImageViewsToOneSharedFile() throws Exception {
        Path data = tempDir.resolve("data");
        SharedBufferExtractor extractor = new SharedBufferExtractor(data, "instance");

        byte[] first = extractor.extract(createGlb(), data.resolve("R0.glb"));
        byte[] second = extractor.extract(createGlb(), data.resolve("R1.glb"));

        File[] sharedFiles = data.toFile().listFiles((dir, name) -> name.endsWith(".bin"));
        assertNotNull(sharedFiles);
        assertEquals(1, sharedFiles.length, "the same model must be written once");
        assertArrayEquals(first, second);

        JsonNode gltf = readJson(first);
        JsonNode buffers = gltf.get("buffers");
        assertEquals(2, buffers.size());
        assertEquals(sharedFiles[0].getName(), buffers.get(1).get("uri").asText());

        // indices, positions and image go to the shared file, the instance view stays in the GLB
        JsonNode views = gltf.get("bufferViews");
        assertEquals(1, views.get(0).get("buffer").asInt());
        assertEquals(1, views.get(1).get("buffer").asInt());
        assertEquals(1, views.get(2).get("buffer").asInt());
        assertEquals(0, views.get(3).get("buffer").asInt());

        byte[] shared = Files.readAllBytes(sharedFiles[0].toPath());
        assertArrayEquals(INDICES, slice(shared, views.get(0)));
        assertArrayEquals(POSITIONS, slice(shared, views.get(1)));
        assertArrayEquals(IMAGE, slice(shared, views.get(2)));
        assertArrayEquals(INSTANCES, slice(readBin(first), views.get(3)));
        for (JsonNode view : views) {
            assertEquals(0, view.get("byteOffset").asInt() % 8, "views keep 8-byte alignment");
        }
    }

    @Test
    void keepsGlbWithoutMeshOrImage() throws Exception {
        String json = "{\"asset\":{\"version\":\"2.0\"},\"buffers\":[{\"byteLength\":12}],"
                + "\"bufferViews\":[{\"buffer\":0,\"byteOffset\":0,\"byteLength\":12}]}";
        byte[] glb = glb(json, INSTANCES);
        Path data = tempDir.resolve("data");
        assertSame(glb, new SharedBufferExtractor(data, "instance").extract(glb, data.resolve("R.glb")));
        assertFalse(Files.exists(data));
    }

    private static byte[] createGlb() {
        int positionsOffset = 8;
        int imageOffset = positionsOffset + POSITIONS.length + 4;
        int instancesOffset = imageOffset + 8;
        byte[] bin = new byte[instancesOffset + INSTANCES.length];
        System.arraycopy(INDICES, 0, bin, 0, INDICES.length);
        System.arraycopy(POSITIONS, 0, bin, positionsOffset, POSITIONS.length);
        System.arraycopy(IMAGE, 0, bin, imageOffset, IMAGE.length);
        System.arraycopy(INSTANCES, 0, bin, instancesOffset, INSTANCES.length);
        String json = "{\"asset\":{\"version\":\"2.0\"},"
                + "\"buffers\":[{\"byteLength\":" + bin.length + "}],"
                + "\"bufferViews\":["
                + "{\"buffer\":0,\"byteOffset\":0,\"byteLength\":" + INDICES.length + "},"
                + "{\"buffer\":0,\"byteOffset\":" + positionsOffset + ",\"byteLength\":" + POSITIONS.length + "},"
                + "{\"buffer\":0,\"byteOffset\":" + imageOffset + ",\"byteLength\":" + IMAGE.length + "},"
                + "{\"buffer\":0,\"byteOffset\":" + instancesOffset + ",\"byteLength\":" + INSTANCES.length + "}],"
                + "\"accessors\":["
                + "{\"bufferView\":0,\"componentType\":5123,\"count\":3,\"type\":\"SCALAR\"},"
                + "{\"bufferView\":1,\"componentType\":5126,\"count\":3,\"type\":\"VEC3\"},"
                + "{\"bufferView\":3,\"componentType\":5126,\"count\":1,\"type\":\"VEC3\"}],"
                + "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":1},\"indices\":0}]}],"
                + "\"images\":[{\"bufferView\":2,\"mimeType\":\"image/png\"}],"
                + "\"nodes\":[{\"mesh\":0,\"extensions\":{\"EXT_mesh_gpu_instancing\":{\"attributes\":{\"TRANSLATION\":2}}}}]}";
        return glb(json, bin);
    }

    private static byte[] glb(String json, byte[] bin) {
        byte[] jsonBytes = json.getBytes(StandardCharsets.UTF_8);
        int jsonPadded = (jsonBytes.length + 3) & ~3;
        int binPadded = (bin.length + 3) & ~3;
        ByteBuffer out = ByteBuffer.allocate(28 + jsonPadded + binPadded).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46546C67).putInt(2).putInt(out.capacity());
        out.putInt(jsonPadded).putInt(0x4E4F534A).put(jsonBytes);
        for (int i = jsonBytes.length; i < jsonPadded; i++) {
            out.put((byte) ' ');
        }
        out.putInt(binPadded).putInt(0x004E4942).put(bin);
        return out.array();
    }

    private static JsonNode readJson(byte[] glb) throws Exception {
        int jsonLength = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN).getInt(12);
        return MAPPER.readTree(new String(glb, 20, jsonLength, StandardCharsets.UTF_8));
    }

    private static byte[] readBin(byte[] glb) {
        ByteBuffer buffer = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN);
        int binHeader = 20 + buffer.getInt(12);
        return Arrays.copyOfRange(glb, binHeader + 8, binHeader + 8 + buffer.getInt(binHeader));
    }

    private static byte[] slice(byte[] bytes, JsonNode view) {
        int offset = view.get("byteOffset").asInt();
        return Arrays.copyOfRange(bytes, offset, offset + view.get("byteLength").asInt());
    }
}
