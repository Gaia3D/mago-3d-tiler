package com.gaia3d.converter.loader;

import com.gaia3d.converter.kml.TileTransformInfo;
import org.joml.Vector3d;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class InstancedTempFileHelperTest {
    @TempDir
    File tempDir;

    @Test
    void instancesComeBackWithOneSharedAttributeMapPerFeature() {
        Map<String, String> forest = Map.of("FRTP_CD", "1", "name", "소나무");
        Map<String, String> other = Map.of("FRTP_CD", "2");
        List<TileTransformInfo> instances = List.of(
                instance("tree", forest, new Vector3d(127.1, 37.5, 10.0), 30.0),
                instance("tree", forest, new Vector3d(127.2, 37.6, 11.0), 60.0),
                instance("tree", other, new Vector3d(127.3, 37.7, 12.0), 90.0),
                TileTransformInfo.builder().name(null).altitudeMode("absolute").href("model.glb").scaleX(1).scaleY(2).scaleZ(3).build());

        File file = new File(tempDir, "chunk.instance-temp");
        InstancedTempFileHelper.write(file, instances);
        List<TileTransformInfo> read = InstancedTempFileHelper.read(file);

        assertEquals(4, read.size());
        assertEquals(forest, read.get(0).getProperties());
        assertSame(read.get(0).getProperties(), read.get(1).getProperties());
        assertEquals(other, read.get(2).getProperties());
        assertEquals(new Vector3d(127.2, 37.6, 11.0), read.get(1).getPosition());
        assertEquals(60.0, read.get(1).getHeading());
        assertEquals("tree", read.get(2).getName());

        TileTransformInfo last = read.get(3);
        assertNull(last.getName());
        assertNull(last.getPosition());
        assertNull(last.getProperties());
        assertEquals("absolute", last.getAltitudeMode());
        assertEquals("model.glb", last.getHref());
        assertEquals(2.0, last.getScaleY());
        assertEquals(3.0, last.getScaleZ());
    }

    private static TileTransformInfo instance(String name, Map<String, String> properties, Vector3d position, double heading) {
        return TileTransformInfo.builder().name(name).properties(properties).position(position).heading(heading)
                .scaleX(5).scaleY(5).scaleZ(5).build();
    }
}
