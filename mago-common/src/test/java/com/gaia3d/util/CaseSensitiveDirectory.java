package com.gaia3d.util;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * A directory with Linux file name semantics: case-sensitive on every platform (Windows enables it per directory with
 * fsutil), so path lookups that only work on case-insensitive file systems fail in tests on Windows too.
 */
public final class CaseSensitiveDirectory {
    private CaseSensitiveDirectory() {
    }

    public static Path create(Path parent) throws IOException, InterruptedException {
        Path directory = Files.createDirectories(parent.resolve("case-sensitive"));
        if (System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")) {
            Process process = new ProcessBuilder("fsutil", "file", "setCaseSensitiveInfo", directory.toString(), "enable").redirectErrorStream(true).start();
            process.getInputStream().readAllBytes();
            process.waitFor();
        }
        Files.writeString(directory.resolve("probe.txt"), "probe");
        boolean caseSensitive = !new File(directory.toFile(), "PROBE.TXT").exists();
        Files.delete(directory.resolve("probe.txt"));
        assumeTrue(caseSensitive, "the file system cannot be made case-sensitive here");
        return directory;
    }
}
