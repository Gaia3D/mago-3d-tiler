package com.gaia3d.local.release;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gaia3d.local.MagoTestConfig;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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

        List<JsonNode> materials = readOutputMaterials(output);
        materials.forEach(material -> log.info("[Material] {} {}", name, material));
        return materials;
    }

    private static List<JsonNode> readOutputMaterials(File output) throws IOException {
        List<JsonNode> materials = new ArrayList<>();
        try (Stream<Path> files = Files.walk(output.toPath().resolve("data"))) {
            for (Path glb : files.filter(path -> path.toString().endsWith(".glb")).toList()) {
                materials.addAll(readMaterials(glb));
            }
        }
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

    @Test
    void cityGmlAppearance() throws IOException {
        // the railway sample ships without its appearances folder, so each texture gets a placeholder image (#118)
        File source = MagoTestConfig.getInputPath("B53-railway-citygml/Railway_Scene_v3.gml");
        Assumptions.assumeTrue(source.isFile(), "sample not found: " + source);
        File input = MagoTestConfig.getOutputPath("material/citygml-railway-input");
        Files.createDirectories(input.toPath());
        Files.copy(source.toPath(), input.toPath().resolve(source.getName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Set<String> imageUris = new TreeSet<>();
        Matcher matcher = Pattern.compile("<app:imageURI>([^<]+)</app:imageURI>").matcher(Files.readString(source.toPath()));
        while (matcher.find()) {
            imageUris.add(matcher.group(1).trim());
        }
        Assertions.assertFalse(imageUris.isEmpty(), "no textures in the sample");
        for (String imageUri : imageUris) {
            File image = new File(input, imageUri);
            Files.createDirectories(image.getParentFile().toPath());
            BufferedImage placeholder = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = placeholder.createGraphics();
            graphics.setColor(new Color(imageUri.hashCode() & 0xFFFFFF));
            graphics.fillRect(0, 0, 32, 32);
            graphics.dispose();
            ImageIO.write(placeholder, "jpg", image);
        }

        File output = MagoTestConfig.getOutputPath("material/citygml-railway");
        MagoTestConfig.execute(new String[]{"-i", input.getAbsolutePath(), "-o", output.getAbsolutePath(), "-c", "3068"}, true);
        List<JsonNode> materials = readOutputMaterials(output);
        long textured = materials.stream().filter(material -> material.path("pbrMetallicRoughness").has("baseColorTexture")).count();
        long colored = materials.stream().filter(material -> !material.path("pbrMetallicRoughness").has("baseColorTexture")
                && material.path("pbrMetallicRoughness").has("baseColorFactor")).count();
        System.out.printf("[CityGML] %d texture images, %d textured and %d colored materials in the output%n", imageUris.size(), textured, colored);
        Assertions.assertTrue(textured > 0, "textures lost");
    }
}
