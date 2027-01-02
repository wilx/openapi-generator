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

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import org.openapitools.codegen.CodegenConstants;
import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.CodegenProperty;
import org.openapitools.codegen.DefaultCodegen;
import org.openapitools.codegen.SupportingFile;
import org.openapitools.codegen.model.ModelMap;
import org.openapitools.codegen.model.ModelsMap;
import org.openapitools.codegen.utils.ModelUtils;

import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Assemble Java unions and supply their shared wrapper and binding templates. */
final class JavaAnyOfModels {
    private JavaAnyOfModels() {
    }

    static void prepare(OpenAPI api, JavaCompositionAnalyzer analyzer, DefaultCodegen config,
                        Map<String, ModelsMap> models, boolean explicitAnyOf) {
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        Set<String> names = new HashSet<>();
        schemas.keySet().forEach(name -> names.add(config.toModelName(name)));
        for (String name : new ArrayList<>(models.keySet())) {
            Schema<?> schema = schemas.get(name);
            boolean oneOf = ModelUtils.hasOneOf(schema);
            JavaCompositionAnalyzer.Representation representation = analyzer.representation(schema);
            if (representation == JavaCompositionAnalyzer.Representation.DEFAULT || (!oneOf && !explicitAnyOf)) {
                continue;
            }
            CodegenModel union = models.get(name).getModels().get(0).getModel();
            if (oneOf) {
                union.vendorExtensions.put("x-java-circular-oneof", true);
                JavaDiscriminatorValues.selectOneOfMappings(union, schema, schemas, config);
                if (config instanceof JavaMicronautClientCodegen && config.additionalProperties().containsKey("jackson")) {
                    // Plain Jackson needs explicit names for Micronaut's required-argument constructors.
                    for (Schema<?> branch : schema.getOneOf()) {
                        ModelsMap child = models.get(ModelUtils.getSimpleRef(branch.get$ref()));
                        if (child != null && !child.getModels().get(0).getModel().requiredVars.isEmpty()) {
                            child.put("javaOneOfCreator", true);
                        }
                    }
                }
            }
            if (representation == JavaCompositionAnalyzer.Representation.DISCRIMINATED_INHERITANCE) {
                configureInheritance(config, models.get(name), schema, schemas);
                continue;
            }
            // The public union has no flattened fields. Keep its ordered composedSchemas
            // and discriminator metadata for the wrapper adapters and generated docs.
            union.vars.clear();
            union.allVars.clear();
            union.optionalVars.clear();
            union.requiredVars.clear();
            union.nonNullableVars.clear();
            union.readOnlyVars.clear();
            union.readWriteVars.clear();
            union.mandatory.clear();
            union.allMandatory.clear();
            union.hasVars = union.hasOptional = union.hasRequired = union.hasEnums = false;
            union.emptyVars = true;
            boolean useInterface = representation == JavaCompositionAnalyzer.Representation.INTERFACE;
            if (useInterface) {
                if (oneOf) {
                    union.vendorExtensions.put(CodegenConstants.X_IS_ONE_OF_INTERFACE, true);
                }
                union.vendorExtensions.put("x-java-anyof-interface", true);
            } else {
                configureWrapper(config, models.get(name), union, schema, schemas);
            }
            List<CodegenModel> implementors = new ArrayList<>();
            Schema<?> view = analyzer.effectiveSchema(schema);
            if (schema != view) {
                String key = JavaModelInheritance.uniqueName(name + "Base",
                        candidate -> names.add(config.toModelName(candidate)));
                implementors.add(createBase(config, models, union, name, key, view, oneOf));
            } else if (useInterface) {
                for (Schema<?> branch : schema.getAnyOf()) {
                    ModelsMap group = models.get(ModelUtils.getSimpleRef(branch.get$ref()));
                    if (group != null) {
                        implementors.add(group.getModels().get(0).getModel());
                    }
                }
            }
            if (useInterface) {
                configureInterface(config, models.get(name), union, schema, schemas, implementors);
            }
        }
    }

    private static CodegenModel createBase(DefaultCodegen config, Map<String, ModelsMap> models, CodegenModel union,
                                            String name, String key, Schema<?> view, boolean oneOf) {
        CodegenModel base = config.fromModel(name, view);
        base.classname = config.toModelName(key);
        base.name = key;
        base.classFilename = config.toModelFilename(key);
        base.classVarName = config.toVarName(key);
        // Keep schemaName for discriminator lookups on the original document.
        base.vendorExtensions.put("x-java-anyof-base", true);
        base.vendorExtensions.put("x-java-anyof-hierarchy", true);
        base.vendorExtensions.put("x-abstract", true);
        if (oneOf) {
            base.discriminator.setMappedModels(new LinkedHashSet<>(union.discriminator.getMappedModels()));
        }
        ModelsMap baseGroup = modelGroup(config, base);
        boolean jacksonInterface = oneOf && config.additionalProperties().containsKey("jackson");
        boolean sealed = jacksonInterface && config instanceof JavaClientCodegen
                && ((JavaClientCodegen) config).useSealedOneOfInterfaces
                && Set.of(JavaClientCodegen.RESTCLIENT, JavaClientCodegen.WEBCLIENT, JavaClientCodegen.MICROPROFILE)
                .contains(config.getLibrary());
        if (sealed) {
            union.vendorExtensions.put("x-java-sealed-base", base.classname);
            baseGroup.put("javaSealedBase", true);
        }
        if (jacksonInterface) {
            useStoredDiscriminator(baseGroup);
        }
        for (ModelsMap group : models.values()) {
            CodegenModel child = group.getModels().get(0).getModel();
            if (union.classname.equals(child.parent)) {
                child.parent = base.classname;
                child.allOf.remove(union.classname);
                child.allOf.add(base.classname);
                if (jacksonInterface) {
                    useStoredDiscriminator(group);
                }
                if (sealed) {
                    group.put("javaSealedChild", true);
                }
            }
        }
        models.put(key, baseGroup);
        return base;
    }

    private static void useStoredDiscriminator(ModelsMap group) {
        // The interface uses EXISTING_PROPERTY, including when nested in a POJO.
        group.put("disableDiscriminatorJsonIgnoreProperties", true);
        group.put("sharedDiscriminator", true);
    }

    private static void configureInheritance(DefaultCodegen config, ModelsMap group, Schema<?> schema,
                                             Map<String, Schema> schemas) {
        CodegenModel parent = group.getModels().get(0).getModel();
        parent.vendorExtensions.put("x-java-anyof-hierarchy", true);
        if (ModelUtils.hasOneOf(schema)) {
            // The parent is not an alternative. A concrete class would implicitly accept
            // its own name as a discriminator in Jackson and MicroProfile JSON-B.
            parent.vendorExtensions.put("x-java-anyof-base", true);
            parent.vendorExtensions.put("x-abstract", true);
        }
        boolean microProfileJsonb = ModelUtils.hasOneOf(schema) && JavaClientCodegen.MICROPROFILE.equals(config.getLibrary())
                && config.additionalProperties().containsKey("jsonb") && !config.additionalProperties().containsKey("jsonbPolymorphism");
        if ((usesGson(config) && !Set.of("okhttp-gson", "okhttp").contains(config.getLibrary()))
                || config.additionalProperties().containsKey("micronaut_serde_jackson")
                || config instanceof JavaHelidonClientCodegen || config instanceof JavaCXFClientCodegen
                || microProfileJsonb) {
            // These clients normally bind the requested parent without consulting the discriminator.
            List<CodegenProperty> alternatives = hierarchyAlternatives(config, schema);
            group.put("javaAnyOfSerdeBase", config.additionalProperties().containsKey("micronaut_serde_jackson"));
            group.put("javaAnyOfDispatch", metadata(config, parent, schema, schemas, alternatives));
        }
    }

    private static List<CodegenProperty> hierarchyAlternatives(DefaultCodegen config, Schema<?> schema) {
        String keyword = ModelUtils.hasOneOf(schema) ? "oneOf" : "anyOf";
        return JavaCompositionAnalyzer.alternatives(schema).stream()
                .map(branch -> config.fromProperty(keyword, branch, false)).collect(Collectors.toList());
    }

    private static void configureInterface(DefaultCodegen config, ModelsMap group, CodegenModel union,
                                           Schema<?> schema, Map<String, Schema> schemas, List<CodegenModel> implementors) {
        Map<String, Object> metadata = metadata(config, union, schema, schemas, ModelUtils.hasOneOf(schema)
                ? hierarchyAlternatives(config, schema) : union.getComposedSchemas().getAnyOf());
        if (ModelUtils.hasOneOf(schema) && Boolean.TRUE.equals(metadata.get("jacksonUnion"))) {
            // Jackson needs type information on the declared interface for nested fields.
            metadata.put("jacksonDispatch", true);
            metadata.put("jacksonUnion", false);
        }
        if (ModelUtils.hasOneOf(schema) && Boolean.TRUE.equals(config.additionalProperties().get("jsonbPolymorphism"))) {
            // MicroProfile resolves the base deserializer name after linking the hierarchy.
            metadata.put("jsonbBase", implementors.get(0));
        }
        metadata.put("sealedBase", union.vendorExtensions.get("x-java-sealed-base"));
        Set<String> getters = new LinkedHashSet<>();
        metadata.put("interfaceUnion", true);
        for (CodegenModel model : implementors) {
            if (Boolean.TRUE.equals(metadata.get("jacksonUnion"))) {
                // Jackson inherits @JsonDeserialize from interfaces. Reset it on the concrete
                // type so the selected alternative can be bound without re-entering the union.
                model.vendorExtensions.put("x-java-anyof-jackson", metadata.get("jacksonRoot"));
            }
            String key = config instanceof AndroidClientCodegen ? "x-java-anyof-interfaces" : "x-implements";
            Object existing = model.vendorExtensions.get(key);
            Set<String> interfaces = new LinkedHashSet<>();
            if (existing instanceof List<?>) {
                ((List<?>) existing).forEach(name -> interfaces.add(name.toString()));
            }
            interfaces.add(union.classname);
            model.vendorExtensions.put(key, new ArrayList<>(interfaces));
            if (union.discriminator != null) {
                CodegenProperty property = JavaModelInheritance.findProperty(model.allVars,
                        union.discriminator.getPropertyBaseName());
                if (property == null || property.isContainer) {
                    getters.add(null);
                    continue;
                }
                String type = property.datatypeWithEnum;
                if (property.isEnum && !property.isEnumRef) {
                    type = JavaModelInheritance.enumGetterUsesWireType(config)
                            ? property.dataType : model.classname + "." + type;
                }
                getters.add(type + " " + property.getter + "()");
            }
        }
        if (getters.size() == 1) {
            metadata.put("discriminatorGetter", getters.iterator().next());
        }
        group.put("javaAnyOf", metadata);
    }

    static void preparePrimitiveOneOf(OpenAPI api, DefaultCodegen config, Map<String, ModelsMap> models) {
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        Set<String> nonNullable = new HashSet<>();
        models.forEach((name, group) -> {
            Schema<?> schema = schemas.get(name);
            if (!ModelUtils.hasOneOf(schema)) {
                return;
            }
            CodegenModel model = group.getModels().get(0).getModel();
            JavaCompositionAnalyzer.selectPrimitiveOneOf(config, model, schema, schemas);
            if (JavaCompositionAnalyzer.selectedWrapper(model)) {
                configureWrapper(config, group, model, schema, schemas);
                if (!model.isNullable) {
                    nonNullable.add(model.classname);
                }
            }
        });
        if (nonNullable.isEmpty()) {
            return;
        }
        // Jackson's default inclusion would write an absent optional value as a
        // null token that the very same wrapper must reject when reading it back.
        for (ModelsMap group : models.values()) {
            for (ModelMap item : group.getModels()) {
                omitAbsentWrappers(item.getModel(), nonNullable);
            }
        }
    }

    private static void omitAbsentWrappers(CodegenModel owner, Set<String> nonNullable) {
        for (int i = 0; i < owner.vars.size(); i++) {
            CodegenProperty property = owner.vars.get(i);
            if (!property.required && !property.isNullable && nonNullable.contains(property.datatypeWithEnum)) {
                // A cached property can be shared with another owner.
                CodegenProperty local = property.clone();
                local.vendorExtensions.put("x-java-omit-null", true);
                owner.vars.set(i, local);
            }
        }
    }

    private static void configureWrapper(DefaultCodegen config, ModelsMap group, CodegenModel union,
                                       Schema<?> schema, Map<String, Schema> schemas) {
        String library = config.getLibrary();
        if ("java".equals(config.getName()) && Set.of("native", "jersey2", "jersey3", "okhttp", "okhttp-gson").contains(library)) {
            // Keep the existing public API. Check shape before Jackson can coerce
            // a number to a string. Properties may be shared with unrelated models.
            List<CodegenProperty> alternatives = new ArrayList<>();
            for (CodegenProperty original : union.getComposedSchemas().getAnyOf()) {
                CodegenProperty property = original.clone();
                Schema<?> branch = schema.getAnyOf().get(alternatives.size());
                property.vendorExtensions.put("x-java-anyof-match", match(config, property, branch, schemas));
                alternatives.add(property);
            }
            union.getComposedSchemas().setAnyOf(alternatives);
            if (usesGson(config) && alternatives.stream().anyMatch(property -> property.isContainer)) {
                // Capture the complete generic type, including map values and alternatives
                // with identical erasures. The existing factory remains the registration API.
                Map<String, Object> metadata = metadata(config, union, schema, schemas, alternatives);
                metadata.put("wrapperUnion", true);
                metadata.put("gsonSerializer", true);
                group.put("javaAnyOfContainer", metadata);
            }
            group.put("useOneOfDiscriminatorLookup", true);
            return;
        }
        if (config.supportingFiles().stream().noneMatch(f -> f.getDestinationFilename().equals("AbstractOpenApiSchema.java"))) {
            String folder = Paths.get(config.outputFolder()).toAbsolutePath()
                    .relativize(Paths.get(config.modelFileFolder()).toAbsolutePath()).toString();
            config.supportingFiles().add(new SupportingFile("java/anyof_base.mustache", folder, "AbstractOpenApiSchema.java"));
        }
        List<CodegenProperty> variants = ModelUtils.hasOneOf(schema)
                ? union.getComposedSchemas().getOneOf() : union.getComposedSchemas().getAnyOf();
        Map<String, Object> metadata = metadata(config, union, schema, schemas, variants);
        metadata.put("wrapperUnion", true);
        metadata.put("gsonSerializer", true);
        metadata.put("jsonbSerializer", true);
        group.put("javaAnyOf", metadata);
    }

    private static boolean usesGson(DefaultCodegen config) {
        return config instanceof AndroidClientCodegen || config.additionalProperties().containsKey("gson")
                || Boolean.TRUE.equals(config.additionalProperties().get("isGson"));
    }

    private static Map<String, Object> metadata(DefaultCodegen config, CodegenModel union, Schema<?> schema,
                                                Map<String, Schema> schemas, List<CodegenProperty> properties) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        boolean oneOf = ModelUtils.hasOneOf(schema);
        metadata.put("schemaType", oneOf ? "oneOf" : "anyOf");
        boolean circular = oneOf && schema.getDiscriminator() != null;
        metadata.put("circularOneOf", circular);
        metadata.put("scalarOneOf", oneOf && !circular);
        List<Schema> branches = JavaCompositionAnalyzer.alternatives(schema);
        metadata.put("nullableUnion", union.isNullable);
        boolean gson = usesGson(config);
        metadata.put("gsonUnion", gson);
        metadata.put("gsonSerializer", circular);
        metadata.put("okHttpGson", gson && Set.of("okhttp-gson", "okhttp").contains(config.getLibrary()));
        boolean jsonb = config.additionalProperties().containsKey("jsonb")
                || Boolean.TRUE.equals(config.additionalProperties().get("isJsonb"));
        boolean serde = config.additionalProperties().containsKey("micronaut_serde_jackson");
        metadata.put("jsonbUnion", jsonb);
        boolean helidon3Se = config instanceof JavaHelidonClientCodegen
                && JavaHelidonCommonCodegen.HELIDON_SE.equals(config.getLibrary())
                && Boolean.TRUE.equals(config.additionalProperties().get(JavaHelidonCommonCodegen.V3_STYLE));
        boolean javaxMicroProfile = circular && JavaClientCodegen.MICROPROFILE.equals(config.getLibrary())
                && "javax".equals(config.additionalProperties().get("rootJavaEEPackage"));
        metadata.put("replayWithJsonb", jsonb && (helidon3Se || javaxMicroProfile));
        if (jsonb && "okhttp".equals(config.getLibrary())) {
            metadata.put("rootJavaEEPackage", "jakarta");
            metadata.put("okHttpJsonb", true);
            metadata.put("jsonbSerializer", true);
        }
        metadata.put("serdeUnion", serde);
        metadata.put("jacksonUnion", !gson && !jsonb && !serde);
        metadata.put("jacksonRoot", config.additionalProperties().getOrDefault("jacksonPackage", "com.fasterxml.jackson"));
        List<Map<String, Object>> alternatives = new ArrayList<>();
        List<Map<String, Object>> bindings = new ArrayList<>();
        Set<String> constructors = new HashSet<>();
        Set<String> getters = new HashSet<>();
        for (int i = 0; i < properties.size(); i++) {
            CodegenProperty property = properties.get(i);
            String type = property.dataType;
            String raw = type.contains("<") ? type.substring(0, type.indexOf('<')) : type;
            Schema<?> branch = branches.get(i);
            Map<String, Object> item = match(config, property, branch, schemas);
            if (oneOf && item.containsKey("number")) {
                metadata.put("numericUnion", true);
                Schema<?> scalar = branch.get$ref() == null ? branch : schemas.get(ModelUtils.getSimpleRef(branch.get$ref()));
                item.put("integer", "integer".equals(ModelUtils.getType(scalar)));
                item.put("minimum", scalar.getMinimum());
                item.put("maximum", scalar.getMaximum());
                item.put("exclusiveMinimum", Boolean.TRUE.equals(scalar.getExclusiveMinimum()));
                item.put("exclusiveMaximum", Boolean.TRUE.equals(scalar.getExclusiveMaximum()));
                metadata.put("has" + type, true);
            }
            item.put("type", type);
            item.put("raw", raw);
            item.put("constructor", constructors.add(raw));
            String getter = "get" + type.replaceAll("[^a-zA-Z0-9_$]", "");
            if (getters.add(getter)) {
                item.put("accessor", getter);
            }
            item.put("queryModel", property.isModel && !property.isContainer);
            if (union.discriminator != null && union.discriminator.getMappedModels() != null) {
                metadata.put("discriminatorKey", config.escapeText(union.discriminator.getPropertyBaseName()));
                union.discriminator.getMappedModels().stream().filter(m -> raw.equals(m.getModelName())).forEach(mapping -> {
                    Map<String, Object> mapped = new LinkedHashMap<>(item);
                    mapped.put("mappedTag", config.escapeText(mapping.getMappingName()));
                    bindings.add(mapped);
                });
            }
            alternatives.add(item);
        }
        // An anyOf can try another shape. A discriminated oneOf must resolve to
        // a single declared child, even if several siblings accept the same fields.
        if (!circular) {
            bindings.addAll(alternatives);
        }
        metadata.put("alternatives", alternatives);
        metadata.put("bindings", bindings);
        return metadata;
    }

    private static Map<String, Object> match(DefaultCodegen config, CodegenProperty property,
                                             Schema<?> branch, Map<String, Schema> schemas) {
        Map<String, Object> match = new LinkedHashMap<>();
        match.put(shape(property), true);
        Set<String> required = new LinkedHashSet<>();
        JavaCompositionAnalyzer.collectRequired(branch, schemas, required, new HashSet<>());
        match.put("requiredKeys", required.stream().map(config::escapeText).collect(Collectors.toList()));
        return match;
    }

    private static String shape(CodegenProperty property) {
        if (property.isArray) {
            return "array";
        }
        if (property.isBoolean) {
            return "bool";
        }
        if (property.isNumeric || property.isInteger || property.isLong || property.isNumber) {
            return "number";
        }
        if (property.isString || property.isDate || property.isDateTime || property.isUuid) {
            return "string";
        }
        return property.isAnyType ? "any" : "object";
    }

    private static ModelsMap modelGroup(DefaultCodegen config, CodegenModel base) {
        ModelsMap group = new ModelsMap();
        ModelMap model = new ModelMap();
        model.setModel(base);
        model.put("importPath", config.toModelImport(base.classname));
        group.setModels(new ArrayList<>(List.of(model)));
        group.put("package", config.modelPackage());
        List<Map<String, String>> imports = new ArrayList<>();
        for (String name : base.imports) {
            String type = config.importMapping().getOrDefault(name, config.toModelImport(name));
            if (type != null && !config.defaultIncludes().contains(type)) {
                imports.add(Map.of("import", type));
            }
        }
        group.setImports(imports);
        config.postProcessModels(group);
        group.put("classname", base.classname);
        group.put("javaAnyOfSerdeBase", config.additionalProperties().containsKey("micronaut_serde_jackson"));
        group.putAll(config.additionalProperties());
        return group;
    }
}
