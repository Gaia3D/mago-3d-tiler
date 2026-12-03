package com.gaia3d.converter.gltf.extension;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@Tag("default")
class ExtensionStructuralMetadataTest {
    @Test
    void propertyIdsFollowThePatternAndStayUnique() {
        List<String> names = List.of("FRTP_CD", "grid-id", "grid_id", "갱신년도", "임상코드", "2020_area", "property_0", "name");
        Map<String, String> ids = ExtensionStructuralMetadata.propertyIds(names);

        assertEquals(names.size(), new HashSet<>(ids.values()).size());
        ids.values().forEach(id -> assertTrue(id.matches("^[a-zA-Z_][a-zA-Z0-9_]*$"), id));
        assertEquals("FRTP_CD", ids.get("FRTP_CD"));
        assertEquals("grid_id", ids.get("grid_id"));
        assertEquals("property_0", ids.get("property_0"));
        assertEquals("name", ids.get("name"));
        assertEquals("_2020_area", ids.get("2020_area"));
        assertNotEquals("grid_id", ids.get("grid-id"));
    }
}
