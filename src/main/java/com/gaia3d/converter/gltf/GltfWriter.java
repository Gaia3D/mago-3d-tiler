package com.gaia3d.converter.gltf;

import com.gaia3d.basic.model.*;
import com.gaia3d.basic.types.AccessorType;
import com.gaia3d.basic.types.AttributeType;
import com.gaia3d.basic.types.TextureType;
import com.gaia3d.util.ImageUtils;
import de.javagl.jgltf.impl.v2.*;
import de.javagl.jgltf.impl.v2.Image;
import de.javagl.jgltf.model.GltfConstants;
import de.javagl.jgltf.model.GltfModel;
import de.javagl.jgltf.model.GltfModels;
import de.javagl.jgltf.model.io.GltfModelWriter;
import de.javagl.jgltf.model.io.v2.GltfAssetV2;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FilenameUtils;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector4d;
import org.lwjgl.opengl.GL20;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import java.util.List;

/**
 * GltfWriter is a class that writes the glTF file.
 * It contains the method to write the glTF file from the GaiaScene object.
 * The glTF file is written in the glTF 2.0 format.
 */
@Slf4j
public class GltfWriter {

    protected final GltfWriterOptions gltfOptions;
    private static final String KTX2_MIME_TYPE = "image/ktx2";

    public GltfWriter() {
        this(GltfWriterOptions.builder().build());
    }

    public GltfWriter(GltfWriterOptions gltfOptions) {
        if (gltfOptions.isUseByteNormal() && gltfOptions.isUseShortNormal()) {
            throw new IllegalArgumentException("Byte and short normal quantization cannot be enabled at the same time.");
        }
        this.gltfOptions = gltfOptions;
    }


    /**
     * Write the glTF file from the GaiaScene object.
     * @param gaiaScene The GaiaScene object to be written.
     * @param outputPath The output path of the glTF file.
     */
    public void writeGltf(GaiaScene gaiaScene, File outputPath) {
        try {
            GltfModel gltfModel = convert(gaiaScene);
            GltfModelWriter writer = new GltfModelWriter();
            writer.writeEmbedded(gltfModel, outputPath);
        } catch (IOException e) {
            log.error("[ERROR] :", e);
            log.error("[ERROR] Failed to write glTF file.");
        }
    }

    /**
     * Write the glTF file from the GaiaScene object.
     * @param gaiaScene The GaiaScene object to be written.
     * @param outputPath The output path of the glTF file.
     */
    public void writeGltf(GaiaScene gaiaScene, String outputPath) {
        writeGltf(gaiaScene, new File(outputPath));
    }

    /**
     * Write the glTF file from the GaiaScene object.
     * @param gaiaScene The GaiaScene object to be written.
     * @param outputPath The output path of the glTF file.
     */
    public void writeGlb(GaiaScene gaiaScene, File outputPath) {
        try {
            GltfModel gltfModel = convert(gaiaScene);
            GltfModelWriter writer = new GltfModelWriter();
            writer.writeBinary(gltfModel, outputPath);
        } catch (IOException e) {
            log.error("[ERROR] :", e);
            log.error("[ERROR] Failed to write glb file.");
        }
    }

    /**
     * Write the glTF file from the GaiaScene object.
     * @param gaiaScene The GaiaScene object to be written.
     * @param outputStream The output stream of the glTF file.
     */
    public void writeGlb(GaiaScene gaiaScene, OutputStream outputStream) {
        try {
            GltfModel gltfModel = convert(gaiaScene);
            GltfModelWriter writer = new GltfModelWriter();
            writer.writeBinary(gltfModel, outputStream);
            outputStream.flush();
            outputStream.close();
        } catch (IOException e) {
            log.error("[ERROR] :", e);
            log.error("[ERROR] Failed to write glb file.");
        }
    }

    /**
     * Write the glTF file from the GaiaScene object.
     * @param gaiaScene The GaiaScene object to be written.
     * @param outputPath The output path of the glTF file.
     */
    public void writeGlb(GaiaScene gaiaScene, String outputPath) {
        writeGlb(gaiaScene, new File(outputPath));
    }

    protected GltfModel convert(GaiaScene gaiaScene) {
        GltfBinary binary = new GltfBinary();
        GlTF gltf = new GlTF();
        gltf.setAsset(genAsset());
        List<GaiaMaterial> materials = gaiaScene.getMaterials();
        if (materials == null || materials.isEmpty()) {
            log.error("[Error] : gaiaScene has no materials");
        }
        GaiaMaterial gaiaMaterial0 = gaiaScene.getMaterials().getFirst();
        gltf.addSamplers(genSampler(gaiaMaterial0));

        Node rootNode = initNode();
        initScene(gltf, rootNode);

        if (gltfOptions.isUseQuantization() || gltfOptions.isUseByteNormal() || gltfOptions.isUseShortNormal() || gltfOptions.isUseShortTexCoord()) {
            gltf.addExtensionsUsed(ExtensionConstant.MESH_QUANTIZATION.getExtensionName());
            gltf.addExtensionsRequired(ExtensionConstant.MESH_QUANTIZATION.getExtensionName());
        }

        convertNode(gltf, binary, null, gaiaScene.getNodes());
        gaiaScene.getMaterials().forEach(gaiaMaterial -> createMaterial(gltf, binary, gaiaMaterial));

        binary.fill();
        if (binary.getBody() != null) {
            GltfAssetV2 asset = new GltfAssetV2(gltf, binary.getBody());
            return GltfModels.create(asset);
        }
        return null;
    }

    protected void convertNode(GlTF gltf, GltfBinary binary, Node parentNode, List<GaiaNode> gaiaNodes) {
        List<GltfNodeBuffer> nodeBuffers = binary.getNodeBuffers();
        gaiaNodes.forEach((gaiaNode) -> {
            Node node = createNode(gltf, parentNode, gaiaNode);
            int nodeId = gltf.getNodes().size() - 1;
            if (parentNode != null) {
                parentNode.addChildren(nodeId);
            }

            List<GaiaNode> children = gaiaNode.getChildren();
            if (!children.isEmpty()) {
                convertNode(gltf, binary, node, children);
            }

            List<GaiaMesh> gaiaMeshes = gaiaNode.getMeshes();
            gaiaMeshes.forEach((gaiaMesh) -> {
                if (gaiaMesh.getPrimitives().size() <= 0) {
                    log.warn("[WARN] The mesh has no primitives. Skip the mesh.");
                } else {
                    GltfNodeBuffer nodeBuffer = convertGeometryInfo(gltf, gaiaMesh, node);
                    nodeBuffers.add(nodeBuffer);
                }
            });
        });
    }

    protected Byte convertNormal(Float normalValue) {
        float clamped = Math.clamp(normalValue, -1.0f, 1.0f);
        return (byte) Math.round(clamped * 127.0f);
    }

    protected Short convertShortNormal(Float normalValue) {
        float clamped = Math.clamp(normalValue, -1.0f, 1.0f);
        return (short) Math.round(clamped * 32767.0f);
    }

    protected byte[] convertFloats(float[] values) {
        int length = values.length;
        int index = 0;
        byte[] bytes = new byte[length];
        for (int i = 0; i < length; i++) {
            float value = values[index++];
            bytes[i] = convertNormal(value);
        }
        return bytes;
    }

    protected byte[] convertNormals(float[] normalValues) {
        int length = (normalValues.length / 3) * 4;
        int index = 0;
        byte[] normalBytes = new byte[length];
        for (int i = 0; i < length; i += 4) {
            float x = normalValues[index++];
            float y = normalValues[index++];
            float z = normalValues[index++];

            // Normalize the normal vector
            Vector3d vector3d = new Vector3d(x, y, z);
            normalizeOrUseFallback(vector3d);

            normalBytes[i] = convertNormal((float) vector3d.x);
            normalBytes[i + 1] = convertNormal((float) vector3d.y);
            normalBytes[i + 2] = convertNormal((float) vector3d.z);
            normalBytes[i + 3] = 0;
        }
        return normalBytes;
    }

    protected short[] convertShortNormals(float[] normalValues) {
        int length = (normalValues.length / 3) * 4;
        int index = 0;
        short[] normalShorts = new short[length];
        for (int i = 0; i < length; i += 4) {
            Vector3d normal = new Vector3d(normalValues[index++], normalValues[index++], normalValues[index++]);
            normalizeOrUseFallback(normal);

            normalShorts[i] = convertShortNormal((float) normal.x);
            normalShorts[i + 1] = convertShortNormal((float) normal.y);
            normalShorts[i + 2] = convertShortNormal((float) normal.z);
            normalShorts[i + 3] = 0;
        }
        return normalShorts;
    }

    private void normalizeOrUseFallback(Vector3d normal) {
        if (Double.isFinite(normal.x) && Double.isFinite(normal.y) && Double.isFinite(normal.z)
                && normal.lengthSquared() > 1.0e-20) {
            normal.normalize();
        } else {
            normal.set(0.0, 0.0, 1.0);
        }
    }

    protected GltfNodeBuffer convertGeometryInfo(GlTF gltf, GaiaMesh gaiaMesh, Node node) {
        int[] indices = gaiaMesh.getIndices();
        float[] positions = gaiaMesh.getFloatPositions();

        short[] unsignedShortsPositions = null;
        if (gltfOptions.isUseQuantization()) {
            unsignedShortsPositions = quantizePositions(node, positions);
        }

        float[] normals = gaiaMesh.getNormals();
        byte[] colors = gaiaMesh.getColors();
        float[] texcoords = gaiaMesh.getTexcoords();
        short[] unsignedShortsTexcoords = null;
        if (gltfOptions.isUseShortTexCoord() && texcoords != null) {
            unsignedShortsTexcoords = new short[texcoords.length];
            for (int i = 0; i < texcoords.length; i++) {
                int intValue = (int) (texcoords[i] * 65535);

                boolean overFlow = intValue < 0 || intValue > 65535;
                if (overFlow) {
                    log.debug("[WARN] The short texCoord value is out of range (0 ~ 65535): {}", intValue);
                    intValue = Math.max(0, Math.min(65535, intValue));
                }

                short shortValue = Quantization.convertSignedShortFromUnsignedShort(intValue);
                unsignedShortsTexcoords[i] = shortValue;
            }
        }

        float[] batchIds = gaiaMesh.getBatchIds();

        int vertexCount = gaiaMesh.getPositionsCount() / 3;
        boolean isOverShortVertices = vertexCount >= 65535;
        if (isOverShortVertices) {
            log.debug("[WARN] The number of short vertices count than 65535 ({})", vertexCount);
        }

        GltfNodeBuffer nodeBuffer = initNodeBuffer(gaiaMesh, isOverShortVertices);
        createBuffer(gltf, nodeBuffer);

        ByteBuffer indicesBuffer = nodeBuffer.getIndicesBuffer();
        ByteBuffer positionsBuffer = nodeBuffer.getPositionsBuffer();
        ByteBuffer normalsBuffer = nodeBuffer.getNormalsBuffer();
        ByteBuffer colorsBuffer = nodeBuffer.getColorsBuffer();
        ByteBuffer texcoordsBuffer = nodeBuffer.getTexcoordsBuffer();
        ByteBuffer batchIdBuffer = nodeBuffer.getBatchIdBuffer();

        int indicesBufferViewId = nodeBuffer.getIndicesBufferViewId();
        int positionsBufferViewId = nodeBuffer.getPositionsBufferViewId();
        int normalsBufferViewId = nodeBuffer.getNormalsBufferViewId();
        int colorsBufferViewId = nodeBuffer.getColorsBufferViewId();
        int texcoordsBufferViewId = nodeBuffer.getTexcoordsBufferViewId();
        int batchIdBufferViewId = nodeBuffer.getBatchIdBufferViewId();

        if (indicesBuffer != null) {
            for (int indicesValue : indices) {
                if (isOverShortVertices) {
                    indicesBuffer.putInt(indicesValue);
                } else {
                    short indicesValueShort = (short) indicesValue;
                    indicesBuffer.putShort(indicesValueShort);
                }
            }
        }
        if (positionsBuffer != null) {
            if (gltfOptions.isUseQuantization() && unsignedShortsPositions != null) {
                for (short position : unsignedShortsPositions) {
                    positionsBuffer.putShort(position);
                }
            } else {
                for (Float position : positions) {
                    positionsBuffer.putFloat(position);
                }
            }
        }
        if (normalsBuffer != null) {
            if (gltfOptions.isUseShortNormal()) {
                short[] normalShorts = convertShortNormals(normals);
                for (short normalShort : normalShorts) {
                    normalsBuffer.putShort(normalShort);
                }
            } else if (gltfOptions.isUseByteNormal()) {
                byte[] normalBytes = convertNormals(normals);
                for (byte normalByte : normalBytes) {
                    normalsBuffer.put(normalByte);
                }
            } else {
                for (Float normal : normals) {
                    normalsBuffer.putFloat(normal);
                }
            }
        }
        if (colorsBuffer != null) {
            for (Byte color : colors) {
                colorsBuffer.put(color);
            }
        }
        if (texcoordsBuffer != null) {
            if (gltfOptions.isUseShortTexCoord() && unsignedShortsTexcoords != null) {
                for (Short textureCoordinate : unsignedShortsTexcoords) {
                    texcoordsBuffer.putShort(textureCoordinate);
                }
            } else {
                for (Float textureCoordinate : texcoords) {
                    texcoordsBuffer.putFloat(textureCoordinate);
                }
            }
        }
        if (batchIdBuffer != null) {
            for (Float batchId : batchIds) {
                batchIdBuffer.putFloat(batchId);
            }
        }

        if (indicesBufferViewId > -1 && indices.length > 0) {
            if (isOverShortVertices) {
                int indicesAccessorId = createAccessor(gltf, indicesBufferViewId, 0, indices.length, GltfConstants.GL_UNSIGNED_INT, AccessorType.SCALAR, false);
                nodeBuffer.setIndicesAccessorId(indicesAccessorId);
            } else {
                int indicesAccessorId = createAccessor(gltf, indicesBufferViewId, 0, indices.length, GltfConstants.GL_UNSIGNED_SHORT, AccessorType.SCALAR, false);
                nodeBuffer.setIndicesAccessorId(indicesAccessorId);
            }
        }
        if (positionsBufferViewId > -1 && positions.length > 0) {
            if (gltfOptions.isUseQuantization()) {
                int verticesAccessorId = createAccessor(gltf, positionsBufferViewId, 0, positions.length / 3, GltfConstants.GL_UNSIGNED_SHORT, AccessorType.VEC3, true);
                nodeBuffer.setPositionsAccessorId(verticesAccessorId);
            } else {
                int verticesAccessorId = createAccessor(gltf, positionsBufferViewId, 0, positions.length / 3, GltfConstants.GL_FLOAT, AccessorType.VEC3, false);
                nodeBuffer.setPositionsAccessorId(verticesAccessorId);
            }
        }
        if (normalsBufferViewId > -1 && normals.length > 0) {
            if (gltfOptions.isUseShortNormal()) {
                int normalsAccessorId = createAccessor(gltf, normalsBufferViewId, 0, normals.length / 3, GltfConstants.GL_SHORT, AccessorType.VEC3, true);
                nodeBuffer.setNormalsAccessorId(normalsAccessorId);
            } else if (gltfOptions.isUseByteNormal()) {
                int normalsAccessorId = createAccessor(gltf, normalsBufferViewId, 0, normals.length / 3, GltfConstants.GL_BYTE, AccessorType.VEC3, true);
                nodeBuffer.setNormalsAccessorId(normalsAccessorId);
            } else {
                int normalsAccessorId = createAccessor(gltf, normalsBufferViewId, 0, normals.length / 3, GltfConstants.GL_FLOAT, AccessorType.VEC3, false);
                nodeBuffer.setNormalsAccessorId(normalsAccessorId);
            }
        }
        if (colorsBufferViewId > -1 && colors.length > 0) {
            int colorsAccessorId = createAccessor(gltf, colorsBufferViewId, 0, colors.length / 4, GltfConstants.GL_UNSIGNED_BYTE, AccessorType.VEC4, true);
            nodeBuffer.setColorsAccessorId(colorsAccessorId);
        }
        if (texcoordsBufferViewId > -1 && texcoords.length > 0) {
            if (gltfOptions.isUseShortTexCoord()) {
                int texcoordsAccessorId = createAccessor(gltf, texcoordsBufferViewId, 0, texcoords.length / 2, GltfConstants.GL_UNSIGNED_SHORT, AccessorType.VEC2, true);
                nodeBuffer.setTexcoordsAccessorId(texcoordsAccessorId);
            } else {
                int texcoordsAccessorId = createAccessor(gltf, texcoordsBufferViewId, 0, texcoords.length / 2, GltfConstants.GL_FLOAT, AccessorType.VEC2, false);
                nodeBuffer.setTexcoordsAccessorId(texcoordsAccessorId);
            }
        }
        if (batchIdBufferViewId > -1 && batchIds.length > 0) {
            int batchIdAccessorId = createAccessor(gltf, batchIdBufferViewId, 0, batchIds.length, GltfConstants.GL_FLOAT, AccessorType.SCALAR, false);
            nodeBuffer.setBatchIdAccessorId(batchIdAccessorId);
        }

        List<Material> materials = gltf.getMaterials();
        GaiaPrimitive gaiaPrimitive = gaiaMesh.getPrimitives().getFirst();
        MeshPrimitive primitive = createPrimitive(nodeBuffer, gaiaPrimitive, materials);
        int meshId = createMesh(gltf, primitive);
        node.setMesh(meshId);

        return nodeBuffer;
    }

    protected int padMultiple4(int value) {
        int remainder = value % 4;
        if (remainder == 0) {
            return value;
        }
        return value + (4 - remainder);
    }

    protected GltfNodeBuffer initNodeBuffer(GaiaMesh gaiaMesh, boolean isIntegerIndices) {
        GltfNodeBuffer nodeBuffer = new GltfNodeBuffer();
        int BYTE_SIZE = 1;
        int SHORT_SIZE = 2;
        int INT_SIZE = 4;
        int FLOAT_SIZE = 4;

        int indicesCapacity = gaiaMesh.getIndicesCount() * (isIntegerIndices ? INT_SIZE : SHORT_SIZE);
        int positionsCapacity = gaiaMesh.getPositionsCount() * FLOAT_SIZE;
        if (gltfOptions.isUseQuantization()) {
            int paddedPositionsCount = gaiaMesh.getPositionsCount() / 3 * 4;
            positionsCapacity = paddedPositionsCount * SHORT_SIZE;
        }
        int normalsCapacity = gaiaMesh.getNormalsCount() * FLOAT_SIZE;
        if (gltfOptions.isUseShortNormal()) {
            int paddedNormalsCount = gaiaMesh.getNormalsCount() / 3 * 4;
            normalsCapacity = paddedNormalsCount * SHORT_SIZE;
        } else if (gltfOptions.isUseByteNormal()) {
            int paddedNormalsCount = gaiaMesh.getNormalsCount() / 3 * 4;
            normalsCapacity = paddedNormalsCount * BYTE_SIZE;
        }
        int colorsCapacity = gaiaMesh.getColorsCount();
        int texcoordCapacity = gaiaMesh.getTexcoordsCount() * FLOAT_SIZE;
        if (gltfOptions.isUseShortTexCoord()) {
            texcoordCapacity = gaiaMesh.getTexcoordsCount() * SHORT_SIZE;
        }
        int batchIdCapacity = gaiaMesh.getBatchIdsCount() * FLOAT_SIZE;

        indicesCapacity = padMultiple4(indicesCapacity);
        positionsCapacity = padMultiple4(positionsCapacity);
        normalsCapacity = padMultiple4(normalsCapacity);
        colorsCapacity = padMultiple4(colorsCapacity);
        texcoordCapacity = padMultiple4(texcoordCapacity);
        batchIdCapacity = padMultiple4(batchIdCapacity);

        int bodyLength = 0;
        bodyLength += indicesCapacity;
        bodyLength += positionsCapacity;
        bodyLength += normalsCapacity;
        bodyLength += colorsCapacity;
        bodyLength += texcoordCapacity;
        bodyLength += batchIdCapacity;

        nodeBuffer.setTotalByteBufferLength(bodyLength);
        if (indicesCapacity > 0) {
            ByteBuffer indicesBuffer = ByteBuffer.allocate(indicesCapacity);
            indicesBuffer.order(ByteOrder.LITTLE_ENDIAN);
            nodeBuffer.setIndicesBuffer(indicesBuffer);
        }
        if (positionsCapacity > 0) {
            ByteBuffer positionsBuffer = ByteBuffer.allocate(positionsCapacity);
            positionsBuffer.order(ByteOrder.LITTLE_ENDIAN);
            nodeBuffer.setPositionsBuffer(positionsBuffer);
        }
        if (normalsCapacity > 0) {
            ByteBuffer normalsBuffer = ByteBuffer.allocate(normalsCapacity);
            normalsBuffer.order(ByteOrder.LITTLE_ENDIAN);
            nodeBuffer.setNormalsBuffer(normalsBuffer);
        }
        if (colorsCapacity > 0) {
            ByteBuffer colorsBuffer = ByteBuffer.allocate(colorsCapacity);
            colorsBuffer.order(ByteOrder.LITTLE_ENDIAN);
            nodeBuffer.setColorsBuffer(colorsBuffer);
        }
        if (texcoordCapacity > 0) {
            ByteBuffer texcoordsBuffer = ByteBuffer.allocate(texcoordCapacity);
            texcoordsBuffer.order(ByteOrder.LITTLE_ENDIAN);
            nodeBuffer.setTexcoordsBuffer(texcoordsBuffer);
        }
        if (batchIdCapacity > 0) {
            ByteBuffer batchIdBuffer = ByteBuffer.allocate(batchIdCapacity);
            batchIdBuffer.order(ByteOrder.LITTLE_ENDIAN);
            nodeBuffer.setBatchIdBuffer(batchIdBuffer);
        }
        return nodeBuffer;
    }

    protected Asset genAsset() {
        Asset asset = new Asset();
        asset.setGenerator("mago-3d-tiler");
        asset.setCopyright("Gaia3D, Inc.");
        asset.setVersion("1.0");
        asset.setMinVersion("1.0");
        return asset;
    }

    protected Node initNode() {
        Node rootNode = new Node();
        rootNode.setName("RootNode");

        return rootNode;
    }

    protected void initScene(GlTF gltf, Node rootNode) {
        List<Scene> scenes = new ArrayList<>();
        Scene scene = new Scene();
        List<Node> nodes = new ArrayList<>();

        nodes.add(rootNode);
        gltf.setNodes(nodes);
        scene.addNodes(gltf.getNodes().size() - 1);
        scenes.add(scene);
        gltf.setScenes(scenes);
        gltf.setScene(gltf.getScenes().size() - 1);
    }

    protected Buffer initBuffer(GlTF gltf) {
        if (gltf.getBuffers() == null) {
            Buffer buffer = new Buffer();
            gltf.addBuffers(buffer);
        }
        return gltf.getBuffers().get(0);
    }

    protected void createBuffer(GlTF gltf, GltfNodeBuffer nodeBuffer) {
        Buffer buffer = initBuffer(gltf);
        int bufferLength = buffer.getByteLength() == null ? 0 : buffer.getByteLength();
        int bufferId = 0;
        int bufferOffset = 0;
        if (nodeBuffer.getIndicesBuffer() != null) {
            ByteBuffer indicesBuffer = nodeBuffer.getIndicesBuffer();
            int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, indicesBuffer.capacity(), -1, GL20.GL_ELEMENT_ARRAY_BUFFER);
            nodeBuffer.setIndicesBufferViewId(bufferViewId);
            BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
            bufferView.setName("indices");
            bufferOffset += indicesBuffer.capacity();
        }
        if (nodeBuffer.getPositionsBuffer() != null) {
            if (gltfOptions.isUseQuantization()) {
                ByteBuffer positionsBuffer = nodeBuffer.getPositionsBuffer();
                int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, positionsBuffer.capacity(), 8, GL20.GL_ARRAY_BUFFER);
                nodeBuffer.setPositionsBufferViewId(bufferViewId);
                BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
                bufferView.setName("positions");
                bufferOffset += positionsBuffer.capacity();
            } else {
                ByteBuffer positionsBuffer = nodeBuffer.getPositionsBuffer();
                int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, positionsBuffer.capacity(), 12, GL20.GL_ARRAY_BUFFER);
                nodeBuffer.setPositionsBufferViewId(bufferViewId);
                BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
                bufferView.setName("positions");
                bufferOffset += positionsBuffer.capacity();
            }
        }
        if (nodeBuffer.getNormalsBuffer() != null) {
            if (gltfOptions.isUseShortNormal()) {
                ByteBuffer normalsBuffer = nodeBuffer.getNormalsBuffer();
                int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, normalsBuffer.capacity(), 8, GL20.GL_ARRAY_BUFFER);
                nodeBuffer.setNormalsBufferViewId(bufferViewId);
                BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
                bufferView.setName("normals");
                bufferOffset += normalsBuffer.capacity();
            } else if (gltfOptions.isUseByteNormal()) {
                ByteBuffer normalsBuffer = nodeBuffer.getNormalsBuffer();
                int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, normalsBuffer.capacity(), 4, GL20.GL_ARRAY_BUFFER);
                nodeBuffer.setNormalsBufferViewId(bufferViewId);
                BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
                bufferView.setName("normals");
                bufferOffset += normalsBuffer.capacity();
            } else {
                ByteBuffer normalsBuffer = nodeBuffer.getNormalsBuffer();
                int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, normalsBuffer.capacity(), 12, GL20.GL_ARRAY_BUFFER);
                nodeBuffer.setNormalsBufferViewId(bufferViewId);
                BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
                bufferView.setName("normals");
                bufferOffset += normalsBuffer.capacity();
            }
        }
        if (nodeBuffer.getColorsBuffer() != null) {
            ByteBuffer colorsBuffer = nodeBuffer.getColorsBuffer();
            int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, colorsBuffer.capacity(), 4, GL20.GL_ARRAY_BUFFER);
            nodeBuffer.setColorsBufferViewId(bufferViewId);
            BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
            bufferView.setName("colors");
            bufferOffset += colorsBuffer.capacity();
        }
        if (nodeBuffer.getTexcoordsBuffer() != null) {
            if (gltfOptions.isUseShortTexCoord()) {
                ByteBuffer texcoordsBuffer = nodeBuffer.getTexcoordsBuffer();
                int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, texcoordsBuffer.capacity(), 4, GL20.GL_ARRAY_BUFFER);
                nodeBuffer.setTexcoordsBufferViewId(bufferViewId);
                BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
                bufferView.setName("texcoords");
                bufferOffset += texcoordsBuffer.capacity();
            } else {
                ByteBuffer texcoordsBuffer = nodeBuffer.getTexcoordsBuffer();
                int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, texcoordsBuffer.capacity(), 8, GL20.GL_ARRAY_BUFFER);
                nodeBuffer.setTexcoordsBufferViewId(bufferViewId);
                BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
                bufferView.setName("texcoords");
                bufferOffset += texcoordsBuffer.capacity();
            }
        }
        if (nodeBuffer.getBatchIdBuffer() != null) {
            ByteBuffer batchIdBuffer = nodeBuffer.getBatchIdBuffer();
            int bufferViewId = createBufferView(gltf, bufferId, bufferLength + bufferOffset, batchIdBuffer.capacity(), 4, GL20.GL_ARRAY_BUFFER);
            nodeBuffer.setBatchIdBufferViewId(bufferViewId);
            BufferView bufferView = gltf.getBufferViews().get(bufferViewId);
            bufferView.setName("batchIds");
            bufferOffset += batchIdBuffer.capacity();
        }
        buffer.setByteLength(bufferLength + bufferOffset);
    }

    protected int createBufferView(GlTF gltf, int buffer, int offset, int length, int stride, int target) {
        BufferView bufferView = new BufferView();
        bufferView.setBuffer(buffer);
        bufferView.setByteOffset(offset);
        bufferView.setByteLength(length);
        if (target > -1) {
            bufferView.setTarget(target);
        }
        if (stride > -1) {
            bufferView.setByteStride(stride);
        }
        gltf.addBufferViews(bufferView);
        return gltf.getBufferViews().size() - 1;
    }

    protected Node createNode(GlTF gltf, Node parentNode, GaiaNode gaiaNode) {
        Node node;
        if (parentNode == null) {
            node = gltf.getNodes().get(0);
        } else {
            node = new Node();
            gltf.addNodes(node);
        }

        Matrix4d rotationMatrix = gaiaNode.getTransformMatrix();

        Quaterniond rotationQuaternion = rotationMatrix.getNormalizedRotation(new Quaterniond());
        rotationQuaternion.normalize();
        node.setRotation(new float[]{(float) rotationQuaternion.x, (float) rotationQuaternion.y, (float) rotationQuaternion.z, (float) rotationQuaternion.w});

        node.setName(gaiaNode.getName());
        return node;
    }

    /**
     * Quantizes the positions of a mesh and gives its node one matrix: the node transform (matrix or TRS) times the
     * dequantization matrix. glTF does not allow a matrix next to TRS properties.
     * @param node The node the mesh is attached to.
     * @param positions The float positions of the mesh.
     * @return The quantized positions.
     */
    protected short[] quantizePositions(Node node, float[] positions) {
        Matrix4d quantizationMatrix = Quantization.computeQuantizationMatrix(positions);
        short[] quantizedPositions = Quantization.quantizeUnsignedShorts(positions, new Matrix4d(), quantizationMatrix);
        Matrix4d nodeMatrix = new Matrix4d();
        if (node.getMatrix() != null) {
            nodeMatrix.set(node.getMatrix());
        } else {
            float[] t = node.getTranslation();
            float[] r = node.getRotation();
            float[] s = node.getScale();
            if (t != null) {
                nodeMatrix.translate(t[0], t[1], t[2]);
            }
            if (r != null) {
                nodeMatrix.rotate(new Quaterniond(r[0], r[1], r[2], r[3]));
            }
            if (s != null) {
                nodeMatrix.scale(s[0], s[1], s[2]);
            }
        }
        node.setMatrix(nodeMatrix.mul(quantizationMatrix).get(new float[16]));
        node.setTranslation(null);
        node.setRotation(null);
        node.setScale(null);
        return quantizedPositions;
    }

    protected void createMaterial(GlTF gltf, GltfBinary binary, GaiaMaterial gaiaMaterial) {
        List<GaiaTexture> diffuseTextures = gaiaMaterial.getTextures().get(TextureType.DIFFUSE);

        Material material = new Material();
        material.setName(gaiaMaterial.getName());
        if (gaiaMaterial.isDoubleSided() || gltfOptions.isDoubleSided()) {
            material.setDoubleSided(true);
        }

        // Set the alpha mode from the material state without inferring from the texture file extension.
        boolean isBlend = gaiaMaterial.isBlend();
        boolean isOpaque = gaiaMaterial.isOpaque() && !isBlend;
        if (!isOpaque) {
            float alphaCutoff = gaiaMaterial.getAlphaCutoff();
            if (isBlend) {
                material.setAlphaMode("BLEND");
            } else {
                material.setAlphaMode("MASK");
                material.setAlphaCutoff(alphaCutoff);
            }
        } else {
            material.setAlphaMode("OPAQUE");
        }

        MaterialPbrMetallicRoughness pbrMetallicRoughness = new MaterialPbrMetallicRoughness();
        if (diffuseTextures != null && !diffuseTextures.isEmpty()) {
            GaiaTexture gaiaTexture = diffuseTextures.get(0);
            int textureId = createTexture(gltf, binary, gaiaTexture);
            TextureInfo textureInfo = new TextureInfo();
            textureInfo.setIndex(textureId);

            Vector4d diffuseColor = gaiaMaterial.getDiffuseColor();
            float[] baseColorFactor = new float[]{(float) diffuseColor.x, (float) diffuseColor.y, (float) diffuseColor.z, (float) diffuseColor.w};
            pbrMetallicRoughness.setBaseColorFactor(baseColorFactor);
            //pbrMetallicRoughness.setBaseColorFactor(new float[]{1.0f, 1.0f, 1.0f, 1.0f});
            pbrMetallicRoughness.setBaseColorTexture(textureInfo);
        } else {
            Vector4d diffuseColor = gaiaMaterial.getDiffuseColor();
            float[] baseColorFactor = new float[]{(float) diffuseColor.x, (float) diffuseColor.y, (float) diffuseColor.z, (float) diffuseColor.w};
            pbrMetallicRoughness.setBaseColorFactor(baseColorFactor);
            //pbrMetallicRoughness.setBaseColorFactor(new float[]{0.0f, 1.0f, 1.0f, 1.0f});
        }
        // sources without PBR factors (OBJ, 3DS, FBX ...) stay a rough dielectric as before
        float metallic = gaiaMaterial.getMetallic();
        float roughness = gaiaMaterial.getRoughness();
        pbrMetallicRoughness.setMetallicFactor(metallic >= 0.0f ? metallic : 0.0f);
        pbrMetallicRoughness.setRoughnessFactor(roughness > 0.0f ? roughness : 1.0f);
        GaiaTexture metallicRoughnessTexture = firstTexture(gaiaMaterial, TextureType.METALNESS);
        if (metallicRoughnessTexture != null) {
            TextureInfo metallicRoughnessInfo = new TextureInfo();
            metallicRoughnessInfo.setIndex(createTexture(gltf, binary, metallicRoughnessTexture));
            pbrMetallicRoughness.setMetallicRoughnessTexture(metallicRoughnessInfo);
            // the map holds the values; factor 1 keeps them as they are
            pbrMetallicRoughness.setMetallicFactor(metallic >= 0.0f ? metallic : 1.0f);
        }
        material.setPbrMetallicRoughness(pbrMetallicRoughness);

        GaiaTexture occlusionTexture = firstTexture(gaiaMaterial, TextureType.AMBIENT_OCCLUSION);
        if (occlusionTexture != null) {
            MaterialOcclusionTextureInfo occlusionInfo = new MaterialOcclusionTextureInfo();
            occlusionInfo.setIndex(createTexture(gltf, binary, occlusionTexture));
            material.setOcclusionTexture(occlusionInfo);
        }

        GaiaTexture emissiveTexture = firstTexture(gaiaMaterial, TextureType.EMISSIVE);
        Vector4d emissiveColor = gaiaMaterial.getEmissiveColor();
        boolean hasEmissiveColor = emissiveColor != null && (emissiveColor.x > 0.0 || emissiveColor.y > 0.0 || emissiveColor.z > 0.0);
        if (emissiveTexture != null) {
            TextureInfo emissiveInfo = new TextureInfo();
            emissiveInfo.setIndex(createTexture(gltf, binary, emissiveTexture));
            material.setEmissiveTexture(emissiveInfo);
            // glTF multiplies the map by the factor, whose default is black
            material.setEmissiveFactor(hasEmissiveColor ? new float[]{(float) emissiveColor.x, (float) emissiveColor.y, (float) emissiveColor.z} : new float[]{1.0f, 1.0f, 1.0f});
        } else if (hasEmissiveColor) {
            material.setEmissiveFactor(new float[]{(float) emissiveColor.x, (float) emissiveColor.y, (float) emissiveColor.z});
        }

        List<GaiaTexture> normalsTextures = gaiaMaterial.getTextures().get(TextureType.NORMALS);
        /* Normal map texture */
        if (normalsTextures != null && !normalsTextures.isEmpty()) {
            MaterialNormalTextureInfo normalTextureInfo = new MaterialNormalTextureInfo();
            GaiaTexture gaiaTexture = normalsTextures.get(0);
            int textureId = createTexture(gltf, binary, gaiaTexture);
            normalTextureInfo.setIndex(textureId);
            normalTextureInfo.setScale(1.0f);
            material.setNormalTexture(normalTextureInfo);
        }

        // KHR_materials_unlit: the viewer shows base color (texture) as is instead of shading it by the scene light
        if (gltfOptions.isUnlit()) {
            Map<String, Object> extensions = material.getExtensions() != null ? new HashMap<>(material.getExtensions()) : new HashMap<>();
            extensions.put(ExtensionConstant.MATERIAL_UNLIT.getExtensionName(), new HashMap<String, Object>());
            material.setExtensions(extensions);
            if (gltf.getExtensionsUsed() == null || !gltf.getExtensionsUsed().contains(ExtensionConstant.MATERIAL_UNLIT.getExtensionName())) {
                gltf.addExtensionsUsed(ExtensionConstant.MATERIAL_UNLIT.getExtensionName());
            }
        }

        gltf.addMaterials(material);
    }

    private static GaiaTexture firstTexture(GaiaMaterial gaiaMaterial, TextureType type) {
        List<GaiaTexture> textures = gaiaMaterial.getTextures().get(type);
        return textures == null || textures.isEmpty() ? null : textures.getFirst();
    }

    protected int createImage(GlTF gltf, GltfBinary binary, GaiaTexture gaiaTexture) {
        String extension = FilenameUtils.getExtension(gaiaTexture.getPath());
        String mimeType = ImageUtils.getMimeTypeByExtension(extension);

        if (gltfOptions.isForceJpeg()) {
            mimeType = "image/jpeg";
        }

        Image image = new Image();
        image.setMimeType(mimeType);
        //if (globalOptions.getTilesVersion().equals("1.0")) {
        if (gltfOptions.isUriImage()) {
            String uri = convertBufferedImageToURI(gaiaTexture.getBufferedImage(), mimeType);
            image.setUri(uri);
        } else {
            byte[] imageBytes = null;
            if (gltfOptions.getKtx2Encoder() != null) {
                imageBytes = gltfOptions.getKtx2Encoder().apply(gaiaTexture.getBufferedImage());
                if (imageBytes != null) {
                    image.setMimeType(KTX2_MIME_TYPE);
                }
            }
            if (imageBytes == null) {
                imageBytes = convertBufferedImageToBytes(gaiaTexture.getBufferedImage(), mimeType);
            }

            int bufferOffset = binary.calcTotalByteBufferLength() + binary.calcTotalImageByteBufferLength();
            int bufferViewId = createBufferView(gltf, 0, bufferOffset, imageBytes.length, -1, -1);

            List<ImageBuffer> imageBuffers = binary.getImageBuffers();

            int totalStringLength = imageBytes.length;
            ByteBuffer byteBuffer = ByteBuffer.allocate(totalStringLength);
            byteBuffer.put(imageBytes);

            ImageBuffer imageBuffer = new ImageBuffer();
            imageBuffer.setByteBuffer(byteBuffer);
            imageBuffer.setByteBufferLength(totalStringLength);
            imageBuffers.add(imageBuffer);

            image.setBufferView(bufferViewId);
        }
        gltf.addImages(image);
        return gltf.getImages().size() - 1;
    }

    protected int createTexture(GlTF gltf, GltfBinary binary, GaiaTexture gaiaTexture) {
        gaiaTexture.getBufferedImage();
        int imageSource = createImage(gltf, binary, gaiaTexture);

        Texture texture = new Texture();
        texture.setSampler(0);
        texture.setName(gaiaTexture.getName());
        if (KTX2_MIME_TYPE.equals(gltf.getImages().get(imageSource).getMimeType())) {
            // no fallback image: the extension is required, as every 3D Tiles 1.1 viewer supports it
            String basisu = ExtensionConstant.TEXTURE_BASISU.getExtensionName();
            Map<String, Object> source = new HashMap<>();
            source.put("source", imageSource);
            Map<String, Object> extensions = new HashMap<>();
            extensions.put(basisu, source);
            texture.setExtensions(extensions);
            if (gltf.getExtensionsUsed() == null || !gltf.getExtensionsUsed().contains(basisu)) {
                gltf.addExtensionsUsed(basisu);
                gltf.addExtensionsRequired(basisu);
            }
        } else {
            texture.setSource(imageSource);
        }

        gltf.addTextures(texture);
        return gltf.getTextures().size() - 1;
    }

    protected int createAccessor(GlTF gltf, int bufferView, int byteOffset, int count, int componentType, AccessorType accessorType, boolean normalized) {
        Accessor accessor = new Accessor();
        accessor.setBufferView(bufferView);
        accessor.setByteOffset(byteOffset);
        accessor.setCount(count);
        accessor.setComponentType(componentType);
        accessor.setType(accessorType.name());
        accessor.setNormalized(normalized);
        gltf.addAccessors(accessor);
        return gltf.getAccessors().size() - 1;
    }

    protected Sampler genSampler() {
        // deprecated.
        Sampler sampler = new Sampler();
        sampler.setMagFilter(GL20.GL_LINEAR);
        sampler.setMinFilter(GL20.GL_LINEAR_MIPMAP_LINEAR);
        return sampler;
    }

    protected Sampler genSampler(GaiaMaterial gaiaMaterial) {
        GaiaSamplers gaiaSamplers = gaiaMaterial.getSamplers();
        if (gaiaSamplers == null) {
            // create with default values.
            gaiaSamplers = new GaiaSamplers();
        }
        Sampler sampler = new Sampler();
        sampler.setMagFilter(gaiaSamplers.getMagFilter());
        sampler.setMinFilter(gaiaSamplers.getMinFilter());
        if (gaiaSamplers.getWrapS() != GL20.GL_REPEAT) {
            sampler.setWrapS(gaiaSamplers.getWrapS());
        }
        if (gaiaSamplers.getWrapT() != GL20.GL_REPEAT) {
            sampler.setWrapT(gaiaSamplers.getWrapT());
        }
        return sampler;
    }

    protected MeshPrimitive createPrimitive(GltfNodeBuffer nodeBuffer, GaiaPrimitive gaiaPrimitive, List<Material> materials) {
        MeshPrimitive primitive = new MeshPrimitive();
        primitive.setMode(GltfConstants.GL_TRIANGLES);
        if (gaiaPrimitive.getMaterialIndex() >= 0) {
            primitive.setMaterial(gaiaPrimitive.getMaterialIndex());
        } else {
            log.warn("[WARN] The material index of the primitive is out of range. Set the default material index (0).");
            primitive.setMaterial(0);
        }
        primitive.setMaterial(gaiaPrimitive.getMaterialIndex());
        primitive.setAttributes(new HashMap<>());
        primitive.setIndices(nodeBuffer.getIndicesAccessorId());

        if (nodeBuffer.getPositionsAccessorId() > -1) {
            primitive.getAttributes().put(AttributeType.POSITION.getAccessor(), nodeBuffer.getPositionsAccessorId());
        }
        if (nodeBuffer.getNormalsAccessorId() > -1) {
            primitive.getAttributes().put(AttributeType.NORMAL.getAccessor(), nodeBuffer.getNormalsAccessorId());
        }
        if (nodeBuffer.getColorsAccessorId() > -1) {
            primitive.getAttributes().put(AttributeType.COLOR.getAccessor(), nodeBuffer.getColorsAccessorId());
        }
        if (nodeBuffer.getTexcoordsAccessorId() > -1) {
            primitive.getAttributes().put(AttributeType.TEXCOORD.getAccessor(), nodeBuffer.getTexcoordsAccessorId());
        }
        if (nodeBuffer.getBatchIdAccessorId() > -1) {
            primitive.getAttributes().put(AttributeType.BATCHID.getAccessor(), nodeBuffer.getBatchIdAccessorId());
        }

        return primitive;
    }

    protected int createMesh(GlTF gltf, MeshPrimitive primitive) {
        Mesh mesh = new Mesh();
        mesh.addPrimitives(primitive);
        gltf.addMeshes(mesh);
        return gltf.getMeshes().size() - 1;
    }

    private byte[] convertBufferedImageToBytes(BufferedImage bufferedImage, String mimeType) {
        String formatName = ImageUtils.getFormatNameByMimeType(mimeType);
        byte[] imageBytes = null;
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            assert formatName != null;

            if (gltfOptions.isForceJpeg() || mimeType.equals("image/jpeg")) {
                if (gltfOptions.isForceJpeg() && mimeType.equals("image/png")) {
                    formatName = "jpeg";
                    bufferedImage = convertTo3ByteBGR(bufferedImage);
                }

                float quality = 0.75f;
                imageBytes = writeJpeg(bufferedImage, quality);
                bufferedImage.flush();
            } else {
                ImageIO.write(bufferedImage, formatName, baos);
                imageBytes = baos.toByteArray();
                bufferedImage.flush();
            }
        } catch (IOException e) {
            log.error("[ERROR] :", e);
            log.error("[ERROR] Error writing image");
        }
        return imageBytes;
    }

    private String convertBufferedImageToURI(BufferedImage bufferedImage, String mimeType) {
        String formatName = ImageUtils.getFormatNameByMimeType(mimeType);
        String imageString = null;
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            assert formatName != null;

            if (gltfOptions.isForceJpeg() || mimeType.equals("image/jpeg")) {
                float quality = 0.75f;
                imageString = convertBase64JpegText(bufferedImage, quality);
            } else {
                ImageIO.write(bufferedImage, formatName, baos);
                byte[] bytes = baos.toByteArray();
                imageString = convertBase64ImageText(bytes, mimeType);
                bufferedImage.flush();
            }
        } catch (IOException e) {
            log.error("[ERROR] :", e);
            log.error("[ERROR] Error writing image");
        }
        return imageString;
    }

    private BufferedImage convertTo3ByteBGR(BufferedImage image) {
        if (image.getType() == BufferedImage.TYPE_3BYTE_BGR) {
            return image;
        }
        BufferedImage convertedImage = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_3BYTE_BGR);
        Graphics2D graphics = convertedImage.createGraphics();
        graphics.drawImage(image, 0, 0, null);
        graphics.dispose();
        return convertedImage;
    }

    private byte[] writeJpeg(BufferedImage bufferedImage, float quality) {
        ByteArrayOutputStream baos = null;
        ImageOutputStream ios = null;
        try {
            baos = new ByteArrayOutputStream();
            ios = ImageIO.createImageOutputStream(baos);

            // Image compression
            Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
            ImageWriter writer = writers.next();
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);

            bufferedImage = convertTo3ByteBGR(bufferedImage);

            writer.write(null, new IIOImage(bufferedImage, null, null), param); // 5
            byte[] bytes = baos.toByteArray();
            bufferedImage.flush();

            baos.close();
            ios.close();
            return bytes;
        } catch (IOException e) {
            log.error("[ERROR] :", e);
            log.error("[ERROR] Error writing jpeg image");
            try {
                baos.close();
            } catch (IOException ex) {
                log.error("[ERROR] :", ex);
            }
            if (ios != null) {
                try {
                    ios.close();
                } catch (IOException ex) {
                    log.error("[ERROR] :", ex);
                }
            }
        }
        return null;
    }

    private String convertBase64ImageText(byte[] bytes, String mimeType) {
        return "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }

    private String convertBase64JpegText(BufferedImage bufferedImage, float quality) {
        byte[] bytes = writeJpeg(bufferedImage, quality);
        return convertBase64ImageText(bytes, "image/jpeg");
    }
}
