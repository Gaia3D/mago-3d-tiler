package com.gaia3d.local.sample;

import com.gaia3d.local.TilesValidator;
import com.gaia3d.local.TilesetChecker;
import org.apache.commons.io.FileUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestFactory;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Release sample cases: every input type and option group (models, placement, KML, GIS vectors, CityGML, IFC,
 * instances, point clouds, photogrammetry, materials, terrain and geoid), run from the command line with the
 * executable jar, one JVM per case. The inputs are too large for the repository.
 * <pre>
 * ./gradlew :mago-tiler:sampleTest
 *   -PsampleRoot=D:/data/mago-tiler-sample   the case folders (default)
 *   -PsampleCases=01,57,pnts                 only the cases whose folder name starts with these or has them as a word
 *   -PsampleOutput=E:/sample-output          the output folder (default: build/sample-test)
 *   -PsampleHeap=16g                         the heap of each conversion (default 16g)
 *   -PsampleValidator=off                    3d-tiles-validator command, off to skip
 * </pre>
 * A case is a folder with {@code case.properties}:
 * <pre>
 * description=SHP buildings with the EGM96 geoid
 * args=-c 5186 --geoid EGM96          ({case} is the case folder, {root} the sample folder)
 * input=32-vector-shp                 (optional: the input/ of another case; default: input/ of this case)
 * expect.error=true                   (optional: the conversion must fail; "optional" accepts both)
 * expect.center=127.0,38.0            (optional: root center longitude,latitude within 0.01 degree)
 * </pre>
 * The command line of each case and the results are written to {@code report.md} in the output folder.
 */
@Tag("sample")
class ReleaseSampleTest {
    private static final File SAMPLE_ROOT = new File(System.getProperty("mago.sample.root", "D:/data/mago-tiler-sample"));
    private static final File OUTPUT_ROOT = new File(System.getProperty("mago.sample.output", "build/sample-test"));
    private static final String JAR = System.getProperty("mago.sample.jar", "");
    private static final String HEAP = System.getProperty("mago.sample.heap", "16g");
    private static final TilesValidator VALIDATOR = new TilesValidator(System.getProperty("mago.sample.validator", TilesValidator.DEFAULT_COMMAND));
    private static final List<String> CASE_FILTER = Arrays.stream(System.getProperty("mago.sample.cases", "").split(","))
            .map(String::trim).filter(s -> !s.isEmpty()).toList();
    private static final List<String> REPORT = new ArrayList<>();
    private static final List<String> COMMANDS = new ArrayList<>();

    @TestFactory
    Stream<DynamicTest> sampleCases() {
        Assumptions.assumeTrue(SAMPLE_ROOT.isDirectory(), "No sample folder: " + SAMPLE_ROOT);
        assertTrue(new File(JAR).isFile(), "No jar: " + JAR + " (run through :mago-tiler:sampleTest)");
        File[] folders = SAMPLE_ROOT.listFiles(folder -> new File(folder, "case.properties").isFile());
        assertNotNull(folders);
        return Arrays.stream(folders)
                .sorted(Comparator.comparing(File::getName))
                .filter(folder -> CASE_FILTER.isEmpty() || CASE_FILTER.stream().anyMatch(f -> folder.getName().startsWith(f) || Arrays.asList(folder.getName().split("-")).contains(f)))
                .map(folder -> DynamicTest.dynamicTest(folder.getName(), () -> runCase(folder)));
    }

    private static void runCase(File caseFolder) throws IOException, InterruptedException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(new File(caseFolder, "case.properties").toPath(), StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        String name = caseFolder.getName();
        File output = new File(OUTPUT_ROOT, name);
        File log = new File(OUTPUT_ROOT, name + ".log");
        FileUtils.deleteDirectory(output);
        Files.createDirectories(OUTPUT_ROOT.toPath());

        List<String> args = new ArrayList<>();
        for (String arg : properties.getProperty("args", "").trim().split("\\s+")) {
            if (!arg.isEmpty()) {
                args.add(arg.replace("{case}", caseFolder.getAbsolutePath()).replace("{root}", SAMPLE_ROOT.getAbsolutePath()));
            }
        }
        if (!args.contains("-i") && !args.contains("--input")) {
            String input = properties.getProperty("input", "").trim();
            File inputFolder = input.isEmpty() ? new File(caseFolder, "input") : new File(new File(SAMPLE_ROOT, input), "input");
            args.addAll(0, List.of("-i", inputFolder.getAbsolutePath()));
        }
        args.addAll(List.of("-o", output.getAbsolutePath()));

        List<String> command = new ArrayList<>(List.of(new File(System.getProperty("java.home"), "bin/java").getAbsolutePath(),
                "-Xmx" + HEAP, "-jar", JAR));
        command.addAll(args);
        COMMANDS.add("# " + name + "\njava -Xmx" + HEAP + " -jar mago-3d-tiler.jar " + String.join(" ", args.stream().map(ReleaseSampleTest::quote).toList()));

        String expectError = properties.getProperty("expect.error", "false").trim();
        long start = System.nanoTime();
        String status = "FAIL";
        TilesetChecker check = null;
        int exitCode = -1;
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log).start();
            exitCode = process.waitFor(24, TimeUnit.HOURS) ? process.exitValue() : -1;
            if (exitCode != 0 && process.isAlive()) {
                process.destroyForcibly();
            }

            if (exitCode != 0) {
                if (!expectError.equals("false")) {
                    status = "OK (failed as expected)";
                    return;
                }
                fail("[" + name + "] exit " + exitCode + ", see " + log);
            }
            assertNotEquals("true", expectError, "[" + name + "] the conversion should fail");

            check = TilesetChecker.check(output);
            List<String> problems = new ArrayList<>(check.getErrors());
            if (check.isValid() && VALIDATOR.isEnabled()) {
                problems.addAll(VALIDATOR.validate(output, check.getContentCount()));
            }
            if (check.getContentCount() == 0) {
                problems.add("no content");
            }
            String expectCenter = properties.getProperty("expect.center");
            if (expectCenter != null && check.getRootCenter() != null) {
                String[] lonLat = expectCenter.split(",");
                double[] center = check.getRootCenter();
                if (Math.abs(center[0] - Double.parseDouble(lonLat[0].trim())) > 0.01 || Math.abs(center[1] - Double.parseDouble(lonLat[1].trim())) > 0.01) {
                    problems.add("root center " + check.formatCenter() + ", expected " + expectCenter);
                }
            }
            if (problems.isEmpty()) {
                status = "OK";
            }
            assertTrue(problems.isEmpty(), "[" + name + "] " + String.join("\n", problems.subList(0, Math.min(20, problems.size()))));
        } finally {
            double minutes = (System.nanoTime() - start) / 60.0e9;
            REPORT.add(String.format("| %s | %s | %.1f | %s | %s | %s | %s | %s |", name, status, minutes,
                    check == null ? "-" : check.getTileCount(),
                    check == null ? "-" : check.getContentCount(),
                    check == null ? "-" : String.format("%.1f", check.getContentBytes() / 1048576.0),
                    check == null ? "-" : check.formatCenter(),
                    properties.getProperty("description", "")));
        }
    }

    private static String quote(String arg) {
        return arg.contains(" ") ? "\"" + arg + "\"" : arg;
    }

    @AfterAll
    static void writeReport() throws IOException {
        if (REPORT.isEmpty()) {
            return;
        }
        List<String> lines = new ArrayList<>();
        lines.add("# Release sample cases");
        lines.add("");
        lines.add("- date: " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
        lines.add("- samples: " + SAMPLE_ROOT.getAbsolutePath());
        lines.add("- jar: " + JAR + ", java " + System.getProperty("java.version") + ", -Xmx" + HEAP);
        lines.add("- validator: " + (VALIDATOR.isEnabled() ? "on" : "off"));
        lines.add("");
        lines.add("| Case | Result | Minutes | Tiles | Contents | Size (MB) | Root center | Description |");
        lines.add("|---|---|---:|---:|---:|---:|---|---|");
        lines.addAll(REPORT);
        lines.add("");
        lines.add("## Command lines");
        lines.add("");
        lines.add("```");
        lines.addAll(COMMANDS);
        lines.add("```");
        Files.createDirectories(OUTPUT_ROOT.toPath());
        Files.write(new File(OUTPUT_ROOT, "report.md").toPath(), lines, StandardCharsets.UTF_8);
    }
}
