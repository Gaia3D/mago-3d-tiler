package com.gaia3d.process.tileprocess.tile.tileset.implicit;

import com.gaia3d.process.tileprocess.tile.tileset.subtree.Availability;
import com.gaia3d.process.tileprocess.tile.tileset.subtree.Subtree;
import com.gaia3d.process.tileprocess.tile.tileset.subtree.SubtreeBuffer;
import com.gaia3d.process.tileprocess.tile.tileset.subtree.SubtreeBufferView;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;

public class ImplicitSubtreeBuilder {
    private final String rootCode;
    private final int subtreeLevels;
    private final SubdivisionScheme subdivisionScheme;
    private final Set<ImplicitTileCoordinate> availableTiles = new HashSet<>();
    private final Set<ImplicitTileCoordinate> availableContents = new HashSet<>();
    private final Map<ImplicitTileCoordinate, double[]> tileBoundingRegions = new HashMap<>();
    private final Map<ImplicitTileCoordinate, Double> tileGeometricErrors = new HashMap<>();

    public ImplicitSubtreeBuilder(String rootCode, int subtreeLevels) {
        this(rootCode, subtreeLevels, SubdivisionScheme.OCTREE);
    }

    public ImplicitSubtreeBuilder(String rootCode, int subtreeLevels, SubdivisionScheme subdivisionScheme) {
        if (subtreeLevels < 1) {
            throw new IllegalArgumentException("subtreeLevels must be greater than zero.");
        }
        this.rootCode = rootCode;
        this.subtreeLevels = subtreeLevels;
        this.subdivisionScheme = subdivisionScheme;
    }

    public void addContent(ImplicitTileCoordinate coordinate) {
        availableContents.add(coordinate);
        for (int level = 0; level <= coordinate.level(); level++) {
            availableTiles.add(coordinate.ancestor(level));
        }
    }

    /**
     * The bounding region of a tile, [west, south, east, north] in radians and [minimum, maximum] height in meters,
     * written as TILE_BOUNDING_REGION metadata (it may reach beyond the region the subdivision gives the tile).
     */
    public void setTileBoundingRegion(ImplicitTileCoordinate coordinate, double[] region) {
        tileBoundingRegions.put(coordinate, region.clone());
    }

    /**
     * The geometric error of a tile, written as TILE_GEOMETRIC_ERROR metadata.
     */
    public void setTileGeometricError(ImplicitTileCoordinate coordinate, double geometricError) {
        tileGeometricErrors.put(coordinate, geometricError);
    }

    /**
     * The deepest level with an available tile (availableLevels is one more).
     */
    public int maxAvailableLevel() {
        return availableTiles.stream().mapToInt(ImplicitTileCoordinate::level).max().orElse(0);
    }

    /**
     * Whether the tiles carry metadata, so the tileset needs the schema of {@link ImplicitTileMetadata}.
     */
    public boolean hasTileMetadata() {
        return !tileBoundingRegions.isEmpty() || !tileGeometricErrors.isEmpty();
    }

    /**
     * The tileset schema for the metadata of these tiles.
     */
    public Map<String, Object> tileMetadataSchema() {
        return ImplicitTileMetadata.schema(!tileBoundingRegions.isEmpty(), !tileGeometricErrors.isEmpty());
    }

    public List<ImplicitSubtreeArtifact> build() {
        Set<ImplicitTileCoordinate> subtreeRoots = findSubtreeRoots();
        List<ImplicitSubtreeArtifact> artifacts = new ArrayList<>();
        for (ImplicitTileCoordinate subtreeRoot : subtreeRoots.stream().sorted(Comparator.comparingInt(ImplicitTileCoordinate::level)
                .thenComparingInt(ImplicitTileCoordinate::x)
                .thenComparingInt(ImplicitTileCoordinate::y)
                .thenComparingInt(ImplicitTileCoordinate::z)).toList()) {
            artifacts.add(buildSubtree(subtreeRoot, subtreeRoots));
        }
        return artifacts;
    }

    private Set<ImplicitTileCoordinate> findSubtreeRoots() {
        Set<ImplicitTileCoordinate> subtreeRoots = new HashSet<>();
        subtreeRoots.add(ImplicitTileCoordinate.root());
        for (ImplicitTileCoordinate coordinate : availableTiles) {
            int rootLevel = (coordinate.level() / subtreeLevels) * subtreeLevels;
            subtreeRoots.add(coordinate.ancestor(rootLevel));
        }
        return subtreeRoots;
    }

    private ImplicitSubtreeArtifact buildSubtree(ImplicitTileCoordinate subtreeRoot, Set<ImplicitTileCoordinate> subtreeRoots) {
        Bitset tileBits = new Bitset(tileAvailabilityLength());
        Bitset contentBits = new Bitset(tileAvailabilityLength());
        Bitset childSubtreeBits = new Bitset(childSubtreeAvailabilityLength());

        for (ImplicitTileCoordinate coordinate : availableTiles) {
            if (!isInsideSubtree(subtreeRoot, coordinate)) {
                continue;
            }
            int bitIndex = availabilityBitIndex(subtreeRoot, coordinate);
            tileBits.set(bitIndex);
        }

        for (ImplicitTileCoordinate coordinate : availableContents) {
            if (!isInsideSubtree(subtreeRoot, coordinate)) {
                continue;
            }
            int bitIndex = availabilityBitIndex(subtreeRoot, coordinate);
            contentBits.set(bitIndex);
        }

        int childSubtreeLevel = subtreeRoot.level() + subtreeLevels;
        for (ImplicitTileCoordinate childSubtreeRoot : subtreeRoots) {
            if (childSubtreeRoot.level() != childSubtreeLevel) {
                continue;
            }
            if (!isChildSubtreeOf(subtreeRoot, childSubtreeRoot)) {
                continue;
            }
            int bitIndex = childSubtreeRoot.localMortonIndex(subtreeLevels, subtreeRoot, subdivisionScheme);
            childSubtreeBits.set(bitIndex);
        }

        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        List<SubtreeBufferView> bufferViews = new ArrayList<>();
        Availability tileAvailability = availability(tileBits, tileAvailabilityLength(), buffer, bufferViews);
        Availability contentAvailability = availability(contentBits, tileAvailabilityLength(), buffer, bufferViews);
        Availability childSubtreeAvailability = availability(childSubtreeBits, childSubtreeAvailabilityLength(), buffer, bufferViews);
        Map<String, Object> propertyTable = tilePropertyTable(subtreeRoot, buffer, bufferViews);

        String subtreeUri = subtreeUri(subtreeRoot);
        String bufferUri = bufferUri(subtreeRoot);

        Subtree subtree = new Subtree();
        if (buffer.size() > 0) {
            subtree.setBuffers(List.of(new SubtreeBuffer(bufferUri.substring(bufferUri.lastIndexOf('/') + 1), buffer.size())));
            subtree.setBufferViews(bufferViews);
        }
        subtree.setTileAvailability(tileAvailability);
        subtree.setContentAvailability(List.of(contentAvailability));
        subtree.setChildSubtreeAvailability(childSubtreeAvailability);
        if (propertyTable != null) {
            subtree.setPropertyTables(List.of(propertyTable));
            subtree.setTileMetadata(0);
        }

        return new ImplicitSubtreeArtifact(subtreeUri, bufferUri, subtree, buffer.size() > 0 ? buffer.toByteArray() : null);
    }

    /**
     * A constant when no bit or every bit is set, a bitstream otherwise.
     */
    private Availability availability(Bitset bits, int bitLength, ByteArrayOutputStream buffer, List<SubtreeBufferView> bufferViews) {
        if (bits.count() == 0) {
            return Availability.constant(0);
        }
        if (bits.count() == bitLength) {
            return Availability.constant(1);
        }
        appendAligned(buffer, bufferViews, bits.toByteArray());
        return Availability.bitstream(bufferViews.size() - 1, bits.count());
    }

    /**
     * The metadata of the available tiles of a subtree, in the order of their availability bits, or null without
     * metadata. Every available tile needs a value for each property, as the schema declares it for all tables.
     */
    private Map<String, Object> tilePropertyTable(ImplicitTileCoordinate subtreeRoot, ByteArrayOutputStream buffer, List<SubtreeBufferView> bufferViews) {
        if (!hasTileMetadata()) {
            return null;
        }
        List<ImplicitTileCoordinate> tiles = availableTiles.stream()
                .filter(coordinate -> isInsideSubtree(subtreeRoot, coordinate))
                .sorted(Comparator.comparingInt(coordinate -> availabilityBitIndex(subtreeRoot, coordinate)))
                .toList();
        if (tiles.isEmpty()) {
            return null;
        }

        Map<String, Object> properties = new LinkedHashMap<>();
        if (!tileBoundingRegions.isEmpty()) {
            requireValues(tiles, tileBoundingRegions, ImplicitTileMetadata.BOUNDING_REGION);
            ByteBuffer values = ByteBuffer.allocate(tiles.size() * 6 * Double.BYTES).order(ByteOrder.LITTLE_ENDIAN);
            tiles.forEach(coordinate -> {
                for (double value : tileBoundingRegions.get(coordinate)) {
                    values.putDouble(value);
                }
            });
            appendAligned(buffer, bufferViews, values.array());
            properties.put(ImplicitTileMetadata.BOUNDING_REGION, Map.of("values", bufferViews.size() - 1));
        }
        if (!tileGeometricErrors.isEmpty()) {
            requireValues(tiles, tileGeometricErrors, ImplicitTileMetadata.GEOMETRIC_ERROR);
            ByteBuffer values = ByteBuffer.allocate(tiles.size() * Double.BYTES).order(ByteOrder.LITTLE_ENDIAN);
            tiles.forEach(coordinate -> values.putDouble(tileGeometricErrors.get(coordinate)));
            appendAligned(buffer, bufferViews, values.array());
            properties.put(ImplicitTileMetadata.GEOMETRIC_ERROR, Map.of("values", bufferViews.size() - 1));
        }
        if (properties.isEmpty()) {
            return null;
        }

        Map<String, Object> propertyTable = new LinkedHashMap<>();
        propertyTable.put("class", ImplicitTileMetadata.CLASS_NAME);
        propertyTable.put("count", tiles.size());
        propertyTable.put("properties", properties);
        return propertyTable;
    }

    private boolean isInsideSubtree(ImplicitTileCoordinate subtreeRoot, ImplicitTileCoordinate coordinate) {
        int localLevel = coordinate.level() - subtreeRoot.level();
        if (localLevel < 0 || localLevel >= subtreeLevels) {
            return false;
        }
        return coordinate.ancestor(subtreeRoot.level()).equals(subtreeRoot);
    }

    private boolean isChildSubtreeOf(ImplicitTileCoordinate subtreeRoot, ImplicitTileCoordinate childSubtreeRoot) {
        return childSubtreeRoot.level() > subtreeRoot.level()
                && childSubtreeRoot.ancestor(subtreeRoot.level()).equals(subtreeRoot);
    }

    private int availabilityBitIndex(ImplicitTileCoordinate subtreeRoot, ImplicitTileCoordinate coordinate) {
        int localLevel = coordinate.level() - subtreeRoot.level();
        return levelOffset(localLevel) + coordinate.localMortonIndex(localLevel, subtreeRoot, subdivisionScheme);
    }

    private int tileAvailabilityLength() {
        return levelOffset(subtreeLevels);
    }

    private int childSubtreeAvailabilityLength() {
        return powBranch(subtreeLevels);
    }

    private int levelOffset(int localLevel) {
        int offset = 0;
        int levelSize = 1;
        for (int i = 0; i < localLevel; i++) {
            offset += levelSize;
            levelSize *= branchFactor();
        }
        return offset;
    }

    private int powBranch(int exponent) {
        int result = 1;
        for (int i = 0; i < exponent; i++) {
            result *= branchFactor();
        }
        return result;
    }

    private int branchFactor() {
        return subdivisionScheme == SubdivisionScheme.QUADTREE ? 4 : 8;
    }

    private void appendAligned(ByteArrayOutputStream buffer, List<SubtreeBufferView> bufferViews, byte[] bytes) {
        int byteOffset = buffer.size();
        buffer.writeBytes(bytes);
        bufferViews.add(new SubtreeBufferView(0, byteOffset, bytes.length));
        int padding = alignmentPadding(buffer.size());
        if (padding > 0) {
            buffer.writeBytes(new byte[padding]);
        }
    }

    private int alignmentPadding(int byteLength) {
        int remainder = byteLength % 8;
        return remainder == 0 ? 0 : 8 - remainder;
    }

    private String subtreeUri(ImplicitTileCoordinate coordinate) {
        if (subdivisionScheme == SubdivisionScheme.QUADTREE) {
            return "subtrees/" + rootCode + "/" + coordinate.level() + "/" + coordinate.x() + "/" + coordinate.y() + ".json";
        }
        return "subtrees/" + rootCode + "/" + coordinate.level() + "/" + coordinate.x() + "/" + coordinate.y() + "/" + coordinate.z() + ".json";
    }

    private String bufferUri(ImplicitTileCoordinate coordinate) {
        if (subdivisionScheme == SubdivisionScheme.QUADTREE) {
            return "subtrees/" + rootCode + "/" + coordinate.level() + "/" + coordinate.x() + "/" + coordinate.y() + ".bin";
        }
        return "subtrees/" + rootCode + "/" + coordinate.level() + "/" + coordinate.x() + "/" + coordinate.y() + "/" + coordinate.z() + ".bin";
    }

    private static void requireValues(List<ImplicitTileCoordinate> tiles, Map<ImplicitTileCoordinate, ?> values, String property) {
        for (ImplicitTileCoordinate tile : tiles) {
            if (!values.containsKey(tile)) {
                throw new IllegalStateException("No " + property + " for the available implicit tile " + tile);
            }
        }
    }

    private static class Bitset {
        private final byte[] bytes;
        private int count;

        private Bitset(int bitLength) {
            this.bytes = new byte[(bitLength + 7) / 8];
        }

        private void set(int bitIndex) {
            int byteIndex = bitIndex / 8;
            int bitOffset = bitIndex % 8;
            int mask = 1 << bitOffset;
            if ((bytes[byteIndex] & mask) == 0) {
                bytes[byteIndex] = (byte) (bytes[byteIndex] | mask);
                count++;
            }
        }

        private int count() {
            return count;
        }

        private byte[] toByteArray() {
            return bytes;
        }
    }
}
