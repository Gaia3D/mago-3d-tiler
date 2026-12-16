package com.gaia3d.command.mago;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@Tag("default")
class OptionsCorrectorTest {

    @Test
    void readOnlyInputPathIsAccepted(@TempDir Path directory) throws IOException {
        File terrain = Files.writeString(directory.resolve("terrain.tif"), "x").toFile();
        assumeTrue(terrain.setWritable(false) && !terrain.canWrite());
        try {
            assertDoesNotThrow(() -> OptionsCorrector.checkExistInputPath(terrain));
        } finally {
            terrain.setWritable(true);
        }
    }

    @Test
    void missingInputPathIsRejected(@TempDir Path directory) {
        assertThrows(IOException.class, () -> OptionsCorrector.checkExistInputPath(directory.resolve("missing").toFile()));
    }
}
