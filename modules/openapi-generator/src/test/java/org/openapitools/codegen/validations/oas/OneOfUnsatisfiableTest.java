package org.openapitools.codegen.validations.oas;

import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.OpenAPI;
import org.openapitools.codegen.TestUtils;
import org.openapitools.codegen.validation.Invalid;
import org.openapitools.codegen.validation.ValidationResult;
import org.testng.annotations.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

public class OneOfUnsatisfiableTest {
    private static final String DOCUMENT = "openapi: 3.0.3\ninfo: {title: Exclusive, version: '1'}\npaths: {}\ncomponents:\n  schemas:\n";
    private static final String IMPOSSIBLE = "no value satisfies";
    private static final String MODE = "    Mode: {oneOf: [{type: string, enum: [A, B]}, {type: string, enum: [B, C]}]}\n";
    private static final String UNITS = "    Raw: {type: object, properties: {units: {type: string, enum: [RAW]}}}\n"
            + "    Time: {type: object, properties: {units: {type: string, enum: [HOURS]}}}\n";
    private static final String MEASUREMENT = "      oneOf: [{$ref: '#/components/schemas/Raw'}, {$ref: '#/components/schemas/Time'}]\n";

    private List<String> warnings(OpenAPI api) {
        RuleConfiguration config = new RuleConfiguration();
        config.setEnableRecommendations(false);
        ValidationResult result = new OpenApiEvaluator(config).validate(api);
        assertThat(result.getErrors()).isEmpty();
        return result.getWarnings().stream().map(Invalid::getMessage)
                .filter(s -> s.contains("/oneOf")).collect(Collectors.toList());
    }

    private List<String> warnings(String schemas) {
        return warnings(TestUtils.parseContent(DOCUMENT + schemas));
    }

    @Test
    public void groupsEquivalentConstraintsWithoutChangingTheDocument() {
        OpenAPI api = TestUtils.parseContent(DOCUMENT
                + "    Aws: {type: object, description: AWS, properties: {region: {description: east, type: string}}}\n"
                + "    Azure: {type: object, title: Azure, properties: {region: {example: west, type: string}}}\n"
                + "    Endpoint: {oneOf: [{$ref: '#/components/schemas/Aws'}, {$ref: '#/components/schemas/Azure'}]}\n"
                + "    Twice: {oneOf: [{$ref: '#/components/schemas/Aws'}, {$ref: '#/components/schemas/Aws'}]}\n");
        String before = Json.pretty(api);
        List<String> messages = warnings(api);
        assertThat(messages).hasSize(2).allSatisfy(m -> assertThat(m).contains(IMPOSSIBLE, "equivalent", "[0, 1]"));
        assertThat(warnings(api)).isEqualTo(messages);
        assertThat(Json.pretty(api)).isEqualTo(before);
    }

    @Test
    public void duplicatePairStillAllowsUniqueTokenizer() {
        assertThat(warnings("    Edge: {type: object, required: [kind], properties: {kind: {enum: [edgeGram]}}}\n"
                + "    Tokenizer:\n      oneOf:\n"
                + "        - {$ref: '#/components/schemas/Edge'}\n        - {$ref: '#/components/schemas/Edge'}\n"
                + "        - {type: object, required: [kind], properties: {kind: {enum: [plain]}}}\n"))
                .singleElement().asString().contains("proven overlap", "edgeGram").doesNotContain(IMPOSSIBLE);
    }

    @Test
    public void preservesPropertyAndLiteralNamesThatLookLikeDocumentation() {
        assertThat(warnings(TestUtils.parseContent(DOCUMENT.replace("3.0.3", "3.1.0")
                + "    Names:\n      oneOf:\n"
                + "        - {type: object, properties: {description: {enum: [a]}}}\n"
                + "        - {type: object, properties: {description: {enum: [b]}}}\n"
                + "    Data:\n      oneOf:\n"
                + "        - {type: object, properties: {x: {const: {title: a, description: a}}}}\n"
                + "        - {type: object, properties: {x: {const: {title: b, description: b}}}}\n"
                + "    Enums:\n      oneOf:\n"
                + "        - {type: object, properties: {x: {enum: [{description: a}]}}}\n"
                + "        - {type: object, properties: {x: {enum: [{description: b}]}}}\n")))
                .hasSize(3).noneMatch(m -> m.contains(IMPOSSIBLE));
    }

    @Test
    public void optionalUnitsCanOnlyBeOmitted() {
        assertThat(warnings(UNITS
                + "    Restricted:\n      properties: {units: {type: string, enum: [seconds]}}\n" + MEASUREMENT
                + "    Allowed:\n      properties: {units: {type: string, enum: [seconds, RAW]}}\n" + MEASUREMENT))
                .hasSize(2).anySatisfy(m -> assertThat(m).contains("/Restricted/oneOf", "units", IMPOSSIBLE))
                .anySatisfy(m -> assertThat(m).contains("/Allowed/oneOf", "overlap").doesNotContain(IMPOSSIBLE));
    }

    @Test
    public void nestedObjectMayBeAbsentOrOmitUnits() {
        assertThat(warnings(UNITS
                + "    Metric: {type: object, properties: {units: {enum: [seconds]}}}\n"
                + "    Alert:\n      type: object\n      properties: {currentValue: {$ref: '#/components/schemas/Metric'}}\n"
                + "      oneOf:\n"
                + "        - {type: object, properties: {currentValue: {$ref: '#/components/schemas/Raw'}}}\n"
                + "        - {type: object, properties: {currentValue: {$ref: '#/components/schemas/Time'}}}\n"))
                .singleElement().asString().contains("/Alert/oneOf", IMPOSSIBLE, "currentValue", "units");
    }

    @Test
    public void oneWayImplicationCanCoverTheLastSingleton() {
        String alternatives = IntStream.range(0, 162)
                .mapToObj(i -> "        - {$ref: '#/components/schemas/Metric" + (i < 160 ? i % 3 : i - 157) + "'}\n")
                .collect(Collectors.joining());
        String definitions = IntStream.range(0, 5).mapToObj(i ->
                "    Metric" + i + ":\n      type: object\n      properties:\n"
                        + "        units: {enum: [unit" + i + "]}\n"
                        + "        operator: {enum: " + (i == 4 ? "[GT]" : "[GT, LT]") + "}\n")
                .collect(Collectors.joining());
        String schemas = definitions + "    Threshold:\n      type: object\n"
                + "      properties: {units: {enum: [seconds]}}\n      oneOf:\n" + alternatives;
        assertThat(warnings(schemas)).singleElement().asString()
                .contains(IMPOSSIBLE, "162 alternatives", "5 groups", "implies").hasSizeLessThan(1500);
        // Only the strict branch permits unit4, so it can now match alone.
        assertThat(warnings(schemas.replace("[seconds]", "[seconds, unit4]")))
                .noneMatch(m -> m.contains(IMPOSSIBLE));
    }

    @Test
    public void coversImpossibleRequiredFieldAndEquivalentOtherBranches() {
        assertThat(warnings("    Impossible:\n      type: object\n      properties: {x: {enum: [1]}}\n"
                + "      oneOf:\n        - {type: object, required: [x], properties: {x: {enum: [2]}}}\n"
                + "        - {type: object, required: [x], properties: {x: {enum: [1]}}}\n"
                + "        - {type: object, required: [x], properties: {x: {enum: [1]}}}\n"))
                .singleElement().asString().contains(IMPOSSIBLE);
    }

    @Test
    public void checksBooleanConstNumericEqualityAndNullSeparatelyFromAbsence() {
        assertThat(warnings(TestUtils.parseContent(DOCUMENT.replace("3.0.3", "3.1.0")
                + "    Flags:\n      properties: {x: {const: true}}\n      oneOf:\n"
                + "        - {type: object, properties: {x: {type: boolean}}}\n"
                + "        - {type: object, properties: {x: {const: true}}}\n"
                + "    Numbers:\n      oneOf:\n"
                + "        - {type: object, properties: {x: {enum: [1, 2]}}}\n"
                + "        - {type: object, properties: {x: {enum: [2.0, 1.0]}}}\n"
                + "    ExplicitNull:\n      properties: {x: {type: [boolean, 'null']}}\n      oneOf:\n"
                + "        - {type: object, properties: {x: {type: boolean}}}\n"
                + "        - {type: object, properties: {x: {type: [boolean, 'null']}}}\n")))
                .hasSize(3).anySatisfy(m -> assertThat(m).contains("/Flags/oneOf", IMPOSSIBLE))
                .anySatisfy(m -> assertThat(m).contains("/Numbers/oneOf", IMPOSSIBLE))
                .anySatisfy(m -> assertThat(m).contains("/ExplicitNull/oneOf").doesNotContain(IMPOSSIBLE));
    }

    @Test
    public void doesNotInferEquivalenceFromUnsupportedOrPartialChecks() {
        String values = IntStream.range(0, 2050).mapToObj(Integer::toString).collect(Collectors.joining(","));
        assertThat(warnings("    TooLarge:\n      oneOf:\n"
                + "        - {type: object, properties: {x: {enum: [" + values + "]}}}\n"
                + "        - {type: object, properties: {x: {enum: [" + values + ",2050]}}}\n"
                + "    Access:\n      oneOf:\n"
                + "        - {type: object, properties: {x: {type: boolean, readOnly: true}}}\n"
                + "        - {type: object, properties: {x: {type: boolean, writeOnly: true}}}\n"
                + "    Missing: {oneOf: [{$ref: '#/components/schemas/Absent'}, {$ref: '#/components/schemas/Absent'}]}\n"
                + "    Cycle: {oneOf: [{$ref: '#/components/schemas/Cycle'}, {$ref: '#/components/schemas/Cycle'}]}\n"
                + "    Required: {oneOf: [{type: object}, {type: object, required: [x]}]}\n"
                + "    Closed: {oneOf: [{type: object}, {type: object, additionalProperties: false}]}\n"
                + "    Patterns:\n      oneOf:\n"
                + "        - {type: object, properties: {x: {pattern: '^x.*'}}}\n"
                + "        - {type: object, properties: {x: {pattern: '^y.*'}}}\n"))
                .noneMatch(m -> m.contains(IMPOSSIBLE));
    }

    @Test
    public void restrictsAUnionOnlyAtTheAffectedUse() {
        assertThat(warnings(MODE
                + "    Alias: {allOf: [{$ref: '#/components/schemas/Mode'}]}\n"
                + "    Bad: {allOf: [{$ref: '#/components/schemas/Alias'}, {enum: [B]}, {$ref: '#/components/schemas/Mode'}]}\n"
                + "    Good: {allOf: [{enum: [A]}, {$ref: '#/components/schemas/Alias'}]}\n"
                + "    Inline: {allOf: [{enum: [C]}, {oneOf: [{enum: [A]}, {enum: [B]}]}]}\n"))
                .hasSize(3).anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Mode/oneOf").doesNotContain(IMPOSSIBLE))
                .anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Bad ").contains("/Mode/oneOf", IMPOSSIBLE))
                .anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Inline ").contains("/Inline/allOf/1/oneOf", IMPOSSIBLE));
    }

    @Test
    public void comparesObjectAlternativesUnderUseSiteRestrictions() {
        assertThat(warnings(UNITS + "    Measurement:\n" + MEASUREMENT
                + "    Restricted: {allOf: [{$ref: '#/components/schemas/Measurement'}, {properties: {units: {enum: [seconds]}}}]}\n"
                + "    Allowed: {allOf: [{properties: {units: {enum: [RAW]}}}, {$ref: '#/components/schemas/Measurement'}]}\n"))
                .hasSize(2).anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Restricted ").contains("/Measurement/oneOf", IMPOSSIBLE))
                .anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Measurement/oneOf").doesNotContain(IMPOSSIBLE));
    }

    @Test
    public void respectsReferenceDialectAndDoesNotRepeatInheritedFailures() {
        String schemas = MODE + "    Bad: {$ref: '#/components/schemas/Mode', const: B}\n"
                + "    Good: {$ref: '#/components/schemas/Mode', const: A}\n";
        assertThat(warnings(TestUtils.parseContent(DOCUMENT.replace("3.0.3", "3.1.0") + schemas)))
                .hasSize(2).anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Bad ").contains("/Mode/oneOf", IMPOSSIBLE));
        assertThat(warnings(MODE + "    Ignored: {$ref: '#/components/schemas/Mode', enum: [B]}\n"
                + "    Loop: {allOf: [{$ref: '#/components/schemas/Loop'}, {$ref: '#/components/schemas/Mode'}]}\n"
                + "    Never: {oneOf: [{enum: [1]}, {enum: [1]}]}\n"
                + "    Copy: {allOf: [{$ref: '#/components/schemas/Never'}, {enum: [1]}]}\n"))
                .hasSize(2).noneMatch(m -> m.contains("/Ignored ") || m.contains("/Loop ") || m.contains("/Copy "));
    }

    @Test
    public void keepsClosedObjectScopesAndOptionalBranchesIndependent() {
        assertThat(warnings("    Choice:\n      oneOf:\n"
                + "        - {type: object, required: [kind], properties: {kind: {enum: [A]}}}\n"
                + "        - {type: object, required: [kind], properties: {kind: {enum: [B]}}}\n"
                + "    Closed:\n      allOf:\n        - {$ref: '#/components/schemas/Choice'}\n"
                + "        - {type: object, additionalProperties: false, properties: {other: {type: string}}}\n"
                + "    Open:\n      allOf:\n        - {$ref: '#/components/schemas/Choice'}\n"
                + "        - {anyOf: [{properties: {kind: {enum: [C]}}}, {properties: {kind: {enum: [A]}}}]}\n"))
                .singleElement().asString().startsWith("#/components/schemas/Closed ").contains("/Choice/oneOf", IMPOSSIBLE);
    }

    @Test
    public void doesNotAttributeAnInheritedContradictionToAnUnrelatedCaller() {
        assertThat(warnings(MODE
                + "    Restricted: {allOf: [{$ref: '#/components/schemas/Mode'}, {enum: [B]}]}\n"
                + "    Alias: {allOf: [{$ref: '#/components/schemas/Restricted'}]}\n"
                + "    Same: {allOf: [{$ref: '#/components/schemas/Alias'}, {$ref: '#/components/schemas/Restricted'}]}\n"))
                .hasSize(2).anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Restricted ").contains(IMPOSSIBLE));
    }

    @Test
    public void correlatesOnlyMatchingPropertyPathsAndReportsEachOnce() {
        OpenAPI api = TestUtils.parseSpec("src/test/resources/3_0/oneof-restricted.yaml");
        List<String> messages = warnings(api);
        assertThat(messages).hasSize(3)
                .anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Mode/oneOf").doesNotContain(IMPOSSIBLE));
        for (String path : List.of("/billing/mode", "/shipping/mode")) {
            assertThat(messages).anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Order ")
                    .contains(path, "#/components/schemas/Mode/oneOf", IMPOSSIBLE, "when supplied"));
        }
        assertThat(warnings(api)).isEqualTo(messages);
    }

    @Test
    public void escapesPathsAndDoesNotMergeSeparateClosedObjects() {
        assertThat(warnings(MODE + "    Escaped:\n      allOf:\n"
                + "        - {properties: {'a~/b': {$ref: '#/components/schemas/Mode'}}}\n"
                + "        - {properties: {'a~/b': {enum: [B]}}}\n"
                + "    Independent:\n      allOf:\n"
                + "        - {type: object, properties: {mode: {$ref: '#/components/schemas/Mode'}}}\n"
                + "        - {type: object, additionalProperties: false, properties: {other: {type: string}}}\n"))
                .anySatisfy(m -> assertThat(m).startsWith("#/components/schemas/Escaped ").contains("/a~0~1b", IMPOSSIBLE))
                .noneMatch(m -> m.contains("/Independent ") && m.contains("proven overlap"));
    }
}
