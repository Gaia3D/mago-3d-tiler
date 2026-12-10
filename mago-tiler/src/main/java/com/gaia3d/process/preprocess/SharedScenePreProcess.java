package com.gaia3d.process.preprocess;

import com.gaia3d.basic.geometry.GaiaBoundingBox;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import org.joml.Matrix4d;

import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs pre-processes that only work on the scene once per scene. Instances share one scene, so the first tile info of
 * a scene runs them and every other tile info of that scene takes the results (name, transform, bounding box, paths
 * and triangle count) instead of baking and measuring the same model again, from several threads at once.
 */
public class SharedScenePreProcess implements PreProcess {
    private final List<PreProcess> preProcesses;
    private final Map<GaiaScene, Result> results = new IdentityHashMap<>();

    public SharedScenePreProcess(List<PreProcess> preProcesses) {
        this.preProcesses = preProcesses;
    }

    @Override
    public TileInfo run(TileInfo tileInfo) {
        GaiaScene scene = tileInfo.getScene();
        Result result;
        synchronized (results) {
            result = results.get(scene);
            if (result == null) {
                for (PreProcess preProcess : preProcesses) {
                    preProcess.run(tileInfo);
                }
                results.put(scene, new Result(tileInfo.getName(), tileInfo.getTransformMatrix(), tileInfo.getBoundingBox(),
                        tileInfo.getScenePath(), tileInfo.getTempPath(), tileInfo.getTriangleCount()));
                return tileInfo;
            }
        }
        tileInfo.setName(result.name());
        tileInfo.setTransformMatrix(result.transformMatrix());
        tileInfo.setBoundingBox(result.boundingBox());
        tileInfo.setScenePath(result.scenePath());
        tileInfo.setTempPath(result.tempPath());
        tileInfo.setTriangleCount(result.triangleCount());
        return tileInfo;
    }

    private record Result(String name, Matrix4d transformMatrix, GaiaBoundingBox boundingBox, Path scenePath, Path tempPath, long triangleCount) {
    }
}
