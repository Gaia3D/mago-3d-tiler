package com.gaia3d.process.postprocess.batch;

import com.gaia3d.basic.exchangable.GaiaBuffer;
import com.gaia3d.basic.exchangable.GaiaBufferDataSet;
import com.gaia3d.basic.types.AttributeType;
import org.joml.Vector3d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class GaiaBufferSimplifierTest {

    private interface Height {
        double at(double x, double y);
    }

    /**
     * A size x size grid of quads over [0, 10] meters with shared vertices and planar texture coordinates.
     */
    private static GaiaBufferDataSet grid(int size, Height height) {
        int n = size + 1;
        float[] positions = new float[n * n * 3];
        float[] normals = new float[n * n * 3];
        float[] texcoords = new float[n * n * 2];
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) {
                int v = j * n + i;
                double x = 10.0 * i / size, y = 10.0 * j / size;
                positions[v * 3] = (float) x;
                positions[v * 3 + 1] = (float) y;
                positions[v * 3 + 2] = (float) height.at(x, y);
                normals[v * 3 + 2] = 1;
                texcoords[v * 2] = (float) i / size;
                texcoords[v * 2 + 1] = (float) j / size;
            }
        }
        List<Integer> indices = new ArrayList<>();
        for (int j = 0; j < size; j++) {
            for (int i = 0; i < size; i++) {
                int a = j * n + i, b = a + 1, c = a + n, d = c + 1;
                indices.addAll(List.of(a, b, d, a, d, c));
            }
        }
        return dataSet(positions, normals, texcoords, indices.stream().mapToInt(Integer::intValue).toArray());
    }

    private static GaiaBufferDataSet dataSet(float[] positions, float[] normals, float[] texcoords, int[] indices) {
        GaiaBufferDataSet dataSet = new GaiaBufferDataSet();
        dataSet.getBuffers().put(AttributeType.POSITION, buffer(positions, 3));
        dataSet.getBuffers().put(AttributeType.NORMAL, buffer(normals, 3));
        dataSet.getBuffers().put(AttributeType.TEXCOORD, buffer(texcoords, 2));
        GaiaBuffer indexBuffer = new GaiaBuffer();
        indexBuffer.setInts(indices);
        indexBuffer.setGlDimension((byte) 1);
        indexBuffer.setElementsCount(indices.length);
        dataSet.getBuffers().put(AttributeType.INDICE, indexBuffer);
        return dataSet;
    }

    private static GaiaBuffer buffer(float[] values, int dimension) {
        GaiaBuffer buffer = new GaiaBuffer();
        buffer.setFloats(values);
        buffer.setGlDimension((byte) dimension);
        buffer.setElementsCount(values.length / dimension);
        return buffer;
    }

    private static int triangles(GaiaBufferDataSet dataSet) {
        return dataSet.getBuffers().get(AttributeType.INDICE).getInts().length / 3;
    }

    private static List<Vector3d> vertices(GaiaBufferDataSet dataSet) {
        float[] positions = dataSet.getBuffers().get(AttributeType.POSITION).getFloats();
        List<Vector3d> result = new ArrayList<>();
        for (int i = 0; i < positions.length; i += 3) {
            result.add(new Vector3d(positions[i], positions[i + 1], positions[i + 2]));
        }
        return result;
    }

    /**
     * Largest distance from a vertex of the original to the simplified surface (one-sided Hausdorff on vertices).
     */
    private static double maxDistance(List<Vector3d> original, GaiaBufferDataSet simplified) {
        List<Vector3d> vertices = vertices(simplified);
        int[] indices = simplified.getBuffers().get(AttributeType.INDICE).getInts();
        double max = 0;
        for (Vector3d point : original) {
            double nearest = Double.MAX_VALUE;
            for (int t = 0; t < indices.length; t += 3) {
                nearest = Math.min(nearest, distanceToTriangle(point, vertices.get(indices[t]), vertices.get(indices[t + 1]), vertices.get(indices[t + 2])));
            }
            max = Math.max(max, nearest);
        }
        return max;
    }

    private static double distanceToTriangle(Vector3d p, Vector3d a, Vector3d b, Vector3d c) {
        // closest point on triangle (Ericson, Real-Time Collision Detection 5.1.5)
        Vector3d ab = new Vector3d(b).sub(a), ac = new Vector3d(c).sub(a), ap = new Vector3d(p).sub(a);
        double d1 = ab.dot(ap), d2 = ac.dot(ap);
        if (d1 <= 0 && d2 <= 0) return p.distance(a);
        Vector3d bp = new Vector3d(p).sub(b);
        double d3 = ab.dot(bp), d4 = ac.dot(bp);
        if (d3 >= 0 && d4 <= d3) return p.distance(b);
        double vc = d1 * d4 - d3 * d2;
        if (vc <= 0 && d1 >= 0 && d3 <= 0) return p.distance(new Vector3d(ab).mul(d1 / (d1 - d3)).add(a));
        Vector3d cp = new Vector3d(p).sub(c);
        double d5 = ab.dot(cp), d6 = ac.dot(cp);
        if (d6 >= 0 && d5 <= d6) return p.distance(c);
        double vb = d5 * d2 - d1 * d6;
        if (vb <= 0 && d2 >= 0 && d6 <= 0) return p.distance(new Vector3d(ac).mul(d2 / (d2 - d6)).add(a));
        double va = d3 * d6 - d5 * d4;
        if (va <= 0 && (d4 - d3) >= 0 && (d5 - d6) >= 0) {
            return p.distance(new Vector3d(c).sub(b).mul((d4 - d3) / ((d4 - d3) + (d5 - d6))).add(b));
        }
        double denominator = 1.0 / (va + vb + vc);
        return p.distance(new Vector3d(a).add(new Vector3d(ab).mul(vb * denominator)).add(new Vector3d(ac).mul(vc * denominator)));
    }

    @Test
    void flatGridCollapsesAndKeepsItsBorder() {
        GaiaBufferDataSet dataSet = grid(20, (x, y) -> 0);
        Set<Vector3d> border = new HashSet<>();
        for (Vector3d vertex : vertices(dataSet)) {
            if (vertex.x == 0 || vertex.y == 0 || vertex.x == 10 || vertex.y == 10) {
                border.add(vertex);
            }
        }
        assertTrue(new GaiaBufferSimplifier(0.01, 0.1).simplify(dataSet));
        assertTrue(triangles(dataSet) < 800 / 4, "triangles " + triangles(dataSet));
        assertTrue(new HashSet<>(vertices(dataSet)).containsAll(border), "border vertices moved");
        assertEquals(vertices(dataSet).size(), dataSet.getBuffers().get(AttributeType.TEXCOORD).getFloats().length / 2);
    }

    @Test
    void curvedSurfaceStaysWithinTheTolerance() {
        Height wave = (x, y) -> 0.5 * Math.sin(x * 0.6) * Math.cos(y * 0.6);
        for (double tolerance : new double[]{0.02, 0.1}) {
            GaiaBufferDataSet dataSet = grid(40, wave);
            List<Vector3d> original = vertices(dataSet);
            new GaiaBufferSimplifier(tolerance, 0.0).simplify(dataSet);
            double distance = maxDistance(original, dataSet);
            System.out.printf("[Simplify] tolerance %.2f: %d -> %d triangles, max distance %.4f%n", tolerance, 3200, triangles(dataSet), distance);
            assertTrue(triangles(dataSet) < 3200, "nothing removed");
            assertTrue(distance <= tolerance * 1.5, "distance " + distance + " over tolerance " + tolerance);
        }
    }

    @Test
    void flatShadedBoxKeepsItsCorners() {
        // a 1 m box with separate vertices per face (hard edges), as exported by most modelling tools; any collapse
        // would move a corner by 1 m
        List<Float> positions = new ArrayList<>();
        List<Float> normals = new ArrayList<>();
        List<Integer> indices = new ArrayList<>();
        int[][] axes = {{0, 1, 2}, {1, 2, 0}, {2, 0, 1}};
        for (int[] axis : axes) {
            for (int side = 0; side < 2; side++) {
                int base = positions.size() / 3;
                for (int corner = 0; corner < 4; corner++) {
                    float[] p = new float[3];
                    p[axis[0]] = side;
                    p[axis[1]] = corner & 1;
                    p[axis[2]] = corner >> 1;
                    for (float value : p) {
                        positions.add(value);
                    }
                    float[] normal = new float[3];
                    normal[axis[0]] = side == 0 ? -1 : 1;
                    for (float value : normal) {
                        normals.add(value);
                    }
                }
                indices.addAll(List.of(base, base + 1, base + 3, base, base + 3, base + 2));
            }
        }
        float[] positionArray = new float[positions.size()];
        float[] normalArray = new float[normals.size()];
        for (int i = 0; i < positionArray.length; i++) {
            positionArray[i] = positions.get(i);
            normalArray[i] = normals.get(i);
        }
        GaiaBufferDataSet dataSet = dataSet(positionArray, normalArray, new float[positionArray.length / 3 * 2], indices.stream().mapToInt(Integer::intValue).toArray());
        assertFalse(new GaiaBufferSimplifier(0.5, 0.0).simplify(dataSet));
        assertEquals(12, triangles(dataSet));
    }
}
