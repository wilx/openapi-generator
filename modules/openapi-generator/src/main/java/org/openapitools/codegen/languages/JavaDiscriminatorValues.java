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

import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.media.Schema;
import org.openapitools.codegen.CodegenConfig;
import org.openapitools.codegen.CodegenDiscriminator;
import org.openapitools.codegen.CodegenDiscriminator.MappedModel;
import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.CodegenProperty;
import org.openapitools.codegen.VendorExtension;
import org.openapitools.codegen.model.EnumVarMap;
import org.openapitools.codegen.utils.EnumUtils;
import org.openapitools.codegen.utils.ModelUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Resolve discriminator wire names and string defaults before rendering individual Java POJOs. */
final class JavaDiscriminatorValues {
    private JavaDiscriminatorValues() {
    }

    // DefaultCodegen merges descendants by tag before the Java templates run. Recover the
    // alternatives from the declaration so a collision cannot silently select the first child.
    static void selectOneOfMappings(CodegenModel parent, Schema<?> schema, Map<String, Schema> schemas, CodegenConfig config) {
        Map<String, List<String>> aliases = new LinkedHashMap<>();
        if (schema.getDiscriminator().getMapping() != null) {
            schema.getDiscriminator().getMapping().forEach((tag, ref) -> {
                String target = ref.contains("/") ? ModelUtils.getSimpleRef(ref) : ref;
                aliases.computeIfAbsent(target, key -> new ArrayList<>()).add(tag);
            });
        }
        boolean ignoreCase = config instanceof JavaClientCodegen && !((JavaClientCodegen) config).discriminatorCaseSensitive;
        Map<String, String> targets = new HashMap<>();
        Set<String> ambiguous = new HashSet<>();
        Set<MappedModel> mappings = new LinkedHashSet<>();
        for (Schema<?> branch : schema.getOneOf()) {
            String name = ModelUtils.getSimpleRef(branch.get$ref());
            Schema<?> child = schemas.get(name);
            Object extension = child.getExtensions() == null ? null : child.getExtensions().get(VendorExtension.X_DISCRIMINATOR_VALUE.getName());
            List<String> tags = aliases.getOrDefault(name, List.of(extension == null ? name : extension.toString()));
            for (String tag : tags) {
                String key = ignoreCase ? tag.toUpperCase(Locale.ROOT) : tag;
                String previous = targets.putIfAbsent(key, name);
                if (previous != null && !previous.equals(name)) {
                    ambiguous.add(key);
                }
                mappings.add(new MappedModel(tag, config.toModelName(name), name, aliases.containsKey(name) || extension != null));
            }
        }
        mappings.removeIf(mapping -> ambiguous.contains(ignoreCase
                ? mapping.getMappingName().toUpperCase(Locale.ROOT) : mapping.getMappingName()));
        parent.discriminator.setMappedModels(mappings);
    }

    static Set<String> preferredValues(CodegenModel model, String property, List<MappedModel> mappings,
                                        Function<CodegenModel, String> discriminatorProperty) {
        Set<String> values = mappingNames(mappings, model.classname, true);
        // If a second discriminator selects the leaf, the outer one can identify its
        // intermediate ancestor (e.g. kind=Change, category=FieldChange).
        for (CodegenModel ancestor = model.parentModel; values.isEmpty() && ancestor != null; ancestor = ancestor.parentModel) {
            String other = discriminatorProperty.apply(ancestor);
            if (other != null && !property.equals(other)) {
                values = mappingNames(mappings, ancestor.classname, true);
                if (values.isEmpty()) {
                    values = mappingNames(mappings, ancestor.classname, false);
                }
            }
        }
        return values.isEmpty() ? mappingNames(mappings, model.classname, false) : values;
    }

    private static Set<String> mappingNames(List<MappedModel> mappings, String classname, boolean explicit) {
        return mappings.stream()
                .filter(mapping -> mapping.getModelName().equals(classname) && mapping.isExplicitMapping() == explicit)
                .map(MappedModel::getMappingName)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Map<String, List<MappedModel>> mappingsFor(CodegenModel model) {
        // Leaf mappings can be empty, and a descendant can inherit several discriminators.
        Map<String, List<MappedModel>> mappings = new LinkedHashMap<>();
        for (CodegenModel source = model; source != null; source = source.parentModel) {
            CodegenDiscriminator discriminator = source.discriminator;
            if (discriminator == null) {
                continue;
            }
            List<MappedModel> candidates = mappings.computeIfAbsent(discriminator.getPropertyBaseName(), k -> new ArrayList<>());
            if (discriminator.getMappedModels() != null) {
                candidates.addAll(discriminator.getMappedModels());
            } else if (discriminator.getMapping() != null) {
                // addDiscriminatorMappedModelsImports clears the leaf table, even when
                // this is the only declaration of an explicit mapping to the leaf.
                discriminator.getMapping().forEach((value, ref) -> {
                    String schema = ref.contains("/") ? ModelUtils.getSimpleRef(ref) : ref;
                    if (model.name.equals(schema)) {
                        candidates.add(new MappedModel(value, model.classname, schema, true));
                    }
                });
            }
        }
        return mappings;
    }

    static void configure(Map<String, CodegenModel> models, CodegenConfig codegen, Set<String> methodNames) {
        Map<String, Map<String, String>> methods = new HashMap<>();
        Map<String, Set<String>> reserved = new HashMap<>();
        for (CodegenModel model : models.values()) {
            if (!JavaModelInheritance.rendersAsPojo(model)) {
                continue;
            }
            mappingsFor(model).forEach((property, candidates) -> {
                CodegenModel owner = JavaModelInheritance.fieldOwner(model, property);
                if (owner == null) {
                    return;
                }
                CodegenProperty field = JavaModelInheritance.findProperty(owner.vars, property);
                if (field.isContainer) {
                    return;
                }
                if (field.isEnum || field.isEnumRef) {
                    // Enum initialization is handled separately. Jackson still needs the wire
                    // name when a template would otherwise emit the schema name as @JsonTypeName.
                    Set<String> explicit = mappingNames(candidates, model.classname, true);
                    if (explicit.size() == 1 && field.allowableValues != null) {
                        String value = explicit.iterator().next();
                        List<Object> allowed = EnumUtils.getEnumValues(field.allowableValues);
                        if (allowed != null && allowed.contains(value)) {
                            setJacksonTypeName(model, property, value, false, codegen);
                            if (Boolean.TRUE.equals(owner.vendorExtensions.get("x-java-anyof-hierarchy"))
                                    && owner != model && !field.isReadOnly && !(codegen instanceof JavaClientCodegen)
                                    && !model.vendorExtensions.containsKey("x-java-narrowed-discriminator")) {
                                initializeUnionEnum(model, field, value, codegen);
                            }
                        }
                    }
                    return;
                }
                if (!("String".equals(field.dataType) || "java.lang.String".equals(field.dataType))) {
                    return;
                }
                Set<String> values = preferredValues(model, property, candidates, JavaDiscriminatorValues::propertyName);
                if (values.isEmpty()) {
                    // Legacy mapping tables may only contain explicit entries. Preserve each
                    // library's existing behavior for an unmapped discriminator root.
                    if (!hasDiscriminator(model.parentModel, property)) {
                        return;
                    }
                    Object extension = model.vendorExtensions.get(VendorExtension.X_DISCRIMINATOR_VALUE.getName());
                    values.add(extension == null ? model.name : extension.toString());
                }
                String method = methods.computeIfAbsent(owner.classname, k -> new LinkedHashMap<>())
                        .computeIfAbsent(property, k -> initializerName(owner, field, methodNames, reserved));
                addDefault(model, field, method, values, codegen);
            });
        }
        methods.forEach((classname, byProperty) -> {
            CodegenModel owner = models.get(classname);
            List<Map<String, Object>> helpers = new ArrayList<>();
            byProperty.forEach((property, method) -> {
                CodegenProperty field = JavaModelInheritance.findProperty(owner.vars, property);
                helpers.add(Map.of("method", method, "field", field.name,
                        "wrapped", JavaModelInheritance.usesJsonNullable(field, codegen)));
            });
            owner.vendorExtensions.put("x-java-discriminator-initializers", helpers);
        });
    }

    // A final helper must not hide another one in the hierarchy. Unrelated models
    // using the same discriminator should not change each other's generated names.
    private static void initializeUnionEnum(CodegenModel model, CodegenProperty field, String value, CodegenConfig config) {
        if (config instanceof AndroidClientCodegen) {
            ((AndroidClientCodegen) config).updateCodegenPropertyEnum(field);
            field.vendorExtensions.put("x-java-shared-discriminator", true);
        }
        List<EnumVarMap> constants = EnumUtils.getEnumVars(field.allowableValues);
        if (constants != null) {
            for (EnumVarMap constant : constants) {
                if (value.equals(constant.getEnumRawValue())) {
                    defaults(model).add(Map.of("property", field.baseName, "method", "super." + field.setter,
                            "value", field.datatypeWithEnum + "." + constant.getEnumName(),
                            "requiredParameter", JavaModelInheritance.findProperty(model.requiredVars, field.baseName) != null,
                            "readOnlyParameter", false));
                    return;
                }
            }
        }
    }

    private static String initializerName(CodegenModel owner, CodegenProperty field, Set<String> methodNames,
                                          Map<String, Set<String>> reserved) {
        CodegenModel root = owner;
        while (root.parentModel != null) {
            root = root.parentModel;
        }
        Set<String> names = reserved.computeIfAbsent(root.classname, k -> new HashSet<>());
        return JavaModelInheritance.uniqueName("initialize" + field.nameInPascalCase,
                name -> !methodNames.contains(name) && names.add(name));
    }

    private static void addDefault(CodegenModel model, CodegenProperty field, String method, Set<String> values, CodegenConfig codegen) {
        String property = field.baseName;
        String value = values.size() == 1 ? values.iterator().next() : compatibleDefault(field, values);
        String escaped = value == null ? null : codegen.escapeText(value);
        defaults(model).add(Map.of(
                "property", property,
                "method", method,
                "value", escaped == null ? "null" : "\"" + escaped + "\"",
                "readOnlyParameter", JavaModelInheritance.findProperty(model.readOnlyVars, property) != null,
                "requiredParameter", JavaModelInheritance.findProperty(model.requiredVars, property) != null));
        if (property.equals(propertyName(model))) {
            model.vendorExtensions.put("x-java-initializes-discriminator", true);
        }
        if (value != null) {
            setJacksonTypeName(model, property, value, values.size() > 1, codegen);
        }
    }

    private static void setJacksonTypeName(CodegenModel model, String property, String value, boolean hasAliases,
                                           CodegenConfig codegen) {
        // Jackson's type id comes from the runtime type. When two discriminators
        // meet, the parent discriminator names this model in the outer hierarchy.
        String parentProperty = propertyName(model.parentModel);
        if (property.equals(parentProperty == null ? propertyName(model) : parentProperty)) {
            model.vendorExtensions.put("x-java-discriminator-type-name", codegen.escapeText(value));
            // Without a type name Jackson can pick the first alias or leak a Java prefix/suffix.
            if (hasAliases || (value.equals(model.name) && model.getIsClassnameSanitized())) {
                model.vendorExtensions.put("x-java-requires-type-name", true);
            }
        }
    }

    private static String propertyName(CodegenModel model) {
        return model == null || model.discriminator == null ? null : model.discriminator.getPropertyBaseName();
    }

    private static boolean hasDiscriminator(CodegenModel model, String property) {
        for (; model != null; model = model.parentModel) {
            if (property.equals(propertyName(model))) {
                return true;
            }
        }
        return false;
    }

    // CodegenProperty.defaultValue can already contain the first mapping even when
    // several aliases select the model. Only a schema default can break that tie.
    static String compatibleDefault(CodegenProperty field, Collection<String> values) {
        if (field.jsonSchema == null) {
            return null;
        }
        try {
            String value = Json.mapper().readTree(field.jsonSchema).path("default").asText(null);
            return value != null && values.contains(value) ? value : null;
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read discriminator schema for " + field.baseName, e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> defaults(CodegenModel model) {
        return (List<Map<String, Object>>) model.vendorExtensions.computeIfAbsent("x-java-discriminator-defaults", k -> new ArrayList<>());
    }

    static boolean initializes(CodegenModel model, String property) {
        return model.vendorExtensions.containsKey("x-java-discriminator-defaults")
                && defaults(model).stream().anyMatch(init -> property.equals(init.get("property")));
    }
}
