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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.SpecVersion;
import io.swagger.v3.oas.models.media.Schema;
import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.CodegenProperty;
import org.openapitools.codegen.utils.ModelUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Resolve the storage contract, requiredness and documentation of Java allOf properties. */
final class JavaAllOfProperties {
    private static final Set<String> DOCUMENTATION = Set.of("title", "description", "example", "examples");

    private static final String INHERITED_FIELD = "x-java-inherited-field";

    private final Map<String, List<Schema>> declarations = new HashMap<>();
    private final Set<Schema> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<String> inherited = new HashSet<>();
    private final Set<String> parentRequired = new HashSet<>();
    private final OpenAPI api;
    private final Map<Schema, Map<String, Schema>> originalProperties;

    JavaAllOfProperties(OpenAPI api, Map<Schema, Map<String, Schema>> originalProperties) {
        this.api = api;
        this.originalProperties = originalProperties;
    }

    // The inline resolver can replace even a plain object in an allOf member with
    // a synthetic reference. Keep its original shape and documentation, including
    // Swagger 2 declarations for which the converter supplied a synthetic object type.
    static Map<Schema, Map<String, Schema>> originalProperties(OpenAPI api) {
        Map<Schema, Map<String, Schema>> result = new IdentityHashMap<>();
        for (Schema<?> schema : ModelUtils.getSchemas(api).values()) {
            if (schema == null || schema.getAllOf() == null) {
                continue;
            }
            for (Schema<?> member : schema.getAllOf()) {
                if (member.getProperties() != null) {
                    member.getProperties().forEach((name, property) -> {
                        if ((isSwagger2(api) && isSyntheticObject(property)) || isPlainObject(property, api)) {
                            result.computeIfAbsent(member, k -> new HashMap<>()).put(name, property);
                        }
                    });
                }
            }
        }
        return result;
    }

    private static boolean isSwagger2(OpenAPI api) {
        return api != null && api.getExtensions() != null
                && "2.0".equals(api.getExtensions().get("x-original-swagger-version"));
    }

    private static boolean isSyntheticObject(Schema<?> property) {
        return "object".equals(property.getType()) && property.getJsonSchema() != null
                && !property.getJsonSchema().isEmpty() && DOCUMENTATION.containsAll(property.getJsonSchema().keySet());
    }

    private static boolean isPlainObject(Schema<?> property, OpenAPI api) {
        if (!"object".equals(ModelUtils.getType(property)) || !ModelUtils.isFreeFormObject(property, api)
                || (isSwagger2(api) && property.getJsonSchema() != null && !property.getJsonSchema().containsKey("type"))) {
            return false;
        }
        // A Java Object can also represent a map or an object with validation
        // constraints. Only ignore documentation and the converter's empty properties.
        ObjectNode shape = contractShape(property, api);
        return shape != null && shape.size() == 1 && "object".equals(shape.path("type").asText());
    }

    // DefaultCodegen has already combined the property maps by name. Look at the actual
    // allOf members before addVars turns a documentation-only declaration into Object.
    void resolve(CodegenModel model, Map<String, Schema> properties, List<String> required,
                 Map<String, Schema> allProperties, List<String> allRequired) {
        Schema schema = ModelUtils.getSchema(api, model.schemaName);
        if (schema == null || schema.getAllOf() == null) {
            return;
        }
        collect(ModelUtils.getSchema(api, model.parentSchema), true);
        inherited.addAll(declarations.keySet());
        collect(schema, false);
        // DefaultCodegen collects the union in allRequired, including members without
        // properties. A local redeclaration would otherwise replace the required ancestor
        // in allVars with an optional property from vars.
        declarations.forEach((name, schemas) -> {
            if (schemas.size() < 2 || !allProperties.containsKey(name)) {
                return;
            }
            // Leave identical declarations alone when both already require the property.
            // In particular, DefaultCodegen reconciles identical inline enums by equality.
            boolean changesRequired = allRequired.contains(name)
                    && (!required.contains(name) || !parentRequired.contains(name));
            boolean inheritedObject = inherited.contains(name) && isPlainObject(schemas.get(0), api);
            Schema contract = contract(schemas, changesRequired, inheritedObject);
            if (contract == null && inherited.contains(name) && refinesObjectItems(schemas.get(0), properties.get(name))) {
                // Keep the child's concrete item schema and the ancestor's requiredness.
                // JavaModelInheritance verifies that the referenced type is a POJO.
                contract = properties.get(name);
            }
            if (contract == null) {
                return;
            }
            // Keep the child's documentation and storage marker off the parent schema.
            Schema effective = documentedSchema(contract, schemas);
            if (inherited.contains(name)) {
                effective.addExtension(INHERITED_FIELD, true);
            }
            // Both maps are local to updateModelForComposedSchema. Leave the input schemas untouched.
            allProperties.put(name, effective);
            if (properties.containsKey(name)) {
                properties.put(name, effective);
                // addVars reuses the local property in allVars, including its required flag.
                if (allRequired.contains(name) && !required.contains(name)) {
                    required.add(name);
                }
            }
        });
    }

    private boolean refinesObjectItems(Schema<?> parent, Schema<?> child) {
        if (!ModelUtils.isArraySchema(parent) || !ModelUtils.isArraySchema(child)
                || ModelUtils.isSet(parent) != ModelUtils.isSet(child)
                || child.getItems() == null || child.getItems().get$ref() == null) {
            return false;
        }
        Schema<?> items = parent.getItems();
        // Swagger 2 conversion supplies type: object even for items: {}. The
        // original item declaration distinguishes the two before code generation.
        return items != null && ModelUtils.isFreeFormObject(items, api)
                && (!isSwagger2(api) || items.getJsonSchema() == null || items.getJsonSchema().containsKey("type"));
    }

    private void collect(Schema<?> schema, boolean parent) {
        if (schema == null || !visited.add(schema)) {
            return;
        }
        if (schema.get$ref() != null) {
            collect(ModelUtils.getReferencedSchema(api, schema), parent);
            return;
        }
        if (schema.getAllOf() != null) {
            // Referenced models contribute their documentation before the local declarations,
            // regardless of the position of the reference in allOf.
            for (Schema member : schema.getAllOf()) {
                if (member.get$ref() != null) {
                    collect(member, parent);
                }
            }
            for (Schema member : schema.getAllOf()) {
                if (member.get$ref() == null) {
                    collect(member, parent);
                }
            }
        }
        if (parent && schema.getRequired() != null) {
            parentRequired.addAll(schema.getRequired());
        }
        if (schema.getProperties() != null) {
            Map<String, Schema> original = originalProperties.getOrDefault(schema, Collections.emptyMap());
            schema.getProperties().forEach((name, property) ->
                    declarations.computeIfAbsent(name, k -> new ArrayList<>()).add(original.getOrDefault(name, property)));
        }
    }

    private static ObjectNode contractShape(Schema<?> schema, OpenAPI api) {
        JsonNode node = (SpecVersion.V31.equals(api.getSpecVersion()) ? Json31.mapper() : Json.mapper())
                .valueToTree(schema);
        if (!node.isObject()) {
            return null;
        }
        ObjectNode shape = (ObjectNode) node;
        // The 3.1 normalizer represents a union with null as nullable, which Json31 omits.
        if (schema.getNullable() != null) {
            shape.put("nullable", schema.getNullable());
        }
        shape.remove(DOCUMENTATION);
        if (shape.path("properties").isObject() && shape.get("properties").isEmpty()) {
            shape.remove("properties");
        }
        if (isSwagger2(api) && isSyntheticObject(schema)) {
            shape.remove("type");
        }
        return shape;
    }

    private Schema contract(List<Schema> schemas, boolean changesRequired, boolean inheritedObject) {
        if (!changesRequired && !inheritedObject && schemas.stream().noneMatch(s -> s.getTitle() != null || s.getDescription() != null
                || Boolean.TRUE.equals(s.getExampleSetFlag()) || s.getExamples() != null)) {
            return null;
        }
        Schema contract = null;
        ObjectNode shape = null;
        for (Schema schema : schemas) {
            ObjectNode current = contractShape(schema, api);
            if (current == null) {
                return null;
            }
            if (current.isEmpty()) {
                continue;
            }
            if (shape == null) {
                shape = current;
                contract = schema;
            } else if (inheritedObject && current.size() == 1 && current.has("$ref")
                    && ModelUtils.hasProperties(ModelUtils.getReferencedSchema(api, schema))) {
                // Retain the model reference and the requiredness of the inherited
                // object. JavaModelInheritance checks the generated model before narrowing.
                contract = schema;
                shape = current;
                inheritedObject = false;
            } else if (!shape.equals(current)) {
                // Repeating the same type alone does not remove a format, enum or validation bounds.
                if (current.size() != 1 || !current.has("type") || !current.get("type").equals(shape.get("type"))
                        || shape.path("nullable").asBoolean()) {
                    return null;
                }
            }
        }
        return contract;
    }

    private Schema documentedSchema(Schema contract, List<Schema> schemas) {
        Schema result = ModelUtils.cloneSchema(contract, SpecVersion.V31.equals(api.getSpecVersion()));
        List<Object> examples = new ArrayList<>();
        for (Schema<?> schema : schemas) {
            if (schema.getTitle() != null) {
                result.setTitle(schema.getTitle());
            }
            if (schema.getDescription() != null) {
                result.setDescription(schema.getDescription());
            }
            if (Boolean.TRUE.equals(schema.getExampleSetFlag())) {
                result.setExample(schema.getExample());
            }
            if (schema.getExamples() != null) {
                examples.addAll(schema.getExamples());
            }
        }
        if (!examples.isEmpty()) {
            // CodegenProperty only carries a singular example. Keep the 3.1 collection
            // available to templates without flattening any array-valued examples.
            result.setExamples(examples);
            result.addExtension("x-java-examples", examples);
        }
        return result;
    }

    static boolean inheritsField(CodegenProperty property) {
        return Boolean.TRUE.equals(property.vendorExtensions.get(INHERITED_FIELD));
    }
}
