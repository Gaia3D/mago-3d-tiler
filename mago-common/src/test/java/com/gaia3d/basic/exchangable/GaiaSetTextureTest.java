package com.gaia3d.basic.exchangable;

import com.gaia3d.basic.model.GaiaAttribute;
import com.gaia3d.basic.model.GaiaMaterial;
import com.gaia3d.basic.model.GaiaTexture;
import com.gaia3d.basic.types.TextureType;
import com.gaia3d.util.CaseSensitiveDirectory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class GaiaSetTextureTest {
    @TempDir
    Path tempDir;

    private Path source;
    private Path temp;

    @BeforeEach
    void setUp() throws Exception {
        Path directory = CaseSensitiveDirectory.create(tempDir);
        source = Files.createDirectories(directory.resolve("source"));
        temp = Files.createDirectories(directory.resolve("temp"));
        Files.createDirectories(source.resolve("Textures"));
        Files.writeString(source.resolve("Textures/Wall.jpg"), "wall");
        Files.writeString(source.resolve("Textures/wall_normal.png"), "normal");
    }

    @Test
    void readsTexturesBackByTheNameOfTheCopiedImage() throws Exception {
        GaiaSet set = createSet(texture(TextureType.DIFFUSE, "textures\\WALL.JPG"), texture(TextureType.NORMALS, "TEXTURES/Wall_Normal.PNG"));
        Path tempFile = set.writeFile(temp, 0);

        GaiaSet read = GaiaSet.readFile(tempFile);
        GaiaTexture diffuse = read.getMaterials().getFirst().getTextures().get(TextureType.DIFFUSE).getFirst();
        GaiaTexture normal = read.getMaterials().getFirst().getTextures().get(TextureType.NORMALS).getFirst();
        assertEquals("Wall.jpg", diffuse.getPath());
        assertTrue(new File(diffuse.getFullPath()).isFile());
        assertEquals("wall_normal.png", normal.getPath());
        assertTrue(new File(normal.getFullPath()).isFile());
    }

    @Test
    void keepsTheSetWhenATextureIsMissing() throws Exception {
        GaiaSet set = createSet(texture(TextureType.DIFFUSE, "missing.jpg"), texture(TextureType.NORMALS, "Textures/wall_normal.png"));
        Path tempFile = set.writeFile(temp, 0);

        assertTrue(Files.isRegularFile(tempFile));
        GaiaSet read = GaiaSet.readFile(tempFile);
        GaiaTexture diffuse = read.getMaterials().getFirst().getTextures().get(TextureType.DIFFUSE).getFirst();
        GaiaTexture normal = read.getMaterials().getFirst().getTextures().get(TextureType.NORMALS).getFirst();
        assertFalse(new File(diffuse.getFullPath()).exists());
        assertTrue(new File(normal.getFullPath()).isFile());
    }

    private GaiaTexture texture(TextureType type, String path) {
        GaiaTexture texture = new GaiaTexture();
        texture.setType(type);
        texture.setParentPath(source.toString());
        texture.setPath(path);
        return texture;
    }

    private GaiaSet createSet(GaiaTexture... textures) {
        GaiaMaterial material = new GaiaMaterial();
        for (GaiaTexture texture : textures) {
            material.getTextures().put(texture.getType(), new ArrayList<>(List.of(texture)));
        }
        GaiaSet set = new GaiaSet();
        set.setProjectName("model");
        set.setAttribute(new GaiaAttribute());
        set.setMaterials(new ArrayList<>(List.of(material)));
        set.setBufferDataList(new ArrayList<>());
        return set;
    }
}
