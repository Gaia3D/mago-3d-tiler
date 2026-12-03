package com.gaia3d.converter;

import com.gaia3d.basic.geometry.tessellator.Point2DTess;
import com.gaia3d.basic.geometry.tessellator.Segment2DTess;
import com.gaia3d.util.VectorUtils;
import lombok.extern.slf4j.Slf4j;
import org.joml.Vector2d;
import org.locationtech.jts.geom.Coordinate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
public class InnerRingRemover {

    public Coordinate[] removeAll(Coordinate[] outerRing, List<Coordinate[]> innerRings) {
        PolygonFilter polygonFilter = new PolygonFilter();

        List<Coordinate> outerRingList = List.of(outerRing);
        List<Vector2d> outerRingVector = outerRingList.stream()
                .map(c -> new Vector2d(c.x, c.y))
                .collect(Collectors.toList());
        outerRingVector = polygonFilter.filter(outerRingVector);
        double outerSignedArea = signedArea(outerRingVector);

        List<InnerRing> innerRingObjects = new ArrayList<>();
        if (outerRingVector.size() >= 4 && outerSignedArea != 0.0) {
            for (Coordinate[] innerRing : innerRings) {
                if (innerRing == null || innerRing.length < 3) {
                    continue;
                }
                List<Vector2d> innerRingVector = Stream.of(innerRing)
                        .map(c -> new Vector2d(c.x, c.y))
                        .collect(Collectors.toList());
                innerRingVector = polygonFilter.filter(innerRingVector);
                double innerSignedArea = signedArea(innerRingVector);
                if (innerRingVector.size() < 4 || innerSignedArea == 0.0) {
                    // empty or degenerate inner ring (less than 3 distinct points or zero area)
                    log.debug("Degenerate inner ring is ignored.");
                    continue;
                }
                if (innerSignedArea * outerSignedArea > 0.0) {
                    // the inner ring must have the opposite winding of the outer ring
                    Collections.reverse(innerRingVector);
                }
                innerRingObjects.add(new InnerRing(innerRingVector));
            }
        }

        innerRingObjects = innerRingObjects.stream().sorted((a, b) -> Double.compare(a.getMinValue(), b.getMinValue())).toList();

        List<InnerRing> remainingInnerRings = new ArrayList<>(innerRingObjects);
        for (InnerRing innerRingObject : innerRingObjects) {
            remainingInnerRings.remove(0);
            outerRingVector = removeRing(outerRingVector, innerRingObject, remainingInnerRings);
        }

        List<Coordinate> result = outerRingVector.stream()
                .map(v -> new Coordinate(v.x, v.y))
                .toList();
        outerRing = result.toArray(new Coordinate[0]);

        return outerRing;
    }

    public List<Vector2d> removeRing(List<Vector2d> outerRingVector, InnerRing innerRing) {
        return removeRing(outerRingVector, innerRing, Collections.emptyList());
    }

    /**
     * Merges the inner ring into the outer ring through a bridge segment.
     * The bridge is the nearest (inner vertex, outer vertex) pair whose segment does not cross nor touch the outer ring,
     * the inner ring, or any of the other inner rings not merged yet. If no valid bridge exists, the inner ring is ignored.
     */
    public List<Vector2d> removeRing(List<Vector2d> outerRingVector, InnerRing innerRing, List<InnerRing> otherInnerRings) {
        List<Vector2d> innerRingVector = innerRing.getCoordinates();
        int outerCount = openSize(outerRingVector);
        int innerCount = openSize(innerRingVector);
        if (outerCount < 3 || innerCount < 3) {
            return outerRingVector;
        }

        // 1rst pass : the leftDown vertex of the inner ring (index 0) with the outer vertices, nearest first
        Vector2d innerLeftDown = innerRingVector.get(0);
        List<Integer> outerIndices = new ArrayList<>();
        for (int i = 0; i < outerCount; i++) {
            outerIndices.add(i);
        }
        outerIndices.sort(Comparator.comparingDouble(i -> outerRingVector.get(i).distanceSquared(innerLeftDown)));
        for (int outerIdx : outerIndices) {
            if (isValidBridge(innerLeftDown, outerRingVector.get(outerIdx), outerRingVector, innerRingVector, otherInnerRings)) {
                return combine(rotateClosedRing(outerRingVector, outerIdx), innerRingVector);
            }
        }

        // 2nd pass : all the (inner vertex, outer vertex) pairs, nearest first
        List<int[]> pairs = new ArrayList<>();
        for (int j = 1; j < innerCount; j++) {
            for (int i = 0; i < outerCount; i++) {
                pairs.add(new int[]{j, i});
            }
        }
        pairs.sort(Comparator.comparingDouble(p -> innerRingVector.get(p[0]).distanceSquared(outerRingVector.get(p[1]))));
        for (int[] pair : pairs) {
            if (isValidBridge(innerRingVector.get(pair[0]), outerRingVector.get(pair[1]), outerRingVector, innerRingVector, otherInnerRings)) {
                return combine(rotateClosedRing(outerRingVector, pair[1]), rotateClosedRing(innerRingVector, pair[0]));
            }
        }

        log.warn("No valid bridge found to remove an inner ring ({} points), the inner ring is ignored.", innerCount);
        return outerRingVector;
    }

    private boolean isValidBridge(Vector2d innerPoint, Vector2d outerPoint, List<Vector2d> outerRingVector, List<Vector2d> innerRingVector, List<InnerRing> otherInnerRings) {
        double error = 1E-10;
        Segment2DTess cuttingSegment = new Segment2DTess(new Point2DTess(innerPoint, null, null), new Point2DTess(outerPoint, null, null));
        if (crossesRing(cuttingSegment, outerRingVector, false, error) || crossesRing(cuttingSegment, innerRingVector, false, error)) {
            return false;
        }
        if (otherInnerRings != null) {
            for (InnerRing otherInnerRing : otherInnerRings) {
                if (crossesRing(cuttingSegment, otherInnerRing.getCoordinates(), true, error)) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean crossesRing(Segment2DTess cuttingSegment, List<Vector2d> ring, boolean anyContact, double error) {
        int count = ring.size();
        Point2DTess intersectionPoint = new Point2DTess(null, null, null);
        for (int j = 0; j < count; j++) {
            Vector2d a = ring.get(j);
            Vector2d b = ring.get((j + 1) % count);
            if (a.equals(b)) {
                continue;
            }
            Segment2DTess ringSegment = new Segment2DTess(new Point2DTess(a, null, null), new Point2DTess(b, null, null));
            // 1 = proper crossing, 4,5 = the bridge passes through a vertex of the ring, 6 = collinear overlap
            // 2,3 = a bridge endpoint lies on the ring segment (allowed for the rings that contain the bridge endpoints)
            int intersectionType = cuttingSegment.intersectionWithSegment(ringSegment, intersectionPoint, error);
            if (intersectionType == 1 || intersectionType == 4 || intersectionType == 5 || intersectionType == 6) {
                return true;
            }
            if (anyContact && intersectionType != 0) {
                return true;
            }
        }
        return false;
    }

    private int openSize(List<Vector2d> closedRing) {
        int size = closedRing.size();
        if (size > 1 && closedRing.get(0).equals(closedRing.get(size - 1))) {
            size--;
        }
        return size;
    }

    /**
     * Returns a new closed ring that starts (and ends) at the given index. The input is not modified.
     */
    private List<Vector2d> rotateClosedRing(List<Vector2d> closedRing, int index) {
        int size = openSize(closedRing);
        List<Vector2d> result = new ArrayList<>(size + 1);
        for (int i = 0; i < size; i++) {
            result.add(closedRing.get((index + i) % size));
        }
        if (!result.isEmpty()) {
            result.add(new Vector2d(result.get(0)));
        }
        return result;
    }

    private double signedArea(List<Vector2d> ring) {
        // relative to the 1rst point to keep the precision with big (e.g. projected) coordinates
        double area = 0.0;
        int count = ring.size();
        if (count < 3) {
            return area;
        }
        Vector2d origin = ring.get(0);
        for (int i = 0; i < count; i++) {
            Vector2d a = ring.get(i);
            Vector2d b = ring.get((i + 1) % count);
            area += (a.x - origin.x) * (b.y - origin.y) - (b.x - origin.x) * (a.y - origin.y);
        }
        return area * 0.5;
    }

    public List<Vector2d> combine(List<Vector2d> outerRing, List<Vector2d> innerRing) {
        List<Vector2d> result = new ArrayList<>();
        result.addAll(outerRing);
        result.addAll(innerRing);
        result.add(new Vector2d(outerRing.get(0)));
        return result;
    }

    public List<Vector2d> changeOrder(List<Vector2d> list, int index) {
        if (list.get(0).equals(list.get(list.size() - 1))) {
            list.remove(list.size() - 1);
        }

        List<Vector2d> result = list.subList(index, list.size());
        result.addAll(list.subList(0, index));

        if (!result.isEmpty()) {
            result.add(new Vector2d(result.get(0)));
        }
        return result;
    }

    public double cross(Vector2d a, Vector2d b, Vector2d c) {
        Vector2d ab = a.sub(b, new Vector2d());
        ab.normalize();
        Vector2d bc = b.sub(c, new Vector2d());
        bc.normalize();
        return VectorUtils.cross(ab, bc);
    }
}
