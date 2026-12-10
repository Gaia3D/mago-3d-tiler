package com.gaia3d.terrain;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.OptionalDouble;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tag("default")
class HeightReferencePlacementTest {
    // terrain 100 m, no geoid
    private final HeightReference reference = new HeightReference((longitude, latitude) -> OptionalDouble.of(100.0), List.of());

    @Test
    void absoluteIsAboveSeaLevelWithoutTheTerrain() {
        assertEquals(30.0, reference.placementHeight("absolute", 127, 37, 30.0));
    }

    @Test
    void relativeIsAboveTheGround() {
        assertEquals(130.0, reference.placementHeight("relativeToGround", 127, 37, 30.0));
        assertEquals(130.0, reference.placementHeight("relativeToSeaFloor", 127, 37, 30.0));
        // GIS instances have no altitude mode: their height is above the ground
        assertEquals(130.0, reference.placementHeight(null, 127, 37, 30.0));
    }

    @Test
    void clampIgnoresTheAltitude() {
        assertEquals(100.0, reference.placementHeight("clampToGround", 127, 37, 30.0));
        assertEquals(100.0, reference.placementHeight("clampToSeaFloor", 127, 37, 30.0));
    }
}
