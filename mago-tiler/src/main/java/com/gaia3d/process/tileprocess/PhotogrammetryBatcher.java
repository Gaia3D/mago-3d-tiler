package com.gaia3d.process.tileprocess;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gaia3d.basic.exchangable.GaiaSet;
import com.gaia3d.basic.model.GaiaAttribute;
import com.gaia3d.basic.model.GaiaNode;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.command.mago.GlobalConstants;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.command.mago.MeshCompression;
import com.gaia3d.command.mago.TextureCompression;
import com.gaia3d.converter.gltf.DracoMeshCompressor;
import com.gaia3d.converter.gltf.Ktx2TextureEncoder;
import com.gaia3d.converter.gltf.GltfWriterOptions;
import com.gaia3d.converter.gltf.tiles.BatchedModelGltfWriter;
import com.gaia3d.io.LittleEndianDataOutputStream;
import com.gaia3d.process.postprocess.batch.GaiaBatchTableMap;
import com.gaia3d.process.postprocess.instance.GaiaFeatureTable;
import com.gaia3d.process.tileprocess.tile.ContentInfo;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import com.gaia3d.util.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.joml.Matrix3d;
import org.joml.Matrix4d;
import org.lwjgl.BufferUtils;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

@Slf4j
public class PhotogrammetryBatcher {
    private static final String MAGIC = "glb";
    private static final int VERSION = 1;
    private final BatchedModelGltfWriter gltfWriter;
    private final UnaryOperator<byte[]> meshCompressor;

    public PhotogrammetryBatcher() {
        GltfWriterOptions gltfOptions = GltfWriterOptions.builder()
                .build();
        GlobalOptions globalOptions = GlobalOptions.getInstance();
        // 1.0 writes images as data URIs, KTX2 needs them embedded in a buffer view
        if ("1.0".equals(globalOptions.getTilesVersion()) && globalOptions.getTextureCompression() != TextureCompression.KTX2) {
            gltfOptions.setUriImage(true);
        }
        if (globalOptions.isUseQuantization()) {
            gltfOptions.setUseQuantization(true);
        }
        if (globalOptions.isUnlit()) {
            gltfOptions.setUnlit(true);
        }
        if (globalOptions.getTextureCompression() == TextureCompression.KTX2) {
            gltfOptions.setKtx2Encoder(new Ktx2TextureEncoder(GlobalConstants.DEFAULT_KTX2_ETC1S_QUALITY, GlobalConstants.DEFAULT_KTX2_ETC1S_COMPRESSION_LEVEL,
                    Runtime.getRuntime().availableProcessors() / Math.max(1, globalOptions.getMultiThreadCount())));
        }
        boolean draco = globalOptions.getMeshCompression() == MeshCompression.DRACO;
        if (globalOptions.isPhotogrammetry()) {
            gltfOptions.setForceJpeg(true);
            if (!draco) {
                gltfOptions.setUseQuantization(true);
                gltfOptions.setUseShortTexCoord(true);
                gltfOptions.setUseByteNormal(true);
            }
        }
        gltfWriter = new BatchedModelGltfWriter(gltfOptions);
        meshCompressor = draco ? new DracoMeshCompressor(GlobalConstants.DEFAULT_DRACO_POSITION_BITS,
                GlobalConstants.DEFAULT_DRACO_TEXCOORD_BITS, GlobalConstants.DEFAULT_DRACO_COLOR_BITS) : null;
    }

    public ContentInfo runV2(ContentInfo contentInfo, GaiaScene scene) {
        GlobalOptions globalOptions = GlobalOptions.getInstance();
        String nodeCode = contentInfo.getNodeCode();

        List<TileInfo> tileInfos = contentInfo.getTileInfos();
        int batchLength = tileInfos.size();

        /* create FeatureTable */
        GaiaFeatureTable featureTable = new GaiaFeatureTable();
        featureTable.setBatchLength(batchLength);
        if (!globalOptions.isClassicTransformMatrix()) {
            /* relative to center */
            Matrix4d worldTransformMatrix = contentInfo.getTransformMatrix();
            Matrix3d rotationMatrix3d = worldTransformMatrix.get3x3(new Matrix3d());
            Matrix3d xRotationMatrix3d = new Matrix3d();
            xRotationMatrix3d.identity();
            xRotationMatrix3d.rotateX(Math.toRadians(-90));
            xRotationMatrix3d.mul(rotationMatrix3d, rotationMatrix3d);
            Matrix4d rotationMatrix4d = new Matrix4d(rotationMatrix3d);

            GaiaNode rootNode = scene.getNodes()
                    .get(0); // z-up
            Matrix4d sceneTransformMatrix = rootNode.getTransformMatrix();
            rotationMatrix4d.mul(sceneTransformMatrix, sceneTransformMatrix);

            Double[] rtcCenter = new Double[3];
            rtcCenter[0] = worldTransformMatrix.m30();
            rtcCenter[1] = worldTransformMatrix.m31();
            rtcCenter[2] = worldTransformMatrix.m32();
            featureTable.setRtcCenter(rtcCenter);
        }

        File outputFile = new File(globalOptions.getOutputPath());
        Path outputRoot = outputFile.toPath()
                .resolve("data");
        if (!outputRoot.toFile()
                .exists() && outputRoot.toFile()
                .mkdir()) {
            log.debug("[Create][data] Created output data directory,", outputRoot);
        }

        /* create BatchTable */
        GaiaBatchTableMap<String, List<String>> batchTableMap = new GaiaBatchTableMap<>();
        AtomicInteger batchIdIndex = new AtomicInteger(0);
        tileInfos.forEach((tileInfo) -> {
            GaiaAttribute attribute = tileInfo.getScene()
                    .getAttribute();
            Map<String, String> attributes = attribute.getAttributes();
            String UUID = attribute.getIdentifier()
                    .toString();
            String FileName = attribute.getFileName();
            String NodeName = attribute.getNodeName();

            UUID = StringUtils.convertUTF8(UUID);
            FileName = StringUtils.convertUTF8(FileName);
            NodeName = StringUtils.convertUTF8(NodeName);

            batchTableMap.computeIfAbsent("id", k -> new ArrayList<>());
            batchTableMap.get("id").add(UUID);

            batchTableMap.computeIfAbsent("FileName", k -> new ArrayList<>());
            batchTableMap.get("FileName").add(FileName);

            batchTableMap.computeIfAbsent("NodeName", k -> new ArrayList<>());
            batchTableMap.get("NodeName").add(NodeName);

            batchTableMap.computeIfAbsent("BatchId", k -> new ArrayList<>());
            batchTableMap.get("BatchId").add(String.valueOf(batchIdIndex.getAndIncrement()));

            attributes.forEach((key, value) -> {
                String utf8Value = StringUtils.convertUTF8(value);
                batchTableMap.computeIfAbsent(key, k -> new ArrayList<>());
                batchTableMap.get(key).add(utf8Value);
            });
        });

        String glbFileName = nodeCode + "." + MAGIC;
        File glbOutputFile = outputRoot.resolve(glbFileName).toFile();
        if (globalOptions.isPhotogrammetry()) {
            scene.deleteNormals();
        }

//        gltfOptions.setForceJpeg(true);
//        gltfOptions.setUseQuantization(true);
//        gltfOptions.setUseShortTexCoord(true);
//        gltfOptions.setUseByteNormal(true);

        if (meshCompressor != null) {
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            gltfWriter.writeGlb(scene, byteArrayOutputStream, featureTable, batchTableMap);
            try {
                Files.write(glbOutputFile.toPath(), meshCompressor.apply(byteArrayOutputStream.toByteArray()));
            } catch (IOException e) {
                log.error("[ERROR] Failed to write glb file.", e);
            }
        } else {
            gltfWriter.writeGlb(scene, glbOutputFile, featureTable, batchTableMap);
        }
        return contentInfo;
    }

    public ContentInfo runV1(ContentInfo contentInfo, GaiaScene scene) {
        GlobalOptions globalOptions = GlobalOptions.getInstance();

        //GaiaBatcher gaiaBatcher = new GaiaBatcher();
        //GaiaSet batchedSet = gaiaBatcher.runBatching(contentInfo.getTileInfos(), contentInfo.getNodeCode(), contentInfo.getLod());

        int featureTableJSONByteLength;
        int batchTableJSONByteLength;
        String featureTableJson;
        String batchTableJson;
        String nodeCode = contentInfo.getNodeCode();

        List<TileInfo> tileInfos = contentInfo.getTileInfos();
        int batchLength = tileInfos.size();

        List<String> uuidList = new ArrayList<>();
        List<String> nameList = new ArrayList<>();
        List<String> fileNameList = new ArrayList<>();
        List<String> nodeNameList = new ArrayList<>();

        tileInfos.forEach((tileInfo) -> {
            GaiaAttribute attribute = tileInfo.getScene().getAttribute();
            Map<String, String> attributes = attribute.getAttributes();

            String uuid = attributes.getOrDefault("geometry", "DefaultName");
            String name = attributes.getOrDefault("name", "DefaultName");
            String fileName = attribute.getFileName();
            String nodeName = attribute.getNodeName();

            uuidList.add(uuid);
            nameList.add(name);
            fileNameList.add(fileName);
            nodeNameList.add(nodeName);
        });

//        if (batchedSet == null) {
//            log.error("[ERROR] BatchedSet is null, return null.");
//            return contentInfo;
//        }

        /* FeatureTable */
        GaiaFeatureTable featureTable = new GaiaFeatureTable();
        featureTable.setBatchLength(batchLength);
        if (!globalOptions.isClassicTransformMatrix()) {
            /* relative to center */
            Matrix4d worldTransformMatrix = contentInfo.getTransformMatrix();
            Matrix3d rotationMatrix3d = worldTransformMatrix.get3x3(new Matrix3d());
            Matrix3d xRotationMatrix3d = new Matrix3d();
            xRotationMatrix3d.identity();
            xRotationMatrix3d.rotateX(Math.toRadians(-90));
            xRotationMatrix3d.mul(rotationMatrix3d, rotationMatrix3d);
            Matrix4d rotationMatrix4d = new Matrix4d(rotationMatrix3d);

            GaiaNode rootNode = scene.getNodes().get(0); // z-up
            Matrix4d sceneTransformMatrix = rootNode.getTransformMatrix();
            rotationMatrix4d.mul(sceneTransformMatrix, sceneTransformMatrix);

            Double[] rtcCenter = new Double[3];
            rtcCenter[0] = worldTransformMatrix.m30();
            rtcCenter[1] = worldTransformMatrix.m31();
            rtcCenter[2] = worldTransformMatrix.m32();
            featureTable.setRtcCenter(rtcCenter);
        }

        File outputFile = new File(globalOptions.getOutputPath());
        Path outputRoot = outputFile.toPath().resolve("data");
        if (!outputRoot.toFile().exists() && outputRoot.toFile().mkdir()) {
            log.debug("[Create][data] Created output data directory,", outputRoot);
        }

        byte[] glbBytes;
        if (globalOptions.isGlb()) {
            String glbFileName = nodeCode + ".glb";
            File glbOutputFile = outputRoot.resolve(glbFileName).toFile();
            this.gltfWriter.writeGlb(scene, glbOutputFile);
            glbBytes = readGlb(glbOutputFile);
        } else {
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            this.gltfWriter.writeGlb(scene, byteArrayOutputStream);
            glbBytes = byteArrayOutputStream.toByteArray();
        }
        if (meshCompressor != null) {
            glbBytes = meshCompressor.apply(glbBytes);
            if (globalOptions.isGlb()) {
                try {
                    Files.write(outputRoot.resolve(nodeCode + ".glb"), glbBytes);
                } catch (IOException e) {
                    log.error("[ERROR] Failed to write glb file.", e);
                }
            }
        }
        scene = null;

        /* BatchTable */
        GaiaBatchTableMap<String, List<String>> batchTableMap = new GaiaBatchTableMap<>();
        AtomicInteger batchIdIndex = new AtomicInteger(0);
        tileInfos.forEach((tileInfo) -> {
            GaiaAttribute attribute = tileInfo.getScene().getAttribute();
            Map<String, String> attributes = attribute.getAttributes();
            GaiaSet set = tileInfo.getSet();

            String UUID = attribute.getIdentifier().toString();
            String FileName = attribute.getFileName();
            String NodeName = attribute.getNodeName();

            UUID = StringUtils.convertUTF8(UUID);
            FileName = StringUtils.convertUTF8(FileName);
            NodeName = StringUtils.convertUTF8(NodeName);

            batchTableMap.computeIfAbsent("UUID", k -> new ArrayList<>());

            batchTableMap.get("UUID").add(UUID);

            batchTableMap.computeIfAbsent("FileName", k -> new ArrayList<>());
            batchTableMap.get("FileName").add(FileName);

            batchTableMap.computeIfAbsent("NodeName", k -> new ArrayList<>());
            batchTableMap.get("NodeName").add(NodeName);

            batchTableMap.computeIfAbsent("BatchId", k -> new ArrayList<>());
            batchTableMap.get("BatchId").add(String.valueOf(batchIdIndex.getAndIncrement()));

            attributes.forEach((key, value) -> {
                String utf8Value = StringUtils.convertUTF8(value);
                batchTableMap.computeIfAbsent(key, k -> new ArrayList<>());
                batchTableMap.get(key).add(utf8Value);
            });
        });

        ObjectMapper objectMapper = new ObjectMapper();
        if (!globalOptions.isDebug()) {
            objectMapper.getFactory().configure(JsonWriteFeature.ESCAPE_NON_ASCII.mappedFeature(), true);
        }
        try {
            String featureTableText = StringUtils.doPadding8Bytes(objectMapper.writeValueAsString(featureTable));
            featureTableJson = featureTableText;
            featureTableJSONByteLength = featureTableText.length();

            String batchTableText = StringUtils.doPadding8Bytes(objectMapper.writeValueAsString(batchTableMap));
            batchTableJson = batchTableText;
            batchTableJSONByteLength = batchTableText.length();
        } catch (JsonProcessingException e) {
            log.error("[ERROR] :", e);
            throw new RuntimeException(e);
        }

        int byteLength = 28 + featureTableJSONByteLength + batchTableJSONByteLength + glbBytes.length;
        boolean isFeatureTableAligned = (28 + featureTableJSONByteLength) % 8 == 0;
        int featureTablePadLength = 0;
        if (!isFeatureTableAligned) {
            featureTablePadLength = 8 - ((28 + featureTableJSONByteLength) % 8);
            byteLength += featureTablePadLength;
            featureTableJSONByteLength += featureTablePadLength;
        }
        boolean isFileAligned = byteLength % 8 == 0;
        int lastPadLength = 0;
        if (!isFileAligned) {
            lastPadLength = 8 - (byteLength % 8);
            byteLength += lastPadLength;
        }

        File b3dmOutputFile = outputRoot.resolve(nodeCode + "." + MAGIC).toFile();
        try (LittleEndianDataOutputStream stream = new LittleEndianDataOutputStream(new BufferedOutputStream(new FileOutputStream(b3dmOutputFile)))) {
            // 28-byte header (first 20 bytes)
            stream.writePureText(MAGIC);
            stream.writeInt(VERSION);
            stream.writeInt(byteLength);
            stream.writeInt(featureTableJSONByteLength);
            int featureTableBinaryByteLength = 0;
            stream.writeInt(featureTableBinaryByteLength);

            stream.writeInt(batchTableJSONByteLength);
            int batchTableBinaryByteLength = 0;
            stream.writeInt(batchTableBinaryByteLength);
            // 28-byte header (next 8 bytes)
            stream.writePureText(featureTableJson);
            if (featureTablePadLength > 0) {
                byte[] featureTablePadding = new byte[featureTablePadLength];
                for (int i = 0; i < featureTablePadLength; i++) {
                    featureTablePadding[i] = 0x20;
                }
                stream.write(featureTablePadding);
            }
            stream.writePureText(batchTableJson);
            stream.write(glbBytes);
            glbBytes = null;
            if (lastPadLength > 0) {
                byte[] filePadding = new byte[lastPadLength];
                for (int i = 0; i < lastPadLength; i++) {
                    filePadding[i] = 0x20;
                }
                stream.write(filePadding);
            }
        } catch (Exception e) {
            log.error("[ERROR] :", e);
        }
        return contentInfo;
    }

    private byte[] readGlb(File glbOutputFile) {
        ByteBuffer byteBuffer = readFile(glbOutputFile, true);
        byte[] bytes = new byte[byteBuffer.remaining()];
        byteBuffer.get(bytes);
        return bytes;
    }

    public ByteBuffer readFile(File file, boolean flip) {
        Path path = file.toPath();
        try (var is = new BufferedInputStream(Files.newInputStream(path))) {
            int size = (int) Files.size(path);
            ByteBuffer byteBuffer = BufferUtils.createByteBuffer(size);

            int bufferSize = 8192;
            bufferSize = Math.min(size, bufferSize);
            byte[] buffer = new byte[bufferSize];
            while (buffer.length > 0 && is.read(buffer) != -1) {
                byteBuffer.put(buffer);
                if (is.available() < bufferSize) {
                    buffer = new byte[is.available()];
                }
            }
            if (flip) {byteBuffer.flip();}
            return byteBuffer;
        } catch (IOException e) {
            log.error("[ERROR] FileUtils.readBytes: " + e.getMessage());
        }
        return null;
    }
}
