package com.gaia3d.basic.halfedge;

import com.gaia3d.basic.geometry.GaiaRectangle;
import com.gaia3d.basic.model.GaiaTextureScissorData;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** Thousands of small islands (a texture with a cell per face) pack into a compact atlas. */
@Tag("default")
class GuillotinePackerManySmallTest {
    @Test
    void manySmallIslandsStayCompact() {
        List<GaiaTextureScissorData> rects = new ArrayList<>();
        java.util.Random random = new java.util.Random(1);
        for (int i = 0; i < 3; i++) {rects.add(rect(900 + random.nextInt(300), 900 + random.nextInt(300)));}
        for (int i = 0; i < 6000; i++) {rects.add(rect(17 + random.nextInt(3), 17 + random.nextInt(3)));}
        GuillotinePacker packer = new GuillotinePacker();
        double area = 0;
        long started = System.nanoTime();
        for (GaiaTextureScissorData r : rects) {packer.insert(r); area += r.getOriginBoundary().getArea();}
        double maxX = 0, maxY = 0;
        for (GaiaTextureScissorData r : rects) {maxX = Math.max(maxX, r.getBatchedBoundary().getMaxX()); maxY = Math.max(maxY, r.getBatchedBoundary().getMaxY());}
        System.out.printf("packed %d rects: %.0f x %.0f (fill %.2f) in %d ms%n", rects.size(), maxX, maxY, area / (maxX * maxY), (System.nanoTime() - started) / 1_000_000);
        assertTrue(maxX * maxY < 4 * area, "atlas " + maxX + " x " + maxY + " for " + area + " px of islands");
    }

    private static GaiaTextureScissorData rect(int w, int h) {
        GaiaTextureScissorData data = new GaiaTextureScissorData();
        data.setCurrentBoundary(new GaiaRectangle(0, 0, w, h));
        return data;
    }
}
