package com.gaia3d.process.tileprocess.tile;

import com.gaia3d.basic.geometry.GaiaBoundingBox;
import com.gaia3d.basic.types.LevelOfDetail;
import com.gaia3d.command.mago.GlobalConstants;
import com.gaia3d.process.tileprocess.tile.tileset.node.Node;

import java.util.ArrayList;
import java.util.List;

/**
 * Implicit i3dm tiling. Instances are ranked by {@link InstanceRanks}.
 * <ul>
 *     <li>REPLACE: a tile at depth d shows the instances of its cell ranked below {@code 1024 * 4^d}, so each depth shows
 *     about four times as many as the one above and always the ones above; a cell whose instances are all shown, or
 *     that holds at most {@code DEFAULT_MIN_I3DM_FEATURE_COUNT}, shows all of them at minLod and is a leaf.</li>
 *     <li>ADD: a tile shows the next batch of not yet shown instances; each instance appears once.</li>
 * </ul>
 */
public class Instanced3DModelImplicitTiler extends AbstractImplicitModelTiler {
    private static final double MAXIMUM_DISTANCE = 1000.0d;
    private static final double MAXIMUM_GEOMETRIC_ERROR = 64.0d;
    private static final double METERS_PER_DEGREE = 111_320.0d;

    @Override
    protected void beforeBuildImplicitTiles(List<TileInfo> tileInfos, GaiaBoundingBox rootBoundingBox) {
        InstanceRanks.assign(tileInfos);
    }

    @Override
    protected boolean shouldSplit(List<TileInfo> tileInfos, GaiaBoundingBox cellBoundingBox, int depth) {
        if (!globalOptions.isRefineAdd()) {
            // a cell that shows all of its instances is a leaf, whatever its size, so no instance is repeated below it
            return !showsAll(tileInfos, depth);
        }
        if (tileInfos.size() > contentBatchSize(tileInfos.size())) {
            return true;
        }
        return tileInfos.size() > globalOptions.getMaxInstance() || longestSideMeters(cellBoundingBox) > MAXIMUM_DISTANCE;
    }

    @Override
    protected long countForLog(List<TileInfo> tileInfos) {
        return tileInfos.size();
    }

    @Override
    protected Node.RefineType refineType() {
        return globalOptions.isRefineAdd() ? Node.RefineType.ADD : Node.RefineType.REPLACE;
    }

    @Override
    protected double rootGeometricError(List<TileInfo> tileInfos, GaiaBoundingBox rootBoundingBox) {
        if (tileInfos.isEmpty()) {
            return MAXIMUM_GEOMETRIC_ERROR;
        }
        return Math.max(MAXIMUM_GEOMETRIC_ERROR, calcGeometricError(List.of(tileInfos.get(0))));
    }

    @Override
    protected List<TileInfo> contentTileInfos(List<TileInfo> tileInfos, GaiaBoundingBox cellBoundingBox, SplitResult splitResult, boolean canSplit, int depth) {
        if (!canSplit) {
            return tileInfos;
        }
        int count = globalOptions.isRefineAdd()
                ? Math.min(tileInfos.size(), contentBatchSize(tileInfos.size()))
                : InstanceRanks.countBelow(tileInfos, shownRank(depth));
        return new ArrayList<>(tileInfos.subList(0, count));
    }

    @Override
    protected List<TileInfo> childTileInfos(List<TileInfo> tileInfos, List<TileInfo> contentTileInfos, SplitResult splitResult, int childIndex, boolean canSplit, int depth) {
        List<TileInfo> childTileInfos = splitResult.children().get(childIndex);
        if (!globalOptions.isRefineAdd() || contentTileInfos.isEmpty()) {
            return childTileInfos;
        }
        // the content is the lowest ranked part of the cell, so the rest of each child ranks above its last instance
        int shownRank = contentTileInfos.get(contentTileInfos.size() - 1).getSerial() + 1;
        List<TileInfo> remainTileInfos = new ArrayList<>();
        for (TileInfo childTileInfo : childTileInfos) {
            if (childTileInfo.getSerial() >= shownRank) {
                remainTileInfos.add(childTileInfo);
            }
        }
        return remainTileInfos;
    }

    @Override
    protected LevelOfDetail lodForContent(List<TileInfo> tileInfos, int depth) {
        if (globalOptions.isRefineAdd() || showsAll(tileInfos, depth)) {
            return LevelOfDetail.getByLevel(globalOptions.getMinLod());
        }
        return lodForDepth(depth);
    }

    @Override
    protected boolean allowDegenerateSplit(List<TileInfo> tileInfos, GaiaBoundingBox cellBoundingBox, int depth) {
        return globalOptions.isRefineAdd() && tileInfos.size() > contentBatchSize(tileInfos.size());
    }

    private boolean showsAll(List<TileInfo> tileInfos, int depth) {
        return tileInfos.size() <= GlobalConstants.DEFAULT_MIN_I3DM_FEATURE_COUNT
                || tileInfos.get(tileInfos.size() - 1).getSerial() < shownRank(depth);
    }

    private static long shownRank(int depth) {
        return (long) GlobalConstants.DEFAULT_MAX_I3DM_FEATURE_COUNT << (2 * Math.min(depth, 24));
    }

    private int contentBatchSize(int instanceCount) {
        int divideSize = instanceCount / 4;
        if (divideSize > GlobalConstants.DEFAULT_MAX_I3DM_FEATURE_COUNT) {
            return GlobalConstants.DEFAULT_MAX_I3DM_FEATURE_COUNT;
        }
        return Math.max(divideSize, GlobalConstants.DEFAULT_MIN_I3DM_FEATURE_COUNT);
    }

    private double longestSideMeters(GaiaBoundingBox boundingBox) {
        double centerLatitude = (boundingBox.getMinY() + boundingBox.getMaxY()) / 2.0d;
        double metersPerDegreeLongitude = Math.max(1.0d, Math.cos(Math.toRadians(centerLatitude)) * METERS_PER_DEGREE);
        double widthMeters = Math.abs(boundingBox.getMaxX() - boundingBox.getMinX()) * metersPerDegreeLongitude;
        double heightMeters = Math.abs(boundingBox.getMaxY() - boundingBox.getMinY()) * METERS_PER_DEGREE;
        return Math.max(widthMeters, heightMeters);
    }
}
