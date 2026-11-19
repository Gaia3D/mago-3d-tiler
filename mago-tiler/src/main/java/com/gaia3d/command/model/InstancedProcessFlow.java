package com.gaia3d.command.model;

import com.gaia3d.basic.types.FormatType;
import com.gaia3d.command.mago.GlobalConstants;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.converter.Converter;
import com.gaia3d.converter.Parametric3DOptions;
import com.gaia3d.converter.assimp.AssimpConverter;
import com.gaia3d.converter.assimp.AssimpConverterOptions;
import com.gaia3d.converter.geojson.GeoJsonInstanceConverter;
import com.gaia3d.converter.geopackage.GeoPackageInstanceConverter;
import com.gaia3d.converter.kml.AttributeReader;
import com.gaia3d.converter.kml.JacksonKmlReader;
import com.gaia3d.converter.loader.FileLoader;
import com.gaia3d.converter.loader.InstancedFileLoader;
import com.gaia3d.converter.loader.InstancedTempGenerator;
import com.gaia3d.converter.shape.ShapeInstanceConverter;
import com.gaia3d.process.TilingPipeline;
import com.gaia3d.process.postprocess.PostProcess;
import com.gaia3d.process.postprocess.instance.Instanced3DModel;
import com.gaia3d.process.postprocess.instance.Instanced3DModelV2;
import com.gaia3d.process.preprocess.*;
import com.gaia3d.process.tileprocess.Pipeline;
import com.gaia3d.process.tileprocess.TilingProcess;
import com.gaia3d.process.tileprocess.tile.ForestInstanceTiler;
import com.gaia3d.process.tileprocess.tile.Instanced3DModelTiler;
import com.gaia3d.terrain.GeoTiffTerrainHeightProvider;
import com.gaia3d.terrain.QuantizedMeshTerrainHeightProvider;
import com.gaia3d.terrain.HeightReference;
import com.gaia3d.terrain.TerrainHeightProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.geotools.coverage.grid.GridCoverage2D;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * InstancedProcessModel
 */
@Slf4j
@RequiredArgsConstructor
public class InstancedProcessFlow implements ProcessFlow {
    private static final String MODEL_NAME = "InstancedProcessFlow";
    private final GlobalOptions globalOptions = GlobalOptions.getInstance();
    private final boolean isForest;

    @Override
    public void run() throws IOException {
        FormatType inputFormat = globalOptions.getInputFormat();
        Converter converter = getConverter(inputFormat);
        AttributeReader kmlReader = getAttributeReader(inputFormat);
        InstancedTempGenerator tempGenerator = new InstancedTempGenerator(kmlReader);
        FileLoader fileLoader = new InstancedFileLoader(converter, kmlReader, tempGenerator);

        TerrainHeightProvider terrainHeightProvider = TerrainHeightProvider.empty();
        if (globalOptions.getTerrainPath() != null) {
            File terrainPath = new File(globalOptions.getTerrainPath());
            if (terrainPath.isFile() && terrainPath.getName().equalsIgnoreCase("layer.json")) {
                terrainHeightProvider = new QuantizedMeshTerrainHeightProvider(terrainPath.toPath());
            } else {
                List<GridCoverage2D> geoTiffs = fileLoader.loadGridCoverages(terrainPath, new ArrayList<>());
                terrainHeightProvider = new GeoTiffTerrainHeightProvider(geoTiffs);
            }
        }
        List<GridCoverage2D> geoidTiffs = new ArrayList<>();
        if (globalOptions.getGeoidPath() != null) {
            File geoidPath = new File(globalOptions.getGeoidPath());
            geoidTiffs = fileLoader.loadGridCoverages(geoidPath, geoidTiffs);
        }

        /* Pre-process */
        List<PreProcess> preProcessors = new ArrayList<>();
        preProcessors.add(new TileInfoGenerator());

        //preProcessors.add(new GaiaScaler());
        preProcessors.add(new GaiaZUpTransformer());
        preProcessors.add(new GaiaRotator());
        preProcessors.add(new GaiaTransformBaker());

        preProcessors.add(new GaiaTexCoordCorrection());
        preProcessors.add(new InstanceTranslation(new HeightReference(terrainHeightProvider, geoidTiffs)));
        preProcessors.add(new GaiaTransformBaker());

        /* Main-process */
        TilingProcess tilingProcess;
        if (isForest) {
            tilingProcess = new ForestInstanceTiler();
        } else {
            tilingProcess = new Instanced3DModelTiler();
        }

        /* Post-process */
        List<PostProcess> postProcessors = new ArrayList<>();
        if ("1.0".equals(globalOptions.getTilesVersion())) {
            postProcessors.add(new Instanced3DModel());
        } else {
            postProcessors.add(new Instanced3DModelV2());
        }

        Pipeline processPipeline = new TilingPipeline(preProcessors, tilingProcess, postProcessors);
        processPipeline.process(fileLoader);
    }

    private AttributeReader getAttributeReader(FormatType formatType) {
        Parametric3DOptions vectorOptions = Parametric3DOptions.builder()
                .attributeFilters(globalOptions.getAttributeFilters())
                .sourceCrs(globalOptions.getSourceCrs())
                .targetCrs(globalOptions.getTargetCrs())
                .heightColumnName(globalOptions.getHeightColumn())
                .altitudeColumnName(globalOptions.getAltitudeColumn())
                .diameterColumnName(globalOptions.getDiameterColumn())
                .scaleColumnName(globalOptions.getScaleColumn())
                .densityColumnName(globalOptions.getDensityColumn())
                .randomHeading(false)
                .headingColumnName(globalOptions.getHeadingColumn())
                .absoluteAltitudeValue(globalOptions.getAbsoluteAltitude())
                .minimumHeightValue(globalOptions.getMinimumHeight())
                .skirtHeight(globalOptions.getSkirtHeight())
                .flipCoordinate(globalOptions.isFlipCoordinate())
                .defaultDensity(GlobalConstants.DEFAULT_DENSITY)
                .defaultDiameter(GlobalConstants.DEFAULT_DIAMETER)
                .defaultHeight(GlobalConstants.DEFAULT_HEIGHT)
                .defaultScale(GlobalConstants.DEFAULT_SCALE)
                .defaultHeading(GlobalConstants.DEFAULT_HEADING)
                .build();

        if (isForest) {
            vectorOptions.setRandomHeading(true);
        }

        AttributeReader reader = null;
        if (formatType == FormatType.SHP) {
            reader = new ShapeInstanceConverter(vectorOptions);
        } else if (formatType == FormatType.GEOJSON) {
            reader = new GeoJsonInstanceConverter(vectorOptions);
        } else if (formatType == FormatType.GEO_PACKAGE) {
            reader = new GeoPackageInstanceConverter(vectorOptions);
        } else {
            reader = new JacksonKmlReader();
        }
        return reader;
    }

    private Converter getConverter(FormatType formatType) {
        AssimpConverterOptions options = AssimpConverterOptions.builder()
                .build();
        options.setSplitByNode(globalOptions.isSplitByNode());
        return new AssimpConverter(options);
    }

    @Override
    public String getModelName() {
        return MODEL_NAME;
    }

    private boolean getYUpAxis(FormatType formatType, boolean isYUpAxis) {
        if (formatType == FormatType.CITYGML || formatType == FormatType.SHP || formatType == FormatType.GEOJSON || formatType == FormatType.GEO_PACKAGE) {
            isYUpAxis = true;
        }
        return isYUpAxis;
    }
}
