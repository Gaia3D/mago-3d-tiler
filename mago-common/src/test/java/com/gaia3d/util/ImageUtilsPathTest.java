package com.gaia3d.util;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class ImageUtilsPathTest {
    @TempDir
    Path tempDir;

    private File model;

    @BeforeEach
    void setUp() throws Exception {
        Path directory = CaseSensitiveDirectory.create(tempDir);
        Files.createDirectories(directory.resolve("Textures"));
        Files.writeString(directory.resolve("Textures/Wall.jpg"), "wall");
        Files.writeString(directory.resolve("roof.png"), "roof");
        model = directory.toFile();
    }

    @Test
    void resolvesFolderAndFileInAnotherCase() {
        File file = ImageUtils.getChildFile(model, "textures/WALL.JPG");
        assertNotNull(file);
        assertEquals("Wall.jpg", file.getName());
        assertEquals("Textures", file.getParentFile().getName());
        assertEquals("Textures" + File.separator + "Wall.jpg", ImageUtils.getChildPath(model, "textures/WALL.JPG"));
    }

    @Test
    void resolvesWindowsSeparators() {
        File file = ImageUtils.getChildFile(model, "textures\\wall.jpg");
        assertNotNull(file);
        assertEquals("Wall.jpg", file.getName());
    }

    @Test
    void fallsBackToTheFileNameInTheParentFolder() {
        File file = ImageUtils.getChildFile(model, "C:\\Users\\someone\\export\\maps\\Roof.PNG");
        assertNotNull(file);
        assertEquals("roof.png", file.getName());
    }

    @Test
    void returnsNullForMissingFiles() {
        assertNull(ImageUtils.getChildFile(model, "Textures/missing.jpg"));
        assertNull(ImageUtils.getChildFile(model, ""));
        assertNull(ImageUtils.getChildFile(model, null));
    }

    @Test
    void correctPathResolvesLikeGetChildFile() throws Exception {
        assertEquals("Wall.jpg", ImageUtils.correctPath(model, new File("TEXTURES\\wall.JPG")).getName());
        assertThrows(FileNotFoundException.class, () -> ImageUtils.correctPath(model, new File("missing.jpg")));
    }
}
