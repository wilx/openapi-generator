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
import org.openapitools.codegen.utils.ModelUtils;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** Java representation decisions for one document. DEFAULT leaves the library's representation alone. */
final class JavaCompositionAnalyzer {
    enum Representation {
        DEFAULT, DISCRIMINATED_INHERITANCE
    }

    private static final String SCHEMA_REF = "#/components/schemas/";
    private final Map<Schema<?>, Schema<?>> views;

    // Capture this before the inline resolver can give anonymous alternatives component names.
    static Set<String> namedUnions(OpenAPI api) {
        Set<String> names = new HashSet<>();
        ModelUtils.getSchemas(api).forEach((name, schema) -> {
            if (ModelUtils.hasAnyOf(schema) && schema.getDiscriminator() != null && namedAlternatives(schema)) {
                names.add(name);
            }
        });
        return Set.copyOf(names);
    }

    private static boolean namedAlternatives(Schema<?> schema) {
        return schema.getAnyOf().stream().allMatch(JavaCompositionAnalyzer::isComponentRef);
    }

    private static boolean isComponentRef(Schema<?> branch) {
        String ref = branch == null ? null : branch.get$ref();
        return ref != null && ref.startsWith(SCHEMA_REF) && ref.indexOf('/', SCHEMA_REF.length()) < 0;
    }

    JavaCompositionAnalyzer(OpenAPI api, Set<String> namedUnions) {
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        // Distinct components can be structurally equal. Only the referenced parent owns the fields.
        Map<Schema<?>, Schema<?>> projections = new IdentityHashMap<>();
        for (String name : namedUnions) {
            Schema<?> parent = schemas.get(name);
            if (isDiscriminatedParent(name, parent, schemas)) {
                projections.put(parent, objectView(parent, SpecVersion.V31.equals(api.getSpecVersion())));
            }
        }
        views = Collections.unmodifiableMap(projections);
    }

    private static boolean isDiscriminatedParent(String name, Schema<?> parent, Map<String, Schema> schemas) {
        if (!ModelUtils.hasAnyOf(parent) || ModelUtils.hasAllOf(parent) || ModelUtils.hasOneOf(parent)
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
        for (Schema<?> branch : parent.getAnyOf()) {
            if (!isComponentRef(branch)) {
                return false;
            }
            Schema<?> child = schemas.get(ModelUtils.getSimpleRef(branch.get$ref()));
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
        // In OAS 3.0 even an empty ComposedSchema triggers composition processing. Read
        // the remaining schema as an ordinary object so its own properties stay intact.
        return view instanceof ComposedSchema ? ModelUtils.cloneSchema(view, openapi31) : view;
    }

    Representation representation(Schema<?> schema) {
        return views.containsKey(schema) ? Representation.DISCRIMINATED_INHERITANCE : Representation.DEFAULT;
    }

    Schema<?> effectiveSchema(Schema<?> schema) {
        return views.getOrDefault(schema, schema);
    }
}
