package com.gaia3d.converter.gltf;

import de.javagl.jgltf.impl.v2.Node;
import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class GltfWriterQuantizationTest {
    private static final float[] POSITIONS = {0, 0, 0, 4, 0, 0, 0, 2, 1};

    private static void assertPlacedLike(Matrix4d expected, Node node, short[] quantized) {
        assertNull(node.getTranslation());
        assertNull(node.getRotation());
        assertNull(node.getScale());
        Matrix4d matrix = new Matrix4d().set(node.getMatrix());
        for (int i = 0; i < POSITIONS.length / 3; i++) {
            Vector3d q = new Vector3d(quantized[i * 4] & 0xFFFF, quantized[i * 4 + 1] & 0xFFFF, quantized[i * 4 + 2] & 0xFFFF).div(65535);
            Vector3d actual = matrix.transformPosition(q);
            Vector3d wanted = expected.transformPosition(new Vector3d(POSITIONS[i * 3], POSITIONS[i * 3 + 1], POSITIONS[i * 3 + 2]));
            assertTrue(actual.equals(wanted, 1e-3), actual + ", expected " + wanted);
        }
    }

    @Test
    void keepsTheRotationOfANodeWithoutTranslation() {
        Node node = new Node();
        Quaterniond rotation = new Quaterniond().rotateZ(Math.PI / 2);
        node.setRotation(new float[]{(float) rotation.x, (float) rotation.y, (float) rotation.z, (float) rotation.w});
        short[] quantized = new GltfWriter().quantizePositions(node, POSITIONS);
        assertPlacedLike(new Matrix4d().rotate(rotation), node, quantized);
    }

    @Test
    void keepsTheTranslationRotationAndScale() {
        Node node = new Node();
        Quaterniond rotation = new Quaterniond().rotateX(Math.PI / 2);
        node.setTranslation(new float[]{10, -5, 0.25f});
        node.setRotation(new float[]{(float) rotation.x, (float) rotation.y, (float) rotation.z, (float) rotation.w});
        node.setScale(new float[]{2, 2, 2});
        short[] quantized = new GltfWriter().quantizePositions(node, POSITIONS);
        assertPlacedLike(new Matrix4d().translate(10, -5, 0.25).rotate(rotation).scale(2), node, quantized);
    }

    @Test
    void keepsAnExistingMatrix() {
        Node node = new Node();
        Matrix4d placement = new Matrix4d().translate(1, 2, 3).rotateY(0.3);
        node.setMatrix(placement.get(new float[16]));
        short[] quantized = new GltfWriter().quantizePositions(node, POSITIONS);
        assertPlacedLike(placement, node, quantized);
    }
}
