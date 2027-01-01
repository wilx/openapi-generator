package org.openapitools.codegen.validations.oas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Sufficient conditions for ruling out every exclusive match, independent of witness search. */
final class OneOfProof {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final Set<String> ANNOTATIONS = Set.of("title", "description", "example", "examples", "default", "externalDocs");
    private static final Set<String> MAPS = Set.of("properties", "patternProperties", "dependentSchemas");
    private static final Set<String> LISTS = Set.of("allOf", "anyOf", "oneOf", "prefixItems");
    private static final Set<String> SCHEMAS = Set.of("items", "not", "additionalProperties", "propertyNames", "contains");
    private final Set<JsonNode> active = Collections.newSetFromMap(new IdentityHashMap<>());
    private final OneOfMatch match;
    private int remaining = 16_384;

    OneOfProof(OneOfMatch match) {
        this.match = match;
    }

    String explain(JsonNode members) {
        Map<JsonNode, List<Integer>> groups = new LinkedHashMap<>();
        for (int i = 0; i < members.size(); i++) {
            JsonNode key = constraints(members.get(i));
            if (key == null) {
                return "";
            }
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(i);
        }
        // Every member in a repeated group necessarily matches another index.
        if (groups.values().stream().anyMatch(indices -> indices.size() == 1)) {
            return "";
        }
        return groups.size() == 1 ? "all " + members.size() + " alternatives are equivalent"
                : members.size() + " alternatives in " + groups.size() + " groups of equivalent alternatives";
    }

    // Only descend into schema positions. An object in enum or const is data,
    // and a field named "description" inside properties is a property name.
    private JsonNode constraints(JsonNode schema) {
        if (--remaining < 0 || active.size() >= 48 || !active.add(schema)) {
            return null;
        }
        try {
            if (schema.isBoolean()) {
                return schema;
            }
            if (!schema.isObject() || schema.has("$id") || schema.has("$schema")
                    || schema.has("$dynamicRef") || schema.has("$vocabulary") || schema.has("if")) {
                return null;
            }
            if (schema.has("$ref")) {
                JsonNode referenced = constraints(match.reference(schema));
                if (!match.modern || referenced == null || schema.size() == 1) {
                    return referenced;
                }
                // In 3.1 the siblings apply too. Keep this reference in place.
            }
            ObjectNode result = JSON.objectNode();
            for (Iterator<String> it = schema.fieldNames(); it.hasNext();) {
                String name = it.next();
                JsonNode value = schema.get(name);
                if (ANNOTATIONS.contains(name)) {
                    continue;
                }
                if (MAPS.contains(name)) {
                    ObjectNode fields = result.putObject(name);
                    for (Iterator<String> keys = value.fieldNames(); keys.hasNext();) {
                        String field = keys.next();
                        JsonNode child = constraints(value.get(field));
                        if (child == null) {
                            return null;
                        }
                        fields.set(field, child);
                    }
                } else if (LISTS.contains(name)) {
                    ArrayNode list = result.putArray(name);
                    for (JsonNode member : value) {
                        JsonNode child = constraints(member);
                        if (child == null) {
                            return null;
                        }
                        list.add(child);
                    }
                } else if (SCHEMAS.contains(name)) {
                    JsonNode child = constraints(value);
                    if (child == null) {
                        return null;
                    }
                    result.set(name, child);
                } else {
                    result.set(name, value);
                }
            }
            return result;
        } finally {
            active.remove(schema);
        }
    }
}
