package com.gaia3d.converter.gltf.extension;

import com.gaia3d.basic.types.AttributeType;
import com.gaia3d.process.postprocess.DataType;
import com.gaia3d.process.postprocess.batch.GaiaBatchTableMap;
import com.gaia3d.process.postprocess.pointcloud.PointCloudBuffer;
import com.gaia3d.process.tileprocess.tile.tileset.schema.ClassProperty;
import com.gaia3d.process.tileprocess.tile.tileset.schema.Schema;
import com.gaia3d.process.tileprocess.tile.tileset.schema.SchemaClass;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.*;

/**
 * EXT_structural_metadata
 */
@Slf4j
@Getter
@Setter
public class ExtensionStructuralMetadata {
    private static final String EXTENSION_NAME = "mago_metadata_schema";
    private Schema schema;
    private List<PropertyTable> propertyTables;
    private List<PropertyAttribute> propertyAttributes;

    public static ExtensionStructuralMetadata fromBatchTableMap(GaiaBatchTableMap<String, List<String>> batchTableMap) {
        ExtensionStructuralMetadata metadata = new ExtensionStructuralMetadata();

        List<PropertyTable> propertyTables = new ArrayList<>();
        Schema schema = new Schema();
        schema.setId(EXTENSION_NAME); // This should be dynamically determined based on the batch table

        Map<String, SchemaClass> schemaClasses = new HashMap<>();
        schema.setClasses(schemaClasses);

        String schemaName = EXTENSION_NAME; // This should be dynamically determined based on the batch table

        SchemaClass schemaClass = new SchemaClass();
        schemaClasses.put(schemaName, schemaClass);

        PropertyTable propertyTable = new PropertyTable();
        propertyTable.setClassName(schemaName);

        Map<String, Property> valueProperties = new HashMap<>();
        propertyTable.setProperties(valueProperties);

        int count = batchTableMap.values().stream()
                .mapToInt(List::size)
                .min().orElse(0); // Total count of all properties in the batch table
        propertyTable.setCount(count);
        propertyTables.add(propertyTable);

        Map<String, ClassProperty> metaProperties = new HashMap<>();
        schemaClass.setProperties(metaProperties);
        Map<String, String> propertyIds = propertyIds(batchTableMap.keySet());
        batchTableMap.forEach((name, list) -> {
            String id = propertyIds.get(name);
            ClassProperty classProperty = new ClassProperty();
            classProperty.setName(name);
            classProperty.setDescription("Description for " + name); // Placeholder description
            classProperty.setRequired(true); // Assuming all properties are required for simplicity
            classProperty.setType(DataType.STRING); // Assuming all properties are of type STRING for simplicity
            metaProperties.put(id, classProperty);

            Property property = new Property();
            property.setName(name);
            property.setPrimaryValues(list);
            // Assuming values and stringOffsets are set to 0 for simplicity
            valueProperties.put(id, property);
        });

        metadata.setSchema(schema);
        metadata.setPropertyTables(propertyTables);

        return metadata;
    }

    /**
     * Property ids must match {@code ^[a-zA-Z_][a-zA-Z0-9_]*$}, so other characters become {@code _} and a column
     * name without any id character left (Korean, for example) or a clash gets {@code property_<n>}. The column name
     * stays as the property name.
     */
    static Map<String, String> propertyIds(Collection<String> names) {
        Map<String, String> ids = new HashMap<>();
        Set<String> used = new HashSet<>();
        SortedSet<String> sorted = new TreeSet<>(names);
        for (String name : sorted) {
            if (name.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
                ids.put(name, name);
                used.add(name);
            }
        }
        int index = 0;
        for (String name : sorted) {
            if (ids.containsKey(name)) {
                continue;
            }
            String id = name.replaceAll("[^a-zA-Z0-9_]", "_");
            if (!id.isEmpty() && Character.isDigit(id.charAt(0))) {
                id = "_" + id;
            }
            while (id.replace("_", "").isEmpty() || used.contains(id)) {
                id = "property_" + index++;
            }
            ids.put(name, id);
            used.add(id);
        }
        return ids;
    }

    public static ExtensionStructuralMetadata fromPointCloudBuffer(PointCloudBuffer pointCloudBuffer) {
        ExtensionStructuralMetadata metadata = new ExtensionStructuralMetadata();

        Schema schema = new Schema();
        schema.setId(EXTENSION_NAME);
        metadata.setSchema(schema);

        Map<String, SchemaClass> schemaClasses = new HashMap<>();
        schema.setClasses(schemaClasses);

        String schemaName = "TEST_SCHEMA"; // This should be dynamically determined based on the batch table

        SchemaClass schemaClass = new SchemaClass();
        schemaClasses.put(schemaName, schemaClass);

        // propertyAttributes
        List<PropertyAttribute> propertyAttributes = new ArrayList<>();
        metadata.setPropertyAttributes(propertyAttributes);

        PropertyAttribute propertyAttribute = new PropertyAttribute();
        Map<String, Attribute> valueProperties = new HashMap<>();
        propertyAttribute.setClassName(schemaName);
        propertyAttribute.setProperties(valueProperties);
        metadata.getPropertyAttributes().add(propertyAttribute);

        Map<String, ClassProperty> metaProperties = new HashMap<>();
        schemaClass.setProperties(metaProperties);
        AttributeType intensityAttribute = AttributeType.INTENSITY;
        if (pointCloudBuffer.getIntensities() != null) {
            ClassProperty classProperty = new ClassProperty();
            classProperty.setName(intensityAttribute.getName());
            classProperty.setDescription("Intensity values for point cloud");
            classProperty.setType(DataType.SCALAR);
            classProperty.setComponentType("UINT16");
            classProperty.setRequired(true);
            metaProperties.put(intensityAttribute.getName(), classProperty);

            Attribute attribute = new Attribute();
            attribute.setAttribute(intensityAttribute.getAccessor());
            valueProperties.put(intensityAttribute.getName(), attribute);
        }

        AttributeType classificationAttribute = AttributeType.CLASSIFICATION;
        if (pointCloudBuffer.getClassifications() != null) {
            ClassProperty classProperty = new ClassProperty();
            classProperty.setName(classificationAttribute.getName());
            classProperty.setDescription("Classification values for point cloud");
            classProperty.setType(DataType.SCALAR);
            classProperty.setComponentType("UINT16");
            classProperty.setRequired(true);
            metaProperties.put(classificationAttribute.getName(), classProperty);

            Attribute attribute = new Attribute();
            attribute.setAttribute(classificationAttribute.getAccessor());
            valueProperties.put(classificationAttribute.getName(), attribute);
        }
        return metadata;
    }
}
