package com.springconfigdrift.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Flattens nested YAML structures into dot-delimited keys.
 * <p>
 * Examples:
 * <pre>
 * server:
 *   port: 8080
 * </pre>
 * becomes {@code server.port = 8080}
 */
public final class YamlFlattener {

    public Map<String, String> flatten(Map<String, Object> source) {
        Map<String, String> result = new LinkedHashMap<>();
        if (source == null || source.isEmpty()) {
            return result;
        }
        flattenInto("", source, result);
        return result;
    }

    @SuppressWarnings("unchecked")
    private void flattenInto(String prefix, Object value, Map<String, String> result) {
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Object rawKey = entry.getKey();
                if (rawKey == null) {
                    continue;
                }
                String key = rawKey.toString();
                String childPrefix = prefix.isEmpty() ? key : prefix + "." + key;
                flattenInto(childPrefix, entry.getValue(), result);
            }
        } else if (value instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                String childPrefix = prefix + "[" + i + "]";
                flattenInto(childPrefix, list.get(i), result);
            }
        } else {
            if (!prefix.isEmpty()) {
                result.put(prefix, value == null ? "null" : String.valueOf(value));
            }
        }
    }
}

