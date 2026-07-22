package com.embeddedt.mcdevmcp.mcp;

import com.embeddedt.mcdevmcp.external.ExternalToolException;
import com.embeddedt.mcdevmcp.jsonrpc.ToolCallResult;
import com.embeddedt.mcdevmcp.jsonrpc.ToolDefinition;
import dev.nolij.zson.Zson;
import dev.nolij.zson.ZsonValue;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

public class ToolBuilder {

    /**
     * Build a JSON Schema (as a ZSON map) for a Java record type using reflection.
     */
    private static <T> Map<String, ZsonValue> buildSchema(Class<T> paramClass) {
        if (!paramClass.isRecord()) {
            throw new IllegalArgumentException("Parameter class must be a record: " + paramClass.getName());
        }

        RecordComponent[] components = paramClass.getRecordComponents();
        Map<String, ZsonValue> properties = Zson.object();
        List<Object> required = new ArrayList<>();

        for (RecordComponent comp : components) {
            Class<?> optionalInnerType = optionalInnerType(comp);
            if (optionalInnerType != null) {
                properties.put(comp.getName(), new ZsonValue(typeSchema(optionalInnerType)));
            } else {
                properties.put(comp.getName(), new ZsonValue(typeSchema(comp.getType())));
                required.add(comp.getName());
            }
        }

        return Zson.object(
                Zson.entry("type", "object"),
                Zson.entry("properties", properties),
                Zson.entry("required", required)
        );
    }

    /**
     * If the given record component is declared as {@code Optional<X>}, returns {@code X};
     * otherwise returns {@code null}.
     */
    public static Class<?> optionalInnerType(RecordComponent comp) {
        if (comp.getType() != Optional.class) {
            return null;
        }
        Type generic = comp.getGenericType();
        if (!(generic instanceof ParameterizedType parameterized)) {
            throw new IllegalArgumentException("Optional record component must be parameterized: " + comp.getName());
        }
        Type argument = parameterized.getActualTypeArguments()[0];
        if (!(argument instanceof Class<?> clazz)) {
            throw new IllegalArgumentException("Optional record component must have a concrete type argument: " + comp.getName());
        }
        return clazz;
    }

    /** Returns a ZSON map describing the JSON Schema type for a given Java class. */
    private static Map<String, ZsonValue> typeSchema(Class<?> type) {
        if (type == String.class) {
            return Zson.object(Zson.entry("type", "string"));
        } else if (type == boolean.class || type == Boolean.class) {
            return Zson.object(Zson.entry("type", "boolean"));
        } else if (Number.class.isAssignableFrom(type) || type.isPrimitive()) {
            return Zson.object(Zson.entry("type", "number"));
        } else if (type.isEnum()) {
            List<Object> enumValues = new ArrayList<>();
            for (Object c : type.getEnumConstants()) {
                enumValues.add(c.toString());
            }
            return Zson.object(
                    Zson.entry("type", "string"),
                    Zson.entry("enum", enumValues)
            );
        } else if (type.isRecord()) {
            return buildSchema(type);
        } else {
            return Zson.object(Zson.entry("type", "object"));
        }
    }

    public static <T> ToolDefinition<T> tool(String name, String description,
                                          Class<T> paramClass,
                                          Function<T, CompletableFuture<ToolCallResult>> toolHandler) {
        Map<String, ZsonValue> schema = buildSchema(paramClass);

        return new ToolDefinition<>(name, description, schema, paramClass, toolHandler);
    }
}
