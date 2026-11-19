package com.gaia3d.converter.citygml;

import com.gaia3d.util.ImageUtils;
import lombok.extern.slf4j.Slf4j;
import org.citygml4j.core.model.appearance.*;
import org.citygml4j.core.model.core.AbstractCityObject;
import org.citygml4j.core.model.core.CityModel;
import org.citygml4j.core.util.reference.DefaultReferenceResolver;
import org.citygml4j.core.visitor.ObjectWalker;
import org.joml.Vector3d;
import org.xmlobjects.gml.model.base.AbstractGML;
import org.xmlobjects.gml.model.base.AbstractReference;
import org.xmlobjects.gml.model.geometry.primitives.LinearRing;
import org.xmlobjects.gml.model.geometry.primitives.Polygon;
import org.xmlobjects.model.Child;

import java.io.File;
import java.util.*;

/**
 * Textures and X3D materials of a city model, looked up by the polygon they target or by a surface enclosing it.
 * Textures are taken from the first theme that has any, so surfaces of one model are not mixed across themes.
 */
@Slf4j
class CityGmlAppearances {
    private static final DefaultReferenceResolver REFERENCE_RESOLVER = DefaultReferenceResolver.newInstance();

    private final Map<String, String> textureByTarget = new HashMap<>();
    private final Map<String, List<Double>> texCoordsByRing = new HashMap<>();
    private final Map<String, X3DMaterial> materialByTarget = new HashMap<>();
    private String textureTheme = null;
    private final Set<String> skippedThemes = new TreeSet<>();
    private final Set<String> missingImages = new TreeSet<>();
    private final Map<String, String> imagePaths = new HashMap<>();
    private final Set<String> foundTextureTargets = new HashSet<>();
    private int unsupportedCount = 0;
    private int texturedCount = 0;
    private int coloredCount = 0;
    private int missingTexCoordsCount = 0;

    /**
     * @param imageUri      image of the texture, null when the surface has only a material
     * @param ringTexCoords texture coordinates (u, v pairs) of the exterior ring and then each interior ring
     */
    record SurfaceAppearance(String imageUri, List<List<Double>> ringTexCoords, X3DMaterial material) {
        boolean hasTexture() {
            return imageUri != null;
        }
    }

    static CityGmlAppearances of(CityModel cityModel) {
        CityGmlAppearances appearances = new CityGmlAppearances();
        cityModel.accept(new ObjectWalker() {
            @Override
            public void visit(Appearance appearance) {
                appearances.add(appearance);
            }
        });
        return appearances;
    }

    private void add(Appearance appearance) {
        for (AbstractSurfaceDataProperty property : appearance.getSurfaceData()) {
            AbstractSurfaceData surfaceData = property.getObject();
            if (surfaceData == null || Boolean.FALSE.equals(surfaceData.getIsFront())) {
                continue;
            }
            if (surfaceData instanceof ParameterizedTexture texture) {
                String theme = appearance.getTheme() == null ? "" : appearance.getTheme();
                if (textureTheme == null) {
                    textureTheme = theme;
                } else if (!textureTheme.equals(theme)) {
                    skippedThemes.add(theme);
                    continue;
                }
                addTexture(texture);
            } else if (surfaceData instanceof X3DMaterial material) {
                for (GeometryReference target : material.getTargets()) {
                    String id = getId(target);
                    if (id != null) {
                        materialByTarget.putIfAbsent(id, material);
                    }
                }
            } else {
                unsupportedCount++;
            }
        }
    }

    private void addTexture(ParameterizedTexture texture) {
        if (texture.getImageURI() == null || texture.getImageURI().isBlank()) {
            return;
        }
        for (TextureAssociationProperty property : texture.getTextureParameterizations()) {
            TextureAssociation association = property.getObject();
            if (association == null || association.getTextureParameterization() == null) {
                continue;
            }
            String target = getId(association.getTarget());
            if (target == null) {
                continue;
            }
            if (association.getTextureParameterization().getObject() instanceof TexCoordList texCoordList) {
                textureByTarget.putIfAbsent(target, texture.getImageURI());
                for (TextureCoordinates coordinates : texCoordList.getTextureCoordinates()) {
                    String ring = getId(coordinates.getRing());
                    if (ring != null && coordinates.isSetValue()) {
                        texCoordsByRing.putIfAbsent(ring, coordinates.getValue());
                    }
                }
            } else {
                // TexCoordGen (world to texture matrix) is not supported
                unsupportedCount++;
            }
        }
    }

    private static String getId(AbstractReference<?> reference) {
        return reference == null || reference.getHref() == null ? null : REFERENCE_RESOLVER.getIdFromReference(reference.getHref());
    }

    boolean isEmpty() {
        return textureByTarget.isEmpty() && materialByTarget.isEmpty();
    }

    /**
     * Appearance of a polygon, targeted by its own id or by a composite surface, multi surface or solid enclosing it.
     *
     * @param rings exterior ring followed by the interior rings
     * @return null when nothing targets the polygon
     */
    SurfaceAppearance find(Polygon polygon, List<LinearRing> rings) {
        if (isEmpty()) {
            return null;
        }
        String imageUri = null;
        X3DMaterial material = null;
        for (Child node = polygon; node != null && !(node instanceof AbstractCityObject); node = node.getParent()) {
            if (node instanceof AbstractGML gml && gml.getId() != null) {
                if (imageUri == null) {
                    imageUri = textureByTarget.get(gml.getId());
                    if (imageUri != null) {
                        foundTextureTargets.add(gml.getId());
                    }
                }
                if (material == null) {
                    material = materialByTarget.get(gml.getId());
                }
            }
        }
        List<List<Double>> ringTexCoords = null;
        if (imageUri != null) {
            ringTexCoords = new ArrayList<>();
            for (LinearRing ring : rings) {
                List<Double> texCoords = ring.getId() == null ? null : texCoordsByRing.get(ring.getId());
                if (texCoords == null) {
                    missingTexCoordsCount++;
                    imageUri = null;
                    ringTexCoords = null;
                    break;
                }
                ringTexCoords.add(texCoords);
            }
        }
        if (imageUri == null && material == null) {
            return null;
        }
        return new SurfaceAppearance(imageUri, ringTexCoords, material);
    }

    /**
     * @return true when every ring has a texture coordinate per position (the closing position may be left out)
     */
    boolean matches(SurfaceAppearance appearance, List<List<Vector3d>> rings) {
        for (int i = 0; i < rings.size(); i++) {
            int count = appearance.ringTexCoords().get(i).size() / 2;
            int positions = rings.get(i).size();
            if (count != positions && count != positions - 1) {
                missingTexCoordsCount++;
                return false;
            }
        }
        return true;
    }

    void countTextured() {
        texturedCount++;
    }

    void countColored() {
        coloredCount++;
    }

    /**
     * @return the image path relative to the CityGML folder, or null when the image does not exist
     */
    String resolveImage(File folder, String imageUri) {
        String path = imagePaths.computeIfAbsent(imageUri, uri -> {
            String childPath = ImageUtils.getChildPath(folder, uri.replace('\\', '/'));
            return childPath == null ? "" : childPath;
        });
        if (path.isEmpty()) {
            missingImages.add(imageUri);
            return null;
        }
        return path;
    }

    void log(File file) {
        if (isEmpty()) {
            return;
        }
        if (textureTheme == null) {
            log.info("[CityGML] {}: {} colored surfaces", file.getName(), coloredCount);
        } else {
            log.info("[CityGML] {}: {} textured and {} colored surfaces (theme '{}'), {} without matching texture coordinates",
                    file.getName(), texturedCount, coloredCount, textureTheme, missingTexCoordsCount);
        }
        if (foundTextureTargets.size() < textureByTarget.size()) {
            List<String> unused = textureByTarget.keySet().stream().filter(id -> !foundTextureTargets.contains(id)).sorted().limit(5).toList();
            log.info("[CityGML] {}: {} texture targets are not among the converted surfaces (e.g. implicit geometries), such as {}", file.getName(), textureByTarget.size() - foundTextureTargets.size(), unused);
        }
        if (!missingImages.isEmpty()) {
            log.warn("[CityGML] {}: {} texture images not found, e.g. {}", file.getName(), missingImages.size(), missingImages.iterator().next());
        }
        if (!skippedThemes.isEmpty()) {
            log.info("[CityGML] {}: textures of other themes skipped: {}", file.getName(), skippedThemes);
        }
        if (unsupportedCount > 0) {
            log.info("[CityGML] {}: {} georeferenced textures or generated texture coordinates skipped", file.getName(), unsupportedCount);
        }
    }
}
