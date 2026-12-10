package com.gaia3d.terrain;

import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.converter.loader.FileLoader;
import org.geotools.coverage.grid.GridCoverage2D;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;

/**
 * Terrain height plus geoid undulation at a WGS84 position, shared by every placement step
 * so batched, instanced, photogrammetry and point cloud output use the same vertical reference.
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

    /**
     * The terrain ({@code --terrain}: a GeoTIFF file or folder, or a quantized-mesh layer.json) and geoid
     * ({@code --geoid}) of the options.
     */
    public static HeightReference load(GlobalOptions globalOptions, FileLoader fileLoader) throws IOException {
        TerrainHeightProvider terrain = TerrainHeightProvider.empty();
        if (globalOptions.getTerrainPath() != null) {
            File terrainPath = new File(globalOptions.getTerrainPath());
            if (terrainPath.isFile() && terrainPath.getName().equalsIgnoreCase("layer.json")) {
                terrain = new QuantizedMeshTerrainHeightProvider(terrainPath.toPath());
            } else {
                terrain = new GeoTiffTerrainHeightProvider(fileLoader.loadGridCoverages(terrainPath, new ArrayList<>()));
            }
        }
        List<GridCoverage2D> geoids = new ArrayList<>();
        if (globalOptions.getGeoidPath() != null) {
            geoids = fileLoader.loadGridCoverages(new File(globalOptions.getGeoidPath()), geoids);
        }
        return new HeightReference(terrain, geoids);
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

    /**
     * Ellipsoidal height of a KML placement: the reference of its altitude mode plus its altitude.
     * <ul>
     *     <li>{@code absolute}: the altitude is above sea level (the geoid)</li>
     *     <li>{@code relativeToGround}, {@code relativeToSeaFloor} or none: the altitude is above the ground</li>
     *     <li>{@code clampToGround} (the KML default), {@code clampToSeaFloor}: on the ground, the altitude is ignored</li>
     * </ul>
     * The sea floor modes use the ground, as there is no sea floor model.
     */
    public double placementHeight(String altitudeMode, double longitude, double latitude, double altitude) {
        if ("absolute".equals(altitudeMode)) {
            return geoidHeight(longitude, latitude) + altitude;
        }
        double ground = groundHeight(longitude, latitude);
        if ("clampToGround".equals(altitudeMode) || "clampToSeaFloor".equals(altitudeMode)) {
            return ground;
        }
        return ground + altitude;
    }
}
