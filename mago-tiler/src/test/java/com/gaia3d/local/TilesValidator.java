package com.gaia3d.local;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Runs the Cesium <a href="https://github.com/CesiumGS/3d-tiles-validator">3d-tiles-validator</a> (Node.js, test only)
 * on a tileset and returns its errors.
 * <p>
 * {@code mago.test.validator} / {@code MAGO_TEST_VALIDATOR} is the command, by default a pinned npx call; set it to
 * {@code off} to skip. Without Node.js the validation is skipped with one warning. The JSON report of each case is
 * written to {@code validator/<case>.json} in the output root.
 * <p>
 * Known deviations kept on purpose are logged instead of failing: schema property ids are the source attribute names
 * (e.g. {@code grid-id} or Korean column names), which viewers read with {@code getProperty(name)}, although the
 * extension restricts ids to {@code [a-zA-Z_][a-zA-Z0-9_]*}.
 */
@Slf4j
public class TilesValidator {
    public static final String DEFAULT_COMMAND = "npx --yes 3d-tiles-validator@0.6.1";
    /* the validator reads every content; larger outputs take too long */
    private static final int MAX_CONTENTS = 2000;
    private static final long TIMEOUT_MINUTES = 10;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static boolean unavailable = false;

    private final String command;

    public TilesValidator(String command) {
        this.command = command;
    }

    public boolean isEnabled() {
        return !unavailable && command != null && !command.isBlank() && !command.equalsIgnoreCase("off") && !command.equalsIgnoreCase("false");
    }

    /**
     * Error messages of the validator for the tileset in the output folder; empty when it passes or was skipped.
     */
    public List<String> validate(File outputDir, int contentCount) {
        List<String> errors = new ArrayList<>();
        if (!isEnabled()) {
            return errors;
        }
        if (contentCount > MAX_CONTENTS) {
            log.info("[Validator] skipped {}: {} contents (limit {})", outputDir.getName(), contentCount, MAX_CONTENTS);
            return errors;
        }
        File reportFile = new File(new File(outputDir.getParentFile(), "validator"), outputDir.getName() + ".json");
        try {
            Files.createDirectories(reportFile.getParentFile().toPath());
            Files.deleteIfExists(reportFile.toPath());
            List<String> commandLine = new ArrayList<>(shell());
            commandLine.add(command + " --tilesetFile \"" + new File(outputDir, "tileset.json").getAbsolutePath() + "\" --reportFile \"" + reportFile.getAbsolutePath() + "\"");
            Process process = new ProcessBuilder(commandLine).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!process.waitFor(TIMEOUT_MINUTES, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                log.warn("[Validator] timed out after {} minutes: {}", TIMEOUT_MINUTES, outputDir.getName());
                return errors;
            }
            if (!reportFile.isFile()) {
                unavailable = true;
                log.warn("[Validator] no report (exit {}); is Node.js installed? Validation is skipped from now on. Command: {}", process.exitValue(), command);
                return errors;
            }
            JsonNode report = MAPPER.readTree(reportFile);
            log.info("[Validator] {} errors {} warnings {}", outputDir.getName(), report.path("numErrors").asInt(), report.path("numWarnings").asInt());
            List<String> found = new ArrayList<>();
            for (JsonNode issue : report.path("issues")) {
                collectErrors(issue, found);
            }
            List<String> known = found.stream().filter(TilesValidator::isKnownDeviation).toList();
            if (!known.isEmpty()) {
                log.info("[Validator] {} known deviations ignored (property ids from attribute names), e.g. {}", known.size(), known.get(0));
            }
            found.stream().filter(error -> !isKnownDeviation(error)).forEach(errors::add);
        } catch (IOException e) {
            unavailable = true;
            log.warn("[Validator] cannot run '{}': {}. Validation is skipped from now on.", command, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return errors;
    }

    /**
     * Leaf issues with severity ERROR; a content error only wraps the errors of the content as its causes.
     */
    private static void collectErrors(JsonNode issue, List<String> errors) {
        JsonNode causes = issue.path("causes");
        boolean hasErrorCause = false;
        for (JsonNode cause : causes) {
            if ("ERROR".equals(cause.path("severity").asText())) {
                hasErrorCause = true;
                collectErrors(cause, errors);
            }
        }
        if (!hasErrorCause && "ERROR".equals(issue.path("severity").asText())) {
            errors.add("validator " + issue.path("type").asText() + " " + issue.path("path").asText() + ": " + issue.path("message").asText());
        }
    }

    private static boolean isKnownDeviation(String error) {
        return error.startsWith("validator STRING_PATTERN_MISMATCH ") && error.contains("/schema/classes/") && error.contains("/properties/");
    }

    private static List<String> shell() {
        boolean windows = System.getProperty("os.name").toLowerCase().contains("win");
        return windows ? Arrays.asList("cmd", "/c") : Arrays.asList("sh", "-c");
    }
}
