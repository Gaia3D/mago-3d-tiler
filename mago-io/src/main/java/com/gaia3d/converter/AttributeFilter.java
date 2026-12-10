package com.gaia3d.converter;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import org.geotools.api.feature.simple.SimpleFeature;
import org.geotools.api.feature.type.AttributeDescriptor;

import java.util.List;

@Getter
@Setter
@AllArgsConstructor
public class AttributeFilter {
    private final String attributeName;
    private final String attributeValue;

    /**
     * Whether a feature passes the filters: no filters, or any filter matching.
     */
    public static boolean accepts(List<AttributeFilter> filters, SimpleFeature feature) {
        if (filters == null || filters.isEmpty()) {
            return true;
        }
        for (AttributeFilter filter : filters) {
            if (filter.matches(feature)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether the column (any case) holds the value; numbers are compared as numbers, so {@code 3} matches 3.0.
     */
    public boolean matches(SimpleFeature feature) {
        Object value = attributeOf(feature, attributeName);
        String text = value == null ? "null" : value.toString().trim();
        if (attributeValue.equals(text)) {
            return true;
        }
        try {
            return Double.parseDouble(attributeValue.trim()) == Double.parseDouble(text);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * The attribute of a column, matching its name in any case.
     */
    public static Object attributeOf(SimpleFeature feature, String column) {
        if (column == null) {
            return null;
        }
        Object value = feature.getAttribute(column);
        if (value != null) {
            return value;
        }
        for (AttributeDescriptor descriptor : feature.getFeatureType().getAttributeDescriptors()) {
            if (descriptor.getLocalName().equalsIgnoreCase(column)) {
                return feature.getAttribute(descriptor.getLocalName());
            }
        }
        return null;
    }
}
