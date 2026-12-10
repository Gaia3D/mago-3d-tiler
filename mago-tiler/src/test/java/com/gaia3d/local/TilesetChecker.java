package com.gaia3d.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gaia3d.util.CelestialBody;
import com.gaia3d.util.GlobeUtils;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.joml.Matrix4d;
import org.joml.Vector3d;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Checks a converted tileset without a viewer: structure, content files on disk,
 * geometric error order and where the root lands on the globe.
 */
@Slf4j
@Getter
public class TilesetChecker {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final double GEOMETRIC_ERROR_EPSILON = 1e-6;

    private final List<String> errors = new ArrayList<>();
    private int tileCount = 0;
    private int contentCount = 0;
    private int externalTilesetCount = 0;
    private long contentBytes = 0;
    private boolean implicit = false;
    private double[] rootCenter; // longitude, latitude (degrees), height (meters)

    public static TilesetChecker check(File outputDir) {
        TilesetChecker checker = new TilesetChecker();
        File tilesetFile = new File(outputDir, "tileset.json");
        if (!tilesetFile.isFile()) {
            checker.errors.add("tileset.json not found in " + outputDir);
            return checker;
        }
        checker.checkTileset(tilesetFile, true);
        if (checker.contentCount == 0 && checker.errors.isEmpty()) {
            checker.errors.add("tileset has no content");
        }
        return checker;
    }

    public boolean isValid() {
        return errors.isEmpty();
    }

    private void checkTileset(File tilesetFile, boolean isRootTileset) {
        JsonNode tileset;
        try {
            tileset = MAPPER.readTree(tilesetFile);
        } catch (IOException e) {
            errors.add("cannot parse " + tilesetFile + ": " + e.getMessage());
            return;
        }
        if (!tileset.path("asset").hasNonNull("version")) {
            errors.add(tilesetFile.getName() + ": asset.version is missing");
        }
        JsonNode root = tileset.get("root");
        if (root == null) {
            errors.add(tilesetFile.getName() + ": root is missing");
            return;
        }
        if (isRootTileset) {
            rootCenter = computeCenter(root.get("boundingVolume"), new Matrix4d().set(readTransform(root)));
            if (rootCenter == null) {
                errors.add("root boundingVolume is missing or not readable");
            }
        }
        double tilesetError = tileset.path("geometricError").asDouble(Double.MAX_VALUE);
        checkTile(root, tilesetFile.getParentFile(), tilesetError, "root");
    }

    private void checkTile(JsonNode tile, File baseDir, double parentError, String path) {
        tileCount++;
        if (!tile.has("boundingVolume")) {
            errors.add(path + ": boundingVolume is missing");
        }
        double error = tile.path("geometricError").asDouble(-1);
        if (error < 0) {
            errors.add(path + ": geometricError is missing or negative");
        } else if (error > parentError + GEOMETRIC_ERROR_EPSILON) {
            errors.add(path + ": geometricError " + error + " is larger than parent " + parentError);
        }

        JsonNode implicitTiling = tile.get("implicitTiling");
        if (implicitTiling != null) {
            implicit = true;
            checkImplicit(tile, implicitTiling, baseDir, path);
            return;
        }

        for (JsonNode content : contentsOf(tile)) {
            String uri = content.path("uri").asText(content.path("url").asText(null));
            if (uri == null) {
                errors.add(path + ": content without uri");
                continue;
            }
            File contentFile = new File(baseDir, uri);
            if (!contentFile.isFile()) {
                errors.add(path + ": content file not found: " + uri);
                continue;
            }
            if (uri.endsWith(".json")) {
                externalTilesetCount++;
                checkTileset(contentFile, false);
            } else {
                contentCount++;
                contentBytes += contentFile.length();
            }
        }

        JsonNode children = tile.get("children");
        if (children != null) {
            for (int i = 0; i < children.size(); i++) {
                checkTile(children.get(i), baseDir, error < 0 ? parentError : error, path + "/" + i);
            }
        }
    }

    private void checkImplicit(JsonNode tile, JsonNode implicitTiling, File baseDir, String path) {
        String subtreeTemplate = implicitTiling.path("subtrees").path("uri").asText(null);
        if (subtreeTemplate == null) {
            errors.add(path + ": implicitTiling.subtrees.uri is missing");
            return;
        }
        File rootSubtree = new File(baseDir, fillRootTemplate(subtreeTemplate));
        if (!rootSubtree.isFile()) {
            errors.add(path + ": root subtree not found: " + rootSubtree.getName());
        }
        for (JsonNode content : contentsOf(tile)) {
            String template = content.path("uri").asText(null);
            if (template == null) {
                errors.add(path + ": implicit content without uri");
                continue;
            }
            int brace = template.indexOf('{');
            String prefix = brace < 0 ? template : template.substring(0, brace);
            File contentRoot = new File(baseDir, prefix);
            String extension = template.substring(template.lastIndexOf('.'));
            if (!contentRoot.isDirectory()) {
                errors.add(path + ": implicit content directory not found: " + prefix);
                continue;
            }
            try (Stream<Path> files = Files.walk(contentRoot.toPath())) {
                files.filter(Files::isRegularFile)
                        .filter(file -> file.toString().endsWith(extension))
                        .forEach(file -> {
                            contentCount++;
                            contentBytes += file.toFile().length();
                        });
            } catch (IOException e) {
                errors.add(path + ": cannot list " + prefix + ": " + e.getMessage());
            }
        }
    }

    private static String fillRootTemplate(String template) {
        return template.replace("{level}", "0").replace("{x}", "0").replace("{y}", "0").replace("{z}", "0");
    }

    private static List<JsonNode> contentsOf(JsonNode tile) {
        List<JsonNode> contents = new ArrayList<>();
        if (tile.has("content")) {
            contents.add(tile.get("content"));
        }
        if (tile.has("contents")) {
            tile.get("contents").forEach(contents::add);
        }
        return contents;
    }

    private static double[] readTransform(JsonNode tile) {
        JsonNode transform = tile.get("transform");
        if (transform == null || transform.size() != 16) {
            return new double[]{1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        }
        double[] values = new double[16];
        for (int i = 0; i < 16; i++) {
            values[i] = transform.get(i).asDouble();
        }
        return values;
    }

    private static double[] computeCenter(JsonNode boundingVolume, Matrix4d transform) {
        if (boundingVolume == null) {
            return null;
        }
        if (boundingVolume.has("region")) {
            JsonNode region = boundingVolume.get("region");
            double west = region.get(0).asDouble();
            double south = region.get(1).asDouble();
            double east = region.get(2).asDouble();
            double north = region.get(3).asDouble();
            double minHeight = region.get(4).asDouble();
            double maxHeight = region.get(5).asDouble();
            return new double[]{Math.toDegrees((west + east) / 2), Math.toDegrees((south + north) / 2), (minHeight + maxHeight) / 2};
        }
        Vector3d center;
        if (boundingVolume.has("box")) {
            JsonNode box = boundingVolume.get("box");
            center = new Vector3d(box.get(0).asDouble(), box.get(1).asDouble(), box.get(2).asDouble());
        } else if (boundingVolume.has("sphere")) {
            JsonNode sphere = boundingVolume.get("sphere");
            center = new Vector3d(sphere.get(0).asDouble(), sphere.get(1).asDouble(), sphere.get(2).asDouble());
        } else {
            return null;
        }
        transform.transformPosition(center);
        if (center.length() < 1000) {
            // local (non-georeferenced) tileset: report the raw center
            return new double[]{center.x, center.y, center.z};
        }
        Vector3d geographic = GlobeUtils.cartesianToGeographic(center, CelestialBody.EARTH);
        return new double[]{geographic.x, geographic.y, geographic.z};
    }

    @Override
    public String toString() {
        return String.format("tiles=%d, contents=%d, externalTilesets=%d, contentBytes=%d, implicit=%s, rootCenter=%s, errors=%d",
                tileCount, contentCount, externalTilesetCount, contentBytes, implicit, formatCenter(), errors.size());
    }

    public String formatCenter() {
        if (rootCenter == null) {
            return "null";
        }
        return String.format("[%.6f, %.6f, %.2f]", rootCenter[0], rootCenter[1], rootCenter[2]);
    }
}
