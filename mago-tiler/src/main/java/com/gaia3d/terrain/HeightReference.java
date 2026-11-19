package com.gaia3d.terrain;

import org.geotools.coverage.grid.GridCoverage2D;

import java.util.List;
import java.util.OptionalDouble;

/**
 * Terrain height plus geoid undulation at a WGS84 position, shared by every placement step
 * so batched, instanced and photogrammetry output use the same vertical reference.
 * <p>
 * The geoid (from {@code --geoid}) turns orthometric heights into ellipsoidal heights. It is added to the
 * terrain height when a terrain is set, and on its own when there is none.
 */
public class HeightReference {
    private final TerrainHeightProvider terrain;
    private final TerrainHeightProvider geoid;

    public HeightReference(TerrainHeightProvider terrain, List<GridCoverage2D> geoids) {
        this.terrain = terrain == null ? TerrainHeightProvider.empty() : terrain;
        this.geoid = geoids == null || geoids.isEmpty() ? TerrainHeightProvider.empty() : new GeoTiffTerrainHeightProvider(geoids);
    }

    public static HeightReference none() {
        return new HeightReference(TerrainHeightProvider.empty(), null);
    }

    public OptionalDouble terrainHeight(double longitude, double latitude) {
        return terrain.sample(longitude, latitude);
    }

    public double geoidHeight(double longitude, double latitude) {
        return geoid.sample(longitude, latitude).orElse(0.0d);
    }

    /**
     * Ellipsoidal height of the ground: terrain (0 when not set or out of range) plus geoid.
     */
    public double groundHeight(double longitude, double latitude) {
        return terrainHeight(longitude, latitude).orElse(0.0d) + geoidHeight(longitude, latitude);
    }
}
