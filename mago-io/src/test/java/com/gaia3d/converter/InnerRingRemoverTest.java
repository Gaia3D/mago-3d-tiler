package com.gaia3d.converter;

import com.gaia3d.basic.geometry.tessellator.GaiaExtruder;
import com.gaia3d.basic.geometry.tessellator.GaiaExtrusionSurface;
import com.gaia3d.basic.geometry.tessellator.GaiaTessellator;
import com.gaia3d.basic.geometry.tessellator.Vector3dOnlyHashEquals;
import org.joml.Vector3d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class InnerRingRemoverTest {

    private static Coordinate[] ring(double[][] coords) {
        Coordinate[] result = new Coordinate[coords.length];
        for (int i = 0; i < coords.length; i++) {
            result[i] = new Coordinate(coords[i][0], coords[i][1]);
        }
        return result;
    }

    private static Coordinate[] rectCcw(double minX, double minY, double maxX, double maxY) {
        return ring(new double[][]{{minX, minY}, {maxX, minY}, {maxX, maxY}, {minX, maxY}, {minX, minY}});
    }

    private static Coordinate[] rectCw(double minX, double minY, double maxX, double maxY) {
        return ring(new double[][]{{minX, minY}, {minX, maxY}, {maxX, maxY}, {maxX, minY}, {minX, minY}});
    }

    private static double triangleArea(Vector3d a, Vector3d b, Vector3d c) {
        return new Vector3d(b).sub(a).cross(new Vector3d(c).sub(a)).length() * 0.5;
    }

    private static double signedAreaXY(Vector3d a, Vector3d b, Vector3d c) {
        return ((b.x - a.x) * (c.y - a.y) - (c.x - a.x) * (b.y - a.y)) * 0.5;
    }

    /** tessellates a single ring, returns {sum of |areas|, |sum of signed areas|} */
    private static double[] tessellatedArea(List<Vector3d> positions) {
        List<Integer> indices = new ArrayList<>();
        new GaiaTessellator().tessellate3D(positions, indices);
        double abs = 0;
        double signed = 0;
        for (int i = 0; i < indices.size(); i += 3) {
            Vector3d a = positions.get(indices.get(i));
            Vector3d b = positions.get(indices.get(i + 1));
            Vector3d c = positions.get(indices.get(i + 2));
            abs += triangleArea(a, b, c);
            signed += signedAreaXY(a, b, c);
        }
        return new double[]{abs, Math.abs(signed)};
    }

    private static List<Vector3d> toPositions(Coordinate[] coordinates) {
        List<Vector3d> positions = new ArrayList<>();
        for (Coordinate c : coordinates) {
            positions.add(new Vector3dOnlyHashEquals(new Vector3d(c.x, c.y, 0.0)));
        }
        return positions;
    }

    private static boolean hasWall(List<GaiaExtrusionSurface> walls, double x1, double y1, double x2, double y2) {
        for (GaiaExtrusionSurface wall : walls) {
            List<Vector3d> v = wall.getVertices();
            // wall = roof(i), floor(i), floor(i+1), roof(i+1)
            Vector3d a = v.get(0);
            Vector3d b = v.get(3);
            boolean same = a.x == x1 && a.y == y1 && b.x == x2 && b.y == y2;
            boolean reversed = a.x == x2 && a.y == y2 && b.x == x1 && b.y == y1;
            if (same || reversed) {
                return true;
            }
        }
        return false;
    }

    private static void assertCourtyardBuilding(Coordinate[] outer, Coordinate[] hole) {
        List<Coordinate[]> holes = new ArrayList<>();
        holes.add(hole);
        Coordinate[] merged = new InnerRingRemover().removeAll(outer, holes);
        List<Vector3d> positions = toPositions(merged);

        List<GaiaExtrusionSurface> surfaces = new GaiaExtruder().extrude(positions, 10.0, 0.0);
        GaiaExtrusionSurface roof = surfaces.get(0);
        GaiaExtrusionSurface floor = surfaces.get(1);
        List<GaiaExtrusionSurface> walls = surfaces.subList(2, surfaces.size());

        // every outer edge and every hole edge gets a wall
        assertTrue(hasWall(walls, 0, 0, 10, 0));
        assertTrue(hasWall(walls, 10, 0, 10, 10));
        assertTrue(hasWall(walls, 10, 10, 0, 10));
        assertTrue(hasWall(walls, 0, 10, 0, 0));
        assertTrue(hasWall(walls, 4, 4, 6, 4));
        assertTrue(hasWall(walls, 6, 4, 6, 6));
        assertTrue(hasWall(walls, 6, 6, 4, 6));
        assertTrue(hasWall(walls, 4, 6, 4, 4));

        double[] roofArea = tessellatedArea(roof.getVertices());
        assertEquals(96.0, roofArea[0], 1e-9);
        assertEquals(96.0, roofArea[1], 1e-9);
        double[] floorArea = tessellatedArea(floor.getVertices());
        assertEquals(96.0, floorArea[0], 1e-9);
        assertEquals(96.0, floorArea[1], 1e-9);
    }

    @Test
    void courtyardBuildingKeepsBridgeVertex() {
        assertCourtyardBuilding(rectCcw(0, 0, 10, 10), rectCw(4, 4, 6, 6));
    }

    @Test
    void sameOrientationHoleIsReversed() {
        assertCourtyardBuilding(rectCcw(0, 0, 10, 10), rectCcw(4, 4, 6, 6));
        assertCourtyardBuilding(rectCw(0, 0, 10, 10), rectCw(4, 4, 6, 6));
    }

    @Test
    void bridgeDoesNotCrossOtherHoles() {
        List<Coordinate[]> holes = new ArrayList<>();
        holes.add(rectCw(10, 80, 20, 90));
        holes.add(rectCw(3, 93, 6, 96));
        holes.add(rectCw(30, 30, 40, 40));
        Coordinate[] merged = new InnerRingRemover().removeAll(rectCcw(0, 0, 100, 100), holes);
        double[] area = tessellatedArea(toPositions(merged));
        double expected = 10000 - 100 - 9 - 100;
        assertEquals(expected, area[0], 1e-6);
        assertEquals(expected, area[1], 1e-6);
    }

    @Test
    void degenerateHoleIsIgnored() {
        List<Coordinate[]> holes = new ArrayList<>();
        holes.add(ring(new double[][]{{5, 5}, {6, 6}, {5, 5}}));
        holes.add(rectCw(4, 4, 6, 6));
        Coordinate[] merged = assertDoesNotThrow(() -> new InnerRingRemover().removeAll(rectCcw(0, 0, 10, 10), holes));
        double[] area = tessellatedArea(toPositions(merged));
        assertEquals(96.0, area[0], 1e-9);
    }
}
