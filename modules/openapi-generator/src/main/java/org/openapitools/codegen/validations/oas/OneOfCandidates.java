package org.openapitools.codegen.validations.oas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * An overestimate of a finite domain, or a few probes for an open domain.
 * Every probe still has to pass the original schemas, including nested unions.
 */
final class OneOfCandidates {
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final int LIMIT = 2048;
    private final OneOfMatch match;
    private final Map<JsonNode, Boolean> seen = new IdentityHashMap<>();
    private boolean truncated;
    final Map<Object, JsonNode> values = new LinkedHashMap<>();
    final Set<Object> literals = new HashSet<>();

    OneOfCandidates(OneOfMatch match) {
        this.match = match;
    }

    boolean collect(JsonNode schema) {
        return collect(schema, 0) && !truncated;
    }

    private boolean collect(JsonNode schema, int depth) {
        if (depth > 48 || seen.size() >= LIMIT || truncated) {
            return false;
        }
        Boolean known = seen.putIfAbsent(schema, false);
        if (known != null) {
            return known;
        }
        if (schema.isMissingNode() || schema.has("$id") || schema.has("$schema")) {
            return false;
        }
        if (schema.isBoolean() && schema.booleanValue()) {
            add(JSON.numberNode(0));
        }
        boolean finite = schema.isBoolean() && !schema.booleanValue();
        if (schema.has("$ref")) {
            finite = collect(match.reference(schema), depth + 1);
            if (!match.modern) {
                seen.put(schema, finite);
                return finite;
            }
        }
        if (schema.has("enum") || (match.modern && schema.has("const"))) {
            if (schema.has("enum")) {
                for (JsonNode value : schema.get("enum")) {
                    literal(value);
                    if (truncated) {
                        break;
                    }
                }
            } else {
                literal(schema.get("const"));
            }
            finite = true;
        } else {
            if (schema.has("type")) {
                JsonNode type = schema.get("type");
                boolean closed = true;
                if (type.isArray()) {
                    for (JsonNode t : type) {
                        closed &= sample(t.asText(), schema);
                    }
                } else {
                    closed = sample(type.asText(), schema);
                }
                if (!match.modern && schema.path("nullable").asBoolean()) {
                    add(JSON.nullNode());
                }
                finite |= closed;
            }
            for (JsonNode member : schema.path("allOf")) {
                finite |= collect(member, depth + 1);
            }
            for (String keyword : List.of("oneOf", "anyOf")) {
                if (schema.has(keyword)) {
                    boolean closed = true;
                    for (JsonNode member : schema.get(keyword)) {
                        closed &= collect(member, depth + 1);
                    }
                    finite |= closed;
                }
            }
            if (schema.has("example")) {
                add(schema.get("example"));
            }
            for (JsonNode example : schema.path("examples")) {
                add(example);
            }
        }
        seen.put(schema, finite);
        return finite;
    }

    private void literal(JsonNode value) {
        add(value);
        if (!truncated) {
            literals.add(OneOfMatch.key(value));
        }
    }

    void add(JsonNode value) {
        if (values.size() < LIMIT) {
            values.putIfAbsent(OneOfMatch.key(value), value);
        } else {
            truncated = true;
        }
    }

    private boolean sample(String type, JsonNode schema) {
        switch (type) {
            case "boolean":
                add(JSON.booleanNode(false));
                add(JSON.booleanNode(true));
                return true;
            case "null":
                add(JSON.nullNode());
                return true;
            case "integer":
            case "number":
                add(JSON.numberNode(0));
                add(JSON.numberNode(1));
                if ("number".equals(type)) {
                    add(JSON.numberNode(0.5));
                }
                for (String name : List.of("minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum", "multipleOf")) {
                    if (schema.path(name).isNumber()) {
                        BigDecimal n = schema.get(name).decimalValue();
                        add(schema.get(name));
                        if (Math.abs((long) n.scale()) < 128) {
                            boolean upper = name.equals("maximum") || name.equals("exclusiveMaximum");
                            add(JSON.numberNode(upper ? n.subtract(BigDecimal.ONE) : n.add(BigDecimal.ONE)));
                        }
                    }
                }
                break;
            case "string":
                if ("date-time".equals(schema.path("format").asText())) {
                    add(JSON.textNode("2000-01-01T00:00:00Z"));
                }
                if (schema.has("pattern")) {
                    String sample = OneOfMatch.patternSample(schema.get("pattern").asText());
                    if (sample != null) {
                        add(JSON.textNode(sample));
                    }
                }
                int length = schema.path("minLength").asInt();
                if (length > 0 && length <= 1024) {
                    add(JSON.textNode("x".repeat(length)));
                }
                add(JSON.textNode("x"));
                add(JSON.textNode(""));
                break;
            case "array":
                add(JSON.arrayNode());
                break;
            default:
                break;
        }
        return false;
    }
}
