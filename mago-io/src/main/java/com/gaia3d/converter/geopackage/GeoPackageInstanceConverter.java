package com.gaia3d.converter.geopackage;

import com.gaia3d.converter.FileCrs;
import com.gaia3d.converter.AttributeFilter;
import com.gaia3d.converter.Parametric3DOptions;
import com.gaia3d.converter.kml.AttributeReader;
import com.gaia3d.converter.kml.InstanceFill;
import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.util.GlobeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.geotools.api.data.*;
import org.geotools.api.feature.simple.SimpleFeature;
import org.geotools.api.filter.Filter;
import org.geotools.api.filter.FilterFactory;
import org.geotools.api.referencing.FactoryException;
import org.geotools.api.referencing.operation.TransformException;
import org.geotools.factory.CommonFactoryFinder;
import org.geotools.geometry.jts.ReferencedEnvelope;
import org.geotools.geopkg.FeatureEntry;
import org.geotools.geopkg.GeoPackage;
import org.geotools.referencing.CRS;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.proj4j.CRSFactory;
import org.locationtech.proj4j.CoordinateReferenceSystem;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;

/**
 * KmlReader is a class that reads kml files.
 * It reads kml files and returns the information of the kml file.
 */
@Slf4j
@RequiredArgsConstructor
public class GeoPackageInstanceConverter implements AttributeReader {

    private final Parametric3DOptions parametricOptions;
    private FileCrs fileCrs;

    @Override
    public TileTransformInfo read(File file) {
        log.error("ShapePointReader read method is not implemented yet.");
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
        String heightColumnName = parametricOptions.getHeightColumnName();
        String scaleColumnName = parametricOptions.getScaleColumnName();
        String densityColumnName = parametricOptions.getDensityColumnName();

        try (GeoPackage geoPackage = new GeoPackage(file)) {
            List<FeatureEntry> features = geoPackage.features();
            for (FeatureEntry featureEntry : features) {
                org.geotools.api.referencing.crs.CoordinateReferenceSystem coordinateReferenceSystem = featureEntry.getBounds() != null
                        ? featureEntry.getBounds().getCoordinateReferenceSystem()
                        : null;
                fileCrs().apply(coordinateReferenceSystem);

                Filter filter;
                Transaction transaction = Transaction.AUTO_COMMIT;

                Map<String, Object> params = new HashMap<>();
                params.put("dbtype", "geopkg");
                params.put("database", file.getAbsolutePath());
                DataStore dataStore = DataStoreFinder.getDataStore(params);
                try {
                    SimpleFeatureSource featureSource = dataStore.getFeatureSource(featureEntry.getTableName());

                    long totalFeaturesCount;
                    boolean hasEnvelope = false;
                    if (hasEnvelope) {
                        double minX = 128.4546;
                        double minY = 37.3259;
                        double maxX = 128.5076;
                        double maxY = 37.3792;
                        org.geotools.api.referencing.crs.CoordinateReferenceSystem queryCrs = null;
                        org.geotools.api.referencing.crs.CoordinateReferenceSystem dataCrs = featureEntry.getBounds().getCoordinateReferenceSystem();
                        try {
                            queryCrs = CRS.decode("EPSG:4326", true);
                        } catch (FactoryException e) {
                            throw new RuntimeException(e);
                        }
                        ReferencedEnvelope queryEnv = new ReferencedEnvelope(minX, maxX, minY, maxY, queryCrs);

                        ReferencedEnvelope dataEnv;
                        try {
                            dataEnv = queryEnv.transform(dataCrs, true);
                        } catch (TransformException | FactoryException e) {
                            log.error("Error transforming envelope:", e);
                            throw new RuntimeException(e);
                        }
                        FilterFactory ff = CommonFactoryFinder.getFilterFactory();
                        String geomField = featureSource.getFeatures().getSchema().getGeometryDescriptor().getLocalName();
                        filter = ff.bbox(ff.property(geomField), dataEnv);
                    } else {
                        filter = Filter.INCLUDE;
                    }
                    totalFeaturesCount = featureSource.getCount(new Query(featureEntry.getTableName(), filter));
                    log.info(" - Total Features Count: {}", totalFeaturesCount);

                    long featureIndex = 0;
                    try (SimpleFeatureReader simpleFeatureReader = geoPackage.reader(featureEntry, filter, transaction);
                         InstanceFill fill = new InstanceFill(parametricOptions.getSourceCrs(), parametricOptions.getThreadCount(), consumer)) {
                        while (simpleFeatureReader.hasNext()) {
                            featureIndex++;
                            if (featureIndex % 10000 == 0 || featureIndex == totalFeaturesCount) {
                                log.info(" - Processing feature {}/{} ({} instances)", featureIndex, totalFeaturesCount, fill.getCount());
                            }

                            SimpleFeature feature = simpleFeatureReader.next();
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
                            fill.add("i3dm", geom, density, scale, altitude, heading, randomHeading, attributes);
                        }
                    }
                } finally {
                    if (dataStore != null) {
                        dataStore.dispose();
                    }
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
