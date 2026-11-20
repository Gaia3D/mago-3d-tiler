package com.gaia3d.converter.assimp;

import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class FbxAxisConversionTest {
    private static void assertMaps(Matrix4d rotation, Vector3d from, Vector3d to) {
        Vector3d mapped = rotation.transformDirection(new Vector3d(from));
        assertTrue(mapped.equals(to, 1e-9), from + " -> " + mapped + ", expected " + to);
    }

    @Test
    void yUpBecomesZUp() {
        // FBX default (Maya, Blender): Y up, X right
        Matrix4d rotation = AssimpConverter.axisConversion(1, 1, 0, 1);
        assertNotNull(rotation);
        assertMaps(rotation, new Vector3d(0, 1, 0), new Vector3d(0, 0, 1));
        assertMaps(rotation, new Vector3d(1, 0, 0), new Vector3d(1, 0, 0));
        // same as --rotateXAxis 90
        assertTrue(rotation.equals(new Matrix4d().rotateX(Math.PI / 2), 1e-9));
    }

    @Test
    void zUpIsUnchanged() {
        assertNull(AssimpConverter.axisConversion(2, 1, 0, 1));
    }

    @Test
    void negativeAndOtherAxes() {
        Matrix4d rotation = AssimpConverter.axisConversion(0, -1, 1, 1);
        assertMaps(rotation, new Vector3d(-1, 0, 0), new Vector3d(0, 0, 1));
        assertMaps(rotation, new Vector3d(0, 1, 0), new Vector3d(1, 0, 0));
        assertEquals(1.0, rotation.determinant(), 1e-9, "must not mirror");
        assertNull(AssimpConverter.axisConversion(1, 1, 1, 1));
    }
}
