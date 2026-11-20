package com.gaia3d.local.release;

import com.gaia3d.local.MagoTestConfig;
import com.gaia3d.local.TilesetChecker;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Where the output lands for each combination of placement options, with the expected position worked out by hand.
 * <p>
 * {@code B00-up-axis-glb} is a small model near the origin, so it lands where the options put the origin.
 */
@Tag("smoke")
@Slf4j
class GeoreferenceReleaseTest {
    private static final String MODEL = "B00-up-axis-glb";
    private static final double METERS_PER_DEGREE = 111_320.0;
    private static final double DEGREE_TOLERANCE = 2e-4; // about 20 m, the model is a few meters wide

    private static TilesetChecker run(String name, String input, String... options) {
        List<String> args = new ArrayList<>(List.of(
                "-i", MagoTestConfig.getInputPath(input).getAbsolutePath(),
                "-o", MagoTestConfig.getOutputPath("georeference/" + name).getAbsolutePath()));
        args.addAll(Arrays.asList(options));
        return MagoTestConfig.execute(args.toArray(String[]::new), true);
    }

    private static void assertCenter(TilesetChecker checker, double longitude, double latitude) {
        double[] center = checker.getRootCenter();
        log.info("[Georeference] center {} expected [{}, {}]", checker.formatCenter(), longitude, latitude);
        Assertions.assertEquals(longitude, center[0], DEGREE_TOLERANCE, "longitude");
        Assertions.assertEquals(latitude, center[1], DEGREE_TOLERANCE, "latitude");
    }

    @Test
    void projectedCrsOrigin() {
        // EPSG:5186 origin is 127E 38N at false easting 200000 / false northing 600000
        assertCenter(run("5186-false-origin", MODEL, "-c", "5186", "-xOffset", "200000", "-yOffset", "600000"), 127.0, 38.0);
    }

    @Test
    void projectedCrsOriginWithCurvatureCorrection() {
        assertCenter(run("5186-false-origin-cc", MODEL, "-c", "5186", "-xOffset", "200000", "-yOffset", "600000", "-curvatureCorrection"), 127.0, 38.0);
    }

    @Test
    void longitudeLatitude() {
        assertCenter(run("lonlat", MODEL, "-rotateXAxis", "90", "-lon", "127.0", "-lat", "37.0"), 127.0, 37.0);
    }

    @Test
    void longitudeLatitudeWithOffset() {
        // 1 km east and 1 km north of the given point
        double longitude = 127.0 + 1000 / (METERS_PER_DEGREE * Math.cos(Math.toRadians(37.0)));
        double latitude = 37.0 + 1000 / METERS_PER_DEGREE;
        assertCenter(run("lonlat-offset", MODEL, "-rotateXAxis", "90", "-lon", "127.0", "-lat", "37.0", "-xOffset", "1000", "-yOffset", "1000"), longitude, latitude);
    }

    @Test
    void crsWithLongitudeLatitudeIsRejected() {
        // the two placements contradict each other; one must not be silently ignored
        Assertions.assertThrows(RuntimeException.class, () -> run("crs-and-lonlat", MODEL, "-c", "5186", "-lon", "127.0", "-lat", "37.0"));
    }

    @Test
    void geoidRaisesBatchedVector() {
        double ellipsoid = run("shp-ellipsoid", "B06-seoul-yeouido-shp", "-c", "5186").getRootCenter()[2];
        double geoid = run("shp-egm96", "B06-seoul-yeouido-shp", "-c", "5186", "--geoid", "EGM96").getRootCenter()[2];
        // EGM96 undulation around Seoul is about +25 m
        Assertions.assertEquals(25.0, geoid - ellipsoid, 5.0, "geoid height difference");
    }

    @Test
    void geoidRaisesInstances() {
        String instance = MagoTestConfig.getInputPath("sample-tree/billboard-cloud-sample.glb").getAbsolutePath();
        double ellipsoid = run("i3dm-ellipsoid", "I04-forest-shp", "-c", "5179", "-it", "gpkg", "-ot", "i3dm", "-instance", instance).getRootCenter()[2];
        double geoid = run("i3dm-egm96", "I04-forest-shp", "-c", "5179", "-it", "gpkg", "-ot", "i3dm", "-instance", instance, "--geoid", "EGM96").getRootCenter()[2];
        Assertions.assertTrue(geoid - ellipsoid > 15.0, "geoid not applied to instances: " + ellipsoid + " -> " + geoid);
    }

    @Test
    void geoidRaisesPointCloud() {
        double ellipsoid = run("las-ellipsoid", "P00-hwangyonggak-las", "-c", "32652").getRootCenter()[2];
        double geoid = run("las-egm96", "P00-hwangyonggak-las", "-c", "32652", "--geoid", "EGM96").getRootCenter()[2];
        // EGM96 undulation in southern Korea is about +25 m
        Assertions.assertEquals(25.0, geoid - ellipsoid, 5.0, "geoid height difference");
    }
}
