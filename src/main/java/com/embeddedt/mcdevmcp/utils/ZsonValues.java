package com.embeddedt.mcdevmcp.utils;

import dev.nolij.zson.ZsonValue;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Accessors for pulling typed values out of a Zson-parsed {@code Map<String, ZsonValue>}. */
public final class ZsonValues {
    private ZsonValues() {}

    /** Returns the string at {@code field}, or {@code null} if absent or not a string. */
    public static String str(Map<String, ZsonValue> obj, String field) {
        ZsonValue v = obj.get(field);
        return (v != null && v.value instanceof String s) ? s : null;
    }

    /** Returns the raw number at {@code field}, or {@code 0} if absent or null. */
    public static Object num(Map<String, ZsonValue> obj, String field) {
        ZsonValue v = obj.get(field);
        return (v != null && v.value != null) ? v.value : 0;
    }

    /** Returns the list of strings at {@code field}, silently dropping non-string elements; empty if absent. */
    @SuppressWarnings("unchecked")
    public static List<String> strList(Map<String, ZsonValue> obj, String field) {
        ZsonValue v = obj.get(field);
        if (v == null || !(v.value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .collect(Collectors.toList());
    }

    /** Returns the nested object at {@code field}, or {@code null} if absent or not an object. */
    @SuppressWarnings("unchecked")
    public static Map<String, ZsonValue> map(Map<String, ZsonValue> obj, String field) {
        ZsonValue v = obj.get(field);
        return (v != null && v.value instanceof Map<?, ?> m) ? (Map<String, ZsonValue>) m : null;
    }

    /** Returns the list of nested objects at {@code field}, silently dropping non-object elements; empty if absent. */
    @SuppressWarnings("unchecked")
    public static List<Map<String, ZsonValue>> mapList(Map<String, ZsonValue> obj, String field) {
        ZsonValue v = obj.get(field);
        if (v == null || !(v.value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream()
                .filter(Map.class::isInstance)
                .map(m -> (Map<String, ZsonValue>) m)
                .collect(Collectors.toList());
    }
}
