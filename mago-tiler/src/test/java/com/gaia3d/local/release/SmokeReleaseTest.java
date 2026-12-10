package com.gaia3d.local.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gaia3d.local.MagoTestConfig;
import com.gaia3d.local.TilesetChecker;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestFactory;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/**
 * Small, fast release cases across input formats and output types, checked against a stored baseline.
 * <p>
 * Run with {@code ./gradlew :mago-tiler:smokeTest}. Pass {@code -Dmago.test.updateBaseline=true}
 * to write the current results to {@code src/test/resources/release-baseline.json}.
 */
@Tag("smoke")
@Slf4j
class SmokeReleaseTest {
    private static final File BASELINE_FILE = new File("src/test/resources/release-baseline.json");
    private static final boolean UPDATE_BASELINE = Boolean.getBoolean("mago.test.updateBaseline");
    private static final double CENTER_TOLERANCE_DEGREES = 1e-4; // about 10 m
    private static final double HEIGHT_TOLERANCE_METERS = 5.0;
    private static final double CONTENT_COUNT_TOLERANCE = 0.1;
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private static ObjectNode baseline;

    private record SmokeCase(String name, String input, String... options) {
        String[] args() {
            List<String> args = new ArrayList<>(List.of(
                    "-i", MagoTestConfig.getInputPath(input).getAbsolutePath(),
                    "-o", MagoTestConfig.getOutputPath("smoke/" + name).getAbsolutePath()));
            args.addAll(Arrays.asList(options));
            return args.toArray(String[]::new);
        }
    }

    private static List<SmokeCase> cases() {
        String instance = MagoTestConfig.getInputPath("sample-tree/billboard-cloud-sample.glb").getAbsolutePath();
        return List.of(
                // mesh formats
                new SmokeCase("A00-glb", "A00-Thonker-glb"),
                new SmokeCase("A02-obj", "A02-Thonker-obj"),
                new SmokeCase("A05-fbx", "A05-Thonker-fbx"),
                new SmokeCase("A06-dae", "A06-Thonker-dae"),
                new SmokeCase("B00-glb-5186", "B00-up-axis-glb", "-c", "5186"),
                new SmokeCase("B00-glb-lonlat", "B00-up-axis-glb", "-rotateXAxis", "90", "-lon", "127.0", "-lat", "37.0"),
                new SmokeCase("B80-dae-kml", "B80-kku-tile-dae-kml"),
                new SmokeCase("B100-cartesian-obj", "B100-cartesian-sample"),
                // GIS vector extrusion
                new SmokeCase("B03-geojson", "B03-wangsuk2-geojson", "-c", "4326"),
                new SmokeCase("B03-geojson-implicit", "B03-wangsuk2-geojson", "-c", "4326", "--tilingMode", "implicit"),
                new SmokeCase("B06-shp", "B06-seoul-yeouido-shp", "-c", "5186"),
                new SmokeCase("B06-shp-egm96", "B06-seoul-yeouido-shp", "-c", "5186", "--geoid", "EGM96"),
                new SmokeCase("B09-gpkg", "B09-seoul-yeouido-gpkg", "-c", "5186"),
                new SmokeCase("B07-pipe-geojson", "B07-sejong-pipe-geojson", "-c", "5186"),
                // CityGML / IFC
                new SmokeCase("B50-citygml", "B50-wangsuk2-citygml", "-c", "5186"),
                new SmokeCase("B52-citygml-lod4", "B52-house-citygml", "-c", "25832"),
                new SmokeCase("B72-ifc-kml", "B72-student-room-ifc"),
                new SmokeCase("C01-citygml-xlink", "../temp-sample/LoD2-Flughafen", "-c", "25832"),
                // instanced
                new SmokeCase("I04-i3dm-replace", "I04-forest-shp", "-c", "5179", "-it", "gpkg", "-ot", "i3dm", "-instance", instance),
                new SmokeCase("I04-i3dm-add", "I04-forest-shp", "-c", "5179", "-it", "gpkg", "-ot", "i3dm", "-refineAdd", "-instance", instance),
                // point cloud
                new SmokeCase("P00-las", "P00-hwangyonggak-las", "-c", "32652"),
                new SmokeCase("P00-las-1.0", "P00-hwangyonggak-las", "-c", "32652", "-tilesVersion", "1.0"),
                new SmokeCase("P00-las-implicit", "P00-hwangyonggak-las", "-c", "32652", "--tilingMode", "implicit"),
                new SmokeCase("P06-copc", "P06-classification-las"),
                new SmokeCase("P04-laz-intensity", "P04-github-posikifi-las")
        );
    }

    @BeforeAll
    static void loadBaseline() throws IOException {
        baseline = BASELINE_FILE.isFile() ? (ObjectNode) MAPPER.readTree(BASELINE_FILE) : MAPPER.createObjectNode();
    }

    @AfterAll
    static void saveBaseline() throws IOException {
        if (UPDATE_BASELINE) {
            MAPPER.writeValue(BASELINE_FILE, baseline);
            log.info("[Baseline] Written {}", BASELINE_FILE.getAbsolutePath());
        }
    }

    @TestFactory
    Stream<DynamicTest> smoke() {
        // -Dmago.test.cases=C01,B100 runs only the cases whose name contains one of the given parts
        List<String> selected = Arrays.stream(System.getProperty("mago.test.cases", "").split(",")).map(String::trim).filter(part -> !part.isEmpty()).toList();
        return cases().stream()
                .filter(smokeCase -> selected.isEmpty() || selected.stream().anyMatch(smokeCase.name()::contains))
                .map(smokeCase -> DynamicTest.dynamicTest(smokeCase.name(), () -> run(smokeCase)));
    }

    private void run(SmokeCase smokeCase) {
        TilesetChecker checker = MagoTestConfig.execute(smokeCase.args(), true);
        Assertions.assertNotNull(checker, "output was not checked");

        if (UPDATE_BASELINE) {
            baseline.set(smokeCase.name(), toBaseline(checker));
            return;
        }
        JsonNode expected = baseline.get(smokeCase.name());
        if (expected == null) {
            log.warn("[Baseline] No baseline for {}, run with -Dmago.test.updateBaseline=true", smokeCase.name());
            return;
        }
        compare(smokeCase.name(), expected, checker);
    }

    private static ObjectNode toBaseline(TilesetChecker checker) {
        ObjectNode node = MAPPER.createObjectNode();
        double[] center = checker.getRootCenter();
        node.putArray("rootCenter").add(center[0]).add(center[1]).add(center[2]);
        node.put("contents", checker.getContentCount());
        node.put("implicit", checker.isImplicit());
        return node;
    }

    private static void compare(String name, JsonNode expected, TilesetChecker checker) {
        double[] center = checker.getRootCenter();
        JsonNode expectedCenter = expected.get("rootCenter");
        Assertions.assertEquals(expectedCenter.get(0).asDouble(), center[0], CENTER_TOLERANCE_DEGREES, name + ": root center longitude/x");
        Assertions.assertEquals(expectedCenter.get(1).asDouble(), center[1], CENTER_TOLERANCE_DEGREES, name + ": root center latitude/y");
        Assertions.assertEquals(expectedCenter.get(2).asDouble(), center[2], HEIGHT_TOLERANCE_METERS, name + ": root center height/z");

        int expectedContents = expected.get("contents").asInt();
        double allowed = Math.max(1, expectedContents * CONTENT_COUNT_TOLERANCE);
        Assertions.assertEquals(expectedContents, checker.getContentCount(), allowed, name + ": content count");
        Assertions.assertEquals(expected.get("implicit").asBoolean(), checker.isImplicit(), name + ": implicit tiling");
    }
}
