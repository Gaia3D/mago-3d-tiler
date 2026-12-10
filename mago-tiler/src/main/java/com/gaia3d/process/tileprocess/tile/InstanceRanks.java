package com.gaia3d.process.tileprocess.tile;

import org.joml.Vector3d;

import java.util.Comparator;
import java.util.List;

/**
 * A pseudo-random rank per instance, fixed by its position, stored as the serial (0 .. n-1). Instances sorted by rank
 * stay sorted when split into quadrants, so the lowest ranked instances of any node are its first ones, and a subset
 * "rank below t" of a node always contains the same subset of its parent within the child's bounds. The rank does
 * not depend on the input order or on chance, so the output is the same on every run.
 */
final class InstanceRanks {
    private InstanceRanks() {
    }

    static void assign(List<TileInfo> tileInfos) {
        for (TileInfo tileInfo : tileInfos) {
            Vector3d position = tileInfo.getTileTransformInfo().getPosition();
            long hash = mix(Double.doubleToLongBits(position.x) * 31 + Double.doubleToLongBits(position.y));
            tileInfo.setSerial((int) (hash >>> 33));
        }
        tileInfos.sort(Comparator.comparingInt(TileInfo::getSerial).thenComparingDouble(tileInfo -> tileInfo.getTileTransformInfo().getPosition().x));
        for (int i = 0; i < tileInfos.size(); i++) {
            tileInfos.get(i).setSerial(i);
        }
    }

    /**
     * @param tileInfos instances sorted by rank
     * @return how many of the first instances rank below the given rank
     */
    static int countBelow(List<TileInfo> tileInfos, long rank) {
        int count = 0;
        for (TileInfo tileInfo : tileInfos) {
            if (tileInfo.getSerial() >= rank) {
                break;
            }
            count++;
        }
        return count;
    }

    private static long mix(long value) {
        // splitmix64 finalizer
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
