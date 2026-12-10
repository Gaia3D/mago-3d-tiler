package com.gaia3d.process;

import com.gaia3d.basic.exception.TileProcessingException;
import com.gaia3d.basic.types.FormatType;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.converter.assimp.validation.GaiaSceneValidationReportCollector;
import com.gaia3d.converter.loader.FileLoader;
import com.gaia3d.process.postprocess.PostProcess;
import com.gaia3d.process.preprocess.PreProcess;
import com.gaia3d.process.tileprocess.Pipeline;
import com.gaia3d.process.tileprocess.TilesetBuildResult;
import com.gaia3d.process.tileprocess.TilingProcess;
import com.gaia3d.process.tileprocess.tile.ContentInfo;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import com.gaia3d.process.tileprocess.tile.tileset.Tileset;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FileUtils;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Slf4j
@RequiredArgsConstructor
public class TilingPipeline implements Pipeline {
    private static final DateTimeFormatter TEMP_BACKUP_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String TEMP_BACKUP_INFIX = "_backup_";
    private final List<PreProcess> preProcesses;
    private final TilingProcess tilingProcess;
    private final List<PostProcess> postProcesses;

    /* global options */
    private final GlobalOptions globalOptions = GlobalOptions.getInstance();

    /* Tiling process info */
    private List<File> fileList;
    private List<TileInfo> tileInfos;
    private Tileset tileset;
    private TilesetBuildResult tilesetBuildResult;
    private List<ContentInfo> contentInfos;
    private volatile ExecutorService activeExecutor;

    @Override
    public void process(FileLoader fileLoader) throws IOException {
        /* Delete temp files also when the run fails or the JVM is stopped (Ctrl+C, docker stop) */
        Thread cleanupHook = new Thread(this::cleanupOnShutdown, "temp-cleanup");
        Runtime.getRuntime().addShutdownHook(cleanupHook);
        try {
            /* Load all files */
            readAllFiles(fileLoader);
            /* Pre-process */
            createTemp(fileLoader);
            executePreProcesses(fileLoader);
            /* Main-process */
            executeTilingProcess();
            /* Post-process */
            executePostProcesses();
            /* Write validation summary if requested */
            if (globalOptions.isValidationReport()) {
                writeValidationSummary();
            }
        } catch (InterruptedException e) {
            log.error("[ERROR][Pipeline] : ", e);
            throw new RuntimeException(e);
        } finally {
            /* Delete temp files */
            deleteTemp();
            try {
                Runtime.getRuntime().removeShutdownHook(cleanupHook);
            } catch (IllegalStateException e) {
                // the JVM is already shutting down and runs the hook itself
            }
        }
    }

    private void readAllFiles(FileLoader fileLoader) {
        log.info("[Load] Start loading all files.");
        fileList = fileLoader.loadFiles();
        log.info("[Load] Finished loading {} files.", fileList.size());
    }

    private void executePreProcesses(FileLoader fileLoader) throws InterruptedException {
        log.info("[Pre] Start the pre-processing.");
        ExecutorService executorService = Executors.newFixedThreadPool(globalOptions.getMultiThreadCount());
        List<Runnable> tasks = new ArrayList<>();
        int fileCount = fileList.size();
        // one slot per file, joined in file order afterwards, so the tile order does not depend on thread timing
        List<List<TileInfo>> tileInfosByFile = new ArrayList<>(Collections.nCopies(fileCount, null));
        AtomicLong nodeCount = new AtomicLong(0);
        for (int count = 0; count < fileCount; count++) {
            File file = fileList.get(count);
            int finalCount = count;
            List<TileInfo> fileTileInfos = new ArrayList<>();
            tileInfosByFile.set(count, fileTileInfos);
            Runnable callableTask = () -> {
                try {
                    List<TileInfo> loadedTileInfos = fileLoader.loadTileInfo(file);
                    log.info("[Pre][{}/{}] Loading file : {}", finalCount + 1, fileCount, file.getName());
                    if (loadedTileInfos == null) {
                        log.warn("[WARN][Pre][{}/{}] Failed to load file : {}.", finalCount + 1, fileCount, file.getName());
                        return;
                    }
                    int infoLength = loadedTileInfos.size();
                    boolean manyTiles = infoLength > 1000;
                    int percentageStep = Math.max(1, infoLength / 100);
                    nodeCount.addAndGet(infoLength);
                    for (int index = 0; index < infoLength; index++) {
                        TileInfo tileInfo = loadedTileInfos.get(index);
                        if (tileInfo != null) {
                            if (manyTiles) {
                                if (index % percentageStep == 0 || index == infoLength - 1) {
                                    int percent = (index / percentageStep);
                                    log.info("[Pre][{}/{}][{}/{}] Processing tile info. {}%", finalCount + 1, fileCount, index + 1, infoLength, percent);
                                }
                            } else {
                                log.info("[Pre][{}/{}][{}/{}] Processing tile info.", finalCount + 1, fileCount, index + 1, infoLength);
                            }
                            tileInfo.setSerial(index + 1);
                            for (PreProcess preProcessors : preProcesses) {
                                preProcessors.run(tileInfo);
                            }
                            fileTileInfos.add(tileInfo);
                        }
                    }
                } catch (RuntimeException e) {
                    log.error("[ERROR][PreProcess] : ", e);
                }
            };
            tasks.add(callableTask);
        }
        executeThread(executorService, tasks);
        tileInfos = new ArrayList<>();
        tileInfosByFile.forEach(tileInfos::addAll);

        log.info("[Pre] Total Node Count {}", nodeCount);
        log.info("[Pre] End the pre-processing.");
    }

    private void executeTilingProcess() throws FileNotFoundException {
        log.info("[Tile] Start the tiling process.");
        log.info("[Tile] Writing tileset file.");
        tilesetBuildResult = tilingProcess.runWithResult(tileInfos);
        tileset = tilesetBuildResult.tileset();
        tileset.normalizeGeometricError();
        tilingProcess.writeTileset(tileset);
        log.info("[Tile] End the tiling process.");
    }

    private void executePostProcesses() throws InterruptedException {
        log.info("[Post] Start the post-processing.");

        ExecutorService executorService = Executors.newFixedThreadPool(globalOptions.getMultiThreadCount());
        List<Runnable> tasks = new ArrayList<>();
        contentInfos = new ArrayList<>(tilesetBuildResult.contentInfos());
        AtomicInteger count = new AtomicInteger(1);
        int contentCount = contentInfos.size();
        globalOptions.setTileCount(contentCount);

        // Sort contentInfos by node code length to ensure parent nodes are processed before child nodes
        contentInfos.sort((c1, c2) -> c1.getNodeCode().length() - c2.getNodeCode().length());
        for (ContentInfo contentInfo : contentInfos) {
            Runnable callableTask = () -> {
                try {
                    log.info("[Post][{}/{}] post-process in progress : {}", count.getAndIncrement(), contentCount, contentInfo.getName());
                    List<TileInfo> tileInfos = contentInfo.getTileInfos();
                    List<TileInfo> tileInfosClone = tileInfos.stream()
                            .map((childTileInfo) -> TileInfo.builder()
                                    .scene(contentInfo.isIsolateTextureLod() && childTileInfo.getScene() != null ? childTileInfo.getScene().clone() : childTileInfo.getScene())
                                    .set(contentInfo.isIsolateTextureLod() && childTileInfo.getSet() != null ? childTileInfo.getSet().clone() : childTileInfo.getSet())
                                    .tileTransformInfo(childTileInfo.getTileTransformInfo())
                                    .scenePath(childTileInfo.getScenePath())
                                    .tempPath(childTileInfo.getTempPath())
                                    .transformMatrix(childTileInfo.getTransformMatrix())
                                    .boundingBox(childTileInfo.getBoundingBox())
                                    .pointCloud(childTileInfo.getPointCloud())
                                    .build())
                            .collect(Collectors.toList());
                    contentInfo.setTileInfos(tileInfosClone);
                    for (PostProcess postProcessor : postProcesses) {
                        postProcessor.run(contentInfo);
                    }
                    contentInfo.deleteTexture();
                    tileInfosClone.clear();
                } catch (RuntimeException | Error e) {
                    // a missing content file breaks the tileset, so the run fails instead of skipping it
                    log.error("[ERROR][PostProcess] {} : ", contentInfo.getName(), e);
                    throw e;
                }
            };
            tasks.add(callableTask);
        }
        executeThread(executorService, tasks);
        log.info("[Post] End the post-processing.");
    }

    private void createTemp(FileLoader fileLoader) {
        /* create temp directory */
        File tempFile = new File(globalOptions.getTempPath());
        boolean photogrammetry = globalOptions.isPhotogrammetry() || globalOptions.getOutputFormat() == FormatType.PHOTOGRAMMETRY;
        DiskSpaceChecker.check(tempFile, new File(globalOptions.getOutputPath()), fileList, globalOptions.getInputFormat(), globalOptions.getOutputFormat(), photogrammetry);
        backupExistingTempDirectory(tempFile);
        if (!tempFile.exists() && tempFile.mkdirs()) {
            log.info("[Pre] Created temp directory in {}", tempFile.getAbsolutePath());
        }
        fileList = fileLoader.loadTemp(tempFile, fileList);
    }

    private void backupExistingTempDirectory(File tempFile) {
        if (!tempFile.exists() || !tempFile.isDirectory()) {
            return;
        }

        File[] children = tempFile.listFiles();
        if (children == null || children.length == 0) {
            return;
        }

        deleteOldTempBackups(tempFile);
        String backupName = tempFile.getName() + TEMP_BACKUP_INFIX + LocalDateTime.now().format(TEMP_BACKUP_FORMAT);
        Path backupPath = tempFile.toPath().resolveSibling(backupName);
        int duplicateIndex = 1;
        while (Files.exists(backupPath)) {
            backupPath = tempFile.toPath().resolveSibling(backupName + "_" + duplicateIndex++);
        }

        try {
            Files.move(tempFile.toPath(), backupPath, StandardCopyOption.ATOMIC_MOVE);
            log.warn("[Pre] Existing temp directory was moved to {}", backupPath);
        } catch (IOException atomicMoveException) {
            try {
                Files.move(tempFile.toPath(), backupPath);
                log.warn("[Pre] Existing temp directory was moved to {}", backupPath);
            } catch (IOException moveException) {
                throw new RuntimeException("Failed to move existing temp directory: " + tempFile.getAbsolutePath(), moveException);
            }
        }
    }

    // keeps the disk from filling up with a backup per rerun: only the backup made by this run is kept
    private void deleteOldTempBackups(File tempFile) {
        File parent = tempFile.getAbsoluteFile().getParentFile();
        String prefix = tempFile.getName() + TEMP_BACKUP_INFIX;
        File[] backups = parent == null ? null : parent.listFiles(file -> file.isDirectory() && file.getName().startsWith(prefix));
        if (backups == null) {
            return;
        }
        for (File backup : backups) {
            try {
                FileUtils.deleteDirectory(backup);
                log.info("[Pre] Deleted old temp backup {}", backup.getAbsolutePath());
            } catch (IOException e) {
                log.warn("[WARN][Pre] Failed to delete old temp backup {}: {}", backup.getAbsolutePath(), e.getMessage());
            }
        }
    }

    private void writeValidationSummary() {
        GaiaSceneValidationReportCollector collector = GaiaSceneValidationReportCollector.getInstance();
        try {
            collector.writeSummary(new File(globalOptions.getOutputPath()));
        } catch (IOException e) {
            log.error("[ERROR][Validation] Failed to write validation summary: {}", e.getMessage());
        } finally {
            collector.reset();
        }
    }

    private synchronized void deleteTemp() {
        if (globalOptions.isLeaveTemp()) {
            return;
        }

        File userTempFile = new File(globalOptions.getTempPath());
        if (userTempFile.exists() && userTempFile.isDirectory()) {
            try {
                log.info("[Post] Deleting temp directory {}", userTempFile.getAbsolutePath());
                FileUtils.deleteDirectory(userTempFile);
            } catch (Exception e) {
                log.error("[WARN] Failed to delete temp directory in {}", userTempFile.getAbsolutePath(), e);
            }
        }
    }

    private void executeThread(ExecutorService executorService, List<Runnable> tasks) throws InterruptedException {
        activeExecutor = executorService;
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (Runnable task : tasks) {
                Future<?> future = executorService.submit(task);
                futures.add(future);
                if (globalOptions.isDebug()) {
                    future.get();
                }
            }
        } catch (Exception e) {
            log.error("[ERROR] Failed to execute thread.", e);
            throw new RuntimeException(e);
        }
        executorService.shutdown();
        do {
            if (executorService.isTerminated()) {
                executorService.shutdownNow();
            }
        } while (!executorService.awaitTermination(2, TimeUnit.SECONDS));
        activeExecutor = null;

        // a task that threw (OutOfMemoryError included) only reports it through its future
        List<Throwable> failures = new ArrayList<>();
        for (Future<?> future : futures) {
            try {
                future.get();
            } catch (ExecutionException e) {
                failures.add(e.getCause());
            } catch (CancellationException e) {
                failures.add(e);
            }
        }
        if (!failures.isEmpty()) {
            Throwable first = failures.get(0);
            log.error("[ERROR] {} of {} tasks failed, first: {}", failures.size(), tasks.size(), first.toString());
            TileProcessingException exception = new TileProcessingException(failures.size() + " of " + tasks.size() + " tasks failed: " + first);
            exception.initCause(first);
            throw exception;
        }
    }

    // runs when the JVM is stopped mid-run: worker threads keep writing while shutdown hooks run, so stop them first
    // and retry the delete for files that were still open
    private void cleanupOnShutdown() {
        if (globalOptions.isLeaveTemp()) {
            return;
        }
        log.warn("[WARN] The process was stopped, deleting temp files.");
        ExecutorService executorService = activeExecutor;
        if (executorService != null) {
            executorService.shutdownNow();
            try {
                executorService.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        File tempFile = new File(globalOptions.getTempPath());
        for (int attempt = 0; attempt < 5 && tempFile.exists(); attempt++) {
            if (attempt > 0) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            deleteTemp();
        }
    }
}
