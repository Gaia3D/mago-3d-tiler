package com.gaia3d.process.tileprocess.multithread;

import com.gaia3d.basic.exchangable.GaiaSet;
import com.gaia3d.basic.geometry.modifier.topology.GaiaExtractor;
import com.gaia3d.basic.model.*;
import com.gaia3d.basic.texture.atlas.corrector.IdyllicLookParameters;
import com.gaia3d.basic.texture.atlas.corrector.SunnyLookParameters;
import com.gaia3d.basic.texture.atlas.corrector.TextureCorrectionManager;
import com.gaia3d.basic.texture.atlas.corrector.TextureCorrectionParameters;
import com.gaia3d.basic.types.TextureType;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import lombok.extern.slf4j.Slf4j;
import org.joml.Vector2d;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Balances the exposure of photogrammetry textures (HDR correction).
 * The luminance statistics are sampled over the texture area covered by the triangles of every scene, a single correction is
 * estimated for the whole data set, and it is applied to every texture.
 * Only the texture copies in the temp directory are rewritten; the source textures are never touched.
 */
@Slf4j
public class HDRCorrectorByTriangles {
    private final int analysisThreadCount;
    private final int correctionThreadCount;

    public HDRCorrectorByTriangles() {
        this(2, 2);
    }

    public HDRCorrectorByTriangles(int analysisThreadCount, int correctionThreadCount) {
        this.analysisThreadCount = Math.max(1, analysisThreadCount);
        this.correctionThreadCount = Math.max(1, correctionThreadCount);
    }

    private static GaiaTexture getFirstDiffuseTexture(GaiaMaterial material) {
        if (material == null || material.getTextures() == null) {
            return null;
        }
        List<GaiaTexture> diffuseTextures = material.getTextures().get(TextureType.DIFFUSE);
        if (diffuseTextures == null || diffuseTextures.isEmpty()) {
            return null;
        }
        return diffuseTextures.getFirst();
    }

    private static boolean isValidIndex(int index, int verticesCount) {
        return index >= 0 && index < verticesCount;
    }

    private static String getImageFormatName(Path imagePath) {
        if (imagePath == null || imagePath.getFileName() == null) {
            return null;
        }
        String fileName = imagePath.getFileName().toString().toLowerCase();
        int dotIndex = fileName.lastIndexOf('.');
        if (dotIndex < 0 || dotIndex == fileName.length() - 1) {
            return null;
        }
        return switch (fileName.substring(dotIndex + 1)) {
            case "jpg", "jpeg" -> "jpg";
            case "png" -> "png";
            case "bmp" -> "bmp";
            case "gif" -> "gif";
            default -> null;
        };
    }

    private static RuntimeException unwrapExecutionException(String message, ExecutionException exception) {
        Throwable cause = exception.getCause();
        if (cause instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        return new RuntimeException(message, cause);
    }

    public void apply(List<TileInfo> tileInfos) {
        if (tileInfos == null || tileInfos.isEmpty()) {
            return;
        }
        List<TileInfo> validTileInfos = tileInfos.stream().filter(tileInfo -> tileInfo != null && tileInfo.getTempPath() != null).toList();
        if (validTileInfos.isEmpty()) {
            return;
        }

        TextureCorrectionManager globalManager = new TextureCorrectionManager();
        Set<String> analyzedTexturePaths = analyzeTiles(validTileInfos, globalManager);
        if (globalManager.getSampledPixels() == 0) {
            log.warn("No texture pixels sampled. Texture correction skipped.");
            return;
        }
        if (analyzedTexturePaths.isEmpty()) {
            log.warn("No diffuse texture paths found. Texture correction skipped.");
            return;
        }

        TextureCorrectionParameters params = globalManager.estimateCorrectionParams();
        IdyllicLookParameters idyllicParams = globalManager.estimateIdyllicLookParams();
        log.info("Texture correction params: {}", params);
        log.info("meanLum = {}, stddevLum = {}, meanSat = {}", globalManager.getMeanLuminance(), globalManager.getStdDevLuminance(), globalManager.getMeanSaturation());
        log.info("p05 = {}, p50 = {}, p95 = {}", globalManager.getLuminancePercentile(0.05), globalManager.getLuminancePercentile(0.50), globalManager.getLuminancePercentile(0.95));
        if (!params.enabled) {
            log.info("Texture correction skipped: correction not needed.");
            return;
        }

        correctTextures(filterTempTextures(analyzedTexturePaths), params, idyllicParams);
    }

    /**
     * Keeps only the textures inside the temp directory, so a source texture is never overwritten.
     */
    private List<String> filterTempTextures(Set<String> texturePaths) {
        Path tempRoot = Path.of(GlobalOptions.getInstance().getTempPath()).toAbsolutePath().normalize();
        List<String> result = new ArrayList<>(texturePaths.size());
        for (String texturePath : texturePaths) {
            if (Path.of(texturePath).startsWith(tempRoot)) {
                result.add(texturePath);
            } else {
                log.warn("[WARN] HDR correction skipped for a texture outside the temp directory: {}", texturePath);
            }
        }
        return result;
    }

    private Set<String> analyzeTiles(List<TileInfo> tileInfos, TextureCorrectionManager globalManager) {
        int realThreadCount = Math.min(tileInfos.size(), analysisThreadCount);
        log.info("HDR analyzing {} scenes using {} threads", tileInfos.size(), realThreadCount);

        ExecutorService executor = Executors.newFixedThreadPool(realThreadCount, new NamedThreadFactory("hdr-analysis"));
        // merged in submission order: the statistics are floating-point sums, so the order changes the correction
        List<Future<TextureAnalysisResult>> futures = new ArrayList<>();
        for (TileInfo tileInfo : tileInfos) {
            futures.add(executor.submit(() -> analyzeSingleTile(tileInfo)));
        }
        executor.shutdown();

        Set<String> analyzedTexturePaths = new LinkedHashSet<>();
        try {
            for (int i = 0; i < tileInfos.size(); i++) {
                TextureAnalysisResult result = futures.get(i).get();
                if (result != null) {
                    globalManager.mergeFrom(result.manager());
                    analyzedTexturePaths.addAll(result.texturePaths());
                }
                int completed = i + 1;
                if (completed == 1 || completed == tileInfos.size() || completed % 10 == 0) {
                    log.info("HDR analyzed scenes: {} / {}", completed, tileInfos.size());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
            throw new RuntimeException("HDR texture analysis interrupted", e);
        } catch (ExecutionException e) {
            executor.shutdownNow();
            throw unwrapExecutionException("Failed to analyze HDR textures", e);
        }
        return analyzedTexturePaths;
    }

    private TextureAnalysisResult analyzeSingleTile(TileInfo tileInfo) {
        Path path = tileInfo.getTempPath();
        TextureCorrectionManager localManager = new TextureCorrectionManager();
        Set<String> localTexturePaths = new LinkedHashSet<>();
        GaiaExtractor extractor = new GaiaExtractor();
        GaiaSet gaiaSet = null;
        GaiaScene scene = null;
        try {
            gaiaSet = GaiaSet.readFile(path);
            if (gaiaSet == null) {
                return new TextureAnalysisResult(localManager, localTexturePaths);
            }
            scene = new GaiaScene(gaiaSet);
            List<GaiaMaterial> materials = scene.getMaterials();
            if (materials == null || materials.isEmpty()) {
                return new TextureAnalysisResult(localManager, localTexturePaths);
            }
            List<GaiaPrimitive> primitives = extractor.extractAllPrimitives(scene);
            if (primitives == null || primitives.isEmpty()) {
                return new TextureAnalysisResult(localManager, localTexturePaths);
            }

            // group the primitives by texture, then load and analyze one texture at a time
            Map<String, TextureAnalysisGroup> groupsByTexturePath = collectTextureAnalysisGroups(primitives, materials, path);
            for (Map.Entry<String, TextureAnalysisGroup> entry : groupsByTexturePath.entrySet()) {
                String normalizedPath = entry.getKey();
                TextureAnalysisGroup group = entry.getValue();
                if (group == null || group.texture() == null || group.primitives() == null || group.primitives().isEmpty()) {
                    continue;
                }

                GaiaTexture texture = group.texture();
                BufferedImage image = null;
                try {
                    image = texture.getBufferedImage();
                    if (image == null) {
                        log.warn("Failed to load HDR analysis texture: {}", normalizedPath);
                        continue;
                    }
                    TextureCorrectionManager.TexturePixelData pixelData = TextureCorrectionManager.createPixelData(image);
                    if (pixelData == null) {
                        continue;
                    }
                    for (GaiaPrimitive primitive : group.primitives()) {
                        if (primitive == null || primitive.getVertices() == null || primitive.getVertices().isEmpty()) {
                            continue;
                        }
                        analyzeTriangles(primitive, primitive.getVertices(), pixelData, localManager);
                    }
                    localTexturePaths.add(normalizedPath);
                } finally {
                    // release the image before the next texture is loaded
                    texture.deleteBufferedImage();
                    if (image != null) {
                        image.flush();
                    }
                }
            }
            return new TextureAnalysisResult(localManager, localTexturePaths);
        } catch (IOException e) {
            throw new RuntimeException("Failed to read GaiaSet: " + path, e);
        } finally {
            if (scene != null) {
                scene.clear();
            }
            if (gaiaSet != null) {
                gaiaSet.clear();
            }
        }
    }

    private Map<String, TextureAnalysisGroup> collectTextureAnalysisGroups(List<GaiaPrimitive> primitives, List<GaiaMaterial> materials, Path scenePath) {
        Map<String, TextureAnalysisGroup> result = new LinkedHashMap<>();
        for (GaiaPrimitive primitive : primitives) {
            if (primitive == null || primitive.getVertices() == null || primitive.getVertices().isEmpty()) {
                continue;
            }
            int materialId = primitive.getMaterialIndex();
            if (materialId < 0 || materialId >= materials.size()) {
                log.error("Invalid material index {} in scene {}", materialId, scenePath);
                continue;
            }
            GaiaTexture diffuseTexture = getFirstDiffuseTexture(materials.get(materialId));
            if (diffuseTexture == null) {
                continue;
            }
            String fullPath = diffuseTexture.getFullPath();
            if (fullPath == null || fullPath.isBlank()) {
                continue;
            }
            String normalizedPath = Path.of(fullPath).toAbsolutePath().normalize().toString();
            result.computeIfAbsent(normalizedPath, ignored -> new TextureAnalysisGroup(diffuseTexture, new ArrayList<>())).primitives().add(primitive);
        }
        return result;
    }

    private void analyzeTriangles(GaiaPrimitive primitive, List<GaiaVertex> vertices, TextureCorrectionManager.TexturePixelData pixelData, TextureCorrectionManager localManager) {
        List<GaiaSurface> surfaces = primitive.getSurfaces();
        if (surfaces == null || surfaces.isEmpty()) {
            return;
        }
        int verticesCount = vertices.size();
        for (GaiaSurface surface : surfaces) {
            if (surface == null || surface.getFaces() == null) {
                continue;
            }
            for (GaiaFace face : surface.getFaces()) {
                if (face == null) {
                    continue;
                }
                int[] indices = face.getIndices();
                if (indices == null || indices.length < 3) {
                    continue;
                }
                for (int triangle = 1; triangle < indices.length - 1; triangle++) {
                    int index0 = indices[0];
                    int index1 = indices[triangle];
                    int index2 = indices[triangle + 1];
                    if (!isValidIndex(index0, verticesCount) || !isValidIndex(index1, verticesCount) || !isValidIndex(index2, verticesCount)) {
                        continue;
                    }
                    GaiaVertex vertex0 = vertices.get(index0);
                    GaiaVertex vertex1 = vertices.get(index1);
                    GaiaVertex vertex2 = vertices.get(index2);
                    if (vertex0 == null || vertex1 == null || vertex2 == null) {
                        continue;
                    }
                    Vector2d uv0 = vertex0.getTexcoords();
                    Vector2d uv1 = vertex1.getTexcoords();
                    Vector2d uv2 = vertex2.getTexcoords();
                    if (uv0 == null || uv1 == null || uv2 == null) {
                        continue;
                    }
                    localManager.addStatisticsByUvTriangle(pixelData, uv0, uv1, uv2);
                }
            }
        }
    }

    private void correctTextures(List<String> texturePaths, TextureCorrectionParameters params, IdyllicLookParameters idyllicParams) {
        if (texturePaths.isEmpty()) {
            return;
        }
        int realThreadCount = Math.min(texturePaths.size(), correctionThreadCount);
        log.info("HDR correcting {} textures using {} threads", texturePaths.size(), realThreadCount);

        ExecutorService executor = Executors.newFixedThreadPool(realThreadCount, new NamedThreadFactory("hdr-correction"));
        CompletionService<Path> completionService = new ExecutorCompletionService<>(executor);
        for (String fullPath : texturePaths) {
            completionService.submit(() -> correctSingleTexture(fullPath, params, idyllicParams));
        }
        executor.shutdown();

        try {
            for (int i = 0; i < texturePaths.size(); i++) {
                Path correctedPath = completionService.take().get();
                int completed = i + 1;
                if (completed == 1 || completed == texturePaths.size() || completed % 10 == 0) {
                    log.info("HDR corrected textures: {} / {}. Last: {}", completed, texturePaths.size(), correctedPath);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
            throw new RuntimeException("HDR texture correction interrupted", e);
        } catch (ExecutionException e) {
            executor.shutdownNow();
            throw unwrapExecutionException("Failed to correct HDR texture", e);
        }
    }

    private Path correctSingleTexture(String fullPath, TextureCorrectionParameters params, IdyllicLookParameters idyllicParams) {
        Path imagePath = Path.of(fullPath);
        if (!Files.exists(imagePath)) {
            log.warn("Texture file does not exist: {}", imagePath);
            return imagePath;
        }

        BufferedImage image = null;
        BufferedImage correctedImage = null;
        try {
            image = ImageIO.read(imagePath.toFile());
            if (image == null) {
                log.warn("Failed to read texture image: {}", imagePath);
                return imagePath;
            }

            // correctImage() only uses the estimated parameters, so every task can use its own manager
            TextureCorrectionManager correctionWorker = new TextureCorrectionManager();
            correctedImage = correctionWorker.correctImage(image, params, SunnyLookParameters.disabled(), idyllicParams);
            if (correctedImage == null) {
                return imagePath;
            }

            String formatName = getImageFormatName(imagePath);
            if (formatName == null) {
                log.warn("Unknown image format. Texture skipped: {}", imagePath);
                return imagePath;
            }
            boolean written = ImageIO.write(correctedImage, formatName, imagePath.toFile());
            if (!written) {
                throw new IOException("No ImageIO writer found for format: " + formatName);
            }
            return imagePath;
        } catch (IOException e) {
            throw new RuntimeException("Failed to correct texture image: " + imagePath, e);
        } finally {
            if (image != null) {
                image.flush();
            }
            if (correctedImage != null && correctedImage != image) {
                correctedImage.flush();
            }
        }
    }

    private record TextureAnalysisGroup(GaiaTexture texture, List<GaiaPrimitive> primitives) {}

    private record TextureAnalysisResult(TextureCorrectionManager manager, Set<String> texturePaths) {}

    private static final class NamedThreadFactory implements ThreadFactory {
        private final String prefix;
        private final AtomicInteger counter = new AtomicInteger();

        private NamedThreadFactory(String prefix) {
            this.prefix = prefix;
        }

        @Override
        public Thread newThread(Runnable runnable) {
            return new Thread(runnable, prefix + "-" + counter.incrementAndGet());
        }
    }
}
