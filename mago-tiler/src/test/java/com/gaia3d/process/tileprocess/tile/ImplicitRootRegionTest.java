package com.gaia3d.process.tileprocess.tile;

import com.gaia3d.basic.geometry.GaiaBoundingBox;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("default")
class ImplicitRootRegionTest {

    private static GaiaBoundingBox square(double minX, double minY, double maxX, double maxY) {
        return AbstractImplicitModelTiler.squareXY(new GaiaBoundingBox(minX, minY, 0.0d, maxX, maxY, 100.0d, true));
    }

    private static void assertRegion(GaiaBoundingBox box, double minX, double minY, double maxX, double maxY) {
        assertEquals(minX, box.getMinX(), 1.0e-9);
        assertEquals(minY, box.getMinY(), 1.0e-9);
        assertEquals(maxX, box.getMaxX(), 1.0e-9);
        assertEquals(maxY, box.getMaxY(), 1.0e-9);
    }

    @Test
    void growsNorthOrEastWhileTheSquareFits() {
        // South Korea: wider than tall, grows north
        assertRegion(square(124.6, 33.1, 131.9, 38.6), 124.6, 33.1, 131.9, 40.4);
        // taller than wide, grows east
        assertRegion(square(10.0, 40.0, 12.0, 46.0), 10.0, 40.0, 16.0, 46.0);
    }

    @Test
    void wholeWorldIsCutToTheLatitudeRange() {
        assertRegion(square(-180.0, -60.0, 180.0, 80.0), -180.0, -90.0, 180.0, 90.0);
    }

    @Test
    void wideExtentShiftsSouthBeforeItIsCut() {
        // 90 degrees wide next to the pole: the square fits after a shift to the south
        assertRegion(square(60.0, 40.0, 150.0, 80.0), 60.0, 0.0, 150.0, 90.0);
        // 155 degrees wide: 155 degrees of latitude fit between the poles after the shift
        GaiaBoundingBox asia = square(25.0, -11.0, 180.0, 82.0);
        assertRegion(asia, 25.0, -65.0, 180.0, 90.0);
        assertTrue(asia.getMinY() >= -90.0 && asia.getMaxY() <= 90.0);
    }

    @Test
    void tallExtentNextToTheAntimeridianShiftsWest() {
        assertRegion(square(170.0, -50.0, 178.0, -30.0), 160.0, -50.0, 180.0, -30.0);
    }

    @Test
    void keepsTheHeightRange() {
        GaiaBoundingBox box = square(124.6, 33.1, 131.9, 38.6);
        assertEquals(0.0d, box.getMinZ());
        assertEquals(100.0d, box.getMaxZ());
    }
}
