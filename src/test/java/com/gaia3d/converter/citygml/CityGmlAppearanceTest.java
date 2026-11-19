package com.gaia3d.converter.citygml;

import com.gaia3d.basic.model.*;
import com.gaia3d.basic.types.TextureType;
import com.gaia3d.converter.Parametric3DOptions;
import org.joml.Vector3d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.locationtech.proj4j.CRSFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class CityGmlAppearanceTest {
    private static final double X = 456000.0;
    private static final double Y = 5427000.0;

    /**
     * A wall with a window hole, textured over its full extent, and a roof with an X3D material.
     */
    private static final String CITYGML = """
            <?xml version="1.0" encoding="UTF-8"?>
            <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0" xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                xmlns:app="http://www.opengis.net/citygml/appearance/2.0" xmlns:gml="http://www.opengis.net/gml">
              <core:cityObjectMember>
                <bldg:Building gml:id="B1">
                  <app:appearance>
                    <app:Appearance>
                      <app:theme>rgbTexture</app:theme>
                      <app:surfaceDataMember>
                        <app:ParameterizedTexture>
                          <app:imageURI>tex/wall.png</app:imageURI>
                          <app:target uri="#P1">
                            <app:TexCoordList>
                              <app:textureCoordinates ring="#P1_ext">0 0 1 0 1 1 0 1 0 0</app:textureCoordinates>
                              <app:textureCoordinates ring="#P1_int">0.25 0.25 0.25 0.75 0.75 0.75 0.75 0.25 0.25 0.25</app:textureCoordinates>
                            </app:TexCoordList>
                          </app:target>
                        </app:ParameterizedTexture>
                      </app:surfaceDataMember>
                      <app:surfaceDataMember>
                        <app:X3DMaterial>
                          <app:diffuseColor>1 0 0</app:diffuseColor>
                          <app:target>#P2</app:target>
                        </app:X3DMaterial>
                      </app:surfaceDataMember>
                    </app:Appearance>
                  </app:appearance>
                  <bldg:lod2MultiSurface>
                    <gml:MultiSurface>
                      <gml:surfaceMember>
                        <gml:Polygon gml:id="P1">
                          <gml:exterior><gml:LinearRing gml:id="P1_ext"><gml:posList srsDimension="3">%s</gml:posList></gml:LinearRing></gml:exterior>
                          <gml:interior><gml:LinearRing gml:id="P1_int"><gml:posList srsDimension="3">%s</gml:posList></gml:LinearRing></gml:interior>
                        </gml:Polygon>
                      </gml:surfaceMember>
                      <gml:surfaceMember>
                        <gml:Polygon gml:id="P2">
                          <gml:exterior><gml:LinearRing gml:id="P2_ext"><gml:posList srsDimension="3">%s</gml:posList></gml:LinearRing></gml:exterior>
                        </gml:Polygon>
                      </gml:surfaceMember>
                    </gml:MultiSurface>
                  </bldg:lod2MultiSurface>
                </bldg:Building>
              </core:cityObjectMember>
            </core:CityModel>
            """;

    private static String posList(double[][] points) {
        StringBuilder builder = new StringBuilder();
        for (double[] point : points) {
            builder.append(X + point[0]).append(' ').append(Y + point[1]).append(' ').append(point[2]).append(' ');
        }
        return builder.toString().trim();
    }

    private static File writeSample(Path folder, boolean withImage) throws IOException {
        String wall = posList(new double[][]{{0, 0, 0}, {10, 0, 0}, {10, 0, 10}, {0, 0, 10}, {0, 0, 0}});
        String window = posList(new double[][]{{2.5, 0, 2.5}, {2.5, 0, 7.5}, {7.5, 0, 7.5}, {7.5, 0, 2.5}, {2.5, 0, 2.5}});
        String roof = posList(new double[][]{{0, 0, 10}, {10, 0, 10}, {10, 10, 10}, {0, 10, 10}, {0, 0, 10}});
        File file = folder.resolve("building.gml").toFile();
        Files.writeString(file.toPath(), CITYGML.formatted(wall, window, roof), StandardCharsets.UTF_8);
        if (withImage) {
            Files.createDirectories(folder.resolve("tex"));
            ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", folder.resolve("tex/wall.png").toFile());
        }
        return file;
    }

    private static List<GaiaScene> load(File file) {
        Parametric3DOptions options = Parametric3DOptions.builder().sourceCrs(new CRSFactory().createFromName("EPSG:25832")).build();
        return new CityGmlConverter(options).load(file);
    }

    private static List<GaiaPrimitive> primitives(GaiaScene scene) {
        List<GaiaPrimitive> primitives = new ArrayList<>();
        for (GaiaNode node : scene.getNodes().get(0).getChildren()) {
            for (GaiaMesh mesh : node.getMeshes()) {
                primitives.addAll(mesh.getPrimitives());
            }
        }
        return primitives;
    }

    @Test
    void texturedAndColoredSurfaces(@TempDir Path folder) throws IOException {
        List<GaiaScene> scenes = load(writeSample(folder, true));
        assertEquals(1, scenes.size());
        GaiaScene scene = scenes.get(0);
        List<GaiaPrimitive> primitives = primitives(scene);
        assertEquals(2, primitives.size());

        GaiaPrimitive wall = null;
        GaiaPrimitive roof = null;
        for (GaiaPrimitive primitive : primitives) {
            GaiaMaterial material = scene.getMaterials().get(primitive.getMaterialIndex());
            if (!material.getTextures().get(TextureType.DIFFUSE).isEmpty()) {
                wall = primitive;
                assertEquals("tex/wall.png", material.getTextures().get(TextureType.DIFFUSE).get(0).getPath().replace('\\', '/'));
            } else {
                roof = primitive;
                assertEquals(1.0, material.getDiffuseColor().x, 1e-9);
                assertEquals(0.0, material.getDiffuseColor().y, 1e-9);
            }
        }
        assertNotNull(wall, "textured wall");
        assertNotNull(roof, "colored roof");

        // the wall faces south in the local east-north-up frame: u follows east, v follows up
        double minX = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        for (GaiaVertex vertex : wall.getVertices()) {
            minX = Math.min(minX, vertex.getPosition().x);
            minZ = Math.min(minZ, vertex.getPosition().z);
        }
        assertEquals(8, wall.getVertices().size());
        for (GaiaVertex vertex : wall.getVertices()) {
            Vector3d position = vertex.getPosition();
            assertNotNull(vertex.getTexcoords());
            assertEquals((position.x - minX) / 10.0, vertex.getTexcoords().x, 1e-3, "u at " + position);
            assertEquals((position.z - minZ) / 10.0, vertex.getTexcoords().y, 1e-3, "v at " + position);
        }
    }

    @Test
    void missingImageKeepsTheClassificationMaterial(@TempDir Path folder) throws IOException {
        GaiaScene scene = load(writeSample(folder, false)).get(0);
        for (GaiaPrimitive primitive : primitives(scene)) {
            GaiaMaterial material = scene.getMaterials().get(primitive.getMaterialIndex());
            assertTrue(material.getTextures().get(TextureType.DIFFUSE).isEmpty(), "no texture without the image");
        }
    }
}
