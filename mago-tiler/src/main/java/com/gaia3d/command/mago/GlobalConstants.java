package com.gaia3d.command.mago;

import org.locationtech.proj4j.CRSFactory;
import org.locationtech.proj4j.CoordinateReferenceSystem;

/**
 * Global options for Gaia3D Tiler.
 */
public class GlobalConstants {
    public static final String DEFAULT_TILES_VERSION = "1.1";
    public static final TilingMode DEFAULT_TILING_MODE = TilingMode.EXPLICIT;
    public static final int DEFAULT_IMPLICIT_SUBTREE_LEVELS = 4;
    public static final String DEFAULT_INPUT_FORMAT = "kml";
    public static final String DEFAULT_INSTANCE_FILE = "instance.dae";
    public static final String DEFAULT_TEMP_FOLDER = "temp";
    public static final long DEFAULT_RECOMMENDED_MEMORY = 64L * 1024 * 1024 * 1024;

    public static final int DEFAULT_MIN_LOD = 0;
    public static final int DEFAULT_MAX_LOD = 3;
    public static final int DEFAULT_MIN_GEOMETRIC_ERROR = 16;
    public static final int DEFAULT_MAX_GEOMETRIC_ERROR = Integer.MAX_VALUE;
    public static final int DEFAULT_MAX_TRIANGLES = 65536 * 8;
    public static final int DEFAULT_MAX_NODE_DEPTH = 32;
    public static final int DEFAULT_MAX_INSTANCE = 1024 * 64 * 2;
    public static final int DEFAULT_MAX_I3DM_FEATURE_COUNT = 1024;
    public static final int DEFAULT_MIN_I3DM_FEATURE_COUNT = 128;
    // batched REPLACE LODs are simplified within this share of their geometric error, unless it saves less than the minimum
    public static final double LOD_SIMPLIFY_ERROR_RATIO = 0.5;
    public static final double LOD_SIMPLIFY_MIN_REDUCTION = 0.1;
    // batched LODs merge only flat regions: a collapse may move the surface at most this far (meters) and turn no
    // face by more than about one degree, so pitched roofs, creases and shading stay as they are
    public static final double LOD_SIMPLIFY_FLAT_TOLERANCE = 0.01;
    public static final double LOD_SIMPLIFY_FLAT_MIN_NORMAL_DOT = 0.99985;
    public static final int DEFAULT_POINT_PER_TILE = 200000;
    public static final float DEFAULT_POINT_RATIO = 100;
    public static final float POINTSCLOUD_HORIZONTAL_GRID = 500.0f; // in meters
    public static final float POINTSCLOUD_VERTICAL_GRID = 500.0f; // in meters
    public static final String DEFAULT_SOURCE_CRS_CODE = "3857";
    public static final CoordinateReferenceSystem DEFAULT_SOURCE_CRS = new CRSFactory().createFromName("EPSG:" + DEFAULT_SOURCE_CRS_CODE);
    public static final String DEFAULT_HEIGHT_COLUMN = "height";
    public static final String DEFAULT_ALTITUDE_COLUMN = "altitude";
    public static final String DEFAULT_HEADING_COLUMN = "heading";
    public static final String DEFAULT_DIAMETER_COLUMN = "diameter";
    public static final String DEFAULT_SCALE_COLUMN = "scale";
    public static final String DEFAULT_DENSITY_COLUMN = "density";

    public static final double DEFAULT_ABSOLUTE_ALTITUDE = 0.0d;
    public static final double DEFAULT_MINIMUM_HEIGHT = 0.0d;
    public static final double DEFAULT_SKIRT_HEIGHT = 4.0d;
    public static final double DEFAULT_HEIGHT = 0.0d;
    public static final double DEFAULT_SCALE = 1.0d;
    public static final double DEFAULT_DENSITY = 1.0d;
    public static final double DEFAULT_DIAMETER = 1.0d;
    public static final double DEFAULT_HEADING = 0.0d;

    public static final boolean DEFAULT_USE_QUANTIZATION = false;
    public static final int DEFAULT_BATCH_ATLAS_LOD0_MAX_TEXTURE_SIZE = 4096;
    public static final int DEFAULT_BATCH_ATLAS_MAX_TEXTURE_SIZE = 2048; // LOD1 and coarser
    public static final int DEFAULT_BATCH_ATLAS_MAX_COUNT = 4;
    // texels of all atlases of one tile, as the side of a square: 2048 x 2048 x 4 bytes is 16 MB of GPU memory
    public static final int DEFAULT_BATCH_TILE_MAX_TEXTURE_SIZE = 2048; // atlases per tile and sidedness before sources are shrunk to fit
    // texel density budget of batched atlases in texels per square meter of surface. LOD0 matches the VWorld leaf tiles;
    // coarser LODs aim at BATCH_ATLAS_TEXELS_PER_SCREEN_PIXEL texels per screen pixel at the distance their geometric
    // error reaches the screen space error, (k * sse / ge)^2, capped by the LOD0 budget
    public static final double DEFAULT_BATCH_ATLAS_LOD0_TEXEL_DENSITY = 200.0;
    public static final double DEFAULT_BATCH_ATLAS_TEXELS_PER_SCREEN_PIXEL = 1.5;
    public static final double DEFAULT_SCREEN_SPACE_ERROR = 16.0;
    public static final int DEFAULT_KTX2_ETC1S_QUALITY = 128; // basisu/toktx default
    public static final int DEFAULT_KTX2_ETC1S_COMPRESSION_LEVEL = 1;
    // Draco quantization bits; 16 position bits match the precision of KHR_mesh_quantization, normals stay exact
    public static final int DEFAULT_DRACO_POSITION_BITS = 16;
    public static final int DEFAULT_DRACO_TEXCOORD_BITS = 14;
    public static final int DEFAULT_DRACO_COLOR_BITS = 8;
    public static final int REALISTIC_LOD0_MAX_TEXTURE_SIZE = 1024;
    public static final int REALISTIC_MAX_TEXTURE_SIZE = 512;
    public static final int REALISTIC_MIN_TEXTURE_SIZE = 32;
    public static final double REALISTIC_LEAF_TILE_SIZE = 25.0; // meters
    public static final int RANDOM_SEED = 2620;
    public static final boolean MAKE_SKIRT = true;
}
