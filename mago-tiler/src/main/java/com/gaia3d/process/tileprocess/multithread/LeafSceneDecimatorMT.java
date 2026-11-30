package com.gaia3d.process.tileprocess.multithread;

import com.gaia3d.basic.exchangable.GaiaSet;
import com.gaia3d.basic.geometry.modifier.halfedge.HalfEdgeDecimatorPure;
import com.gaia3d.basic.geometry.modifier.halfedge.remesher.TexAwareReMesherByOctree;
import com.gaia3d.basic.geometry.modifier.topology.*;
import com.gaia3d.basic.halfedge.DecimateParameters;
import com.gaia3d.basic.halfedge.HalfEdgeScene;
import com.gaia3d.basic.halfedge.HalfEdgeUtils;
import com.gaia3d.basic.model.GaiaMaterial;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.basic.remesher.information.GaiaStatistics;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import lombok.extern.slf4j.Slf4j;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Decimates the leaf (LOD 0) photogrammetry scenes in parallel before they are cut into tiles.
 * Dense scenes are first re-meshed by a texture-aware octree remesher. Each scene is written back over its own temp file.
 */
@Slf4j
public class LeafSceneDecimatorMT {
    private final int threadCount;

    public LeafSceneDecimatorMT(int threadCount) {
        this.threadCount = Math.max(1, threadCount);
    }

    public void decimateLeaf(List<TileInfo> tileInfos, DecimateParameters decimateParameters) {
        if (tileInfos == null || tileInfos.isEmpty()) {
            return;
        }

        int availableProcessors = Runtime.getRuntime().availableProcessors();
        int realThreadCount = Math.min(tileInfos.size(), Math.min(threadCount, availableProcessors));
        log.info("Decimating {} leaf scenes using {} threads", tileInfos.size(), realThreadCount);

        ExecutorService executor = Executors.newFixedThreadPool(realThreadCount);
        CompletionService<GaiaStatistics> completionService = new ExecutorCompletionService<>(executor);
        AtomicInteger completedCounter = new AtomicInteger();
        for (TileInfo tileInfo : tileInfos) {
            completionService.submit(() -> decimateSingleLeaf(tileInfo, decimateParameters, completedCounter, tileInfos.size()));
        }
        executor.shutdown();

        GaiaStatistics totalStatistics = new GaiaStatistics();
        try {
            for (int i = 0; i < tileInfos.size(); i++) {
                GaiaStatistics tileStatistics = completionService.take().get();
                if (tileStatistics != null) {
                    totalStatistics.accumulate(tileStatistics);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
            throw new RuntimeException("Leaf decimation was interrupted", e);
        } catch (ExecutionException e) {
            executor.shutdownNow();
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtimeException) {
                throw runtimeException;
            }
            throw new RuntimeException("Error while decimating leaf scenes", cause);
        } finally {
            if (!executor.isTerminated()) {
                executor.shutdownNow();
            }
        }

        totalStatistics.finishAccumulatedStatistics();
        totalStatistics.logGaiaStatistics("Total statistics after decimating leaf scenes");
    }

    private GaiaStatistics decimateSingleLeaf(TileInfo tileInfo, DecimateParameters baseDecimateParameters, AtomicInteger completedCounter, int totalTiles) {
        Path path = tileInfo.getTempPath();
        GaiaSet gaiaSet = null;
        GaiaSet tempSet = null;
        GaiaScene scene = null;
        HalfEdgeScene halfEdgeScene = null;
        try {
            // every task uses its own modifiers and its own copy of the parameters (the decimator modifies them)
            GaiaColorCleaner colorCleaner = new GaiaColorCleaner();
            GaiaNormalCleaner normalCleaner = new GaiaNormalCleaner();
            GaiaTriangulator triangulator = new GaiaTriangulator();
            GaiaWeldOptions weldOptions = GaiaWeldOptions.builder().error(1e-8).checkTexCoord(true).checkNormal(false).checkColor(false).checkBatchId(false).build();
            GaiaWelder welder = new GaiaWelder(weldOptions);
            HalfEdgeDecimatorPure decimator = new HalfEdgeDecimatorPure(baseDecimateParameters.clone());

            log.debug("Loading gaiaSet on thread {}: {}", Thread.currentThread().getName(), path);
            gaiaSet = GaiaSet.readFile(path);
            if (gaiaSet == null) {
                log.warn("GaiaSet is null: {}", path);
                return null;
            }

            // the scene shares the material pointers of the gaiaSet, so copy them
            scene = new GaiaScene(gaiaSet);
            List<GaiaMaterial> materialsCopy = new ArrayList<>();
            for (GaiaMaterial material : gaiaSet.getMaterials()) {
                materialsCopy.add(material.clone());
            }
            scene.setMaterials(materialsCopy);
            gaiaSet.clear();
            gaiaSet = null;

            colorCleaner.apply(scene);
            normalCleaner.apply(scene);
            triangulator.apply(scene);
            welder.apply(scene);

            GaiaStatistics stats = GaiaStatistics.calculateStatistics(scene);
            double averageEdgeSize = stats.getAverageEdgeSize();
            if (stats.trianglesDensity > 400.0 || averageEdgeSize < 0.01) {
                log.debug("Applying TexAwareReMesherByOctree. path={}, triangles={}, area={}, density={}, normalVariance={}, verticalRange={}, areaFoldRatio={}, averageEdgeSize={}", path, stats.trianglesCount, stats.areaTotal, stats.trianglesDensity, stats.normalVariance, stats.verticalRange, stats.areaFoldRatio, stats.averageEdgeSize);
                TexAwareReMesherByOctree reMesher = new TexAwareReMesherByOctree();
                reMesher.setParamsByStatistics(stats);
                reMesher.reMeshScene(scene);

                // the remesher changed the geometry, so the average edge size changed too
                stats = GaiaStatistics.calculateStatistics(scene);
                averageEdgeSize = stats.getAverageEdgeSize();
            }

            halfEdgeScene = HalfEdgeUtils.halfEdgeSceneFromGaiaScene(scene);
            scene.clear();
            scene = null;

            DecimateParameters currentParameters = decimator.getDecimateParameters();
            currentParameters.setSmallHedgeSize(Math.min(averageEdgeSize * 4.0, 1.0));
            currentParameters.setHedgeMinLength(Math.min(averageEdgeSize, 0.4));
            decimator.apply(halfEdgeScene);

            scene = HalfEdgeUtils.gaiaSceneFromHalfEdgeScene(halfEdgeScene);
            halfEdgeScene.deleteObjects();
            halfEdgeScene = null;

            GaiaStatistics afterStatistics = GaiaStatistics.calculateStatistics(scene);
            tempSet = GaiaSet.fromGaiaScene(scene);
            Path outputPath = tempSet.writeFileForPR(path.getParent(), false);
            if (!outputPath.equals(path)) {
                // the tileInfos keep pointing at the original temp file, so the decimated set must replace it
                Files.move(outputPath, path, StandardCopyOption.REPLACE_EXISTING);
                outputPath = path;
            }

            int completed = completedCounter.incrementAndGet();
            log.info("Decimated leaf scene: {} / {}. Input: {}. Output: {}", completed, totalTiles, path, outputPath);
            return afterStatistics;
        } catch (Exception e) {
            throw new RuntimeException("Could not decimate leaf scene: " + path, e);
        } finally {
            if (tempSet != null) {
                tempSet.clear();
            }
            if (halfEdgeScene != null) {
                halfEdgeScene.deleteObjects();
            }
            if (scene != null) {
                scene.clear();
            }
            if (gaiaSet != null) {
                gaiaSet.clear();
            }
        }
    }
}
