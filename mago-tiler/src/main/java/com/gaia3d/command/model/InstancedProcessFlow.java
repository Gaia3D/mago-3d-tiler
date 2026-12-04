package com.gaia3d.command.model;

import com.gaia3d.basic.types.FormatType;
import com.gaia3d.command.mago.GlobalConstants;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.command.mago.ProcessOptions;
import com.gaia3d.converter.Converter;
import com.gaia3d.converter.Parametric3DOptions;
import com.gaia3d.converter.assimp.AssimpConverter;
import com.gaia3d.converter.assimp.AssimpConverterOptions;
import com.gaia3d.converter.geojson.GeoJsonInstanceConverter;
import com.gaia3d.converter.geopackage.GeoPackageInstanceConverter;
import com.gaia3d.converter.kml.AttributeReader;
import com.gaia3d.converter.kml.KmlReader;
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
import com.gaia3d.process.tileprocess.tile.Instanced3DModelTiler;
import com.gaia3d.terrain.HeightReference;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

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

        HeightReference heightReference = HeightReference.load(globalOptions, fileLoader);

        /* Pre-process */
        List<PreProcess> preProcessors = new ArrayList<>();
        // every instance shares one model, so the model is prepared once and only the placement runs per instance;
        // the model is made Z-up whatever its format (glTF included) and turned back to glTF Y-up when it is written
        preProcessors.add(new SharedScenePreProcess(List.of(
                new TileInfoGenerator(),
                new GaiaZUpTransformer(true),
                new GaiaRotator(),
                new GaiaTransformBaker(),
                new GaiaTexCoordCorrection())));
        preProcessors.add(new InstanceTranslation(heightReference));

        /* Main-process */
        TilingProcess tilingProcess = new Instanced3DModelTiler(isForest);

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
                .forceCrs(globalOptions.isForceCrs())
                .overrideAltitude(globalOptions.getCommandLine() != null && globalOptions.getCommandLine().hasOption(ProcessOptions.ABSOLUTE_ALTITUDE.getLongName()))
                .defaultDensity(GlobalConstants.DEFAULT_DENSITY)
                .defaultDiameter(GlobalConstants.DEFAULT_DIAMETER)
                .defaultHeight(GlobalConstants.DEFAULT_HEIGHT)
                .defaultScale(GlobalConstants.DEFAULT_SCALE)
                .defaultHeading(GlobalConstants.DEFAULT_HEADING)
                .threadCount(globalOptions.getMultiThreadCount())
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
            reader = new KmlReader();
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
}
