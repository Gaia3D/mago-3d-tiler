package com.gaia3d.process.preprocess;

import com.gaia3d.basic.model.GaiaNode;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("default")
class GaiaZUpTransformerTest {
    private boolean originalParametric;

    @BeforeEach
    void disableParametricMode() {
        GlobalOptions globalOptions = GlobalOptions.getInstance();
        originalParametric = globalOptions.isParametric();
        globalOptions.setParametric(false);
    }

    @AfterEach
    void restoreParametricMode() {
        GlobalOptions.getInstance().setParametric(originalParametric);
    }

    @Test
    void preservesGltfNodeTransformBecauseTheFormatDefinesYUp() {
        GaiaScene scene = sceneWithXRotation(90.0, "model.glb");
        Matrix4d originalTransform = new Matrix4d(scene.getNodes().getFirst().getTransformMatrix());
        TileInfo tileInfo = TileInfo.builder().scene(scene).build();

        new GaiaZUpTransformer().run(tileInfo);

        assertEquals(originalTransform, scene.getNodes().getFirst().getTransformMatrix());
    }

    @Test
    void stillAutoDetectsFormatsWithoutAnExplicitUpAxis() {
        GaiaScene scene = sceneWithXRotation(90.0, "model.obj");
        Matrix4d expectedTransform = new Matrix4d(scene.getNodes().getFirst().getTransformMatrix())
                .rotateX(Math.toRadians(90.0));
        TileInfo tileInfo = TileInfo.builder().scene(scene).build();

        new GaiaZUpTransformer().run(tileInfo);

        assertTrue(expectedTransform.equals(scene.getNodes().getFirst().getTransformMatrix(), 1e-12));
    }

    @Test
    void instanceGltfTurnsZUpAndBackWithItsTranslation() {
        // a glTF instance model is Y-up: its +Y and its root translation become +Z inside the tiler
        GaiaScene scene = sceneWithXRotation(0.0, "model.glb");
        scene.getNodes().getFirst().getTransformMatrix().translate(1.0, 2.0, 3.0);
        Matrix4d originalTransform = new Matrix4d(scene.getNodes().getFirst().getTransformMatrix());
        TileInfo tileInfo = TileInfo.builder().scene(scene).build();

        new GaiaZUpTransformer(true).run(tileInfo);

        Matrix4d zUp = scene.getNodes().getFirst().getTransformMatrix();
        assertTrue(new Vector3d(1.0, -3.0, 2.0).equals(zUp.getTranslation(new Vector3d()), 1e-12));
        assertTrue(new Vector3d(0.0, 0.0, 1.0).equals(zUp.transformDirection(new Vector3d(0.0, 1.0, 0.0)), 1e-12));

        GaiaZUpTransformer.toGltfYUp(scene);
        assertTrue(originalTransform.equals(scene.getNodes().getFirst().getTransformMatrix(), 1e-12));
    }

    private GaiaScene sceneWithXRotation(double degrees, String fileName) {
        GaiaScene scene = new GaiaScene();
        GaiaNode rootNode = new GaiaNode();
        rootNode.setTransformMatrix(new Matrix4d().rotateX(Math.toRadians(degrees)));
        scene.getNodes().add(rootNode);
        scene.setOriginalPath(Path.of(fileName));
        return scene;
    }
}
