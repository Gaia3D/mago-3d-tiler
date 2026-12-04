package com.gaia3d.process.postprocess.instance;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gaia3d.basic.exchangable.GaiaSet;
import com.gaia3d.basic.model.GaiaAttribute;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.command.mago.GlobalConstants;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.command.mago.MeshCompression;
import com.gaia3d.command.mago.TextureCompression;
import com.gaia3d.converter.gltf.DracoMeshCompressor;
import com.gaia3d.converter.gltf.GltfWriter;
import com.gaia3d.converter.gltf.GltfWriterOptions;
import com.gaia3d.converter.gltf.Ktx2TextureEncoder;
import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.io.LittleEndianDataOutputStream;
import com.gaia3d.process.postprocess.ContentModel;
import com.gaia3d.process.postprocess.batch.GaiaBatchTableMap;
import com.gaia3d.process.postprocess.batch.GaiaBatcher;
import com.gaia3d.process.postprocess.pointcloud.ByteAddress;
import com.gaia3d.process.preprocess.GaiaZUpTransformer;
import com.gaia3d.process.tileprocess.tile.ContentInfo;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import com.gaia3d.util.GlobeUtils;
import com.gaia3d.util.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.joml.Matrix3d;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

@Slf4j
public class Instanced3DModel implements ContentModel {
    private static final String MAGIC = "i3dm";
    private static final int VERSION = 1;
    private final GltfWriter gltfWriter;
    private final UnaryOperator<byte[]> meshCompressor;

    public Instanced3DModel() {
        GltfWriterOptions gltfOptions = GltfWriterOptions.builder()
                .build();
        GlobalOptions globalOptions = GlobalOptions.getInstance();
        if (globalOptions.isUseQuantization()) {
            gltfOptions.setUseQuantization(true);
        }
        // 1.0 writes images as data URIs, KTX2 needs them embedded in a buffer view
        if ("1.0".equals(globalOptions.getTilesVersion()) && globalOptions.getTextureCompression() != TextureCompression.KTX2) {
            gltfOptions.setUriImage(true);
        }
        if (globalOptions.isUnlit()) {
            gltfOptions.setUnlit(true);
        }
        if (globalOptions.getTextureCompression() == TextureCompression.KTX2) {
            gltfOptions.setKtx2Encoder(new Ktx2TextureEncoder(GlobalConstants.DEFAULT_KTX2_ETC1S_QUALITY, GlobalConstants.DEFAULT_KTX2_ETC1S_COMPRESSION_LEVEL,
                    1)); // --multiThreadCount contents are written at once, one encoder thread each
        }
        if (globalOptions.getMeshCompression() == MeshCompression.DRACO) {
            this.meshCompressor = new DracoMeshCompressor(GlobalConstants.DEFAULT_DRACO_POSITION_BITS,
                    GlobalConstants.DEFAULT_DRACO_TEXCOORD_BITS, GlobalConstants.DEFAULT_DRACO_COLOR_BITS);
        } else {
            this.meshCompressor = null;
        }

        this.gltfWriter = new GltfWriter(gltfOptions);
    }

    @Override
    public ContentInfo run(ContentInfo contentInfo) {
        int featureTableJSONByteLength = 0;
        int batchTableJSONByteLength = 0;
        String featureTableJson = "";
        String batchTableJson = "";
        int gltfFormat = 0;

        String nodeCode = contentInfo.getNodeCode();

        List<TileInfo> tileInfos = contentInfo.getTileInfos();
        int instanceLength = tileInfos.size();

        float[] positions = new float[instanceLength * 3];
        float[] normalUps = new float[instanceLength * 3];
        float[] normalRights = new float[instanceLength * 3];
        // SCALE_NON_UNIFORM only when an instance has different scales along its axes
        boolean nonUniformScale = tileInfos.stream().map(TileInfo::getTileTransformInfo)
                .anyMatch(info -> info.getScaleX() != info.getScaleY() || info.getScaleY() != info.getScaleZ());
        float[] scales = new float[nonUniformScale ? instanceLength * 3 : instanceLength];
        short[] batchId = new short[instanceLength];

        Vector3d center = contentInfo.getBoundingBox().getCenter();
        Vector3d centerWorldCoordinate = GlobeUtils.geographicToCartesianWgs84(center);
        Matrix4d transformMatrix = GlobeUtils.transformMatrixAtCartesianPointWgs84(centerWorldCoordinate);

        int positionIndex = 0;
        int normalUpIndex = 0;
        int normalRightIndex = 0;
        int scaleIndex = 0;
        int batchIdIndex = 0;
        for (TileInfo tileInfo : tileInfos) {
            //y-up
            Vector3d normalUp = new Vector3d(0, 1, 0);
            Vector3d normalRight = new Vector3d(1, 0, 0);

            // GPS Coordinates
            TileTransformInfo tileTransformInfo = tileInfo.getTileTransformInfo();
            Vector3d position = tileTransformInfo.getPosition();
            Vector3d positionWorldCoordinate = GlobeUtils.geographicToCartesianWgs84(position);
            Vector3d localPosition = positionWorldCoordinate.sub(centerWorldCoordinate, new Vector3d());

            Vector3d localPositionYUp = new Vector3d(localPosition.x, localPosition.y, localPosition.z);
            // the placement orientation (heading, tilt, roll) in the east-north-up frame at the instance
            Matrix3d rotation = GlobeUtils.transformMatrixAtCartesianPointWgs84(positionWorldCoordinate).get3x3(new Matrix3d())
                    .mul(tileTransformInfo.toOrientationMatrix().get3x3(new Matrix3d()));
            normalUp = rotation.transform(normalUp);
            normalRight = rotation.transform(normalRight);


            positions[positionIndex++] = (float) localPositionYUp.x;
            positions[positionIndex++] = (float) localPositionYUp.y;
            positions[positionIndex++] = (float) localPositionYUp.z;

            normalUps[normalUpIndex++] = (float) normalUp.x;
            normalUps[normalUpIndex++] = (float) normalUp.y;
            normalUps[normalUpIndex++] = (float) normalUp.z;

            normalRights[normalRightIndex++] = (float) normalRight.x;
            normalRights[normalRightIndex++] = (float) normalRight.y;
            normalRights[normalRightIndex++] = (float) normalRight.z;

            if (nonUniformScale) {
                // the scales are along the instance axes, which are the model axes after its Y-up to Z-up turn
                scales[scaleIndex++] = (float) tileTransformInfo.getScaleX();
                scales[scaleIndex++] = (float) tileTransformInfo.getScaleZ();
                scales[scaleIndex++] = (float) tileTransformInfo.getScaleY();
            } else {
                scales[scaleIndex++] = (float) tileTransformInfo.getScaleZ();
            }

            batchId[batchIdIndex] = (short) batchIdIndex++;
        }

        Instanced3DModelBinary instanced3DModelBinary = new Instanced3DModelBinary();
        instanced3DModelBinary.setPositions(positions);
        instanced3DModelBinary.setNormalUps(normalUps);
        instanced3DModelBinary.setNormalRights(normalRights);
        instanced3DModelBinary.setScales(scales);

        GlobalOptions globalOptions = GlobalOptions.getInstance();
        File outputFile = new File(globalOptions.getOutputPath());
        Path outputRoot = outputFile.toPath().resolve("data");
        if (!outputRoot.toFile().exists() && outputRoot.toFile().mkdir()) {
            log.debug("[Create][data] Created output data directory, {}", outputRoot);
        }

        byte[] positionBytes = instanced3DModelBinary.getPositionBytes();
        byte[] normalUpBytes = instanced3DModelBinary.getNormalUpBytes();
        byte[] normalRightBytes = instanced3DModelBinary.getNormalRightBytes();
        byte[] scaleBytes = instanced3DModelBinary.getScaleBytes();

        byte[] featureTableBytes = new byte[positionBytes.length + normalUpBytes.length + normalRightBytes.length + scaleBytes.length];
        System.arraycopy(positionBytes, 0, featureTableBytes, 0, positionBytes.length);
        System.arraycopy(normalUpBytes, 0, featureTableBytes, positionBytes.length, normalUpBytes.length);
        System.arraycopy(normalRightBytes, 0, featureTableBytes, positionBytes.length + normalUpBytes.length, normalRightBytes.length);
        System.arraycopy(scaleBytes, 0, featureTableBytes, positionBytes.length + normalUpBytes.length + normalRightBytes.length, scaleBytes.length);

        GaiaFeatureTable featureTable = new GaiaFeatureTable();
        if (!globalOptions.isClassicTransformMatrix()) {
            Double[] rtcCenter = new Double[3];
            rtcCenter[0] = transformMatrix.m30();
            rtcCenter[1] = transformMatrix.m31();
            rtcCenter[2] = transformMatrix.m32();
            featureTable.setRtcCenter(rtcCenter);
        }

        featureTable.setInstancesLength(instanceLength);
        featureTable.setEastNorthUp(false);
        featureTable.setPosition(new ByteAddress(0));
        featureTable.setNormalUp(new ByteAddress(positionBytes.length));
        featureTable.setNormalRight(new ByteAddress(positionBytes.length + normalUpBytes.length));
        ByteAddress scaleAddress = new ByteAddress(positionBytes.length + normalUpBytes.length + normalRightBytes.length);
        if (nonUniformScale) {
            featureTable.setScaleNonUniform(scaleAddress);
        } else {
            featureTable.setScale(scaleAddress);
        }

        int lod = contentInfo.getLod().getLevel();

        GaiaBatchTableMap<String, List<String>> batchTableMap = new GaiaBatchTableMap<>();
        int batchTableIndex = 0;
        for (TileInfo tileInfo : tileInfos) {
            GaiaAttribute attribute = tileInfo.getScene().getAttribute();
            Map<String, String> attributes = tileInfo.getTileTransformInfo().getProperties();

            String uuid = attribute.getIdentifier().toString();
            String fileName = attribute.getFileName();
            String nodeName = attribute.getNodeName();

            uuid = StringUtils.convertUTF8(uuid);
            fileName = StringUtils.convertUTF8(fileName);
            nodeName = StringUtils.convertUTF8(nodeName);

            batchTableMap.computeIfAbsent("UUID", k -> new ArrayList<>());
            batchTableMap.get("UUID").add(uuid);

            batchTableMap.computeIfAbsent("FileName", k -> new ArrayList<>());
            batchTableMap.get("FileName").add(fileName);

            batchTableMap.computeIfAbsent("NodeName", k -> new ArrayList<>());
            batchTableMap.get("NodeName").add(nodeName);

            batchTableMap.computeIfAbsent("BatchId", k -> new ArrayList<>());
            batchTableMap.get("BatchId").add(String.valueOf(batchId[batchTableIndex++]));

            batchTableMap.computeIfAbsent("LOD", k -> new ArrayList<>());
            batchTableMap.get("LOD").add(String.valueOf(lod));

            if (attributes != null) {
                Map<String, String> utf8Attributes = new LinkedHashMap<>();
                attributes.forEach((key, value) -> utf8Attributes.put(key, StringUtils.convertUTF8(value)));
                GaiaBatchTableMap.addAttributes(batchTableMap, utf8Attributes);
            }
        }
        GaiaBatchTableMap.fillRows(batchTableMap);

        ObjectMapper objectMapper = new ObjectMapper();
        if (!globalOptions.isDebug()) {
            objectMapper.getFactory().configure(JsonWriteFeature.ESCAPE_NON_ASCII.mappedFeature(), true);
        }
        objectMapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        try {
            featureTableJson = StringUtils.doPadding8Bytes(objectMapper.writeValueAsString(featureTable));
            batchTableJson = StringUtils.doPadding8Bytes(objectMapper.writeValueAsString(batchTableMap));
        } catch (JsonProcessingException e) {
            log.error("[ERROR] :", e);
            throw new RuntimeException(e);
        }
        featureTableJSONByteLength = featureTableJson.length();
        int featureTableBinaryByteLength = featureTableBytes.length;

        batchTableJSONByteLength = batchTableJson.length();
        int batchTableBinaryByteLength = 0;

        String gltfUrl = "instance-" + lod + ".glb";
        int byteLength = 32 + featureTableJSONByteLength + featureTableBinaryByteLength + batchTableJSONByteLength + batchTableBinaryByteLength + gltfUrl.length();

        File gltfOutputFile = outputRoot.resolve(gltfUrl).toFile();
        if (!gltfOutputFile.exists()) {
            createInstance(gltfOutputFile, contentInfo, tileInfos.getFirst());
        }

        boolean isFeatureTableAligned = (32 + featureTableJSONByteLength) % 8 == 0;
        int featureTablePadLength = 0;
        if (!isFeatureTableAligned) {
            featureTablePadLength = 8 - ((32 + featureTableJSONByteLength) % 8);
            byteLength += featureTablePadLength;
            featureTableJSONByteLength += featureTablePadLength;
            log.info("FeatureTable padded length: {}", featureTablePadLength);
        }

        boolean featureTableBinaryAligned = featureTableBinaryByteLength % 8 == 0;
        int featureTableBinaryPadLength = 0;
        if (!featureTableBinaryAligned) {
            featureTableBinaryPadLength = 8 - (featureTableBinaryByteLength % 8);
            byteLength += featureTableBinaryPadLength;
            featureTableBinaryByteLength += featureTableBinaryPadLength;
        }

        boolean urlAligned = (gltfUrl.length()) % 8 == 0;
        int urlPadLength = 0;
        if (!urlAligned) {
            urlPadLength = 8 - (gltfUrl.length() % 8);
            byteLength += urlPadLength;
        }

        boolean isFileAligned = byteLength % 8 == 0;
        int lastPadLength = 0;
        if (!isFileAligned) {
            lastPadLength = 8 - (byteLength % 8);
            byteLength += lastPadLength;
        }

        File i3dmOutputFile = contentInfo.resolveContentFile(outputRoot, MAGIC);
        try (LittleEndianDataOutputStream stream = new LittleEndianDataOutputStream(new BufferedOutputStream(new FileOutputStream(i3dmOutputFile)))) {
            // 32-byte header (first 20 bytes)
            stream.writePureText(MAGIC);
            stream.writeInt(VERSION);
            stream.writeInt(byteLength);
            stream.writeInt(featureTableJSONByteLength);
            stream.writeInt(featureTableBinaryByteLength);

            // 32-byte header (next 12 bytes)
            stream.writeInt(batchTableJSONByteLength);
            //stream.writeInt(0);
            stream.writeInt(batchTableBinaryByteLength);
            stream.writeInt(gltfFormat);

            // body
            stream.writePureText(featureTableJson);
            if (featureTablePadLength > 0) {
                byte[] featureTablePadding = new byte[featureTablePadLength];
                for (int i = 0; i < featureTablePadLength; i++) {
                    featureTablePadding[i] = 0x20;
                }
                stream.write(featureTablePadding);
            }
            stream.write(featureTableBytes);
            if (featureTableBinaryPadLength > 0) {
                byte[] featureTableBinaryPadding = new byte[featureTableBinaryPadLength];
                for (int i = 0; i < featureTableBinaryPadLength; i++) {
                    featureTableBinaryPadding[i] = 0x00;
                }
                stream.write(featureTableBinaryPadding);
            }

            stream.writePureText(batchTableJson);
            //stream.write(new byte[0]);
            stream.writePureText(gltfUrl);// padding
            if (urlPadLength > 0) {
                byte[] urlPadding = new byte[urlPadLength];
                for (int i = 0; i < urlPadLength; i++) {
                    urlPadding[i] = 0x20;
                }
                stream.write(urlPadding);
            }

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

    private synchronized void createInstance(File file, ContentInfo contentInfo, TileInfo tileInfo) {
        try {
            if (!file.exists()) {
                log.info("[Create][Instance] Create instance file : {}", file.getName());
                GaiaScene firstGaiaScene = tileInfo.getScene();
                firstGaiaScene = firstGaiaScene.clone();
                // the model is Z-up in the tiler, the glTF of an instance is Y-up
                GaiaZUpTransformer.toGltfYUp(firstGaiaScene);

                GaiaSet set = GaiaSet.fromGaiaScene(firstGaiaScene);
                tileInfo.setSet(set);

                List<TileInfo> batchTileInfos = new ArrayList<>();
                batchTileInfos.add(tileInfo);

                GaiaBatcher gaiaBatcher = new GaiaBatcher();
                GaiaSet gaiaSet = gaiaBatcher.runBatching(batchTileInfos, contentInfo.getNodeCode(), contentInfo.getLod());
                GaiaScene resultGaiaScene = new GaiaScene(gaiaSet);
                resultGaiaScene.updateBoundingBox();
                if (meshCompressor != null) {
                    ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
                    gltfWriter.writeGlb(resultGaiaScene, byteArrayOutputStream);
                    Files.write(file.toPath(), meshCompressor.apply(byteArrayOutputStream.toByteArray()));
                } else {
                    gltfWriter.writeGlb(resultGaiaScene, file);
                }
            }
        } catch (Exception e) {
            log.error("[ERROR] :", e);
            throw new RuntimeException(e);
        }
    }
}
