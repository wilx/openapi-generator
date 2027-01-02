package org.openapitools.codegen.validations.oas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.openapitools.codegen.validations.oas.OneOfMatch.Result;

/**
 * Constructs witnesses without flattening schemas. Required names can be
 * combined, but each additionalProperties constraint keeps its original scope.
 */
final class OneOfObjects {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final int MAX_PAIRS = 2048;
    private static final int MAX_FIELDS = 8192;
    private static final int MAX_DEPTH = 8;
    private final OneOfOverlapValidator.Site site;
    private final OneOfMatch match;
    private final Map<JsonNode, Domain> domains = new IdentityHashMap<>();
    private final List<Shape> branches = new ArrayList<>();
    private final Set<JsonNode> verified = new HashSet<>();
    private int fields;

    OneOfObjects(OneOfOverlapValidator.Site site) {
        this.site = site;
        this.match = site.match;
    }

    void analyze() {
        Shape parent = new Shape(site.siblings);
        if (!parent.acceptsObjects) {
            return;
        }
        site.members.forEach(member -> branches.add(new Shape(member)));
        int pairs = 0;
        for (int i = 0; i < branches.size(); i++) {
            Shape left = branches.get(i);
            if (!left.acceptsObjects) {
                continue;
            }
            for (int j = i + 1; j < branches.size(); j++) {
                if (++pairs > MAX_PAIRS || match.exhausted() || fields >= MAX_FIELDS) {
                    return;
                }
                Shape right = branches.get(j);
                if (right.acceptsObjects && (left.object || right.object || parent.object)) {
                    inspect(parent, i, j);
                }
            }
        }
    }

    private void inspect(Shape parent, int i, int j) {
        Shape left = branches.get(i);
        Shape right = branches.get(j);
        Shape combined = new Shape(parent, left, right);
        ObjectNode example = JSON.objectNode();
        boolean readOnly = false;
        boolean writeOnly = false;
        String tag = null;
        List<JsonNode> tags = Collections.emptyList();
        for (String name : combined.required) {
            List<JsonNode> constraints = combined.property(name);
            for (JsonNode field : constraints) {
                JsonNode declaration = field.has("$ref") ? match.reference(field) : field;
                readOnly |= declaration.path("readOnly").asBoolean();
                writeOnly |= declaration.path("writeOnly").asBoolean();
            }
            List<JsonNode> values = choices(constraints, 0);
            if (values.isEmpty()) {
                return;
            }
            example.set(name, values.get(0));
            if (tag == null && left.required.contains(name) && right.required.contains(name)
                    && hasLiterals(left.property(name)) && hasLiterals(right.property(name))) {
                List<JsonNode> shared = new ArrayList<>();
                for (JsonNode value : values) {
                    if (value.isValueNode() && literal(left, name, value) && literal(right, name, value)) {
                        shared.add(value);
                    }
                }
                if (!shared.isEmpty()) {
                    tag = name;
                    tags = shared;
                }
            }
        }

        // A combined witness can require fields from opposite directions.
        // In OpenAPI 3.0 this does not establish a common request or response.
        boolean mixed = !match.modern && readOnly && writeOnly;
        if (tag == null) {
            verify(i, j, example, null, mixed);
        } else {
            // Vary one field at a time. Never mutate a cached instance.
            for (JsonNode value : tags) {
                if (match.exhausted()) {
                    return;
                }
                ObjectNode witness = JSON.objectNode().setAll(example);
                witness.set(tag, value);
                verify(i, j, witness, tag, mixed);
            }
        }
    }

    private void verify(int i, int j, ObjectNode witness, String tag, boolean mixed) {
        if (verified.contains(witness)) {
            return;
        }
        Result result = match.test(site.siblings, witness)
                .and(match.test(site.members.get(i), witness))
                .and(match.test(site.members.get(j), witness));
        if (result == Result.NO || match.exhausted()) {
            return;
        }
        JsonNode value = tag == null ? null : witness.get(tag);
        String label = tag == null ? "object" : tag + " = " + OneOfOverlapValidator.Site.display(value);
        if (mixed || result == Result.UNKNOWN) {
            if (tag != null) {
                String reason = mixed ? "request and response requirements differ" : "unresolved object constraints";
                site.potential(label + " in " + site.alternatives(List.of(i, j)) + " (" + reason + ")");
            }
            return;
        }

        verified.add(witness);
        List<Integer> hits = new ArrayList<>();
        for (int k = 0; k < branches.size(); k++) {
            if (match.test(site.members.get(k), witness) == Result.YES) {
                hits.add(k);
            }
        }
        if (tag != null && hits.size() == 2 && excludes(i, j, tag, value)) {
            site.proven("excludes " + label + " (equivalent alternatives " + site.alternatives(hits) + ")");
        } else {
            site.proven((tag == null ? label : "object with " + label) + " matches " + site.alternatives(hits));
        }
    }

    // One rejected instance is insufficient. Fixing the tag must leave identical
    // assertions on both branches, and every other branch must reject that tag.
    private boolean excludes(int i, int j, String tag, JsonNode value) {
        Shape left = branches.get(i);
        Shape right = branches.get(j);
        if (!left.required.equals(right.required) || left.scopes.size() != 1 || right.scopes.size() != 1
                || !left.scopes.get(0).path("properties").has(tag) || !right.scopes.get(0).path("properties").has(tag)
                || !remaining(left.scopes.get(0), tag).equals(remaining(right.scopes.get(0), tag))) {
            return false;
        }
        for (int k = 0; k < branches.size(); k++) {
            Shape other = branches.get(k);
            if (k != i && k != j && other.acceptsObjects && check(other.property(tag), value) != Result.NO) {
                return false;
            }
        }
        return true;
    }

    private ObjectNode remaining(JsonNode scope, String tag) {
        ObjectNode copy = JSON.objectNode().setAll((ObjectNode) scope);
        copy.remove(List.of("required", "description", "title", "example", "examples"));
        ObjectNode properties = JSON.objectNode().setAll((ObjectNode) scope.get("properties"));
        properties.set(tag, JSON.objectNode());
        copy.set("properties", properties);
        return copy;
    }

    private boolean literal(Shape shape, String name, JsonNode value) {
        return shape.property(name).stream().anyMatch(s -> domain(s).samples.literals.contains(OneOfMatch.key(value)));
    }

    private boolean hasLiterals(List<JsonNode> constraints) {
        return constraints.stream().anyMatch(s -> !domain(s).samples.literals.isEmpty());
    }

    private Domain domain(JsonNode schema) {
        return domains.computeIfAbsent(schema, Domain::new);
    }

    private final class Domain {
        final OneOfCandidates samples = new OneOfCandidates(match);
        final boolean finite;

        Domain(JsonNode schema) {
            finite = samples.collect(schema);
        }
    }

    private Result check(List<JsonNode> constraints, JsonNode value) {
        Result result = Result.YES;
        for (JsonNode constraint : constraints) {
            result = result.and(match.test(constraint, value));
            if (result == Result.NO) {
                break;
            }
        }
        return result;
    }

    private List<JsonNode> choices(List<JsonNode> constraints, int depth) {
        if (++fields > MAX_FIELDS || depth > MAX_DEPTH || match.exhausted()) {
            return Collections.emptyList();
        }
        // A finite conjunct bounds the entire intersection. Prefer the
        // smallest such domain, particularly for large enum catalogs.
        Domain smallest = null;
        for (JsonNode schema : constraints) {
            Domain domain = domain(schema);
            if (domain.finite && (smallest == null || domain.samples.values.size() < smallest.samples.values.size())) {
                smallest = domain;
            }
        }
        if (smallest != null) {
            return matching(constraints, smallest.samples.values.values());
        }
        for (JsonNode schema : constraints) {
            List<JsonNode> candidates = matching(constraints, domain(schema).samples.values.values());
            if (!candidates.isEmpty() && check(constraints, candidates.get(0)) == Result.YES) {
                return candidates;
            }
        }
        List<JsonNode> probes = new ArrayList<>();
        Shape nested = new Shape(constraints);
        if (nested.object && nested.acceptsObjects) {
            ObjectNode child = JSON.objectNode();
            for (String name : nested.required) {
                List<JsonNode> values = choices(nested.property(name), depth + 1);
                if (values.isEmpty()) {
                    return Collections.emptyList();
                }
                child.set(name, values.get(0));
            }
            probes.add(child);
        }
        int count = 0;
        List<JsonNode> items = new ArrayList<>();
        for (JsonNode scope : nested.scopes) {
            count = Math.max(count, scope.path("minItems").asInt());
            if (scope.has("items")) {
                items.add(scope.get("items"));
            }
        }
        if (count > 0 && count <= 16 && depth < 3) {
            List<JsonNode> elements = choices(items, depth + 1);
            if (!elements.isEmpty()) {
                ArrayNode array = JSON.arrayNode();
                for (int k = 0; k < count; k++) {
                    array.add(elements.get(k % elements.size()));
                }
                probes.add(array);
            }
        }
        probes.add(JSON.textNode("x"));
        probes.add(JSON.numberNode(0));
        return matching(constraints, probes);
    }

    private List<JsonNode> matching(List<JsonNode> constraints, Iterable<JsonNode> candidates) {
        List<JsonNode> accepted = new ArrayList<>();
        List<JsonNode> unknown = new ArrayList<>();
        for (JsonNode value : candidates) {
            Result result = check(constraints, value);
            if (result == Result.YES) {
                accepted.add(value);
            } else if (result == Result.UNKNOWN) {
                unknown.add(value);
            }
            if (match.exhausted()) {
                return Collections.emptyList();
            }
        }
        accepted.addAll(unknown);
        return accepted;
    }

    /** Conjuncts are used only to propose values and rule out impossible tags. */
    private final class Shape {
        final List<JsonNode> scopes = new ArrayList<>();
        final Set<String> required = new LinkedHashSet<>();
        boolean object;
        boolean acceptsObjects = true;

        Shape(JsonNode schema) {
            this(List.of(schema));
        }

        Shape(List<JsonNode> schemas) {
            Set<JsonNode> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            for (JsonNode schema : schemas) {
                collect(schema, visited, 0);
            }
        }

        Shape(Shape... parts) {
            for (Shape part : parts) {
                scopes.addAll(part.scopes);
                required.addAll(part.required);
            }
        }

        private void collect(JsonNode schema, Set<JsonNode> visited, int depth) {
            if (depth > 48 || !visited.add(schema) || !schema.isObject() || schema.has("$id") || schema.has("$schema")) {
                return;
            }
            if (schema.has("$ref")) {
                collect(match.reference(schema), visited, depth + 1);
                if (!match.modern || schema.size() == 1) {
                    return;
                }
            }
            scopes.add(schema);
            schema.path("required").forEach(field -> required.add(field.asText()));
            object |= schema.has("properties") || schema.has("required") || "object".equals(schema.path("type").asText());
            acceptsObjects &= match.acceptsType(schema, JSON.objectNode());
            for (JsonNode member : schema.path("allOf")) {
                collect(member, visited, depth + 1);
            }
        }

        List<JsonNode> property(String name) {
            List<JsonNode> constraints = new ArrayList<>();
            for (JsonNode scope : scopes) {
                JsonNode field = scope.path("properties").get(name);
                if (field == null && !scope.has("patternProperties")) {
                    field = scope.get("additionalProperties");
                }
                if (field != null) {
                    constraints.add(field);
                }
            }
            return constraints;
        }
    }
}
