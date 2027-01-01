package org.openapitools.codegen.validations.oas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Checks restrictions at a use without transferring them to the shared declaration. */
final class OneOfUses {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private final OneOfMatch match;
    private final Set<String> declarations;
    private final Map<List<String>, Finding> findings = new LinkedHashMap<>();
    private int remaining;

    OneOfUses(OneOfMatch match, Set<String> declarations) {
        this.match = match;
        this.declarations = declarations;
    }

    void check(String caller, JsonNode schema) {
        if (schema.has("$ref") && schema.size() == 1) {
            return;
        }
        remaining = 8192;
        Map<String, JsonNode> scopes = new LinkedHashMap<>();
        if (expand(caller, schema, scopes, new HashSet<>())) {
            visit(caller, "", scopes, Map.of(), 0);
        }
    }

    // Follow only mandatory constraints on this instance. Each scope keeps
    // its own properties and additionalProperties. A diamond is not a cycle.
    private boolean expand(String path, JsonNode schema, Map<String, JsonNode> scopes, Set<String> active) {
        if (scopes.containsKey(path)) {
            return true;
        }
        if (--remaining < 0 || active.size() >= 48 || scopes.size() >= 2048 || !active.add(path)
                || schema.isMissingNode() || schema.has("$id") || schema.has("$schema")
                || schema.has("unevaluatedProperties") || schema.has("unevaluatedItems")) {
            return false;
        }
        if (schema.has("$ref")) {
            if (!expand(schema.get("$ref").asText(), match.reference(schema), scopes, active)) {
                return false;
            }
            if (!match.modern) {
                active.remove(path);
                return true;
            }
        }
        int index = 0;
        for (JsonNode member : schema.path("allOf")) {
            if (!expand(path + "/allOf/" + index++, member, scopes, active)) {
                return false;
            }
        }
        if (schema.isObject()) {
            ObjectNode local = JSON.objectNode().setAll((ObjectNode) schema);
            local.remove(List.of("$ref", "allOf"));
            scopes.put(path, local);
        } else {
            scopes.put(path, schema);
        }
        active.remove(path);
        return true;
    }

    // Schema pointers identify declarations. The relative instance pointer
    // identifies a supplied value, independently of whether it is required.
    private void visit(String caller, String property, Map<String, JsonNode> scopes,
                       Map<String, String> ancestors, int depth) {
        if (depth >= 32 || scopes.size() < 2 || scopes.keySet().stream().anyMatch(ancestors::containsKey)) {
            return;
        }
        Map<String, String> origins = new LinkedHashMap<>(ancestors);
        scopes.keySet().forEach(path -> origins.put(path, property));
        for (String target : scopes.keySet()) {
            if (caller.equals(target) || !declarations.contains(target)) {
                continue;
            }
            remaining -= scopes.size() + scopes.get(target).path("oneOf").size();
            if (remaining < 0) {
                return;
            }
            String reason = restriction(target, scopes);
            if (!reason.isEmpty()) {
                findings.put(List.of(caller, property, target), new Finding(caller, property, target, reason, origins));
            }
        }

        // Intersect only constraints that apply to the same named property.
        // Do not carry assertions on its containing object into the property.
        Map<String, Map<String, JsonNode>> properties = new LinkedHashMap<>();
        Map<String, JsonNode> additional = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : scopes.entrySet()) {
            JsonNode schema = entry.getValue();
            JsonNode fields = schema.path("properties");
            for (Iterator<String> names = fields.fieldNames(); names.hasNext();) {
                if (--remaining < 0) {
                    return;
                }
                String name = names.next();
                properties.computeIfAbsent(name, ignored -> new LinkedHashMap<>()).put(entry.getKey(), fields.get(name));
            }
            if (schema.has("additionalProperties") && !schema.has("patternProperties")) {
                additional.put(entry.getKey(), schema.get("additionalProperties"));
            }
        }
        for (Map.Entry<String, Map<String, JsonNode>> entry : properties.entrySet()) {
            Map<String, JsonNode> fields = entry.getValue();
            if (fields.size() == 1 && additional.isEmpty()) {
                continue;
            }
            String token = "/" + OneOfLocations.escape(entry.getKey());
            Map<String, JsonNode> nested = new LinkedHashMap<>();
            boolean resolved = true;
            for (Map.Entry<String, JsonNode> field : fields.entrySet()) {
                resolved &= expand(field.getKey() + "/properties" + token, field.getValue(), nested, new HashSet<>());
            }
            for (Map.Entry<String, JsonNode> other : additional.entrySet()) {
                if (!fields.containsKey(other.getKey())) {
                    resolved &= expand(other.getKey() + "/additionalProperties", other.getValue(), nested, new HashSet<>());
                }
            }
            if (remaining < 0) {
                return;
            }
            if (resolved) {
                visit(caller, property + token, nested, origins, depth + 1);
            }
        }
    }

    private String restriction(String target, Map<String, JsonNode> scopes) {
        ObjectNode combined = JSON.objectNode();
        combined.set("oneOf", scopes.get(target).get("oneOf"));
        ArrayNode restrictions = combined.putArray("allOf");
        scopes.forEach((path, schema) -> {
            if (!path.equals(target) && (!schema.isObject() || !schema.isEmpty())) {
                restrictions.add(schema);
            }
        });
        if (restrictions.isEmpty()) {
            return "";
        }
        // Never use the oneOf under test as evidence of its own failure.
        ObjectNode siblings = JSON.objectNode().setAll((ObjectNode) scopes.get(target));
        siblings.remove("oneOf");
        restrictions.add(siblings);
        // A nested applicator may refer back to the union or its caller.
        // Leave that evidence unresolved instead of counting the target twice.
        return new OneOfOverlapValidator.Site(match.excluding(scopes.keySet()), combined).analyze(false);
    }

    // A caller which merely inherits an already impossible restriction does
    // not introduce another contradiction. Resolve this after all declarations
    // so the order of the components cannot affect the result.
    void report(Consumer<String> warning) {
        for (Finding finding : findings.values()) {
            if (!finding.inherited()) {
                String location = finding.property.isEmpty() ? "" : " property " + finding.property;
                String condition = finding.property.isEmpty() ? "" : " when supplied";
                warning.accept(finding.caller + location + " restricts " + finding.target + "/oneOf — " + finding.reason + condition);
            }
        }
    }

    private final class Finding {
        private final String caller;
        private final String property;
        private final String target;
        private final String reason;
        private final Map<String, String> origins;

        private Finding(String caller, String property, String target, String reason, Map<String, String> origins) {
            this.caller = caller;
            this.property = property;
            this.target = target;
            this.reason = reason;
            this.origins = origins;
        }

        private boolean inherited() {
            return origins.entrySet().stream().anyMatch(origin -> !caller.equals(origin.getKey())
                    && findings.containsKey(List.of(origin.getKey(), property.substring(origin.getValue().length()), target)));
        }
    }
}
