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
import io.swagger.v3.oas.models.SpecVersion;
import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.openapitools.codegen.CliOption;
import org.openapitools.codegen.CodegenConfig;
import org.openapitools.codegen.CodegenConstants;
import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.CodegenProperty;
import org.openapitools.codegen.utils.ModelUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Java representation decisions for one document. DEFAULT leaves the library's representation alone. */
final class JavaCompositionAnalyzer {
    enum Representation {
        DEFAULT, DISCRIMINATED_INHERITANCE, WRAPPER, INTERFACE
    }

    static final String OPTION = "anyOfRepresentation";
    static final String REPRESENTATION = "x-java-anyof-representation";
    private static final String ONE_OF_REPRESENTATION = "x-java-oneof-representation";
    private final Logger LOGGER = LoggerFactory.getLogger(JavaCompositionAnalyzer.class);

    static CliOption cliOption() {
        return CliOption.newString(OPTION, "Select how the Java client represents anyOf schemas. "
                        + "Explicit interface and inheritance requests fall back to a wrapper for ineligible unions.", "auto")
                .addEnum("auto", "Keep the library default, including inheritance for discriminated anyOf parents.")
                .addEnum("wrapper", "Store one matching alternative in an AbstractOpenApiSchema wrapper.")
                .addEnum("interface", "Use an interface for generated objects distinguished by a discriminator or required fields.")
                .addEnum("inheritance", "Use a POJO when every alternative directly extends the discriminated parent via allOf.");
    }

    static String option(CodegenConfig config) {
        String value = String.valueOf(config.additionalProperties().getOrDefault(OPTION, "auto"));
        if (!List.of("auto", "inheritance", "interface", "wrapper").contains(value)) {
            throw new IllegalArgumentException("Invalid " + OPTION + " '" + value
                    + "'. Expected auto, inheritance, interface or wrapper.");
        }
        return value;
    }

    private final Map<Schema<?>, Representation> choices = new IdentityHashMap<>();
    private static final String SCHEMA_REF = "#/components/schemas/";
    private final Map<Schema<?>, Schema<?>> views;

    // Capture this before the inline resolver can give anonymous alternatives component names.
    static Set<String> namedUnions(OpenAPI api) {
        Set<String> names = new HashSet<>();
        ModelUtils.getSchemas(api).forEach((name, schema) -> {
            if (hasSingleUnion(schema) && schema.getDiscriminator() != null && namedAlternatives(schema)) {
                names.add(name);
            }
        });
        return Set.copyOf(names);
    }

    private static boolean hasSingleUnion(Schema<?> schema) {
        return ModelUtils.hasAnyOf(schema) != ModelUtils.hasOneOf(schema);
    }

    private static boolean namedAlternatives(Schema<?> schema) {
        return alternatives(schema).stream().allMatch(JavaCompositionAnalyzer::isComponentRef);
    }

    static List<Schema> alternatives(Schema<?> schema) {
        return ModelUtils.hasOneOf(schema) ? schema.getOneOf() : schema.getAnyOf();
    }

    private static boolean isComponentRef(Schema<?> branch) {
        String ref = branch == null ? null : branch.get$ref();
        return ref != null && ref.startsWith(SCHEMA_REF) && ref.indexOf('/', SCHEMA_REF.length()) < 0;
    }

    JavaCompositionAnalyzer(OpenAPI api, Set<String> namedUnions) {
        this(api, namedUnions, "auto", Collections.emptySet());
    }

    JavaCompositionAnalyzer(OpenAPI api, Set<String> namedUnions, String mode, Set<String> external) {
        this(api, namedUnions, mode, external, false);
    }

    JavaCompositionAnalyzer(OpenAPI api, Set<String> namedUnions, String mode, Set<String> external, boolean oneOfInterfaces) {
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        // Distinct components can be structurally equal. Only the referenced parent owns the fields.
        Map<Schema<?>, Schema<?>> projections = new IdentityHashMap<>();
        for (String name : mode.equals("auto") ? namedUnions : schemas.keySet()) {
            Schema<?> parent = schemas.get(name);
            boolean oneOf = ModelUtils.hasOneOf(parent);
            if (!hasSingleUnion(parent) || ((oneOf || !"auto".equals(mode)) && external.contains(name))) {
                continue;
            }
            boolean hierarchy = namedUnions.contains(name) && isDiscriminatedParent(name, parent, schemas, external);
            if (oneOf && !hierarchy) {
                continue;
            }
            if (hierarchy) {
                projections.put(parent, objectView(parent, SpecVersion.V31.equals(api.getSpecVersion())));
            }
            Representation choice = Representation.DEFAULT;
            if (oneOf) {
                choice = oneOfInterfaces ? Representation.INTERFACE : Representation.DISCRIMINATED_INHERITANCE;
            } else if (mode.equals("auto")) {
                if (hierarchy) {
                    choice = Representation.DISCRIMINATED_INHERITANCE;
                }
            } else if (mode.equals("inheritance") && hierarchy && generatedObjects(parent, schemas, external)) {
                choice = Representation.DISCRIMINATED_INHERITANCE;
            } else if (mode.equals("interface") && generatedObjects(parent, schemas, external)
                    && (parent.getDiscriminator() != null || distinguishable(parent, schemas))) {
                choice = Representation.INTERFACE;
            } else {
                choice = Representation.WRAPPER;
                if (!mode.equals("wrapper")) {
                    LOGGER.info("Schema {}: {}={} falls back to wrapper because {}", name, OPTION, mode,
                            mode.equals("inheritance") ? "there is no direct discriminated allOf hierarchy"
                                    : "alternatives must be generated objects with a discriminator or distinct required fields");
                }
            }
            choices.put(parent, choice);
        }
        views = Collections.unmodifiableMap(projections);
    }

    // Decide after type mapping. Even a scalar schema may be
    // represented by an external type with its own JSON binding.
    static void selectPrimitiveOneOf(CodegenConfig config, CodegenModel model, Schema<?> union, Map<String, Schema> schemas) {
        if (!ModelUtils.hasOneOf(union) || model.isEnum || model.hasVars || model.discriminator != null
                || Boolean.TRUE.equals(model.vendorExtensions.get(CodegenConstants.X_IS_ONE_OF_INTERFACE))
                || mapped(config, model.name) || model.getComposedSchemas() == null
                || !plainSchema(union) || ModelUtils.getType(union) != null
                || union.getMinimum() != null || union.getMaximum() != null) {
            return;
        }
        List<CodegenProperty> variants = model.getComposedSchemas().getOneOf();
        if (variants == null || variants.size() != union.getOneOf().size()) {
            return;
        }
        int nullableBranches = 0;
        for (int i = 0; i < variants.size(); i++) {
            Schema<?> branch = union.getOneOf().get(i);
            if (branch.get$ref() != null) {
                String name = ModelUtils.getSimpleRef(branch.get$ref());
                if (!isComponentRef(branch) || mapped(config, name)) {
                    return;
                }
                branch = schemas.get(name);
            }
            if (branch == null || ModelUtils.hasOneOf(branch) || !plainSchema(branch)
                    || !supportsScalar(branch, variants.get(i).dataType)) {
                return;
            }
            if (ModelUtils.isNullable(branch)) {
                nullableBranches++;
            }
        }
        // Keep the generator's union-level nullable convention and count explicit null matches.
        model.isNullable = nullableBranches == 1 || (nullableBranches == 0 && model.isNullable);
        model.vendorExtensions.put(ONE_OF_REPRESENTATION, "wrapper");
    }

    static boolean selectedWrapper(CodegenModel model) {
        return "wrapper".equals(model.vendorExtensions.get(ONE_OF_REPRESENTATION))
                || "wrapper".equals(model.vendorExtensions.get(REPRESENTATION));
    }

    private static boolean mapped(CodegenConfig config, String name) {
        return config.schemaMapping().containsKey(name) || config.importMapping().containsKey(name);
    }

    private static boolean plainSchema(Schema<?> schema) {
        // A shape test alone cannot establish oneOf cardinality with additional constraints.
        return schema.get$ref() == null && (schema.getTypes() == null || schema.getTypes().size() <= 1)
                && !ModelUtils.hasAnyOf(schema) && !ModelUtils.hasAllOf(schema)
                && !ModelUtils.hasProperties(schema) && schema.getDiscriminator() == null
                && schema.getEnum() == null && schema.getConst() == null && schema.getNot() == null
                && schema.getPattern() == null && schema.getMinLength() == null && schema.getMaxLength() == null
                && schema.getMultipleOf() == null && schema.getExclusiveMinimumValue() == null
                && schema.getExclusiveMaximumValue() == null;
    }

    private static boolean supportsScalar(Schema<?> schema, String type) {
        String kind = ModelUtils.getType(schema);
        String format = schema.getFormat();
        if ("string".equals(kind)) {
            return format == null && "String".equals(type);
        }
        if ("boolean".equals(kind)) {
            return "Boolean".equals(type);
        }
        if ("integer".equals(kind)) {
            return "Integer".equals(type) || "Long".equals(type);
        }
        return "number".equals(kind) && ("Float".equals(type) || "Double".equals(type) || "BigDecimal".equals(type));
    }

    private static boolean generatedObjects(Schema<?> union, Map<String, Schema> schemas, Set<String> external) {
        for (Schema<?> branch : union.getAnyOf()) {
            if (!isComponentRef(branch)) {
                return false;
            }
            String name = ModelUtils.getSimpleRef(branch.get$ref());
            Schema<?> schema = schemas.get(name);
            if (schema == null || external.contains(name) || schema.get$ref() != null || schema.getEnum() != null
                    || ModelUtils.hasAnyOf(schema) || ModelUtils.hasOneOf(schema)
                    || !(ModelUtils.hasProperties(schema) || ModelUtils.hasAllOf(schema))) {
                return false;
            }
        }
        return true;
    }

    private static boolean distinguishable(Schema<?> union, Map<String, Schema> schemas) {
        Map<String, Set<String>> signatures = new LinkedHashMap<>();
        for (Schema<?> branch : union.getAnyOf()) {
            String name = ModelUtils.getSimpleRef(branch.get$ref());
            Set<String> keys = new HashSet<>();
            collectRequired(branch, schemas, keys, new HashSet<>());
            for (Set<String> other : signatures.values()) {
                if (keys.containsAll(other) || other.containsAll(keys)) {
                    return false;
                }
            }
            signatures.put(name, keys);
        }
        return true;
    }

    static void collectRequired(Schema<?> schema, Map<String, Schema> schemas, Set<String> keys, Set<String> seen) {
        if (schema == null) {
            return;
        }
        if (schema.get$ref() != null && seen.add(schema.get$ref())) {
            collectRequired(schemas.get(ModelUtils.getSimpleRef(schema.get$ref())), schemas, keys, seen);
        }
        if (schema.getRequired() != null) {
            keys.addAll(schema.getRequired());
        }
        if (schema.getAllOf() != null) {
            schema.getAllOf().forEach(member -> collectRequired(member, schemas, keys, seen));
        }
    }

    private static boolean isDiscriminatedParent(String name, Schema<?> parent, Map<String, Schema> schemas,
                                                  Set<String> external) {
        if (ModelUtils.hasAllOf(parent)
                || parent.getDiscriminator() == null || !ModelUtils.hasProperties(parent)) {
            return false;
        }
        String discriminator = parent.getDiscriminator().getPropertyName();
        if (discriminator == null || discriminator.isBlank() || !parent.getProperties().containsKey(discriminator)) {
            return false;
        }
        String type = ModelUtils.getType(parent);
        if (type != null && !"object".equals(type)) {
            return false;
        }
        for (Schema<?> branch : alternatives(parent)) {
            if (!isComponentRef(branch)) {
                return false;
            }
            String target = ModelUtils.getSimpleRef(branch.get$ref());
            if (ModelUtils.hasOneOf(parent) && external.contains(target)) {
                return false;
            }
            Schema<?> child = schemas.get(target);
            // Follow only the direct allOf edge. Reuse the same superclass selection as fromModel.
            if (child == null || !ModelUtils.hasAllOf(child) || !name.equals(ModelUtils.getParentName(child, schemas))) {
                return false;
            }
        }
        return true;
    }

    private static Schema<?> objectView(Schema<?> parent, boolean openapi31) {
        Schema<?> view = ModelUtils.cloneSchema(parent, openapi31);
        view.setAnyOf(null);
        view.setOneOf(null);
        // In OAS 3.0 even an empty ComposedSchema triggers composition processing. Read
        // the remaining schema as an ordinary object so its own properties stay intact.
        return view instanceof ComposedSchema ? ModelUtils.cloneSchema(view, openapi31) : view;
    }

    Representation representation(Schema<?> schema) {
        return choices.getOrDefault(schema, Representation.DEFAULT);
    }

    boolean isUnion(Schema<?> schema) {
        return representation(schema) == Representation.WRAPPER || representation(schema) == Representation.INTERFACE;
    }

    void mark(CodegenModel model, Schema<?> schema) {
        if (ModelUtils.hasOneOf(schema) && views.containsKey(schema)) {
            model.vendorExtensions.put(ONE_OF_REPRESENTATION, isUnion(schema) ? "interface" : "inheritance");
        } else if (isUnion(schema)) {
            model.vendorExtensions.put(REPRESENTATION, representation(schema).name().toLowerCase(Locale.ROOT));
        }
    }

    Schema<?> effectiveSchema(Schema<?> schema) {
        return views.getOrDefault(schema, schema);
    }
}
