package com.gaia3d.process.postprocess.batch;

import com.gaia3d.basic.exchangable.GaiaBufferDataSet;
import com.gaia3d.basic.exchangable.GaiaBuffer;
import com.gaia3d.basic.exchangable.GaiaSet;
import com.gaia3d.basic.types.AttributeType;
import com.gaia3d.basic.types.GLConstants;
import com.gaia3d.basic.types.LevelOfDetail;
import com.gaia3d.command.mago.GlobalConstants;
import com.gaia3d.command.mago.GlobalOptions;
import lombok.extern.slf4j.Slf4j;

import java.util.*;

/**
 * Error-bounded mesh simplification of a batched buffer (quadric error metric, edge collapse to an endpoint).
 * <p>
 * A vertex only moves onto a neighbor, so texture coordinates, normals and batch ids stay those of real vertices
 * and need no interpolation. Vertices are welded by position, texture coordinate, color and batch id before
 * simplifying, so UV seams, color borders and object borders are mesh borders, and border vertices never move: open borders, seams and (since
 * each buffer holds one material) material borders keep their shape. Hard edges (same position, other normal) are
 * welded so flat shaded models can be simplified; a moved corner takes the vertex of its new position whose normal
 * is closest to the face, so the faces keep their shading, and the quadrics keep the creases within the tolerance. A collapse is taken
 * only while its quadric error, the summed squared distance to the planes of the original faces around both
 * vertices, stays below the squared tolerance, and only if it flips no face.
 */
@Slf4j
public class GaiaBufferSimplifier {
    private static final double MIN_FLIP_DOT = 0.2;

    private final double tolerance;
    private final double minimumReduction;
    private final double minNormalDot;

    /**
     * @param tolerance        maximum distance, in buffer units (meters), between the simplified and the original surface
     * @param minimumReduction keep the buffer unchanged when fewer than this share of triangles would be removed
     */
    public GaiaBufferSimplifier(double tolerance, double minimumReduction) {
        this(tolerance, minimumReduction, MIN_FLIP_DOT);
    }

    /**
     * @param minNormalDot a collapse is refused when it turns a remaining face further than this cosine
     */
    public GaiaBufferSimplifier(double tolerance, double minimumReduction, double minNormalDot) {
        this.tolerance = tolerance;
        this.minimumReduction = minimumReduction;
        this.minNormalDot = Math.max(MIN_FLIP_DOT, minNormalDot);
    }

    /**
     * A REPLACE content of a coarser LOD only merges its flat regions (coplanar faces), so the shape and shading do
     * not change; leaves (LOD0) and ADD contents keep the full geometry. Simplifying within a share of the geometric
     * error flattened pitched roofs and broke the shading of thin models.
     */
    public static void simplifyForLod(GaiaSet batchedSet, LevelOfDetail lod) {
        if (batchedSet == null || lod == null || GlobalOptions.getInstance().isRefineAdd() || lod.getGeometricError() <= 0) {
            return;
        }
        GaiaBufferSimplifier simplifier = new GaiaBufferSimplifier(GlobalConstants.LOD_SIMPLIFY_FLAT_TOLERANCE,
                GlobalConstants.LOD_SIMPLIFY_MIN_REDUCTION, GlobalConstants.LOD_SIMPLIFY_FLAT_MIN_NORMAL_DOT);
        List<GaiaBufferDataSet> dataSets = batchedSet.getBufferDataList();
        List<Plan> plans = new ArrayList<>(dataSets.size());
        int before = 0, after = 0;
        for (GaiaBufferDataSet dataSet : dataSets) {
            Plan plan = simplifier.plan(dataSet);
            plans.add(plan);
            before += triangleCount(dataSet);
            after += plan == null ? triangleCount(dataSet) : plan.triangleCount();
        }
        if (after == 0) {
            // everything is smaller than the tolerance; the tile keeps its geometry rather than going empty
            return;
        }
        for (int i = 0; i < dataSets.size(); i++) {
            if (plans.get(i) != null) {
                writeBack(dataSets.get(i), plans.get(i));
            }
        }
        // objects smaller than the tolerance vanish from this LOD; empty buffers cannot be written
        dataSets.removeIf(dataSet -> triangleCount(dataSet) == 0);
        if (after < before) {
            log.debug("[Simplify][LOD{}] {} -> {} triangles", lod.getLevel(), before, after);
        }
    }

    private static int triangleCount(GaiaBufferDataSet dataSet) {
        GaiaBuffer indexBuffer = dataSet.getBuffers().get(AttributeType.INDICE);
        return indexBuffer == null ? 0 : indexBuffer.getElementsCount() / 3;
    }

    /**
     * @return true when the buffer was simplified; it may be left without triangles when everything in it is
     * smaller than the tolerance
     */
    public boolean simplify(GaiaBufferDataSet dataSet) {
        Plan plan = plan(dataSet);
        if (plan == null) {
            return false;
        }
        writeBack(dataSet, plan);
        return true;
    }

    /**
     * Simplified triangles over the buffer's vertices, not yet written to the buffer.
     */
    private record Plan(int[] triangles, int vertexCount) {
        int triangleCount() {
            return triangles.length / 3;
        }
    }

    /**
     * @return the simplified triangles, or null when the buffer is to stay as it is
     */
    private Plan plan(GaiaBufferDataSet dataSet) {
        Map<AttributeType, GaiaBuffer> buffers = dataSet.getBuffers();
        GaiaBuffer positionBuffer = buffers.get(AttributeType.POSITION);
        GaiaBuffer indexBuffer = buffers.get(AttributeType.INDICE);
        if (positionBuffer == null || positionBuffer.getFloats() == null || indexBuffer == null) {
            return null;
        }
        int[] indices = readIndices(indexBuffer);
        if (indices == null || indices.length < 3 * 8) {
            return null;
        }
        float[] positions = positionBuffer.getFloats();
        int vertexCount = positions.length / 3;

        int[] welded = weld(dataSet, vertexCount);
        Mesh mesh = new Mesh(positions, floats(buffers.get(AttributeType.NORMAL)), welded, indices);
        mesh.minNormalDot = minNormalDot;
        int before = mesh.liveTriangleCount();
        mesh.collapse(tolerance * tolerance);
        int after = mesh.liveTriangleCount();
        if (after == before || (after > 0 && after > before * (1.0 - minimumReduction))) {
            return null;
        }
        return new Plan(mesh.liveIndices(), vertexCount);
    }

    private static int[] readIndices(GaiaBuffer indexBuffer) {
        if (indexBuffer.getInts() != null) {
            return indexBuffer.getInts().clone();
        }
        if (indexBuffer.getShorts() != null) {
            short[] shorts = indexBuffer.getShorts();
            int[] indices = new int[shorts.length];
            for (int i = 0; i < shorts.length; i++) {
                indices[i] = shorts[i] & 0xFFFF;
            }
            return indices;
        }
        return null;
    }

    /**
     * @return for each vertex the first vertex with the same position, texture coordinate, color and batch id
     */
    private static int[] weld(GaiaBufferDataSet dataSet, int vertexCount) {
        Map<AttributeType, GaiaBuffer> buffers = dataSet.getBuffers();
        float[] positions = buffers.get(AttributeType.POSITION).getFloats();
        float[] texcoords = floats(buffers.get(AttributeType.TEXCOORD));
        float[] batchIds = floats(buffers.get(AttributeType.BATCHID));
        GaiaBuffer colorBuffer = buffers.get(AttributeType.COLOR);
        byte[] colors = colorBuffer == null ? null : colorBuffer.getBytes();
        int colorDimension = colorBuffer == null ? 0 : colorBuffer.getGlDimension();
        Map<List<Object>, Integer> first = new HashMap<>();
        int[] welded = new int[vertexCount];
        for (int v = 0; v < vertexCount; v++) {
            List<Object> key = new ArrayList<>(9);
            key.add(positions[v * 3]);
            key.add(positions[v * 3 + 1]);
            key.add(positions[v * 3 + 2]);
            if (texcoords != null) {
                key.add(texcoords[v * 2]);
                key.add(texcoords[v * 2 + 1]);
            }
            if (batchIds != null) {
                key.add(batchIds[v]);
            }
            if (colors != null) {
                for (int c = 0; c < colorDimension; c++) {
                    key.add(colors[v * colorDimension + c]);
                }
            }
            int vertex = v;
            welded[v] = first.computeIfAbsent(key, k -> vertex);
        }
        return welded;
    }

    private static float[] floats(GaiaBuffer buffer) {
        return buffer == null ? null : buffer.getFloats();
    }

    /**
     * Keeps only the vertices still used, in their original order, and rewrites the index buffer.
     */
    private static void writeBack(GaiaBufferDataSet dataSet, Plan plan) {
        int[] triangles = plan.triangles();
        int vertexCount = plan.vertexCount();
        int[] newIndex = new int[vertexCount];
        Arrays.fill(newIndex, -1);
        int used = 0;
        for (int index : triangles) {
            if (newIndex[index] < 0) {
                newIndex[index] = 0;
            }
        }
        for (int v = 0; v < vertexCount; v++) {
            if (newIndex[v] >= 0) {
                newIndex[v] = used++;
            }
        }
        int[] remapped = new int[triangles.length];
        for (int i = 0; i < triangles.length; i++) {
            remapped[i] = newIndex[triangles[i]];
        }
        for (Map.Entry<AttributeType, GaiaBuffer> entry : dataSet.getBuffers().entrySet()) {
            GaiaBuffer buffer = entry.getValue();
            if (entry.getKey() == AttributeType.INDICE) {
                buffer.setInts(remapped);
                buffer.setShorts(null);
                buffer.setBytes(null);
                buffer.setGlType(GLConstants.GL_UNSIGNED_INT);
                buffer.setElementsCount(remapped.length);
                continue;
            }
            int dimension = buffer.getGlDimension();
            if (buffer.getFloats() != null) {
                buffer.setFloats(compact(buffer.getFloats(), dimension, newIndex, used));
            } else if (buffer.getBytes() != null) {
                buffer.setBytes(compact(buffer.getBytes(), dimension, newIndex, used));
            } else if (buffer.getShorts() != null) {
                buffer.setShorts(compact(buffer.getShorts(), dimension, newIndex, used));
            } else if (buffer.getInts() != null) {
                buffer.setInts(compact(buffer.getInts(), dimension, newIndex, used));
            }
            buffer.setElementsCount(used);
        }
    }

    private static float[] compact(float[] values, int dimension, int[] newIndex, int used) {
        float[] result = new float[used * dimension];
        for (int v = 0; v < newIndex.length; v++) {
            if (newIndex[v] >= 0) {
                System.arraycopy(values, v * dimension, result, newIndex[v] * dimension, dimension);
            }
        }
        return result;
    }

    private static byte[] compact(byte[] values, int dimension, int[] newIndex, int used) {
        byte[] result = new byte[used * dimension];
        for (int v = 0; v < newIndex.length; v++) {
            if (newIndex[v] >= 0) {
                System.arraycopy(values, v * dimension, result, newIndex[v] * dimension, dimension);
            }
        }
        return result;
    }

    private static short[] compact(short[] values, int dimension, int[] newIndex, int used) {
        short[] result = new short[used * dimension];
        for (int v = 0; v < newIndex.length; v++) {
            if (newIndex[v] >= 0) {
                System.arraycopy(values, v * dimension, result, newIndex[v] * dimension, dimension);
            }
        }
        return result;
    }

    private static int[] compact(int[] values, int dimension, int[] newIndex, int used) {
        int[] result = new int[used * dimension];
        for (int v = 0; v < newIndex.length; v++) {
            if (newIndex[v] >= 0) {
                System.arraycopy(values, v * dimension, result, newIndex[v] * dimension, dimension);
            }
        }
        return result;
    }

    /**
     * Triangle mesh over welded vertices. Triangles keep the buffer's vertex indices, so after collapsing each
     * corner still points at a vertex of the original buffer.
     */
    private static final class Mesh {
        private double minNormalDot = MIN_FLIP_DOT;
        private final float[] positions;
        private final float[] normals;
        private final int[] welded;
        private final Map<Integer, List<Integer>> members = new HashMap<>();
        private final int[] corners;
        private final boolean[] dead;
        private final double[][] quadrics;
        private final boolean[] locked;
        private final List<Set<Integer>> vertexTriangles;
        private final int[] version;

        Mesh(float[] positions, float[] normals, int[] welded, int[] indices) {
            this.positions = positions;
            this.normals = normals;
            this.welded = welded;
            if (normals != null) {
                for (int v = 0; v < welded.length; v++) {
                    members.computeIfAbsent(welded[v], key -> new ArrayList<>(2)).add(v);
                }
            }
            this.corners = indices;
            int triangleCount = indices.length / 3;
            int vertexCount = positions.length / 3;
            this.dead = new boolean[triangleCount];
            this.quadrics = new double[vertexCount][];
            this.locked = new boolean[vertexCount];
            this.version = new int[vertexCount];
            this.vertexTriangles = new ArrayList<>(vertexCount);
            for (int v = 0; v < vertexCount; v++) {
                vertexTriangles.add(null);
            }
            for (int t = 0; t < triangleCount; t++) {
                int a = node(t, 0), b = node(t, 1), c = node(t, 2);
                if (a == b || b == c || a == c) {
                    dead[t] = true;
                    continue;
                }
                double[] plane = plane(a, b, c);
                for (int k = 0; k < 3; k++) {
                    int n = node(t, k);
                    triangles(n).add(t);
                    if (plane != null) {
                        addQuadric(n, plane);
                    }
                }
            }
            lockBorders();
        }

        private int node(int triangle, int corner) {
            return welded[corners[triangle * 3 + corner]];
        }

        private Set<Integer> triangles(int node) {
            Set<Integer> set = vertexTriangles.get(node);
            if (set == null) {
                set = new HashSet<>(8);
                vertexTriangles.set(node, set);
            }
            return set;
        }

        /**
         * Edges used by one triangle, or by more than two, are borders; their vertices never move.
         */
        private void lockBorders() {
            Map<Long, Integer> edgeUse = new HashMap<>();
            for (int t = 0; t < dead.length; t++) {
                if (dead[t]) {
                    continue;
                }
                for (int k = 0; k < 3; k++) {
                    edgeUse.merge(edgeKey(node(t, k), node(t, (k + 1) % 3)), 1, Integer::sum);
                }
            }
            for (Map.Entry<Long, Integer> entry : edgeUse.entrySet()) {
                if (entry.getValue() != 2) {
                    locked[(int) (entry.getKey() >>> 32)] = true;
                    locked[(int) (entry.getKey() & 0xFFFFFFFFL)] = true;
                }
            }
        }

        private static long edgeKey(int a, int b) {
            int min = Math.min(a, b), max = Math.max(a, b);
            return ((long) min << 32) | (max & 0xFFFFFFFFL);
        }

        private double[] plane(int a, int b, int c) {
            double ax = positions[a * 3], ay = positions[a * 3 + 1], az = positions[a * 3 + 2];
            double ux = positions[b * 3] - ax, uy = positions[b * 3 + 1] - ay, uz = positions[b * 3 + 2] - az;
            double vx = positions[c * 3] - ax, vy = positions[c * 3 + 1] - ay, vz = positions[c * 3 + 2] - az;
            double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (length < 1e-12) {
                return null;
            }
            nx /= length;
            ny /= length;
            nz /= length;
            return new double[]{nx, ny, nz, -(nx * ax + ny * ay + nz * az)};
        }

        private void addQuadric(int node, double[] p) {
            double[] q = quadrics[node];
            if (q == null) {
                q = new double[10];
                quadrics[node] = q;
            }
            q[0] += p[0] * p[0]; q[1] += p[0] * p[1]; q[2] += p[0] * p[2]; q[3] += p[0] * p[3];
            q[4] += p[1] * p[1]; q[5] += p[1] * p[2]; q[6] += p[1] * p[3];
            q[7] += p[2] * p[2]; q[8] += p[2] * p[3];
            q[9] += p[3] * p[3];
        }

        private double error(double[] q1, double[] q2, int target) {
            double x = positions[target * 3], y = positions[target * 3 + 1], z = positions[target * 3 + 2];
            double error = 0;
            for (double[] q : new double[][]{q1, q2}) {
                if (q == null) {
                    continue;
                }
                error += q[0] * x * x + 2 * q[1] * x * y + 2 * q[2] * x * z + 2 * q[3] * x
                        + q[4] * y * y + 2 * q[5] * y * z + 2 * q[6] * y
                        + q[7] * z * z + 2 * q[8] * z + q[9];
            }
            return Math.max(0, error);
        }

        private record Candidate(int from, int to, double error, int fromVersion, int toVersion) {
        }

        void collapse(double maxError) {
            PriorityQueue<Candidate> queue = new PriorityQueue<>(Comparator.comparingDouble(Candidate::error));
            for (int v = 0; v < vertexTriangles.size(); v++) {
                if (vertexTriangles.get(v) != null) {
                    pushCandidates(v, queue, maxError);
                }
            }
            while (!queue.isEmpty()) {
                Candidate candidate = queue.poll();
                if (candidate.fromVersion() != version[candidate.from()] || candidate.toVersion() != version[candidate.to()]) {
                    continue;
                }
                if (!canCollapse(candidate.from(), candidate.to())) {
                    continue;
                }
                apply(candidate.from(), candidate.to());
                pushCandidates(candidate.to(), queue, maxError);
                for (int neighbor : neighbors(candidate.to())) {
                    pushCandidates(neighbor, queue, maxError);
                }
            }
        }

        private Set<Integer> neighbors(int node) {
            Set<Integer> result = new HashSet<>();
            for (int t : triangles(node)) {
                for (int k = 0; k < 3; k++) {
                    int n = node(t, k);
                    if (n != node) {
                        result.add(n);
                    }
                }
            }
            return result;
        }

        /**
         * Queues the best collapse of an unlocked vertex onto one of its neighbors.
         */
        private void pushCandidates(int node, PriorityQueue<Candidate> queue, double maxError) {
            if (locked[node] || vertexTriangles.get(node) == null || vertexTriangles.get(node).isEmpty()) {
                return;
            }
            Candidate best = null;
            for (int neighbor : neighbors(node)) {
                double error = error(quadrics[node], quadrics[neighbor], neighbor);
                if (error <= maxError && (best == null || error < best.error())) {
                    best = new Candidate(node, neighbor, error, version[node], version[neighbor]);
                }
            }
            if (best != null) {
                queue.add(best);
            }
        }

        /**
         * Moving {@code from} onto {@code to} must not turn any remaining face of {@code from} past the normal limit, and the
         * two must not share more neighbors than the two faces of their edge (which would pinch the surface).
         */
        private boolean canCollapse(int from, int to) {
            Set<Integer> shared = new HashSet<>(neighbors(from));
            shared.retainAll(neighbors(to));
            if (shared.size() > 2) {
                return false;
            }
            for (int t : triangles(from)) {
                if (dead[t] || triangles(to).contains(t)) {
                    continue;
                }
                double[] before = normal(t, -1, -1);
                double[] after = normal(t, from, to);
                if (before == null || after == null) {
                    return false;
                }
                if (before[0] * after[0] + before[1] * after[1] + before[2] * after[2] < minNormalDot) {
                    return false;
                }
            }
            return true;
        }

        private double[] normal(int t, int replace, int with) {
            int[] n = new int[3];
            for (int k = 0; k < 3; k++) {
                n[k] = node(t, k) == replace ? with : node(t, k);
            }
            double ux = positions[n[1] * 3] - positions[n[0] * 3], uy = positions[n[1] * 3 + 1] - positions[n[0] * 3 + 1], uz = positions[n[1] * 3 + 2] - positions[n[0] * 3 + 2];
            double vx = positions[n[2] * 3] - positions[n[0] * 3], vy = positions[n[2] * 3 + 1] - positions[n[0] * 3 + 1], vz = positions[n[2] * 3 + 2] - positions[n[0] * 3 + 2];
            double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
            double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
            return length < 1e-12 ? null : new double[]{nx / length, ny / length, nz / length};
        }

        private void apply(int from, int to) {
            for (int t : new ArrayList<>(triangles(from))) {
                if (dead[t]) {
                    continue;
                }
                boolean hasTo = false;
                for (int k = 0; k < 3; k++) {
                    hasTo |= node(t, k) == to;
                }
                if (hasTo) {
                    dead[t] = true;
                    for (int k = 0; k < 3; k++) {
                        triangles(node(t, k)).remove(t);
                    }
                    continue;
                }
                double[] faceNormal = normal(t, from, to);
                for (int k = 0; k < 3; k++) {
                    if (node(t, k) == from) {
                        corners[t * 3 + k] = closestNormalVertex(to, faceNormal);
                    }
                }
                triangles(to).add(t);
            }
            triangles(from).clear();
            double[] qf = quadrics[from];
            if (qf != null) {
                double[] qt = quadrics[to];
                if (qt == null) {
                    quadrics[to] = qf.clone();
                } else {
                    for (int i = 0; i < 10; i++) {
                        qt[i] += qf[i];
                    }
                }
            }
            version[from]++;
            version[to]++;
        }

        /**
         * @return the buffer vertex at the welded vertex whose normal is closest to the face normal
         */
        private int closestNormalVertex(int node, double[] faceNormal) {
            List<Integer> candidates = members.get(node);
            if (candidates == null || faceNormal == null || candidates.size() == 1) {
                return node;
            }
            int best = node;
            double bestDot = -Double.MAX_VALUE;
            for (int v : candidates) {
                double dot = normals[v * 3] * faceNormal[0] + normals[v * 3 + 1] * faceNormal[1] + normals[v * 3 + 2] * faceNormal[2];
                if (dot > bestDot) {
                    bestDot = dot;
                    best = v;
                }
            }
            return best;
        }

        int liveTriangleCount() {
            int count = 0;
            for (boolean d : dead) {
                if (!d) {
                    count++;
                }
            }
            return count;
        }

        int[] liveIndices() {
            int[] result = new int[liveTriangleCount() * 3];
            int i = 0;
            for (int t = 0; t < dead.length; t++) {
                if (!dead[t]) {
                    result[i++] = corners[t * 3];
                    result[i++] = corners[t * 3 + 1];
                    result[i++] = corners[t * 3 + 2];
                }
            }
            return result;
        }
    }
}
