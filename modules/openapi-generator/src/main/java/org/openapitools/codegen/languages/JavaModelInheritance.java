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

import io.swagger.v3.oas.models.media.Schema;
import org.openapitools.codegen.CodegenConfig;
import org.openapitools.codegen.CodegenConstants;
import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.CodegenOperation;
import org.openapitools.codegen.CodegenParameter;
import org.openapitools.codegen.CodegenProperty;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Render a single field for equivalent allOf properties. When a subclass narrows
 * a free-form object, model reference or collection's item type, bind a type
 * parameter on the ancestor that declares the field. Inline discriminator
 * enums instead share the ancestor's constants and guard writes in the child.
 */
final class JavaModelInheritance {
    // Match a model type on its own or inside a container, leaving already bound types alone.
    private static final Pattern TYPE_NAME = Pattern.compile("(?<!\\p{javaJavaIdentifierPart})\\p{javaJavaIdentifierPart}++(?=>|$)");
    private final Map<String, String> wildcards = new HashMap<>();
    Map<Schema, Map<String, Schema>> swaggerProperties = Collections.emptyMap();

    private static final class TypeParameter {
        final CodegenProperty property;
        final String bound;
        String assignmentMethod;

        TypeParameter(CodegenProperty property) {
            this.property = property;
            // Free-form objects have no more specific Java bound than Object.
            this.bound = modelType(property);
        }

        boolean hasModelBound() {
            return bound != null && !property.isContainer;
        }
    }

    /**
     * Whether {@code model.mustache} renders this model through {@code pojo.mustache} rather than through
     * {@code modelEnum.mustache}, {@code oneof_interface.mustache}, {@code oneof_model.mustache} or
     * {@code anyof_model.mustache}. Mirrors the dispatch expression in model.mustache.
     *
     * @param model the model about to be rendered
     * @return true when pojo.mustache is the partial that will render it
     */
    static boolean rendersAsPojo(CodegenModel model) {
        return !model.isEnum
                && !Boolean.TRUE.equals(model.vendorExtensions.get("x-is-one-of-interface"))
                && (model.oneOf == null || model.oneOf.isEmpty())
                && (model.anyOf == null || model.anyOf.isEmpty());
    }

    private static void configureReadOnlyConstructor(CodegenModel model) {
        CodegenModel parent = model.getParentModel();
        if (parent == null || model.readOnlyVars.isEmpty() || parent.readOnlyVars.isEmpty()
                || !rendersAsPojo(parent) || !rendersAsPojo(model)) {
            return;
        }

        // The child's read-only parameters start with its own properties. Forward arguments in
        // the immediate parent's constructor order, including properties from earlier ancestors.
        Map<String, String> parameters = new HashMap<>();
        for (CodegenProperty property : model.readOnlyVars) {
            parameters.put(property.baseName, property.name);
        }
        StringJoiner arguments = new StringJoiner(", ");
        for (CodegenProperty property : parent.readOnlyVars) {
            // A property redeclared as writable has no parameter in the child constructor.
            arguments.add(parameters.getOrDefault(property.baseName, "null"));
        }
        model.vendorExtensions.put("x-java-readonly-super-args", arguments.toString());

        // super(...) bypasses the child's no-arg constructor. A local discriminator or an
        // enum mapping can have a child-specific default, unless supplied as a parameter.
        if (model.discriminator != null && !parameters.containsKey(model.discriminator.getPropertyBaseName())
                && (model.discriminator.getIsEnum() || model.vars.stream().anyMatch(p -> p.isDiscriminator))) {
            model.vendorExtensions.put("x-java-init-discriminator", true);
        }
    }

    void configure(Map<String, CodegenModel> models, CodegenConfig codegen, boolean gson) {
        wildcards.clear();
        // Discover the whole hierarchy first. A sibling may specialize a different
        // property, and a class between two declarations must pass the parameter on.
        Map<String, Map<String, TypeParameter>> bounds = new HashMap<>();
        Map<String, String> assignmentMethods = new HashMap<>();
        Map<CodegenModel, RequiredProperties> requirements = new IdentityHashMap<>();
        Map<String, JavaEnumDiscriminator> discriminators = new HashMap<>();
        Set<String> methodNames = models.values().stream().flatMap(m -> m.vars.stream())
                .map(p -> p.name).collect(Collectors.toSet());
        for (CodegenModel model : models.values()) {
            if (model.parentModel == null || !rendersAsPojo(model)) {
                continue;
            }
            collectRequiredProperties(model, codegen, requirements, methodNames);
            JavaEnumDiscriminator discriminator = JavaEnumDiscriminator.find(model, codegen);
            if (discriminator != null) {
                discriminators.put(model.classname, discriminator);
            }
            for (CodegenProperty property : model.vars) {
                String type = modelType(property);
                if (type == null) {
                    continue;
                }
                CodegenModel subtype = models.get(type);
                for (CodegenModel parent = model.parentModel; parent != null && rendersAsPojo(parent); parent = parent.parentModel) {
                    CodegenProperty inherited = findProperty(parent.allVars, property.baseName);
                    if (!narrows(property, inherited, subtype)) {
                        break;
                    }
                    TypeParameter parameter = bounds.computeIfAbsent(parent.classname, k -> new TreeMap<>())
                            .computeIfAbsent(property.baseName, k -> new TypeParameter(inherited));
                    if (isFreeFormObject(inherited) && inherited.isReadOnly && !property.isReadOnly) {
                        // Pass the same method name through intermediate classes. Reserve fluent
                        // property names too, including those declared only on descendants.
                        parameter.assignmentMethod = assignmentMethods.computeIfAbsent(property.baseName,
                                k -> uniqueName("assign" + property.nameInPascalCase, methodNames::add));
                    }
                }
            }
        }
        // Jackson resolves an unbounded wildcard to Object even when the class declares
        // a tighter bound. Spell it out for model references, including in API signatures
        // where the referenced model's bound may not be imported.
        bounds.forEach((name, properties) -> {
            StringJoiner arguments = new StringJoiner(", ", "<", ">");
            for (TypeParameter parameter : properties.values()) {
                if (parameter.hasModelBound() && !gson) {
                    String bound = codegen.toModelImport(parameter.bound);
                    Map<String, TypeParameter> nested = bounds.get(parameter.bound);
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
            if (!model.allOf.isEmpty()) {
                // In a flattened model the regular getter template handles this property.
                // Requiring the key does not exclude null from the permitted values.
                for (CodegenProperty property : model.vars) {
                    if (property.required && property.isNullable) {
                        property.vendorExtensions.put("x-java-required-nullable", true);
                    }
                }
            }
            configureReadOnlyConstructor(model);
            Map<String, TypeParameter> own = bounds.getOrDefault(model.classname, Collections.emptyMap());
            Map<String, TypeParameter> inherited = bounds.getOrDefault(model.parent, Collections.emptyMap());
            Set<String> inheritedFields = new HashSet<>();
            for (CodegenProperty property : model.vars) {
                // These templates need the enum's wire value for Jackson even when
                // the subclass inherits the whole discriminator enum.
                if (model.hasChildren && property.isDiscriminator && property.isEnum
                        && (codegen instanceof JavaCXFClientCodegen || codegen instanceof JavaHelidonClientCodegen)) {
                    property.vendorExtensions.put("x-java-shared-discriminator", true);
                }
                if (inheritsField(model, property)) {
                    inheritedFields.add(property.baseName);
                }
            }
            JavaEnumDiscriminator discriminator = discriminators.get(model.classname);
            boolean shared = model.vendorExtensions.containsKey("x-java-shared-discriminator");
            List<CodegenProperty> fluentOverrides = inheritedFluentMethods(model, codegen);
            if (!fluentOverrides.isEmpty() || requirements.containsKey(model) || discriminator != null || shared
                    || !inheritedFields.isEmpty() || !own.isEmpty() || !inherited.isEmpty()
                    || (!wildcards.isEmpty() && model.allVars.stream().anyMatch(this::referencesGenericModel))) {
                Map<String, Object> pojo = new HashMap<>();
                model.vendorExtensions.put("x-java-pojo", pojo);
                if (discriminator != null || shared) {
                    pojo.put("sharedDiscriminator", true);
                    pojo.put("disableDiscriminatorJsonIgnoreProperties", true);
                }
                if (discriminator != null) {
                    discriminator.configure(pojo, model, codegen, models);
                }
                configureModel(model, own, inherited, inheritedFields, fluentOverrides, models, gson, pojo, discriminator,
                        requirements.get(model));
            }
        }
    }

    private static List<CodegenProperty> inheritedFluentMethods(CodegenModel model, CodegenConfig codegen) {
        if (codegen instanceof AndroidClientCodegen || model.parentModel == null || !rendersAsPojo(model.parentModel)) {
            return Collections.emptyList();
        }
        // allVars includes properties introduced by any ancestor. A redeclaration is
        // handled separately below, including narrowed types and discriminator guards.
        Set<String> writable = model.parentModel.allVars.stream()
                .filter(p -> !p.isReadOnly).map(p -> p.baseName).collect(Collectors.toSet());
        return model.allVars.stream()
                .filter(p -> Boolean.TRUE.equals(p.isOverridden) && !p.isReadOnly && writable.contains(p.baseName))
                .collect(Collectors.toList());
    }

    private static String unbounded(int count) {
        return "<" + String.join(", ", Collections.nCopies(count, "?")) + ">";
    }

    private static String uniqueName(String name, Predicate<String> reserve) {
        String candidate = name;
        for (int i = 2; !reserve.test(candidate); i++) {
            candidate = name + i;
        }
        return candidate;
    }

    private static final class RequiredProperties {
        final List<CodegenProperty> overrides = new ArrayList<>();
        final Map<String, String> initializers = new HashMap<>();
    }

    private static boolean needsRequiredOverrides(CodegenConfig codegen) {
        if (codegen instanceof JavaHelidonClientCodegen) {
            // Helidon attaches no requiredness annotations to getters.
            return false;
        }
        if (codegen instanceof JavaCXFClientCodegen) {
            return ((JavaCXFClientCodegen) codegen).isUseBeanValidation()
                    || codegen.additionalProperties().containsKey("swagger1AnnotationLibrary")
                    || codegen.additionalProperties().containsKey("swagger2AnnotationLibrary");
        }
        if (codegen instanceof JavaClientCodegen && JavaClientCodegen.MICROPROFILE.equals(codegen.getLibrary())) {
            return ((JavaClientCodegen) codegen).isUseBeanValidation() || codegen.additionalProperties().containsKey("jackson");
        }
        return true;
    }

    private static void collectRequiredProperties(CodegenModel model, CodegenConfig codegen,
                                                  Map<CodegenModel, RequiredProperties> requirements, Set<String> methodNames) {
        if (!rendersAsPojo(model.parentModel) || !needsRequiredOverrides(codegen)) {
            return;
        }
        boolean microProfileXml = codegen instanceof JavaClientCodegen && JavaClientCodegen.MICROPROFILE.equals(codegen.getLibrary())
                && ((JavaClientCodegen) codegen).withXml;
        // A required list need not redeclare the property. Compare effective properties
        // with the immediate parent, even when neither class declares the field.
        for (CodegenProperty property : model.requiredVars) {
            CodegenProperty parent = findProperty(model.parentModel.allVars, property.baseName);
            if (parent == null || parent.required
                    || (findProperty(model.vars, property.baseName) != null && !inheritsField(model, property))) {
                continue;
            }
            CodegenModel owner = fieldOwner(model.parentModel, property.baseName);
            if (owner == null) {
                continue;
            }
            CodegenProperty field = findProperty(owner.vars, property.baseName);
            CodegenProperty override = property.clone();
            // The declaring getter may still use a separate JsonNullable binding accessor.
            if (Boolean.TRUE.equals(field.vendorExtensions.get(CodegenConstants.X_IS_JACKSON_OPTIONAL_NULLABLE))) {
                override.vendorExtensions.put(CodegenConstants.X_IS_JACKSON_OPTIONAL_NULLABLE, true);
            }
            // CXF and MicroProfile with XML expose the enum's wire type on the getter only.
            if (field.isEnum && !field.isContainer && (codegen instanceof JavaCXFClientCodegen || microProfileXml)) {
                override.vendorExtensions.put("x-java-enum-value-getter", true);
            }
            requirements.computeIfAbsent(model, k -> new RequiredProperties()).overrides.add(override);
            if (property.isReadOnly && codegen instanceof JavaMicronautAbstractCodegen
                    && ((JavaMicronautAbstractCodegen) codegen).requiredPropertiesInConstructor) {
                // The optional ancestor has neither a constructor argument nor a setter.
                String method = requirements.computeIfAbsent(owner, k -> new RequiredProperties()).initializers
                        .computeIfAbsent(field.baseName, k -> uniqueName("assign" + field.nameInPascalCase, methodNames::add));
                override.vendorExtensions.put("x-java-readonly-initializer", method);
            }
        }
    }

    private static CodegenModel fieldOwner(CodegenModel model, String baseName) {
        for (CodegenModel owner = model; owner != null && rendersAsPojo(owner); owner = owner.parentModel) {
            CodegenProperty field = findProperty(owner.vars, baseName);
            if (field != null && !inheritsField(owner, field)) {
                return owner;
            }
        }
        return null;
    }

    private static boolean inheritsField(CodegenModel model, CodegenProperty property) {
        // Only the nearest declaration matters. An intermediate class can introduce
        // the property, change its contract, or just pass it on to its descendants.
        for (CodegenModel parent = model.parentModel; parent != null && rendersAsPojo(parent); parent = parent.parentModel) {
            CodegenProperty inherited = findProperty(parent.vars, property.baseName);
            if (inherited != null) {
                if (JavaAllOfProperties.inheritsField(property)) {
                    // The resolver checked the underlying contract independently of
                    // documentation, requiredness and model-specific discriminator defaults.
                    return Objects.equals(property.datatypeWithEnum, inherited.datatypeWithEnum);
                }
                // jsonSchema includes constraints and extensions, but requiredness
                // belongs to the enclosing schema and Java types can be remapped.
                return property.jsonSchema != null && property.jsonSchema.equals(inherited.jsonSchema)
                        && property.isReadOnly == inherited.isReadOnly
                        && sameContractExceptReadOnly(property, inherited)
                        && Objects.equals(property.datatypeWithEnum, inherited.datatypeWithEnum);
            }
        }
        return false;
    }

    private boolean referencesGenericModel(CodegenProperty property) {
        CodegenProperty type = property.mostInnerItems == null ? property : property.mostInnerItems;
        return wildcards.containsKey(type.dataType);
    }

    private static boolean sameContractExceptReadOnly(CodegenProperty property, CodegenProperty inherited) {
        return property.required == inherited.required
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

    private static boolean isFreeFormObject(CodegenProperty property) {
        return property.isFreeFormObject && !property.isAnyType && !property.isContainer
                && !property.isDiscriminator && "Object".equals(property.dataType);
    }

    private static boolean narrows(CodegenProperty property, CodegenProperty inherited, CodegenModel subtype) {
        if (inherited == null || subtype == null || property.isContainer != inherited.isContainer) {
            return false;
        }
        String bound = modelType(inherited);
        if (property.isContainer) {
            return bound != null && property.containerType.equals(inherited.containerType) && isSubtype(subtype, bound);
        }
        if (!sameContractExceptReadOnly(property, inherited)) {
            return false;
        }
        if (isFreeFormObject(inherited)) {
            // Only a concrete model can refine a free-form object here. A child may
            // introduce a setter, but cannot take away a public one from its parent.
            return property.isModel && rendersAsPojo(subtype) && !subtype.isAlias && !subtype.isArray && !subtype.isMap
                    && (inherited.isReadOnly || !property.isReadOnly);
        }
        return bound != null && property.isReadOnly == inherited.isReadOnly && isSubtype(subtype, bound);
    }

    static CodegenProperty findProperty(List<CodegenProperty> properties, String baseName) {
        for (CodegenProperty property : properties) {
            if (baseName.equals(property.baseName)) {
                return property;
            }
        }
        return null;
    }

    static boolean isSubtype(CodegenModel model, String bound) {
        for (CodegenModel type = model; type != null && type.parentModel != null && rendersAsPojo(type); type = type.parentModel) {
            if (bound.equals(type.parentModel.classname)) {
                return rendersAsPojo(type.parentModel);
            }
        }
        return false;
    }

    private void configureModel(CodegenModel model, Map<String, TypeParameter> own,
                                Map<String, TypeParameter> inherited, Set<String> inheritedFields,
                                List<CodegenProperty> fluentOverrides, Map<String, CodegenModel> models, boolean gson,
                                Map<String, Object> pojo, JavaEnumDiscriminator discriminator, RequiredProperties requirements) {
        // Scope the substitutions to the POJO template. Docs, validation and other
        // consumers of the schema still need the concrete properties and item names.
        Map<String, String> parameters = new LinkedHashMap<>();
        if (!own.isEmpty()) {
            StringJoiner declarations = new StringJoiner(", ", "<", ">");
            Set<String> used = new HashSet<>(model.imports);
            for (TypeParameter typeParameter : own.values()) {
                CodegenProperty property = typeParameter.property;
                String parameter = uniqueName("T" + property.nameInPascalCase, n -> !models.containsKey(n) && used.add(n));
                parameters.put(property.baseName, parameter);
                declarations.add(typeParameter.bound == null ? parameter
                        : parameter + " extends " + parameterize(typeParameter.bound));
            }
            pojo.put("typeParameters", declarations.toString());
            pojo.put("typeArguments", "<" + String.join(", ", parameters.values()) + ">");
            pojo.put("typeWildcards", unbounded(own.size()));
        }
        boolean boundedAdapter = gson && own.values().stream().anyMatch(TypeParameter::hasModelBound);
        if (boundedAdapter || (gson && discriminator != null)) {
            pojo.put("hasModelTypeParameter", boundedAdapter);
            pojo.put("gsonAdapter", discriminator == null ? "BoundedTypeAdapterFactory" : "DiscriminatorTypeAdapterFactory");
        }

        if (!inherited.isEmpty()) {
            StringJoiner arguments = new StringJoiner(", ", "<", ">");
            for (TypeParameter typeParameter : inherited.values()) {
                CodegenProperty bound = typeParameter.property;
                TypeParameter forwarded = own.get(bound.baseName);
                // An intermediate schema may repeat the free-form property with a
                // different description. It forwards the parameter and owns no field.
                if (typeParameter.bound == null && forwarded != null && forwarded.bound == null
                        && sameContractExceptReadOnly(forwarded.property, bound)) {
                    arguments.add(parameters.get(bound.baseName));
                    inheritedFields.add(bound.baseName);
                    continue;
                }
                CodegenProperty property = findProperty(model.allVars, bound.baseName);
                String argument = typeParameter.bound == null ? "Object" : typeParameter.bound;
                String type = modelType(property);
                if (type != null && (narrows(property, bound, models.get(type))
                        || (bound.isContainer && bound.containerType.equals(property.containerType) && argument.equals(type)))) {
                    argument = type;
                    inheritedFields.add(property.baseName);
                }
                arguments.add(parameters.getOrDefault(bound.baseName, parameterize(argument)));
            }
            pojo.put("parent", model.parent + arguments);
        }

        // Redeclarations initially excluded these properties from parentVars. Forward them
        // in parent constructor order and expose the inherited builder methods.
        if (discriminator != null || (model.parentModel != null && model.vars.stream().anyMatch(JavaAllOfProperties::inheritsField))) {
            List<CodegenProperty> parentVars = new ArrayList<>(model.parentModel.vars);
            parentVars.addAll(model.parentModel.parentVars);
            pojo.put("parentVars", parentVars);
        }

        List<CodegenProperty> fields = new ArrayList<>();
        List<CodegenProperty> overrides = new ArrayList<>();
        List<CodegenProperty> narrowed = new ArrayList<>();
        List<Map<String, Object>> assignments = new ArrayList<>();
        for (CodegenProperty property : model.vars) {
            if (discriminator != null && discriminator.property == property) {
                continue;
            }
            CodegenProperty typed = substitute(property, parameters);
            TypeParameter parameter;
            if (inheritedFields.contains(property.baseName)) {
                if (inherited.containsKey(property.baseName)) {
                    narrowed.add(typed);
                }
                if (property.isReadOnly) {
                    continue;
                }
                parameter = inherited.get(property.baseName);
                if (parameter == null || parameter.assignmentMethod == null) {
                    overrides.add(typed);
                }
            } else {
                fields.add(typed);
                parameter = own.get(property.baseName);
                if (requirements != null && requirements.initializers.containsKey(property.baseName)) {
                    assignments.add(Map.of("property", typed, "assignmentMethod", requirements.initializers.get(property.baseName)));
                }
            }
            // The declaring class supplies the protected method. Only writable
            // refinements supply public setters and fluent methods that call it.
            if (parameter != null && parameter.assignmentMethod != null) {
                assignments.add(Map.of("property", typed, "assignmentMethod", parameter.assignmentMethod));
            }
        }
        for (CodegenProperty property : fluentOverrides) {
            overrides.add(substitute(property, parameters));
        }
        pojo.put("vars", fields);
        pojo.put("hasVars", !fields.isEmpty());
        pojo.put("fluentOverrides", overrides);
        pojo.put("narrowedVars", narrowed);
        pojo.put("propertyAssignments", assignments);
        if (requirements != null) {
            pojo.put("requiredOverrides", requirements.overrides.stream()
                    .map(p -> substitute(p, parameters)).collect(Collectors.toList()));
        }
        pojo.put("requiredVars", model.requiredVars.stream()
                .map(p -> substitute(p, parameters)).collect(Collectors.toList()));
        pojo.put("readOnlyVars", model.readOnlyVars.stream()
                .map(p -> substitute(p, parameters)).collect(Collectors.toList()));
        pojo.put("readWriteVars", model.readWriteVars.stream()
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
            if (wildcards.containsKey(operation.returnBaseType)) {
                // Helidon SE builds its response signature separately from the erased class literal.
                operation.vendorExtensions.put("x-java-return-type-arguments", wildcards.get(operation.returnBaseType));
            }
            // Grouped request builders use separate copies of the operation parameters.
            operation.allParams.forEach(this::parameterizeArgument);
            operation.bodyParams.forEach(this::parameterizeArgument);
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
