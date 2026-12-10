package com.gaia3d.process.preprocess;

import com.gaia3d.basic.geometry.GaiaRectangle;
import com.gaia3d.basic.model.*;
import com.gaia3d.basic.types.FormatType;
import com.gaia3d.process.tileprocess.tile.TileInfo;
import com.gaia3d.util.GeometryUtils;
import org.apache.commons.io.FilenameUtils;
import org.joml.Vector2d;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class GaiaTexCoordCorrection implements PreProcess {

    private GaiaScene recentScene = null;

    @Override
    public synchronized TileInfo run(TileInfo tileInfo) {
        GaiaScene gaiaScene = tileInfo.getScene();

        if (recentScene == gaiaScene) {
            return tileInfo;
        }
        recentScene = gaiaScene;

        FormatType formatType = getFormatTypeFromScene(gaiaScene);
        boolean invertTexCoordsYAxis = isInvertTexCoordsYAxis(formatType);
        GaiaNode rootNode = gaiaScene.getNodes()
                .get(0);

        List<GaiaMesh> allMeshes = new ArrayList<>();
        rootNode.extractMeshes(allMeshes);

        for (GaiaMesh mesh : allMeshes) {
            List<GaiaPrimitive> allPrimitives = mesh.getPrimitives();
            for (GaiaPrimitive primitive : allPrimitives) {
                translatePrimitiveTexCoordsToPositiveQuadrant(primitive);
            }
        }

        if (invertTexCoordsYAxis) {
            for (GaiaMesh mesh : allMeshes) {
                List<GaiaPrimitive> allPrimitives = mesh.getPrimitives();
                for (GaiaPrimitive primitive : allPrimitives) {
                    invertTexCoordsYAxis(primitive);
                }
            }
        }

        return tileInfo;
    }

    private FormatType getFormatTypeFromScene(GaiaScene gaiaScene) {
        Path scenePath = gaiaScene.getOriginalPath();
        String extension = FilenameUtils.getExtension(scenePath.toString());
        return FormatType.requireFromExtension(extension);
    }

    /**
     * Texture coordinates with the origin at the lower left (Assimp imports and CityGML) are turned to the glTF origin at the upper left.
     */
    static boolean isInvertTexCoordsYAxis(FormatType formatType) {
        return LOWER_LEFT_TEXCOORD_FORMATS.contains(formatType);
    }

    private static final Set<FormatType> LOWER_LEFT_TEXCOORD_FORMATS = EnumSet.of(
            FormatType.MAX_3DS, FormatType.MAX_ASE, FormatType.FBX, FormatType.COLLADA, FormatType.OBJ, FormatType.GLTF, FormatType.GLB,
            FormatType.T3MF, FormatType.PLY, FormatType.X3D, FormatType.MODO, FormatType.LWO, FormatType.LWS, FormatType.CITYGML);

    private void invertTexCoordsYAxis(GaiaPrimitive primitive) {
        List<GaiaVertex> vertices = primitive.getVertices();
        for (GaiaVertex vertex : vertices) {
            Vector2d texCoord = vertex.getTexcoords();
            if (texCoord != null) {
                texCoord.y = 1.0 - texCoord.y;
            }
        }
    }

    private void translatePrimitiveTexCoordsToPositiveQuadrant(GaiaPrimitive primitive) {
        // 1rst, check the texCoords's bounding rectangle's size.
        GaiaRectangle texcoordBoundingRectangle = primitive.getTexcoordBoundingRectangle(null);

        double tBoxWidth = texcoordBoundingRectangle.getWidth();
        double tBoxHeight = texcoordBoundingRectangle.getHeight();
        double texCoordOriginX = texcoordBoundingRectangle.getMinX();
        double texCoordOriginY = texcoordBoundingRectangle.getMinY();

        if (tBoxWidth > 1.0 || tBoxHeight > 1.0) {
            // If the bRect's width or height is bigger than 1.0, is possible that the primitive uses repeat texture mode. BUT:
            // must find welded triangles & translate the texCoords to the 1rst quadrant.
            int surfacesCount = primitive.getSurfaces()
                    .size();
            for (int i = 0; i < surfacesCount; i++) {
                GaiaSurface surface = primitive.getSurfaces()
                        .get(i);
                translateSurfaceTexCoordsToPositiveQuadrant(surface, primitive.getVertices());
            }
        } else {
            if (texCoordOriginX < 0.0 || texCoordOriginX > 1.0 || texCoordOriginY < 0.0 || texCoordOriginY > 1.0) {
                double offsetX = 0.0;
                double offsetY = 0.0;
                if (texCoordOriginX < 0.0 || texCoordOriginX > 1.0) {
                    offsetX = Math.round(texCoordOriginX);
                }

                if (texCoordOriginY < 0.0 || texCoordOriginY > 1.0) {
                    offsetY = Math.round(texCoordOriginY);
                }

                List<GaiaVertex> vertices = primitive.getVertices();
                for (GaiaVertex vertex : vertices) {
                    Vector2d texCoord = vertex.getTexcoords();
                    texCoord.x = texCoord.x - offsetX;
                    texCoord.y = texCoord.y - offsetY;
                }
            }
        }
    }

    private void translateSurfaceTexCoordsToPositiveQuadrant(GaiaSurface surface, List<GaiaVertex> vertices) {
        List<List<GaiaFace>> resultWeldedFaces = new ArrayList<>();
        surface.getWeldedFaces(resultWeldedFaces);

        for (List<GaiaFace> groupFaces : resultWeldedFaces) {
            GaiaRectangle texCoordRectangle = new GaiaRectangle();
            GeometryUtils.getTexCoordsBoundingRectangleOfFaces(groupFaces, vertices, texCoordRectangle);

            double boxWidth = texCoordRectangle.getWidth();
            double boxHeight = texCoordRectangle.getHeight();

            if (boxWidth > 1.0 || boxHeight > 1.0) {
                // in this case do nothing, bcos this is a repeat texture mode
                break;
            }

            // check if texCoords must be translated
            double texCoordOriginX = texCoordRectangle.getMinX();
            double texCoordOriginY = texCoordRectangle.getMinY();
            double offsetX = 0.0;
            double offsetY = 0.0;
            boolean mustTranslate = false;
            double error = 1e-4;
            if (texCoordOriginX < 0.0 - error || texCoordOriginX > 1.0) {
                offsetX = Math.floor(texCoordOriginX);
                mustTranslate = true;

                if (offsetX + boxWidth > 1.0 + error) {
                    // cannot translate
                    break;
                }
            }

            if (texCoordOriginY < 0.0 - error || texCoordOriginY > 1.0) {
                offsetY = Math.floor(texCoordOriginY);
                mustTranslate = true;

                if (offsetY + boxHeight > 1.0 + error) {
                    // cannot translate
                    break;
                }
            }

            if (mustTranslate) {
                Map<Integer, Integer> mapIndices = new HashMap<>();
                for (GaiaFace face : groupFaces) {
                    int[] indices = face.getIndices();
                    for (int index : indices) {
                        mapIndices.put(index, index);
                    }
                }

                // loop mapIndices
                for (Integer index : mapIndices.keySet()) {
                    GaiaVertex vertex = vertices.get(index);
                    Vector2d texCoord = vertex.getTexcoords();

                    texCoord.x = texCoord.x - offsetX;
                    texCoord.y = texCoord.y - offsetY;
                }
            }
        }
    }
}
