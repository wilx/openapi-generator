package org.openapitools.codegen.validations.oas;

import io.swagger.v3.oas.models.OpenAPI;
import org.openapitools.codegen.TestUtils;
import org.openapitools.codegen.validation.Invalid;
import org.openapitools.codegen.validation.ValidationResult;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

public class OneOfCollectiveCoverageTest {
    private static final String DOCUMENT = "openapi: 3.0.3\ninfo: {title: Coverage, version: '1'}\npaths: {}\ncomponents:\n  schemas:\n";
    private static final String IMPOSSIBLE = "no value satisfies this oneOf";
    private static final String GRID = "    Grid:\n      oneOf:\n"
            + row("A, B", "P, Q") + row("A", "P, Q") + row("B", "P");
    private static final String COMPLETE = GRID + row("B", "Q");

    private static String row(String x, String y) {
        return "        - {type: object, required: [x, y], properties: {x: {enum: [" + x + "]}, y: {enum: [" + y + "]}}}\n";
    }

    private static List<String> warnings(OpenAPI api) {
        ValidationResult result = new OpenApiEvaluator(new RuleConfiguration()).validateOneOfOverlaps(api);
        assertThat(result.getErrors()).isEmpty();
        return result.getWarnings().stream().map(Invalid::getMessage).collect(Collectors.toList());
    }

    private static List<String> warnings(String schemas) {
        return warnings(TestUtils.parseContent(DOCUMENT + schemas));
    }

    @DataProvider
    public Object[][] missedCases() {
        return new Object[][]{
                {35, " restricts "}, {134, "/oneOf "}, {183, "/allOf/0/oneOf "}, {369, " restricts "},
                {516, "/oneOf "}, {533, " restricts "}, {549, " restricts "}, {596, "/oneOf "}
        };
    }

    @Test(dataProvider = "missedCases")
    public void attributesCollectiveCoverageToTheRightScope(int number, String location) {
        String path = "#/components/schemas/Case" + number;
        List<String> messages = warnings(TestUtils.parseSpec("src/test/resources/3_0/oneof-collective.yaml"));
        assertThat(messages).anyMatch(m -> m.startsWith(path + "/") && m.contains("proven overlap"));
        assertThat(messages).filteredOn(m -> m.contains(path + "/") && m.contains(IMPOSSIBLE))
                .singleElement().asString().startsWith(path + location);
    }

    @Test
    public void coversASecondFieldOnlyWhereNecessary() {
        assertThat(warnings(COMPLETE)).singleElement().asString().contains(IMPOSSIBLE);
    }

    @Test
    public void retainsAnExclusiveCombinationEvenWhenEveryIndividualValueIsCovered() {
        // Only the broad alternative matches {x:B, y:Q}.
        assertThat(warnings(GRID)).singleElement().asString().contains("proven overlap").doesNotContain(IMPOSSIBLE);
    }

    @Test
    public void checksBothDeclarationAndRestrictedNestedUses() {
        String schemas = "    Either:\n      oneOf:\n"
                + "        - {type: object, properties: {flag: {type: string}}}\n"
                + "        - {type: object, properties: {flag: {enum: [A]}}}\n"
                + "        - {type: object, properties: {flag: {enum: [B]}}}\n"
                + "    Base: {properties: {settings: {properties: {'a~/b': {$ref: '#/components/schemas/Either'}}}}}\n"
                + "    Limit: {properties: {settings: {properties: {'a~/b': {properties: {flag: {enum: [A, B]}}}}}}}\n"
                + "    Bad: {allOf: [{$ref: '#/components/schemas/Limit'}, {$ref: '#/components/schemas/Base'},"
                + " {$ref: '#/components/schemas/Base'}]}\n"
                + "    Reversed: {allOf: [{$ref: '#/components/schemas/Base'}, {$ref: '#/components/schemas/Limit'}]}\n"
                + "    Good: {allOf: [{$ref: '#/components/schemas/Base'},"
                + " {properties: {settings: {properties: {'a~/b': {properties: {flag: {enum: [A, C]}}}}}}}]}\n";
        List<String> messages = warnings(schemas);
        assertThat(messages).hasSize(3)
                .anySatisfy(m -> assertThat(m).contains("/Either/oneOf proven overlap").doesNotContain(IMPOSSIBLE));
        for (String caller : List.of("Bad", "Reversed")) {
            assertThat(messages).filteredOn(m -> m.startsWith("#/components/schemas/" + caller + " "))
                    .singleElement().asString().contains("/settings/a~0~1b", "/Either/oneOf", "when supplied", IMPOSSIBLE);
        }
    }

    @Test
    public void supportsFiniteBooleansAndNumericValueEquality() {
        assertThat(warnings("    Flags:\n      oneOf:\n"
                + field("{type: boolean}") + field("{type: boolean, enum: [true]}") + field("{type: boolean, enum: [false]}")
                + "    Numbers:\n      oneOf:\n"
                + field("{enum: [1, 2]}") + field("{enum: [1.0]}") + field("{enum: [2.0]}")))
                .hasSize(2).allMatch(m -> m.contains(IMPOSSIBLE));
    }

    private static String field(String schema) {
        return "        - {type: object, properties: {value: " + schema + "}}\n";
    }

    private static String nested(String schema) {
        return field("{type: object, properties: {'a~/b': " + schema + "}}");
    }

    @Test
    public void supportsNestedFiniteValuesWithOptionalAncestors() {
        String choice = "    Nested:\n      oneOf:\n" + nested("{type: boolean}")
                + nested("{enum: [true]}") + nested("{enum: [false]}");
        assertThat(warnings(choice)).singleElement().asString().contains(IMPOSSIBLE);
    }

    @Test
    public void anExplicitNullCanStillMatchAlone() {
        assertThat(warnings("    Nested:\n      oneOf:\n" + nested("{type: boolean, nullable: true}")
                + nested("{enum: [true]}") + nested("{enum: [false]}")))
                .singleElement().asString().contains("proven overlap").doesNotContain(IMPOSSIBLE);
    }

    @Test
    public void nestedAndTopLevelChoicesAreCorrelated() {
        String partial = "    NestedGrid:\n      oneOf:\n"
                + nestedRow("A,B", "P,Q") + nestedRow("A", "P,Q") + nestedRow("B", "P");
        assertThat(warnings(partial + nestedRow("B", "Q"))).singleElement().asString().contains(IMPOSSIBLE);
        assertThat(warnings(partial)).noneMatch(m -> m.contains(IMPOSSIBLE));
    }

    private static String nestedRow(String x, String kind) {
        return "        - type: object\n          required: [x, y]\n          properties:\n"
                + "            x: {enum: [" + x + "]}\n"
                + "            y: {type: object, required: [kind], properties: {kind: {enum: [" + kind + "]}}}\n";
    }

    @Test
    public void distinguishesMissingAncestorFromMissingFieldAndNull() {
        String broad = nested("{type: boolean}");
        String positive = nested("{enum: [true]}");
        String negative = nested("{enum: [false]}");
        // Omitting value, or supplying an empty value object, can be the sole exclusive match.
        for (String required : List.of("value", "a~/b")) {
            String optional = "value".equals(required) ? "object, properties: {value:" : "object, properties: {'a~/b':";
            String mandatory = optional.replace("object,", "object, required: [" + required + "],");
            assertThat(warnings("    Missing:\n      oneOf:\n" + broad
                    + (positive + negative).replace(optional, mandatory)))
                    .noneMatch(m -> m.contains(IMPOSSIBLE));
        }
    }

    private static List<String> nullableChoice() {
        return warnings(TestUtils.parseContent(DOCUMENT.replace("3.0.3", "3.1.0")
                + "    Nullable:\n      oneOf:\n" + field("{type: [boolean, 'null']}")
                + field("{const: true}") + field("{const: false}") + field("{const: null}")));
    }

    @Test
    public void booleanAndNullConstantsCoverNullableDomain() {
        assertThat(nullableChoice()).singleElement().asString().contains(IMPOSSIBLE);
    }

    @Test
    public void cannotUsePartialOrUnknownEvidence() {
        String values = IntStream.range(0, 2050).mapToObj(Integer::toString).collect(Collectors.joining(","));
        String branches = field("{enum: [A]}") + field("{enum: [B]}");
        assertThat(warnings("    Samples:\n      oneOf:\n" + field("{type: string, example: A}") + branches
                + "    Truncated:\n      oneOf:\n" + field("{enum: [" + values + ",2050]}")
                + field("{enum: [" + values + "]}") + field("{enum: [0]}")
                + "    Open:\n      oneOf:\n" + field("{enum: [A, B]}")
                + branches.replace("type: object,", "type: object, additionalProperties: false,")
                + "    Pattern:\n      oneOf:\n" + field("{enum: [A, B]}") + field("{enum: [A]}")
                + field("{type: string, pattern: '^B.*'}")
                + "    Missing:\n      oneOf:\n" + field("{enum: [A, B]}") + branches
                + "        - {$ref: '#/components/schemas/Unknown'}\n"))
                .hasSize(5).allSatisfy(m -> assertThat(m).contains("overlap").doesNotContain(IMPOSSIBLE));
    }

    @Test
    public void preservesOverlapWhenALargeProductHasAnUncoveredCorner() {
        String prefix = IntStream.range(0, 160).mapToObj(Integer::toString).collect(Collectors.joining(","));
        String full = prefix + ",160";
        // Only the last combination (160,160) is exclusive.
        assertThat(warnings("    Large:\n      oneOf:\n" + row(full, full) + row(prefix, full) + row(full, prefix)))
                .singleElement().asString().contains("proven overlap").doesNotContain(IMPOSSIBLE);
    }

    @Test
    public void explainsTheJointConditionsAndCoveringIndices() {
        assertThat(warnings(COMPLETE)).singleElement().asString().contains("0 covered by [1, 2, 3]",
                "/x = \"A\" implies 1", "/x = \"B\" and /y = \"P\" implies 2", "/x = \"B\" and /y = \"Q\" implies 3");
        assertThat(warnings(GRID)).noneMatch(m -> m.contains("covered by"));
    }

    @Test
    public void explainsOptionalStatesAndEscapesPropertyPaths() {
        assertThat(nullableChoice()).singleElement().asString().contains("/value = absent", "/value = null implies 3");
        assertThat(warnings("    Nested:\n      oneOf:\n" + nested("{type: boolean}")
                + nested("{enum: [true]}") + nested("{enum: [false]}")))
                .singleElement().asString().contains("/value/a~0~1b = true");
    }

    @Test
    public void limitsDisplayedEvidenceIndependentlyOfTheProof() {
        String all = "0,1,2,3,4,5,6,7,8,9,10,11";
        String union = "    Many:\n      oneOf:\n" + field("{enum: [" + all + "]}")
                + field("{enum: [0,2,4,6,8,10]}") + field("{enum: [1,3,5,7,9,11]}");
        List<String> messages = warnings(union.replace("type: object,", "type: object, required: [value],"));
        assertThat(messages).singleElement().asString().contains(IMPOSSIBLE, "5 of 12 partitions shown")
                .doesNotContain("/value = 11 implies").hasSizeLessThan(1500);
    }

    @Test
    public void keepsCollectiveEvidenceWhenEarlierGroupsAlreadyHaveReasons() {
        assertThat(warnings("    Last:\n      oneOf:\n"
                + field("{enum: [A]}") + field("{enum: [B]}") + field("{enum: [C]}") + field("{enum: [A,B,C]}")))
                .singleElement().asString().contains(IMPOSSIBLE, "3 covered by [0, 1, 2]");
    }

    @Test
    public void sharesOneDisplayLimitAcrossSources() {
        String union = "    Triangle:\n      oneOf:\n"
                + field("{enum: [A,B]}") + field("{enum: [A,C]}") + field("{enum: [B,C]}");
        assertThat(warnings(union.replace("type: object,", "type: object, required: [value],")))
                .singleElement().asString().contains(IMPOSSIBLE, "5 of 6 partitions shown");
    }
}
