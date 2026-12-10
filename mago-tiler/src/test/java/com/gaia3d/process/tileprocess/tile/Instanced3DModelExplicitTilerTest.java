package com.gaia3d.process.tileprocess.tile;

import com.gaia3d.basic.geometry.GaiaBoundingBox;
import com.gaia3d.command.mago.GlobalOptions;
import com.gaia3d.converter.kml.TileTransformInfo;
import com.gaia3d.process.tileprocess.tile.tileset.Tileset;
import com.gaia3d.process.tileprocess.tile.tileset.node.Node;
import org.joml.Vector3d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class Instanced3DModelExplicitTilerTest {

    @Test
    void outputIsStableAcrossRunsAndInputOrder() {
        for (boolean refineAdd : new boolean[]{false, true}) {
            Set<String> signatures = new LinkedHashSet<>();
            for (int run = 0; run < 4; run++) {
                configureOptions(refineAdd);
                List<TileInfo> tileInfos = createTileInfos(48);
                Collections.shuffle(tileInfos, new Random(run));
                signatures.add(signature(new Instanced3DModelExplicitTiler().run(tileInfos)));
            }
            assertEquals(1, signatures.size(), "refineAdd=" + refineAdd);
        }
    }

    @Test
    void replaceLeavesHoldEveryInstanceOnce() {
        configureOptions(false);
        List<TileInfo> tileInfos = createTileInfos(48);
        Tileset tileset = new Instanced3DModelExplicitTiler().run(tileInfos);

        List<String> leafNames = new ArrayList<>();
        collectLeaves(tileset.getRoot(), leafNames);
        assertEquals(tileInfos.size(), leafNames.size(), "leaf instances");
        assertEquals(names(tileInfos), new HashSet<>(leafNames));
        assertParentsInChildren(tileset.getRoot());

        // thinning: the first content level shows fewer instances than the input
        int coarsest = tileset.findAllContentInfo().stream().filter(contentInfo -> contentInfo.getLod().getLevel() == 3)
                .mapToInt(contentInfo -> contentInfo.getTileInfos().size()).sum();
        assertTrue(coarsest < tileInfos.size(), "coarsest level shows " + coarsest);
    }

    @Test
    void replaceWithFewInstancesShowsAllOfThemAtEveryLevel() {
        configureOptions(false);
        List<TileInfo> tileInfos = createTileInfos(8);
        Tileset tileset = new Instanced3DModelExplicitTiler().run(tileInfos);
        Map<Integer, Integer> perLevel = new TreeMap<>();
        for (ContentInfo contentInfo : tileset.findAllContentInfo()) {
            perLevel.merge(contentInfo.getLod().getLevel(), contentInfo.getTileInfos().size(), Integer::sum);
        }
        assertEquals(Map.of(0, 64, 1, 64, 2, 64, 3, 64), perLevel);
    }

    @Test
    void addShowsEveryInstanceExactlyOnce() {
        configureOptions(true);
        GlobalOptions.getInstance().setMaxLod(5);
        GlobalOptions.getInstance().setMaxNodeDepth(12);
        List<TileInfo> tileInfos = createTileInfos(48);
        Tileset tileset = new Instanced3DModelExplicitTiler().run(tileInfos);

        List<String> shown = tileset.findAllContentInfo().stream()
                .flatMap(contentInfo -> contentInfo.getTileInfos().stream())
                .map(TileInfo::getName)
                .toList();
        assertEquals(tileInfos.size(), shown.size(), "instances over all contents");
        assertEquals(names(tileInfos), new HashSet<>(shown));
    }

    @Test
    void forestLeavesHoldEveryInstanceWithAlternatingAltitude() {
        configureOptions(false);
        GlobalOptions.getInstance().setMaxLod(5);
        List<TileInfo> tileInfos = createTileInfos(24);
        for (int i = 0; i < tileInfos.size(); i++) {
            Vector3d position = tileInfos.get(i).getTileTransformInfo().getPosition();
            tileInfos.get(i).getTileTransformInfo().setPosition(new Vector3d(position.x, position.y, i % 2 == 0 ? 0.0 : 300.0));
        }
        Tileset tileset = new Instanced3DModelExplicitTiler(true).run(tileInfos);
        Set<String> finalLod = tileset.findAllContentInfo().stream()
                .filter(contentInfo -> contentInfo.getLod().getLevel() == 0)
                .flatMap(contentInfo -> contentInfo.getTileInfos().stream())
                .map(TileInfo::getName)
                .collect(Collectors.toSet());
        assertEquals(names(tileInfos), finalLod);
    }

    private static void collectLeaves(Node node, List<String> names) {
        boolean hasContentChild = node.getChildren() != null && node.getChildren().stream().anyMatch(child -> child.getContent() != null);
        if (node.getContent() != null && !hasContentChild) {
            node.getContent().getContentInfo().getTileInfos().forEach(tileInfo -> names.add(tileInfo.getName()));
        }
        if (node.getChildren() != null) {
            node.getChildren().forEach(child -> collectLeaves(child, names));
        }
    }

    private static void assertParentsInChildren(Node node) {
        if (node.getChildren() == null) {
            return;
        }
        if (node.getContent() != null && node.getChildren().stream().anyMatch(child -> child.getContent() != null)) {
            Set<String> childNames = node.getChildren().stream().filter(child -> child.getContent() != null)
                    .flatMap(child -> child.getContent().getContentInfo().getTileInfos().stream())
                    .map(TileInfo::getName)
                    .collect(Collectors.toSet());
            assertTrue(childNames.containsAll(names(node.getContent().getContentInfo().getTileInfos())), node.getNodeCode());
        }
        node.getChildren().forEach(Instanced3DModelExplicitTilerTest::assertParentsInChildren);
    }

    private static Set<String> names(List<TileInfo> tileInfos) {
        return tileInfos.stream().map(TileInfo::getName).collect(Collectors.toSet());
    }

    private static String signature(Tileset tileset) {
        return tileset.findAllContentInfo().stream()
                .map(contentInfo -> contentInfo.getNodeCode() + ":" + contentInfo.getTileInfos().stream().map(TileInfo::getName).sorted().collect(Collectors.joining("|")))
                .sorted()
                .collect(Collectors.joining(","));
    }

    private void configureOptions(boolean refineAdd) {
        GlobalOptions.recreateInstance();
        GlobalOptions globalOptions = GlobalOptions.getInstance();
        globalOptions.setTilesVersion("1.0");
        globalOptions.setRefineAdd(refineAdd);
        globalOptions.setMinLod(0);
        globalOptions.setMaxLod(3);
        globalOptions.setMinGeometricError(1);
        globalOptions.setMaxGeometricError(1024);
        globalOptions.setMaxInstance(10_000);
        globalOptions.setMaxNodeDepth(8);
        globalOptions.setClassicTransformMatrix(false);
    }

    private List<TileInfo> createTileInfos(int size) {
        List<TileInfo> tileInfos = new ArrayList<>();
        int serial = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                String name = "tree-" + serial;
                TileTransformInfo transformInfo = TileTransformInfo.builder()
                        .name(name)
                        .position(new Vector3d(127.0 + x * 0.00001, 37.0 + y * 0.00001, 10.0))
                        .scaleX(1.0)
                        .scaleY(1.0)
                        .scaleZ(1.0)
                        .build();
                tileInfos.add(TileInfo.builder()
                        .serial(serial)
                        .name(name)
                        .tileTransformInfo(transformInfo)
                        .boundingBox(new GaiaBoundingBox(-0.5, -0.5, 0.0, 0.5, 0.5, 1.0))
                        .build());
                serial++;
            }
        }
        return tileInfos;
    }
}
