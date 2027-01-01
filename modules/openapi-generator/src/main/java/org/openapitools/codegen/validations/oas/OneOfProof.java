package org.openapitools.codegen.validations.oas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.BitSet;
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
        OneOfPartitions partitions = new OneOfPartitions();
        for (Map.Entry<JsonNode, List<Integer>> entry : groups.entrySet()) {
            // Every member in a repeated group necessarily matches another index.
            if (entry.getValue().size() == 1) {
                int index = entry.getValue().get(0);
                String reason = covered(entry.getKey(), index, enclosing, groups);
                if (reason == null) {
                    if (groups.size() < 3 || !new Coverage(index, partitions).complete(entry.getKey(), enclosing, groups)) {
                        // Discard any partial evidence with the unfinished proof.
                        return "";
                    }
                } else if (reasons.size() < 3) {
                    reasons.add(reason);
                }
            }
        }
        if (!partitions.isEmpty()) {
            reasons.add(0, partitions.explanation());
        }
        return counts + (reasons.isEmpty() ? ", each containing equivalent alternatives"
                : ", " + reasons.stream().limit(3).collect(Collectors.joining(", ")));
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
            if (other.getKey() == source) {
                continue;
            }
            List<String> fields = new ArrayList<>();
            if (implies(source, other.getKey(), context, fields)) {
                return index + " implies " + other.getValue().get(0) + " under constraints on " + String.join(", ", fields);
            }
        }
        return null;
    }

    private static boolean directional(JsonNode field) {
        return field.path("readOnly").asBoolean() || field.path("writeOnly").asBoolean();
    }

    private boolean implies(JsonNode source, JsonNode target, List<JsonNode> context, List<String> fields) {
        return compare(source, target, context, "", (path, a, b, restrictions, optional) -> {
            if (!finiteImplication(a, b, restrictions)) {
                return false;
            }
            if (fields.size() < 3) {
                fields.add(path);
            }
            return true;
        });
    }

    @FunctionalInterface
    private interface FieldCheck {
        boolean check(String path, JsonNode source, JsonNode target, List<JsonNode> restrictions, boolean optional);
    }

    // Both proofs require identical assertions outside the differing fields,
    // including the same property names, required lists and access directions.
    private boolean compare(JsonNode source, JsonNode target, List<JsonNode> context, String path, FieldCheck check) {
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
            boolean optional = directional(a) || !required(source, name);
            if (!check.check(field, a, b, restrictions, optional) && !compare(a, b, restrictions, field, check)) {
                return false;
            }
        }
        return true;
    }

    private static boolean required(JsonNode schema, String name) {
        for (JsonNode field : schema.path("required")) {
            if (name.equals(field.asText())) {
                return true;
            }
        }
        return false;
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

    // Null means the domain is open or truncated. An empty list rules out
    // every supplied value but does not rule out omission.
    private List<JsonNode> finiteValues(JsonNode source, List<JsonNode> context) {
        OneOfCandidates candidates = new OneOfCandidates(match);
        boolean finite = candidates.collect(source);
        for (JsonNode restriction : context) {
            if (finite) {
                break;
            }
            finite = candidates.collect(restriction);
        }
        if (!finite) {
            return null;
        }
        List<JsonNode> values = new ArrayList<>();
        for (JsonNode value : candidates.values.values()) {
            Result applies = match.test(source, value);
            for (JsonNode restriction : context) {
                applies = applies.and(match.test(restriction, value));
            }
            if (applies != Result.NO) {
                values.add(value);
            }
        }
        return values;
    }

    private boolean finiteImplication(JsonNode source, JsonNode target, List<JsonNode> context) {
        List<JsonNode> values = finiteValues(source, context);
        if (values == null) {
            return false;
        }
        for (JsonNode value : values) {
            if (match.test(target, value) != Result.YES) {
                return false;
            }
        }
        return true;
    }

    // One instance per source alternative. All targets use the same positions
    // in the source domain. A missing condition accepts every state of a field.
    private final class Coverage {
        private static final int MAX_SPLITS = 32;
        private final int sourceIndex;
        private final OneOfPartitions partitions;
        private final Map<String, List<JsonNode>> domains = new LinkedHashMap<>();
        private final Map<Integer, Map<String, BitSet>> targets = new LinkedHashMap<>();

        Coverage(int sourceIndex, OneOfPartitions partitions) {
            this.sourceIndex = sourceIndex;
            this.partitions = partitions;
        }

        boolean complete(JsonNode source, JsonNode enclosing, Map<JsonNode, List<Integer>> groups) {
            List<JsonNode> context = List.of(enclosing);
            for (Map.Entry<JsonNode, List<Integer>> other : groups.entrySet()) {
                if (remaining <= 0 || match.exhausted()) {
                    return false;
                }
                if (other.getKey() != source) {
                    add(source, other.getKey(), context, other.getValue().get(0));
                }
            }
            return remaining >= 0 && !match.exhausted() && cover(new ArrayList<>(targets.keySet()), new LinkedHashMap<>());
        }

        private void add(JsonNode source, JsonNode target, List<JsonNode> context, int index) {
            Map<String, BitSet> conditions = new LinkedHashMap<>();
            boolean compatible = compare(source, target, context, "", (path, a, b, restrictions, optional) -> {
                List<JsonNode> values = domains.get(path);
                if (values == null) {
                    values = finiteValues(a, restrictions);
                    if (values == null) {
                        return false;
                    }
                    if (optional) {
                        values.add(MissingNode.getInstance());
                    }
                    domains.put(path, values);
                }
                remaining -= values.size();
                if (remaining < 0 || match.exhausted()) {
                    return false;
                }
                BitSet accepted = new BitSet(values.size());
                for (int i = 0; i < values.size(); i++) {
                    JsonNode value = values.get(i);
                    if (value.isMissingNode() || match.test(b, value) == Result.YES) {
                        accepted.set(i);
                    }
                }
                if (accepted.cardinality() < values.size()) {
                    conditions.put(path, accepted);
                }
                return true;
            });
            if (compatible) {
                targets.put(index, conditions);
            }
        }

        // Every viable target accepts the entire prefix. A target with no
        // remaining conditions covers this partition regardless of later fields.
        private boolean cover(List<Integer> viable, Map<String, JsonNode> prefix) {
            String split = null;
            int fewest = Integer.MAX_VALUE;
            for (int index : viable) {
                String first = null;
                int count = 0;
                for (String path : targets.get(index).keySet()) {
                    if (--remaining < 0) {
                        return false;
                    }
                    if (!prefix.containsKey(path)) {
                        if (first == null) {
                            first = path;
                        }
                        count++;
                    }
                }
                if (count == 0) {
                    partitions.record(sourceIndex, prefix, index);
                    return true;
                }
                // Prefer a target that can cover a whole subset early.
                if (count < fewest) {
                    split = first;
                    fewest = count;
                }
            }
            if (split == null || prefix.size() >= MAX_SPLITS) {
                return false;
            }

            for (int state = 0; state < domains.get(split).size(); state++) {
                remaining -= viable.size();
                if (remaining < 0) {
                    return false;
                }
                List<Integer> next = new ArrayList<>();
                for (int index : viable) {
                    BitSet accepted = targets.get(index).get(split);
                    if (accepted == null || accepted.get(state)) {
                        next.add(index);
                    }
                }
                prefix.put(split, domains.get(split).get(state));
                boolean covered = cover(next, prefix);
                prefix.remove(split);
                if (!covered) {
                    return false;
                }
            }
            return true;
        }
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
