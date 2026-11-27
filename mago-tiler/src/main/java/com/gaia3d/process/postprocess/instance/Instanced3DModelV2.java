package com.gaia3d.process.postprocess.instance;

import com.gaia3d.basic.exchangable.GaiaSet;
import com.gaia3d.basic.model.GaiaAttribute;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.basic.types.LevelOfDetail;
import com.gaia3d.command.mago.GlobalConstants;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.command.mago.MeshCompression;
import com.gaia3d.command.mago.TextureCompression;
import com.gaia3d.converter.gltf.DracoMeshCompressor;
import com.gaia3d.converter.gltf.GltfWriterOptions;
import com.gaia3d.converter.gltf.Ktx2TextureEncoder;
import com.gaia3d.converter.gltf.SharedBufferExtractor;
import com.gaia3d.converter.gltf.tiles.InstancedModelGltfWriter;
import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.process.postprocess.ContentModel;
import com.gaia3d.process.postprocess.batch.GaiaBatchTableMap;
import com.gaia3d.process.postprocess.batch.GaiaBatcher;
import com.gaia3d.process.tileprocess.tile.ContentInfo;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import com.gaia3d.util.GlobeUtils;
import com.gaia3d.util.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.joml.Matrix3d;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

/**
 * 3D Tiles 1.1 Instanced Model
 */
@Slf4j
public class Instanced3DModelV2 implements ContentModel {
    private static final String MAGIC = "glb";
    private final InstancedModelGltfWriter gltfWriter;
    private final UnaryOperator<byte[]> meshCompressor;
    /**
     * Every tile of a LOD writes the same model, so its mesh and images go to one shared buffer file instead of
     * being repeated in each tile's GLB.
     */
    private final SharedBufferExtractor sharedBufferExtractor;
    /**
     * The instance model batched once per LOD and shared by every tile of that LOD; each tile only writes its own
     * instance transforms.
     */
    private final Map<Integer, GaiaSet> batchedModels = new ConcurrentHashMap<>();

    public Instanced3DModelV2() {
        GltfWriterOptions gltfOptions = GltfWriterOptions.builder()
                .build();
        GlobalOptions globalOptions = GlobalOptions.getInstance();
        if ("1.0".equals(globalOptions.getTilesVersion())) {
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
        if (globalOptions.getMeshCompression() == MeshCompression.DRACO) {
            this.meshCompressor = new DracoMeshCompressor(GlobalConstants.DEFAULT_DRACO_POSITION_BITS,
                    GlobalConstants.DEFAULT_DRACO_TEXCOORD_BITS, GlobalConstants.DEFAULT_DRACO_COLOR_BITS);
        } else {
            this.meshCompressor = null;
        }
        this.gltfWriter = new InstancedModelGltfWriter(gltfOptions);
        this.sharedBufferExtractor = new SharedBufferExtractor(Path.of(globalOptions.getOutputPath(), "data"), "instance");
    }

    @Override
    public ContentInfo run(ContentInfo contentInfo) {
        String nodeCode = contentInfo.getNodeCode();

        List<TileInfo> tileInfos = contentInfo.getTileInfos();
        int instanceLength = tileInfos.size();

        List<Matrix4d> transformMatrices = new ArrayList<>(instanceLength);

        float[] positions = new float[instanceLength * 3];
        float[] rotations = new float[instanceLength * 4]; // Not used in this implementation, but can be used for rotation quaternions
        float[] scales = new float[instanceLength * 3]; // Assuming uniform scale for simplicity

        float[] batchId = new float[instanceLength];

        Vector3d center = contentInfo.getBoundingBox().getCenter();
        Vector3d centerWorldCoordinate = GlobeUtils.geographicToCartesianWgs84(center);

        Vector3d centerWorldCoordinateYUp = new Vector3d(centerWorldCoordinate.x, centerWorldCoordinate.z, -centerWorldCoordinate.y);

        Matrix4d transformMatrix = GlobeUtils.transformMatrixAtCartesianPointWgs84(centerWorldCoordinateYUp);
        Matrix4d inverseTransformMatrix = transformMatrix.invert(new Matrix4d());

        AtomicInteger positionIndex = new AtomicInteger();
        AtomicInteger rotationIndex = new AtomicInteger();
        AtomicInteger normalUpIndex = new AtomicInteger();
        AtomicInteger normalRightIndex = new AtomicInteger();
        AtomicInteger scaleIndex = new AtomicInteger();
        AtomicInteger batchIdIndex = new AtomicInteger();
        for (TileInfo tileInfo : tileInfos) {
            // GPS Coordinates
            TileTransformInfo tileTransformInfo = tileInfo.getTileTransformInfo();
            Vector3d position = tileTransformInfo.getPosition();
            Vector3d positionWorldCoordinate = GlobeUtils.geographicToCartesianWgs84(position);
            Vector3d localPosition = positionWorldCoordinate.sub(centerWorldCoordinate, new Vector3d());

            Vector3d localPositionYUp = new Vector3d(localPosition.x, localPosition.y, localPosition.z);
            Matrix3d worldRotationMatrix3d = transformMatrix.get3x3(new Matrix3d());
            // scale
            double scaleX = tileTransformInfo.getScaleX();
            double scaleY = tileTransformInfo.getScaleY();
            double scaleZ = tileTransformInfo.getScaleZ();

            positions[positionIndex.getAndIncrement()] = (float) localPositionYUp.x;
            positions[positionIndex.getAndIncrement()] = (float) localPositionYUp.z;
            positions[positionIndex.getAndIncrement()] = (float) -localPositionYUp.y;

            scales[scaleIndex.getAndIncrement()] = (float) scaleX;
            scales[scaleIndex.getAndIncrement()] = (float) scaleY;
            scales[scaleIndex.getAndIncrement()] = (float) scaleZ;

            batchId[batchIdIndex.get()] = batchIdIndex.getAndIncrement();

            Matrix4d instanceTransformMatrix = new Matrix4d()
                    .translate(localPositionYUp)
                    //.rotateZ(-headingValue)
                    .scale(scaleX, scaleY, scaleZ);
            transformMatrices.add(instanceTransformMatrix);

            Matrix3d xRotationMatrix3d = new Matrix3d();
            xRotationMatrix3d.identity();
            xRotationMatrix3d.rotateX(Math.toRadians(90));
            worldRotationMatrix3d.mul(xRotationMatrix3d, xRotationMatrix3d);

            Quaterniond quaternion = xRotationMatrix3d.getNormalizedRotation(new Quaterniond());
            rotations[rotationIndex.getAndIncrement()] = (float) quaternion.x;
            rotations[rotationIndex.getAndIncrement()] = (float) quaternion.y;
            rotations[rotationIndex.getAndIncrement()] = (float) quaternion.z;
            rotations[rotationIndex.getAndIncrement()] = (float) quaternion.w;
        }

        Instanced3DModelBinary instanced3DModelBinary = new Instanced3DModelBinary();
        instanced3DModelBinary.setPositions(positions);
        instanced3DModelBinary.setRotations(rotations);
        instanced3DModelBinary.setScales(scales);
        instanced3DModelBinary.setFeatureIds(batchId);

        GlobalOptions globalOptions = GlobalOptions.getInstance();
        File outputFile = new File(globalOptions.getOutputPath());
        Path outputRoot = outputFile.toPath()
                .resolve("data");
        if (!outputRoot.toFile()
                .exists() && outputRoot.toFile()
                .mkdir()) {
            log.debug("[Create][data] Created output data directory, {}", outputRoot);
        }

        GaiaFeatureTable featureTable = new GaiaFeatureTable();

        // IMPORTANT!
        featureTable.setInstancedBuffer(instanced3DModelBinary);

        if (!globalOptions.isClassicTransformMatrix()) {
            Double[] rtcCenter = new Double[3];
            rtcCenter[0] = transformMatrix.m30();
            rtcCenter[1] = transformMatrix.m31();
            rtcCenter[2] = transformMatrix.m32();
            featureTable.setRtcCenter(rtcCenter);
        }

        featureTable.setInstancesLength(instanceLength);
        int lod = contentInfo.getLod().getLevel();

        GaiaBatchTableMap<String, List<String>> batchTableMap = new GaiaBatchTableMap<>();
        AtomicInteger finalBatchIdIndex = new AtomicInteger();
        tileInfos.forEach((tileInfo) -> {
            GaiaAttribute attribute = tileInfo.getScene().getAttribute();
            Map<String, String> attributes = tileInfo.getTileTransformInfo().getProperties();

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
            batchTableMap.get("BatchId").add(String.valueOf(batchId[finalBatchIdIndex.getAndIncrement()]));

            batchTableMap.computeIfAbsent("LOD", k -> new ArrayList<>());
            batchTableMap.get("LOD").add(String.valueOf(lod));

            if (attributes != null) {
                Map<String, String> utf8Attributes = new LinkedHashMap<>();
                attributes.forEach((key, value) -> utf8Attributes.put(key, StringUtils.convertUTF8(value)));
                GaiaBatchTableMap.addAttributes(batchTableMap, utf8Attributes);
            }
        });
        GaiaBatchTableMap.fillRows(batchTableMap);

        File i3dmOutputFile = contentInfo.resolveContentFile(outputRoot, MAGIC);
        createInstance(i3dmOutputFile, contentInfo, tileInfos.get(0), featureTable, batchTableMap);
        return contentInfo;
    }

    private void createInstance(File file, ContentInfo contentInfo, TileInfo tileInfo, GaiaFeatureTable featureTable, GaiaBatchTableMap<String, List<String>> batchTableMap) {
        try {
            LevelOfDetail lod = contentInfo.getLod();
            GaiaSet batchedModel = batchedModels.computeIfAbsent(lod.getLevel(), level -> batchModel(tileInfo.getScene(), lod));
            GaiaScene resultGaiaScene = new GaiaScene(batchedModel);
            ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
            gltfWriter.writeGlb(resultGaiaScene, byteArrayOutputStream, featureTable, batchTableMap);
            byte[] glb = byteArrayOutputStream.toByteArray();
            if (meshCompressor != null) {
                // the instancing accessors of EXT_mesh_gpu_instancing are left as they are, only the mesh is compressed
                glb = meshCompressor.apply(glb);
            }
            Files.write(file.toPath(), sharedBufferExtractor.extract(glb, file.toPath()));
        } catch (Exception e) {
            log.error("[ERROR] :", e);
            throw new RuntimeException(e);
        }
    }

    private GaiaSet batchModel(GaiaScene instanceScene, LevelOfDetail lod) {
        TileInfo modelTileInfo = TileInfo.builder()
                .scene(instanceScene)
                .set(GaiaSet.fromGaiaScene(instanceScene.clone()))
                .isI3dm(true)
                .build();
        return new GaiaBatcher().runBatching(List.of(modelTileInfo), "instance_lod" + lod.getLevel(), lod);
    }
}
