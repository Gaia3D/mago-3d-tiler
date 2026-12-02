package com.gaia3d.process.preprocess;

import com.gaia3d.basic.model.GaiaNode;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.basic.types.FormatType;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import com.gaia3d.terrain.HeightReference;
import lombok.extern.slf4j.Slf4j;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.List;

/**
 * Lifts each scene to the ground height (terrain plus geoid) at its placed position, or for KML to the height of its
 * altitude mode ({@link HeightReference#placementHeight}), and applies
 * {@code --xOffset/--yOffset/--zOffset} in the local frame where {@link GaiaCoordinateExtractor} has not
 * already applied them in the source CRS.
 */
@Slf4j
public class GaiaTranslator implements PreProcess {
    private final HeightReference heightReference;
    private GaiaScene recentScene = null;

    public GaiaTranslator(HeightReference heightReference) {
        this.heightReference = heightReference;
    }

    @Override
    public TileInfo run(TileInfo tileInfo) {
        TileTransformInfo tileTransformInfo = tileInfo.getTileTransformInfo();
        if (tileTransformInfo == null) {
            return tileInfo;
        }

        GlobalOptions globalOptions = GlobalOptions.getInstance();
        GaiaScene scene = tileInfo.getScene();
        if (recentScene == scene) {
            return tileInfo;
        }
        recentScene = scene;

        Vector3d floorCenter = tileTransformInfo.getPosition();
        double groundHeight;
        if (globalOptions.getInputFormat() == FormatType.KML) {
            // the KML altitude stays in the position (GaiaRelocator), so only the rest of the placement height is added
            groundHeight = heightReference.placementHeight(tileTransformInfo.getAltitudeMode(), floorCenter.x, floorCenter.y, floorCenter.z) - floorCenter.z;
        } else {
            groundHeight = heightReference.groundHeight(floorCenter.x, floorCenter.y);
        }

        Vector3d translation = new Vector3d(0.0d, 0.0d, groundHeight);
        Vector3d translateOffset = globalOptions.getTranslateOffset();
        if (translateOffset != null && !GaiaCoordinateExtractor.isOffsetAppliedInSourceCrs(globalOptions)) {
            translation.add(translateOffset);
        }

        List<GaiaNode> nodes = scene.getNodes();
        for (GaiaNode node : nodes) {
            Matrix4d transform = node.getTransformMatrix();
            Matrix4d translateMatrix = new Matrix4d().identity();
            translateMatrix.translate(translation);
            transform.mul(translateMatrix, transform);
        }

        tileInfo.updateSceneInfo();
        return tileInfo;
    }
}
