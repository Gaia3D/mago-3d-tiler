package com.gaia3d.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.command.mago.Mago3DTilerMain;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Set;

import static com.gaia3d.util.FileUtils.deleteDirectory;

/**
 * Paths and runner for the local release tests.
 * <p>
 * Roots come from system properties or environment variables, falling back to the original workstation paths:
 * <ul>
 *     <li>{@code mago.test.data} / {@code MAGO_TEST_DATA}: dataset root holding release-sample, temp-sample and terrain-sample</li>
 *     <li>{@code mago.test.output} / {@code MAGO_TEST_OUTPUT}: output root</li>
 *     <li>{@code mago.test.ssd} / {@code MAGO_TEST_SSD}: optional SSD copy of large inputs</li>
 *     <li>{@code mago.test.check} / {@code MAGO_TEST_CHECK}: set to {@code false} to skip output checks</li>
 *     <li>{@code mago.test.validator} / {@code MAGO_TEST_VALIDATOR}: 3d-tiles-validator command, {@code off} to skip
 *     (see {@link TilesValidator})</li>
 * </ul>
 * A case whose input is missing is skipped. Every run is checked with {@link TilesetChecker} and
 * appended to {@code release-report.jsonl} in the output root.
 */
@Slf4j
@Tag("manual")
public class MagoTestConfig {
    public static final String DATA_PATH = setting("mago.test.data", "MAGO_TEST_DATA", "D:/data/mago-3d-tiler");
    public static final String OUTPUT_PATH = setting("mago.test.output", "MAGO_TEST_OUTPUT", "H:/workspace/mago-server/output");
    public static final String SSD_INPUT_PATH = setting("mago.test.ssd", "MAGO_TEST_SSD", "H:/workspace/mago-3d-tiler");
    public static final String INPUT_PATH = DATA_PATH + "/release-sample";
    public static final String TEMP_PATH = DATA_PATH + "/temp-sample";
    public static final String TERRAIN_PATh = DATA_PATH + "/terrain-sample";
    public static final String REPORT_FILE = "release-report.jsonl";

    private static final boolean CHECK_OUTPUT = Boolean.parseBoolean(setting("mago.test.check", "MAGO_TEST_CHECK", "true"));
    private static final TilesValidator VALIDATOR = new TilesValidator(setting("mago.test.validator", "MAGO_TEST_VALIDATOR", TilesValidator.DEFAULT_COMMAND));
    private static final Set<String> OUTPUT_OPTIONS = Set.of("-o", "-output", "--output");
    private static final Set<String> FILE_OPTIONS = Set.of("-i", "-input", "--input", "-te", "-terrain", "--terrain", "-ge", "-geoid", "--geoid", "-if", "-instance", "--instance");
    private static final Set<String> GEOID_OPTIONS = Set.of("-ge", "-geoid", "--geoid", "-if", "-instance", "--instance");
    private static final Set<String> BUILT_IN_GEOIDS = Set.of("ellipsoid", "egm84", "egm96", "egm2008");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static TilesetChecker execute(String[] args) {
        return execute(args, false);
    }

    public static TilesetChecker execute(String[] args, boolean isOverwrite) {
        assumeInputsExist(args);
        String outputPath = findOption(args, OUTPUT_OPTIONS);
        log.info("[Execute]{} {}", isOverwrite ? " [Overwrite]" : "", String.join(" ", args));

        if (isOverwrite && outputPath != null) {
            File outputDir = new File(outputPath);
            if (outputDir.exists()) {
                log.info("Output path exists, deleting: {}", outputPath);
                deleteDirectory(outputDir);
            }
        }

        resetPeakHeap();
        long start = System.currentTimeMillis();
        GlobalOptions.recreateInstance();
        Throwable failure = null;
        try {
            Mago3DTilerMain.main(args);
        } catch (RuntimeException | Error e) {
            failure = e;
        }
        double seconds = (System.currentTimeMillis() - start) / 1000.0;

        TilesetChecker checker = null;
        if (failure == null && CHECK_OUTPUT && outputPath != null) {
            checker = TilesetChecker.check(new File(outputPath));
            if (checker.isValid()) {
                checker.getErrors().addAll(VALIDATOR.validate(new File(outputPath), checker.getContentCount()));
            }
            log.info("[Check] {} {}", new File(outputPath).getName(), checker);
            checker.getErrors().stream().limit(20).forEach(error -> log.error("[Check] {}", error));
        }
        writeReport(outputPath, args, seconds, failure, checker);

        if (failure instanceof RuntimeException runtimeException) {
            throw runtimeException;
        } else if (failure instanceof Error error) {
            throw error;
        }
        if (checker != null) {
            List<String> errors = checker.getErrors();
            Assertions.assertTrue(errors.isEmpty(), () -> "Output check failed (" + errors.size() + "): " + String.join("\n", errors.subList(0, Math.min(20, errors.size()))));
        }
        return checker;
    }

    public static File getTempPath(String path) {
        return new File(MagoTestConfig.TEMP_PATH, path);
    }

    public static File getSsdInputPath(String path) {
        return new File(MagoTestConfig.SSD_INPUT_PATH, path);
    }

    public static File getInputPath(String path) {
        return new File(MagoTestConfig.INPUT_PATH, path);
    }

    public static File getTerrainPath(String path) {
        return new File(MagoTestConfig.TERRAIN_PATh, path);
    }

    public static File getOutputPath(String path) {
        return new File(MagoTestConfig.OUTPUT_PATH, path);
    }

    public static File getLogPath(String path) {
        File logPath = new File(MagoTestConfig.OUTPUT_PATH, path);
        return new File(logPath, "mago-3d-tiler.log");
    }

    private static String setting(String property, String env, String defaultValue) {
        String value = System.getProperty(property);
        if (value == null || value.isBlank()) {
            value = System.getenv(env);
        }
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private static void assumeInputsExist(String[] args) {
        for (int i = 0; i < args.length - 1; i++) {
            if (!FILE_OPTIONS.contains(args[i])) {
                continue;
            }
            String value = args[i + 1];
            if (isBuiltInGeoid(args[i], value)) {
                continue;
            }
            Assumptions.assumeTrue(new File(value).exists(), "Test data not found: " + value);
        }
    }

    private static boolean isBuiltInGeoid(String option, String value) {
        return GEOID_OPTIONS.contains(option) && BUILT_IN_GEOIDS.contains(value.toLowerCase());
    }

    private static String findOption(String[] args, Set<String> names) {
        for (int i = 0; i < args.length - 1; i++) {
            if (names.contains(args[i])) {
                return args[i + 1];
            }
        }
        return null;
    }

    private static void resetPeakHeap() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) {
                pool.resetPeakUsage();
            }
        }
    }

    private static long peakHeapBytes() {
        long peak = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP && pool.getPeakUsage() != null) {
                peak += pool.getPeakUsage().getUsed();
            }
        }
        return peak;
    }

    private static void writeReport(String outputPath, String[] args, double seconds, Throwable failure, TilesetChecker checker) {
        if (outputPath == null) {
            return;
        }
        File outputDir = new File(outputPath);
        ObjectNode line = MAPPER.createObjectNode();
        line.put("case", outputDir.getName());
        line.put("time", java.time.OffsetDateTime.now().toString());
        line.put("args", String.join(" ", args));
        line.put("seconds", seconds);
        line.put("peakHeapMb", peakHeapBytes() / (1024 * 1024));
        if (failure != null) {
            line.put("status", "error");
            line.put("error", String.valueOf(failure.getMessage()));
        } else if (checker == null) {
            line.put("status", "unchecked");
        } else {
            line.put("status", checker.isValid() ? "pass" : "fail");
            line.put("tiles", checker.getTileCount());
            line.put("contents", checker.getContentCount());
            line.put("contentBytes", checker.getContentBytes());
            line.put("implicit", checker.isImplicit());
            double[] center = checker.getRootCenter();
            if (center != null) {
                line.putArray("rootCenter").add(center[0]).add(center[1]).add(center[2]);
            }
            line.put("errorCount", checker.getErrors().size());
            if (!checker.isValid()) {
                line.put("firstError", checker.getErrors().get(0));
            }
        }
        File reportFile = new File(outputDir.getParentFile(), REPORT_FILE);
        try {
            Files.createDirectories(reportFile.getParentFile().toPath());
            Files.writeString(reportFile.toPath(), MAPPER.writeValueAsString(line) + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            log.warn("[Report] Cannot write {}: {}", reportFile, e.getMessage());
        }
    }
}
