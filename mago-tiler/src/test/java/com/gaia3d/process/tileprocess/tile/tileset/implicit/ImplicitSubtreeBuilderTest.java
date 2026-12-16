package com.gaia3d.process.tileprocess.tile.tileset.implicit;

import com.gaia3d.process.tileprocess.tile.tileset.subtree.Subtree;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("default")
class ImplicitSubtreeBuilderTest {

    @Test
    void buildsRootAndChildSubtreeAvailability() {
        ImplicitTileCoordinate root = ImplicitTileCoordinate.root();
        ImplicitTileCoordinate a = root.child('A');
        ImplicitTileCoordinate ah = a.child('H');

        ImplicitSubtreeBuilder builder = new ImplicitSubtreeBuilder("RR1", 2);
        builder.addContent(root);
        builder.addContent(a);
        builder.addContent(ah);

        List<ImplicitSubtreeArtifact> artifacts = builder.build();

        assertEquals(2, artifacts.size());

        ImplicitSubtreeArtifact rootArtifact = artifacts.stream()
                .filter(artifact -> artifact.subtreeUri().equals("subtrees/RR1/0/0/0/0.json"))
                .findFirst()
                .orElseThrow();
        Subtree rootSubtree = rootArtifact.subtree();
        assertEquals(2, rootSubtree.getTileAvailability().getAvailableCount());
        assertEquals(2, rootSubtree.getContentAvailability().getFirst().getAvailableCount());
        assertEquals(1, rootSubtree.getChildSubtreeAvailability().getAvailableCount());
        assertFalse(rootArtifact.availabilityBuffer().length == 0);

        ImplicitSubtreeArtifact childArtifact = artifacts.stream()
                .filter(artifact -> artifact.subtreeUri().equals("subtrees/RR1/2/1/1/1.json"))
                .findFirst()
                .orElseThrow();
        assertEquals(1, childArtifact.subtree().getTileAvailability().getAvailableCount());
        assertEquals(1, childArtifact.subtree().getContentAvailability().getFirst().getAvailableCount());
    }

    @Test
    void subtreeJsonKeepsZeroBufferViewFields() throws JsonProcessingException {
        ImplicitSubtreeBuilder builder = new ImplicitSubtreeBuilder("RR1", 2);
        builder.addContent(ImplicitTileCoordinate.root());

        ObjectMapper mapper = new ObjectMapper();
        mapper.getFactory().configure(JsonWriteFeature.ESCAPE_NON_ASCII.mappedFeature(), true);
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        mapper.setSerializationInclusion(JsonInclude.Include.NON_EMPTY);
        mapper.setSerializationInclusion(JsonInclude.Include.NON_DEFAULT);

        String json = mapper.writeValueAsString(builder.build().getFirst().subtree());

        assertTrue(json.contains("\"buffer\":0"));
        assertTrue(json.contains("\"byteOffset\":0"));
        assertTrue(json.contains("\"bitstream\":0"));
    }

    @Test
    void buildsQuadtreeSubtreeUris() {
        ImplicitSubtreeBuilder builder = new ImplicitSubtreeBuilder("R", 2, SubdivisionScheme.QUADTREE);
        builder.addContent(ImplicitTileCoordinate.root().child(1, SubdivisionScheme.QUADTREE));

        List<ImplicitSubtreeArtifact> artifacts = builder.build();

        assertEquals("subtrees/R/0/0/0.json", artifacts.getFirst().subtreeUri());
        assertEquals("subtrees/R/0/0/0.bin", artifacts.getFirst().bufferUri());
    }

    @Test
    void quadtreeChildCoordinatesMatchSpatialQuadrants() {
        ImplicitTileCoordinate root = ImplicitTileCoordinate.root();

        assertEquals("R/1/0/0", root.child(0, SubdivisionScheme.QUADTREE).toQuadtreeContentPath("R"));
        assertEquals("R/1/1/0", root.child(1, SubdivisionScheme.QUADTREE).toQuadtreeContentPath("R"));
        assertEquals("R/1/1/1", root.child(2, SubdivisionScheme.QUADTREE).toQuadtreeContentPath("R"));
        assertEquals("R/1/0/1", root.child(3, SubdivisionScheme.QUADTREE).toQuadtreeContentPath("R"));
    }

    @Test
    void everyTileLandsInTheSubtreeItLiesIn() {
        int subtreeLevels = 3;
        Random random = new Random(7);
        ImplicitSubtreeBuilder builder = new ImplicitSubtreeBuilder("R", subtreeLevels, SubdivisionScheme.QUADTREE);
        Set<ImplicitTileCoordinate> contents = new HashSet<>();
        Set<ImplicitTileCoordinate> tiles = new HashSet<>();
        for (int i = 0; i < 2000; i++) {
            int level = random.nextInt(10);
            ImplicitTileCoordinate coordinate = new ImplicitTileCoordinate(level, random.nextInt(1 << level), random.nextInt(1 << level), 0);
            builder.addContent(coordinate);
            contents.add(coordinate);
            for (int ancestorLevel = 0; ancestorLevel <= level; ancestorLevel++) {
                tiles.add(coordinate.ancestor(ancestorLevel));
            }
        }

        List<ImplicitSubtreeArtifact> artifacts = builder.build();

        int tileBits = (int) (Math.pow(4, subtreeLevels) - 1) / 3;
        int childBits = (int) Math.pow(4, subtreeLevels);
        long tileCount = 0;
        long contentCount = 0;
        long childSubtreeCount = 0;
        for (ImplicitSubtreeArtifact artifact : artifacts) {
            Subtree subtree = artifact.subtree();
            String[] path = artifact.subtreeUri().replace(".json", "").split("/");
            ImplicitTileCoordinate subtreeRoot = new ImplicitTileCoordinate(Integer.parseInt(path[2]), Integer.parseInt(path[3]), Integer.parseInt(path[4]), 0);
            long expectedTiles = tiles.stream().filter(tile -> tile.level() >= subtreeRoot.level() && tile.level() < subtreeRoot.level() + subtreeLevels
                    && tile.ancestor(subtreeRoot.level()).equals(subtreeRoot)).count();
            assertEquals(expectedTiles, count(subtree.getTileAvailability(), tileBits), artifact.subtreeUri());
            tileCount += expectedTiles;
            contentCount += count(subtree.getContentAvailability().getFirst(), tileBits);
            childSubtreeCount += count(subtree.getChildSubtreeAvailability(), childBits);
        }
        assertEquals(tiles.size(), tileCount);
        assertEquals(contents.size(), contentCount);
        assertEquals(artifacts.size() - 1, childSubtreeCount);
    }

    private static int count(com.gaia3d.process.tileprocess.tile.tileset.subtree.Availability availability, int bitLength) {
        if (availability.getConstant() != null) {
            return availability.getConstant() == 1 ? bitLength : 0;
        }
        return availability.getAvailableCount();
    }
}
