package com.gaia3d.converter.geojson;

import com.gaia3d.converter.FileCrs;
import com.gaia3d.converter.AttributeFilter;
import com.gaia3d.converter.Parametric3DOptions;
import com.gaia3d.converter.kml.AttributeReader;
import com.gaia3d.converter.kml.InstanceFill;
import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.util.GlobeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.geotools.api.feature.simple.SimpleFeature;
import org.geotools.data.simple.SimpleFeatureCollection;
import org.geotools.feature.FeatureIterator;
import org.geotools.geojson.feature.FeatureJSON;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.proj4j.CRSFactory;
import org.locationtech.proj4j.CoordinateReferenceSystem;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * KmlReader is a class that reads kml files.
 * It reads kml files and returns the information of the kml file.
 */
@Slf4j
@RequiredArgsConstructor
public class GeoJsonInstanceConverter implements AttributeReader {

    private final Parametric3DOptions parametricOptions;
    private FileCrs fileCrs;

    //read kml file
    @Override
    public TileTransformInfo read(File file) {
        log.error("GeojsonPointReader read method is not implemented yet.");
        return null;
    }

    @Override
    public List<TileTransformInfo> readAll(File file) {
        List<TileTransformInfo> result = new ArrayList<>();
        readEach(file, result::add);
        return result;
    }

    @Override
    public void readEach(File file, Consumer<TileTransformInfo> consumer) {
        List<AttributeFilter> attributeFilters = parametricOptions.getAttributeFilters();
        String altitudeColumnName = parametricOptions.getAltitudeColumnName();
        String headingColumnName = parametricOptions.getHeadingColumnName();
        String scaleColumnName = parametricOptions.getScaleColumnName();
        String densityColumnName = parametricOptions.getDensityColumnName();

        try (BufferedInputStream bufferedInputStream = new BufferedInputStream(Files.newInputStream(file.toPath()))) {
            FeatureJSON geojson = new FeatureJSON();
            log.info("[Load] Reading GeoJSON file : {}", file.getAbsolutePath());
            SimpleFeatureCollection featureCollection = (SimpleFeatureCollection) geojson.readFeatureCollection(bufferedInputStream);
            log.info("[Load] Reading GeoJSON file : {} done", file.getAbsolutePath());

            var coordinateReferenceSystem = featureCollection.getSchema().getCoordinateReferenceSystem();
            fileCrs().apply(coordinateReferenceSystem);

            int totalFeaturesCount = featureCollection.size();
            int featureIndex = 0;

            try (FeatureIterator<SimpleFeature> iterator = featureCollection.features();
                 InstanceFill fill = new InstanceFill(parametricOptions.getSourceCrs(), parametricOptions.getThreadCount(), consumer)) {
                while (iterator.hasNext()) {
                    featureIndex++;
                    if (featureIndex % 10000 == 0 || featureIndex == totalFeaturesCount) {
                        log.info(" - Processing feature {}/{} ({} instances)", featureIndex, totalFeaturesCount, fill.getCount());
                    }

                    SimpleFeature feature = iterator.next();
                    Geometry geom = (Geometry) feature.getDefaultGeometry();

                    double heading = getNumberAttribute(feature, headingColumnName, Double.NaN);
                    boolean randomHeading = Double.isNaN(heading) && parametricOptions.isRandomHeading();
                    if (Double.isNaN(heading)) {
                        heading = parametricOptions.getDefaultHeading();
                    }
                    double altitude = parametricOptions.isOverrideAltitude() ? parametricOptions.getAbsoluteAltitudeValue()
                            : getNumberAttribute(feature, altitudeColumnName, parametricOptions.getAbsoluteAltitudeValue());
                    double scale = getPositiveNumberAttribute(feature, scaleColumnName, parametricOptions.getDefaultScale());
                    double density = getNumberAttribute(feature, densityColumnName, parametricOptions.getDefaultDensity());

                    if (!AttributeFilter.accepts(attributeFilters, feature)) {
                        continue;
                    }

                    if (geom == null) {
                        continue;
                    }
                    if (parametricOptions.isFlipCoordinate()) {
                        geom = flipCoordinates(geom);
                    }

                    Map<String, String> attributes = extractAttributes(feature);
                    fill.add("I3dmFromGeojson", geom, density, scale, altitude, heading, randomHeading, attributes);
                }
            }
        } catch (IOException e) {
            log.error("[ERROR] :", e);
            throw new RuntimeException(e);
        }
    }

    private double getNumberAttribute(SimpleFeature feature, String column, double defaultValue) {
        return AttributeReader.parseNumber(AttributeFilter.attributeOf(feature, column), defaultValue);
    }

    private double getPositiveNumberAttribute(SimpleFeature feature, String column, double defaultValue) {
        return AttributeReader.positiveOrDefault(getNumberAttribute(feature, column, defaultValue), defaultValue);
    }

    private synchronized FileCrs fileCrs() {
        if (fileCrs == null) {
            fileCrs = new FileCrs(parametricOptions);
        }
        return fileCrs;
    }
}
