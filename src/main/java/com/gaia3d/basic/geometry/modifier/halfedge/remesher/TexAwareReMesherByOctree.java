package com.gaia3d.basic.geometry.modifier.halfedge.remesher;

import com.gaia3d.basic.geometry.GaiaBoundingBox;
import com.gaia3d.basic.geometry.modifier.topology.GaiaSceneCleaner;
import com.gaia3d.basic.geometry.modifier.topology.GaiaWeldOptions;
import com.gaia3d.basic.geometry.modifier.topology.GaiaWelder;
import com.gaia3d.basic.geometry.octree.GaiaFaceContent;
import com.gaia3d.basic.geometry.octree.GaiaOctree;
import com.gaia3d.basic.geometry.octree.GaiaOctreeFaces;
import com.gaia3d.basic.geometry.octree.GeometryContent;
import com.gaia3d.basic.model.*;
import com.gaia3d.basic.remesher.GaiaFrontierFinder;
import com.gaia3d.basic.remesher.GaiaTexFacesFinder;
import com.gaia3d.basic.remesher.information.GaiaStatistics;
import com.gaia3d.util.GaiaSceneUtils;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.joml.Vector3d;

import java.util.*;

@Slf4j
@Getter
@Setter
public class TexAwareReMesherByOctree {
    private int limitDepth = 20;
    private double limitBoxSize = 0.05;
    private int minVertexCount = 20;
    private int minFacesCount = 4;

    public TexAwareReMesherByOctree() {}

    public TexAwareReMesherByOctree.OctreeShapeInfo classifyOctreeShape(GaiaOctreeFaces octFaces, List<GeometryContent> faceDataList, List<GaiaVertex> vertices) {
        TexAwareReMesherByOctree.OctreeShapeInfo info = new TexAwareReMesherByOctree.OctreeShapeInfo();

        if (faceDataList == null || faceDataList.isEmpty()) {
            return info;
        }

        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;

        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;

        Vector3d normalSum = new Vector3d();
        int normalCount = 0;
        int vertexCount = 0;

        Set<Integer> usedIndices = new LinkedHashSet<>();

        for (GeometryContent faceData : faceDataList) {
            GaiaFaceContent faceContent = (GaiaFaceContent) faceData;
            GaiaFace face = faceContent.getFace();
            int[] indices = face.getIndices();

            if (indices == null || indices.length < 3) {
                continue;
            }

            Vector3d p0 = vertices.get(indices[0]).getPosition();
            Vector3d p1 = vertices.get(indices[1]).getPosition();
            Vector3d p2 = vertices.get(indices[2]).getPosition();

            Vector3d e1 = new Vector3d(p1).sub(p0);
            Vector3d e2 = new Vector3d(p2).sub(p0);
            Vector3d n = e1.cross(e2, new Vector3d());

            double len = n.length();
            if (len > 1e-12) {
                n.div(len);
                normalSum.add(n);
                normalCount++;
            }

            for (int idx : indices) {
                if (!usedIndices.add(idx)) {
                    continue;
                }

                GaiaVertex vertex = vertices.get(idx);

                // importante: solo medir vértices que realmente caen dentro del octree
                if (!octFaces.intersects(vertex)) {
                    continue;
                }

                Vector3d p = vertex.getPosition();

                minX = Math.min(minX, p.x);
                minY = Math.min(minY, p.y);
                minZ = Math.min(minZ, p.z);

                maxX = Math.max(maxX, p.x);
                maxY = Math.max(maxY, p.y);
                maxZ = Math.max(maxZ, p.z);

                vertexCount++;
            }
        }

        if (vertexCount < 3) {
            return info;
        }

        info.sizeX = maxX - minX;
        info.sizeY = maxY - minY;
        info.sizeZ = maxZ - minZ;

        double[] sizes = new double[]{info.sizeX, info.sizeY, info.sizeZ};

        Arrays.sort(sizes);

        info.shortest = Math.max(sizes[0], 1e-9);
        info.middle = Math.max(sizes[1], 1e-9);
        info.longest = Math.max(sizes[2], 1e-9);

        info.elongation = info.longest / info.middle;
        info.flatness = info.middle / info.shortest;

        if (normalCount > 0) {
            normalSum.div(normalCount);
            if (normalSum.length() > 1e-12) {
                normalSum.normalize();
            }
            info.averageNormal.set(normalSum);
        }

        boolean veryFlat = info.flatness > 5.0;
        boolean veryLong = info.elongation > 3.0;

        boolean mostlyHorizontal = Math.abs(info.averageNormal.z) > 0.75;

        boolean mostlyVertical = Math.abs(info.averageNormal.z) < 0.35;

        // Suelo: plano horizontal, dos dimensiones dominantes, poca altura
        if (veryFlat && mostlyHorizontal && !veryLong) {
            info.type = TexAwareReMesherByOctree.OctreeShapeType.FLOOR;
            return info;
        }

        // Pared: plano vertical
        if (veryFlat && mostlyVertical && !veryLong) {
            info.type = TexAwareReMesherByOctree.OctreeShapeType.WALL;
            return info;
        }

        // Barra: alargada
        if (veryLong) {
            info.type = TexAwareReMesherByOctree.OctreeShapeType.BAR;
            return info;
        }

        info.type = TexAwareReMesherByOctree.OctreeShapeType.VOLUME;
        return info;
    }

    public void setParamsByStatistics(GaiaStatistics gaiaStatistics) {
        double averageEdgeSize = gaiaStatistics.getAverageEdgeSize();
        if (averageEdgeSize < limitBoxSize) {
            limitBoxSize = Math.min(averageEdgeSize * 7.0, limitBoxSize);
        }

    }

    public void reMeshScene(GaiaScene scene) {
        //***********************************************************
        // The scene must be Baked (all tMatrix must be identity).***
        //-----------------------------------------------------------
        //GaiaStatistics sceneStats = GaiaStatistics.calculateStatistics(scene);

        // SangAm 1 building stats sample.
//        sceneStats = {GaiaStatistics@4834}
//        areaTotal = 8549.56866980057
//        trianglesCount = 47336
//        trianglesDensity = 5.5366535819758695
//        normalVariance = 0.5396526701369196
//        verticalRange = 45.24596405029297
//        areaFoldRatio = 3.43007347681656

        List<GaiaNode> nodes = scene.getNodes();
        for (GaiaNode node : nodes) {
            reMeshNode(node, scene);
        }

        GaiaWeldOptions weldOptions = GaiaWeldOptions.builder().error(1e-6).checkTexCoord(true).checkNormal(false).checkColor(false).checkBatchId(false).build();
        GaiaWelder weld = new GaiaWelder(weldOptions);
        weld.apply(scene);
        GaiaSceneCleaner cleaner = new GaiaSceneCleaner();
        cleaner.apply(scene);
    }

    public void reMeshNode(GaiaNode node, GaiaScene parentScene) {
        List<GaiaMesh> meshes = node.getMeshes();
        for (GaiaMesh mesh : meshes) {
            reMeshMesh(mesh, node, parentScene);
        }

        List<GaiaNode> children = node.getChildren();
        for (GaiaNode child : children) {
            reMeshNode(child, parentScene);
        }
    }

    public void reMeshMesh(GaiaMesh mesh, GaiaNode parentNode, GaiaScene parentScene) {
        List<GaiaPrimitive> primitives = mesh.getPrimitives();
        for (GaiaPrimitive primitive : primitives) {
            reMeshPrimitive(primitive, parentNode, parentScene);
        }
    }

    public void reMeshPrimitive(GaiaPrimitive primitive, GaiaNode parentNode, GaiaScene parentScene) {
        // create []weldedIndices.***
//        int[] weldedIndices = new int[primitive.getVertices().size()];
//        int[] allIndices = primitive.getIndices();
        List<GaiaVertex> vertices = primitive.getVertices();
//        GaiaFrontierFinder frontierFinder = new GaiaFrontierFinder();
//        boolean[] frontierVertices = new boolean[vertices.size()];

//                frontierFinder.findBoundaryVerticesFromIndices(
//                        vertices,
//                        allIndices,
//                        1e-6,
//                        weldedIndices,
//                        frontierVertices
//                );

        //weldedIndices = null;

        List<GaiaSurface> surfaces = primitive.getSurfaces();
        for (GaiaSurface surface : surfaces) {
            reMeshSurfaceByIslands(surface, primitive);
        }
    }

    public void reMeshSurfaceByIslands(GaiaSurface surface, GaiaPrimitive parentPrimitive) {
        List<GaiaTexFacesFinder.Island> islands = GaiaTexFacesFinder.findIslandsLowMemorySafe(surface);
        log.debug("TexAwareReMesherByOctree : islandsCount : " + islands.size());
        int islandIdx = 0;
        int islandsCount = islands.size();
        for (GaiaTexFacesFinder.Island island : islands) {
            islandIdx++;
            //List<GaiaFace> islandFaces = island.getFaces();
            List<GaiaFace> islandFaces = island.getFaces(surface.getFaces());
            if (islandFaces.size() <= 7) {
                continue;
            }
            reMeshFacesByOctree(islandFaces, parentPrimitive, islandIdx, islandsCount);
        }
    }

    private boolean isFloorCandidate(OctreeShapeInfo shapeInfo, GaiaStatistics stats) {
        return shapeInfo.flatness > 5.0 && Math.abs(shapeInfo.averageNormal.z) > 0.75 && stats.normalVariance < 0.15;
    }

    private boolean isBarCandidate(OctreeShapeInfo shapeInfo, GaiaStatistics stats) {
        return shapeInfo.elongation > 3.0 && shapeInfo.flatness < 10.0 && stats.normalVariance > 0.05;
    }

    public void reMeshFacesByOctree(List<GaiaFace> faces, GaiaPrimitive parentPrimitive, int islandIdx, int islandsCount) {
        if (faces.size() < 8) {
            return;
        }
        List<GaiaVertex> vertices = parentPrimitive.getVertices();
        GaiaFrontierFinder frontierFinder = new GaiaFrontierFinder();
        int[] weldedIndices = new int[vertices.size()];
        boolean[] frontierVertices = frontierFinder.findBoundaryVertices(vertices, faces, 1e-6, weldedIndices);

        // must calculate the BBox of the faces.
        GaiaBoundingBox boundingBox = GaiaSceneUtils.calculateBBoxOfFaces(faces, vertices);
        GaiaBoundingBox cubeBoundingBox = boundingBox.createCubeFromMinPosition();

        GaiaOctreeFaces octreeFaces = new GaiaOctreeFaces(null, cubeBoundingBox);
        List<GeometryContent> faceDataList = new ArrayList<>();
        getFaceDataListOfFaces(faces, parentPrimitive, faceDataList);
        octreeFaces.addContents(faceDataList);
        octreeFaces.setLimitDepth(limitDepth);
        octreeFaces.setLimitSize(limitBoxSize);
        octreeFaces.setLimitFacesCount(minFacesCount);
        octreeFaces.setContentsCanBeInMultipleChildren(true);
        octreeFaces.makeTree();

        List<GaiaOctree<GeometryContent>> octreesWithContent = octreeFaces.extractOctreesWithContents();
        Set<GaiaVertex> verticesToReMesh = new LinkedHashSet<>();
        List<GaiaFace> facesOfOctree = new ArrayList<>();

        int countAux = 0;
        int octreesCount = octreesWithContent.size();
        int totalVerticesSelectedCount = 0;
        for (GaiaOctree<GeometryContent> octree : octreesWithContent) {
            countAux++;
            GaiaOctreeFaces octFaces = (GaiaOctreeFaces) octree;
            verticesToReMesh.clear();
            List<GeometryContent> facesDates = octree.getContents();
            facesOfOctree.clear();
            int facesCount = facesDates.size();
            if (facesCount <= 7) {
                continue;
            }

            for (int i = 0; i < facesCount; i++) {
                GeometryContent faceData = facesDates.get(i);
                GaiaFaceContent faceContent = (GaiaFaceContent) faceData;
                GaiaFace face = faceContent.getFace();
                facesOfOctree.add(face);
            }

            TexAwareReMesherByOctree.OctreeShapeInfo shapeInfo = classifyOctreeShape(octFaces, facesDates, vertices);
            GaiaStatistics stats = GaiaStatistics.calculateStatistics(facesOfOctree, vertices);

            if (isBarCandidate(shapeInfo, stats)) {
                log.debug("Slim object detected. Skip reMesh it");
                continue;
            }

            if (countAux % 300 == 0) {
                log.debug("TexAwareReMesh : [island : " + islandIdx + " / " + islandsCount + "] octree : " + countAux + " / " + octreesCount);
                log.debug("trianglesCount = " + stats.trianglesCount + ", areaTotal = " + stats.areaTotal + ", density = " + stats.trianglesDensity + ", normalVariance = " + stats.normalVariance + ", verticalRange = " + stats.verticalRange + ", areaFoldRatio = " + stats.areaFoldRatio);
            }

            if (stats.trianglesDensity > 6.0) {
                for (int i = 0; i < facesCount; i++) {
                    GeometryContent faceData = facesDates.get(i);
                    GaiaFaceContent faceContent = (GaiaFaceContent) faceData;
                    GaiaFace face = faceContent.getFace();

                    int[] indices = face.getIndices();
                    int indicesCount = indices.length;
                    for (int j = 0; j < indicesCount; j++) {
                        GaiaVertex vertex = vertices.get(indices[j]);
                        if (!octFaces.intersects(vertex)) {
                            // if the vertex is out of octree, then continue.
                            continue;
                        }

                        // check if is frontier-vertex.
                        if (frontierVertices[indices[j]]) {
                            // if is frontier-vertex, do not move it.
                            continue;
                        }

                        verticesToReMesh.add(vertex);
                    }
                }

                List<GaiaVertex> verticesSelected = verticesToReMesh.stream().toList();

                if (verticesSelected.size() < 2) {
                    continue;
                }

                totalVerticesSelectedCount += verticesSelected.size();
                ReMesh(verticesSelected);
            }
        }
        log.debug("ReMeshed verticesCount : " + totalVerticesSelectedCount);
    }

    private boolean isFrontierFace(GaiaFace face, boolean[] frontierVertices) {
        int[] indices = face.getIndices();

        for (int index : indices) {
            if (frontierVertices[index]) {
                return true;
            }
        }

        return false;
    }

    private void getFaceDataListOfFaces(List<GaiaFace> faces, GaiaPrimitive parentPrimitive, List<GeometryContent> resultFaceDataList) {
        List<GaiaVertex> vertices = parentPrimitive.getVertices();
        for (GaiaFace face : faces) {
            int indicesCount = face.getIndices().length;
            int[] indices = face.getIndices();
            int triangleCount = indicesCount / 3;
            for (int n = 0; n < triangleCount; n++) {
                int index0 = indices[n * 3];
                int index1 = indices[n * 3 + 1];
                int index2 = indices[n * 3 + 2];

                GaiaFaceContent faceData = new GaiaFaceContent();
                GaiaFace face0 = new GaiaFace();
                face0.setIndices(new int[]{index0, index1, index2});

                GaiaVertex vertex0 = vertices.get(index0);
                GaiaVertex vertex1 = vertices.get(index1);
                GaiaVertex vertex2 = vertices.get(index2);

                // check if the positions are valid.
                Vector3d position0 = vertex0.getPosition();
                Vector3d position1 = vertex1.getPosition();
                Vector3d position2 = vertex2.getPosition();
                if (Double.isNaN(position0.x) || Double.isNaN(position0.y) || Double.isNaN(position0.z) || Double.isNaN(position1.x) || Double.isNaN(position1.y) || Double.isNaN(position1.z) || Double.isNaN(position2.x) || Double.isNaN(position2.y) || Double.isNaN(position2.z)) {
                    continue;
                }

                faceData.setSceneParent(null);
                faceData.setPrimitiveParent(parentPrimitive);
                faceData.setFace(face0);
                resultFaceDataList.add(faceData);
            }
        }
    }

    public void ReMesh(List<GaiaVertex> vertices) {
        if (vertices == null || vertices.isEmpty()) {
            return;
        }

        double avgX = 0.0;
        double avgY = 0.0;
        double avgZ = 0.0;

        double avgU = 0.0;
        double avgV = 0.0;

        int count = vertices.size();
        int texCoordCount = 0;

        for (int i = 0; i < count; i++) {
            GaiaVertex vertex = vertices.get(i);

            Vector3d position = vertex.getPosition();
            avgX += position.x;
            avgY += position.y;
            avgZ += position.z;

            if (vertex.getTexcoords() != null) {
                avgU += vertex.getTexcoords().x;
                avgV += vertex.getTexcoords().y;
                texCoordCount++;
            }
        }

        avgX /= count;
        avgY /= count;
        avgZ /= count;

        if (texCoordCount > 0) {
            avgU /= texCoordCount;
            avgV /= texCoordCount;
        }

        for (int i = 0; i < count; i++) {
            GaiaVertex vertex = vertices.get(i);

            vertex.getPosition().set(avgX, avgY, avgZ);

            if (vertex.getTexcoords() != null && texCoordCount > 0) {
                vertex.getTexcoords().set(avgU, avgV);
            }
        }
    }

    public enum OctreeShapeType {
        UNKNOWN, BAR, FLOOR, WALL, VOLUME
    }

    public static class OctreeShapeInfo {
        public TexAwareReMesherByOctree.OctreeShapeType type = TexAwareReMesherByOctree.OctreeShapeType.UNKNOWN;

        public double sizeX;
        public double sizeY;
        public double sizeZ;

        public double longest;
        public double middle;
        public double shortest;

        public double elongation; // longest / middle
        public double flatness;   // middle / shortest

        public Vector3d averageNormal = new Vector3d();
    }
}
