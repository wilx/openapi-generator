/*
 * Copyright 2026 OpenAPI-Generator Contributors (https://openapi-generator.tech)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.openapitools.codegen.languages;

import io.swagger.parser.OpenAPIParser;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import org.openapitools.codegen.CodegenConfig;
import org.openapitools.codegen.CodegenConfigLoader;
import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.TestUtils;
import org.openapitools.codegen.utils.ModelUtils;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.openapitools.codegen.languages.JavaCompositionAnalyzer.Representation.DEFAULT;
import static org.openapitools.codegen.languages.JavaCompositionAnalyzer.Representation.DISCRIMINATED_INHERITANCE;

public class JavaCompositionAnalyzerTest {
    private static final String SPEC = "src/test/resources/3_0/java/issue_19009.yaml";

    @DataProvider
    public Object[][] versions() {
        return new Object[][]{{"3.0.3", false}, {"3.0.3", true}, {"3.1.0", false}, {"3.1.0", true}};
    }

    @Test(dataProvider = "versions")
    public void onlyParentGetsAnObjectView(String version, boolean reverse) throws IOException {
        String spec = Files.readString(Paths.get(SPEC)).replace("3.0.3", version);
        OpenAPI api = new OpenAPIParser().readContents(spec, null, null).getOpenAPI();
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        Schema<?> parent = schemas.get("Test");
        parent.addRequiredItem("type");
        parent.setDescription("Base");
        if (reverse) {
            Collections.reverse(parent.getAnyOf());
            Map<String, Schema> reversed = new LinkedHashMap<>();
            for (String name : List.of("TestB", "TestA", "Test")) {
                reversed.put(name, schemas.get(name));
            }
            api.getComponents().setSchemas(reversed);
        }

        JavaCompositionAnalyzer analyzer = new JavaCompositionAnalyzer(api, JavaCompositionAnalyzer.namedUnions(api));
        assertThat(analyzer.representation(parent)).isEqualTo(DISCRIMINATED_INHERITANCE);
        Schema<?> view = analyzer.effectiveSchema(parent);
        assertThat(ModelUtils.isComposedSchema(view)).isFalse();
        assertThat(view.getProperties()).containsOnlyKeys("type");
        assertThat(view.getProperties().get("type").getEnum()).containsExactly("A", "B");
        assertThat(view.getRequired()).containsExactly("type");
        assertThat(view.getDiscriminator()).isEqualTo(parent.getDiscriminator());
        assertThat(view.getAdditionalProperties()).isEqualTo(false);
        assertThat(view.getDescription()).isEqualTo("Base");
        assertThat(parent.getAnyOf()).hasSize(2);
        for (String child : List.of("TestA", "TestB")) {
            assertThat(analyzer.representation(schemas.get(child))).isEqualTo(DEFAULT);
            assertThat(analyzer.effectiveSchema(schemas.get(child))).isSameAs(schemas.get(child));
        }
    }

    @Test(dataProvider = "versions")
    public void circularOneOfIsIndependentOfAnyOfMode(String version, boolean reverse) throws IOException {
        String spec = Files.readString(Paths.get(SPEC)).replace("3.0.3", version).replace("anyOf:", "oneOf:");
        OpenAPI api = new OpenAPIParser().readContents(spec, null, null).getOpenAPI();
        Schema<?> parent = ModelUtils.getSchema(api, "Test");
        if (reverse) {
            Collections.reverse(parent.getOneOf());
        }
        Set<String> names = JavaCompositionAnalyzer.namedUnions(api);
        for (String mode : List.of("auto", "inheritance", "wrapper", "interface")) {
            for (boolean interfaces : List.of(false, true)) {
                JavaCompositionAnalyzer analyzer = new JavaCompositionAnalyzer(api, names, mode, Set.of(), interfaces);
                assertThat(analyzer.representation(parent)).isEqualTo(interfaces
                        ? JavaCompositionAnalyzer.Representation.INTERFACE : DISCRIMINATED_INHERITANCE);
                Schema<?> view = analyzer.effectiveSchema(parent);
                assertThat(ModelUtils.isComposedSchema(view)).isFalse();
                assertThat(view.getProperties()).containsOnlyKeys("type");
                assertThat(view.getDiscriminator()).isEqualTo(parent.getDiscriminator());
                assertThat(view.getAdditionalProperties()).isEqualTo(false);
                assertThat(parent.getOneOf()).hasSize(2);
            }
        }
        for (String external : List.of("Test", "TestB")) {
            assertThat(new JavaCompositionAnalyzer(api, names, "auto", Set.of(external)).effectiveSchema(parent))
                    .isSameAs(parent);
        }
        parent.setProperties(null);
        assertDefault(api, parent);
    }

    private static Schema<?> ref(String name) {
        return new Schema<>().$ref("#/components/schemas/" + name);
    }

    @Test
    public void keepUnrelatedAndAmbiguousCompositions() {
        OpenAPI api = TestUtils.parseSpec(SPEC);
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        Schema<?> parent = schemas.get("Test");
        Schema<?> b = schemas.get("TestB");
        schemas.put("Unrelated", new ObjectSchema());
        schemas.put("OtherParent", new ObjectSchema().addProperty("type", new StringSchema())
                .discriminator(parent.getDiscriminator()));
        schemas.put("Indirect", new ComposedSchema().addAllOfItem(ref("TestB")));

        for (String other : List.of("Unrelated", "Indirect", "Missing", "Test")) {
            parent.setAnyOf(List.of(ref("TestA"), ref(other)));
            assertDefault(api, parent);
        }
        parent.setAnyOf(List.of(ref("OtherParent"), ref("Unrelated")));
        assertDefault(api, parent);
        parent.setAnyOf(null);
        parent.setOneOf(List.of(ref("TestA"), ref("Unrelated")));
        assertDefault(api, parent);
        parent.setOneOf(null);
        parent.setAnyOf(List.of(ref("TestA"), ref("TestB")));
        b.addAllOfItem(ref("OtherParent"));
        assertDefault(api, parent);
        b.setAllOf(List.of(ref("Test")));
        parent.setOneOf(List.of(ref("TestA")));
        assertDefault(api, parent);
        parent.setOneOf(null);
        parent.setAllOf(List.of(ref("Unrelated")));
        assertDefault(api, parent);
        parent.setAllOf(null);
        parent.setProperties(null);
        assertDefault(api, parent);
    }

    private static void assertDefault(OpenAPI api, Schema<?> parent) {
        JavaCompositionAnalyzer analyzer = new JavaCompositionAnalyzer(api, JavaCompositionAnalyzer.namedUnions(api));
        assertThat(analyzer.representation(parent)).isEqualTo(DEFAULT);
        assertThat(analyzer.effectiveSchema(parent)).isSameAs(parent);
    }

    @Test
    public void inlineAlternativeStaysIneligibleAfterExtraction() {
        OpenAPI api = TestUtils.parseSpec(SPEC);
        Schema<?> parent = ModelUtils.getSchema(api, "Test");
        parent.setAnyOf(List.of(ref("TestA"), new ComposedSchema().addAllOfItem(ref("Test"))));
        Set<String> named = JavaCompositionAnalyzer.namedUnions(api);
        parent.setAnyOf(List.of(ref("TestA"), ref("TestB")));
        assertThat(new JavaCompositionAnalyzer(api, named).representation(parent)).isEqualTo(DEFAULT);
    }

    @Test
    public void reusedGeneratorReanalyzesTheCurrentDocument() {
        JavaClientCodegen codegen = new JavaClientCodegen();
        for (boolean recursive : List.of(true, false, true)) {
            OpenAPI api = TestUtils.parseSpec(SPEC);
            Schema<?> parent = ModelUtils.getSchema(api, "Test");
            parent.addProperty("type", new StringSchema());
            if (!recursive) {
                ModelUtils.getSchemas(api).put("TestB", new ObjectSchema());
            }
            codegen.setOpenAPI(api);
            codegen.processOpts();
            assertThat(codegen.fromModel("Test", parent).anyOf.isEmpty()).isEqualTo(recursive);
        }
    }

    @Test
    public void requireDistinguishableGeneratedAlternativesForInterfaces() {
        OpenAPI api = TestUtils.parseSpec(SPEC);
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        Set<String> names = JavaCompositionAnalyzer.namedUnions(api);
        Schema<?> result = new ComposedSchema().addAnyOfItem(ref("Left")).addAnyOfItem(ref("Right"));
        schemas.put("Result", result);
        schemas.put("Shared", new ObjectSchema().addProperty("x", new StringSchema()).addRequiredItem("x"));
        schemas.put("Left", new ComposedSchema().addAllOfItem(ref("Shared")));
        schemas.put("Right", new ObjectSchema().addProperty("y", new StringSchema()).addRequiredItem("y"));
        assertThat(new JavaCompositionAnalyzer(api, names, "interface", Set.of()).representation(result))
                .isEqualTo(JavaCompositionAnalyzer.Representation.INTERFACE);
        assertThat(new JavaCompositionAnalyzer(api, names, "interface", Set.of("Right")).representation(result))
                .isEqualTo(JavaCompositionAnalyzer.Representation.WRAPPER);
        schemas.get("Right").addRequiredItem("x");
        assertThat(new JavaCompositionAnalyzer(api, names, "interface", Set.of()).representation(result))
                .isEqualTo(JavaCompositionAnalyzer.Representation.WRAPPER);
        Schema<?> hierarchy = schemas.get("Test");
        assertThat(new JavaCompositionAnalyzer(api, names, "inheritance", Set.of("TestB")).representation(hierarchy))
                .isEqualTo(JavaCompositionAnalyzer.Representation.WRAPPER);
    }

    @Test
    public void advertiseAnyOfRepresentation() {
        for (String name : List.of("java", "android", "java-helidon-client", "java-micronaut-client", "jaxrs-cxf-client")) {
            assertThat(CodegenConfigLoader.forName(name).cliOptions()).as(name)
                    .filteredOn(option -> option.getOpt().equals("anyOfRepresentation"))
                    .singleElement().satisfies(option -> {
                        assertThat(option.getDefault()).isEqualTo("auto");
                        assertThat(option.getEnum()).containsOnlyKeys("auto", "inheritance", "interface", "wrapper");
                    });
        }
    }

    @Test
    public void rejectInvalidRepresentation() {
        for (String name : List.of("java", "android", "java-helidon-client", "java-micronaut-client", "jaxrs-cxf-client")) {
            CodegenConfig config = CodegenConfigLoader.forName(name);
            config.setOpenAPI(TestUtils.parseSpec(SPEC));
            config.additionalProperties().put("anyOfRepresentation", "unknown");
            assertThatThrownBy(config::processOpts)
                    .as(name).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("anyOfRepresentation").hasMessageContaining("unknown");
        }
        for (String name : List.of("spring", "java-microprofile", "jaxrs-cxf", "groovy")) {
            assertThat(CodegenConfigLoader.forName(name).cliOptions())
                    .noneMatch(option -> option.getOpt().equals("anyOfRepresentation"));
        }
    }

    @Test
    public void selectScalarWrappersIndependentlyOfAnyOfMode() {
        for (String mode : List.of("auto", "inheritance", "wrapper", "interface")) {
            OpenAPI api = TestUtils.parseSpec("src/test/resources/3_0/java/oneof-primitives.yaml");
            JavaClientCodegen config = new JavaClientCodegen();
            config.setLibrary(JavaClientCodegen.RESTCLIENT);
            config.setOpenAPI(api);
            config.additionalProperties().put("anyOfRepresentation", mode);
            config.processOpts();
            Map<String, Schema> schemas = ModelUtils.getSchemas(api);
            for (String name : List.of("LogsGroupByTotal", "NullableLabel", "ExactAmount", "Ratio", "OneNumber")) {
                Schema<?> schema = schemas.get(name);
                CodegenModel model = config.fromModel(name, schema);
                config.postProcessAllModels(Map.of(name, TestUtils.createCodegenModelWrapper(model)));
                assertThat(model.vendorExtensions).as("%s %s", mode, name)
                        .containsEntry("x-java-oneof-representation", "wrapper")
                        .doesNotContainKey(JavaCompositionAnalyzer.REPRESENTATION);
                assertThat(model.isNullable).isEqualTo(name.equals("NullableLabel") || name.equals("Ratio"));
            }
        }
    }

    @Test
    public void retainOtherRepresentationsAndMappings() {
        OpenAPI api = TestUtils.parseSpec("src/test/resources/3_0/java/oneof-primitives.yaml");
        JavaClientCodegen config = new JavaClientCodegen();
        config.setLibrary(JavaClientCodegen.RESTCLIENT);
        config.setOpenAPI(api);
        config.processOpts();
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        int index = 0;
        for (Schema<?> other : List.of(new ObjectSchema(), ref("LogsGroupBy"), ref("OneNumber"),
                ref("AnyNumber"), new StringSchema().addEnumItem("red"), new StringSchema().format("date"),
                new StringSchema().pattern("^[A-Z]+$"), new Schema<>().type("array").items(new StringSchema()))) {
            String name = "Other" + index++;
            Schema<?> schema = new ComposedSchema().addOneOfItem(ref("LogsGroupByTotalBoolean")).addOneOfItem(other);
            schemas.put(name, schema);
            CodegenModel model = config.fromModel(name, schema);
            config.postProcessAllModels(Map.of(name, TestUtils.createCodegenModelWrapper(model)));
            assertThat(model.vendorExtensions).as(name).doesNotContainKey("x-java-oneof-representation");
        }
        String name = "LogsGroupByTotal";
        Schema<?> schema = schemas.get(name);
        CodegenModel model = config.fromModel(name, schema);
        for (Map<String, String> mappings : List.of(config.schemaMapping(), config.importMapping())) {
            for (String mapped : List.of(name, "LogsGroupByTotalString")) {
                mappings.put(mapped, "example.External");
                config.postProcessAllModels(Map.of(name, TestUtils.createCodegenModelWrapper(model)));
                assertThat(model.vendorExtensions).as(mapped).doesNotContainKey("x-java-oneof-representation");
                mappings.remove(mapped);
            }
        }
    }

    @Test
    public void chooseRepresentationPerUnion() {
        // Check the analyzer before adding implements clauses to any of the alternatives.
        OpenAPI api = TestUtils.parseSpec(SPEC);
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        Schema<?> parent = schemas.get("Test");
        schemas.put("Search", new ComposedSchema().addAnyOfItem(ref("Left")).addAnyOfItem(ref("Right")));
        schemas.put("Left", new ObjectSchema().addProperty("x", new StringSchema()).addRequiredItem("x"));
        schemas.put("Right", new ObjectSchema().addProperty("y", new StringSchema()).addRequiredItem("y"));
        JavaClientCodegen config = new JavaClientCodegen();
        for (String mode : List.of("auto", "inheritance", "wrapper", "interface")) {
            config.setOpenAPI(api);
            config.additionalProperties().put("anyOfRepresentation", mode);
            config.processOpts();
            assertThat(config.fromModel("Test", parent).anyOf.isEmpty()).as(mode)
                    .isEqualTo(mode.equals("auto") || mode.equals("inheritance"));
            assertThat(config.fromModel("Search", schemas.get("Search")).vendorExtensions.get("x-java-anyof-representation"))
                    .as(mode).isEqualTo(mode.equals("auto") ? null : mode.equals("interface") ? "interface" : "wrapper");
        }
    }
}
