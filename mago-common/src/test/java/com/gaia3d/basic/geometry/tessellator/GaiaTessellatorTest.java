package com.gaia3d.basic.geometry.tessellator;

import com.gaia3d.util.GeometryUtils;
import org.joml.Vector2d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class GaiaTessellatorTest {

    private static List<Vector3d> rect(double minX, double minY, double maxX, double maxY) {
        List<Vector3d> points = new ArrayList<>();
        points.add(new Vector3d(minX, minY, 0));
        points.add(new Vector3d(maxX, minY, 0));
        points.add(new Vector3d(maxX, maxY, 0));
        points.add(new Vector3d(minX, maxY, 0));
        return points;
    }

    private static double triangleArea(Vector3d a, Vector3d b, Vector3d c) {
        Vector3d ab = new Vector3d(b).sub(a);
        Vector3d ac = new Vector3d(c).sub(a);
        return ab.cross(ac).length() * 0.5;
    }

    private static double signedAreaXY(Vector3d a, Vector3d b, Vector3d c) {
        return ((b.x - a.x) * (c.y - a.y) - (c.x - a.x) * (b.y - a.y)) * 0.5;
    }

    private static double totalArea(List<Vector3d> points, List<Integer> indices) {
        double area = 0;
        for (int i = 0; i < indices.size(); i += 3) {
            area += triangleArea(points.get(indices.get(i)), points.get(indices.get(i + 1)), points.get(indices.get(i + 2)));
        }
        return area;
    }

    private static double signedTotalAreaXY(List<Vector3d> points, List<Integer> indices) {
        double area = 0;
        for (int i = 0; i < indices.size(); i += 3) {
            area += signedAreaXY(points.get(indices.get(i)), points.get(indices.get(i + 1)), points.get(indices.get(i + 2)));
        }
        return area;
    }

    private static void assertFinite(List<Vector3d> points) {
        for (Vector3d p : points) {
            assertTrue(Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z), "non finite point " + p);
        }
    }

    @Test
    void cleanPoints3dKeepsBridgeReturnVertex() {
        // keyhole ring : outer (0,0)..(0,10), back to (0,0), hole, back to (0,0)
        List<Vector3d> ring = new ArrayList<>();
        ring.add(new Vector3d(0, 0, 0));
        ring.add(new Vector3d(10, 0, 0));
        ring.add(new Vector3d(10, 10, 0));
        ring.add(new Vector3d(0, 10, 0));
        ring.add(new Vector3d(0, 0, 0)); // bridge vertex, visited twice
        ring.add(new Vector3d(4, 4, 0));
        ring.add(new Vector3d(4, 6, 0));
        ring.add(new Vector3d(6, 6, 0));
        ring.add(new Vector3d(6, 4, 0));
        ring.add(new Vector3d(4, 4, 0));
        ring.add(new Vector3d(0, 0, 0)); // closing duplicate

        List<Vector3d> clean = GeometryUtils.getCleanPoints3dArray(ring, new ArrayList<>(), 1e-10);
        assertEquals(10, clean.size());
        assertEquals(new Vector3d(0, 0, 0), clean.get(4));
        assertNotEquals(new Vector3d(0, 0, 0), clean.get(clean.size() - 1));
    }

    @Test
    void cleanPoints3dRemovesTrailingAndConsecutiveDuplicates() {
        List<Vector3d> ring = rect(0, 0, 10, 10);
        ring.add(1, new Vector3d(10, 0, 0));
        ring.add(new Vector3d(0, 0, 0));
        ring.add(new Vector3d(0, 0, 0));
        List<Vector3d> clean = GeometryUtils.getCleanPoints3dArray(ring, new ArrayList<>(), 1e-10);
        assertEquals(4, clean.size());
    }

    @Test
    void cleanPoints2DTessKeepsBridgeReturnVertex() {
        double[][] coords = {{0, 0}, {10, 0}, {10, 10}, {0, 10}, {0, 0}, {4, 4}, {4, 6}, {6, 6}, {6, 4}, {4, 4}, {0, 0}};
        List<Point2DTess> points = new ArrayList<>();
        for (double[] c : coords) {
            points.add(new Point2DTess(new Vector2d(c[0], c[1]), null, null));
        }
        List<Point2DTess> clean = new GaiaTessellator().getCleanPoints2DTessArray(points, null, 1e-10);
        assertEquals(10, clean.size());
    }

    @Test
    void keyholeRingTessellatesToFullArea() {
        double[][] coords = {{0, 0}, {10, 0}, {10, 10}, {0, 10}, {0, 0}, {4, 4}, {4, 6}, {6, 6}, {6, 4}, {4, 4}, {0, 0}};
        List<Vector3d> ring = new ArrayList<>();
        for (double[] c : coords) {
            ring.add(new Vector3dOnlyHashEquals(new Vector3d(c[0], c[1], 0)));
        }
        List<Vector3d> clean = GeometryUtils.getCleanPoints3dArray(ring, new ArrayList<>(), 1e-10);
        List<Integer> indices = new ArrayList<>();
        new GaiaTessellator().tessellate3D(clean, indices);
        assertEquals(96.0, totalArea(clean, indices), 1e-9);
    }

    @Test
    void holesAtTheSameDistanceAreAllKept() {
        List<List<Vector3d>> holes = new ArrayList<>();
        holes.add(rect(2, 2, 3, 3));
        holes.add(rect(6, 2, 7, 3));
        holes.add(rect(2, 6, 3, 7));
        holes.add(rect(6, 6, 7, 7));
        List<Vector3d> resultPoints = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        new GaiaTessellator().tessellate3D(rect(0, 0, 10, 10), holes, resultPoints, indices);
        assertEquals(96.0, totalArea(resultPoints, indices), 1e-9);
        assertEquals(96.0, Math.abs(signedTotalAreaXY(resultPoints, indices)), 1e-9);
    }

    @Test
    void bridgeDoesNotCrossUnmergedHole() {
        List<List<Vector3d>> holes = new ArrayList<>();
        holes.add(rect(10, 80, 20, 90));
        holes.add(rect(3, 93, 6, 96));
        List<Vector3d> resultPoints = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        new GaiaTessellator().tessellate3D(rect(0, 0, 100, 100), holes, resultPoints, indices);
        double expected = 10000 - 100 - 9;
        assertEquals(expected, totalArea(resultPoints, indices), 1e-6);
        assertEquals(expected, Math.abs(signedTotalAreaXY(resultPoints, indices)), 1e-6);
    }

    @Test
    void sameOrientationHoleIsHandled() {
        List<Vector3d> hole = rect(4, 4, 6, 6); // same CCW orientation as outer
        List<Vector3d> resultPoints = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        new GaiaTessellator().tessellate3D(rect(0, 0, 10, 10), List.of(hole), resultPoints, indices);
        assertEquals(96.0, totalArea(resultPoints, indices), 1e-9);
    }

    @Test
    void nearlyCollinearStartVertexUsesRobustNormal() {
        List<Vector3d> ring = new ArrayList<>();
        ring.add(new Vector3d(10, 0, 0));
        ring.add(new Vector3d(20, 0.001, 0));
        ring.add(new Vector3d(20, 0.001, 10));
        ring.add(new Vector3d(0, 0, 10));
        ring.add(new Vector3d(0, 0, 0));

        List<Integer> indices = new ArrayList<>();
        new GaiaTessellator().tessellate3D(ring, indices);
        assertFalse(indices.isEmpty());
        assertEquals(200.0, totalArea(ring, indices), 1e-3);

        List<Vector3d> resultPoints = new ArrayList<>();
        List<Integer> indices2 = new ArrayList<>();
        new GaiaTessellator().tessellate3D(ring, new ArrayList<>(), resultPoints, indices2);
        assertFinite(resultPoints);
        assertEquals(200.0, totalArea(resultPoints, indices2), 1e-3);
    }

    @Test
    void degenerateExtentDoesNotProduceNaN() {
        List<Vector3d> ring = new ArrayList<>();
        ring.add(new Vector3d(0, 0, 0));
        ring.add(new Vector3d(10, 0, 0));
        ring.add(new Vector3d(20, 0, 0));
        List<Vector3d> resultPoints = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        assertDoesNotThrow(() -> new GaiaTessellator().tessellate3D(ring, new ArrayList<>(), resultPoints, indices));
        assertFinite(resultPoints);
        assertEquals(0.0, totalArea(resultPoints, indices), 1e-9);
    }

    @Test
    void diagonalWallWithEqualXYNormalIsTessellated() {
        List<Vector3d> ring = new ArrayList<>();
        ring.add(new Vector3d(0, 0, 0));
        ring.add(new Vector3d(1, 1, 0));
        ring.add(new Vector3d(1, 1, 1));
        ring.add(new Vector3d(0, 0, 1));
        List<Integer> indices = new ArrayList<>();
        new GaiaTessellator().tessellate3D(ring, indices);
        assertEquals(6, indices.size());
        assertEquals(Math.sqrt(2), totalArea(ring, indices), 1e-9);
    }

    @Test
    void normalOfNearlyCollinearPolygonIsNotNaN() {
        // tiny angle between edges : dot can round above 1.0
        List<Vector3d> ring = new ArrayList<>();
        ring.add(new Vector3d(0, 0, 0));
        ring.add(new Vector3d(1, 1e-9, 0));
        ring.add(new Vector3d(2, 0, 0));
        ring.add(new Vector3d(2, 1, 0));
        ring.add(new Vector3d(0, 1, 0));
        Vector3d normal = new Vector3d();
        new GaiaTessellator().calculateNormal3D(ring, normal);
        assertFinite(List.of(normal));
        Vector3d normal2 = new Vector3d();
        GeometryUtils.calculateNormal3D(ring, normal2);
        assertFinite(List.of(normal2));
    }

    @Test
    void emptyAndDegenerateHolesAreSkipped() {
        List<List<Vector3d>> holes = new ArrayList<>();
        holes.add(new ArrayList<>());
        List<Vector3d> twoPoints = new ArrayList<>();
        twoPoints.add(new Vector3d(5, 5, 0));
        twoPoints.add(new Vector3d(6, 6, 0));
        holes.add(twoPoints);
        holes.add(rect(4, 4, 6, 6));
        List<Vector3d> resultPoints = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        new GaiaTessellator().tessellate3D(rect(0, 0, 10, 10), holes, resultPoints, indices);
        assertEquals(96.0, totalArea(resultPoints, indices), 1e-9);
    }

    @Test
    void largeCombPolygonIsTessellated() {
        // comb with many teeth : deep split chain without StackOverflowError
        int teeth = 300;
        List<Vector3d> ring = new ArrayList<>();
        ring.add(new Vector3d(0, 0, 0));
        ring.add(new Vector3d(teeth * 2.0, 0, 0));
        for (int i = teeth - 1; i >= 0; i--) {
            ring.add(new Vector3d(i * 2.0 + 2.0, 1, 0));
            ring.add(new Vector3d(i * 2.0 + 1.0, 2, 0));
            ring.add(new Vector3d(i * 2.0, 1, 0));
        }
        List<Integer> indices = new ArrayList<>();
        new GaiaTessellator().tessellate3D(ring, indices);
        double expected = teeth * 2.0 + teeth * 1.0; // base rectangle + triangular teeth
        assertEquals(expected, totalArea(ring, indices), 1e-6);
    }
}
