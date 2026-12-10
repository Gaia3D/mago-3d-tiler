package com.gaia3d.converter.shape;

import com.gaia3d.converter.AttributeFilter;
import com.gaia3d.converter.Parametric3DOptions;
import com.gaia3d.converter.kml.TileTransformInfo;
import org.geotools.api.data.SimpleFeatureStore;
import org.geotools.api.data.Transaction;
import org.geotools.api.feature.simple.SimpleFeature;
import org.geotools.api.feature.simple.SimpleFeatureType;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.geotools.data.DefaultTransaction;
import org.geotools.data.collection.ListFeatureCollection;
import org.geotools.data.shapefile.ShapefileDataStore;
import org.geotools.feature.simple.SimpleFeatureBuilder;
import org.geotools.feature.simple.SimpleFeatureTypeBuilder;
import org.geotools.referencing.CRS;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.proj4j.CRSFactory;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class ShapeInputTest {
    private static final GeometryFactory FACTORY = new GeometryFactory();
    private static final Charset CP949 = Charset.forName("MS949");

    @TempDir
    File tempDir;

    @Test
    void upperCaseShapefileWithoutCpgReadsKoreanAttributes() throws Exception {
        File shp = writeShapefile(new File(tempDir, "a"), "forest", CRS.decode("EPSG:5186"), CP949,
                square(200000, 500000, 20), "소나무", "");
        File upper = upperCase(shp);
        assertEquals(CP949, new ShapeEncodingFix().detectCharset(upper));

        List<TileTransformInfo> instances = new ShapeInstanceConverter(options()).readAll(upper);
        assertFalse(instances.isEmpty());
        assertEquals("소나무", instances.getFirst().getProperties().get("KIND"));
    }

    @Test
    void cpgValuesInAnyCaseAndUtf8Dbf() throws Exception {
        File shp = writeShapefile(new File(tempDir, "b"), "forest", CRS.decode("EPSG:5186"), StandardCharsets.UTF_8,
                square(200000, 500000, 20), "소나무", "1");
        assertEquals(StandardCharsets.UTF_8, new ShapeEncodingFix().detectCharset(shp));
        Files.writeString(new File(shp.getParentFile(), "forest.cpg").toPath(), "﻿cp949 \r\n");
        assertEquals(CP949, new ShapeEncodingFix().detectCharset(shp));
    }

    @Test
    void eachFileUsesItsOwnPrj() throws Exception {
        // the same place in EPSG:5186 and in longitude/latitude: the second file must not take the CRS of the first
        File tm = writeShapefile(new File(tempDir, "tm"), "tm", CRS.decode("EPSG:5186"), StandardCharsets.UTF_8,
                square(200000, 500000, 20), "a", "");
        File lonLat = writeShapefile(new File(tempDir, "ll"), "ll", CRS.decode("EPSG:4326", true), StandardCharsets.UTF_8,
                square(127.0, 37.0, 0.0002), "b", "");
        ShapeInstanceConverter converter = new ShapeInstanceConverter(options());
        TileTransformInfo first = converter.readAll(tm).getFirst();
        TileTransformInfo second = converter.readAll(lonLat).getFirst();
        assertEquals(127.0, first.getPosition().x, 0.01);
        assertEquals(37.0, second.getPosition().y, 0.01);
        assertEquals(127.0, second.getPosition().x, 0.01);
    }

    @Test
    void blankAltitudeAndNumericFilter() throws Exception {
        File shp = writeShapefile(new File(tempDir, "c"), "forest", CRS.decode("EPSG:5186"), StandardCharsets.UTF_8,
                square(200000, 500000, 20), "a", " ");
        Parametric3DOptions options = options();
        options.setAttributeFilters(List.of(new AttributeFilter("code", "3")));
        List<TileTransformInfo> instances = new ShapeInstanceConverter(options).readAll(shp);
        assertFalse(instances.isEmpty());
        assertEquals(0.0, instances.getFirst().getPosition().z);

        options.setAttributeFilters(List.of(new AttributeFilter("CODE", "4")));
        assertTrue(new ShapeInstanceConverter(options).readAll(shp).isEmpty());
    }

    private static Parametric3DOptions options() {
        return Parametric3DOptions.builder()
                .attributeFilters(List.of())
                .sourceCrs(new CRSFactory().createFromName("EPSG:3857"))
                .altitudeColumnName("altitude")
                .headingColumnName("heading")
                .scaleColumnName("scale")
                .densityColumnName("density")
                .defaultScale(5.0)
                .defaultDensity(1.0)
                .build();
    }

    private static Polygon square(double x, double y, double size) {
        return FACTORY.createPolygon(new Coordinate[]{new Coordinate(x, y), new Coordinate(x + size, y),
                new Coordinate(x + size, y + size), new Coordinate(x, y + size), new Coordinate(x, y)});
    }

    private static File writeShapefile(File dir, String name, CoordinateReferenceSystem crs, Charset charset, Polygon polygon, String kind, String altitude) throws Exception {
        assertTrue(dir.mkdirs());
        File shp = new File(dir, name + ".shp");
        SimpleFeatureTypeBuilder typeBuilder = new SimpleFeatureTypeBuilder();
        typeBuilder.setName(name);
        typeBuilder.setCRS(crs);
        typeBuilder.add("the_geom", Polygon.class);
        typeBuilder.length(20).add("KIND", String.class);
        typeBuilder.length(10).add("altitude", String.class);
        typeBuilder.add("code", Double.class);
        SimpleFeatureType type = typeBuilder.buildFeatureType();

        ShapefileDataStore store = new ShapefileDataStore(shp.toURI().toURL());
        store.setCharset(charset);
        store.createSchema(type);
        SimpleFeature feature = SimpleFeatureBuilder.build(type, new Object[]{polygon, kind, altitude, 3.0}, "f1");
        try (Transaction transaction = new DefaultTransaction()) {
            SimpleFeatureStore featureStore = (SimpleFeatureStore) store.getFeatureSource(name);
            featureStore.setTransaction(transaction);
            featureStore.addFeatures(new ListFeatureCollection(type, List.of(feature)));
            transaction.commit();
        }
        store.dispose();
        Files.deleteIfExists(new File(dir, name + ".cpg").toPath());
        return shp;
    }

    private static File upperCase(File shp) throws Exception {
        File dir = shp.getParentFile();
        String base = shp.getName().substring(0, shp.getName().length() - 4);
        for (File file : dir.listFiles()) {
            String extension = file.getName().substring(file.getName().lastIndexOf('.') + 1);
            File target = new File(dir, base.toUpperCase(Locale.ROOT) + "." + extension.toUpperCase(Locale.ROOT));
            File step = new File(dir, file.getName() + ".tmp");
            assertTrue(file.renameTo(step));
            assertTrue(step.renameTo(target));
        }
        return new File(dir, base.toUpperCase(Locale.ROOT) + ".SHP");
    }
}
