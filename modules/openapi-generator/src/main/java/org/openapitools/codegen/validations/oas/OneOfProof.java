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
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.openapitools.codegen.validations.oas.OneOfMatch.Result;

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

    String explain(JsonNode members, JsonNode siblings) {
        Map<JsonNode, List<Integer>> groups = new LinkedHashMap<>();
        for (int i = 0; i < members.size(); i++) {
            JsonNode key = constraints(members.get(i));
            if (key == null) {
                return "";
            }
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(i);
        }
        String counts = members.size() + " alternatives in " + groups.size() + " groups";
        if (groups.size() == 1) {
            return members.size() + " equivalent alternatives";
        }
        if (groups.size() < members.size() && groups.size() <= 5) {
            counts += " of sizes " + groups.values().stream().map(List::size).collect(Collectors.toList());
        }
        JsonNode enclosing = constraints(siblings);
        if (enclosing == null) {
            return "";
        }
        List<String> reasons = new ArrayList<>();
        for (Map.Entry<JsonNode, List<Integer>> entry : groups.entrySet()) {
            // Every member in a repeated group necessarily matches another index.
            if (entry.getValue().size() == 1) {
                String reason = covered(entry.getKey(), entry.getValue().get(0), enclosing, groups);
                if (reason == null) {
                    return "";
                }
                if (reasons.size() < 3) {
                    reasons.add(reason);
                }
            }
        }
        return counts + (reasons.isEmpty() ? ", each containing equivalent alternatives" : ", " + String.join(", ", reasons));
    }

    private String covered(JsonNode source, int index, JsonNode enclosing, Map<JsonNode, List<Integer>> groups) {
        List<JsonNode> context = List.of(enclosing);
        // A conflict on an optional property still allows omission. A required
        // property does not rule out non-objects or a direction-specific use.
        if ("object".equals(source.path("type").asText()) && !source.path("nullable").asBoolean()) {
            for (JsonNode name : source.path("required")) {
                JsonNode field = source.path("properties").path(name.asText());
                if (field.isMissingNode() || directional(field)) {
                    continue;
                }
                List<JsonNode> restrictions = fieldConstraints(context, name.asText());
                if (!restrictions.isEmpty() && restrictions.stream().noneMatch(OneOfProof::directional)
                        && finiteImplication(field, JSON.booleanNode(false), restrictions)) {
                    return index + " cannot supply required " + name;
                }
            }
        }
        for (Map.Entry<JsonNode, List<Integer>> other : groups.entrySet()) {
            if (--remaining < 0 || match.exhausted()) {
                break;
            }
            if (other.getKey() != source) {
                List<String> fields = new ArrayList<>();
                if (implies(source, other.getKey(), context, "", fields)) {
                    return index + " implies " + other.getValue().get(0) + " under constraints on " + String.join(", ", fields);
                }
            }
        }
        return null;
    }

    private static boolean directional(JsonNode field) {
        return field.path("readOnly").asBoolean() || field.path("writeOnly").asBoolean();
    }

    // Keep every assertion except the differing property schemas identical.
    // Matching required lists take care of absence. For supplied fields prove
    // implication separately, always against the SAME alternative.
    private boolean implies(JsonNode source, JsonNode target, List<JsonNode> context, String path, List<String> fields) {
        if (--remaining < 0 || !source.isObject() || !target.isObject()
                || !source.has("properties") || !target.has("properties")
                || !withoutFields(source).equals(withoutFields(target))) {
            return false;
        }
        JsonNode left = source.get("properties");
        JsonNode right = target.get("properties");
        if (left.size() != right.size()) {
            return false;
        }
        for (Iterator<String> it = left.fieldNames(); it.hasNext();) {
            String name = it.next();
            JsonNode a = left.get(name);
            JsonNode b = right.get(name);
            if (b == null) {
                return false;
            }
            if (a.equals(b)) {
                continue;
            }
            if (a.path("readOnly").asBoolean() != b.path("readOnly").asBoolean()
                    || a.path("writeOnly").asBoolean() != b.path("writeOnly").asBoolean()) {
                return false;
            }
            String field = path + "/" + OneOfLocations.escape(name);
            List<JsonNode> restrictions = fieldConstraints(context, name);
            if (finiteImplication(a, b, restrictions)) {
                if (fields.size() < 3) {
                    fields.add(field);
                }
            } else if (!implies(a, b, restrictions, field, fields)) {
                return false;
            }
        }
        return true;
    }

    private static ObjectNode withoutFields(JsonNode schema) {
        ObjectNode copy = JSON.objectNode().setAll((ObjectNode) schema);
        copy.remove("properties");
        return copy;
    }

    private static List<JsonNode> fieldConstraints(List<JsonNode> context, String name) {
        List<JsonNode> fields = new ArrayList<>();
        for (JsonNode schema : context) {
            collectField(schema, name, fields);
        }
        return fields;
    }

    private static void collectField(JsonNode schema, String name, List<JsonNode> fields) {
        JsonNode field = schema.path("properties").get(name);
        if (field != null) {
            fields.add(field);
        } else if (schema.has("additionalProperties") && !schema.has("patternProperties")) {
            // Closed scopes do not acquire the names declared by other members.
            fields.add(schema.get("additionalProperties"));
        }
        for (JsonNode member : schema.path("allOf")) {
            collectField(member, name, fields);
        }
    }

    private boolean finiteImplication(JsonNode source, JsonNode target, List<JsonNode> context) {
        OneOfCandidates candidates = new OneOfCandidates(match);
        boolean finite = candidates.collect(source);
        for (JsonNode restriction : context) {
            if (finite) {
                break;
            }
            finite = candidates.collect(restriction);
        }
        if (!finite) {
            return false;
        }
        for (JsonNode value : candidates.values.values()) {
            Result applies = match.test(source, value);
            for (JsonNode restriction : context) {
                applies = applies.and(match.test(restriction, value));
            }
            if (applies != Result.NO && match.test(target, value) != Result.YES) {
                return false;
            }
        }
        return true;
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
            JsonNode referenced = null;
            if (schema.has("$ref")) {
                referenced = constraints(match.reference(schema));
                if (!match.modern || referenced == null) {
                    return referenced;
                }
            }
            // Swagger Parser can infer "string" for an untyped enum of
            // objects. Never use such a type to eliminate a literal.
            for (JsonNode value : schema.path("enum")) {
                if (!match.acceptsType(schema, value)) {
                    return null;
                }
            }
            ObjectNode result = JSON.objectNode();
            for (Iterator<String> it = schema.fieldNames(); it.hasNext();) {
                String name = it.next();
                JsonNode value = schema.get(name);
                if (ANNOTATIONS.contains(name)) {
                    continue;
                }
                if ("required".equals(name)) {
                    Set<String> names = new TreeSet<>();
                    value.forEach(field -> names.add(field.asText()));
                    names.forEach(result.putArray(name)::add);
                } else if (MAPS.contains(name)) {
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
            // A 3.1 reference with only documentation siblings has exactly
            // the referenced constraints. Keep assertions alongside other refs.
            return referenced != null && result.size() == 1 ? referenced : result;
        } finally {
            active.remove(schema);
        }
    }
}
