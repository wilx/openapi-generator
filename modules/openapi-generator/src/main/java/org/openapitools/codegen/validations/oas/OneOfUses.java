package org.openapitools.codegen.validations.oas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.HashSet;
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
    private final Map<List<String>, Set<String>> origins = new LinkedHashMap<>();
    private final Map<List<String>, String> findings = new LinkedHashMap<>();

    OneOfUses(OneOfMatch match, Set<String> declarations) {
        this.match = match;
        this.declarations = declarations;
    }

    void check(String caller, JsonNode schema) {
        if (schema.has("$ref") && schema.size() == 1) {
            return;
        }
        Map<String, JsonNode> scopes = new LinkedHashMap<>();
        if (expand(caller, schema, scopes, new HashSet<>())) {
            inspect(caller, scopes);
        }
    }

    // Follow only mandatory constraints on this instance. Each scope keeps
    // its own properties and additionalProperties. A diamond is not a cycle.
    private boolean expand(String path, JsonNode schema, Map<String, JsonNode> scopes, Set<String> active) {
        if (scopes.containsKey(path)) {
            return true;
        }
        if (active.size() >= 48 || scopes.size() >= 2048 || !active.add(path)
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

    private void inspect(String caller, Map<String, JsonNode> scopes) {
        for (String target : scopes.keySet()) {
            if (caller.equals(target) || !declarations.contains(target)) {
                continue;
            }
            ObjectNode combined = JSON.objectNode();
            combined.set("oneOf", scopes.get(target).get("oneOf"));
            ArrayNode restrictions = combined.putArray("allOf");
            scopes.forEach((path, schema) -> {
                if (!path.equals(target) && (!schema.isObject() || !schema.isEmpty())) {
                    restrictions.add(schema);
                }
            });
            if (restrictions.isEmpty()) {
                continue;
            }
            // Never use the oneOf under test as evidence of its own failure.
            ObjectNode siblings = JSON.objectNode().setAll((ObjectNode) scopes.get(target));
            siblings.remove("oneOf");
            restrictions.add(siblings);
            String reason = new OneOfOverlapValidator.Site(match.independent(), combined).analyze(false);
            if (!reason.isEmpty()) {
                List<String> key = List.of(caller, target);
                origins.put(key, scopes.keySet());
                findings.put(key, caller + " restricts " + target + "/oneOf — " + reason);
            }
        }
    }

    // A caller which merely inherits an already impossible restriction does
    // not introduce another contradiction. Resolve this after all declarations
    // so the order of the components cannot affect the result.
    void report(Consumer<String> warning) {
        findings.forEach((key, message) -> {
            boolean inherited = origins.get(key).stream().anyMatch(path -> !path.equals(key.get(0))
                    && findings.containsKey(List.of(path, key.get(1))));
            if (!inherited) {
                warning.accept(message);
            }
        });
    }
}
