package com.gaia3d.converter.geoparquet;

import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.basic.temp.GaiaSceneTempGroup;
import com.gaia3d.converter.AttributeFilter;
import com.gaia3d.converter.Parametric3DOptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.io.WKBWriter;
import org.locationtech.proj4j.CRSFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("default")
class GeoParquetConverterTest {
    private static final String GEO_METADATA = "{\"version\":\"1.1.0\",\"primary_column\":\"geometry\",\"columns\":{\"geometry\":{\"encoding\":\"WKB\",\"geometry_types\":[\"Polygon\"],"
            + "\"covering\":{\"bbox\":{\"xmin\":[\"bbox\",\"xmin\"],\"ymin\":[\"bbox\",\"ymin\"],\"xmax\":[\"bbox\",\"xmax\"],\"ymax\":[\"bbox\",\"ymax\"]}}}}}";

    @Test
    void readsEveryPolygonWithItsAttributes(@TempDir Path directory) throws Exception {
        File parquet = writeParquet(directory, true);

        List<GaiaScene> scenes = convert(parquet, directory, options().build());

        assertEquals(3, scenes.size());
        Map<String, String> attributes = attributesOf(scenes, "b1");
        assertEquals("30.0", attributes.get("height"));
        assertEquals("office", attributes.get("class"));
        // a nested column is kept as text, the geometry and the covering column are not attributes
        assertTrue(attributes.get("names").contains("City Hall"));
        assertEquals(Set.of("id", "height", "num_floors", "class", "names"), attributes.keySet());
    }

    @Test
    void extrudesToTheHeightColumn(@TempDir Path directory) throws Exception {
        File parquet = writeParquet(directory, true);

        List<GaiaScene> scenes = convert(parquet, directory, options().build());

        // b1 has a height of 30 m; b3 has none and gets the minimum height
        assertEquals(30.0d, heightOf(scenes, "b1"), 0.01d);
        assertEquals(6.0d, heightOf(scenes, "b3"), 0.01d);
    }

    @Test
    void boundingBoxKeepsTheFeaturesWhoseCenterIsInside(@TempDir Path directory) throws Exception {
        File parquet = writeParquet(directory, true);

        List<GaiaScene> west = convert(parquet, directory, options().boundingBox(new double[]{126.0, 37.0, 127.0, 38.0}).build());
        List<GaiaScene> middle = convert(parquet, directory, options().boundingBox(new double[]{127.0, 37.0, 128.0, 38.0}).build());
        List<GaiaScene> east = convert(parquet, directory, options().boundingBox(new double[]{128.0, 37.0, 129.0, 38.0}).build());

        // b2 straddles 127.0 with its center east of it: it belongs to the middle box only
        assertEquals(List.of("b1"), idsOf(west));
        assertEquals(List.of("b2"), idsOf(middle));
        assertEquals(List.of("b3"), idsOf(east));
    }

    @Test
    void boundingBoxWorksWithoutACoveringColumn(@TempDir Path directory) throws Exception {
        File parquet = writeParquet(directory, false);

        List<GaiaScene> middle = convert(parquet, directory, options().boundingBox(new double[]{127.0, 37.0, 128.0, 38.0}).build());

        assertEquals(List.of("b2"), idsOf(middle));
    }

    @Test
    void attributeColumnsLimitTheAttributesNotTheHeight(@TempDir Path directory) throws Exception {
        File parquet = writeParquet(directory, true);

        List<GaiaScene> scenes = convert(parquet, directory, options().attributeColumns(List.of("id", "class")).build());

        assertEquals(Set.of("id", "class"), attributesOf(scenes, "b1").keySet());
        assertEquals(30.0d, heightOf(scenes, "b1"), 0.01d);
    }

    @Test
    void attributeFilterReadsItsColumn(@TempDir Path directory) throws Exception {
        File parquet = writeParquet(directory, true);

        List<GaiaScene> scenes = convert(parquet, directory, options().attributeColumns(List.of("id")).attributeFilters(List.of(new AttributeFilter("class", "house"))).build());

        assertEquals(List.of("b2"), idsOf(scenes));
    }

    private static Parametric3DOptions.Parametric3DOptionsBuilder options() {
        return Parametric3DOptions.builder()
                .sourceCrs(new CRSFactory().createFromName("EPSG:3857"))
                .heightColumnName("height")
                .altitudeColumnName("altitude")
                .minimumHeightValue(6.0d)
                .skirtHeight(0.0d);
    }

    private static List<GaiaScene> convert(File parquet, Path directory, Parametric3DOptions options) throws Exception {
        Path temp = Files.createTempDirectory(directory, "temp");
        GeoParquetConverter converter = new GeoParquetConverter(options);
        List<GaiaScene> scenes = new ArrayList<>();
        for (GaiaSceneTempGroup group : converter.convertTemp(parquet, temp.toFile())) {
            scenes.addAll(converter.load(group.getTempFile()));
        }
        // the file says longitude/latitude: the default CRS of the options is not used
        assertEquals("EPSG:4326", options.getSourceCrs().getName());
        return scenes;
    }

    private static List<String> idsOf(List<GaiaScene> scenes) {
        return scenes.stream().map(scene -> scene.getAttribute().getAttributes().get("id")).sorted().toList();
    }

    private static Map<String, String> attributesOf(List<GaiaScene> scenes, String id) {
        return scenes.stream().map(scene -> scene.getAttribute().getAttributes()).filter(attributes -> id.equals(attributes.get("id"))).findFirst().orElseThrow();
    }

    private static double heightOf(List<GaiaScene> scenes, String id) {
        GaiaScene scene = scenes.stream().filter(candidate -> id.equals(candidate.getAttribute().getAttributes().get("id"))).findFirst().orElseThrow();
        var boundingBox = scene.updateBoundingBox();
        return boundingBox.getMaxZ() - boundingBox.getMinZ();
    }

    private static String square(double minX, double minY, double size) {
        Polygon polygon = new GeometryFactory().createPolygon(new Coordinate[]{
                new Coordinate(minX, minY), new Coordinate(minX + size, minY), new Coordinate(minX + size, minY + size), new Coordinate(minX, minY + size), new Coordinate(minX, minY)});
        return WKBWriter.toHex(new WKBWriter().write(polygon));
    }

    /**
     * Three square footprints in longitude/latitude: b1 west of 127, b2 over 127 with its center east of it, b3 east of 128.
     */
    private static File writeParquet(Path directory, boolean covering) throws Exception {
        File parquet = directory.resolve(covering ? "buildings.parquet" : "buildings-plain.parquet").toFile();
        String rows = row("b1", "30.0", "8", "office", "City Hall", 126.5, 37.5, 0.0004)
                + " UNION ALL " + row("b2", "12.5", "NULL", "house", "Home", 126.9999, 37.5, 0.0004)
                + " UNION ALL " + row("b3", "NULL", "NULL", "NULL", "Shed", 128.5, 37.5, 0.0004);
        String columns = covering ? "*" : "* EXCLUDE (bbox)";
        try (Connection connection = DriverManager.getConnection("jdbc:duckdb:"); Statement statement = connection.createStatement()) {
            statement.execute("COPY (SELECT " + columns + " FROM (" + rows + ")) TO '" + parquet.getAbsolutePath().replace('\\', '/')
                    + "' (FORMAT PARQUET, KV_METADATA {geo: '" + GEO_METADATA.replace(covering ? "\u0000" : ",\"covering\":{\"bbox\":{\"xmin\":[\"bbox\",\"xmin\"],\"ymin\":[\"bbox\",\"ymin\"],\"xmax\":[\"bbox\",\"xmax\"],\"ymax\":[\"bbox\",\"ymax\"]}}", "") + "'})");
        }
        return parquet;
    }

    private static String row(String id, String height, String floors, String type, String name, double minX, double minY, double size) {
        return "SELECT '" + id + "' AS id, CAST(" + height + " AS DOUBLE) AS height, CAST(" + floors + " AS INTEGER) AS num_floors, CAST(" + ("NULL".equals(type) ? "NULL" : "'" + type + "'") + " AS VARCHAR) AS \"class\", "
                + "{'primary': '" + name + "'} AS names, "
                + "{'xmin': " + minX + "::FLOAT, 'xmax': " + (minX + size) + "::FLOAT, 'ymin': " + minY + "::FLOAT, 'ymax': " + (minY + size) + "::FLOAT} AS bbox, "
                + "unhex('" + square(minX, minY, size) + "') AS geometry";
    }
}
