package com.gaia3d.process.tileprocess.tile.tileset.implicit;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Metadata of implicit tiles, written to the subtrees: the bounding region of a tile ({@code TILE_BOUNDING_REGION})
 * where its content reaches beyond the region that the subdivision gives it, and its geometric error
 * ({@code TILE_GEOMETRIC_ERROR}) where the error does not halve from level to level.
 */
public final class ImplicitTileMetadata {
    public static final String SCHEMA_ID = "mago_implicit";
    public static final String CLASS_NAME = "tile";
    public static final String BOUNDING_REGION = "boundingRegion";
    public static final String GEOMETRIC_ERROR = "geometricError";

    private ImplicitTileMetadata() {
    }

    /**
     * The tileset schema of the tile class with the properties the subtrees write (a declared property must be in
     * every property table).
     */
    public static Map<String, Object> schema(boolean withBoundingRegion, boolean withGeometricError) {
        Map<String, Object> boundingRegion = new LinkedHashMap<>();
        boundingRegion.put("type", "SCALAR");
        boundingRegion.put("componentType", "FLOAT64");
        boundingRegion.put("array", true);
        boundingRegion.put("count", 6);
        boundingRegion.put("semantic", "TILE_BOUNDING_REGION");

        Map<String, Object> geometricError = new LinkedHashMap<>();
        geometricError.put("type", "SCALAR");
        geometricError.put("componentType", "FLOAT64");
        geometricError.put("semantic", "TILE_GEOMETRIC_ERROR");

        Map<String, Object> properties = new LinkedHashMap<>();
        if (withBoundingRegion) {
            properties.put(BOUNDING_REGION, boundingRegion);
        }
        if (withGeometricError) {
            properties.put(GEOMETRIC_ERROR, geometricError);
        }

        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("id", SCHEMA_ID);
        schema.put("classes", Map.of(CLASS_NAME, Map.of("properties", properties)));
        return schema;
    }
}
