package com.gaia3d.local.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gaia3d.local.MagoTestConfig;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * i3dm refine modes (#124): REPLACE leaves hold every instance once, ADD holds every instance once over all depths,
 * a REPLACE child shows at least the instances of its parent, and the output does not change between runs.
 */
@Tag("smoke")
class InstanceRefineReleaseTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String INPUT = "I04-forest-shp";

    private record TileCounts(int leafInstances, int totalInstances, int contents, Map<String, Integer> perContent) {
    }

    private static int countFeatures(File gpkg) throws SQLException {
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + gpkg.getAbsolutePath());
             Statement statement = connection.createStatement()) {
            List<String> tables = new ArrayList<>();
            try (ResultSet resultSet = statement.executeQuery("select table_name from gpkg_contents where data_type = 'features'")) {
                while (resultSet.next()) {
                    tables.add(resultSet.getString(1));
                }
            }
            int count = 0;
            for (String table : tables) {
                try (ResultSet resultSet = statement.executeQuery("select count(*) from \"" + table + "\"")) {
                    count += resultSet.getInt(1);
                }
            }
            return count;
        }
    }

    private static int inputCount() throws SQLException {
        File folder = MagoTestConfig.getInputPath(INPUT);
        Assumptions.assumeTrue(folder.isDirectory(), "sample not found: " + folder);
        int count = 0;
        for (File file : folder.listFiles((dir, name) -> name.endsWith(".gpkg"))) {
            count += countFeatures(file);
        }
        return count;
    }

    private static File convert(String name, String... options) {
        File output = MagoTestConfig.getOutputPath("instance-refine/" + name);
        List<String> args = new ArrayList<>(List.of("-i", MagoTestConfig.getInputPath(INPUT).getAbsolutePath(), "-o", output.getAbsolutePath(),
                "-c", "5179", "-it", "gpkg", "-instance", MagoTestConfig.getInputPath("sample-tree/billboard-cloud-sample.glb").getAbsolutePath()));
        args.addAll(List.of(options));
        MagoTestConfig.execute(args.toArray(new String[0]), true);
        return output;
    }

    /**
     * Instances in a glb (EXT_mesh_gpu_instancing) or i3dm (INSTANCES_LENGTH) content.
     */
    private static int countInstances(File content) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(Files.readAllBytes(content.toPath())).order(ByteOrder.LITTLE_ENDIAN);
        if (content.getName().endsWith(".i3dm")) {
            int featureTableLength = buffer.getInt(12);
            JsonNode featureTable = MAPPER.readTree(new String(buffer.array(), 32, featureTableLength, StandardCharsets.UTF_8));
            return featureTable.path("INSTANCES_LENGTH").asInt();
        }
        int jsonLength = buffer.getInt(12);
        JsonNode gltf = MAPPER.readTree(new String(buffer.array(), 20, jsonLength, StandardCharsets.UTF_8));
        int count = 0;
        for (JsonNode node : gltf.path("nodes")) {
            JsonNode translation = node.path("extensions").path("EXT_mesh_gpu_instancing").path("attributes").path("TRANSLATION");
            if (translation.isInt()) {
                count += gltf.path("accessors").get(translation.asInt()).path("count").asInt();
            }
        }
        return count;
    }

    private static TileCounts count(File output) throws IOException {
        JsonNode root = MAPPER.readTree(new File(output, "tileset.json")).path("root");
        int[] totals = new int[3];
        Map<String, Integer> perContent = new TreeMap<>();
        walk(output, root, totals, perContent);
        return new TileCounts(totals[0], totals[1], totals[2], perContent);
    }

    /**
     * @return instances of the tile's own content
     */
    private static int walk(File output, JsonNode tile, int[] totals, Map<String, Integer> perContent) throws IOException {
        int own = 0;
        String uri = tile.path("content").path("uri").asText(null);
        if (uri != null) {
            own = countInstances(new File(output, uri));
            perContent.put(uri, own);
            totals[1] += own;
            totals[2]++;
        }
        int childrenWithContent = 0;
        int childInstances = 0;
        for (JsonNode child : tile.path("children")) {
            int childOwn = walk(output, child, totals, perContent);
            if (child.path("content").has("uri")) {
                childrenWithContent++;
                childInstances += childOwn;
            }
        }
        if (uri != null && childrenWithContent == 0) {
            totals[0] += own;
        }
        if (uri != null && childrenWithContent > 0 && "REPLACE".equals(tile.path("refine").asText("REPLACE"))) {
            Assertions.assertTrue(childInstances >= own, uri + ": children show fewer instances (" + childInstances + ") than the parent (" + own + ")");
        }
        return own;
    }

    @Test
    void everyInstanceIsShownOnceInEachMode() throws Exception {
        // the gpkg holds forest polygons; trees are generated inside them by density, so the modes are compared with
        // each other: REPLACE and forest leaves, and ADD over all depths, must hold the same generated instances
        int polygons = inputCount();
        TileCounts replace = count(convert("replace", "-ot", "i3dm"));
        TileCounts add = count(convert("add", "-ot", "i3dm", "-refineAdd"));
        TileCounts forest = count(convert("forest", "-ot", "forest"));
        System.out.printf("[i3dm] %d polygons; REPLACE leaves %d (%d in %d tiles), ADD %d in %d tiles, forest leaves %d (%d in %d tiles)%n",
                polygons, replace.leafInstances(), replace.totalInstances(), replace.contents(), add.totalInstances(), add.contents(),
                forest.leafInstances(), forest.totalInstances(), forest.contents());
        Assertions.assertTrue(add.totalInstances() >= polygons, "ADD instances");
        Assertions.assertEquals(add.totalInstances(), replace.leafInstances(), "REPLACE leaves");
        Assertions.assertEquals(add.totalInstances(), forest.leafInstances(), "forest leaves");
        Assertions.assertTrue(replace.totalInstances() < 2 * replace.leafInstances(), "REPLACE repeats too many instances above the leaves");

        TileCounts rerun = count(convert("add-rerun", "-ot", "i3dm", "-refineAdd"));
        Assertions.assertEquals(add.perContent(), rerun.perContent(), "ADD output changed between runs");
    }

    /**
     * Implicit contents live at data/R/level/x/y.glb; a leaf is a content none of whose four children has content.
     */
    private static TileCounts countImplicit(File output) throws IOException {
        Map<String, Integer> perContent = new TreeMap<>();
        try (Stream<Path> files = Files.walk(output.toPath())) {
            for (Path file : files.filter(path -> path.toString().endsWith(".glb")).toList()) {
                String relative = output.toPath().relativize(file).toString().replace(File.separatorChar, '/');
                perContent.put(relative.substring(0, relative.length() - 4), countInstances(file.toFile()));
            }
        }
        int leaves = 0;
        int total = 0;
        for (Map.Entry<String, Integer> entry : perContent.entrySet()) {
            String[] parts = entry.getKey().split("/");
            int n = parts.length;
            int level = Integer.parseInt(parts[n - 3]);
            int x = Integer.parseInt(parts[n - 2]);
            int y = Integer.parseInt(parts[n - 1]);
            String prefix = String.join("/", List.of(parts).subList(0, n - 3)) + "/" + (level + 1) + "/";
            boolean hasChild = false;
            for (int dx = 0; dx < 2; dx++) {
                for (int dy = 0; dy < 2; dy++) {
                    hasChild |= perContent.containsKey(prefix + (2 * x + dx) + "/" + (2 * y + dy));
                }
            }
            total += entry.getValue();
            if (!hasChild) {
                leaves += entry.getValue();
            }
        }
        return new TileCounts(leaves, total, perContent.size(), perContent);
    }

    @Test
    void implicitModesShowEveryInstanceOnce() throws Exception {
        TileCounts add = count(convert("add", "-ot", "i3dm", "-refineAdd"));
        TileCounts replace = countImplicit(convert("implicit-replace", "-ot", "i3dm", "--tilingMode", "implicit"));
        TileCounts implicitAdd = countImplicit(convert("implicit-add", "-ot", "i3dm", "--tilingMode", "implicit", "-refineAdd"));
        System.out.printf("[i3dm][implicit] REPLACE leaves %d (%d in %d tiles), ADD %d in %d tiles%n",
                replace.leafInstances(), replace.totalInstances(), replace.contents(), implicitAdd.totalInstances(), implicitAdd.contents());
        Assertions.assertEquals(add.totalInstances(), replace.leafInstances(), "implicit REPLACE leaves");
        Assertions.assertEquals(add.totalInstances(), implicitAdd.totalInstances(), "implicit ADD instances");
        Assertions.assertTrue(replace.totalInstances() > replace.leafInstances(), "implicit REPLACE has no coarser levels");
    }
}
