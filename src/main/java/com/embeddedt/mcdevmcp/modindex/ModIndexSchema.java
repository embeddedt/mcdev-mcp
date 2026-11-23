package com.embeddedt.mcdevmcp.modindex;

import graphql.ParseAndValidate;
import graphql.language.Definition;
import graphql.language.Description;
import graphql.language.DirectiveDefinition;
import graphql.language.Document;
import graphql.language.EnumTypeDefinition;
import graphql.language.FieldDefinition;
import graphql.language.InputObjectTypeDefinition;
import graphql.language.InputValueDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.ObjectTypeDefinition;
import graphql.language.OperationDefinition;
import graphql.language.ScalarTypeDefinition;
import graphql.language.SchemaDefinition;
import graphql.language.Type;
import graphql.language.TypeDefinition;
import graphql.language.UnionTypeDefinition;
import graphql.parser.InvalidSyntaxException;
import graphql.parser.Parser;
import graphql.parser.ParserEnvironment;
import graphql.parser.ParserOptions;
import graphql.language.AstPrinter;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeUtil;
import graphql.schema.idl.UnExecutableSchemaGenerator;
import graphql.validation.ValidationError;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The bundled mod index schema. This is the only class that touches graphql-java, so the library stays unloaded
 * until a mod index tool is first called.
 */
public final class ModIndexSchema {
    private static final String RESOURCE = "/mod-index/schema.graphql";

    /** Fields the server adds to every predicate input; documented once in the tool description instead. */
    private static final Set<String> PREDICATE_OPERATORS = Set.of("not", "anyOf", "allOf", "noneOf", "isNull");
    /** Admin-only or internal parts of the schema that a read-only client can't use. */
    private static final Set<String> HIDDEN_TYPES = Set.of("Mutation", "Permission",
            "IntModInformation", "IntModDownloadUrl", "IntPlatformInformation");
    private static final Set<String> HIDDEN_DIRECTIVES = Set.of("requires");
    private static final Set<String> BUILTIN_SCALARS = Set.of("String", "Int", "Float", "Boolean", "ID");

    private static final ModIndexSchema INSTANCE = load();

    private final GraphQLSchema schema;
    /** Display forms of every type, keyed by name, with the predicate operators removed and descriptions trimmed. */
    private final Map<String, TypeDefinition<?>> displayTypes;

    private ModIndexSchema(GraphQLSchema schema, Map<String, TypeDefinition<?>> displayTypes) {
        this.schema = schema;
        this.displayTypes = displayTypes;
    }

    private static ModIndexSchema load() {
        String sdl;
        try (InputStream stream = ModIndexSchema.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) {
                throw new IllegalStateException("Mod index schema missing from resources");
            }
            sdl = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read mod index schema", e);
        }

        Document document = Parser.parse(ParserEnvironment.newParserEnvironment()
                .document(sdl)
                .parserOptions(ParserOptions.getDefaultSdlParserOptions())
                .build());

        List<Definition> kept = new ArrayList<>();
        Map<String, TypeDefinition<?>> displayTypes = new TreeMap<>();
        for (Definition<?> definition : document.getDefinitions()) {
            if (definition instanceof SchemaDefinition schemaDefinition) {
                kept.add(schemaDefinition.transform(b -> b.operationTypeDefinitions(
                        schemaDefinition.getOperationTypeDefinitions().stream()
                                .filter(op -> op.getName().equals("query"))
                                .toList())));
            } else if (definition instanceof DirectiveDefinition directive) {
                if (!HIDDEN_DIRECTIVES.contains(directive.getName())) {
                    kept.add(directive);
                }
            } else if (definition instanceof TypeDefinition<?> type) {
                if (HIDDEN_TYPES.contains(type.getName())) continue;
                TypeDefinition<?> visible = withoutInternalFields(type);
                kept.add(visible);
                displayTypes.put(visible.getName(), forDisplay(visible));
            } else {
                kept.add(definition);
            }
        }

        var registry = new SchemaParser().buildRegistry(document.transform(b -> b.definitions(kept)));
        return new ModIndexSchema(UnExecutableSchemaGenerator.makeUnExecutableSchema(registry), displayTypes);
    }

    /** Drops the underscore-prefixed internal endpoints, which the server marks as deprecated. */
    private static TypeDefinition<?> withoutInternalFields(TypeDefinition<?> type) {
        if (type instanceof ObjectTypeDefinition object) {
            return object.transform(b -> b.fieldDefinitions(object.getFieldDefinitions().stream()
                    .filter(f -> !f.getName().startsWith("_"))
                    .toList()));
        }
        return type;
    }

    private static TypeDefinition<?> forDisplay(TypeDefinition<?> type) {
        if (type instanceof ObjectTypeDefinition object) {
            return object.transform(b -> b
                    .description(trim(object.getDescription()))
                    .fieldDefinitions(object.getFieldDefinitions().stream().map(ModIndexSchema::trimField).toList()));
        } else if (type instanceof InterfaceTypeDefinition iface) {
            return iface.transform(b -> b
                    .description(trim(iface.getDescription()))
                    .definitions(iface.getFieldDefinitions().stream().map(ModIndexSchema::trimField).toList()));
        } else if (type instanceof InputObjectTypeDefinition input) {
            boolean isPredicate = input.getInputValueDefinitions().stream()
                    .anyMatch(v -> v.getName().equals("anyOf"));
            return input.transform(b -> b
                    .description(trim(input.getDescription()))
                    .inputValueDefinitions(input.getInputValueDefinitions().stream()
                            .filter(v -> !isPredicate || !PREDICATE_OPERATORS.contains(v.getName()))
                            .map(ModIndexSchema::trimInputValue)
                            .toList()));
        } else if (type instanceof EnumTypeDefinition enumType) {
            return enumType.transform(b -> b
                    .description(trim(enumType.getDescription()))
                    .enumValueDefinitions(enumType.getEnumValueDefinitions().stream()
                            .map(v -> v.transform(vb -> vb.description(trim(v.getDescription()))))
                            .toList()));
        } else if (type instanceof ScalarTypeDefinition scalar) {
            return scalar.transform(b -> b.description(trim(scalar.getDescription())));
        }
        return type;
    }

    private static FieldDefinition trimField(FieldDefinition field) {
        return field.transform(b -> b
                .description(trim(field.getDescription()))
                .inputValueDefinitions(field.getInputValueDefinitions().stream()
                        .map(ModIndexSchema::trimInputValue)
                        .toList()));
    }

    private static InputValueDefinition trimInputValue(InputValueDefinition value) {
        return value.transform(b -> b.description(trim(value.getDescription())));
    }

    private static Description trim(Description description) {
        if (description == null) return null;
        String content = description.getContent().strip();
        return new Description(content, description.getSourceLocation(), content.contains("\n"));
    }

    /**
     * Checks {@code query} against the bundled schema.
     *
     * @return problems found, empty if the query is valid
     */
    public static List<String> validate(String query) {
        Document document;
        try {
            document = Parser.parse(query);
        } catch (InvalidSyntaxException e) {
            return List.of(e.getMessage());
        }
        for (Definition<?> definition : document.getDefinitions()) {
            if (definition instanceof OperationDefinition operation
                    && operation.getOperation() != OperationDefinition.Operation.QUERY) {
                return List.of("Only queries are supported; " + operation.getOperation().name().toLowerCase(Locale.ROOT)
                        + " operations are not allowed.");
            }
        }
        return ParseAndValidate.validate(INSTANCE.schema, document).stream()
                .map(ValidationError::getMessage)
                .toList();
    }

    /**
     * With no type names, lists every type with the first line of its description. Otherwise prints the named
     * types plus the types they reference, up to {@code depth} levels away.
     */
    public static String describe(List<String> typeNames, int depth) {
        return typeNames.isEmpty() ? INSTANCE.index() : INSTANCE.definitions(typeNames, depth);
    }

    private String index() {
        Map<String, List<TypeDefinition<?>>> byKind = new LinkedHashMap<>();
        for (String kind : List.of("Object types", "Interfaces", "Input types (filters and ordering)", "Enums", "Scalars")) {
            byKind.put(kind, new ArrayList<>());
        }
        for (TypeDefinition<?> type : displayTypes.values()) {
            if (isConnectionPlumbing(type.getName())) continue;
            String kind = switch (type) {
                case ObjectTypeDefinition ignored -> "Object types";
                case InterfaceTypeDefinition ignored -> "Interfaces";
                case InputObjectTypeDefinition ignored -> "Input types (filters and ordering)";
                case EnumTypeDefinition ignored -> "Enums";
                default -> "Scalars";
            };
            byKind.get(kind).add(type);
        }

        StringBuilder sb = new StringBuilder("""
                Types in the mod index schema. Pass names in `types` to get their full definitions.
                Root: Query { gameVersions, gameVersion(version, loader) }; everything else hangs off GameVersion.
                """);
        byKind.forEach((kind, types) -> {
            sb.append('\n').append(kind).append(":\n");
            types.sort(Comparator.comparing(TypeDefinition::getName));
            for (TypeDefinition<?> type : types) {
                sb.append("  ").append(type.getName());
                String summary = summary(type);
                if (!summary.isEmpty()) sb.append(" - ").append(summary);
                sb.append('\n');
            }
        });
        return sb.toString();
    }

    private static String summary(TypeDefinition<?> type) {
        Description description = switch (type) {
            case ObjectTypeDefinition t -> t.getDescription();
            case InterfaceTypeDefinition t -> t.getDescription();
            case InputObjectTypeDefinition t -> t.getDescription();
            case EnumTypeDefinition t -> t.getDescription();
            case ScalarTypeDefinition t -> t.getDescription();
            default -> null;
        };
        if (description == null) return "";
        String content = description.getContent();
        int newline = content.indexOf('\n');
        return newline < 0 ? content : content.substring(0, newline);
    }

    private String definitions(List<String> typeNames, int depth) {
        Map<String, String> byLowerName = new LinkedHashMap<>();
        for (String name : displayTypes.keySet()) {
            byLowerName.put(name.toLowerCase(Locale.ROOT), name);
        }

        Set<String> included = new LinkedHashSet<>();
        Deque<Map.Entry<String, Integer>> queue = new ArrayDeque<>();
        List<String> unknown = new ArrayList<>();
        for (String requested : typeNames) {
            String name = byLowerName.get(requested.toLowerCase(Locale.ROOT));
            if (name == null) {
                unknown.add(requested);
            } else if (included.add(name)) {
                queue.add(Map.entry(name, 0));
            }
        }

        while (!queue.isEmpty()) {
            var next = queue.poll();
            if (next.getValue() >= depth) continue;
            for (String referenced : referencedTypes(displayTypes.get(next.getKey()))) {
                if (included.add(referenced)) {
                    queue.add(Map.entry(referenced, next.getValue() + 1));
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        if (!unknown.isEmpty()) {
            sb.append("# Unknown types: ").append(String.join(", ", unknown))
                    .append(". Call without `types` to list them all.\n\n");
        }
        for (String name : included) {
            sb.append(AstPrinter.printAst(displayTypes.get(name))).append("\n\n");
        }
        return sb.toString().strip();
    }

    /**
     * Types worth expanding from {@code type}. Connection and edge wrappers resolve to their node type, since their
     * shape is the same everywhere and is explained in the tool description.
     */
    private Set<String> referencedTypes(TypeDefinition<?> type) {
        List<Type> types = new ArrayList<>();
        List<FieldDefinition> fields = switch (type) {
            case ObjectTypeDefinition t -> {
                t.getImplements().forEach(types::add);
                yield t.getFieldDefinitions();
            }
            case InterfaceTypeDefinition t -> {
                t.getImplements().forEach(types::add);
                yield t.getFieldDefinitions();
            }
            default -> List.of();
        };
        for (FieldDefinition field : fields) {
            types.add(field.getType());
            field.getInputValueDefinitions().forEach(arg -> types.add(arg.getType()));
        }
        if (type instanceof InputObjectTypeDefinition input) {
            input.getInputValueDefinitions().forEach(v -> types.add(v.getType()));
        } else if (type instanceof UnionTypeDefinition union) {
            types.addAll(union.getMemberTypes());
        }

        Set<String> names = new LinkedHashSet<>();
        for (Type t : types) {
            String name = TypeUtil.unwrapAll(t).getName();
            if (name.endsWith("Connection") || name.endsWith("Edge")) {
                name = name.substring(0, name.length() - (name.endsWith("Edge") ? "Edge" : "Connection").length());
            }
            if (BUILTIN_SCALARS.contains(name) || name.equals("PageInfo") || !displayTypes.containsKey(name)) continue;
            names.add(name);
        }
        return names;
    }

    private boolean isConnectionPlumbing(String name) {
        if (name.equals("PageInfo")) return true;
        for (String suffix : List.of("Connection", "Edge")) {
            if (name.endsWith(suffix) && displayTypes.containsKey(name.substring(0, name.length() - suffix.length()))) {
                return true;
            }
        }
        return false;
    }
}
