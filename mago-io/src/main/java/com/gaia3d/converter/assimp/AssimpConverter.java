package com.gaia3d.converter.assimp;

import com.gaia3d.basic.geometry.GaiaBoundingBox;
import com.gaia3d.basic.model.*;
import com.gaia3d.basic.temp.GaiaSceneTempGroup;
import com.gaia3d.basic.types.FormatType;
import com.gaia3d.basic.types.TextureType;
import com.gaia3d.converter.Converter;

import com.gaia3d.util.ImageUtils;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.io.FilenameUtils;
import org.joml.Matrix3d;
import org.joml.Matrix4d;
import org.joml.Vector2d;
import org.joml.Vector3d;
import org.joml.Vector4d;
import org.lwjgl.PointerBuffer;
import org.lwjgl.assimp.*;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A class that converts a file to a GaiaScene object using Assimp.
 */
@Slf4j
@AllArgsConstructor
public class AssimpConverter implements Converter {

    public final int DEFAULT_FLAGS = Assimp.aiProcess_Triangulate | Assimp.aiProcess_SortByPType;
    private final AssimpConverterOptions options;

    public List<GaiaScene> load(String filePath) {
        return load(new File(filePath));
    }

    public List<GaiaScene> load(Path filePath) {
        return load(filePath.toFile());
    }

    public List<GaiaScene> load(File file) throws RuntimeException {
        if (file == null || !file.isFile()) {
            String path = file == null ? "null" : file.getAbsolutePath();
            log.error("[ERROR] File does not exist or is not a regular file: {}", path);
            throw new RuntimeException("File does not exist or is not a regular file: " + path);
        }
        if (!Files.isReadable(file.toPath())) {
            log.error("[ERROR] File is not readable: {}", file.getAbsolutePath());
            throw new RuntimeException("File is not readable: " + file.getAbsolutePath());
        }

        String path = file.getAbsolutePath().replace(file.getName(), "");

        AIScene aiScene = Assimp.aiImportFile(file.getAbsolutePath(), getImportFlags());

        if (aiScene == null) {
            log.error("[ERROR] Assimp failed to load file: {}", file.getAbsolutePath());
            return new ArrayList<>();
        }

        List<GaiaScene> gaiaScenes = new ArrayList<>();
        if (options.isSplitByNode()) {
            gaiaScenes = convertScenes(file, aiScene, path);
        } else {
            GaiaScene gaiaScene = convertScene(aiScene, path, file.getName());
            gaiaScene.setOriginalPath(file.toPath());

            GaiaAttribute attribute = new GaiaAttribute();
            attribute.setIdentifier(UUID.randomUUID());
            attribute.setFileName(file.getName());
            attribute.setNodeName(gaiaScene.getNodes().get(0).getName());
            gaiaScene.setAttribute(attribute);

            gaiaScenes.add(gaiaScene);
        }
        Assimp.aiReleaseImport(aiScene);
        return gaiaScenes;
    }

    int getImportFlags() {
        int flags = DEFAULT_FLAGS;
        if (options.isCalculateTangentSpace()) {
            flags |= Assimp.aiProcess_CalcTangentSpace;
        }
        return flags;
    }

    @Override
    public List<GaiaSceneTempGroup> convertTemp(File input, File output) {
        return null;
    }

    private Matrix4d convertMatrix4dFromAIMatrix4x4(AIMatrix4x4 aiMatrix4x4) {
        Matrix4d matrix4 = new Matrix4d();
        matrix4.m00(aiMatrix4x4.a1());
        matrix4.m01(aiMatrix4x4.b1());
        matrix4.m02(aiMatrix4x4.c1());
        matrix4.m03(aiMatrix4x4.d1());
        matrix4.m10(aiMatrix4x4.a2());
        matrix4.m11(aiMatrix4x4.b2());
        matrix4.m12(aiMatrix4x4.c2());
        matrix4.m13(aiMatrix4x4.d2());
        matrix4.m20(aiMatrix4x4.a3());
        matrix4.m21(aiMatrix4x4.b3());
        matrix4.m22(aiMatrix4x4.c3());
        matrix4.m23(aiMatrix4x4.d3());
        matrix4.m30(aiMatrix4x4.a4());
        matrix4.m31(aiMatrix4x4.b4());
        matrix4.m32(aiMatrix4x4.c4());
        matrix4.m33(aiMatrix4x4.d4());
        return matrix4;
    }

    private void getAllNodes(List<GaiaNode> nodes, GaiaNode node, Matrix4d parentTransform) {
        Matrix4d selfTransform = new Matrix4d(node.getTransformMatrix());
        if (parentTransform != null) {
            parentTransform.mul(selfTransform, selfTransform);
            node.setTransformMatrix(selfTransform);
        }

        for (GaiaNode child : node.getChildren()) {
            getAllNodes(nodes, child, selfTransform);
        }

        if (!node.getMeshes().isEmpty()) {
            nodes.add(node);
        }
    }

    /**
     * Multiple scenes can be present in a single file, such as glTF files.
     */
    private List<GaiaScene> convertScenes(File file, AIScene aiScene, String filePath) {
        String fileName = file.getName();
        Path originalPath = file.toPath();

        FormatType formatType = FormatType.requireFromExtension(FilenameUtils.getExtension(fileName));
        GaiaScene gaiaScene = new GaiaScene();

        AINode aiNode = aiScene.mRootNode();
        List<String> embeddedTextures = getEmbeddedTexturePath(aiScene, filePath, fileName);

        // convert materials
        int numMaterials = aiScene.mNumMaterials();
        PointerBuffer aiMaterials = aiScene.mMaterials();
        for (int i = 0; i < numMaterials; i++) {
            assert aiMaterials != null;
            AIMaterial aiMaterial = AIMaterial.create(aiMaterials.get(i));
            gaiaScene.getMaterials().add(processMaterial(aiMaterial, filePath, embeddedTextures, formatType));
        }

        assert aiNode != null;
        GaiaNode node = processNode(gaiaScene, aiScene, aiNode, null, formatType);
        Matrix4d axisConversion = formatType == FormatType.FBX ? fbxAxisConversion(aiScene) : null;
        List<GaiaScene> gaiaScenes = new ArrayList<>();
        for (GaiaNode childNode : node.getChildren()) {
            GaiaScene newScene = new GaiaScene();
            newScene.setOriginalPath(originalPath);

            List<GaiaMaterial> materials = gaiaScene.getMaterials();
            materials = materials.stream().map(GaiaMaterial::clone).collect(Collectors.toList());
            newScene.setMaterials(materials);
            gaiaScenes.add(newScene);

            Matrix4d transformMatrix = new Matrix4d(node.getTransformMatrix());

            GaiaNode rootNode = new GaiaNode();
            if (axisConversion != null) {
                rootNode.setTransformMatrix(new Matrix4d(axisConversion));
            }
            node.setName(node.getName());
            node.setParent(null);
            node.setTransformMatrix(new Matrix4d().identity());
            rootNode.recalculateTransform();

            GaiaAttribute attribute = new GaiaAttribute();
            attribute.setIdentifier(UUID.randomUUID());
            attribute.setFileName(file.getName());
            attribute.setNodeName(childNode.getName());
            newScene.setAttribute(attribute);

            childNode.setTransformMatrix(new Matrix4d().identity());
            List<GaiaNode> nodes = new ArrayList<>();
            nodes.add(childNode);
            rootNode.setChildren(nodes);
            newScene.getNodes().add(rootNode);

            GaiaBoundingBox boundingBox = rootNode.getBoundingBox(null);
            double geometricError = boundingBox.getLongestDistance();
            attribute.getAttributes().put("geometricError", String.valueOf(geometricError));
        }
        return gaiaScenes;
    }

    /**
     * Rotation from the axes an FBX file declares in its GlobalSettings (UpAxis, CoordAxis and their signs) to Z-up
     * with X to the right, or null when the file is already Z-up or declares nothing. Assimp keeps FBX geometry in
     * the file axes, so a Y-up FBX would otherwise lie on its side.
     */
    private Matrix4d fbxAxisConversion(AIScene aiScene) {
        AIMetaData metaData = aiScene.mMetaData();
        if (metaData == null) {
            return null;
        }
        Integer upAxis = metaDataInt(metaData, "UpAxis");
        Integer coordAxis = metaDataInt(metaData, "CoordAxis");
        if (upAxis == null || coordAxis == null) {
            return null;
        }
        Integer upSign = metaDataInt(metaData, "UpAxisSign");
        Integer coordSign = metaDataInt(metaData, "CoordAxisSign");
        Matrix4d rotation = axisConversion(upAxis, upSign == null ? 1 : upSign, coordAxis, coordSign == null ? 1 : coordSign);
        if (rotation != null) {
            log.info("[FBX] UpAxis {} CoordAxis {} converted to Z-up", "XYZ".charAt(upAxis), "XYZ".charAt(coordAxis));
        }
        return rotation;
    }

    /**
     * Rotation that maps the right axis to X and the up axis to Z (axes 0, 1, 2 = X, Y, Z; sign -1 for the negative
     * direction), or null when it is the identity or the axes are invalid.
     */
    static Matrix4d axisConversion(int upAxis, int upSign, int coordAxis, int coordSign) {
        if (upAxis == coordAxis || upAxis < 0 || upAxis > 2 || coordAxis < 0 || coordAxis > 2) {
            return null;
        }
        Vector3d up = new Vector3d().setComponent(upAxis, upSign < 0 ? -1.0 : 1.0);
        Vector3d right = new Vector3d().setComponent(coordAxis, coordSign < 0 ? -1.0 : 1.0);
        Vector3d forward = up.cross(right, new Vector3d());
        // rows map the file axes onto X (right), Y (up x right) and Z (up)
        Matrix3d rotation = new Matrix3d(right, forward, up).transpose();
        if (rotation.equals(new Matrix3d(), 1e-9)) {
            return null;
        }
        return new Matrix4d(rotation);
    }

    private static Integer metaDataInt(AIMetaData metaData, String key) {
        AIString.Buffer keys = metaData.mKeys();
        AIMetaDataEntry.Buffer values = metaData.mValues();
        for (int i = 0; i < metaData.mNumProperties(); i++) {
            if (!key.equals(keys.get(i).dataString())) {
                continue;
            }
            AIMetaDataEntry entry = values.get(i);
            ByteBuffer data = entry.mData(8);
            return switch (entry.mType()) {
                case Assimp.AI_INT32, Assimp.AI_UINT32 -> data.getInt(0);
                case Assimp.AI_UINT64, Assimp.AI_INT64 -> (int) data.getLong(0);
                case Assimp.AI_FLOAT -> Math.round(data.getFloat(0));
                case Assimp.AI_DOUBLE -> (int) Math.round(data.getDouble(0));
                default -> null;
            };
        }
        return null;
    }

    private GaiaScene convertScene(AIScene aiScene, String filePath, String fileName) {
        FormatType formatType = FormatType.requireFromExtension(FilenameUtils.getExtension(fileName));
        GaiaScene gaiaScene = new GaiaScene();
        AINode aiNode = aiScene.mRootNode();
        List<String> embeddedTextures = getEmbeddedTexturePath(aiScene, filePath, fileName);

        // convert materials
        int numMaterials = aiScene.mNumMaterials();
        PointerBuffer aiMaterials = aiScene.mMaterials();
        for (int i = 0; i < numMaterials; i++) {
            assert aiMaterials != null;
            AIMaterial aiMaterial = AIMaterial.create(aiMaterials.get(i));
            gaiaScene.getMaterials().add(processMaterial(aiMaterial, filePath, embeddedTextures, formatType));
        }

        assert aiNode != null;
        GaiaNode node = processNode(gaiaScene, aiScene, aiNode, null, formatType);

        assert node != null;
        Matrix4d rootTransform = node.getTransformMatrix();
        Matrix4d axisConversion = formatType == FormatType.FBX ? fbxAxisConversion(aiScene) : null;
        if (axisConversion != null) {
            rootTransform = axisConversion.mul(rootTransform, new Matrix4d());
        }

        node.setTransformMatrix(rootTransform);
        node.recalculateTransform();
        gaiaScene.getNodes().add(node);

        return gaiaScene;
    }

    private List<String> getEmbeddedTexturePath(AIScene aiScene, String filePath, String fileName) {
        String EMBEDDED_TEXTURES_DIR = "embedded_textures";
        List<String> embeddedTextures = new ArrayList<>();
        // embedded textures
        PointerBuffer aiTextures = aiScene.mTextures();
        String fileNameWithoutExtension = FilenameUtils.removeExtension(fileName);
        int numTextures = aiScene.mNumTextures();
        for (int i = 0; i < numTextures; i++) {
            File path = new File(filePath, EMBEDDED_TEXTURES_DIR);
            if (path.mkdirs()) {
                log.debug("Embedded Textures Directory Created: {}", path.getAbsolutePath());
            }

            assert aiTextures != null;
            AITexture aiTexture = AITexture.create(aiTextures.get(i));

            ByteBuffer buffer = aiTexture.pcDataCompressed();
            String ext = aiTexture.achFormatHintString();

            AIString pathName = aiTexture.mFilename();
            String filename = pathName.dataString();
            if (filename.isEmpty()) {
                filename = fileNameWithoutExtension + "_extracted_" + i + "." + ext;
            } else {
                // 3MF names keep their extension ("/3D/Textures/3.png"); others get the format hint appended
                filename = new File(filename).getName();
                if (!ext.isEmpty() && !filename.toLowerCase().endsWith("." + ext.toLowerCase())) {
                    filename += "." + ext;
                }
            }

            try (BufferedOutputStream stream = new BufferedOutputStream(new FileOutputStream(new File(path, filename)))) {
                byte[] bytes = new byte[buffer.capacity()];
                buffer.get(bytes);
                stream.write(bytes);
            } catch (IOException e) {
                log.error("[ERROR] : {}", e);
            }
            embeddedTextures.add(filename);
        }
        return embeddedTextures;
    }

    private GaiaMaterial processMaterial(AIMaterial aiMaterial, String path, List<String> embeddedTextures, FormatType formatType) {
        GaiaMaterial material = new GaiaMaterial();

        String alphaMode = "OPAQUE";
        float alphaCutoff = 0.5f;
        float shininess = 0.0f;
        float roughness = 0.0f;
        float opacity = 1.0f;
        boolean doubleSided = false;
        float metallic = -1.0f;
        int properties = aiMaterial.mNumProperties();
        for (int i = 0; i < properties; i++) {
            long address = aiMaterial.mProperties().get(i);

            AIMaterialProperty aiMaterialProperty = AIMaterialProperty.create(address);

            ByteBuffer buffer = aiMaterialProperty.mData();
            byte[] data = new byte[aiMaterialProperty.mDataLength()];
            buffer.get(data);

            //log.info(aiMaterialProperty.mKey().dataString());
            String propertyKey = aiMaterialProperty.mKey().dataString();
            String normalizedPropertyKey = propertyKey.toLowerCase(Locale.ROOT);
            if (normalizedPropertyKey.contains("opacity")) {
                ByteBuffer byteBuffer = ByteBuffer.wrap(data);
                byteBuffer.order(ByteOrder.LITTLE_ENDIAN);
                float opacityValue = byteBuffer.getFloat();
                if (opacityValue < 1.0f) {
                    opacity = opacityValue;
                }
            } else if (normalizedPropertyKey.contains("alphamode")) {
                String value = new String(data, StandardCharsets.UTF_8);
                value = value.toUpperCase().trim();

                if (value.contains("OPAQUE")) {
                    alphaMode = "OPAQUE";
                } else if (value.contains("MASK")) {
                    alphaMode = "MASK";
                } else if (value.contains("BLEND")) {
                    alphaMode = "BLEND";
                }
            } else if (normalizedPropertyKey.contains("alphacutoff")) {
                ByteBuffer byteBuffer = ByteBuffer.wrap(data);
                byteBuffer.order(ByteOrder.LITTLE_ENDIAN);
                float value = byteBuffer.getFloat();
                if (value < 1.0f) {
                    alphaCutoff = value;
                }
            } else if (normalizedPropertyKey.contains("shininess")) {
                ByteBuffer byteBuffer = ByteBuffer.wrap(data);
                byteBuffer.order(ByteOrder.LITTLE_ENDIAN);
                float value = byteBuffer.getFloat();
                if (value < 1.0f) {
                    shininess = value;
                }
            } else if (normalizedPropertyKey.contains("metallicfactor")) {
                ByteBuffer byteBuffer = ByteBuffer.wrap(data);
                byteBuffer.order(ByteOrder.LITTLE_ENDIAN);
                metallic = byteBuffer.getFloat();
            } else if (normalizedPropertyKey.contains("roughness")) {
                ByteBuffer byteBuffer = ByteBuffer.wrap(data);
                byteBuffer.order(ByteOrder.LITTLE_ENDIAN);
                float value = byteBuffer.getFloat();
                if (value < 1.0f) {
                    roughness = value;
                }
            } else if (normalizedPropertyKey.contains("twosided") || normalizedPropertyKey.contains("two_sided") || normalizedPropertyKey.contains("doublesided")) {
                doubleSided = parseBooleanMaterialProperty(data);
            }
        }

        Vector4d diffVector4d;
        AIColor4D diffColor = AIColor4D.create();
        int diffResult = Assimp.aiGetMaterialColor(aiMaterial, Assimp.AI_MATKEY_COLOR_DIFFUSE, Assimp.aiTextureType_NONE, 0, diffColor);
        if (diffResult == 0) {
            double alpha = diffColor.a();
            if (0.0f < opacity && opacity < 1.0f) {
                alpha = opacity;
            }
            diffVector4d = new Vector4d(diffColor.r(), diffColor.g(), diffColor.b(), alpha);
            material.setDiffuseColor(diffVector4d);
        }

        Vector4d ambientVector4d;
        AIColor4D ambientColor = AIColor4D.create();
        int ambientResult = Assimp.aiGetMaterialColor(aiMaterial, Assimp.AI_MATKEY_COLOR_AMBIENT, Assimp.aiTextureType_NONE, 0, ambientColor);
        if (ambientResult == 0) {
            ambientVector4d = new Vector4d(ambientColor.r(), ambientColor.g(), ambientColor.b(), ambientColor.a());
            material.setAmbientColor(ambientVector4d);
        }

        Vector4d specVector4d;
        AIColor4D specColor = AIColor4D.create();
        int specResult = Assimp.aiGetMaterialColor(aiMaterial, Assimp.AI_MATKEY_COLOR_SPECULAR, Assimp.aiTextureType_NONE, 0, specColor);
        if (specResult == 0) {
            specVector4d = new Vector4d(specColor.r(), specColor.g(), specColor.b(), specColor.a());
            material.setSpecularColor(specVector4d);
        }

        AIColor4D emissiveColor = AIColor4D.create();
        if (Assimp.aiGetMaterialColor(aiMaterial, Assimp.AI_MATKEY_COLOR_EMISSIVE, Assimp.aiTextureType_NONE, 0, emissiveColor) == 0) {
            material.setEmissiveColor(new Vector4d(emissiveColor.r(), emissiveColor.g(), emissiveColor.b(), 1.0));
        }
        if (metallic >= 0.0f) {
            material.setMetallic(metallic);
        }

        if (shininess > 0.0f) {
            material.setShininess(shininess);
        }
        if (roughness > 0.0f) {
            material.setRoughness(roughness);
        }
        material.setDoubleSided(doubleSided);
        switch (alphaMode) {
            case "OPAQUE":
                material.setBlend(false);
                material.setOpaque(true);
                break;
            case "MASK":
                material.setBlend(false);
                material.setOpaque(false);
                material.setAlphaCutoff(alphaCutoff);
                break;
            case "BLEND":
                material.setBlend(true);
                material.setOpaque(false);
                material.setAlphaCutoff(alphaCutoff);
                break;
        }
        AIString diffPath = AIString.calloc();
        Assimp.aiGetMaterialTexture(aiMaterial, Assimp.aiTextureType_DIFFUSE, 0, diffPath, (IntBuffer) null, null, null, null, null, null);
        String diffTexPath = diffPath.dataString();

        AIString ambientPath = AIString.calloc();
        Assimp.aiGetMaterialTexture(aiMaterial, Assimp.aiTextureType_AMBIENT, 0, ambientPath, (IntBuffer) null, null, null, null, null, null);
        String ambientTexPath = ambientPath.dataString();

        AIString specularPath = AIString.calloc();
        Assimp.aiGetMaterialTexture(aiMaterial, Assimp.aiTextureType_SPECULAR, 0, specularPath, (IntBuffer) null, null, null, null, null, null);
        String specularTexPath = specularPath.dataString();

        AIString shininessPath = AIString.calloc();
        Assimp.aiGetMaterialTexture(aiMaterial, Assimp.aiTextureType_SHININESS, 0, shininessPath, (IntBuffer) null, null, null, null, null, null);
        String shininessTexPath = shininessPath.dataString();

        AIString normalPath = AIString.calloc();
        Assimp.aiGetMaterialTexture(aiMaterial, Assimp.aiTextureType_NORMALS, 0, normalPath, (IntBuffer) null, null, null, null, null, null);
        String normalTexPath = normalPath.dataString();

        File parentPath = new File(path);
        if (!diffTexPath.isEmpty()) {
            material.setName(diffTexPath);

            List<GaiaTexture> textures = new ArrayList<>();
            GaiaTexture texture = new GaiaTexture();
            texture.setType(TextureType.DIFFUSE);
            texture.setParentPath(path);

            // embedded texture check
            if (diffTexPath.startsWith("*")) {
                String embeddedTexturePath = embeddedTexture(diffTexPath, embeddedTextures);
                log.debug("Original Texture Path: {}", diffTexPath);
                log.debug("Embedded Texture Path: {}", embeddedTexturePath);
                diffTexPath = "embedded_textures" + File.separator + embeddedTexturePath;
            } else {
                File filePath = new File(diffTexPath);
                String fileName = filePath.getName();
                String embeddedTexturePath = "embedded_textures" + File.separator + fileName;
                File inputFile = new File(parentPath, embeddedTexturePath);
                if (inputFile.exists() && inputFile.isFile()) {
                    log.debug("Original Texture Path: {}", diffTexPath);
                    log.debug("Corrected Texture Path: {}", embeddedTexturePath);
                    diffTexPath = embeddedTexturePath;
                }
            }

            File file = ImageUtils.getChildFile(parentPath, diffTexPath);
            if (file != null && file.exists() && file.isFile()) {
                texture.setPath(ImageUtils.getChildPath(parentPath, diffTexPath));
            } else {
                log.warn("[WARN] Diffuse Texture is not found: {}", diffTexPath);
                texture.setPath(diffTexPath);
            }
            textures.add(texture);
            material.getTextures().put(texture.getType(), textures);

            // OBJ viewers (3ds Max, Blender) show map_Kd as is; the Kd beside it (0.588 by 3ds Max default) only tints
            // untextured surfaces, so multiplying it into baseColorFactor darkens the texture
            if (formatType == FormatType.OBJ) {
                material.setDiffuseColor(new Vector4d(1.0, 1.0, 1.0, material.getDiffuseColor().w));
            }
        } else {
            material.setName("NoTexture");
            List<GaiaTexture> textures = new ArrayList<>();
            material.getTextures().put(TextureType.DIFFUSE, textures);
        }

        List<GaiaTexture> textures;
        if (!ambientTexPath.isEmpty()) {
            textures = new ArrayList<>();
            GaiaTexture texture = new GaiaTexture();
            texture.setType(TextureType.AMBIENT);
            texture.setPath(ambientTexPath);
            texture.setParentPath(path);

            // embedded texture check
            if (ambientTexPath.startsWith("*")) {
                String embeddedTexturePath = embeddedTexture(ambientTexPath, embeddedTextures);
                log.debug("Original Texture Path: {}", ambientTexPath);
                log.debug("Embedded Texture Path: {}", embeddedTexturePath);
                ambientTexPath = "embedded_textures" + File.separator + embeddedTexturePath;
            } else {
                File filePath = new File(ambientTexPath);
                String fileName = filePath.getName();
                String embeddedTexturePath = "embedded_textures" + File.separator + fileName;
                File inputFile = new File(parentPath, embeddedTexturePath);
                if (inputFile.exists() && inputFile.isFile()) {
                    log.debug("Original Texture Path: {}", ambientTexPath);
                    log.debug("Corrected Texture Path: {}", embeddedTexturePath);
                    ambientTexPath = embeddedTexturePath;
                }
            }

            File file = ImageUtils.getChildFile(parentPath, ambientTexPath);
            if (file != null && file.exists() && file.isFile()) {
                texture.setPath(ImageUtils.getChildPath(parentPath, ambientTexPath));
            } else {
                log.warn("[WARN] Ambient Texture is not found: {}", ambientTexPath);
                texture.setPath(ambientTexPath);
            }
            textures.add(texture);
            material.getTextures().put(texture.getType(), textures);
        } else {
            textures = new ArrayList<>();
            material.getTextures().put(TextureType.AMBIENT, textures);
        }

        if (!specularTexPath.isEmpty()) {
            textures = new ArrayList<>();
            GaiaTexture texture = new GaiaTexture();
            texture.setPath(specularTexPath);
            texture.setType(TextureType.SPECULAR);
            texture.setParentPath(path);

            // embedded texture check
            if (specularTexPath.startsWith("*")) {
                String embeddedTexturePath = embeddedTexture(specularTexPath, embeddedTextures);
                log.debug("Original Texture Path: {}", specularTexPath);
                log.debug("Embedded Texture Path: {}", embeddedTexturePath);
                specularTexPath = "embedded_textures" + File.separator + embeddedTexturePath;
            } else {
                File filePath = new File(specularTexPath);
                String fileName = filePath.getName();
                String embeddedTexturePath = "embedded_textures" + File.separator + fileName;
                File inputFile = new File(parentPath, embeddedTexturePath);
                if (inputFile.exists() && inputFile.isFile()) {
                    log.debug("Original Texture Path: {}", specularTexPath);
                    log.debug("Corrected Texture Path: {}", embeddedTexturePath);
                    specularTexPath = embeddedTexturePath;
                }
            }

            File file = ImageUtils.getChildFile(parentPath, specularTexPath);
            if (file != null && file.exists() && file.isFile()) {
                texture.setPath(ImageUtils.getChildPath(parentPath, specularTexPath));
            } else {
                log.warn("[WARN] Specular Texture is not found: {}", specularTexPath);
                texture.setPath(specularTexPath);
            }
            textures.add(texture);
            material.getTextures().put(texture.getType(), textures);
        } else {
            textures = new ArrayList<>();
            material.getTextures().put(TextureType.SPECULAR, textures);
        }

        if (!shininessTexPath.isEmpty()) {
            textures = new ArrayList<>();
            GaiaTexture texture = new GaiaTexture();
            texture.setPath(shininessTexPath);
            texture.setType(TextureType.SHININESS);
            texture.setParentPath(path);

            // embedded texture check
            if (shininessTexPath.startsWith("*")) {
                String embeddedTexturePath = embeddedTexture(shininessTexPath, embeddedTextures);
                log.debug("Original Texture Path: {}", shininessTexPath);
                log.debug("Embedded Texture Path: {}", embeddedTexturePath);
                shininessTexPath = "embedded_textures" + File.separator + embeddedTexturePath;
            } else {
                File filePath = new File(shininessTexPath);
                String fileName = filePath.getName();
                String embeddedTexturePath = "embedded_textures" + File.separator + fileName;
                File inputFile = new File(parentPath, embeddedTexturePath);
                if (inputFile.exists() && inputFile.isFile()) {
                    log.debug("Original Texture Path: {}", shininessTexPath);
                    log.debug("Corrected Texture Path: {}", embeddedTexturePath);
                    shininessTexPath = embeddedTexturePath;
                }
            }

            File file = ImageUtils.getChildFile(parentPath, shininessTexPath);
            if (file != null && file.exists() && file.isFile()) {
                texture.setPath(ImageUtils.getChildPath(parentPath, shininessTexPath));
            } else {
                log.warn("[WARN] Shininess Texture is not found: {}", shininessTexPath);
                texture.setPath(shininessTexPath);
            }
            textures.add(texture);
            material.getTextures().put(texture.getType(), textures);
        } else {
            textures = new ArrayList<>();
            material.getTextures().put(TextureType.SHININESS, textures);
        }

        // Normal textures.
        if (!normalTexPath.isEmpty()) {
            textures = new ArrayList<>();
            GaiaTexture texture = new GaiaTexture();
            texture.setPath(normalTexPath);
            texture.setType(TextureType.NORMALS);
            texture.setParentPath(path);

            // embedded texture check
            if (normalTexPath.startsWith("*")) {
                String embeddedTexturePath = embeddedTexture(normalTexPath, embeddedTextures);
                log.debug("Original Texture Path: {}", normalTexPath);
                log.debug("Embedded Texture Path: {}", embeddedTexturePath);
                normalTexPath = "embedded_textures" + File.separator + embeddedTexturePath;
            } else {
                File filePath = new File(normalTexPath);
                String fileName = filePath.getName();
                String embeddedTexturePath = "embedded_textures" + File.separator + fileName;
                File inputFile = new File(parentPath, embeddedTexturePath);
                if (inputFile.exists() && inputFile.isFile()) {
                    log.debug("Original Texture Path: {}", normalTexPath);
                    log.debug("Corrected Texture Path: {}", embeddedTexturePath);
                    normalTexPath = embeddedTexturePath;
                }
            }

            File file = ImageUtils.getChildFile(parentPath, normalTexPath);
            if (file != null && file.exists() && file.isFile()) {
                texture.setPath(ImageUtils.getChildPath(parentPath, normalTexPath));
            } else {
                log.warn("[WARN] Normal Texture is not found: {}", normalTexPath);
                texture.setPath(normalTexPath);
            }
            textures.add(texture);
            material.getTextures().put(texture.getType(), textures);
        } else {
            textures = new ArrayList<>();
            material.getTextures().put(TextureType.NORMALS, textures);
        }

        // glTF PBR maps; Assimp's glTF2 importer puts the packed metallic-roughness map under UNKNOWN and occlusion under LIGHTMAP
        boolean isGltf = formatType == FormatType.GLTF || formatType == FormatType.GLB;
        addTexture(material, TextureType.EMISSIVE, findTexture(aiMaterial, path, embeddedTextures, Assimp.aiTextureType_EMISSIVE), path);
        String metallicRoughness = isGltf ? findTexture(aiMaterial, path, embeddedTextures, Assimp.aiTextureType_UNKNOWN) : null;
        if (metallicRoughness == null) {
            metallicRoughness = findTexture(aiMaterial, path, embeddedTextures, Assimp.aiTextureType_METALNESS);
        }
        addTexture(material, TextureType.METALNESS, metallicRoughness, path);
        String occlusion = findTexture(aiMaterial, path, embeddedTextures, Assimp.aiTextureType_AMBIENT_OCCLUSION);
        if (occlusion == null && isGltf) {
            occlusion = findTexture(aiMaterial, path, embeddedTextures, Assimp.aiTextureType_LIGHTMAP);
        }
        addTexture(material, TextureType.AMBIENT_OCCLUSION, occlusion, path);

        if (0.0f < opacity && opacity < 1.0f) {
            material.setBlend(true);
        }

        return material;
    }

    /**
     * File name in embedded_textures for an Assimp embedded reference: "*n" by index, or "*name" (3MF) by file name.
     */
    private String embeddedTexture(String reference, List<String> embeddedTextures) {
        String key = reference.substring(1);
        if (key.chars().allMatch(Character::isDigit) && !key.isEmpty()) {
            int index = Integer.parseInt(key);
            if (index < embeddedTextures.size()) {
                return embeddedTextures.get(index);
            }
        }
        String name = new File(key).getName();
        for (String embedded : embeddedTextures) {
            if (embedded.equals(name) || FilenameUtils.removeExtension(embedded).equals(name)) {
                return embedded;
            }
        }
        log.warn("[WARN] Embedded texture is not found: {}", reference);
        return name;
    }

    /**
     * Path of the first texture of an Assimp texture type, resolved like the diffuse texture
     * (embedded "*n" references and the embedded_textures folder), or null when the material has none.
     */
    private String findTexture(AIMaterial aiMaterial, String path, List<String> embeddedTextures, int aiTextureType) {
        if (Assimp.aiGetMaterialTextureCount(aiMaterial, aiTextureType) <= 0) {
            return null;
        }
        AIString texturePath = AIString.calloc();
        try {
            Assimp.aiGetMaterialTexture(aiMaterial, aiTextureType, 0, texturePath, (IntBuffer) null, null, null, null, null, null);
            String texPath = texturePath.dataString();
            if (texPath.isEmpty()) {
                return null;
            }
            File parentPath = new File(path);
            if (texPath.startsWith("*")) {
                texPath = "embedded_textures" + File.separator + embeddedTexture(texPath, embeddedTextures);
            } else {
                String embeddedTexturePath = "embedded_textures" + File.separator + new File(texPath).getName();
                File inputFile = new File(parentPath, embeddedTexturePath);
                if (inputFile.exists() && inputFile.isFile()) {
                    texPath = embeddedTexturePath;
                }
            }
            File file = ImageUtils.getChildFile(parentPath, texPath);
            if (file != null && file.exists() && file.isFile()) {
                return ImageUtils.getChildPath(parentPath, texPath);
            }
            log.warn("[WARN] Texture is not found: {}", texPath);
            return null;
        } finally {
            texturePath.free();
        }
    }

    private void addTexture(GaiaMaterial material, TextureType type, String texturePath, String parentPath) {
        if (texturePath == null) {
            return;
        }
        GaiaTexture texture = new GaiaTexture();
        texture.setType(type);
        texture.setPath(texturePath);
        texture.setParentPath(parentPath);
        List<GaiaTexture> textures = new ArrayList<>();
        textures.add(texture);
        material.getTextures().put(type, textures);
    }

    private boolean parseBooleanMaterialProperty(byte[] data) {
        if (data == null || data.length == 0) {
            return false;
        }
        if (data.length == 1) {
            // one-byte bool, as Assimp's glTF2 importer stores $mat.twosided
            return data[0] != 0;
        }

        String value = new String(data, StandardCharsets.UTF_8).trim().toLowerCase(Locale.ROOT);
        if (value.equals("0") || value.contains("false")) {
            return false;
        }
        if (value.equals("1") || value.contains("true")) {
            return true;
        }

        if (data.length >= Integer.BYTES) {
            ByteBuffer byteBuffer = ByteBuffer.wrap(data);
            byteBuffer.order(ByteOrder.LITTLE_ENDIAN);
            int intValue = byteBuffer.getInt(0);
            if (intValue == 0 || intValue == 1) {
                return intValue == 1;
            }
            float floatValue = byteBuffer.getFloat(0);
            if (!Float.isNaN(floatValue)) {
                return floatValue != 0.0f;
            }
        }
        return false;
    }

    private GaiaNode processNode(GaiaScene gaiaScene, AIScene aiScene, AINode aiNode, GaiaNode parentNode, FormatType formatType) {
        String name = aiNode.mName().dataString();

        AIMatrix4x4 transformation = aiNode.mTransformation();

        Matrix4d transform = convertMatrix4dFromAIMatrix4x4(transformation);
        int numMeshes = aiNode.mNumMeshes();
        int numChildren = aiNode.mNumChildren();

        if (numMeshes < 1 && numChildren < 1) {
            return null;
        }

        GaiaNode node = new GaiaNode();
        node.setName(name);
        node.setParent(parentNode);
        node.setTransformMatrix(transform);
        PointerBuffer aiMeshes = aiScene.mMeshes();

        IntBuffer nodeMeshes = aiNode.mMeshes();

        for (int i = 0; i < numMeshes; i++) {
            assert aiMeshes != null;
            assert nodeMeshes != null;
            AIMesh aiMesh = AIMesh.create(aiMeshes.get(nodeMeshes.get(i)));
            // SortByPType splits points and lines into meshes of their own; only triangles are surfaces
            if ((aiMesh.mPrimitiveTypes() & Assimp.aiPrimitiveType_TRIANGLE) == 0) {
                log.debug("[Load] Skipped a mesh of points or lines in node {}: {} faces", name, aiMesh.mNumFaces());
                continue;
            }
            GaiaMesh mesh = processMesh(aiMesh, gaiaScene.getMaterials());
            node.getMeshes().add(mesh);
        }

        PointerBuffer childrenBuffer = aiNode.mChildren();
        for (int i = 0; i < numChildren; i++) {
            assert childrenBuffer != null;
            AINode aiChildNode = AINode.create(childrenBuffer.get(i));
            GaiaNode childNode = processNode(gaiaScene, aiScene, aiChildNode, node, formatType);
            if (childNode != null) {
                node.getChildren().add(childNode);
            }
        }
        return node;
    }

    private GaiaMesh processMesh(AIMesh aiMesh, List<GaiaMaterial> materials) {
        int materialIndex = aiMesh.mMaterialIndex();
        GaiaMaterial material = materials.get(materialIndex);
        material.setId(materialIndex);
        GaiaPrimitive primitive = processPrimitive(aiMesh, material);
        GaiaMesh mesh = new GaiaMesh();
        mesh.getPrimitives().add(primitive);
        return mesh;
    }

    private GaiaPrimitive processPrimitive(AIMesh aiMesh, GaiaMaterial material) {
        GaiaSurface surface = processSurface();

        GaiaPrimitive primitive = new GaiaPrimitive();
        primitive.getSurfaces().add(surface);
        primitive.setMaterialIndex(material.getId());

        Vector4d diffuse = material.getDiffuseColor();
        byte[] diffuseColor = new byte[]{(byte) (diffuse.x * 255), (byte) (diffuse.y * 255), (byte) (diffuse.z * 255), (byte) (diffuse.w * 255)};

        int numFaces = aiMesh.mNumFaces();
        AIFace.Buffer facesBuffer = aiMesh.mFaces();
        for (int i = 0; i < numFaces; i++) {
            AIFace aiFace = facesBuffer.get(i);
            if (aiFace.mNumIndices() < 3) {
                // a point or a line would be read as part of a triangle list
                continue;
            }
            GaiaFace face = processFace(aiFace);
            surface.getFaces().add(face);
        }

        int mNumVertices = aiMesh.mNumVertices();
        AIVector3D.Buffer verticesBuffer = aiMesh.mVertices();
        AIVector3D.Buffer normalsBuffer = aiMesh.mNormals();
        boolean shouldGenerateNormals = options.isGenerateNormals() && normalsBuffer == null;
        AIVector3D.Buffer textureCoordiantesBuffer = aiMesh.mTextureCoords(0);
        AIColor4D.Buffer colorsBuffer = aiMesh.mColors(0);
        for (int i = 0; i < mNumVertices; i++) {
            GaiaVertex vertex = new GaiaVertex();
            AIVector3D aiVertice = verticesBuffer.get(i);
            if (Float.isNaN(aiVertice.x()) || Float.isNaN(aiVertice.y()) || Float.isNaN(aiVertice.z())) {
                vertex.setPosition(new Vector3d());
            } else {
                vertex.setPosition(new Vector3d(aiVertice.x(), aiVertice.y(), aiVertice.z()));
            }

            if (normalsBuffer != null) {
                AIVector3D aiNormal = normalsBuffer.get(i);
                if (Float.isNaN(aiNormal.x()) || Float.isNaN(aiNormal.y()) || Float.isNaN(aiNormal.z())) {
                    vertex.setNormal(new Vector3d());
                } else {
                    vertex.setNormal(new Vector3d(aiNormal.x(), aiNormal.y(), aiNormal.z()));
                }
            } else {
                vertex.setNormal(new Vector3d());
            }

            if (textureCoordiantesBuffer != null) {
                AIVector3D textureCoordinate = textureCoordiantesBuffer.get(i);
                if (Float.isNaN(textureCoordinate.x()) || Float.isNaN(textureCoordinate.y())) {
                    vertex.setTexcoords(new Vector2d());
                } else {
                    vertex.setTexcoords(new Vector2d(textureCoordinate.x(), textureCoordinate.y()));
                }
            } else {
                vertex.setTexcoords(new Vector2d());
            }

            if (colorsBuffer != null) {
                AIColor4D color = colorsBuffer.get(i);
                if (Float.isNaN(color.r()) || Float.isNaN(color.g()) || Float.isNaN(color.b()) || Float.isNaN(color.a())) {
                    vertex.setColor(new byte[]{0, 0, 0, 0});
                } else {
                    vertex.setColor(new byte[]{(byte) (color.r() * 255), (byte) (color.g() * 255), (byte) (color.b() * 255), (byte) (color.a() * 255)});
                }
            } else {
                diffuseColor[0] = (byte) (diffuse.x * 255);
                diffuseColor[1] = (byte) (diffuse.y * 255);
                diffuseColor[2] = (byte) (diffuse.z * 255);
                diffuseColor[3] = (byte) (diffuse.w * 255);
            }
            primitive.getVertices().add(vertex);
        }

        if (shouldGenerateNormals) {
            primitive.calculateVertexNormals();
        } else if (normalsBuffer != null) {
            calculateFaceNormalsPreservingVertexNormals(primitive);
        } else {
            primitive.calculateNormal();
        }
        return primitive;
    }

    private void calculateFaceNormalsPreservingVertexNormals(GaiaPrimitive primitive) {
        List<Vector3d> vertexNormals = primitive.getVertices().stream()
                .map(vertex -> vertex.getNormal() == null ? null : new Vector3d(vertex.getNormal()))
                .toList();
        primitive.calculateNormal();
        for (int i = 0; i < primitive.getVertices().size(); i++) {
            Vector3d normal = vertexNormals.get(i);
            if (normal != null) {
                primitive.getVertices().get(i).setNormal(normal);
            }
        }
    }

    private GaiaSurface processSurface() {
        return new GaiaSurface();
    }

    private GaiaFace processFace(AIFace aiFace) {
        GaiaFace face = new GaiaFace();
        int numIndices = aiFace.mNumIndices();
        int[] indicesArray = new int[numIndices];
        IntBuffer indicesBuffer = aiFace.mIndices();
        for (int i = 0; i < numIndices; i++) {
            indicesArray[i] = indicesBuffer.get(i);
        }
        face.setIndices(indicesArray);
        return face;
    }
}
