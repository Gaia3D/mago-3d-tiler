package com.gaia3d.local.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gaia3d.local.MagoTestConfig;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Material properties of the glTF sample models must survive conversion and batching (#119).
 */
@Tag("smoke")
@Slf4j
class MaterialReleaseTest {
    private static final String SAMPLES = MagoTestConfig.DATA_PATH + "/offical-samples/glTF-Sample-Models-main/2.0";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static List<JsonNode> convert(String name) throws IOException {
        File sample = new File(SAMPLES + "/" + name + "/glTF-Binary/" + name + ".glb");
        Assumptions.assumeTrue(sample.isFile(), "sample not found: " + sample);
        File input = MagoTestConfig.getOutputPath("material/" + name + "-input");
        Files.createDirectories(input.toPath());
        Files.copy(sample.toPath(), input.toPath().resolve(sample.getName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        File output = MagoTestConfig.getOutputPath("material/" + name);
        MagoTestConfig.execute(new String[]{"-i", input.getAbsolutePath(), "-o", output.getAbsolutePath()}, true);

        List<JsonNode> materials = new ArrayList<>();
        try (Stream<Path> files = Files.walk(output.toPath().resolve("data"))) {
            for (Path glb : files.filter(path -> path.toString().endsWith(".glb")).toList()) {
                materials.addAll(readMaterials(glb));
            }
        }
        materials.forEach(material -> log.info("[Material] {} {}", name, material));
        return materials;
    }

    private static List<JsonNode> readMaterials(Path glb) throws IOException {
        ByteBuffer buffer = ByteBuffer.wrap(Files.readAllBytes(glb)).order(ByteOrder.LITTLE_ENDIAN);
        int jsonLength = buffer.getInt(12);
        JsonNode gltf = MAPPER.readTree(new String(buffer.array(), 20, jsonLength, java.nio.charset.StandardCharsets.UTF_8));
        List<JsonNode> materials = new ArrayList<>();
        gltf.path("materials").forEach(materials::add);
        return materials;
    }

    @Test
    void alphaModesAndDoubleSided() throws IOException {
        List<JsonNode> materials = convert("AlphaBlendModeTest");
        List<String> alphaModes = materials.stream().map(material -> material.path("alphaMode").asText("OPAQUE")).distinct().sorted().toList();
        Assertions.assertEquals(List.of("BLEND", "MASK", "OPAQUE"), alphaModes, "alpha modes");
        Assertions.assertTrue(materials.stream().anyMatch(material -> material.path("doubleSided").asBoolean()), "doubleSided lost");
        List<Double> cutoffs = materials.stream().filter(material -> material.has("alphaCutoff"))
                .map(material -> Math.round(material.get("alphaCutoff").asDouble() * 100) / 100.0).distinct().sorted().toList();
        Assertions.assertEquals(List.of(0.25, 0.5, 0.75), cutoffs, "alpha cutoffs");
    }

    @Test
    void pbrMaps() throws IOException {
        List<JsonNode> materials = convert("DamagedHelmet");
        Assertions.assertTrue(materials.stream().allMatch(material -> material.has("normalTexture")), "normal map lost");
        Assertions.assertTrue(materials.stream().allMatch(material -> material.has("occlusionTexture")), "occlusion map lost");
        Assertions.assertTrue(materials.stream().allMatch(material -> material.has("emissiveTexture")), "emissive map lost");
        Assertions.assertTrue(materials.stream().allMatch(material -> material.path("pbrMetallicRoughness").has("metallicRoughnessTexture")), "metallic-roughness map lost");
    }

    @Test
    void metallicRoughnessFactors() throws IOException {
        // the spheres vary metallic and roughness by texture; the factors stay 1 so the map applies as is
        List<JsonNode> materials = convert("MetalRoughSpheres");
        Assertions.assertTrue(materials.stream().allMatch(material -> material.path("pbrMetallicRoughness").has("metallicRoughnessTexture")), "metallic-roughness map lost");
        Assertions.assertTrue(materials.stream().allMatch(material -> material.path("pbrMetallicRoughness").path("metallicFactor").asDouble() == 1.0), "metallic factor");
    }
}
