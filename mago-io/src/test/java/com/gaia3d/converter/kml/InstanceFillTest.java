package com.gaia3d.converter.kml;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.proj4j.BasicCoordinateTransform;
import org.locationtech.proj4j.CRSFactory;
import org.locationtech.proj4j.CoordinateReferenceSystem;
import org.locationtech.proj4j.ProjCoordinate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class InstanceFillTest {
    private static final GeometryFactory FACTORY = new GeometryFactory();
    private static final CoordinateReferenceSystem TM = new CRSFactory().createFromName("EPSG:5186");
    private static final CoordinateReferenceSystem WGS84 = new CRSFactory().createFromName("EPSG:4326");
    private static final CoordinateReferenceSystem WEB_MERCATOR = new CRSFactory().createFromName("EPSG:3857");

    @Test
    void theCountFollowsTheAreaInEveryCrs() {
        // 1 km x 1 km with one instance per 5 m x 5 m: 40,000 instances
        Polygon meters = rectangle(200000, 500000, 201000, 501000);
        assertEquals(40000, fill(meters, TM, 1).size(), 400);
        assertEquals(40000, fill(transform(meters, TM, WGS84), null, 1).size(), 400);
        assertEquals(40000, fill(transform(meters, TM, WEB_MERCATOR), WEB_MERCATOR, 1).size(), 400);
    }

    @Test
    void holesStayEmpty() {
        Polygon withHole = FACTORY.createPolygon(ring(0, 0, 100, 100), new LinearRing[]{ring(25, 25, 75, 75)});
        List<TileTransformInfo> instances = fill(withHole, TM, 1);
        assertEquals(300, instances.size(), 15);
        List<TileTransformInfo> inHole = fill(rectangle(25, 25, 75, 75), TM, 1);
        Set<String> positions = new HashSet<>();
        instances.forEach(instance -> positions.add(key(instance)));
        inHole.forEach(instance -> assertFalse(positions.contains(key(instance))));
    }

    @Test
    void neighboursSharingAnEdgeDoNotDoubleInstances() {
        int left = fill(rectangle(0, 0, 50, 100), TM, 1).size();
        int right = fill(rectangle(50, 0, 100, 100), TM, 1).size();
        int whole = fill(rectangle(0, 0, 100, 100), TM, 1).size();
        assertEquals(whole, left + right);
    }

    @Test
    void anInvalidRingEnds() {
        Polygon bowTie = FACTORY.createPolygon(new Coordinate[]{
                new Coordinate(0, 0), new Coordinate(100, 100), new Coordinate(100, 0), new Coordinate(0, 100), new Coordinate(0, 0)});
        assertFalse(fill(bowTie, TM, 1).isEmpty());
    }

    @Test
    void threadsGiveTheSameInstancesInTheSameOrder() {
        Polygon polygon = FACTORY.createPolygon(new Coordinate[]{
                new Coordinate(0, 0), new Coordinate(3000, 200), new Coordinate(2500, 2600), new Coordinate(1200, 1100),
                new Coordinate(300, 2900), new Coordinate(0, 0)});
        List<TileTransformInfo> single = fill(polygon, TM, 1);
        List<TileTransformInfo> parallel = fill(polygon, TM, 6);
        assertEquals(single.size(), parallel.size());
        for (int i = 0; i < single.size(); i++) {
            assertEquals(single.get(i).getPosition(), parallel.get(i).getPosition());
            assertEquals(single.get(i).getHeading(), parallel.get(i).getHeading());
        }
    }

    @Test
    void instancesKeepTheirDistance() {
        // the jitter stays in the middle 80% of a 5 m cell, so neighbours are at least 1 m apart (in meters, by the TM grid)
        Polygon square = rectangle(200000, 500000, 200050, 500050);
        List<double[]> points = new ArrayList<>();
        BasicCoordinateTransform toTm = new BasicCoordinateTransform(WGS84, TM);
        for (TileTransformInfo instance : fill(square, TM, 1)) {
            ProjCoordinate tm = toTm.transform(new ProjCoordinate(instance.getPosition().x, instance.getPosition().y), new ProjCoordinate());
            points.add(new double[]{tm.x, tm.y});
        }
        assertEquals(100, points.size(), 2);
        for (int i = 0; i < points.size(); i++) {
            for (int j = i + 1; j < points.size(); j++) {
                assertTrue(Math.hypot(points.get(i)[0] - points.get(j)[0], points.get(i)[1] - points.get(j)[1]) > 0.99);
            }
        }
    }

    private static List<TileTransformInfo> fill(Polygon polygon, CoordinateReferenceSystem crs, int threads) {
        List<TileTransformInfo> result = new ArrayList<>();
        try (InstanceFill fill = new InstanceFill(crs, threads, result::add)) {
            fill.add("tree", polygon, 1.0, 5.0, 0.0, 0.0, true, Map.of());
        }
        return result;
    }

    private static String key(TileTransformInfo instance) {
        return instance.getPosition().x + "," + instance.getPosition().y;
    }

    private static Polygon rectangle(double minX, double minY, double maxX, double maxY) {
        return FACTORY.createPolygon(ring(minX, minY, maxX, maxY));
    }

    private static LinearRing ring(double minX, double minY, double maxX, double maxY) {
        return FACTORY.createLinearRing(new Coordinate[]{
                new Coordinate(minX, minY), new Coordinate(maxX, minY), new Coordinate(maxX, maxY), new Coordinate(minX, maxY), new Coordinate(minX, minY)});
    }

    private static Polygon transform(Polygon polygon, CoordinateReferenceSystem from, CoordinateReferenceSystem to) {
        BasicCoordinateTransform transform = new BasicCoordinateTransform(from, to);
        Coordinate[] coordinates = polygon.getExteriorRing().getCoordinates();
        Coordinate[] result = new Coordinate[coordinates.length];
        for (int i = 0; i < coordinates.length; i++) {
            ProjCoordinate projected = transform.transform(new ProjCoordinate(coordinates[i].x, coordinates[i].y), new ProjCoordinate());
            result[i] = new Coordinate(projected.x, projected.y);
        }
        return FACTORY.createPolygon(result);
    }
}
