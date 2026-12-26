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
import org.openapitools.codegen.CodegenConfig;
import org.openapitools.codegen.CodegenDiscriminator;
import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.CodegenProperty;
import org.openapitools.codegen.model.EnumVarMap;
import org.openapitools.codegen.utils.EnumUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** An inline discriminator enum belongs to the class declaring the field. A Java enum cannot be subclassed. */
final class JavaEnumDiscriminator {
    final CodegenProperty property;
    private final CodegenProperty declaration;
    private final Map<String, String> constants;
    private final String initial;

    private JavaEnumDiscriminator(CodegenModel model, CodegenProperty property, CodegenProperty declaration,
                                  Map<String, String> constants) {
        this.property = property;
        this.declaration = declaration;
        this.constants = constants;
        this.initial = initialValue(model);
    }

    private static boolean inlineEnum(CodegenProperty property) {
        return property.isEnum && !property.isEnumRef && property.isString && !property.isContainer
                && !property.isReadOnly && property._enum != null && !property._enum.isEmpty()
                && property.allowableValues != null && property._enum.stream().noneMatch(Objects::isNull);
    }

    static JavaEnumDiscriminator find(CodegenModel model, CodegenConfig codegen) {
        for (CodegenProperty property : model.vars) {
            if (!inlineEnum(property)) {
                continue;
            }
            CodegenProperty declaration = property;
            CodegenModel owner = null;
            for (CodegenModel parent = model.parentModel; parent != null && JavaModelInheritance.rendersAsPojo(parent);
                    parent = parent.parentModel) {
                CodegenProperty inherited = JavaModelInheritance.findProperty(parent.vars, property.baseName);
                if (inherited == null) {
                    continue;
                }
                if (!inlineEnum(inherited) || !inherited._enum.containsAll(declaration._enum)) {
                    break;
                }
                declaration = inherited;
                owner = parent;
            }
            if (owner == null || owner.discriminator == null
                    || !property.baseName.equals(owner.discriminator.getPropertyBaseName())
                    || property._enum.containsAll(declaration._enum)) {
                continue;
            }
            // Resolve names on the declaring enum: prefix stripping and x-enum-varnames can produce
            // different identifiers for the very same wire value in a smaller set.
            if (codegen instanceof AndroidClientCodegen && EnumUtils.getEnumVars(declaration.allowableValues) == null) {
                ((AndroidClientCodegen) codegen).updateCodegenPropertyEnum(declaration);
            }
            List<EnumVarMap> enumVars = EnumUtils.getEnumVars(declaration.allowableValues);
            if (enumVars == null) {
                continue;
            }
            Map<String, String> constants = new HashMap<>();
            for (EnumVarMap entry : enumVars) {
                constants.put((String) entry.getEnumRawValue(), (String) entry.getEnumName());
            }
            if (constants.keySet().containsAll(property._enum)) {
                declaration.vendorExtensions.put("x-java-shared-discriminator", true);
                owner.vendorExtensions.put("x-java-shared-discriminator", true);
                model.vendorExtensions.put("x-java-narrowed-discriminator", property.baseName);
                JavaEnumDiscriminator discriminator = new JavaEnumDiscriminator(model, property, declaration, constants);
                if (discriminator.initial == null) {
                    // An ancestor may have initialized the field outside this subset.
                    // An intermediate narrowed setter would reject super.setX(null).
                    declaration.vendorExtensions.put("x-java-clear-discriminator", true);
                }
                return discriminator;
            }
        }
        return null;
    }

    private String initialValue(CodegenModel model) {
        if (property._enum.size() == 1) {
            return property._enum.get(0);
        }
        // CodegenProperty.defaultValue can already contain the first mapping even when several
        // different aliases select this model. Only the schema's explicit default breaks that tie.
        if (property.jsonSchema != null) {
            try {
                String value = Json.mapper().readTree(property.jsonSchema).path("default").asText(null);
                if (value != null && property._enum.contains(value)) {
                    return value;
                }
            } catch (IOException e) {
                throw new IllegalStateException("Cannot read discriminator schema for " + model.classname, e);
            }
        }
        Set<String> mappings = new HashSet<>();
        for (CodegenModel parent = model.parentModel; parent != null; parent = parent.parentModel) {
            if (parent.discriminator != null && parent.discriminator.getMappedModels() != null
                    && property.baseName.equals(parent.discriminator.getPropertyBaseName())) {
                for (CodegenDiscriminator.MappedModel mapping : parent.discriminator.getMappedModels()) {
                    if (model.classname.equals(mapping.getModelName()) && property._enum.contains(mapping.getMappingName())) {
                        mappings.add(mapping.getMappingName());
                    }
                }
            }
        }
        return mappings.size() == 1 ? mappings.iterator().next() : null;
    }

    // A selector for a concrete class must accept all of its aliases and can dispatch only
    // to its own descendants. Inherited mappings may include siblings (or no aliases at all).
    private void configureMappings(CodegenModel model, Map<String, CodegenModel> models) {
        CodegenDiscriminator original = model.discriminator;
        if (original == null || !property.baseName.equals(original.getPropertyBaseName())) {
            return;
        }
        CodegenDiscriminator narrowed = new CodegenDiscriminator();
        narrowed.setPropertyName(original.getPropertyName());
        narrowed.setPropertyBaseName(original.getPropertyBaseName());
        narrowed.setPropertyGetter(original.getPropertyGetter());
        narrowed.setPropertyType(original.getPropertyType());
        narrowed.setIsEnum(original.getIsEnum());
        narrowed.setVendorExtensions(original.getVendorExtensions());
        narrowed.setMapping(original.getMapping());
        Map<String, CodegenDiscriminator.MappedModel> mappings = new LinkedHashMap<>();
        if (original.getMappedModels() != null) {
            for (CodegenDiscriminator.MappedModel mapping : original.getMappedModels()) {
                if (property._enum.contains(mapping.getMappingName())
                        && JavaModelInheritance.isSubtype(models.get(mapping.getModelName()), model.classname)) {
                    mappings.putIfAbsent(mapping.getMappingName(), mapping);
                }
            }
        }
        for (String value : property._enum) {
            mappings.putIfAbsent(value, new CodegenDiscriminator.MappedModel(value, model.classname, model.schemaName, false));
        }
        narrowed.setMappedModels(new LinkedHashSet<>(mappings.values()));
        model.setDiscriminator(narrowed);
    }

    void configure(Map<String, Object> pojo, CodegenModel model, CodegenConfig codegen, Map<String, CodegenModel> models) {
        // Jackson inherits the parent's subtype table. Re-registering the child for
        // every allowed value would shadow aliases mapped to its siblings or ancestors.
        if (codegen.additionalProperties().containsKey("gson") || codegen.additionalProperties().containsKey("jsonb")) {
            configureMappings(model, models);
        }
        Map<String, Object> narrowed = new HashMap<>();
        narrowed.put("property", declaration);
        narrowed.put("fluent", !(codegen instanceof AndroidClientCodegen));
        narrowed.put("allowed", property._enum.stream().map(value -> Map.of(
                "constant", constants.get(value), "wire", codegen.escapeText(value))).collect(Collectors.toList()));
        narrowed.put("allowedDescription", codegen.escapeText(property._enum.toString()));
        String expression = initial == null ? "null" : declaration.datatypeWithEnum + "." + constants.get(initial);
        if (initial != null) {
            narrowed.put("initial", expression);
        }
        pojo.put("narrowedDiscriminator", narrowed);
        // The child's declaration initially excluded the discriminator from parentVars.
        // Match the parent's constructor order and also expose the inherited builder method.
        List<CodegenProperty> parentVars = new ArrayList<>(model.parentModel.vars);
        parentVars.addAll(model.parentModel.parentVars);
        pojo.put("parentVars", parentVars);
        if (codegen instanceof JavaMicronautAbstractCodegen) {
            boolean hasParameter = JavaModelInheritance.findProperty(model.requiredVars, property.baseName) != null;
            narrowed.put("requiredParameter", hasParameter);
            pojo.put("requiredSuperArgs", model.parentModel.requiredVars.stream()
                    .map(p -> !hasParameter && p.baseName.equals(property.baseName) ? expression : p.name)
                    .collect(Collectors.joining(", ")));
        }
    }
}
