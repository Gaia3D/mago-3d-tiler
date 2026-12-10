package com.gaia3d.process.preprocess;

import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import com.gaia3d.terrain.HeightReference;
import lombok.extern.slf4j.Slf4j;
import org.joml.Vector3d;

/**
 * Places each instance by its altitude mode (see {@link HeightReference#placementHeight}): above the ground (terrain
 * plus geoid), on the ground, or above sea level for {@code altitudeMode=absolute}. Instance positions are WGS84
 * degrees, so {@code --xOffset/--yOffset} (meters, east/north) are converted to degrees at the instance latitude.
 */
@Slf4j
public class InstanceTranslation implements PreProcess {
    private static final double EARTH_RADIUS = 6378137.0;

    private final HeightReference heightReference;

    public InstanceTranslation(HeightReference heightReference) {
        this.heightReference = heightReference;
    }

    @Override
    public TileInfo run(TileInfo tileInfo) {
        GlobalOptions globalOptions = GlobalOptions.getInstance();
        Vector3d offset = globalOptions.getTranslateOffset();
        if (offset == null) {
            offset = new Vector3d(0.0d, 0.0d, 0.0d);
        }

        TileTransformInfo tileTransformInfo = tileInfo.getTileTransformInfo();
        Vector3d position = tileTransformInfo.getPosition();
        double latitudeRadians = Math.toRadians(position.y);
        double longitude = position.x + Math.toDegrees(offset.x / (EARTH_RADIUS * Math.cos(latitudeRadians)));
        double latitude = position.y + Math.toDegrees(offset.y / EARTH_RADIUS);

        double altitude = heightReference.placementHeight(tileTransformInfo.getAltitudeMode(), longitude, latitude, position.z) + offset.z;
        position.set(longitude, latitude, altitude);
        return tileInfo;
    }
}
