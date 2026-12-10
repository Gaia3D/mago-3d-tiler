package com.gaia3d.converter.kml;

import lombok.*;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.util.Map;

/**
 * KmlInfo is a class that contains the information of the kml file.
 * It contains the information of the kml file, and the information of the buffer of each node.
 */
@Builder
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class TileTransformInfo {
    private String name;

    // geographic coordinate in degrees (longitude, latitude, altitude)
    // Translation vector in meters (absolute, clampedToGround, relativeToGround)
    private Vector3d position;
    private String altitudeMode;

    // Orientation in degrees
    private double heading;
    private double tilt;
    private double roll;

    // Scale Factors
    private double scaleX;
    private double scaleY;
    private double scaleZ;

    private String href;
    private Map<String, String> properties;

    /**
     * The KML orientation as a rotation in the east-north-up frame of the placement, for a model whose +Z is up and
     * whose +Y faces north at heading 0. KML rotations are clockwise around their axis and applied in the order roll
     * (Y), tilt (X), heading (Z).
     */
    public Matrix4d toOrientationMatrix() {
        return new Matrix4d()
                .rotateZ(-Math.toRadians(heading))
                .rotateX(-Math.toRadians(tilt))
                .rotateY(-Math.toRadians(roll));
    }
}
