package com.gaia3d.basic.geometry.tessellator;

import com.gaia3d.basic.geometry.GaiaRectangle;
import com.gaia3d.util.GeometryUtils;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.joml.Vector2d;
import org.joml.Vector3d;

import java.util.*;

@Slf4j
@NoArgsConstructor
public class GaiaTessellator {
    public void tessellate3D(List<Vector3d> points3dArray, List<Integer> resultTrianglesIndices) {
        // 1rst, must know the normal of the polygon to project the polygon to a plane and resilve the tessellation in 2d
        Vector3d normal = new Vector3d();
        calculateProjectionNormal3D(points3dArray, normal); // the normal can be reversed

        Map<Vector3d, Integer> mapPoints3dIndices = new LinkedHashMap<>();
        int pointsCount = points3dArray.size();
        for (int i = 0; i < pointsCount; i++) {
            mapPoints3dIndices.put(points3dArray.get(i), i);
        }

        // now, with the normal, find the best plane axis aligned to project the polygon
        // possible planes : XY, XZ, YZ
        // the best plane is the plane that has the normal more aligned to the plane normal
        List<Point2DTess> projectedPoints2D = new ArrayList<>();
        String bestPlane = getBestPlaneToProject(normal);

        if (bestPlane.equals("YZ")) {
            // the best plane is the YZ plane
            for (Vector3d vertex : points3dArray) {
                projectedPoints2D.add(new Point2DTess(new Vector2d(vertex.y, vertex.z), vertex, null));
            }
        } else if (bestPlane.equals("XZ")) {
            // the best plane is the XZ plane
            for (Vector3d vertex : points3dArray) {
                projectedPoints2D.add(new Point2DTess(new Vector2d(vertex.x, vertex.z), vertex, null));
            }
        } else {
            // the best plane is the XY plane
            for (Vector3d vertex : points3dArray) {
                projectedPoints2D.add(new Point2DTess(new Vector2d(vertex.x, vertex.y), vertex, null));
            }
        }

        // clear the projectedPoints2D
        projectedPoints2D = getCleanPoints2DTessArray(projectedPoints2D, null, 1E-10);

        // now, must resolve the tessellation in 2d
        Polygon2DTess polygon2D = new Polygon2DTess(projectedPoints2D);
        List<Polygon2DTess> resultConvexPolygons = new ArrayList<>();
        tessellate2D(polygon2D, resultConvexPolygons);

        for (Polygon2DTess convexPolygon : resultConvexPolygons) {
            List<Integer> convexIndices = new ArrayList<>();
            convexPolygon.getTrianglesIndicesAsConvexPolygon(convexIndices);

            for (int idx : convexIndices) {
                Point2DTess point2D = convexPolygon.getPoint(idx);
                Vector3d parentVertex = point2D.getParentPoint();
                int parentVertexIndex = mapPoints3dIndices.get(parentVertex);
                resultTrianglesIndices.add(parentVertexIndex);
            }
        }

        polygon2D = null;
        resultConvexPolygons.clear();
    }

    public void tessellate3D(List<Vector3d> points3dArray, List<List<Vector3d>> interiorPolygons, List<Vector3d> resultPolygonPoints, List<Integer> resultTrianglesIndices) {
        // 1rst, must know the normal of the polygon to project the polygon to a plane and resolve the tessellation in 2d
        Vector3d normal = new Vector3d();
        calculateProjectionNormal3D(points3dArray, normal); // the normal can be reversed

        // now, with the normal, find the best plane axis aligned to project the polygon
        // possible planes : XY, XZ, YZ
        // the best plane is the plane that has the normal more aligned to the plane normal
        List<Point2DTess> projectedPoints2D = new ArrayList<>();
        List<List<Point2DTess>> interiorProjectedPoints2D = new ArrayList<>();
        int interiorPolygonsCount = interiorPolygons.size();

        String bestPlane = getBestPlaneToProject(normal);

        if (bestPlane.equals("YZ")) {
            // the best plane is the YZ plane
            for (Vector3d vertex : points3dArray) {
                projectedPoints2D.add(new Point2DTess(new Vector2d(vertex.y, vertex.z), vertex, null));
            }

            for (int i = 0; i < interiorPolygonsCount; i++) {
                List<Vector3d> interiorPolygon = interiorPolygons.get(i);
                List<Point2DTess> interiorProjectedPoints = new ArrayList<>();
                for (Vector3d vertex : interiorPolygon) {
                    interiorProjectedPoints.add(new Point2DTess(new Vector2d(vertex.y, vertex.z), vertex, null));
                }
                interiorProjectedPoints2D.add(interiorProjectedPoints);
            }
        } else if (bestPlane.equals("XZ")) {
            // the best plane is the XZ plane
            for (Vector3d vertex : points3dArray) {
                projectedPoints2D.add(new Point2DTess(new Vector2d(vertex.x, vertex.z), vertex, null));
            }

            for (int i = 0; i < interiorPolygonsCount; i++) {
                List<Vector3d> interiorPolygon = interiorPolygons.get(i);
                List<Point2DTess> interiorProjectedPoints = new ArrayList<>();
                for (Vector3d vertex : interiorPolygon) {
                    interiorProjectedPoints.add(new Point2DTess(new Vector2d(vertex.x, vertex.z), vertex, null));
                }
                interiorProjectedPoints2D.add(interiorProjectedPoints);
            }
        } else {
            // the best plane is the XY plane
            for (Vector3d vertex : points3dArray) {
                projectedPoints2D.add(new Point2DTess(new Vector2d(vertex.x, vertex.y), vertex, null));
            }

            for (int i = 0; i < interiorPolygonsCount; i++) {
                List<Vector3d> interiorPolygon = interiorPolygons.get(i);
                List<Point2DTess> interiorProjectedPoints = new ArrayList<>();
                for (Vector3d vertex : interiorPolygon) {
                    interiorProjectedPoints.add(new Point2DTess(new Vector2d(vertex.x, vertex.y), vertex, null));
                }
                interiorProjectedPoints2D.add(interiorProjectedPoints);
            }
        }

        // calculate the boundingRectangle of the exteriorPolygon
        GaiaRectangle boundingRectangle = new GaiaRectangle();
        int exteriorPointsCount = projectedPoints2D.size();
        for (int i = 0; i < exteriorPointsCount; i++) {
            Vector2d currPoint = projectedPoints2D.get(i).getPoint();
            if (i == 0) {
                boundingRectangle.setInit(currPoint);
            } else {
                boundingRectangle.addPoint(currPoint);
            }
        }

        // now, calculate the factor to transform the boundingRectangle to a square
        double bRectWidth = boundingRectangle.getWidth();
        double bRectHeight = boundingRectangle.getHeight();
        double xFactor = 1.0;
        double yFactor = 1.0;
        // a degenerate extent (zero width or height) is not rescaled (the factor would be Infinity -> NaN)
        boolean validExtent = bRectWidth > 0.0 && bRectHeight > 0.0 && Double.isFinite(bRectWidth) && Double.isFinite(bRectHeight);
        if (validExtent && bRectWidth > bRectHeight) {
            // the width is bigger than the height
            yFactor = bRectWidth / bRectHeight;
        } else if (validExtent && bRectWidth < bRectHeight) {
            // the height is bigger than the width
            xFactor = bRectHeight / bRectWidth;
        }

        if (xFactor > 10 || yFactor > 10) {
            // now, multiply all point2d of exterior & interior polygons by the factors
            // Exterior points
            for (int i = 0; i < exteriorPointsCount; i++) {
                Point2DTess point2D = projectedPoints2D.get(i);
                Vector2d point = point2D.getPoint();
                point.x *= xFactor;
                point.y *= yFactor;
            }

            // Interior points
            for (int i = 0; i < interiorPolygonsCount; i++) {
                List<Point2DTess> interiorPoints = interiorProjectedPoints2D.get(i);
                for (Point2DTess point2D : interiorPoints) {
                    Vector2d point = point2D.getPoint();
                    point.x *= xFactor;
                    point.y *= yFactor;
                }
            }
        }

        // clear the projectedPoints2D
        double epsilon = 1E-10; // 1e-10(original)

        // clean the exterior points
        projectedPoints2D = getCleanPoints2DTessArray(projectedPoints2D, null, epsilon);

        // clean the interior points
        for (int i = 0; i < interiorPolygonsCount; i++) {
            List<Point2DTess> interiorProjectedPoints = interiorProjectedPoints2D.get(i);
            interiorProjectedPoints = getCleanPoints2DTessArray(interiorProjectedPoints, null, epsilon);
            interiorProjectedPoints2D.set(i, interiorProjectedPoints);
        }

        // Create polygon2DTess
        Polygon2DTess exteriorPolygon2DTess = new Polygon2DTess(projectedPoints2D);

        List<Polygon2DTess> interiorPolygons2DTess = new ArrayList<>();
        for (int i = 0; i < interiorPolygonsCount; i++) {
            List<Point2DTess> interiorProjectedPoints = interiorProjectedPoints2D.get(i);
            Polygon2DTess interiorPolygon2D = new Polygon2DTess(interiorProjectedPoints);
            interiorPolygons2DTess.add(interiorPolygon2D);
        }

        // Now, check the normals. the exteriorNormal must be inverse of interiorNormals
        List<Integer> resultConcaveIndices = new ArrayList<>();
        float exteriorPolygonNormal = exteriorPolygon2DTess.calculateNormal2D(resultConcaveIndices);

        for (Polygon2DTess interiorPolygon2D : interiorPolygons2DTess) {
            List<Integer> resultConcaveIndices2 = new ArrayList<>();
            float interiorPolygonNormal = interiorPolygon2D.calculateNormal2D(resultConcaveIndices2);
            if (exteriorPolygonNormal * interiorPolygonNormal > 0) {
                // the normals are not inverse
                interiorPolygon2D.reverse();
            }
        }
        // End check the normals.--------------------------------------------------------------------------------------------

        Polygon2DTess resultPolygon2dTess = tessellateHoles(exteriorPolygon2DTess, interiorPolygons2DTess, resultTrianglesIndices);

        int pointsCount2 = resultPolygon2dTess.getPoints().size();
        for (int i = 0; i < pointsCount2; i++) {
            Point2DTess point2DTess = resultPolygon2dTess.getPoint(i);
            Vector3d parentVertex = point2DTess.getParentPoint();
            resultPolygonPoints.add(parentVertex);
        }
    }


    public List<Point2DTess> getCleanPoints2DTessArray(List<Point2DTess> points2DArray, List<Point2DTess> ResultPoints2DArray, double error) {
        // this function eliminates colineal points, same position points and check uroborus
        if (ResultPoints2DArray == null) {
            ResultPoints2DArray = new ArrayList<>();
        }

        // 1rst, check uroborus
        int pointsCount = points2DArray.size();
        Point2DTess firstPoint = null;
        Point2DTess lastPoint = null;
        for (int i = 0; i < pointsCount; i++) {
            Point2DTess currPoint = points2DArray.get(i);
            if (i == 0) {
                ResultPoints2DArray.add(currPoint);
                firstPoint = currPoint;
                lastPoint = currPoint;
                continue;
            }

            if (currPoint.equals(lastPoint) || GeometryUtils.areAproxEqualsPoints2d(currPoint.getPoint(), lastPoint.getPoint(), error)) {
                // the point is the same as the last point
                continue;
            }

            // Note : a point equal to the first point is valid in the middle of the ring (e.g. the bridge vertex of a hole merged into the
            // outer ring is visited twice). Only the closing duplicate(s) at the end of the ring are removed (uroborus).
            ResultPoints2DArray.add(currPoint);
            lastPoint = currPoint;
        }

        // the polygon is uroborus : remove the closing duplicate(s)
        while (ResultPoints2DArray.size() > 1) {
            Point2DTess tailPoint = ResultPoints2DArray.get(ResultPoints2DArray.size() - 1);
            if (tailPoint.equals(firstPoint) || GeometryUtils.areAproxEqualsPoints2d(tailPoint.getPoint(), firstPoint.getPoint(), error)) {
                ResultPoints2DArray.remove(ResultPoints2DArray.size() - 1);
            } else {
                break;
            }
        }

        // now, erase colineal points
        double dotProdError = 1.0 - 1e-10;
        pointsCount = ResultPoints2DArray.size();
        for (int i = 0; i < pointsCount; i++) {
            int idxPrev = getPrevIdx(i, pointsCount);
            int idxNext = getNextIdx(i, pointsCount);
            Point2DTess prevPoint = ResultPoints2DArray.get(idxPrev);
            Point2DTess currPoint = ResultPoints2DArray.get(i);
            Point2DTess nextPoint = ResultPoints2DArray.get(idxNext);

            Vector2d v1 = new Vector2d();
            Vector2d v2 = new Vector2d();
            currPoint.getPoint().sub(prevPoint.getPoint(), v1);
            nextPoint.getPoint().sub(currPoint.getPoint(), v2);
            v1.normalize();
            v2.normalize();

            double dotProd = v1.dot(v2);
            if (Math.abs(dotProd) >= dotProdError) {
                // the points are colineal
                ResultPoints2DArray.remove(i);
                i--;
                pointsCount--;
            }
        }

        return ResultPoints2DArray;
    }

    private Polygon2DTess eliminateHoleBySplitSegment(Polygon2DTess exteriorPolygon, Polygon2DTess hole, int extPointIdx, int holePointIdx, Polygon2DTess resultPolygon) {
        if (resultPolygon == null) {
            resultPolygon = new Polygon2DTess(new ArrayList<>());
        }

        List<Point2DTess> extPoints = exteriorPolygon.getPoints();
        List<Point2DTess> holePoints = hole.getPoints();
        int extPointsCount = extPoints.size();
        int holePointsCount = holePoints.size();

        // 1rst, copy the extPolygon into resultPolygon, starting from extPointIdx
        boolean finished = false;
        int i = 0;
        int currIdx = extPointIdx;
        while (!finished && i < extPointsCount) {
            Point2DTess point = extPoints.get(currIdx);
            resultPolygon.addPoint(point);
            currIdx = getNextIdx(currIdx, extPointsCount);
            if (currIdx == extPointIdx) {
                finished = true;

                // must add the 1rst point
                point = exteriorPolygon.getPoint(currIdx);
                Vector2d newPoint = new Vector2d(point.getPoint().x, point.getPoint().y);
                Point2DTess newPoint2dtess = new Point2DTess(newPoint, point.getParentPoint(), null);
                resultPolygon.addPoint(newPoint2dtess);
            }
            i++;
        }

        // now copy the holePolygon into resultPolygon, starting from holePointIdx
        finished = false;
        i = 0;
        currIdx = holePointIdx;
        while (!finished && i < holePointsCount) {
            Point2DTess point = holePoints.get(currIdx);
            resultPolygon.addPoint(point);
            currIdx = getNextIdx(currIdx, holePointsCount);
            if (currIdx == holePointIdx) {
                finished = true;

                // must add the 1rst point
                point = hole.getPoint(currIdx);
                Vector2d newPoint = new Vector2d(point.getPoint().x, point.getPoint().y);
                Point2DTess newPoint2dtess = new Point2DTess(newPoint, point.getParentPoint(), null);
                resultPolygon.addPoint(newPoint2dtess);

            }
            i++;
        }

        return resultPolygon;
    }

    private Polygon2DTess eliminateHole(Polygon2DTess exteriorPolygon, Polygon2DTess hole, List<Polygon2DTess> remainingHoles, Polygon2DTess resultPolygon) {
        if (resultPolygon == null) {
            resultPolygon = new Polygon2DTess(new ArrayList<>());
        }

        int holePointIdx = hole.getMostLeftDownPoint2DIdx();
        Point2DTess holeLeftDownPoint = hole.getPoint(holePointIdx);
        List<Integer> exteriorSortedIndices = new ArrayList<>();
        getPointsIdxSortedByDistToPoint(exteriorPolygon, holeLeftDownPoint, exteriorSortedIndices);

        List<Integer> resultConvexIndices = new ArrayList<>();
        float normalExteriorPolygon = exteriorPolygon.calculateNormal2D(resultConvexIndices);
        int extPointsCount = exteriorSortedIndices.size();
        double error = 1E-10;

        // 1rst pass : for each exterior point (nearest first) try only the closest hole point.
        // 2nd pass : for each exterior point try all the hole points (nearest first).
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < extPointsCount; i++) {
                int extPointIdx = exteriorSortedIndices.get(i);
                Point2DTess extPoint = exteriorPolygon.getPoint(extPointIdx);

                // Now, find the closest point of the hole with the extPoint
                List<Integer> holeSortedIndices = new ArrayList<>();
                getPointsIdxSortedByDistToPoint(hole, extPoint, holeSortedIndices);
                int holeCandidatesCount = pass == 0 ? Math.min(1, holeSortedIndices.size()) : holeSortedIndices.size();
                for (int j = pass == 0 ? 0 : 1; j < holeCandidatesCount; j++) {
                    holePointIdx = holeSortedIndices.get(j);
                    Point2DTess holePoint = hole.getPoint(holePointIdx);

                    Segment2DTess segment = new Segment2DTess(extPoint, holePoint);
                    if (!isValidBridge(segment, exteriorPolygon, hole, remainingHoles, error)) {
                        continue;
                    }

                    // eliminate the hole by split the segment
                    Polygon2DTess resultPolygonAux = new Polygon2DTess(new ArrayList<>());
                    eliminateHoleBySplitSegment(exteriorPolygon, hole, extPointIdx, holePointIdx, resultPolygonAux);

                    // now, check the resultPolygonAux butterfly case
                    resultConvexIndices.clear();
                    float normal = resultPolygonAux.calculateNormal2D(resultConvexIndices);
                    if (normal * normalExteriorPolygon > 0) {
                        // the resultPolygon is not butterfly
                        resultPolygon.points.clear();
                        resultPolygon.points.addAll(resultPolygonAux.points);
                        return resultPolygon;
                    }
                }
            }
        }

        log.warn("No valid bridge found to eliminate a hole ({} points), the hole is ignored.", hole.getPointsCount());
        return exteriorPolygon;
    }

    /**
     * The bridge segment must not cross the current exterior polygon (that contains the already merged holes), the hole itself,
     * nor touch any of the holes that are not merged yet.
     */
    private boolean isValidBridge(Segment2DTess segment, Polygon2DTess exteriorPolygon, Polygon2DTess hole, List<Polygon2DTess> remainingHoles, double error) {
        if (exteriorPolygon.isSegmentIntersectingPolygon(segment, error)) {
            return false;
        }
        if (hole.isSegmentIntersectingPolygon(segment, error)) {
            return false;
        }
        if (remainingHoles != null) {
            Point2DTess intersectionPoint = new Point2DTess(null, null, null);
            Segment2DTess holeSegment = new Segment2DTess(null, null);
            for (Polygon2DTess remainingHole : remainingHoles) {
                if (remainingHole == hole) {
                    continue;
                }
                int pointsCount = remainingHole.getPointsCount();
                for (int i = 0; i < pointsCount; i++) {
                    holeSegment.setPoint1(remainingHole.getPoint(i));
                    holeSegment.setPoint2(remainingHole.getPoint((i + 1) % pointsCount));
                    // the bridge endpoints never belong to a remaining hole, so any contact is invalid
                    if (holeSegment.intersectionWithSegment(segment, intersectionPoint, error) != 0) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private void getPointsIdxSortedByDistToPoint(Polygon2DTess polygon, Point2DTess point, List<Integer> resultSortedIndices) {
        // get the points sorted by distance to the point
        List<Point2DTess> points = polygon.getPoints();
        int pointsCount = points.size();
        if (pointsCount == 0) {
            return;
        }

        Map<Integer, Double> mapIdxDist = new LinkedHashMap<>();
        for (int i = 0; i < pointsCount; i++) {
            Point2DTess point2D = points.get(i);
            if (point2D == point) {
                // skip the same point
                continue;
            }
            double dist = point.squareDistanceTo(point2D);
            mapIdxDist.put(i, dist);
        }

        // sort the map
        mapIdxDist.entrySet().stream().sorted(Map.Entry.comparingByValue()).forEachOrdered(x -> resultSortedIndices.add(x.getKey()));
    }

    public void tessellateHoles2D(List<Vector2d> exteriorPoints, List<List<Vector2d>> interiorPoints, List<Vector2d> resultPositions, List<Integer> resultIndices) {
        // make exteriorPolygon2DTess
        List<Point2DTess> points = new ArrayList<>();
        for (Vector2d point : exteriorPoints) {
            points.add(new Point2DTess(point, null, null));
        }

        Polygon2DTess exteriorPolygon = new Polygon2DTess(points);
        List<Polygon2DTess> interiorPolygons = new ArrayList<>();
        for (List<Vector2d> holePoints : interiorPoints) {
            points = new ArrayList<>();
            for (Vector2d point : holePoints) {
                points.add(new Point2DTess(point, null, null));
            }
            Polygon2DTess hole = new Polygon2DTess(points);
            interiorPolygons.add(hole);
        }

        List<Integer> resultIndices2 = new ArrayList<>();
        Polygon2DTess resultPolygon = tessellateHoles(exteriorPolygon, interiorPolygons, resultIndices2);

        int pointsCount = resultPolygon.getPoints().size();
        for (int i = 0; i < pointsCount; i++) {
            Point2DTess point = resultPolygon.getPoint(i);
            Vector2d point2D = point.getPoint();
            resultPositions.add(point2D);
        }

        resultIndices.addAll(resultIndices2);

    }

    public Polygon2DTess tessellateHoles(Polygon2DTess exteriorPolygon, List<Polygon2DTess> interiorPolygons, List<Integer> resultIndices) {
        // check polygons sense
        GaiaRectangle exteriorBRect = exteriorPolygon.getBoundingRectangle();
        Vector2d extMinPoint = exteriorBRect.getLeftBottomPoint();
        // Note : a list (not a map keyed by distance) so that holes at the same distance are all kept
        List<Polygon2DTess> sortedPolygons = new ArrayList<>();
        Map<Polygon2DTess, Double> mapHoleSquareDist = new IdentityHashMap<>();

        for (Polygon2DTess hole : interiorPolygons) {
            if (hole == null || hole.getPointsCount() < 3 || hole.calculateNormal2D(new ArrayList<>()) == 0.0f) {
                // empty or degenerate hole (less than 3 points, or zero area)
                continue;
            }
            int mostLeftDownPointIdx = hole.getMostLeftDownPoint2DIdx();
            if (mostLeftDownPointIdx < 0) {
                continue;
            }
            Point2DTess mostLeftDownPoint = hole.getPoint(mostLeftDownPointIdx);

            double squareDist = extMinPoint.distanceSquared(mostLeftDownPoint.getPoint()); // original
            mapHoleSquareDist.put(hole, squareDist);
            sortedPolygons.add(hole);
        }

        // must sort the holes from small to big squaredDist
        sortedPolygons.sort(Comparator.comparingDouble(mapHoleSquareDist::get));

        List<Polygon2DTess> remainingHoles = new ArrayList<>(sortedPolygons);
        for (Polygon2DTess hole : sortedPolygons) {
            remainingHoles.remove(0);
            exteriorPolygon = eliminateHole(exteriorPolygon, hole, remainingHoles, null);
        }

        List<Polygon2DTess> resultConvexPolygons = new ArrayList<>();
        this.tessellate2D(exteriorPolygon, resultConvexPolygons);
        exteriorPolygon.setPointsIdxInList();

        // Make maps & Arrays
        int extPointsCount = exteriorPolygon.getPoints().size();
        // make map <originalPoints3d, originalPoint3d>
        Map<Vector3d, Vector3d> mapOriginalPoint2DOriginalPoint = new LinkedHashMap<>();
        for (int i = 0; i < extPointsCount; i++) {
            Point2DTess point2D = exteriorPolygon.getPoint(i);
            Vector3d originalPoint = point2D.getParentPoint();
            mapOriginalPoint2DOriginalPoint.put(originalPoint, originalPoint);
        }

        // make originalPoints3d array from mapOriginalPoint2DOriginalPoint
        List<Vector3d> originalPoints3d = new ArrayList<>(mapOriginalPoint2DOriginalPoint.keySet());

        // make map <originalPoint3d, idx>
        Map<Vector3d, Integer> mapOriginalPoint2DIdx = new LinkedHashMap<>();
        int originalPoints3dCount = originalPoints3d.size();
        for (int i = 0; i < originalPoints3dCount; i++) {
            Vector3d originalPoint = originalPoints3d.get(i);
            mapOriginalPoint2DIdx.put(originalPoint, i);
        }
        // End make maps & Arrays.-------------------------------------------------------------------------------------------

        // finally create the resultPolygon
        Polygon2DTess resultPolygon = new Polygon2DTess(new ArrayList<>());
        for (int i = 0; i < originalPoints3dCount; i++) {
            Point2DTess point2D = new Point2DTess(new Vector2d(), originalPoints3d.get(i), null);
            resultPolygon.addPoint(point2D);
        }

        for (Polygon2DTess convexPolygon : resultConvexPolygons) {
            List<Integer> convexIndices = new ArrayList<>();
            convexPolygon.getTrianglesIndicesAsConvexPolygon(convexIndices);

            for (int idx : convexIndices) {
                Point2DTess point2D = convexPolygon.getPoint(idx);
                Vector3d parentVertex = point2D.getParentPoint();
                int idxInList = mapOriginalPoint2DIdx.get(parentVertex);
                resultIndices.add(idxInList);
                resultPolygon.getPoint(idxInList).getPoint().set(point2D.getPoint());
            }
        }

        return resultPolygon;
    }

    public void getPointsIdxSortedByDistToPoint(Point2DTess point, List<Point2DTess> points, List<Integer> resultIndices) {
        // get the points sorted by distance to the point
        int pointsCount = points.size();
        if (pointsCount == 0) {
            return;
        }

        Map<Integer, Double> mapIdxDist = new LinkedHashMap<>();
        for (int i = 0; i < pointsCount; i++) {
            Point2DTess point2D = points.get(i);
            if (point2D == point) {
                // skip the same point
                continue;
            }
            double dist = point.squareDistanceTo(point2D);
            mapIdxDist.put(i, dist);
        }

        // sort the map
        mapIdxDist.entrySet().stream().sorted(Map.Entry.comparingByValue()).forEachOrdered(x -> resultIndices.add(x.getKey()));
    }

    public void tessellate2D(Polygon2DTess polygon2D, List<Polygon2DTess> resultConvexPolygons) {
        // iterative (explicit stack) instead of recursive, to avoid StackOverflowError with polygons of thousands of vertices
        Deque<Polygon2DTess> pendingPolygons = new ArrayDeque<>();
        pendingPolygons.push(polygon2D);
        while (!pendingPolygons.isEmpty()) {
            tessellate2DStep(pendingPolygons.pop(), resultConvexPolygons, pendingPolygons);
        }
    }

    private void tessellate2DStep(Polygon2DTess polygon2D, List<Polygon2DTess> resultConvexPolygons, Deque<Polygon2DTess> pendingPolygons) {
        // 1rst, must know the normal of the polygon to project the polygon to a plane and resolve the tessellation in 2d
        List<Integer> concaveIndices = new ArrayList<>();
        float normal = polygon2D.calculateNormal2D(concaveIndices);

        int concaveIndicesCount = concaveIndices.size();
        if (concaveIndicesCount == 0) {
            // the polygon is convex
            resultConvexPolygons.add(polygon2D);
            return;
        }

        // the polygon is concave
        // now, for any concave vertex, find the closest vertex to split the polygon
        boolean finded = false;
        int idxB = -1;
        int i = 0;
        double error = 1E-10;
        while (!finded && i < concaveIndicesCount) {
            int idxA = concaveIndices.get(i);
            Point2DTess pointA = polygon2D.getPoint(idxA);

            List<Integer> sortedIndices = new ArrayList<>();
            getPointsIdxSortedByDistToPoint(pointA, polygon2D.getPoints(), sortedIndices);

            for (Integer sortedIndex : sortedIndices) {
                idxB = sortedIndex;
                if (idxA == idxB) {
                    // skip the same point
                    continue;
                }

                // skip adjacent points
                if (idxA == polygon2D.getPrevIdx(idxB) || idxA == polygon2D.getNextIdx(idxB)) {
                    continue;
                }

                Point2DTess pointB = polygon2D.getPoint(idxB);
                Segment2DTess segment = new Segment2DTess(pointA, pointB);
                if (segment.getLengthSquared() < error) {
                    // the segment is too short
                    continue;
                }

                if (polygon2D.isSegmentIntersectingPolygon(segment, error)) {
                    // the segment is intersecting the polygon
                    continue;
                }

                List<Polygon2DTess> resultSplittedPolygons = new ArrayList<>();
                polygon2D.splitPolygon(idxA, idxB, resultSplittedPolygons);

                if (resultSplittedPolygons.size() < 2) {
                    // the polygon failed to split
                    continue;
                }

                Polygon2DTess polygonA = resultSplittedPolygons.get(0);
                Polygon2DTess polygonB = resultSplittedPolygons.get(1);
                List<Integer> concaveIndicesA = new ArrayList<>();
                List<Integer> concaveIndicesB = new ArrayList<>();
                float normalA = polygonA.calculateNormal2D(concaveIndicesA);
                float normalB = polygonB.calculateNormal2D(concaveIndicesB);

                if (normalA == normal && normalB == normal) {
                    // the polygon was splitted successfully
                    // polygonA is processed before polygonB (same order as the former recursion)
                    if (concaveIndicesA.isEmpty() && concaveIndicesB.isEmpty()) {
                        resultConvexPolygons.add(polygonA);
                        resultConvexPolygons.add(polygonB);
                    } else {
                        pendingPolygons.push(polygonB);
                        pendingPolygons.push(polygonA);
                    }

                    finded = true;
                    break;
                }
            }
            i++;
        }

        if (!finded) {
            log.debug("No valid diagonal found to split a concave polygon ({} points), the polygon is ignored.", polygon2D.getPointsCount());
        }
    }

    private String getBestPlaneToProject(Vector3d normal) {
        float absX = Math.abs((float) normal.x);
        float absY = Math.abs((float) normal.y);
        float absZ = Math.abs((float) normal.z);

        // Note : ">=" (same as GeometryUtils.getBestPlaneToProject), a wall with |nx| == |ny| > |nz| must not be projected to XY
        if (absX == 0.0f && absY == 0.0f && absZ == 0.0f) {
            // degenerate (zero) normal
            return "XY";
        } else if (absX >= absY && absX >= absZ) {
            // the best plane is the YZ plane
            return "YZ";
        } else if (absY >= absX && absY >= absZ) {
            // the best plane is the XZ plane
            return "XZ";
        } else {
            // the best plane is the XY plane
            return "XY";
        }
    }

    private boolean isValidVector(Vector3d vector) {
        boolean valid;
        if (!Double.isNaN(vector.get(0)) && !Double.isNaN(vector.get(1)) && !Double.isNaN(vector.get(2))) {
            // check if vector is zero
            valid = vector.x != 0.0 || vector.y != 0.0 || vector.z != 0.0;
        } else {
            valid = false;
        }

        return valid;
    }

    private boolean isValidVector(Vector2d vector) {
        boolean valid;
        if (!Double.isNaN(vector.get(0)) && !Double.isNaN(vector.get(1))) {
            // check if vector is zero
            valid = vector.x != 0.0 || vector.y != 0.0;
        } else {
            valid = false;
        }

        return valid;
    }

    public int getNextIdx(int idx, int pointsCount) {
        return (idx + 1) % pointsCount;
    }

    public int getPrevIdx(int idx, int pointsCount) {
        return (idx + pointsCount - 1) % pointsCount;
    }

    /**
     * Normal used to choose the projection plane : Newell normal (sum over all edges), robust against a nearly collinear start vertex.
     * Falls back to calculateFastNormal3D when the Newell normal is degenerate.
     */
    public void calculateProjectionNormal3D(List<Vector3d> polygon, Vector3d resultNormal) {
        GeometryUtils.calculateNewellNormal3D(polygon, resultNormal);
        if (!isValidVector(resultNormal) || !Double.isFinite(resultNormal.x) || !Double.isFinite(resultNormal.y) || !Double.isFinite(resultNormal.z)) {
            resultNormal.set(0.0, 0.0, 0.0);
            calculateFastNormal3D(polygon, resultNormal);
        }
    }

    public void calculateFastNormal3D(List<Vector3d> polygon, Vector3d resultNormal) {
        // take the 1rst valid cross product
        int pointsCount = polygon.size();
        if (pointsCount < 3) {
            return;
        }

        for (int i = 0; i < pointsCount; i++) {
            int idxNext = getNextIdx(i, pointsCount);
            int idxPrev = getPrevIdx(i, pointsCount);
            Vector3d currPoint = polygon.get(i);
            Vector3d nextPoint = polygon.get(idxNext);
            Vector3d prevPoint = polygon.get(idxPrev);

            Vector3d v1 = new Vector3d();
            Vector3d v2 = new Vector3d();
            currPoint.sub(prevPoint, v1);
            // check if v1 valid
            if (!isValidVector(v1)) {
                // v1 is invalid
                continue;
            }
            v1.normalize();

            nextPoint.sub(currPoint, v2);
            // check if v2 valid
            if (!isValidVector(v2)) {
                // v2 is invalid
                continue;
            }
            v2.normalize();

            Vector3d cross = new Vector3d();
            v1.cross(v2, cross);
            if (isValidVector(cross)) {
                // cross is valid
                cross.normalize();
                resultNormal.set(cross);
                return;
            }
        }
    }

    public void calculateNormal3D(List<Vector3d> polygon, Vector3d resultNormal) {
        // calculate the normal of the polygon
        int pointsCount = polygon.size();
        if (pointsCount < 3) {
            return;
        }

        for (int i = 0; i < pointsCount; i++) {
            int idxNext = getNextIdx(i, pointsCount);
            int idxPrev = getPrevIdx(i, pointsCount);
            Vector3d currPoint = polygon.get(i);
            Vector3d nextPoint = polygon.get(idxNext);
            Vector3d prevPoint = polygon.get(idxPrev);

            Vector3d v1 = new Vector3d();
            Vector3d v2 = new Vector3d();
            currPoint.sub(prevPoint, v1);
            // check if v1 valid
            if (!isValidVector(v1)) {
                // v1 is invalid
                continue;
            }
            v1.normalize();

            nextPoint.sub(currPoint, v2);
            // check if v2 valid
            if (!isValidVector(v2)) {
                // v2 is invalid
                continue;
            }
            v2.normalize();

            Vector3d cross = new Vector3d();
            v1.cross(v2, cross);

            if (!isValidVector(cross)) {
                // cross is invalid
                continue;
            }

            cross.normalize();

            double dotProd = v1.dot(v2);
            double angRad = Math.acos(Math.max(-1.0, Math.min(1.0, dotProd))); // because v1 and v2 are normalized (clamped against rounding)

            resultNormal.add(cross.x * angRad, cross.y * angRad, cross.z * angRad);
        }

        resultNormal.normalize();
    }
}
