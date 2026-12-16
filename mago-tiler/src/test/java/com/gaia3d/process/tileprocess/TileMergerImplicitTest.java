package com.gaia3d.process.tileprocess;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gaia3d.basic.geometry.GaiaBoundingBox;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.process.tileprocess.tile.tileset.TilesetV2;
import com.gaia3d.process.tileprocess.tile.tileset.asset.AssetV2;
import com.gaia3d.process.tileprocess.tile.tileset.implicit.ImplicitTiling;
import com.gaia3d.process.tileprocess.tile.tileset.implicit.SubdivisionScheme;
import com.gaia3d.process.tileprocess.tile.tileset.implicit.TemplateUri;
import com.gaia3d.process.tileprocess.tile.tileset.node.BoundingVolume;
import com.gaia3d.process.tileprocess.tile.tileset.node.Content;
import com.gaia3d.process.tileprocess.tile.tileset.node.Node;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("default")
class TileMergerImplicitTest {

    @AfterEach
    void resetOptions() {
        GlobalOptions.recreateInstance();
    }

    @Test
    void mergesImplicitTilesetsAsExternalTilesets(@TempDir Path directory) throws IOException {
        writeImplicitTileset(directory.resolve("east"), 127.0, 37.0, 128.0, 38.0);
        writeImplicitTileset(directory.resolve("west"), 126.0, 37.0, 127.0, 38.0);

        JsonNode merged = merge(directory);

        List<String> uris = new ArrayList<>();
        collectContentUris(merged.get("root"), uris);
        uris.sort(null);
        assertEquals(List.of("east/tileset.json", "west/tileset.json"), uris);

        JsonNode region = merged.get("root").get("boundingVolume").get("region");
        assertEquals(Math.toRadians(126.0), region.get(0).asDouble(), 1.0e-6);
        assertEquals(Math.toRadians(37.0), region.get(1).asDouble(), 1.0e-6);
        assertEquals(Math.toRadians(128.0), region.get(2).asDouble(), 1.0e-6);
        assertEquals(Math.toRadians(38.0), region.get(3).asDouble(), 1.0e-6);
        assertTrue(merged.get("root").get("geometricError").asDouble() > 0.0d);
    }

    @Test
    void secondMergeInTheSamePlaceGivesTheSameTileset(@TempDir Path directory) throws IOException {
        writeImplicitTileset(directory.resolve("east"), 127.0, 37.0, 128.0, 38.0);
        writeImplicitTileset(directory.resolve("west"), 126.0, 37.0, 127.0, 38.0);

        JsonNode first = merge(directory);
        JsonNode second = merge(directory);

        assertEquals(first, second);
    }

    @Test
    void doesNotSearchInsideATileset(@TempDir Path directory) throws IOException {
        writeImplicitTileset(directory.resolve("east"), 127.0, 37.0, 128.0, 38.0);
        // a json file of the tileset itself, and a stray tileset.json below its data
        Files.createDirectories(directory.resolve("east/subtrees/R/0/0"));
        Files.writeString(directory.resolve("east/subtrees/R/0/0/0.json"), "{}");
        Files.createDirectories(directory.resolve("east/data/nested"));
        Files.writeString(directory.resolve("east/data/nested/tileset.json"), "{}");

        List<File> found = TileMerger.findAllTilesetJsons(directory.toFile(), directory.resolve("tileset.json").toFile());

        assertEquals(List.of(directory.resolve("east/tileset.json").toFile()), found);
    }

    private static JsonNode merge(Path directory) throws IOException {
        GlobalOptions.recreateInstance();
        GlobalOptions options = GlobalOptions.getInstance();
        options.setInputPath(directory.toString());
        options.setOutputPath(directory.toString());
        options.setTilesVersion("1.1");
        options.setMaxGeometricError(Integer.MAX_VALUE);
        new TileMerger().merge();
        return new ObjectMapper().readTree(directory.resolve("tileset.json").toFile());
    }

    private static void collectContentUris(JsonNode node, List<String> uris) {
        if (node.has("content")) {
            uris.add(node.get("content").get("uri").asText());
        }
        if (node.has("children")) {
            node.get("children").forEach(child -> collectContentUris(child, uris));
        }
    }

    /**
     * A tileset.json as the implicit tilers write it: a root with a region, a content template, implicitTiling and
     * the schema of the tile metadata.
     */
    private static void writeImplicitTileset(Path directory, double west, double south, double east, double north) throws IOException {
        Node root = new Node();
        root.setBoundingVolume(new BoundingVolume(new GaiaBoundingBox(west, south, 0.0d, east, north, 100.0d, true), BoundingVolume.BoundingVolumeType.REGION));
        root.setGeometricError(2048.0d);
        root.setRefine(Node.RefineType.ADD);
        root.setChildren(null);
        Content content = new Content();
        content.setUri("data/R/{level}/{x}/{y}.glb");
        root.setContent(content);
        ImplicitTiling implicitTiling = new ImplicitTiling();
        implicitTiling.setSubdivisionScheme(SubdivisionScheme.QUADTREE);
        implicitTiling.setSubtreeLevels(4);
        implicitTiling.setAvailableLevels(9);
        implicitTiling.setSubtrees(new TemplateUri("subtrees/R/{level}/{x}/{y}.json"));
        root.setImplicitTiling(implicitTiling);

        TilesetV2 tileset = new TilesetV2();
        tileset.setSchema(Map.of("id", "mago", "classes", Map.of("tile", Map.of("properties", Map.of()))));
        tileset.setAsset(new AssetV2());
        tileset.setGeometricError(2048.0d);
        tileset.setRoot(root);

        ObjectMapper mapper = new ObjectMapper();
        mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
        mapper.setSerializationInclusion(JsonInclude.Include.NON_EMPTY);
        mapper.setSerializationInclusion(JsonInclude.Include.NON_DEFAULT);
        Files.createDirectories(directory);
        mapper.writeValue(directory.resolve("tileset.json").toFile(), tileset);
    }
}
