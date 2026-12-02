package com.gaia3d.process.preprocess;

import com.gaia3d.basic.model.GaiaNode;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.basic.types.FormatType;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import lombok.extern.slf4j.Slf4j;
import org.joml.Matrix4d;

/**
 * Turns each KML model by the Orientation (heading, tilt, roll) of its placemark, around its origin in the local
 * east-north-up frame. Runs after the model is Z-up ({@link GaiaZUpTransformer}, {@link GaiaRotator}).
 */
@Slf4j
public class GaiaOrientation implements PreProcess {
    private GaiaScene recentScene = null;

    @Override
    public TileInfo run(TileInfo tileInfo) {
        TileTransformInfo tileTransformInfo = tileInfo.getTileTransformInfo();
        if (tileTransformInfo == null || GlobalOptions.getInstance().getInputFormat() != FormatType.KML) {
            return tileInfo;
        }
        if (tileTransformInfo.getHeading() == 0.0 && tileTransformInfo.getTilt() == 0.0 && tileTransformInfo.getRoll() == 0.0) {
            return tileInfo;
        }

        GaiaScene scene = tileInfo.getScene();
        if (recentScene == scene) {
            return tileInfo;
        }
        recentScene = scene;

        Matrix4d orientation = tileTransformInfo.toOrientationMatrix();
        for (GaiaNode node : scene.getNodes()) {
            Matrix4d transform = node.getTransformMatrix();
            orientation.mul(transform, transform);
        }
        tileInfo.updateSceneInfo();
        return tileInfo;
    }
}
