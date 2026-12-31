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
import org.openapitools.codegen.CodegenModel;
import org.openapitools.codegen.DefaultCodegen;
import org.openapitools.codegen.model.ModelMap;
import org.openapitools.codegen.model.ModelsMap;
import org.openapitools.codegen.utils.ModelUtils;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Assemble explicit Java unions before DefaultCodegen connects the parent and child models. */
final class JavaAnyOfModels {
    private JavaAnyOfModels() {
    }

    static void prepare(OpenAPI api, JavaCompositionAnalyzer analyzer, DefaultCodegen config, Map<String, ModelsMap> models) {
        Map<String, Schema> schemas = ModelUtils.getSchemas(api);
        Set<String> names = new HashSet<>();
        schemas.keySet().forEach(name -> names.add(config.toModelName(name)));
        for (String name : new ArrayList<>(models.keySet())) {
            Schema<?> schema = schemas.get(name);
            if (!analyzer.isUnion(schema)) {
                continue;
            }
            CodegenModel union = models.get(name).getModels().get(0).getModel();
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
            Schema<?> view = analyzer.effectiveSchema(schema);
            if (schema != view) {
                String key = JavaModelInheritance.uniqueName(name + "Base",
                        candidate -> names.add(config.toModelName(candidate)));
                CodegenModel base = config.fromModel(name, view);
                base.classname = config.toModelName(key);
                base.name = key;
                base.classFilename = config.toModelFilename(key);
                base.classVarName = config.toVarName(key);
                // Keep schemaName for discriminator lookups on the original document.
                base.vendorExtensions.put("x-java-anyof-base", true);
                for (ModelsMap group : models.values()) {
                    CodegenModel child = group.getModels().get(0).getModel();
                    if (union.classname.equals(child.parent)) {
                        child.parent = base.classname;
                        child.allOf.remove(union.classname);
                        child.allOf.add(base.classname);
                    }
                }
                models.put(key, modelGroup(config, base));
            }
        }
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
        group.putAll(config.additionalProperties());
        return group;
    }
}
