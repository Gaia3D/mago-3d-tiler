package com.gaia3d.converter.kml;

import lombok.extern.slf4j.Slf4j;
import org.joml.Vector3d;
import org.locationtech.jts.geom.*;
import org.locationtech.proj4j.BasicCoordinateTransform;
import org.locationtech.proj4j.CRSFactory;
import org.locationtech.proj4j.CoordinateReferenceSystem;
import org.locationtech.proj4j.ProjCoordinate;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Places instances on points and fills polygons with instances, one instance per {@code scale²/density} square meters.
 * <p>
 * A polygon is filled on a jittered grid: the cells are {@code scale/sqrt(density)} meters wide, each cell holds one
 * instance at a random spot in its middle 80%, so instances keep their distance and the count follows the area. The
 * cell size comes from the local meters per unit of the source CRS (degrees, Web Mercator and projected CRSs alike).
 * The grid is anchored at the CRS origin and the spot of a cell only depends on the cell, so neighbouring polygons
 * with the same density do not double instances along a shared edge, and the same input always gives the same
 * instances, whatever the thread count. A point is inside by the even-odd rule against the edges crossing its grid
 * row, which covers holes and never loops on an invalid ring.
 * <p>
 * Large polygons are cut into row bands that are filled in parallel; the instances reach the consumer in input order.
 */
@Slf4j
public class InstanceFill implements AutoCloseable {
    private static final int BAND_CELLS = 32768;
    private static final double JITTER_MARGIN = 0.1;
    private static final double JITTER_RANGE = 0.8;
    private static final double WGS84_A = 6378137.0;
    private static final double WGS84_E2 = 0.00669437999014;
    private static final CoordinateReferenceSystem WGS84 = new CRSFactory().createFromName("EPSG:4326");

    private final CoordinateReferenceSystem sourceCrs;
    private final Consumer<TileTransformInfo> consumer;
    private final ExecutorService executor;
    private final int window;
    private final Deque<Future<List<TileTransformInfo>>> pending = new ArrayDeque<>();
    private final BasicCoordinateTransform callerTransform;
    private long count = 0;

    /**
     * @param sourceCrs the CRS of the geometries, {@code null} for longitude/latitude degrees
     * @param threadCount the threads that fill polygons, 1 to fill on the calling thread
     * @param consumer receives the instances in input order, on the calling thread
     */
    public InstanceFill(CoordinateReferenceSystem sourceCrs, int threadCount, Consumer<TileTransformInfo> consumer) {
        this.sourceCrs = sourceCrs;
        this.consumer = consumer;
        this.callerTransform = newTransform();
        if (threadCount > 1) {
            this.executor = Executors.newFixedThreadPool(threadCount, runnable -> {
                Thread thread = new Thread(runnable, "instance-fill");
                thread.setDaemon(true);
                return thread;
            });
            this.window = threadCount * 2;
        } else {
            this.executor = null;
            this.window = 0;
        }
    }

    /**
     * Adds the instances of one feature: one per point, or a filled polygon.
     *
     * @param heading degrees, used unless {@code randomHeading}
     * @param randomHeading a random heading per instance, the same on every run
     */
    public void add(String name, Geometry geometry, double density, double scale, double altitude, double heading, boolean randomHeading, Map<String, String> attributes) {
        Instance instance = new Instance(name, density, scale, altitude, heading, randomHeading, attributes);
        if (geometry instanceof Polygon polygon) {
            addPolygon(instance, polygon);
        } else if (geometry instanceof MultiPolygon multiPolygon) {
            for (int i = 0; i < multiPolygon.getNumGeometries(); i++) {
                addPolygon(instance, (Polygon) multiPolygon.getGeometryN(i));
            }
        } else if (geometry instanceof Point || geometry instanceof MultiPoint) {
            Coordinate[] coordinates = geometry.getCoordinates();
            submit(() -> {
                BasicCoordinateTransform transform = executor == null ? callerTransform : newTransform();
                List<TileTransformInfo> result = new ArrayList<>(coordinates.length);
                for (Coordinate coordinate : coordinates) {
                    long hash = mix(Double.doubleToLongBits(coordinate.x) * 31 + Double.doubleToLongBits(coordinate.y));
                    result.add(instance.at(transform, coordinate.x, coordinate.y, hash));
                }
                return result;
            });
        } else if (geometry != null && !geometry.isEmpty()) {
            log.warn("[WARN] {} geometry is not placed as instances, only points and polygons are.", geometry.getGeometryType());
        }
    }

    /**
     * The instances handed to the consumer so far.
     */
    public long getCount() {
        return count;
    }

    private void addPolygon(Instance instance, Polygon polygon) {
        if (!(instance.density > 0.0) || polygon.isEmpty()) {
            return;
        }
        Envelope envelope = polygon.getEnvelopeInternal();
        double extent = Math.max(envelope.getWidth(), envelope.getHeight());
        if (!(extent > 0.0)) {
            return;
        }

        // meters per source unit along x, and square meters per square unit, around the polygon (WGS84 ellipsoid)
        double centerX = envelope.centre().x;
        double centerY = envelope.centre().y;
        double step = extent * 1.0e-3;
        ProjCoordinate origin = toLonLat(callerTransform, centerX, centerY);
        ProjCoordinate alongX = toLonLat(callerTransform, centerX + step, centerY);
        ProjCoordinate alongY = toLonLat(callerTransform, centerX, centerY + step);
        double latitude = Math.toRadians(origin.y);
        double sin = Math.sin(latitude);
        double w = Math.sqrt(1.0 - WGS84_E2 * sin * sin);
        double metersPerLongitude = Math.toRadians(WGS84_A / w * Math.cos(latitude));
        double metersPerLatitude = Math.toRadians(WGS84_A * (1.0 - WGS84_E2) / (w * w * w));
        double xEast = (alongX.x - origin.x) * metersPerLongitude / step;
        double xNorth = (alongX.y - origin.y) * metersPerLatitude / step;
        double yEast = (alongY.x - origin.x) * metersPerLongitude / step;
        double yNorth = (alongY.y - origin.y) * metersPerLatitude / step;
        double metersPerX = Math.hypot(xEast, xNorth);
        double squareMetersPerUnit = Math.abs(xEast * yNorth - xNorth * yEast);
        if (!(metersPerX > 0.0) || !(squareMetersPerUnit > 0.0)) {
            return;
        }
        double cellMeters = instance.scale / Math.sqrt(instance.density);
        double cellX = cellMeters / metersPerX;
        double cellY = cellMeters * cellMeters / (squareMetersPerUnit * cellX);

        Rings rings = new Rings(polygon);
        long rowFirst = (long) Math.floor(envelope.getMinY() / cellY);
        long rowLast = (long) Math.floor(envelope.getMaxY() / cellY);
        long columns = (long) Math.floor(envelope.getMaxX() / cellX) - (long) Math.floor(envelope.getMinX() / cellX) + 1;
        long rowsPerBand = Math.max(1, BAND_CELLS / columns);
        for (long bandFirst = rowFirst; bandFirst <= rowLast; bandFirst += rowsPerBand) {
            long first = bandFirst;
            long last = Math.min(rowLast, bandFirst + rowsPerBand - 1);
            submit(() -> fillRows(instance, rings, envelope, cellX, cellY, first, last));
        }
    }

    private List<TileTransformInfo> fillRows(Instance instance, Rings rings, Envelope envelope, double cellX, double cellY, long rowFirst, long rowLast) {
        BasicCoordinateTransform transform = executor == null ? callerTransform : newTransform();
        List<TileTransformInfo> result = new ArrayList<>();
        int[] active = new int[rings.size];
        int next = 0;
        int activeCount = 0;
        for (long row = rowFirst; row <= rowLast; row++) {
            double rowBottom = row * cellY;
            double rowTop = rowBottom + cellY;
            while (next < rings.size && rings.minY[rings.order[next]] <= rowTop) {
                active[activeCount++] = rings.order[next++];
            }
            // keep the edges that reach into this row, and the x span they cover
            int kept = 0;
            double spanMin = Double.POSITIVE_INFINITY;
            double spanMax = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < activeCount; i++) {
                int edge = active[i];
                if (rings.maxY[edge] >= rowBottom) {
                    active[kept++] = edge;
                    spanMin = Math.min(spanMin, Math.min(rings.x0[edge], rings.x1[edge]));
                    spanMax = Math.max(spanMax, Math.max(rings.x0[edge], rings.x1[edge]));
                }
            }
            activeCount = kept;
            if (activeCount < 2) {
                continue;
            }

            // an inside point has crossing edges on both sides, so only the columns between the edges can hold one
            long columnFirst = (long) Math.floor(Math.max(spanMin, envelope.getMinX()) / cellX);
            long columnLast = (long) Math.floor(Math.min(spanMax, envelope.getMaxX()) / cellX);
            for (long column = columnFirst; column <= columnLast; column++) {
                long hash = mix(column * 0x9E3779B97F4A7C15L + row * 0xC2B2AE3D27D4EB4FL);
                double x = (column + JITTER_MARGIN + JITTER_RANGE * unit(hash)) * cellX;
                double y = (row + JITTER_MARGIN + JITTER_RANGE * unit(mix(hash))) * cellY;
                if (rings.contains(active, activeCount, x, y)) {
                    result.add(instance.at(transform, x, y, mix(mix(hash))));
                }
            }
        }
        return result;
    }

    private void submit(Callable<List<TileTransformInfo>> task) {
        if (executor == null) {
            try {
                emit(task.call());
            } catch (Exception e) {
                throw new RuntimeException("Failed to place instances.", e);
            }
            return;
        }
        pending.add(executor.submit(task));
        while (pending.size() > window) {
            emitFirst();
        }
    }

    private void emitFirst() {
        try {
            emit(pending.poll().get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while placing instances.", e);
        } catch (ExecutionException e) {
            throw new RuntimeException("Failed to place instances.", e.getCause());
        }
    }

    private void emit(List<TileTransformInfo> instances) {
        instances.forEach(consumer);
        count += instances.size();
    }

    /**
     * Hands the remaining instances to the consumer and stops the threads.
     */
    @Override
    public void close() {
        try {
            while (!pending.isEmpty()) {
                emitFirst();
            }
        } finally {
            if (executor != null) {
                pending.forEach(future -> future.cancel(true));
                executor.shutdownNow();
            }
        }
    }

    private BasicCoordinateTransform newTransform() {
        return sourceCrs == null ? null : new BasicCoordinateTransform(sourceCrs, WGS84);
    }

    private static ProjCoordinate toLonLat(BasicCoordinateTransform transform, double x, double y) {
        if (transform == null) {
            return new ProjCoordinate(x, y);
        }
        return transform.transform(new ProjCoordinate(x, y, 0.0d), new ProjCoordinate());
    }

    private static long mix(long value) {
        long z = value + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    private static double unit(long hash) {
        return (hash >>> 11) * 0x1.0p-53;
    }

    private record Instance(String name, double density, double scale, double altitude, double heading, boolean randomHeading, Map<String, String> attributes) {
        TileTransformInfo at(BasicCoordinateTransform transform, double x, double y, long hash) {
            ProjCoordinate lonLat = toLonLat(transform, x, y);
            return TileTransformInfo.builder()
                    .name(name)
                    .position(new Vector3d(lonLat.x, lonLat.y, altitude))
                    .heading(randomHeading ? unit(hash) * 360.0 : heading)
                    .tilt(0.0d)
                    .roll(0.0d)
                    .scaleX(scale)
                    .scaleY(scale)
                    .scaleZ(scale)
                    .properties(attributes)
                    .build();
        }
    }

    /**
     * The edges of all rings of a polygon, ordered by their lowest y.
     */
    private static final class Rings {
        final int size;
        final double[] x0, y0, x1, y1, minY, maxY;
        final int[] order;

        Rings(Polygon polygon) {
            int total = 0;
            for (int ring = 0; ring <= polygon.getNumInteriorRing(); ring++) {
                total += Math.max(0, ringOf(polygon, ring).getNumPoints() - 1);
            }
            x0 = new double[total];
            y0 = new double[total];
            x1 = new double[total];
            y1 = new double[total];
            minY = new double[total];
            maxY = new double[total];
            int edge = 0;
            for (int ring = 0; ring <= polygon.getNumInteriorRing(); ring++) {
                CoordinateSequence sequence = ringOf(polygon, ring).getCoordinateSequence();
                for (int i = 0; i + 1 < sequence.size(); i++) {
                    double ay = sequence.getY(i);
                    double by = sequence.getY(i + 1);
                    if (ay == by) {
                        continue; // a horizontal edge never crosses a row line
                    }
                    x0[edge] = sequence.getX(i);
                    y0[edge] = ay;
                    x1[edge] = sequence.getX(i + 1);
                    y1[edge] = by;
                    minY[edge] = Math.min(ay, by);
                    maxY[edge] = Math.max(ay, by);
                    edge++;
                }
            }
            size = edge;
            order = new int[size];
            Integer[] boxed = new Integer[size];
            for (int i = 0; i < size; i++) {
                boxed[i] = i;
            }
            Arrays.sort(boxed, Comparator.comparingDouble(i -> minY[i]));
            for (int i = 0; i < size; i++) {
                order[i] = boxed[i];
            }
        }

        private static LinearRing ringOf(Polygon polygon, int ring) {
            return ring == 0 ? polygon.getExteriorRing() : polygon.getInteriorRingN(ring - 1);
        }

        boolean contains(int[] edges, int edgeCount, double x, double y) {
            boolean inside = false;
            for (int i = 0; i < edgeCount; i++) {
                int edge = edges[i];
                double ay = y0[edge];
                double by = y1[edge];
                if ((ay > y) != (by > y)) {
                    double crossX = x0[edge] + (y - ay) * (x1[edge] - x0[edge]) / (by - ay);
                    if (x < crossX) {
                        inside = !inside;
                    }
                }
            }
            return inside;
        }
    }
}
