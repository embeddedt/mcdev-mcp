package com.embeddedt.mcdevmcp.jsonrpc;

import com.embeddedt.mcdevmcp.external.ExternalToolException;
import com.embeddedt.mcdevmcp.mcp.ToolBuilder;
import dev.nolij.zson.ZsonValue;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

public record ToolDefinition<T>(
        String name,
        String description,
        Map<String, ZsonValue> inputSchema,
        Class<T> paramClass,
        Function<T, CompletableFuture<ToolCallResult>> toolHandler
) {
    /**
     * Deserialize a ZSON arguments map into a record instance of {@code paramClass}.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T> T deserialize(Map<String, ?> args, Class<T> paramClass) {
        RecordComponent[] components = paramClass.getRecordComponents();
        Object[] values = new Object[components.length];

        for (int i = 0; i < components.length; i++) {
            RecordComponent comp = components[i];
            Object entry = args.get(comp.getName());
            Object raw;
            if (entry instanceof ZsonValue zv) {
                raw = zv.value;
            } else {
                raw = entry;
            }

            Class<?> optionalInnerType = ToolBuilder.optionalInnerType(comp);
            Class<?> targetType = optionalInnerType != null ? optionalInnerType : comp.getType();

            if (raw == null) {
                if (optionalInnerType != null) {
                    values[i] = Optional.empty();
                    continue;
                }
                throw new IllegalArgumentException("Required argument '" + comp.getName() + "' is missing");
            }

            if (targetType.isEnum() && raw instanceof String s) {
                Class<Enum> enumClass = (Class<Enum>) targetType;
                raw = Arrays.stream(enumClass.getEnumConstants())
                        .filter(e -> e.toString().equalsIgnoreCase(s))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("Unknown value: " + s + " for " + enumClass.getSimpleName()));
            } else if (raw instanceof Number n) {
                if (targetType == Integer.class || targetType == int.class) {
                    if (!(n instanceof Integer)) {
                        double d = n.doubleValue();
                        raw = d >= Integer.MAX_VALUE ? Integer.MAX_VALUE
                                : (d <= Integer.MIN_VALUE ? Integer.MIN_VALUE : n.intValue());
                    }
                } else if (targetType == Long.class || targetType == long.class) {
                    raw = n.longValue();
                } else if (targetType == Double.class || targetType == double.class) {
                    raw = n.doubleValue();
                } else if (targetType == Float.class || targetType == float.class) {
                    raw = n.floatValue();
                } else if (targetType == Short.class || targetType == short.class) {
                    raw = n.shortValue();
                } else if (targetType == Byte.class || targetType == byte.class) {
                    raw = n.byteValue();
                }
            }
            values[i] = optionalInnerType != null ? Optional.of(raw) : raw;
        }

        Class<?>[] paramTypes = Arrays.stream(components)
                .map(RecordComponent::getType)
                .toArray(Class<?>[]::new);
        try {
            return paramClass.getDeclaredConstructor(paramTypes).newInstance(values);
        } catch (Exception e) {
            throw new RuntimeException("Failed to instantiate " + paramClass.getSimpleName(), e);
        }
    }

    public CompletableFuture<ToolCallResult> execute(T params) {
        CompletableFuture<ToolCallResult> cf;
        try {
            cf = toolHandler.apply(params);
        } catch (Exception e) {
            cf = CompletableFuture.failedFuture(e);
        }
        return cf.exceptionally(error -> {
            Throwable cause = (error instanceof CompletionException && error.getCause() != null)
                    ? error.getCause() : error;
            if (cause instanceof ExternalToolException externalToolException) {
                return ToolCallResult.error(
                        "# standard output\n\n" + externalToolException.getStandardOutput()
                                + "# standard error\n\n" + externalToolException.getStandardError());
            } else {
                StringWriter sw = new StringWriter();
                try (PrintWriter pw = new PrintWriter(sw)) {
                    cause.printStackTrace(pw);
                }
                return ToolCallResult.error("Tool call failed: " + sw);
            }
        });
    }

    public CompletableFuture<ToolCallResult> execute(Map<String, ?> args) {
        try {
            T params = deserialize(args, paramClass);
            return execute(params);
        } catch (Exception e) {
            StringWriter sw = new StringWriter();
            try (PrintWriter pw = new PrintWriter(sw)) {
                e.printStackTrace(pw);
            }
            return CompletableFuture.completedFuture(ToolCallResult.error("Tool arg deserialization failed: " + sw.toString()));
        }
    }
}
