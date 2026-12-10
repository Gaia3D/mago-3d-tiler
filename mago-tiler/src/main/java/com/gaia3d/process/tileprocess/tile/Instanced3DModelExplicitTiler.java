package com.gaia3d.process.tileprocess.tile;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gaia3d.basic.exception.TileProcessingException;
import com.gaia3d.basic.geometry.GaiaBoundingBox;
import com.gaia3d.basic.types.LevelOfDetail;
import com.gaia3d.command.mago.GlobalConstants;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.process.tileprocess.Tiler;
import com.gaia3d.process.tileprocess.TilesetBuildResult;
import com.gaia3d.process.tileprocess.tile.tileset.Tileset;
import com.gaia3d.process.tileprocess.tile.tileset.TilesetV2;
import com.gaia3d.process.tileprocess.tile.tileset.asset.AssetV1;
import com.gaia3d.process.tileprocess.tile.tileset.asset.AssetV2;
import com.gaia3d.process.tileprocess.tile.tileset.node.BoundingVolume;
import com.gaia3d.process.tileprocess.tile.tileset.node.Content;
import com.gaia3d.process.tileprocess.tile.tileset.node.Node;
import com.gaia3d.util.DecimalUtils;
import lombok.extern.slf4j.Slf4j;
import org.joml.Matrix4d;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.RecursiveAction;

/**
 * Explicit i3dm tiling for the i3dm and forest outputs.
 * <p>
 * Logical nodes (no content) split the input until a node holds at most {@code maxInstance} instances within
 * {@code maximumDistance}. Below them, content nodes split into quadrants for each LOD from maxLod to minLod:
 * <ul>
 *     <li>REPLACE (default): density LOD. A content node shows a spatially thinned subset of the instances in its
 *     bounds, which grows with depth and always contains the parent's subset; the minLod level shows every instance.
 *     A node with few instances shows all of them, which is plain REPLACE.</li>
 *     <li>ADD ({@code --refineAdd}): each instance appears in exactly one content node, at LOD0; deeper nodes add
 *     the instances not shown yet.</li>
 * </ul>
 * The subsets come from {@link InstanceRanks}, so the output does not depend on the order of the input or on chance.
 */
@Slf4j
public class Instanced3DModelExplicitTiler extends DefaultTiler implements Tiler {

    private final double maximumGeometricError;
    private final double maximumDistance = 1000.0; // 1km
    private final GlobalOptions globalOptions = GlobalOptions.getInstance();
    private double instanceGeometricError = 1.0;

    public Instanced3DModelExplicitTiler() {
        this(false);
    }

    /**
     * @param forest forest output, which starts with a larger geometric error so trees are seen from farther away
     */
    public Instanced3DModelExplicitTiler(boolean forest) {
        this.maximumGeometricError = forest ? 128.0 : 64.0;
    }

    @Override
    public Tileset run(List<TileInfo> tileInfos) {
        if (!tileInfos.isEmpty()) {
            instanceGeometricError = calcGeometricError(List.of(tileInfos.get(0)));
        }
        if (instanceGeometricError < maximumGeometricError) {
            instanceGeometricError = maximumGeometricError;
        }
        InstanceRanks.assign(tileInfos);
        cacheLonLatBoundingBoxes(tileInfos);

        GaiaBoundingBox globalBoundingBox = calcCartographicBoundingBox(tileInfos);
        Matrix4d transformMatrix = getTransformMatrixFromCartographic(globalBoundingBox);
        if (globalOptions.isClassicTransformMatrix()) {
            rotateX90(transformMatrix);
        }

        Node root = createRoot();
        root.setBoundingVolume(new BoundingVolume(globalBoundingBox, BoundingVolume.BoundingVolumeType.REGION));
        root.setTransformMatrix(transformMatrix, globalOptions.isClassicTransformMatrix());
        root.setGeometricError(instanceGeometricError * 2);

        ForkJoinPool pool = new ForkJoinPool(Math.max(1, globalOptions.getMultiThreadCount()));
        try {
            pool.invoke(new NodeTask(root, tileInfos, 0, 0));
        } finally {
            pool.shutdown();
        }

        Tileset tileset;
        if ("1.0".equals(globalOptions.getTilesVersion())) {
            tileset = new Tileset();
            AssetV1 asset = new AssetV1();
            tileset.setAsset(asset);
        } else {
            tileset = new TilesetV2();
            AssetV2 asset = new AssetV2();
            tileset.setAsset(asset);
        }
        tileset.setGeometricError(instanceGeometricError);
        tileset.setRoot(root);
        return tileset;
    }

    @Override
    public TilesetBuildResult runWithResult(List<TileInfo> tileInfos) {
        Tileset tileset = run(tileInfos);
        return new TilesetBuildResult(tileset, tileset.findAllContentInfo());
    }

    @Override
    public void writeTileset(Tileset tileset) {
        Node rootNode = tileset.getRoot();
        if (rootNode == null) {
            log.error("[ERROR] Tileset root node is null");
            throw new TileProcessingException("Tileset root node is null");
        } else if (rootNode.getBoundingVolume() == null) {
            log.error("[ERROR] Tileset root node bounding volume is null");
            throw new TileProcessingException("Tileset root node bounding volume is null");
        } else if (rootNode.getGeometricError() == 0 && tileset.getGeometricError() == 0) {
            log.error("[ERROR] Tileset root node geometric error is 0");
            throw new TileProcessingException("Tileset root node geometric error is 0");
        } else if (rootNode.getChildren() == null || rootNode.getChildren().isEmpty()) {
            log.error("[ERROR] Tileset root node children is null or empty");
            throw new TileProcessingException("Tileset root node children is null or empty");
        }

        Path outputPath = new File(globalOptions.getOutputPath()).toPath();
        File tilesetFile = outputPath.resolve("tileset.json").toFile();
        ObjectMapper objectMapper = new ObjectMapper();
        if (!globalOptions.isDebug()) {
            objectMapper.getFactory().configure(JsonWriteFeature.ESCAPE_NON_ASCII.mappedFeature(), true);
        }
        objectMapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        objectMapper.setSerializationInclusion(JsonInclude.Include.NON_EMPTY);
        objectMapper.setSerializationInclusion(JsonInclude.Include.NON_DEFAULT);
        try {
            java.nio.file.Files.createDirectories(outputPath);
        } catch (IOException e) {
            log.error("[ERROR] Failed to create output directory: {}", outputPath, e);
            throw new TileProcessingException("Failed to create output directory: " + outputPath, e);
        }
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(tilesetFile))) {
            String result = objectMapper.writeValueAsString(tileset);
            log.info("[Tile][Tileset] write 'tileset.json' file.");
            writer.write(result);
            globalOptions.setTilesetSize(result.length());
        } catch (IOException e) {
            log.error("[ERROR] :", e);
            throw new TileProcessingException(e.getMessage());
        }
    }

    /**
     * The longitude/latitude box of every instance, computed once (in parallel) instead of at every level of the tree.
     */
    private void cacheLonLatBoundingBoxes(List<TileInfo> tileInfos) {
        ForkJoinPool pool = new ForkJoinPool(Math.max(1, globalOptions.getMultiThreadCount()));
        try {
            pool.submit(() -> tileInfos.parallelStream().forEach(tileInfo -> tileInfo.setCartographicBBox(
                    tileInfo.getBoundingBox().convertLocalToLonlatBoundingBox(tileInfo.getTileTransformInfo().getPosition())))).join();
        } finally {
            pool.shutdown();
        }
    }

    @Override
    protected GaiaBoundingBox calcCartographicBoundingBox(List<TileInfo> tileInfos) {
        GaiaBoundingBox boundingBox = new GaiaBoundingBox();
        for (TileInfo tileInfo : tileInfos) {
            boundingBox.addBoundingBox(lonLatBoundingBox(tileInfo));
        }
        return boundingBox;
    }

    private static GaiaBoundingBox lonLatBoundingBox(TileInfo tileInfo) {
        GaiaBoundingBox cached = tileInfo.getCartographicBBox();
        return cached != null ? cached : tileInfo.getBoundingBox().convertLocalToLonlatBoundingBox(tileInfo.getTileTransformInfo().getPosition());
    }

    /**
     * Builds the subtree of a node; the subtrees of sibling nodes are independent and built in parallel. A node adds its
     * children before their subtrees are built, so the order of the tree does not depend on the threads.
     */
    private final class NodeTask extends RecursiveAction {
        private final Node parentNode;
        private final List<TileInfo> tileInfos;
        private final int shownRank;
        private final int nodeDepth;

        private NodeTask(Node parentNode, List<TileInfo> tileInfos, int shownRank, int nodeDepth) {
            this.parentNode = parentNode;
            this.tileInfos = tileInfos;
            this.shownRank = shownRank;
            this.nodeDepth = nodeDepth;
        }

        @Override
        protected void compute() {
            invokeAll(createNode(parentNode, tileInfos, shownRank, nodeDepth));
        }
    }

    /**
     * @param shownRank instances ranked below it are shown by an ancestor content node (REPLACE: they stay in the
     *                  subset, ADD: they are already in the tileset)
     * @return the subtrees of the children still to build
     */
    private List<NodeTask> createNode(Node parentNode, List<TileInfo> tileInfos, int shownRank, int nodeDepth) {
        List<NodeTask> subtrees = new ArrayList<>();
        if (tileInfos.isEmpty()) {
            return subtrees;
        }
        BoundingVolume squareBoundingVolume = parentNode.getBoundingVolume().createSquareBoundingVolume();
        boolean isContentPhase = parentNode.getNodeCode().contains("C");

        if (nodeDepth > globalOptions.getMaxNodeDepth()) {
            log.warn("[WARN][Tile] Node depth limit exceeded : {}", nodeDepth);
            ContentNode contentNode = createContentNode(parentNode, tileInfos, shownRank, 0, true);
            if (contentNode != null) {
                parentNode.getChildren().add(contentNode.node());
            }
            return subtrees;
        }

        GaiaBoundingBox gaiaBoundingBox = calcCartographicBoundingBox(tileInfos);
        boolean tooLarge = tileInfos.size() > globalOptions.getMaxInstance() || gaiaBoundingBox.getLongestDistance() > maximumDistance;
        List<List<TileInfo>> childrenScenes = tileInfos.size() > 1 ? squareBoundingVolume.distributeScene(tileInfos, Instanced3DModelExplicitTiler::lonLatBoundingBox) : List.of(tileInfos);
        for (int index = 0; index < childrenScenes.size(); index++) {
            List<TileInfo> childTileInfos = childrenScenes.get(index);
            if (childTileInfos.isEmpty()) {
                continue;
            }
            if (tooLarge && !isContentPhase) {
                Node childNode = createLogicalNode(parentNode, childTileInfos, index);
                parentNode.getChildren().add(childNode);
                subtrees.add(new NodeTask(childNode, childTileInfos, shownRank, nodeDepth + 1));
                continue;
            }
            ContentNode contentNode = createContentNode(parentNode, childTileInfos, shownRank, index, false);
            if (contentNode == null) {
                continue;
            }
            parentNode.getChildren().add(contentNode.node());
            if (!contentNode.terminal()) {
                int childShownRank = contentNode.shownRank();
                List<TileInfo> nextTileInfos = globalOptions.isRefineAdd() ? unshown(childTileInfos, childShownRank) : childTileInfos;
                subtrees.add(new NodeTask(contentNode.node(), nextTileInfos, childShownRank, nodeDepth + 1));
            }
        }
        return subtrees;
    }

    private static List<TileInfo> unshown(List<TileInfo> tileInfos, int shownRank) {
        List<TileInfo> result = new ArrayList<>();
        for (TileInfo tileInfo : tileInfos) {
            if (tileInfo.getSerial() >= shownRank) {
                result.add(tileInfo);
            }
        }
        return result;
    }

    private Node createLogicalNode(Node parentNode, List<TileInfo> tileInfos, int index) {
        String nodeCode = parentNode.getNodeCode() + index;
        log.info("[Tile][LogicalNode][" + nodeCode + "][OBJECT{}]", tileInfos.size());

        GaiaBoundingBox childBoundingBox = calcCartographicBoundingBox(tileInfos);
        Matrix4d transformMatrix = getTransformMatrixFromCartographic(childBoundingBox);
        if (globalOptions.isClassicTransformMatrix()) {
            rotateX90(transformMatrix);
        }

        Node childNode = new Node();
        childNode.setParent(parentNode);
        childNode.setTransformMatrix(transformMatrix, globalOptions.isClassicTransformMatrix());
        childNode.setBoundingVolume(new BoundingVolume(childBoundingBox, BoundingVolume.BoundingVolumeType.REGION));
        childNode.setNodeCode(nodeCode);
        childNode.setGeometricError(DecimalUtils.cutFast(instanceGeometricError));
        childNode.setRefine(Node.RefineType.REPLACE);
        childNode.setChildren(new ArrayList<>());
        return childNode;
    }

    /**
     * @param shownRank instances ranked below it are shown by this node or an ancestor
     * @param terminal  the node has no content children
     */
    private record ContentNode(Node node, int shownRank, boolean terminal) {
    }

    /**
     * @param tileInfos instances in the node, ordered by rank
     * @param terminal  the node shows all of them and has no children (node depth limit)
     */
    private ContentNode createContentNode(Node parentNode, List<TileInfo> tileInfos, int shownRank, int index, boolean terminal) {
        boolean refineAdd = globalOptions.isRefineAdd();
        int minLevel = globalOptions.getMinLod();
        int maxLevel = globalOptions.getMaxLod();

        String nodeCode = parentNode.getNodeCode();
        if (!nodeCode.contains("C")) {
            nodeCode = nodeCode + "C";
        }
        LevelOfDetail lod = getLodByNodeCode(LevelOfDetail.getByLevel(minLevel), LevelOfDetail.getByLevel(maxLevel), nodeCode);
        if (lod == LevelOfDetail.NONE) {
            // REPLACE stops after minLod; ADD never gets here since its minLod node shows every remaining instance
            return null;
        }
        terminal = terminal || lod.getLevel() <= minLevel;
        nodeCode = nodeCode + index;

        int count = tileInfos.size();
        if (!terminal && count > GlobalConstants.DEFAULT_MIN_I3DM_FEATURE_COUNT) {
            count = Math.max(contentBatchSize(tileInfos.size()), refineAdd ? 0 : InstanceRanks.countBelow(tileInfos, shownRank));
        }
        List<TileInfo> contentTileInfos = new ArrayList<>(tileInfos.subList(0, Math.min(count, tileInfos.size())));
        int childShownRank = contentTileInfos.isEmpty() ? shownRank : Math.max(shownRank, contentTileInfos.get(contentTileInfos.size() - 1).getSerial() + 1);
        if (!refineAdd && count >= tileInfos.size()) {
            // every instance of the node is shown, so descendants show all of theirs too
            childShownRank = Integer.MAX_VALUE;
        }
        log.info("[Tile][ContentNode][" + nodeCode + "][LOD{}][OBJECT{}/{}]", refineAdd ? 0 : lod.getLevel(), contentTileInfos.size(), tileInfos.size());

        GaiaBoundingBox childBoundingBox = calcCartographicBoundingBox(tileInfos);
        Matrix4d transformMatrix = getTransformMatrixFromCartographic(childBoundingBox);
        if (globalOptions.isClassicTransformMatrix()) {
            rotateX90(transformMatrix);
        }

        double geometricError = Math.min(refineAdd ? 8.0 : 16.0, parentNode.getGeometricError() / 2);
        if (terminal) {
            geometricError = Math.min(geometricError, Math.max(1.0, lod.getGeometricError()));
        }
        Node childNode = new Node();
        childNode.setParent(parentNode);
        childNode.setTransformMatrix(transformMatrix, globalOptions.isClassicTransformMatrix());
        childNode.setBoundingVolume(new BoundingVolume(childBoundingBox, BoundingVolume.BoundingVolumeType.REGION));
        childNode.setNodeCode(nodeCode);
        childNode.setGeometricError(Math.max(1.0, (int) geometricError));
        childNode.setChildren(new ArrayList<>());
        childNode.setRefine(refineAdd ? Node.RefineType.ADD : Node.RefineType.REPLACE);

        ContentInfo contentInfo = new ContentInfo();
        contentInfo.setName(nodeCode);
        contentInfo.setLod(refineAdd ? LevelOfDetail.LOD0 : lod);
        contentInfo.setBoundingBox(calcCartographicBoundingBox(contentTileInfos));
        contentInfo.setNodeCode(nodeCode);
        contentInfo.setTileInfos(contentTileInfos);
        Content content = new Content();
        if ("1.0".equals(globalOptions.getTilesVersion())) {
            content.setUri("data/" + nodeCode + ".i3dm");
        } else {
            content.setUri("data/" + nodeCode + ".glb");
        }
        content.setContentInfo(contentInfo);
        childNode.setContent(content);
        return new ContentNode(childNode, childShownRank, terminal || (refineAdd && contentTileInfos.size() >= tileInfos.size()));
    }

    private static int contentBatchSize(int instanceCount) {
        int divideSize = instanceCount / 4;
        if (divideSize > GlobalConstants.DEFAULT_MAX_I3DM_FEATURE_COUNT) {
            return GlobalConstants.DEFAULT_MAX_I3DM_FEATURE_COUNT;
        }
        return Math.max(divideSize, GlobalConstants.DEFAULT_MIN_I3DM_FEATURE_COUNT);
    }

    private LevelOfDetail getLodByNodeCode(LevelOfDetail minLod, LevelOfDetail maxLod, String nodeCode) {
        String[] splitCode = nodeCode.split("C");
        if (splitCode.length <= 1) {
            return maxLod;
        }
        int level = maxLod.getLevel() - splitCode[1].length();
        if (level < minLod.getLevel()) {
            return LevelOfDetail.NONE;
        }
        return LevelOfDetail.getByLevel(level);
    }
}
