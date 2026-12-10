package com.gaia3d.converter.assimp.validation;

import com.gaia3d.basic.model.GaiaMaterial;
import com.gaia3d.basic.model.GaiaScene;
import com.gaia3d.basic.model.GaiaTexture;
import com.gaia3d.basic.types.TextureType;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@Tag("default")
class GaiaSceneRepairTextureTest {
    @TempDir
    Path tempDir;

    @Test
    void findsATextureWrittenWithWindowsSeparatorsAndAnotherCase() throws Exception {
        Path directory = caseSensitiveDirectory();
        Files.writeString(directory.resolve("wall.jpg"), "wall");
        File model = directory.resolve("model.obj").toFile();

        GaiaTexture texture = new GaiaTexture();
        texture.setType(TextureType.DIFFUSE);
        texture.setParentPath(directory.resolve("missing").toString());
        texture.setPath("C:\\export\\Textures\\Wall.JPG");
        GaiaMaterial material = new GaiaMaterial();
        material.getTextures().put(TextureType.DIFFUSE, new ArrayList<>(List.of(texture)));
        GaiaScene scene = new GaiaScene();
        scene.setMaterials(new ArrayList<>(List.of(material)));

        GaiaSceneValidationReport report = new GaiaSceneValidationReport(model);
        report.setMissingExternalResourceCount(1);
        new GaiaSceneRepair().repair(report, new ArrayList<>(List.of(scene)));

        List<GaiaTexture> textures = material.getTextures().get(TextureType.DIFFUSE);
        assertEquals(1, textures.size());
        assertEquals("wall.jpg", Path.of(textures.getFirst().getPath()).getFileName().toString());
    }

    /**
     * Linux file name semantics on every platform; Windows enables them per directory with fsutil.
     */
    private Path caseSensitiveDirectory() throws Exception {
        Path directory = Files.createDirectories(tempDir.resolve("case-sensitive"));
        if (System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")) {
            Process process = new ProcessBuilder("fsutil", "file", "setCaseSensitiveInfo", directory.toString(), "enable").redirectErrorStream(true).start();
            process.getInputStream().readAllBytes();
            process.waitFor();
        }
        Files.writeString(directory.resolve("probe.txt"), "probe");
        boolean caseSensitive = !directory.resolve("PROBE.TXT").toFile().exists();
        Files.delete(directory.resolve("probe.txt"));
        assumeTrue(caseSensitive, "the file system cannot be made case-sensitive here");
        return directory;
    }
}
