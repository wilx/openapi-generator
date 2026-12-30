/*
 * Copyright 2026 OpenAPI-Generator Contributors (https://openapi-generator.tech)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.openapitools.codegen.java;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.openapitools.codegen.java.JavaClientModelTestSupport.*;
import static org.openapitools.codegen.languages.JavaClientCodegen.OKHTTP;
import static org.openapitools.codegen.languages.JavaClientCodegen.OKHTTP_GSON;
import static org.testng.Assert.*;

public class JavaOkHttpGsonIdentifierTest {
    private static final String MODEL_PACKAGE = "org.openapitools.client.model.";
    private static final String NAMED = "        - $ref: '#/components/schemas/MapStringObject'\n";
    private static final String MAP = "        - type: object\n          additionalProperties: true\n";

    @DataProvider
    public Object[][] compositions() {
        return new Object[][]{{OKHTTP_GSON, "oneOf"}, {OKHTTP, "oneOf"}, {OKHTTP_GSON, "anyOf"}, {OKHTTP, "anyOf"}};
    }

    private static String spec(Path directory, String keyword, boolean reverse) throws IOException {
        // Union, Plain and Numbered can share the cached property for the map at index 1.
        List<String> schemas = new ArrayList<>(List.of(
                "    MapStringObject:\n      type: object\n      required: [name]\n      properties:\n        name: {type: string}\n",
                "    MapStringObject2:\n      type: object\n      required: [code]\n      properties:\n        code: {type: string}\n",
                "    Union:\n      " + keyword + ":\n" + NAMED + MAP,
                "    MapFirst:\n      " + keyword + ":\n" + MAP + NAMED,
                "    Plain:\n      " + keyword + ":\n        - type: string\n" + MAP,
                "    Numbered:\n      " + keyword + ":\n" + NAMED + MAP
                        + "        - $ref: '#/components/schemas/MapStringObject2'\n"));
        if (reverse) {
            Collections.reverse(schemas);
        }
        return Files.writeString(directory.resolve(reverse ? "reversed.yaml" : "identifiers.yaml"),
                "openapi: 3.0.1\ninfo: {title: Identifiers, version: 1.0.0}\npaths: {}\ncomponents:\n  schemas:\n"
                        + String.join("", schemas)).toString();
    }

    @Test(dataProvider = "compositions")
    public void testWrapperLocalIdentifiers(String library, String keyword) throws Exception {
        try (Workspace workspace = new Workspace()) {
            String spec = spec(workspace.root, keyword, false);
            List<Path> files = workspace.okhttpGsonModels(spec, library);
            Map<String, String> sources = sources(files);
            assertEquals(sources(workspace.okhttpGsonModels(spec, library)), sources);
            String reversedSpec = spec(workspace.root, keyword, true);
            Map<String, String> reversed = sources(workspace.okhttpGsonModels(reversedSpec, library));
            ClassLoader loader = workspace.compile(files);
            Class<?> model = loader.loadClass(MODEL_PACKAGE + "MapStringObject");
            for (String name : List.of("Plain", "Union", "MapFirst", "Numbered")) {
                String source = sources.get(name + ".java");
                assertEquals(reversed.get(name + ".java"), source);
                Class<?> wrapper = loader.loadClass(MODEL_PACKAGE + name);
                String suffix = name.equals("Plain") ? "" : name.equals("Numbered") ? "3" : "2";
                String identifier = "MapStringObject" + suffix;
                assertThat(source).containsOnlyOnce("TypeAdapter<Map<String, Object>> adapter" + identifier + " =");
                Method mapGetter = wrapper.getMethod("get" + identifier);
                assertEquals(mapGetter.getGenericReturnType(), new TypeToken<Map<String, Object>>() {}.getType());
                String json = "{\"other\":{\"items\":[1,true]}}";
                Object value = read(json, wrapper);
                assertTrue(mapGetter.invoke(value) instanceof Map);
                assertSame(wrapper.getMethod("getActualInstance").invoke(value), mapGetter.invoke(value));
                assertEquals(JsonParser.parseString(write(value)), JsonParser.parseString(json));

                if (!name.equals("Plain")) {
                    assertThat(source).containsOnlyOnce("TypeAdapter<MapStringObject> adapterMapStringObject =");
                    assertEquals(wrapper.getMethod("getMapStringObject").getReturnType(), model);
                    assertModelBinding(wrapper, model, mapGetter, keyword, name.equals("MapFirst"));
                }
                if (name.equals("Numbered")) {
                    assertThat(source).containsOnlyOnce("TypeAdapter<MapStringObject2> adapterMapStringObject2 =");
                    assertEquals(wrapper.getMethod("getMapStringObject2").getReturnType(),
                            loader.loadClass(MODEL_PACKAGE + "MapStringObject2"));
                }
            }
        }
    }

    private static void assertModelBinding(Class<?> wrapper, Class<?> model, Method mapGetter,
                                           String keyword, boolean mapFirst) throws Exception {
        String json = "{\"name\":\"example\"}";
        Object named = read(json, model);
        Object value = wrapper.getConstructor().newInstance();
        wrapper.getMethod("setActualInstance", Object.class).invoke(value, named);
        assertSame(wrapper.getMethod("getMapStringObject").invoke(value), named);
        assertEquals(JsonParser.parseString(write(value)), JsonParser.parseString(json));

        // Both schemas accept this object. Only anyOf can bind it, in declaration order.
        Method validate = wrapper.getMethod("validateJsonElement", JsonElement.class);
        if (keyword.equals("oneOf")) {
            assertThatThrownBy(() -> validate.invoke(null, JsonParser.parseString(json))).hasCauseInstanceOf(IOException.class);
            assertThatThrownBy(() -> read(json, wrapper)).hasCauseInstanceOf(JsonSyntaxException.class);
        } else {
            validate.invoke(null, JsonParser.parseString(json));
            Object decoded = read(json, wrapper);
            if (mapFirst) {
                assertEquals(mapGetter.invoke(decoded), Map.of("name", "example"));
            } else {
                assertEquals(wrapper.getMethod("getMapStringObject").invoke(decoded), named);
            }
            assertEquals(JsonParser.parseString(write(decoded)), JsonParser.parseString(json));
        }
    }

    private static Map<String, String> sources(List<Path> files) throws IOException {
        Map<String, String> result = new HashMap<>();
        for (Path file : files) {
            result.put(file.getFileName().toString(), Files.readString(file));
        }
        return result;
    }
}
