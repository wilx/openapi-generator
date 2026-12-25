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

import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.CodegenOperation;
import org.openapitools.codegen.CodegenParameter;
import org.openapitools.codegen.CodegenProperty;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.openapitools.codegen.languages.JavaClientCodegen.rendersAsPojo;

/**
 * Render a single field for equivalent allOf properties. When a subclass narrows
 * a model reference or a collection's item type, bind a type parameter on the
 * ancestor that declares the field.
 */
final class JavaModelInheritance {
    // Match a model type on its own or inside a container, leaving already bound types alone.
    private static final Pattern TYPE_NAME = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})\\p{javaJavaIdentifierPart}++(?=>|$)");
    private final Map<String, String> wildcards = new HashMap<>();

    void configure(Map<String, CodegenModel> models, JavaClientCodegen codegen) {
        wildcards.clear();
        // Discover the whole hierarchy first. A sibling may specialize a different
        // property, and a class between two declarations must pass the parameter on.
        Map<String, Map<String, CodegenProperty>> bounds = new HashMap<>();
        for (CodegenModel model : models.values()) {
            if (model.parentModel == null || !rendersAsPojo(model)) {
                continue;
            }
            for (CodegenProperty property : model.vars) {
                String type = modelType(property);
                if (type == null) {
                    continue;
                }
                CodegenModel subtype = models.get(type);
                for (CodegenModel parent = model.parentModel; parent != null && rendersAsPojo(parent); parent = parent.parentModel) {
                    CodegenProperty inherited = findProperty(parent.allVars, property.baseName);
                    if (!canSpecialize(property, inherited) || !isSubtype(subtype, modelType(inherited))) {
                        break;
                    }
                    bounds.computeIfAbsent(parent.classname, k -> new TreeMap<>()).put(property.baseName, inherited);
                }
            }
        }
        // Jackson resolves an unbounded wildcard to Object even when the class declares
        // a tighter bound. Spell it out for model references, including in API signatures
        // where the referenced model's bound may not be imported.
        bounds.forEach((name, properties) -> {
            StringJoiner arguments = new StringJoiner(", ", "<", ">");
            for (CodegenProperty property : properties.values()) {
                if (!property.isContainer && codegen.isLibrary(JavaClientCodegen.NATIVE)) {
                    String bound = codegen.toModelImport(property.dataType);
                    Map<String, CodegenProperty> nested = bounds.get(property.dataType);
                    arguments.add("? extends " + bound + (nested == null ? "" : unbounded(nested.size())));
                } else {
                    arguments.add("?");
                }
            }
            wildcards.put(name, arguments.toString());
        });
        for (CodegenModel model : models.values()) {
            if (!rendersAsPojo(model)) {
                continue;
            }
            Map<String, CodegenProperty> own = bounds.getOrDefault(model.classname, Collections.emptyMap());
            Map<String, CodegenProperty> inherited = bounds.getOrDefault(model.parent, Collections.emptyMap());
            Set<String> inheritedFields = new HashSet<>();
            for (CodegenProperty property : model.vars) {
                if (inheritsField(model, property)) {
                    inheritedFields.add(property.baseName);
                }
            }
            if (!inheritedFields.isEmpty() || !own.isEmpty() || !inherited.isEmpty()
                    || (!wildcards.isEmpty() && model.allVars.stream().anyMatch(this::referencesGenericModel))) {
                configureModel(model, own, inherited, inheritedFields, models);
            }
        }
    }

    private static String unbounded(int count) {
        return "<" + String.join(", ", Collections.nCopies(count, "?")) + ">";
    }

    private static boolean inheritsField(CodegenModel model, CodegenProperty property) {
        // Only the nearest declaration matters. An intermediate class can introduce
        // the property, change its contract, or just pass it on to its descendants.
        for (CodegenModel parent = model.parentModel; parent != null && rendersAsPojo(parent); parent = parent.parentModel) {
            CodegenProperty inherited = findProperty(parent.vars, property.baseName);
            if (inherited != null) {
                // jsonSchema includes constraints and extensions, but requiredness
                // belongs to the enclosing schema and Java types can be remapped.
                return property.jsonSchema != null && property.jsonSchema.equals(inherited.jsonSchema)
                        && sameContract(property, inherited)
                        && Objects.equals(property.datatypeWithEnum, inherited.datatypeWithEnum);
            }
        }
        return false;
    }

    private boolean referencesGenericModel(CodegenProperty property) {
        CodegenProperty type = property.mostInnerItems == null ? property : property.mostInnerItems;
        return wildcards.containsKey(type.dataType);
    }

    private static boolean sameContract(CodegenProperty property, CodegenProperty inherited) {
        return property.required == inherited.required
                && property.isReadOnly == inherited.isReadOnly
                && property.isWriteOnly == inherited.isWriteOnly
                && property.isNullable == inherited.isNullable
                && property.isDiscriminator == inherited.isDiscriminator
                && Objects.equals(property.name, inherited.name)
                && Objects.equals(property.defaultValue, inherited.defaultValue);
    }

    // The type parameter stands for the model itself in TServer, or the item in List<TValues>.
    private static String modelType(CodegenProperty property) {
        if (property == null) {
            return null;
        }
        if (property.isArray && property.items != null && property.items.isModel
                && ("array".equals(property.containerType) || "set".equals(property.containerType))) {
            return property.items.dataType;
        }
        return property.isModel && !property.isContainer && !property.isDiscriminator ? property.dataType : null;
    }

    private static boolean canSpecialize(CodegenProperty property, CodegenProperty inherited) {
        return modelType(inherited) != null && property.isContainer == inherited.isContainer
                && (property.isContainer ? property.containerType.equals(inherited.containerType) : sameContract(property, inherited));
    }

    private static CodegenProperty findProperty(List<CodegenProperty> properties, String baseName) {
        for (CodegenProperty property : properties) {
            if (baseName.equals(property.baseName)) {
                return property;
            }
        }
        return null;
    }

    private static boolean isSubtype(CodegenModel model, String bound) {
        for (CodegenModel type = model; type != null && type.parentModel != null && rendersAsPojo(type); type = type.parentModel) {
            if (bound.equals(type.parentModel.classname)) {
                return rendersAsPojo(type.parentModel);
            }
        }
        return false;
    }

    private void configureModel(CodegenModel model, Map<String, CodegenProperty> own,
                                Map<String, CodegenProperty> inherited, Set<String> inheritedFields,
                                Map<String, CodegenModel> models) {
        // Scope the substitutions to the POJO template. Docs, validation and other
        // consumers of the schema still need the concrete properties and item names.
        Map<String, Object> pojo = new HashMap<>();
        model.vendorExtensions.put("x-java-pojo", pojo);
        Map<String, String> parameters = new LinkedHashMap<>();
        if (!own.isEmpty()) {
            StringJoiner declarations = new StringJoiner(", ", "<", ">");
            Set<String> used = new HashSet<>(model.imports);
            for (CodegenProperty property : own.values()) {
                String name = "T" + property.nameInPascalCase;
                String parameter = name;
                for (int i = 2; models.containsKey(parameter) || !used.add(parameter); i++) {
                    parameter = name + i;
                }
                parameters.put(property.baseName, parameter);
                declarations.add(parameter + " extends " + parameterize(modelType(property)));
            }
            pojo.put("typeParameters", declarations.toString());
            pojo.put("typeArguments", "<" + String.join(", ", parameters.values()) + ">");
            pojo.put("typeWildcards", unbounded(own.size()));
            pojo.put("hasModelTypeParameter", own.values().stream().anyMatch(p -> !p.isContainer));
        }

        if (!inherited.isEmpty()) {
            StringJoiner arguments = new StringJoiner(", ", "<", ">");
            for (CodegenProperty bound : inherited.values()) {
                CodegenProperty property = findProperty(model.allVars, bound.baseName);
                String argument = modelType(bound);
                String type = modelType(property);
                if (type != null && canSpecialize(property, bound)
                        && ((property.isContainer && argument.equals(type)) || isSubtype(models.get(type), argument))) {
                    argument = type;
                    inheritedFields.add(property.baseName);
                }
                arguments.add(parameters.getOrDefault(bound.baseName, parameterize(argument)));
            }
            pojo.put("parent", model.parent + arguments);
        }

        List<CodegenProperty> fields = new ArrayList<>();
        List<CodegenProperty> overrides = new ArrayList<>();
        for (CodegenProperty property : model.vars) {
            CodegenProperty typed = substitute(property, parameters);
            if (inheritedFields.contains(property.baseName)) {
                overrides.add(typed);
            } else {
                fields.add(typed);
            }
        }
        pojo.put("vars", fields);
        pojo.put("hasVars", !fields.isEmpty());
        pojo.put("fluentOverrides", overrides);
        pojo.put("readOnlyVars", model.readOnlyVars.stream()
                .map(p -> substitute(p, parameters)).collect(Collectors.toList()));
        pojo.put("allVars", model.allVars.stream()
                .map(p -> substitute(p, parameters)).collect(Collectors.toList()));
    }

    private CodegenProperty substitute(CodegenProperty property, Map<String, String> parameters) {
        String parameter = parameters.get(property.baseName);
        String type = parameter == null ? parameterize(property.datatypeWithEnum) : parameter;
        if (parameter != null && property.isContainer) {
            type = property.containerTypeMapped + "<" + parameter + ">";
        }
        if (Objects.equals(type, property.datatypeWithEnum)) {
            return property;
        }
        // CodegenProperty.clone() shares the item with the original property.
        CodegenProperty copy = property.clone();
        copy.datatypeWithEnum = type;
        if (property.items != null) {
            copy.items = property.items.clone();
            copy.items.datatypeWithEnum = parameter == null ? parameterize(property.items.datatypeWithEnum) : parameter;
        }
        return copy;
    }

    // A reference to the parent can hold any of its specializations, e.g. Box<?>.
    private String parameterize(String type) {
        if (type == null) {
            return null;
        }
        if (!type.contains("<")) {
            return type + wildcards.getOrDefault(type, "");
        }
        return TYPE_NAME.matcher(type).replaceAll(m ->
                Matcher.quoteReplacement(m.group() + wildcards.getOrDefault(m.group(), "")));
    }

    void configureOperations(List<CodegenOperation> operations) {
        if (wildcards.isEmpty()) {
            return;
        }
        for (CodegenOperation operation : operations) {
            operation.returnType = parameterize(operation.returnType);
            // Grouped request builders use separate copies of the operation parameters.
            operation.allParams.forEach(this::parameterizeArgument);
            operation.requiredParams.forEach(this::parameterizeArgument);
            operation.optionalParams.forEach(this::parameterizeArgument);
        }
    }

    private void parameterizeArgument(CodegenParameter parameter) {
        if (wildcards.containsKey(parameter.dataType)) {
            // Bean validation looks up the method by class literal.
            parameter.vendorExtensions.put("x-java-erased-type", parameter.dataType);
        }
        parameter.dataType = parameterize(parameter.dataType);
    }
}
