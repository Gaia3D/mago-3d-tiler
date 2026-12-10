package com.gaia3d.converter.loader;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

@Tag("default")
class KmlModelFileTest {
    @TempDir
    Path tempDir;

    @Test
    void resolvesHrefsInAnotherCaseAndWithWindowsSeparators() throws Exception {
        Path directory = caseSensitiveDirectory();
        Files.createDirectories(directory.resolve("Models"));
        File model = Files.writeString(directory.resolve("Models/Building.dae"), "dae").toFile();
        File kml = directory.resolve("buildings.kml").toFile();

        assertEquals(model.getCanonicalFile(), KmlModelFile.resolve(kml, "models/BUILDING.DAE").getCanonicalFile());
        assertEquals(model.getCanonicalFile(), KmlModelFile.resolve(kml, "Models\\Building.dae").getCanonicalFile());
    }

    @Test
    void keepsTheHrefOfAMissingModel() {
        File kml = tempDir.resolve("buildings.kml").toFile();
        assertEquals(new File(tempDir.toFile().getAbsoluteFile(), "missing.dae"), KmlModelFile.resolve(kml, "missing.dae"));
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
