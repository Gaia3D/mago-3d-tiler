package com.gaia3d.converter.gltf;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Moves the mesh and image buffer views of a GLB into an external buffer file that every GLB with the same model
 * shares. The GLB keeps its own binary chunk (buffer 0) for the remaining views such as instancing and metadata, and
 * refers to the shared file as buffer 1. The file is named after the hash of its bytes, so it is written only once and
 * a viewer can download and cache it once.
 */
@Slf4j
public class SharedBufferExtractor {
    private static final int GLB_MAGIC = 0x46546C67;
    private static final int CHUNK_JSON = 0x4E4F534A;
    private static final int CHUNK_BIN = 0x004E4942;
    private static final String DRACO_EXTENSION = "KHR_draco_mesh_compression";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Path directory;
    private final String prefix;
    private final Set<String> writtenFiles = ConcurrentHashMap.newKeySet();

    /**
     * @param directory the directory the shared buffer files are written to
     * @param prefix    the file name prefix of the shared buffer files
     */
    public SharedBufferExtractor(Path directory, String prefix) {
        this.directory = directory;
        this.prefix = prefix;
    }

    /**
     * @param glb     the GLB with every buffer view in its binary chunk
     * @param glbFile the file the returned GLB is written to, the shared buffer is referenced relative to it
     * @return the GLB referring to the shared buffer, or the input when it has no mesh or image to share
     */
    public byte[] extract(byte[] glb, Path glbFile) throws IOException {
        ByteBuffer input = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN);
        if (glb.length < 20 || input.getInt(0) != GLB_MAGIC || input.getInt(16) != CHUNK_JSON) {
            return glb;
        }
        int jsonLength = input.getInt(12);
        ObjectNode gltf = (ObjectNode) objectMapper.readTree(new String(glb, 20, jsonLength, StandardCharsets.UTF_8));
        int binHeader = 20 + jsonLength;
        if (binHeader + 8 > glb.length || input.getInt(binHeader + 4) != CHUNK_BIN) {
            return glb;
        }
        byte[] bin = Arrays.copyOfRange(glb, binHeader + 8, binHeader + 8 + input.getInt(binHeader));

        Set<Integer> sharedViews = collectSharedViews(gltf);
        if (sharedViews.isEmpty()) {
            return glb;
        }

        ByteArrayOutputStream localBuffer = new ByteArrayOutputStream();
        ByteArrayOutputStream sharedBuffer = new ByteArrayOutputStream();
        ArrayNode bufferViews = (ArrayNode) gltf.get("bufferViews");
        for (int i = 0; i < bufferViews.size(); i++) {
            ObjectNode bufferView = (ObjectNode) bufferViews.get(i);
            int offset = bufferView.path("byteOffset").asInt(0);
            int length = bufferView.get("byteLength").asInt();
            boolean shared = sharedViews.contains(i);
            ByteArrayOutputStream target = shared ? sharedBuffer : localBuffer;
            // 8-byte boundaries keep the accessor and EXT_structural_metadata alignment of the original views
            target.write(new byte[(8 - target.size() % 8) % 8]);
            bufferView.put("buffer", shared ? 1 : 0);
            bufferView.put("byteOffset", target.size());
            target.write(bin, offset, length);
        }

        byte[] sharedBytes = sharedBuffer.toByteArray();
        Path sharedFile = writeSharedBuffer(sharedBytes);
        String uri = glbFile.toAbsolutePath().getParent().relativize(sharedFile.toAbsolutePath()).toString().replace('\\', '/');

        byte[] localBytes = localBuffer.toByteArray();
        ArrayNode buffers = gltf.putArray("buffers");
        buffers.addObject().put("byteLength", localBytes.length);
        buffers.addObject().put("uri", uri).put("byteLength", sharedBytes.length);
        return writeGlb(gltf, localBytes);
    }

    /**
     * The buffer views of the images and of the mesh primitives: their indices and attributes, or their Draco data.
     */
    private Set<Integer> collectSharedViews(ObjectNode gltf) {
        Set<Integer> sharedAccessors = new HashSet<>();
        Set<Integer> sharedViews = new HashSet<>();
        for (JsonNode mesh : gltf.path("meshes")) {
            for (JsonNode primitive : mesh.path("primitives")) {
                if (primitive.has("indices")) {
                    sharedAccessors.add(primitive.get("indices").asInt());
                }
                primitive.path("attributes").forEach(accessor -> sharedAccessors.add(accessor.asInt()));
                JsonNode draco = primitive.path("extensions").path(DRACO_EXTENSION);
                if (draco.has("bufferView")) {
                    sharedViews.add(draco.get("bufferView").asInt());
                }
            }
        }
        JsonNode accessors = gltf.path("accessors");
        for (int accessorId : sharedAccessors) {
            JsonNode accessor = accessors.path(accessorId);
            if (accessor.has("bufferView")) {
                sharedViews.add(accessor.get("bufferView").asInt());
            }
        }
        for (JsonNode image : gltf.path("images")) {
            if (image.has("bufferView")) {
                sharedViews.add(image.get("bufferView").asInt());
            }
        }
        return sharedViews;
    }

    private Path writeSharedBuffer(byte[] bytes) throws IOException {
        String fileName = prefix + "-" + hash(bytes) + ".bin";
        Path file = directory.resolve(fileName);
        if (writtenFiles.add(fileName)) {
            Files.createDirectories(directory);
            Files.write(file, bytes);
            log.debug("[Write][Shared Buffer] {}", file);
        }
        return file;
    }

    private static String hash(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private byte[] writeGlb(ObjectNode gltf, byte[] body) throws IOException {
        byte[] json = objectMapper.writeValueAsBytes(gltf);
        int jsonPadded = (json.length + 3) & ~3;
        int binPadded = (body.length + 3) & ~3;
        int total = 12 + 8 + jsonPadded + 8 + binPadded;
        ByteBuffer out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(GLB_MAGIC).putInt(2).putInt(total);
        out.putInt(jsonPadded).putInt(CHUNK_JSON).put(json);
        for (int i = json.length; i < jsonPadded; i++) {
            out.put((byte) ' ');
        }
        out.putInt(binPadded).putInt(CHUNK_BIN).put(body);
        return out.array();
    }
}
