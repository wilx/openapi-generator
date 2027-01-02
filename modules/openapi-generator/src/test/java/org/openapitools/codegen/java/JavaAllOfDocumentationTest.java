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

package org.openapitools.codegen.java;

import com.fasterxml.jackson.databind.JsonNode;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.openapitools.codegen.ClientOptInput;
import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.CodegenProperty;
import org.openapitools.codegen.DefaultGenerator;
import org.openapitools.codegen.TestUtils;
import org.openapitools.codegen.languages.JavaClientCodegen;
import org.openapitools.codegen.model.ModelsMap;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openapitools.codegen.CodegenConstants.MODELS;

/** Check the metadata visible to templates, independently of the generated Java API (#7980). */
public class JavaAllOfDocumentationTest {
    private static Map<String, CodegenModel> generate(OpenAPI api) {
        return generate(api, false);
    }

    private static Map<String, CodegenModel> generate(OpenAPI api, boolean refAsParent) {
        Map<String, CodegenModel> result = new HashMap<>();
        JavaClientCodegen codegen = new JavaClientCodegen() {
            @Override
            public Map<String, ModelsMap> postProcessAllModels(Map<String, ModelsMap> models) {
                models = super.postProcessAllModels(models);
                result.putAll(getAllModels(models));
                return models;
            }
        };
        if (refAsParent) {
            codegen.openapiNormalizer().put("REF_AS_PARENT_IN_ALLOF", "true");
        }
        codegen.setOutputDir(TestUtils.newTempFolder().toString());
        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(MODELS, "true");
        generator.opts(new ClientOptInput().openAPI(api).config(codegen)).generate();
        return result;
    }

    private static CodegenProperty property(CodegenModel model, String name) {
        return model.allVars.stream().filter(p -> name.equals(p.baseName)).findFirst().orElseThrow();
    }

    private static JsonNode examples(CodegenProperty property) {
        return Json.mapper().valueToTree(property.vendorExtensions.get("x-java-examples"));
    }

    @Test
    public void swaggerDocumentationStaysLocalToTheChild() {
        OpenAPI api = TestUtils.parseSpec("src/test/resources/2_0/java/issue_7980.yaml");
        Map<String, CodegenModel> models = generate(api);
        CodegenModel child = models.get("CaseStatusEvent");
        assertThat(property(child, "id").example).isEqualTo("50");
        assertThat(property(child, "id").vendorExtensions).containsEntry("x-java-inherited-field", true);
        assertThat(property(child, "sequence").title).isEqualTo("Sequence number");
        assertThat(property(child, "note").description).isEqualTo("Status note");
        assertThat(property(child, "active").example).isEqualTo("true");
        assertThat(property(child, "type").required).isTrue();
        assertThat(property(child, "type")._enum).containsExactly("CaseNoteEvent", "CaseStatusEvent");
        assertThat(property(models.get("CaseEvent"), "id").example).isEqualTo("1");
        Schema<?> parent = api.getComponents().getSchemas().get("CaseEvent");
        assertThat(parent.getProperties().get("id").getExample()).hasToString("1");
        assertThat(parent.getProperties().get("sequence").getTitle()).isNull();
    }

    @Test
    public void aDocumentedChildDoesNotChangeInheritedMethodsOnItsSibling() {
        OpenAPI api = TestUtils.parseSpec("src/test/resources/2_0/java/issue_7980.yaml");
        Schema<?> sibling = new ComposedSchema()
                .addAllOfItem(new Schema<>().$ref("#/components/schemas/CaseEvent"))
                .addAllOfItem(new ObjectSchema().addProperty("text", new Schema<>().type("string")));
        api.getComponents().addSchemas("Sibling", sibling);
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOpenAPI(api);
        codegen.fromModel("CaseStatusEvent", api.getComponents().getSchemas().get("CaseStatusEvent"));
        CodegenModel model = codegen.fromModel("Sibling", sibling);
        assertThat(property(model, "id").example).isEqualTo("1");
        assertThat(property(model, "id").isOverridden).isTrue();
        assertThat(property(model, "type").isOverridden).isTrue();
    }

    @Test
    public void requirednessAndDocumentationAreIndependent_issue13158() {
        OpenAPI api = TestUtils.parseSpec("src/test/resources/2_0/java/issue_7980.yaml");
        Schema<?> child = api.getComponents().getSchemas().get("CaseStatusEvent");
        child.getAllOf().get(1).addRequiredItem("id");
        Map<String, CodegenModel> models = generate(api);
        CodegenProperty id = property(models.get("CaseStatusEvent"), "id");
        assertThat(id.required).isTrue();
        assertThat(id.datatypeWithEnum).isEqualTo("Integer");
        assertThat(id.example).isEqualTo("50");
        assertThat(id.vendorExtensions).containsEntry("x-java-inherited-field", true);
        assertThat(property(models.get("CaseEvent"), "id").required).isFalse();
    }

    @Test
    public void requiredPropertiesKeepTheirContracts_issue13158() {
        Map<String, CodegenModel> models = generate(TestUtils.parseSpec("src/test/resources/3_0/java/issue_13158.yaml"));
        for (String name : List.of("RequiredValue", "RepeatedValue", "DocumentedValue", "IntermediateValue",
                "RankedValue", "FlatValue")) {
            CodegenModel model = models.get(name);
            assertThat(property(model, "param").required).as(name).isTrue();
            assertThat(property(model, "param").dataType).isEqualTo("String");
            assertThat(model.allMandatory).contains("param");
            assertThat(model.requiredVars).extracting(p -> p.baseName).containsOnlyOnce("param");
            assertThat(model.optionalVars).extracting(p -> p.baseName).doesNotContain("param");
        }
        assertThat(property(models.get("DocumentedValue"), "param").example).isEqualTo("updated");
        assertThat(property(models.get("DocumentedValue"), "param").minLength).isEqualTo(2);
        for (String name : List.of("BaseValue", "OptionalValue")) {
            CodegenProperty param = property(models.get(name), "param");
            assertThat(param.required).isFalse();
            assertThat(param.example).isEqualTo("original");
        }
        CodegenModel ranked = models.get("RankedValue");
        assertThat(ranked.requiredVars).extracting(p -> p.baseName).containsExactlyInAnyOrder("param", "rank");
        assertThat(property(ranked, "rank").isReadOnly).isTrue();
        CodegenModel attributes = models.get("RequiredAttributes");
        assertThat(attributes.requiredVars).extracting(p -> p.baseName)
                .containsExactlyInAnyOrder("note", "secret", "sequence", "state");
        assertThat(property(attributes, "note").isNullable).isTrue();
        assertThat(property(attributes, "secret").isWriteOnly).isTrue();
        assertThat(property(attributes, "state")._enum).containsExactly("open", "closed");
        assertThat(property(attributes, "sequence").minimum).isEqualTo("1");
        assertThat(property(attributes, "sequence").getFormat()).isEqualTo("int32");
        assertThat(property(attributes, "sequence").defaultValue).isEqualTo("42");
    }

    @Test
    public void requiredAndNullableInOpenApi31_issue13158() {
        Map<String, CodegenModel> models = generate(TestUtils.parseSpec("src/test/resources/3_1/java/issue_13158.yaml"));
        CodegenModel derived = models.get("Derived");
        assertThat(derived.requiredVars).extracting(p -> p.baseName).containsExactlyInAnyOrder("id", "name");
        CodegenProperty name = property(derived, "name");
        assertThat(name.isNullable).isTrue();
        assertThat(name.maxLength).isEqualTo(20);
        assertThat(name.description).isEqualTo("Local");
        assertThat(examples(name)).isEqualTo(Json.mapper().valueToTree(List.of("original", "updated")));
        assertThat(property(models.get("Base"), "name").required).isFalse();
    }

    @Test
    public void flattenedPropertiesKeepConstraintsAndIndependentDocumentation() {
        Map<String, CodegenModel> models = generate(TestUtils.parseSpec("src/test/resources/3_0/java/allof-documentation.yaml"));
        CodegenModel flat = models.get("FlatRecord");
        CodegenModel reverse = models.get("ReverseRecord");
        for (CodegenModel model : List.of(flat, reverse)) {
            CodegenProperty number = property(model, "number");
            assertThat(number.required).isTrue();
            assertThat(number.getFormat()).isEqualTo("int64");
            assertThat(number.minimum).isEqualTo("1");
            assertThat(number.maximum).isEqualTo("100");
            assertThat(property(model, "name").isNullable).isTrue();
            assertThat(property(model, "name").minLength).isEqualTo(2);
        }
        assertThat(property(flat, "number").title).isEqualTo("Sequence");
        assertThat(property(flat, "number").description).isEqualTo("Local number");
        assertThat(property(flat, "number").example).isEqualTo("50");
        assertThat(property(flat, "details").title).isEqualTo("Record details");
        assertThat(property(reverse, "number").title).isEqualTo("Number");
        assertThat(property(reverse, "number").example).isEqualTo("60");
        assertThat(property(reverse, "name").description).isEqualTo("Original name");
        assertThat(property(models.get("BaseRecord"), "number").example).isEqualTo("1");
    }

    @Test
    public void collectExamplesWithoutFlatteningArrayValues() {
        Map<String, CodegenModel> models = generate(TestUtils.parseSpec("src/test/resources/3_1/java/allof-documentation.yaml"));
        CodegenModel child = models.get("DetailedRecord");
        CodegenProperty id = property(child, "id");
        assertThat(id.isReadOnly).isTrue();
        assertThat(id.title).isEqualTo("Identifier");
        assertThat(id.description).isEqualTo("Record identifier");
        assertThat(examples(id)).isEqualTo(Json.mapper().valueToTree(List.of(1, 2, 50, 60)));
        assertThat(examples(property(child, "tags")))
                .isEqualTo(Json.mapper().valueToTree(List.of(List.of("one"), List.of("two"), List.of("three", "four"))));
        CodegenProperty label = property(child, "label");
        assertThat(label.isNullable).isTrue();
        assertThat(label.maxLength).isEqualTo(50);
        assertThat(label.title).isEqualTo("Display label");
        assertThat(label.description).isEqualTo("Detailed label");
        assertThat(label.example).isEqualTo("Special");
        assertThat(examples(label)).isEqualTo(Json.mapper().valueToTree(List.of("A", "B")));
        assertThat(property(models.get("Record"), "label").example).isEqualTo("Basic");
    }

    @Test
    public void freeFormObjectDocumentationStaysLocalToTheChild() throws IOException {
        String spec = Files.readString(Path.of("src/test/resources/3_0/java/allof-free-form-object-hierarchy.yaml"));
        for (String version : List.of("3.0.3", "3.1.0")) {
            OpenAPI api = TestUtils.parseContent(spec.replace("3.0.3", version));
            Map<String, CodegenModel> models = generate(api, true);
            CodegenModel parent = models.get("Document");
            CodegenModel middle = models.get("LabeledDocument");
            CodegenModel child = models.get("UserDocument");
            CodegenModel sibling = models.get("PlainDocument");
            assertThat(child.parent).as(version).isEqualTo("LabeledDocument");
            assertThat(property(parent, "attributes").description).isEqualTo("Document attributes");
            assertThat(property(middle, "attributes").description).isEqualTo("Labeled attributes");
            assertThat(property(child, "attributes").dataType).isEqualTo("UserData");
            assertThat(property(sibling, "attributes").dataType).isEqualTo("Object");
            assertThat(property(parent, "links").description).isEqualTo("Document links");
            assertThat(property(middle, "links").description).isEqualTo("Labeled links");
            assertThat(property(sibling, "links").description).isEqualTo("Plain links");
            for (CodegenModel model : List.of(parent, middle, child, sibling)) {
                assertThat(model.requiredVars).extracting(p -> p.baseName).containsOnlyOnce("attributes", "links");
            }
        }
    }

    @Test
    public void freeFormObjectDoesNotAbsorbIncompatibleDeclarations() {
        OpenAPI api = TestUtils.parseContent("openapi: 3.0.3\ninfo: {title: Test, version: '1'}\npaths: {}\n"
                + "components:\n  schemas:\n    Parent:\n      type: object\n      properties:\n"
                + "        constrained: {type: object}\n        mapped: {type: object}\n        scalar: {type: object}\n"
                + "    Child:\n      allOf:\n        - $ref: '#/components/schemas/Parent'\n"
                + "        - type: object\n          properties:\n"
                + "            constrained: {type: object, maxProperties: 1}\n"
                + "            mapped: {type: object, additionalProperties: {type: string}}\n"
                + "            scalar: {type: string}\n");
        CodegenModel child = generate(api, true).get("Child");
        assertThat(child.parent).isEqualTo("Parent");
        for (String name : List.of("constrained", "mapped", "scalar")) {
            assertThat(property(child, name).vendorExtensions).as(name).doesNotContainKey("x-java-inherited-field");
        }
    }

    @DataProvider
    public Object[][] changedContracts() {
        return new Object[][] {
                {"minimum: 20"}, {"minimum: 5"}, {"maximum: 2"}, {"type: string"}, {"type: object"},
                {"type: integer, nullable: true"}, {"default: 20"}, {"readOnly: true"}, {"writeOnly: true"},
                {"type: integer, format: int64"}, {"x-field-extra-annotation: '@Deprecated'"}
        };
    }

    @Test(dataProvider = "changedContracts")
    public void documentationDoesNotHideAChangedContract(String keywords) {
        OpenAPI api = TestUtils.parseContent("openapi: 3.0.4\ninfo: {title: Test, version: '1'}\npaths: {}\n"
                + "components:\n  schemas:\n    Parent:\n      type: object\n      discriminator: {propertyName: kind}\n"
                + "      required: [kind]\n      properties:\n        kind: {type: string}\n"
                + "        value: {type: integer, minimum: 10}\n"
                + "    Child:\n      allOf:\n        - $ref: '#/components/schemas/Parent'\n"
                + "        - type: object\n          properties:\n            value: {description: Changed, " + keywords + "}\n");
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOpenAPI(api);
        CodegenModel child = codegen.fromModel("Child", api.getComponents().getSchemas().get("Child"));
        assertThat(property(child, "value").vendorExtensions).doesNotContainKey("x-java-inherited-field");
    }
}
