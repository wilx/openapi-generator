package org.openapitools.codegen.validations.oas;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import org.openapitools.codegen.TestUtils;
import org.openapitools.codegen.validation.Invalid;
import org.openapitools.codegen.validation.ValidationResult;
import org.testng.annotations.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

public class OneOfOverlapValidatorTest {
    private static final String HEADER = "openapi: 3.0.1\ninfo: {title: Overlap, version: '1'}\n";
    private static final String SCHEMAS = HEADER + "paths: {}\ncomponents:\n  schemas:\n";

    private List<String> warnings(OpenAPI api) {
        RuleConfiguration config = new RuleConfiguration();
        config.setEnableRecommendations(false);
        ValidationResult result = new OpenApiEvaluator(config).validate(api);
        assertThat(result.getErrors()).isEmpty();
        return result.getWarnings().stream().map(Invalid::getMessage)
                .filter(s -> s.contains("/oneOf")).collect(Collectors.toList());
    }

    private List<String> warnings(String schemas) {
        return warnings(TestUtils.parseContent(SCHEMAS + schemas));
    }

    @Test
    public void reportsEachSiteOnceBeforeNormalization() {
        OpenAPI api = TestUtils.parseSpec("src/test/resources/3_0/oneof-overlap.yaml");
        List<String> messages = warnings(api);
        assertThat(messages).hasSize(2)
                .anySatisfy(m -> assertThat(m).contains("#/components/schemas/Region/oneOf", "overlap", "B", "C", "[0, 1, 2]"))
                .anySatisfy(m -> assertThat(m).contains("#/components/schemas/Event/oneOf", "DefaultEvent", "SearchEvent",
                        "excludes", "eventTypeName", "SEARCH_DEPLOYMENT_CREATED"));
        assertThat(warnings(api)).isEqualTo(messages);
        assertThat(api.getComponents().getSchemas().get("Region").getOneOf()).hasSize(3);
    }

    @Test
    public void nestedFailureCanLeaveExactlyOneOuterMatch() {
        List<String> messages = warnings("    Result:\n"
                + "      oneOf:\n"
                + "        - type: object\n"
                + "          required: [kind]\n"
                + "          properties:\n"
                + "            kind: {oneOf: [{enum: [A, B]}, {enum: [B, C]}]}\n"
                + "        - {type: object, required: [kind], properties: {kind: {enum: [B, D]}}}\n");
        assertThat(messages).singleElement().asString()
                .contains("/Result/oneOf/0/properties/kind/oneOf", "overlap", "B");
    }

    @Test
    public void respectsSiblingsAndComposesAllImmediateResults() {
        assertThat(warnings("    Sibling: {enum: [A], oneOf: [{enum: [A, B]}, {enum: [B, C]}]}\n"
                + "    Not: {oneOf: [{type: integer, not: {enum: [1]}}, {enum: [1]}]}\n"
                + "    Nested: {oneOf: [{oneOf: [{enum: [A]}, {enum: [B]}]}, {enum: [B, C]}]}\n"
                + "    Inclusive: {anyOf: [{enum: [A, B]}, {enum: [B, C]}]}\n"
                + "    All: {allOf: [{enum: [A, B]}, {enum: [B, C]}]}\n"))
                .singleElement().asString().contains("/Nested/oneOf", "overlap", "B");
    }

    @Test
    public void distinguishesMissingMatchesFromOverlaps() {
        assertThat(warnings("    Impossible: {type: object, oneOf: [{type: string, enum: [A]}, {type: string, enum: [B]}]}\n"))
                .singleElement().asString().contains("/Impossible/oneOf", "incompatible").doesNotContain("overlap");
    }

    @Test
    public void countsReferencesByIndexAndValuesOncePerBranch() {
        OpenAPI api = TestUtils.parseContent(SCHEMAS
                + "    Code: {type: string, enum: [A, B]}\n"
                + "    Twice: {oneOf: [{$ref: '#/components/schemas/Code'}, {$ref: '#/components/schemas/Code'}]}\n"
                + "    Once: {oneOf: [{enum: [A, A]}, {enum: [B]}]}\n"
                + "    Same: {oneOf: [{type: boolean}, {type: boolean}]}\n");
        assertThat(warnings(api)).hasSize(2)
                .anySatisfy(m -> assertThat(m).contains("/Twice/oneOf", "Code", "[0, 1]", "no value"))
                .anySatisfy(m -> assertThat(m).contains("/Same/oneOf", "overlap"));
        assertThat(api.getComponents().getSchemas().get("Twice").getOneOf()).hasSize(2);
    }

    @Test
    public void checksNumericConstraintsAndJsonEquality() {
        assertThat(warnings("    Amount: {oneOf: [{type: integer}, {type: number}]}\n"
                + "    Equal: {oneOf: [{enum: [1]}, {enum: [1.0, 2]}]}\n"
                + "    Different: {oneOf: [{enum: [true]}, {enum: [1]}]}\n"
                + "    Bounds: {oneOf: [{type: integer, minimum: 5}, {type: number, maximum: 4}]}\n"
                + "    Step: {oneOf: [{type: number, multipleOf: 2}, {enum: [3]}]}\n"
                + "    Length: {oneOf: [{type: string, maxLength: 1}, {enum: [AB]}]}\n"))
                .hasSize(2).anyMatch(m -> m.contains("/Amount/oneOf")).anyMatch(m -> m.contains("/Equal/oneOf"));
    }

    @Test
    public void supports31ConstTypeUnionsAndRefSiblings() {
        OpenAPI api = TestUtils.parseContent(SCHEMAS.replace("3.0.1", "3.1.0")
                + "    Code: {type: string, enum: [A, B]}\n"
                + "    Coin: {oneOf: [{type: [string, 'null'], const: A}, {$ref: '#/components/schemas/Code'}]}\n"
                + "    OnlyB: {oneOf: [{$ref: '#/components/schemas/Code', const: B}, {const: A}]}\n"
                + "    NullOverlap: {oneOf: [{type: [integer, 'null']}, {type: [string, 'null']}]}\n");
        assertThat(warnings(api)).hasSize(2)
                .anySatisfy(m -> assertThat(m).contains("/Coin/oneOf", "A"))
                .anySatisfy(m -> assertThat(m).contains("/NullOverlap/oneOf", "null"));
    }

    @Test
    public void locatesNestedInlineSitesAndEscapesJsonPointers() {
        OpenAPI api = TestUtils.parseContent(HEADER
                + "paths:\n  /test~path:\n    post:\n      requestBody:\n        content:\n"
                + "          application/json:\n            schema:\n              type: array\n"
                + "              items:\n                type: object\n                additionalProperties:\n"
                + "                  oneOf: [{enum: [A]}, {enum: [A, B]}]\n"
                + "      responses: {'204': {description: OK}}\n");
        assertThat(warnings(api)).singleElement().asString()
                .contains("#/paths/~1test~0path/post/requestBody/content/application~1json/schema/items/additionalProperties/oneOf");
    }

    private String objects(boolean closed) {
        return "    Actions:\n      oneOf:\n"
                + "        - type: object\n          required: [kind, deploymentId]\n"
                + "          properties: {kind: {enum: [CREATED]}, deploymentId: {type: string}}\n"
                + "          additionalProperties: " + !closed + "\n"
                + "        - type: object\n          required: [kind, userId]\n"
                + "          properties: {kind: {enum: [CREATED]}, userId: {type: string}}\n"
                + "          additionalProperties: " + !closed + "\n";
    }

    @Test
    public void combinesRequiredFieldsWithoutAssumingTheTagIsExcluded() {
        assertThat(warnings(objects(false))).singleElement().asString().contains("overlap", "CREATED")
                .doesNotContain("potential", "excludes");
        assertThat(warnings(objects(true))).isEmpty();
    }

    @Test
    public void preservesClosedAllOfScopesAndIntersectsInheritedConstraints() {
        String base = "    Parent: {type: object, required: [kind], properties: {kind: {enum: [A, B]}}}\n"
                + "    Result:\n      oneOf:\n"
                + "        - allOf: [{$ref: '#/components/schemas/Parent'}, {properties: {kind: {enum: [B, C]}}}]\n"
                + "        - {type: object, required: [kind, id], properties: {kind: {enum: [B]}, id: {type: integer}}}\n";
        assertThat(warnings(base)).singleElement().asString().contains("overlap", "B").doesNotContain("potential");
        assertThat(warnings(base.replace("type: object, required: [kind]", "type: object, additionalProperties: false, required: [kind]"))).isEmpty();
        assertThat(warnings(base.replace("[B, C]", "[C]"))).isEmpty();
    }

    @Test
    public void thirdAlternativeCanRescueTheTag() {
        assertThat(warnings("    Choice:\n      oneOf:\n"
                + "        - {type: object, required: [kind, id], properties: {kind: {enum: [A]}, id: {type: integer}}}\n"
                + "        - {type: object, required: [kind, id], properties: {kind: {enum: [A, B]}, id: {type: integer}}}\n"
                + "        - {type: object, required: [kind], properties: {kind: {enum: [A]}}, additionalProperties: false}\n"))
                .singleElement().asString().contains("overlap", "A").doesNotContain("excludes");
    }

    @Test
    public void incompleteEvidenceIsNeverReportedAsProof() {
        String token = "    Unknown: {type: string, pattern: '^(foo|bar)$'}\n"
                + "    Maybe:\n      oneOf:\n"
                + "        - {type: object, required: [kind, token], properties: {kind: {enum: [A]}, token: {$ref: '#/components/schemas/Unknown'}}}\n"
                + "        - {type: object, required: [kind], properties: {kind: {enum: [A]}}}\n";
        assertThat(warnings(token)).singleElement().asString().contains("potential", "kind", "A")
                .doesNotContain("excludes", "proven");
        assertThat(warnings("    Missing: {oneOf: [{$ref: '#/components/schemas/Absent'}, {enum: [A]}]}\n"
                + "    Cycle: {oneOf: [{$ref: '#/components/schemas/Cycle'}, {type: string}]}\n")).isEmpty();
    }

    @Test
    public void repeatedReferencesDoNotMaskProvenFailureOrProveSuccess() {
        String input = "    Loop: {allOf: [{$ref: '#/components/schemas/Loop'}]}\n"
                + "    Outer: {oneOf: [{enum: [B]}, {enum: [B]}, {$ref: '#/components/schemas/Loop'}]}\n";
        assertThat(warnings(input)).singleElement().asString().contains("/Outer/oneOf", "overlap").doesNotContain("no value");
    }

    @Test
    public void arrayItemFailureOnlyInvalidatesItsContainingAlternative() {
        List<String> messages = warnings(TestUtils.parseSpec("src/test/resources/3_1/oneof-overlap.yaml"));
        assertThat(messages).hasSize(2)
                .anySatisfy(m -> assertThat(m).contains("/Record/properties/ids/items/oneOf", "overlap", "2"))
                .anySatisfy(m -> assertThat(m).contains("/Ambiguous/oneOf", "proven", "EVENT").doesNotContain("excludes"));
    }

    @Test
    public void atlasEventContradictionAndDisjointGroupsAreDistinctFromTagExclusion() {
        OpenAPI api = TestUtils.parseSpec("src/test/resources/3_0/oneof-overlap.yaml");
        Schema<?> tag = (Schema<?>)
                api.getComponents().getSchemas().get("DefaultEvent").getProperties().get("eventTypeName");
        tag.setType("object");
        assertThat(warnings(api)).hasSize(2)
                .anySatisfy(m -> assertThat(m).contains("/DefaultEvent/properties/eventTypeName/oneOf", "incompatible"))
                .noneMatch(m -> m.contains("/Event/oneOf"));
        tag.setType("string");
        assertThat(warnings(api)).anySatisfy(m -> assertThat(m).contains("/Event/oneOf", "excludes"));
        tag.getOneOf().remove(1);
        assertThat(warnings(api)).singleElement().asString().contains("/Region/oneOf");
    }

    @Test
    public void aThirdBranchMustRejectTheTagRegardlessOfBranchOrder() {
        String first = "        - {type: object, required: [kind], properties: {kind: {enum: [A, B]}}}\n";
        String second = "        - {type: object, required: [kind], properties: {kind: {enum: [A, C]}}}\n";
        String third = "        - {type: object, required: [kind], properties: {kind: {enum: [D]}}}\n";
        for (String order : List.of(first + second + third, third + second + first)) {
            assertThat(warnings("    Choice:\n      oneOf:\n" + order))
                    .singleElement().asString().contains("excludes", "A");
        }
    }

    @Test
    public void onlyPositiveEvidenceJustifiesPotentialWarnings() {
        String input = "    Conditional: {type: object, required: [kind], properties: {kind: {const: A}}, "
                + "if: {required: [extra]}, then: {required: [detail]}}\n"
                + "    Choice:\n      oneOf:\n"
                + "        - {$ref: '#/components/schemas/Conditional'}\n"
                + "        - {type: object, required: [kind], properties: {kind: {const: A}}}\n"
                + "    Opaque: {oneOf: [{type: string, format: custom}, {type: string, pattern: 'a.*b'}]}\n";
        OpenAPI api = TestUtils.parseContent(SCHEMAS.replace("3.0.1", "3.1.0") + input);
        assertThat(warnings(api)).singleElement().asString().contains("/Choice/oneOf", "potential", "kind")
                .doesNotContain("proven", "excludes");
        api.setJsonSchemaDialect("https://example.org/custom");
        assertThat(warnings(api)).isEmpty();
    }

    @Test
    public void repeatedReferencesRespectEnclosingTypeAndNullability() {
        assertThat(warnings("    Name: {type: string}\n"
                + "    Invalid: {type: object, oneOf: [{$ref: '#/components/schemas/Name'}, {$ref: '#/components/schemas/Name'}]}\n"
                + "    Nullable: {type: object, nullable: true, oneOf: [{type: string, nullable: true}, {type: boolean, nullable: true}]}\n"))
                .hasSize(2)
                .anySatisfy(m -> assertThat(m).contains("/Invalid/oneOf", "incompatible").doesNotContain("overlap"))
                .anySatisfy(m -> assertThat(m).contains("/Nullable/oneOf", "overlap", "null"));
    }

    @Test
    public void overlapRuleCanBeDisabledIndependently() {
        RuleConfiguration config = new RuleConfiguration();
        config.setEnableOneOfOverlap(false);
        OpenAPI api = TestUtils.parseSpec("src/test/resources/3_0/oneof-overlap.yaml");
        OpenApiEvaluator evaluator = new OpenApiEvaluator(config);
        assertThat(evaluator.validateOneOfOverlaps(api).getWarnings()).isEmpty();
        assertThat(evaluator.validate(api).getWarnings()).noneMatch(w -> w.getMessage().contains("/oneOf"));
        config.setEnableOneOfOverlap(true);
        assertThat(evaluator.validateOneOfOverlaps(api).getWarnings()).hasSize(2);
    }

    @Test
    public void truncatedSearchCannotProveAnEmptyDomain() {
        String values = IntStream.range(0, 2100).mapToObj(Integer::toString).collect(Collectors.joining(","));
        assertThat(warnings("    Large: {oneOf: [{enum: [" + values + "]}, {enum: [" + values + ",2100]}]}\n"))
                .singleElement().asString().contains("proven overlap").doesNotContain("no value", "2100 matches")
                .hasSizeLessThan(400);
    }

    @Test
    public void checksBooleanSchemasAndExclusiveNumericBounds() {
        OpenAPI api = TestUtils.parseContent(SCHEMAS.replace("3.0.1", "3.1.0")
                + "    Always: {oneOf: [true, true]}\n"
                + "    Once: {oneOf: [true, false]}\n"
                + "    Fraction: {oneOf: [{type: number, exclusiveMinimum: 0, exclusiveMaximum: 1}, {type: number}]}\n"
                + "    Outside: {oneOf: [{type: number, exclusiveMinimum: 0, exclusiveMaximum: 1}, {enum: [0, 1]}]}\n");
        assertThat(warnings(api)).hasSize(2)
                .anyMatch(m -> m.contains("/Always/oneOf")).anyMatch(m -> m.contains("/Fraction/oneOf"));
    }

    @Test
    public void examplesMaySupplyWitnessesWithoutLoggingPayloads() {
        String input = "    Example:\n      oneOf:\n"
                + "        - {type: string, example: private-example, minLength: 15}\n"
                + "        - {type: string, maxLength: 15}\n";
        assertThat(warnings(input)).singleElement().asString().contains("proven overlap").doesNotContain("private-example");
    }

    @Test
    public void doesNotProveOverlapByCombiningOppositeDirections() {
        String input = objects(false).replace("deploymentId: {type: string}", "deploymentId: {type: string, readOnly: true}")
                .replace("userId: {type: string}", "userId: {type: string, writeOnly: true}");
        assertThat(warnings(input)).singleElement().asString().contains("potential", "request and response")
                .doesNotContain("proven", "excludes");
    }
}
