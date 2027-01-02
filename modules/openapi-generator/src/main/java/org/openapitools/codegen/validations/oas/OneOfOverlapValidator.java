package org.openapitools.codegen.validations.oas;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.MissingNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import org.openapitools.codegen.utils.ModelUtils;
import org.openapitools.codegen.validation.Validated;
import org.openapitools.codegen.validation.ValidationResult;
import org.openapitools.codegen.validation.ValidationRule;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.openapitools.codegen.validations.oas.OneOfMatch.Result;

/** Advisory, local exclusivity checks on the parsed document, before normalization. */
final class OneOfOverlapValidator {
    private static final ValidationRule RULE = ValidationRule.warn("Exclusive oneOf alternatives",
            "A value must match exactly one alternative", ignored -> ValidationRule.Fail.empty());
    private static final String PREFIX = "#/components/schemas/";
    private final Map<String, Schema> components;
    private final Map<Schema<?>, JsonNode> snapshots = new IdentityHashMap<>();
    private final Map<String, Schema<?>> callers = new LinkedHashMap<>();
    private final Set<String> declarations = new LinkedHashSet<>();
    private final ValidationResult result = new ValidationResult();
    private final boolean modern;
    private final ObjectMapper mapper;

    private OneOfOverlapValidator(OpenAPI api) {
        components = ModelUtils.getSchemas(api);
        modern = api.getOpenapi() != null && api.getOpenapi().startsWith("3.1.");
        mapper = modern ? Json31.mapper() : Json.mapper();
    }

    static ValidationResult validate(OpenAPI api) {
        String dialect = api.getJsonSchemaDialect();
        if (dialect != null && !"https://spec.openapis.org/oas/3.1/dialect/base".equals(dialect)
                && !"https://json-schema.org/draft/2020-12/schema".equals(dialect)) {
            return new ValidationResult();
        }
        OneOfOverlapValidator validator = new OneOfOverlapValidator(api);
        new OneOfLocations(validator::check).visit(api);
        validator.checkUses();
        return validator.result;
    }

    // Use the corresponding Swagger serializer so that const:null, boolean
    // schemas and reference siblings have their dialect-specific meanings.
    private JsonNode snapshot(Schema<?> schema) {
        return snapshots.computeIfAbsent(schema, s -> {
            try {
                return mapper.valueToTree(s);
            } catch (IllegalArgumentException ex) {
                // In-memory schemas can contain cycles rather than references.
                return MissingNode.getInstance();
            }
        });
    }

    private JsonNode resolve(String ref) {
        if (ref.startsWith(PREFIX)) {
            String name = ref.substring(PREFIX.length());
            int slash = name.indexOf('/');
            String token = slash < 0 ? name : name.substring(0, slash);
            Schema<?> target = components.get(token.replace("~1", "/").replace("~0", "~"));
            if (target != null) {
                JsonNode root = snapshot(target);
                return slash < 0 ? root : root.at(name.substring(slash));
            }
        }
        return MissingNode.getInstance();
    }

    private void check(String path, Schema<?> schema) {
        if (schema.getAllOf() != null || (modern && schema.get$ref() != null)) {
            callers.put(path, schema);
        }
        if (schema.getOneOf() == null || schema.getOneOf().size() < 2) {
            return;
        }
        JsonNode node = snapshot(schema);
        if (!node.isObject() || !node.path("oneOf").isArray() || (!modern && node.has("$ref"))) {
            return;
        }
        Site site = new Site(new OneOfMatch(modern, this::resolve), (ObjectNode) node);
        site.analyze(true);
        if (site.conclusion.isEmpty()) {
            declarations.add(path);
        }
        String message = site.message();
        if (!message.isEmpty()) {
            result.addResult(Validated.invalid(RULE, path + "/oneOf " + message));
        }
    }

    private void checkUses() {
        if (!declarations.isEmpty()) {
            OneOfUses uses = new OneOfUses(new OneOfMatch(modern, this::resolve), declarations);
            callers.forEach((path, schema) -> uses.check(path, snapshot(schema)));
            uses.report(message -> result.addResult(Validated.invalid(RULE, message)));
        }
    }

    /** Retain direct indices even when two alternatives reference the same component. */
    static final class Site {
        static final int MAX_DETAILS = 5;
        final OneOfMatch match;
        final ObjectNode siblings;
        final JsonNode members;
        private final Set<String> proven = new LinkedHashSet<>();
        private final Set<String> potential = new LinkedHashSet<>();
        private final Map<JsonNode, Set<Object>> memberLiterals = new IdentityHashMap<>();
        private String conclusion = "";

        Site(OneOfMatch match, ObjectNode schema) {
            this.match = match;
            siblings = JsonNodeFactory.instance.objectNode().setAll(schema);
            members = siblings.remove("oneOf");
        }

        String analyze(boolean findOverlaps) {
            // A large comparison must not consume the witness search's budget.
            String proof = new OneOfProof(match.independent()).explain(members, siblings);
            search(findOverlaps);
            if (conclusion.isEmpty() && !proof.isEmpty()) {
                conclusion = "no value satisfies this oneOf (" + proof + ")";
            }
            return conclusion;
        }

        private void search(boolean findOverlaps) {
            OneOfCandidates candidates = new OneOfCandidates(match);
            boolean closed = candidates.collect(siblings);
            boolean allFinite = true;
            Map<String, List<Integer>> refs = new LinkedHashMap<>();
            boolean compatible = false;
            for (int i = 0; i < members.size(); i++) {
                JsonNode member = members.get(i);
                allFinite &= candidates.collect(member);
                if (!compatibleTypes(member)) {
                    continue;
                }
                compatible = true;
                if (member.has("$ref")) {
                    refs.computeIfAbsent(member.get("$ref").asText(), ref -> new ArrayList<>()).add(i);
                }
            }

            if (!compatible) {
                conclusion = "incompatible types, no value of type " + siblings.get("type") + " satisfies this oneOf";
                return;
            }

            // Every valid instance is covered if either the enclosing constraints
            // or all of the alternatives have finite domains.
            boolean impossible = closed || allFinite;
            if (!impossible && !findOverlaps) {
                return;
            }
            for (Map.Entry<Object, JsonNode> entry : candidates.values.entrySet()) {
                JsonNode value = entry.getValue();
                Result applicable = match.test(siblings, value);
                if (applicable == Result.NO) {
                    continue;
                }
                List<Integer> hits = new ArrayList<>();
                List<Integer> unknown = new ArrayList<>();
                for (int i = 0; i < members.size(); i++) {
                    Result result = match.test(members.get(i), value);
                    if (result == Result.YES) {
                        hits.add(i);
                    } else if (result == Result.UNKNOWN) {
                        unknown.add(i);
                    }
                }
                boolean declared = candidates.literals.contains(entry.getKey());
                // Never print arbitrary examples. Enum and const literals are schema constraints.
                String label = declared || value.isBoolean() ? display(value)
                        : value.getNodeType().name().toLowerCase(java.util.Locale.ROOT);
                if (hits.size() >= 2 && applicable == Result.YES) {
                    proven.add(label + " matches " + alternatives(hits));
                } else if (hits.size() < 2 && (!hits.isEmpty() || !unknown.isEmpty())) {
                    impossible = false;
                }
                if (declared && hits.size() + unknown.size() >= 2 && (hits.size() < 2 || applicable == Result.UNKNOWN)
                        && !match.exhausted()) {
                    hits.addAll(unknown);
                    hits.sort(null);
                    List<Integer> evidence = hits.stream().filter(i -> literals(members.get(i)).contains(entry.getKey()))
                            .collect(Collectors.toList());
                    if (evidence.size() > 1) {
                        potential.add(label + " in " + alternatives(evidence) + " (unresolved constraints)");
                    }
                }
                if (match.exhausted()) {
                    return;
                }
            }
            if (!closed && !allFinite) {
                new OneOfObjects(this).analyze();
            }
            if (impossible) {
                conclusion = (proven.isEmpty() ? "incompatible constraints, " : "") + "no value satisfies this oneOf";
            } else if (proven.isEmpty() && potential.isEmpty()) {
                refs.forEach((ref, indices) -> {
                    if (indices.size() >= 2 && indices.stream().allMatch(i -> members.get(i).size() == 1)) {
                        potential.add("repeated reference in " + alternatives(indices) + " (no verified instance)");
                    }
                });
            }
        }

        private Set<Object> literals(JsonNode schema) {
            return memberLiterals.computeIfAbsent(schema, member -> {
                OneOfCandidates local = new OneOfCandidates(match);
                local.collect(member);
                return local.literals;
            });
        }

        // This is a type-only disjointness check. One representative per
        // JSON type suffices, separating integral and fractional numbers.
        private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
        private static final List<JsonNode> TYPES = List.of(JSON.objectNode(), JSON.arrayNode(), JSON.numberNode(0),
                JSON.numberNode(0.5), JSON.textNode(""), JSON.booleanNode(true), JSON.nullNode());

        private boolean compatibleTypes(JsonNode member) {
            if (member.has("$ref")) {
                member = match.reference(member);
            }
            if (siblings.has("type") && member.has("type") && !member.has("$ref")
                    && !member.has("$id") && !member.has("$schema")) {
                for (JsonNode value : TYPES) {
                    if (match.acceptsType(siblings, value) && match.acceptsType(member, value)) {
                        return true;
                    }
                }
                return false;
            }
            return true;
        }

        void proven(String detail) {
            proven.add(detail);
        }

        void potential(String detail) {
            potential.add(detail);
        }

        static boolean abbreviated(JsonNode value) {
            return value.isContainerNode() || (value.isTextual() && value.textValue().length() > 80)
                    || (value.isNumber() && value.decimalValue().precision() > 80);
        }

        static String display(JsonNode value) {
            return abbreviated(value) ? value.getNodeType().name().toLowerCase(Locale.ROOT) : value.toString();
        }

        String alternatives(List<Integer> indices) {
            List<Integer> sample = indices.subList(0, Math.min(indices.size(), MAX_DETAILS));
            String names = sample.stream().map(i -> members.get(i).path("$ref").asText())
                    .filter(ref -> ref.startsWith(PREFIX)).map(ref -> ref.substring(PREFIX.length()))
                    .distinct().collect(Collectors.joining(", "));
            return sample + (indices.size() > MAX_DETAILS ? " of " + indices.size() : "")
                    + (names.isEmpty() ? "" : " (" + names + ")");
        }

        private String section(String label, Set<String> details) {
            return label + " (" + details.size() + ") " + details.stream().limit(MAX_DETAILS).collect(Collectors.joining(", "));
        }

        String message() {
            List<String> messages = new ArrayList<>();
            if (!proven.isEmpty()) {
                messages.add(section("proven overlap", proven));
            }
            if (!potential.isEmpty()) {
                messages.add(section("potential overlap", potential));
            }
            if (!conclusion.isEmpty()) {
                messages.add(conclusion);
            }
            return String.join(" — ", messages);
        }
    }
}
