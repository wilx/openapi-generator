package org.openapitools.codegen.validations.oas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks a proposed witness. A missing proof is different from a failed
 * assertion, particularly under not and oneOf. The cache belongs to one site
 * in one dialect, and is keyed by schema and instance node identity.
 */
final class OneOfMatch {
    enum Result {
        YES, NO, UNKNOWN;

        Result and(Result other) {
            return this == NO || other == NO ? NO : this == YES ? other : UNKNOWN;
        }

        Result negate() {
            return this == UNKNOWN ? UNKNOWN : this == NO ? YES : NO;
        }
    }

    private static final int MAX_DEPTH = 64;
    private static final int MAX_CHECKS = 100_000;
    private final Map<JsonNode, Map<JsonNode, Result>> cache = new IdentityHashMap<>();
    private final Map<JsonNode, Set<Object>> enums = new IdentityHashMap<>();
    private final Function<String, JsonNode> resolve;
    final boolean modern;
    private int checks;
    private int depth;

    OneOfMatch(boolean modern, Function<String, JsonNode> resolve) {
        this.modern = modern;
        this.resolve = resolve;
    }

    JsonNode reference(JsonNode schema) {
        return resolve.apply(schema.path("$ref").asText());
    }

    OneOfMatch independent() {
        return new OneOfMatch(modern, resolve);
    }

    OneOfMatch excluding(Set<String> active) {
        return new OneOfMatch(modern, ref -> active.contains(ref) ? MissingNode.getInstance() : resolve.apply(ref));
    }

    // JSON numbers have value equality across integer and decimal representations.
    static Object key(JsonNode value) {
        if (value.isNumber()) {
            return value.decimalValue().stripTrailingZeros();
        }
        if (value.isArray()) {
            List<Object> items = new ArrayList<>();
            value.forEach(v -> items.add(key(v)));
            return items;
        }
        if (value.isObject()) {
            Map<String, Object> fields = new LinkedHashMap<>();
            value.fields().forEachRemaining(e -> fields.put(e.getKey(), key(e.getValue())));
            return fields;
        }
        return value;
    }

    boolean exhausted() {
        return checks >= MAX_CHECKS;
    }

    Result test(JsonNode schema, JsonNode value) {
        if (depth >= MAX_DEPTH || exhausted() || schema.isMissingNode()) {
            return Result.UNKNOWN;
        }
        Map<JsonNode, Result> byValue = cache.computeIfAbsent(schema, ignored -> new IdentityHashMap<>());
        Result cached = byValue.putIfAbsent(value, Result.UNKNOWN);
        if (cached != null) {
            return cached;
        }
        checks++;
        depth++;
        Result result = evaluate(schema, value);
        depth--;
        byValue.put(value, result);
        return result;
    }

    private Result evaluate(JsonNode schema, JsonNode value) {
        if (schema.isBoolean()) {
            return verdict(schema.booleanValue());
        }
        if (!schema.isObject() || schema.has("$id") || schema.has("$schema")) {
            return Result.UNKNOWN;
        }
        Result result = Result.YES;
        if (schema.has("$ref")) {
            result = test(reference(schema), value);
            if (!modern || result == Result.NO) {
                return result;
            }
        }
        if (!acceptsType(schema, value) || (modern && schema.has("const")
                && !key(schema.get("const")).equals(key(value)))) {
            return Result.NO;
        }
        if (schema.has("enum")) {
            Set<Object> allowed = enums.computeIfAbsent(schema, s -> {
                Set<Object> keys = new HashSet<>();
                s.path("enum").forEach(v -> keys.add(key(v)));
                return keys;
            });
            if (!allowed.contains(key(value))) {
                return Result.NO;
            }
        }
        if (schema.has("if") || schema.has("$dynamicRef") || schema.has("$vocabulary")) {
            result = Result.UNKNOWN;
        }
        if (value.isObject()) {
            result = result.and(object(schema, value));
        } else if (value.isArray()) {
            result = result.and(array(schema, value));
        } else if (value.isNumber()) {
            result = result.and(number(schema, value.decimalValue()));
        } else if (value.isTextual()) {
            result = result.and(string(schema, value.textValue()));
        }
        if (result == Result.NO) {
            return result;
        }
        if (schema.has("not")) {
            result = result.and(test(schema.get("not"), value).negate());
        }
        for (JsonNode member : schema.path("allOf")) {
            result = result.and(test(member, value));
            if (result == Result.NO) {
                return result;
            }
        }
        if (schema.has("anyOf")) {
            result = result.and(union(schema.get("anyOf"), value, false));
        }
        if (schema.has("oneOf")) {
            result = result.and(union(schema.get("oneOf"), value, true));
        }
        return result;
    }

    private Result union(JsonNode members, JsonNode value, boolean exclusive) {
        int matches = 0;
        boolean unknown = false;
        for (JsonNode member : members) {
            Result match = test(member, value);
            if (match == Result.YES) {
                if (!exclusive) {
                    return Result.YES;
                }
                if (++matches > 1) {
                    return Result.NO;
                }
            }
            unknown |= match == Result.UNKNOWN;
        }
        return unknown ? Result.UNKNOWN : verdict(matches == 1);
    }

    private static Result verdict(boolean valid) {
        return valid ? Result.YES : Result.NO;
    }

    boolean acceptsType(JsonNode schema, JsonNode value) {
        JsonNode type = schema.path("type");
        if (type.isMissingNode() || (!modern && value.isNull() && schema.path("nullable").asBoolean())) {
            return true;
        }
        if (type.isArray()) {
            for (JsonNode item : type) {
                if (matchesType(item.asText(), value)) {
                    return true;
                }
            }
            return false;
        }
        return matchesType(type.asText(), value);
    }

    private static boolean matchesType(String type, JsonNode value) {
        switch (type) {
            case "string": return value.isTextual();
            case "integer": return value.isNumber() && value.decimalValue().stripTrailingZeros().scale() <= 0;
            case "number": return value.isNumber();
            case "boolean": return value.isBoolean();
            case "null": return value.isNull();
            case "object": return value.isObject();
            case "array": return value.isArray();
            default: return false;
        }
    }

    private Result object(JsonNode schema, JsonNode value) {
        if (value.size() < schema.path("minProperties").asInt() ||
                value.size() > schema.path("maxProperties").asInt(Integer.MAX_VALUE)) {
            return Result.NO;
        }
        Result result = Result.YES;
        if (schema.has("patternProperties") || schema.has("unevaluatedProperties")
                || schema.has("dependentSchemas") || schema.has("dependentRequired")) {
            result = Result.UNKNOWN;
        }
        JsonNode properties = schema.path("properties");
        for (JsonNode key : schema.path("required")) {
            if (!value.has(key.asText())) {
                JsonNode field = properties.path(key.asText());
                if (field.has("$ref") || field.path("readOnly").asBoolean() || field.path("writeOnly").asBoolean()) {
                    result = Result.UNKNOWN;
                } else {
                    return Result.NO;
                }
            }
        }
        for (Iterator<String> it = value.fieldNames(); it.hasNext();) {
            String name = it.next();
            JsonNode field = properties.get(name);
            if (field == null && !schema.has("patternProperties")) {
                field = schema.get("additionalProperties");
            }
            if (field != null) {
                result = result.and(test(field, value.get(name)));
            }
            if (schema.has("propertyNames")) {
                result = result.and(test(schema.get("propertyNames"), TextNode.valueOf(name)));
            }
            if (result == Result.NO) {
                return result;
            }
        }
        return result;
    }

    private Result array(JsonNode schema, JsonNode value) {
        if (value.size() < schema.path("minItems").asInt() ||
                value.size() > schema.path("maxItems").asInt(Integer.MAX_VALUE)) {
            return Result.NO;
        }
        Result result = schema.has("unevaluatedItems") ? Result.UNKNOWN : Result.YES;
        Set<Object> seen = schema.path("uniqueItems").asBoolean() ? new HashSet<>() : null;
        int matches = 0;
        for (int i = 0; i < value.size(); i++) {
            JsonNode item = value.get(i);
            if (seen != null && !seen.add(key(item))) {
                return Result.NO;
            }
            JsonNode sub = schema.path("prefixItems").has(i) ? schema.get("prefixItems").get(i) : schema.get("items");
            if (sub != null) {
                result = result.and(test(sub, item));
            }
            if (schema.has("contains")) {
                Result match = test(schema.get("contains"), item);
                if (match == Result.UNKNOWN) {
                    return result.and(Result.UNKNOWN);
                }
                if (match == Result.YES) {
                    matches++;
                }
            }
        }
        if (schema.has("contains") && (matches < schema.path("minContains").asInt(1)
                || matches > schema.path("maxContains").asInt(Integer.MAX_VALUE))) {
            return Result.NO;
        }
        return result;
    }

    private static Result number(JsonNode schema, BigDecimal value) {
        if (outsideBound(schema, value, "minimum", "exclusiveMinimum", -1)
                || outsideBound(schema, value, "maximum", "exclusiveMaximum", 1)) {
            return Result.NO;
        }
        if (schema.has("multipleOf")) {
            BigDecimal divisor = schema.get("multipleOf").decimalValue();
            if (divisor.signum() <= 0 || Math.abs((long) divisor.scale() - value.scale()) > 1000) {
                return Result.UNKNOWN;
            }
            if (value.remainder(divisor).signum() != 0) {
                return Result.NO;
            }
        }
        switch (schema.path("format").asText()) {
            case "": case "float": case "double": return Result.YES;
            case "int32": return verdict(value.compareTo(BigDecimal.valueOf(Integer.MIN_VALUE)) >= 0
                    && value.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) <= 0);
            case "int64": return verdict(value.compareTo(BigDecimal.valueOf(Long.MIN_VALUE)) >= 0
                    && value.compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) <= 0);
            default: return Result.UNKNOWN;
        }
    }

    private static boolean outsideBound(JsonNode schema, BigDecimal value, String bound, String exclusive, int sign) {
        JsonNode limit = schema.path(bound);
        JsonNode strict = schema.path(exclusive);
        if (strict.isNumber() && value.compareTo(strict.decimalValue()) * sign >= 0) {
            return true;
        }
        if (!limit.isNumber()) {
            return false;
        }
        int compare = value.compareTo(limit.decimalValue()) * sign;
        return compare > 0 || (compare == 0 && strict.isBoolean() && strict.booleanValue());
    }

    // Only interpret a small fixed grammar. Never run a regex from a document.
    private static final Pattern LITERAL = Pattern.compile("\\^([a-zA-Z0-9_-]+)\\$");
    private static final Pattern REPEATED = Pattern.compile("\\^\\[([a-zA-Z0-9-]{1,32})\\]\\{([0-9]{1,3})}\\$");

    static String patternSample(String pattern) {
        Matcher literal = LITERAL.matcher(pattern);
        if (literal.matches()) {
            return literal.group(1);
        }
        Matcher repeated = repeatedClass(pattern);
        return repeated.matches() ? repeated.group(1).substring(0, 1).repeat(Integer.parseInt(repeated.group(2))) : null;
    }

    private static Matcher repeatedClass(String pattern) {
        if (pattern.length() >= 4 && pattern.startsWith("^(") && pattern.endsWith(")$")) {
            pattern = "^" + pattern.substring(2, pattern.length() - 2) + "$";
        }
        return REPEATED.matcher(pattern);
    }

    private static Result pattern(String pattern, String value) {
        Matcher literal = LITERAL.matcher(pattern);
        if (literal.matches()) {
            return verdict(literal.group(1).equals(value));
        }
        Matcher repeated = repeatedClass(pattern);
        if (!repeated.matches()) {
            return Result.UNKNOWN;
        }
        String chars = repeated.group(1);
        Set<Character> allowed = new HashSet<>();
        for (int i = 0; i < chars.length(); i++) {
            char first = chars.charAt(i);
            if (i + 2 < chars.length() && chars.charAt(i + 1) == '-') {
                char last = chars.charAt(i + 2);
                if (first > last) {
                    return Result.UNKNOWN;
                }
                for (char c = first; c <= last; c++) {
                    allowed.add(c);
                }
                i += 2;
            } else {
                allowed.add(first);
            }
        }
        return verdict(value.length() == Integer.parseInt(repeated.group(2))
                && value.chars().allMatch(c -> allowed.contains((char) c)));
    }

    private static Result string(JsonNode schema, String value) {
        int size = value.codePointCount(0, value.length());
        if (size < schema.path("minLength").asInt() || size > schema.path("maxLength").asInt(Integer.MAX_VALUE)) {
            return Result.NO;
        }
        if (schema.has("pattern")) {
            Result match = pattern(schema.get("pattern").asText(), value);
            if (match != Result.YES) {
                return match;
            }
        }
        switch (schema.path("format").asText()) {
            case "": case "password": return Result.YES;
            case "date-time":
                try {
                    if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{1,9})?(Z|[+-][0-9]{2}:[0-9]{2})")) {
                        return Result.UNKNOWN;
                    }
                    OffsetDateTime.parse(value);
                    return Result.YES;
                } catch (DateTimeParseException ignored) {
                    return Result.UNKNOWN;
                }
            default: return Result.UNKNOWN;
        }
    }
}
