package com.gaia3d.process.preprocess;

import com.gaia3d.basic.model.GaiaMesh;
import com.gaia3d.basic.model.GaiaNode;
import com.gaia3d.basic.model.GaiaPrimitive;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.basic.model.GaiaVertex;
import com.gaia3d.basic.types.FormatType;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import org.joml.Vector2d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("default")
class GaiaTexCoordCorrectionTest {

    @Test
    void cityGmlTexCoordsTurnToTheGltfOrigin() {
        // CityGML texture coordinates start at the lower left corner of the image, glTF ones at the upper left
        GaiaVertex vertex = run("buildings.gml", new Vector2d(0.2, 0.3));
        assertEquals(0.2, vertex.getTexcoords().x, 1e-12);
        assertEquals(0.7, vertex.getTexcoords().y, 1e-12);
    }

    @Test
    void assimpFormatsAreTurnedAndUntexturedVerticesAreSkipped() {
        assertTrue(GaiaTexCoordCorrection.isInvertTexCoordsYAxis(FormatType.OBJ));
        assertTrue(GaiaTexCoordCorrection.isInvertTexCoordsYAxis(FormatType.T3MF));
        assertTrue(GaiaTexCoordCorrection.isInvertTexCoordsYAxis(FormatType.CITYGML));
        assertFalse(GaiaTexCoordCorrection.isInvertTexCoordsYAxis(FormatType.SHP));

        GaiaVertex vertex = run("model.obj", null);
        assertEquals(null, vertex.getTexcoords());
    }

    private GaiaVertex run(String fileName, Vector2d texcoords) {
        GaiaVertex vertex = new GaiaVertex();
        vertex.setTexcoords(texcoords);
        GaiaPrimitive primitive = new GaiaPrimitive();
        primitive.getVertices().add(vertex);
        GaiaMesh mesh = new GaiaMesh();
        mesh.getPrimitives().add(primitive);
        GaiaNode node = new GaiaNode();
        node.getMeshes().add(mesh);
        GaiaScene scene = new GaiaScene();
        scene.getNodes().add(node);
        scene.setOriginalPath(Path.of(fileName));

        new GaiaTexCoordCorrection().run(TileInfo.builder().scene(scene).build());
        return vertex;
    }
}
