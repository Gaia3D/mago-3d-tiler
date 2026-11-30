package com.gaia3d.process.tileprocess.tile;

import com.gaia3d.basic.exception.TileProcessingException;
import com.gaia3d.basic.exchangable.GaiaSet;
import com.gaia3d.basic.geometry.GaiaBoundingBox;
import com.gaia3d.basic.geometry.entities.GaiaAAPlane;
import com.gaia3d.basic.geometry.modifier.halfedge.HalfEdgeDecimatorPure;
import com.gaia3d.basic.geometry.modifier.halfedge.remesher.TexAwareReMesherByOctree;
import com.gaia3d.basic.geometry.modifier.topology.*;
import com.gaia3d.basic.geometry.octree.GaiaOctree;
import com.gaia3d.basic.geometry.octree.HalfEdgeOctreeFaces;
import com.gaia3d.basic.halfedge.*;
import com.gaia3d.basic.model.GaiaMaterial;
import com.gaia3d.basic.model.GaiaNode;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.basic.model.GaiaTexture;
import com.gaia3d.basic.remesher.information.GaiaStatistics;
import com.gaia3d.basic.types.LevelOfDetail;
import com.gaia3d.basic.types.TextureType;
import com.gaia3d.command.mago.GlobalConstants;
import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.process.postprocess.GaiaMaximizer;
import com.gaia3d.process.postprocess.GaiaRelocator;
import com.gaia3d.process.postprocess.PostProcess;
import com.gaia3d.process.postprocess.batch.Batched3DModel;
import com.gaia3d.process.postprocess.batch.Batched3DModelV2;
import com.gaia3d.process.tileprocess.tile.tileset.Tileset;
import com.gaia3d.process.tileprocess.tile.tileset.TilesetV2;
import com.gaia3d.process.tileprocess.tile.tileset.asset.AssetV1;
import com.gaia3d.process.tileprocess.tile.tileset.asset.AssetV2;
import com.gaia3d.process.tileprocess.tile.tileset.node.BoundingVolume;
import com.gaia3d.process.tileprocess.tile.tileset.node.Content;
import com.gaia3d.process.tileprocess.tile.tileset.node.Node;
import com.gaia3d.util.GlobeUtils;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/**
 * Photogrammetry tiler for data sets smaller than one realistic leaf tile ({@link GlobalConstants#REALISTIC_LEAF_TILE_SIZE}).
 * The leaf size is reduced to a tenth of the extent and only two levels are generated: LOD 0 and LOD 1, both made by
 * texture-aware decimation of the source scenes, cut by the node boundaries.
 */
@Slf4j
@NoArgsConstructor
public class SmallPhotogrammetryTiler extends PhotogrammetryTiler {

    @Override
    public Tileset run(List<TileInfo> tileInfos) throws FileNotFoundException {
        return runModeSmall(tileInfos);
    }

    public Tileset runModeSmall(List<TileInfo> tileInfos) {
        if (tileInfos.isEmpty()) {
            throw new TileProcessingException("Error : tileInfos is empty.");
        }
        GaiaBoundingBox globalBoundingBox = calcCartographicBoundingBox(tileInfos);

        // make globalBoundingBox as square
        double minLonDeg = globalBoundingBox.getMinX();
        double minLatDeg = globalBoundingBox.getMinY();
        double maxLonDeg = globalBoundingBox.getMaxX();
        double maxLatDeg = globalBoundingBox.getMaxY();

        // calculate the rootOctTree size
        double minLatRad = Math.toRadians(minLatDeg);
        double maxLatRad = Math.toRadians(maxLatDeg);
        double minLonRad = Math.toRadians(minLonDeg);
        double maxLonRad = Math.toRadians(maxLonDeg);

        // find max distance
        double distanceBetweenLat = GlobeUtils.distanceBetweenLatitudesRad(minLatRad, maxLatRad);
        double distanceBetweenLon = GlobeUtils.distanceBetweenLongitudesRad(minLatRad, minLonRad, maxLonRad);
        double distanceFinal = Math.max(distanceBetweenLat, distanceBetweenLon);

        double desiredLeafDist = GlobalConstants.REALISTIC_LEAF_TILE_SIZE;
        if (distanceFinal < desiredLeafDist) {
            desiredLeafDist = distanceFinal / 10.0;
        }
        log.debug("DesiredLeafDist : " + desiredLeafDist);

        projectMaxDepthIdx = (int) Math.ceil(HalfEdgeUtils.log2(distanceFinal / desiredLeafDist));
        double desiredDistanceBetweenLat = desiredLeafDist * Math.pow(2, projectMaxDepthIdx);
        double desiredAngRadLat = GlobeUtils.angRadLatitudeForDistance(minLatRad, desiredDistanceBetweenLat);
        double desiredAngRadLon = GlobeUtils.angRadLongitudeForDistance(minLatRad, desiredDistanceBetweenLat);
        maxLonDeg = minLonDeg + Math.toDegrees(desiredAngRadLon);
        maxLatDeg = minLatDeg + Math.toDegrees(desiredAngRadLat);

        // make CUBE boundingBox
        globalBoundingBox.setMaxZ(globalBoundingBox.getMinZ() + desiredDistanceBetweenLat);
        globalBoundingBox = new GaiaBoundingBox(minLonDeg, minLatDeg, globalBoundingBox.getMinZ(), maxLonDeg, maxLatDeg, globalBoundingBox.getMaxZ(), false);

        Matrix4d transformMatrix = getTransformMatrixFromCartographic(globalBoundingBox);
        if (globalOptions.isClassicTransformMatrix()) {
            rotateX90(transformMatrix);
        }

        Node root = createRoot();
        root.setNodeCode("R");
        root.setDepth(0);
        root.setBoundingVolume(new BoundingVolume(globalBoundingBox, BoundingVolume.BoundingVolumeType.REGION));
        root.setTransformMatrix(transformMatrix, globalOptions.isClassicTransformMatrix());

        DecimateParameters decimateParameters = new DecimateParameters();
        texAwareDecimateLeaf(tileInfos, decimateParameters, 0, root);
        texAwareDecimateLeaf(tileInfos, decimateParameters, 1, root);

        root.deleteNoContentNodes();
        setGeometryErrorToNodeManual(root, projectMaxDepthIdx);

        Tileset tileset;
        if (globalOptions.getTilesVersion().equals("1.0")) {
            tileset = new Tileset();
            tileset.setAsset(new AssetV1());
        } else {
            tileset = new TilesetV2();
            tileset.setAsset(new AssetV2());
        }
        double rootGeometricError = root.getGeometricError();
        if (rootGeometricError < 500.0) {
            rootGeometricError = 500.0;
            root.setGeometricError(rootGeometricError);
        }
        root.cutFastRegionDecimals();
        tileset.setGeometricError(rootGeometricError);
        tileset.setRoot(root);
        return tileset;
    }

    private void texAwareDecimateLeaf(List<TileInfo> tileInfos, DecimateParameters decimateParameters, int lod, Node root) {
        List<TileInfo> tileInfosCopy = getTileInfosCopy(tileInfos, lod, null);
        decimateParameters.setByLod(lod);
        decimateParameters.getWeldingParameters().setCheckTexCoords(true);
        decimateLeaf(tileInfosCopy, decimateParameters, 0);

        // after the cut, every tileInfo lies inside one node of the depth of this lod
        int currDepth = projectMaxDepthIdx - lod;
        List<TileInfo> cuttedTileInfos = new ArrayList<>();
        cuttingAndScissorProcessST(tileInfosCopy, lod, root, cuttedTileInfos, projectMaxDepthIdx);
        Map<Node, List<TileInfo>> nodeTileInfoMap = new LinkedHashMap<>();
        distributeContentsToNodesOctTree(root, cuttedTileInfos, currDepth, nodeTileInfoMap);
        makeContentsForNodes(nodeTileInfoMap, lod);
    }

    /**
     * Decimates every scene and writes it back over its temp file.
     */
    private void decimateLeaf(List<TileInfo> tileInfos, DecimateParameters decimateParameters, int lod) {
        int counter = 0;
        HalfEdgeDecimatorPure decimator = new HalfEdgeDecimatorPure(decimateParameters);
        GaiaColorCleaner colorCleaner = new GaiaColorCleaner();
        GaiaNormalCleaner normalCleaner = new GaiaNormalCleaner();
        GaiaTriangulator triangulator = new GaiaTriangulator();
        GaiaWeldOptions weldOptions = GaiaWeldOptions.builder().error(1e-8).checkTexCoord(true).checkNormal(false).checkColor(false).checkBatchId(false).build();
        GaiaWelder weld = new GaiaWelder(weldOptions);
        for (TileInfo tileInfo : tileInfos) {
            Path path = tileInfo.getTempPath();
            GaiaSet gaiaSet;
            try {
                gaiaSet = GaiaSet.readFile(path);
            } catch (IOException e) {
                log.error("[ERROR] Failed to read GaiaSet from file: " + path, e);
                continue;
            }
            if (gaiaSet == null) {
                continue;
            }

            // the scene has the same materials-pointer that gaiaSet, so do a copy.
            GaiaScene scene = new GaiaScene(gaiaSet);
            List<GaiaMaterial> materialsCopy = new ArrayList<>();
            for (GaiaMaterial gaiaMaterial : gaiaSet.getMaterials()) {
                materialsCopy.add(gaiaMaterial.clone());
            }
            scene.setMaterials(materialsCopy);
            gaiaSet.clear();

            colorCleaner.apply(scene);
            normalCleaner.apply(scene);
            triangulator.apply(scene);
            weld.apply(scene);

            GaiaStatistics stats = GaiaStatistics.calculateStatistics(scene);
            double averageEdgeSize = stats.getAverageEdgeSize();
            if (stats.trianglesDensity > 200.0 || averageEdgeSize < 0.01) {
                log.debug("TexAwareReMesherByOctree. trianglesCount = {}, areaTotal = {}, density = {}, averageEdgeSize = {}", stats.trianglesCount, stats.areaTotal, stats.trianglesDensity, stats.averageEdgeSize);
                TexAwareReMesherByOctree reMesher = new TexAwareReMesherByOctree();
                reMesher.setParamsByStatistics(stats);
                if (lod == 0) {
                    reMesher.setLimitBoxSize(0.01);
                } else if (lod == 1) {
                    reMesher.setLimitBoxSize(0.03);
                } else {
                    reMesher.setLimitBoxSize(0.06);
                }
                reMesher.reMeshScene(scene);
            }

            HalfEdgeScene halfEdgeScene = HalfEdgeUtils.halfEdgeSceneFromGaiaScene(scene);
            scene.clear();

            counter++;
            log.info("Decimating leaf node : " + counter + " / " + tileInfos.size() + " Path : " + path);
            DecimateParameters currDecimateParameters = decimator.getDecimateParameters();
            currDecimateParameters.setSmallHedgeSize(Math.min(averageEdgeSize * 2.0, 1.2));
            currDecimateParameters.setHedgeMinLength(Math.min(averageEdgeSize, 0.5));
            decimator.apply(halfEdgeScene);

            scene = HalfEdgeUtils.gaiaSceneFromHalfEdgeScene(halfEdgeScene);
            halfEdgeScene.deleteObjects();

            GaiaSet tempSet = GaiaSet.fromGaiaScene(scene);
            tempSet.writeFileForPR(path.getParent(), false);
            tempSet.clear();
            scene.clear();
        }
    }

    private void cuttingAndScissorProcessST(List<TileInfo> tileInfos, int lod, Node rootNode, List<TileInfo> resultTileInfos, int maxDepth) {
        log.info("Cutting and Scissor process is started. Total tileInfos : {}", tileInfos.size());
        int counter = 0;
        for (TileInfo tileInfo : tileInfos) {
            counter++;
            BoundingVolume rootNodeBoundingVolumeCopy = new BoundingVolume(rootNode.getBoundingVolume());
            log.info("[Tile][PhotoRealistic][{}/{}][LOD{}] - Cut RectangleCake one shoot... : {}", counter, tileInfos.size(), lod, tileInfo.getTempPath().getFileName());
            try {
                cutRectangleCakeOneShoot(tileInfo, lod, rootNodeBoundingVolumeCopy, maxDepth, resultTileInfos);
            } catch (Exception e) {
                log.error("[ERROR] :", e);
                throw new RuntimeException(e);
            }
        }
    }

    private void cutRectangleCakeOneShoot(TileInfo tileInfo, int lod, BoundingVolume rootNodeBoundingVolume, int depthIdx, List<TileInfo> resultTileInfos) {
        Path path = tileInfo.getTempPath();
        GaiaSet gaiaSet;
        try {
            gaiaSet = GaiaSet.readFile(path);
        } catch (Exception e) {
            log.error("[ERROR] Error loading GaiaSet from path : " + path, e);
            return;
        }
        if (gaiaSet == null) {
            return;
        }

        GaiaScene scene = new GaiaScene(gaiaSet);
        scene.deleteNormals();
        new GaiaTriangulator().apply(scene);
        GaiaWeldOptions weldOptions = GaiaWeldOptions.builder().error(1e-6).checkTexCoord(true).checkNormal(false).checkColor(false).checkBatchId(false).build();
        new GaiaWelder(weldOptions).apply(scene);

        HalfEdgeScene halfEdgeScene = HalfEdgeUtils.halfEdgeSceneFromGaiaScene(scene);
        List<GaiaAAPlane> allPlanes = new ArrayList<>();
        Matrix4d transformMatrix = new Matrix4d();
        GaiaBoundingBox boundingBox = getCuttingPlanesAndLocalBoundingBox(tileInfo, lod, rootNodeBoundingVolume, depthIdx, allPlanes, transformMatrix);

        Path cutTempLodPath = Path.of(globalOptions.getTempPath(), "cutTemp", "lod" + lod);
        if (!cutTempLodPath.toFile().exists() && cutTempLodPath.toFile().mkdirs()) {
            log.debug("cutTempLod folder created.");
        }

        HalfEdgeOctreeFaces resultOctree = new HalfEdgeOctreeFaces(null, boundingBox);
        resultOctree.setLimitDepth(depthIdx - lod);
        List<TileInfo> cutTileInfos = cutHalfEdgeSceneByGaiaAAPlanesAndSaveTileInfos(halfEdgeScene, allPlanes, resultOctree, true, GlobalConstants.MAKE_SKIRT, cutTempLodPath, transformMatrix, tileInfo);
        resultTileInfos.addAll(cutTileInfos);

        halfEdgeScene.deleteObjects();
        gaiaSet.clear();
        scene.clear();
    }

    private List<TileInfo> cutHalfEdgeSceneByGaiaAAPlanesAndSaveTileInfos(HalfEdgeScene halfEdgeScene, List<GaiaAAPlane> planes, HalfEdgeOctreeFaces resultOctree, boolean scissorTextures, boolean makeSkirt, Path cutTempLodPath, Matrix4d transformMatrix, TileInfo motherTileInfo) {
        Vector3d geoCoordPosition = motherTileInfo.getTileTransformInfo().getPosition();

        double error = 1e-4;
        boolean cut = false;
        PlaneCutResult planeCutResult = new PlaneCutResult();
        for (GaiaAAPlane plane : planes) {
            if (halfEdgeScene.cutByPlane(plane.getPlaneType(), plane.getPoint(), error, planeCutResult)) {
                cut = true;
            }
        }
        halfEdgeScene.deleteDegeneratedFaces();

        // distribute faces into the octree
        for (HalfEdgeSurface surface : halfEdgeScene.extractSurfaces(null)) {
            for (HalfEdgeFace face : surface.getFaces()) {
                if (face.getStatus() == ObjectStatus.DELETED) {
                    continue;
                }
                resultOctree.addContent(face);
            }
        }
        resultOctree.distributeFacesToTargetDepth(resultOctree.getLimitDepth());
        List<GaiaOctree<HalfEdgeFace>> octreesWithContents = resultOctree.extractOctreesWithContents();

        // set the classifyId for each face
        int octreesCount = octreesWithContents.size();
        for (int j = 0; j < octreesCount; j++) {
            HalfEdgeOctreeFaces octree = (HalfEdgeOctreeFaces) octreesWithContents.get(j);
            for (HalfEdgeFace face : octree.getContents()) {
                face.setClassifyId(j);
            }
        }

        List<TileInfo> cutTileInfos = new ArrayList<>();
        for (int classifyId = 0; classifyId < octreesCount; classifyId++) {
            HalfEdgeScene cuttedScene = halfEdgeScene.cloneByClassifyId(classifyId);
            if (cuttedScene == null) {
                log.info("cuttedScene is null");
                continue;
            }
            cuttedScene.deleteDegeneratedFaces();
            cuttedScene.deleteNoUsedMaterials();
            cuttedScene.removeDeletedObjects();
            if (scissorTextures && cut) {
                cuttedScene.scissorTexturesByMotherScene(halfEdgeScene.getMaterials());
            }
            if (makeSkirt) {
                cuttedScene.makeHorizontalSkirt();
            }

            GaiaScene gaiaSceneCut = HalfEdgeUtils.gaiaSceneFromHalfEdgeScene(cuttedScene);
            List<GaiaMaterial> materials = cuttedScene.getMaterials(); // keep material.
            cuttedScene.setMaterials(new ArrayList<>());
            cuttedScene.deleteObjects();

            GaiaBoundingBox boundingBoxCutLC = new GaiaBoundingBox();
            GaiaBoundingBox cartographicBoundingBox = calculateCartographicBoundingBox(gaiaSceneCut, transformMatrix, boundingBoxCutLC);
            gaiaSceneCut.setOriginalPath(Path.of(""));
            GaiaSet gaiaSetCut = GaiaSet.fromGaiaScene(gaiaSceneCut);

            // delete the contents of the gaiaSceneCut before create tileInfo
            gaiaSceneCut.getNodes().forEach(GaiaNode::clear);

            Path gaiaSetCutFolderPath = cutTempLodPath.resolve(UUID.randomUUID().toString());
            Path imagesPath = gaiaSetCutFolderPath.resolve("images");
            File imagesFolder = imagesPath.toFile();
            if (!imagesFolder.exists() && imagesFolder.mkdirs()) {
                log.debug("images folder created.");
            }
            for (GaiaMaterial material : materials) {
                for (GaiaTexture texture : material.getTextures().get(TextureType.DIFFUSE)) {
                    if (texture == null) {
                        continue;
                    }
                    if (texture.getBufferedImage() == null) {
                        texture.loadImage();
                    }
                    if (texture.getBufferedImage() == null) {
                        continue;
                    }
                    texture.setParentPath(imagesPath.toString());
                    texture.saveImage(texture.getFullPath());
                }
            }
            Path tempPathLod = gaiaSetCut.writeFileForPR(gaiaSetCutFolderPath, false);

            TileInfo tileInfoCut = TileInfo.builder().scene(gaiaSceneCut).outputPath(motherTileInfo.getOutputPath()).build();
            tileInfoCut.setTempPath(tempPathLod);
            tileInfoCut.setTransformMatrix(new Matrix4d(motherTileInfo.getTransformMatrix()));
            tileInfoCut.setBoundingBox(boundingBoxCutLC);
            tileInfoCut.setCartographicBBox(cartographicBoundingBox);
            // provisionally, the cut scene keeps the position of its mother scene
            tileInfoCut.setTileTransformInfo(TileTransformInfo.builder().position(geoCoordPosition).build());
            cutTileInfos.add(tileInfoCut);

            gaiaSetCut.clear();
            gaiaSceneCut.clear();
        }
        return cutTileInfos;
    }

    private void distributeContentsToNodesOctTree(Node rootNode, List<TileInfo> tileInfos, int nodeDepth, Map<Node, List<TileInfo>> nodeTileInfoMap) {
        // the tileInfos are already cut by the node boundaries, so the center of each one lies in a single node
        for (TileInfo tileInfo : tileInfos) {
            GaiaBoundingBox cartographicBBox = tileInfo.getCartographicBBox();
            if (cartographicBBox == null) {
                log.error("[ERROR] cartographicBBox is null.");
                continue;
            }
            Vector3d geoCoordCenter = cartographicBBox.getCenter();
            Vector3d tileInfoCenterGeoCoordRad = new Vector3d(Math.toRadians(geoCoordCenter.x), Math.toRadians(geoCoordCenter.y), geoCoordCenter.z);
            Node childNode = rootNode.getIntersectedNodeAsOctree(tileInfoCenterGeoCoordRad, nodeDepth);
            if (childNode == null) {
                log.error("[ERROR] childNode is null.");
                continue;
            }
            nodeTileInfoMap.computeIfAbsent(childNode, k -> new ArrayList<>()).add(tileInfo);
        }
    }

    /**
     * Sets the contents of the nodes and writes them (b3dm/glb) right away, because the photogrammetry flow has no post-processes.
     */
    private void makeContentsForNodes(Map<Node, List<TileInfo>> nodeTileInfoMap, int lod) {
        List<PostProcess> contentWriters = new ArrayList<>();
        contentWriters.add(new GaiaMaximizer());
        contentWriters.add(new GaiaRelocator());
        if (globalOptions.getTilesVersion().equals("1.0")) {
            contentWriters.add(new Batched3DModel());
        } else {
            contentWriters.add(new Batched3DModelV2());
        }

        for (Map.Entry<Node, List<TileInfo>> entry : nodeTileInfoMap.entrySet()) {
            Node childNode = entry.getKey();
            List<TileInfo> tileInfos = entry.getValue();
            if (childNode == null || tileInfos == null || tileInfos.isEmpty()) {
                continue;
            }

            GaiaBoundingBox childBoundingBox = calcCartographicBoundingBox(tileInfos);
            Matrix4d transformMatrix = getTransformMatrixFromCartographic(childBoundingBox);
            if (globalOptions.isClassicTransformMatrix()) {
                rotateX90(transformMatrix);
            }
            LevelOfDetail lodLevel = LevelOfDetail.getByLevel(lod);
            int lodError = lodLevel.getGeometricError();
            if (lod == 0) {
                lodError = 0;
            } else if (lod == 1) {
                lodError = 1;
            } else if (lod == 2) {
                lodError = 3;
            }
            childNode.setTransformMatrix(transformMatrix, globalOptions.isClassicTransformMatrix());
            childNode.setGeometricError(lodError + 0.001);
            childNode.setRefine(Node.RefineType.REPLACE);

            String nodeCode = childNode.getNodeCode();
            ContentInfo contentInfo = new ContentInfo();
            contentInfo.setName(nodeCode);
            contentInfo.setLod(lodLevel);
            contentInfo.setBoundingBox(childBoundingBox);
            contentInfo.setNodeCode(nodeCode);
            contentInfo.setTileInfos(tileInfos);
            contentInfo.setTransformMatrix(transformMatrix);

            Content content = new Content();
            if (globalOptions.getTilesVersion().equals("1.0")) {
                content.setUri("data/" + nodeCode + ".b3dm");
            } else {
                content.setUri("data/" + nodeCode + ".glb");
            }
            content.setContentInfo(contentInfo);
            if (childNode.getContent() != null) {
                log.error("[ERROR] childNode.getContent() is not null.");
            }
            childNode.setContent(content);

            for (PostProcess contentWriter : contentWriters) {
                contentWriter.run(contentInfo);
            }
            contentInfo.deleteTexture();
            tileInfos.forEach(tileInfo -> tileInfo.setSet(null));
        }
    }

    private void setGeometryErrorToNodeManual(Node node, int maxDepth) {
        int lod = maxDepth - node.getDepth();
        double geometricError = 0.001;
        if (node.getDepth() > 0) {
            if (lod == 1) {
                geometricError = 1.0;
            } else if (lod == 2) {
                geometricError = 2.0;
            }
        }

        if (lod > 0) {
            BoundingVolume bVolume = node.getBoundingVolume();
            if (bVolume != null && bVolume.getRegion() != null) {
                double[] region = bVolume.getRegion();
                double earthRadius = 6378137.0; // in meters
                double nodeSize = earthRadius * (region[3] - region[1]);
                geometricError = nodeSize * 0.055;
                if (lod == 1) {
                    geometricError *= 0.7;
                }
            }
        }

        node.setGeometricError(geometricError);
        List<Node> children = node.getChildren();
        if (children != null) {
            for (Node child : children) {
                setGeometryErrorToNodeManual(child, maxDepth);
            }
        }
    }
}
