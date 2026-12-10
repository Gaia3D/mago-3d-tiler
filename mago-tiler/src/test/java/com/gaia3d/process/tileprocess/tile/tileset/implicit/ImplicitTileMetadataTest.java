package com.gaia3d.process.tileprocess.tile.tileset.implicit;

import com.gaia3d.process.tileprocess.tile.tileset.subtree.Subtree;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class ImplicitTileMetadataTest {

    @Test
    void tileRegionsAndErrorsFollowTheAvailabilityOrder() {
        ImplicitTileCoordinate root = ImplicitTileCoordinate.root();
        ImplicitTileCoordinate east = root.child(1, SubdivisionScheme.QUADTREE);
        ImplicitTileCoordinate west = root.child(0, SubdivisionScheme.QUADTREE);

        ImplicitSubtreeBuilder builder = new ImplicitSubtreeBuilder("R", 2, SubdivisionScheme.QUADTREE);
        builder.addContent(east);
        builder.addContent(west);
        builder.setTileBoundingRegion(root, new double[]{0, 0, 4, 4, 0, 10});
        builder.setTileBoundingRegion(east, new double[]{2, 0, 4.5, 2, 0, 10});
        builder.setTileBoundingRegion(west, new double[]{0, 0, 2, 2, 0, 10});
        builder.setTileGeometricError(root, 64);
        builder.setTileGeometricError(east, 8);
        builder.setTileGeometricError(west, 9);

        ImplicitSubtreeArtifact artifact = builder.build().getFirst();
        Subtree subtree = artifact.subtree();
        assertEquals(0, subtree.getTileMetadata());
        Map<String, Object> table = subtree.getPropertyTables().getFirst();
        assertEquals("tile", table.get("class"));
        assertEquals(3, table.get("count"));

        // root (bit 0), then level 1 in Morton order: west (index 0) before east (index 1)
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Integer>> properties = (Map<String, Map<String, Integer>>) table.get("properties");
        ByteBuffer regions = view(artifact, properties.get("boundingRegion").get("values"));
        assertEquals(4.0, regions.getDouble(2 * 8));
        assertEquals(2.0, regions.getDouble((6 + 2) * 8));
        assertEquals(4.5, regions.getDouble((12 + 2) * 8));
        ByteBuffer errors = view(artifact, properties.get("geometricError").get("values"));
        assertEquals(64.0, errors.getDouble(0));
        assertEquals(9.0, errors.getDouble(8));
        assertEquals(8.0, errors.getDouble(16));
        assertTrue(builder.hasTileMetadata());
        assertEquals(1, builder.maxAvailableLevel());
    }

    @Test
    void fullAndEmptyAvailabilityAreConstants() {
        ImplicitSubtreeBuilder builder = new ImplicitSubtreeBuilder("R", 1, SubdivisionScheme.QUADTREE);
        builder.addContent(ImplicitTileCoordinate.root());
        ImplicitSubtreeArtifact artifact = builder.build().getFirst();
        assertEquals(1, artifact.subtree().getTileAvailability().getConstant());
        assertEquals(1, artifact.subtree().getContentAvailability().getFirst().getConstant());
        assertEquals(0, artifact.subtree().getChildSubtreeAvailability().getConstant());
        assertNull(artifact.availabilityBuffer());
        assertNull(artifact.subtree().getBuffers());
        assertFalse(builder.hasTileMetadata());
    }

    @Test
    void schemaDeclaresTheSemantics() {
        @SuppressWarnings("unchecked")
        Map<String, Map<String, Map<String, Map<String, Object>>>> classes = (Map<String, Map<String, Map<String, Map<String, Object>>>>) ImplicitTileMetadata.schema(true, true).get("classes");
        Map<String, Map<String, Object>> properties = classes.get("tile").get("properties");
        assertEquals("TILE_BOUNDING_REGION", properties.get("boundingRegion").get("semantic"));
        assertEquals(6, properties.get("boundingRegion").get("count"));
        assertEquals("TILE_GEOMETRIC_ERROR", properties.get("geometricError").get("semantic"));
        assertTrue(List.of("mago_implicit").contains(ImplicitTileMetadata.schema(true, true).get("id")));
    }

    private static ByteBuffer view(ImplicitSubtreeArtifact artifact, int bufferView) {
        var view = artifact.subtree().getBufferViews().get(bufferView);
        assertEquals(0, view.getByteOffset() % 8);
        return ByteBuffer.wrap(artifact.availabilityBuffer(), view.getByteOffset(), view.getByteLength()).slice().order(ByteOrder.LITTLE_ENDIAN);
    }
}
