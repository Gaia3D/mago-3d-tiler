package com.gaia3d.process.postprocess.batch;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
@RequiredArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class GaiaBatchTableMap<K, V> extends HashMap<K, V> {

    /**
     * Adds the attributes of the feature whose fixed columns were just added. A key that earlier features lack gets
     * an empty value for them, so each value stays in the row of its feature.
     */
    public static void addAttributes(GaiaBatchTableMap<String, List<String>> table, Map<String, String> attributes) {
        int row = rowCount(table) - 1;
        attributes.forEach((key, value) -> {
            List<String> column = table.computeIfAbsent(key, k -> new ArrayList<>(Collections.nCopies(row, "")));
            while (column.size() < row) {
                column.add("");
            }
            column.add(value);
        });
    }

    /**
     * Pads every column to the number of features, for keys the last features lack.
     */
    public static void fillRows(GaiaBatchTableMap<String, List<String>> table) {
        int rows = rowCount(table);
        table.values().forEach(column -> {
            while (column.size() < rows) {
                column.add("");
            }
        });
    }

    private static int rowCount(GaiaBatchTableMap<String, List<String>> table) {
        return table.values().stream().mapToInt(List::size).max().orElse(0);
    }
}
