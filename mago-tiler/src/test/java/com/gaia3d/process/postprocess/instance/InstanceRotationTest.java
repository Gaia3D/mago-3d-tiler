package com.gaia3d.process.postprocess.instance;

import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.util.GlobeUtils;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("default")
class InstanceRotationTest {
    private static final Vector3d POSITION = GlobeUtils.geographicToCartesianWgs84(new Vector3d(127.0, 37.5, 30.0));
    private static final Matrix3d ENU = GlobeUtils.transformMatrixAtCartesianPointWgs84(POSITION).get3x3(new Matrix3d());

    // an ECEF direction in the Y-up frame of the instance positions (x, z, -y)
    private static Vector3d yUp(Vector3d ecef) {
        return new Vector3d(ecef.x, ecef.z, -ecef.y);
    }

    private static Vector3d enu(double east, double north, double up) {
        return yUp(ENU.transform(new Vector3d(east, north, up)));
    }

    private static void assertDirection(Vector3d expected, Matrix3d rotation, Vector3d modelAxis) {
        Vector3d actual = rotation.transform(new Vector3d(modelAxis));
        assertTrue(actual.equals(expected, 1e-9), actual + ", expected " + expected);
    }

    private static Matrix3d rotation(double heading, double tilt, double roll) {
        TileTransformInfo info = TileTransformInfo.builder().heading(heading).tilt(tilt).roll(roll).build();
        return Instanced3DModelV2.instanceRotation(POSITION, info);
    }

    @Test
    void theModelStandsUpAndFacesNorthAtHeadingZero() {
        Matrix3d rotation = rotation(0, 0, 0);
        // glTF +Y is up, glTF -Z is the model's +Y after its Z-up turn
        assertDirection(enu(0, 0, 1), rotation, new Vector3d(0, 1, 0));
        assertDirection(enu(0, 1, 0), rotation, new Vector3d(0, 0, -1));
        assertDirection(enu(1, 0, 0), rotation, new Vector3d(1, 0, 0));
    }

    @Test
    void headingTurnsClockwiseFromNorth() {
        assertDirection(enu(1, 0, 0), rotation(90, 0, 0), new Vector3d(0, 0, -1));
        assertDirection(enu(0, -1, 0), rotation(180, 0, 0), new Vector3d(0, 0, -1));
        assertDirection(enu(0, 0, 1), rotation(37, 0, 0), new Vector3d(0, 1, 0));
    }

    @Test
    void tiltAndRollTurnAroundTheModelAxes() {
        double s = Math.sqrt(0.5);
        // tilt: clockwise around east, seen from the east, so the front (north) goes down
        assertDirection(enu(0, s, -s), rotation(0, 45, 0), new Vector3d(0, 0, -1));
        // roll: clockwise around north, seen from the north, so the top goes west
        assertDirection(enu(-s, 0, s), rotation(0, 0, 45), new Vector3d(0, 1, 0));
    }
}
