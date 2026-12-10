package com.gaia3d.process.tileprocess.tile.tileset;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.gaia3d.process.tileprocess.tile.ContentInfo;
import com.gaia3d.process.tileprocess.tile.tileset.asset.AssetV1;
import com.gaia3d.process.tileprocess.tile.tileset.node.Node;
import com.gaia3d.process.tileprocess.tile.tileset.node.Properties;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;

@Slf4j
@Getter
@Setter
public class Tileset {
    @JsonInclude(JsonInclude.Include.ALWAYS)
    protected double geometricError = 0.0d;
    protected Node root;
    protected Properties properties;
    private AssetV1 asset;

    @JsonIgnore
    public List<ContentInfo> findAllContentInfo() {
        List<ContentInfo> contentInfos = new ArrayList<>();
        if (root != null) {
            contentInfos = root.findAllContentInfo(contentInfos);
        } else {
            log.warn("[WARN] root is null");
        }
        return contentInfos;
    }

    /**
     * Raises geometric errors where a child ends up above its parent (tilers adjust parents while building)
     * and keeps the tileset error at least the root error.
     */
    public void normalizeGeometricError() {
        if (root == null) {
            return;
        }
        double rootError = raiseToChildren(root);
        if (geometricError < rootError) {
            log.debug("[Tile] Raise tileset geometric error {} -> {}", geometricError, rootError);
            geometricError = rootError;
        }
    }

    private static double raiseToChildren(Node node) {
        double maxChildError = 0.0d;
        List<Node> children = node.getChildren();
        if (children != null) {
            for (Node child : children) {
                maxChildError = Math.max(maxChildError, raiseToChildren(child));
            }
        }
        if (node.getGeometricError() < maxChildError) {
            node.setGeometricError(maxChildError);
        }
        return node.getGeometricError();
    }
}
