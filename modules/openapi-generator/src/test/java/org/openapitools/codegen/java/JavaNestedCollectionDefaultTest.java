/*
 * Copyright 2026 OpenAPI-Generator Contributors (https://openapi-generator.tech)
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0
 */
package org.openapitools.codegen.java;

import org.openapitools.codegen.DefaultGenerator;
import org.openapitools.codegen.config.CodegenConfigurator;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openapitools.codegen.TestUtils.newTempFolder;
import static org.openapitools.codegen.languages.JavaClientCodegen.OKHTTP;
import static org.openapitools.codegen.languages.JavaClientCodegen.RESTCLIENT;

public class JavaNestedCollectionDefaultTest {
    @DataProvider
    public Object[][] implementations() {
        return new Object[][]{
                {RESTCLIENT, null, ArrayList.class},
                {OKHTTP, null, ArrayList.class},
                {RESTCLIENT, "LinkedList", LinkedList.class},
                {RESTCLIENT, "CopyOnWriteArrayList", CopyOnWriteArrayList.class},
                {RESTCLIENT, "java.util.LinkedList", LinkedList.class}
        };
    }

    @Test(dataProvider = "implementations")
    public void nestedDefaultsCompileAndCreateIndependentCollections(String library, String listType,
                                                                    Class<?> implementation) throws Exception {
        Path output = newTempFolder();
        CodegenConfigurator config = new CodegenConfigurator()
                .setGeneratorName("java").setLibrary(library)
                .addAdditionalProperty("serializationLibrary", "jackson")
                .addAdditionalProperty("useJakartaEe", true)
                .setInputSpec("src/test/resources/3_0/java/nested-collection-defaults.yaml")
                .setOutputDir(output.toString());
        if (listType != null) {
            config.addInstantiationType("array", listType)
                    .addInstantiationType("set", "TreeSet")
                    .addImportMapping("CopyOnWriteArrayList", CopyOnWriteArrayList.class.getName());
        }
        new DefaultGenerator().opts(config.toClientOptInput()).generate();

        Path models = output.resolve("src/main/java/org/openapitools/client/model");
        Path classes = compileModels(output, models);
        String constructor = listType == null ? "ArrayList" : listType;
        String set = listType == null ? "LinkedHashSet" : "TreeSet";
        String order = Files.readString(models.resolve("OrderRequest.java"));
        assertThat(order).containsOnlyOnce("import java.util.Arrays;").doesNotContain("import java.util." + set + ";");
        String listImport = "import " + implementation.getName() + ";";
        if (constructor.contains(".")) {
            assertThat(order).doesNotContain(listImport);
        } else {
            assertThat(order).containsOnlyOnce(listImport);
        }
        assertThat(models.resolve("ShipmentRequest.java")).content()
                .contains("new Cart().items(new " + constructor + "<>())", "new " + set + "<>(Arrays.asList(\"red\", \"blue\"))");
        assertThat(models.resolve("Shipment.java")).content().doesNotContain(listImport);
        assertThat(models.resolve("GroupRequest.java")).content().contains("new " + set + "<>(Arrays.asList(");

        try (URLClassLoader loader = new URLClassLoader(new URL[]{classes.toUri().toURL()}, getClass().getClassLoader())) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.OrderRequest");
            Object first = type.getMethod("getCart").invoke(type.getConstructor().newInstance());
            Object second = type.getMethod("getCart").invoke(type.getConstructor().newInstance());
            assertThat(first).isNotNull().isNotSameAs(second);
            List<String> items = itemsOf(first);
            assertThat(items).isExactlyInstanceOf(implementation).containsExactly("first", "second");
            assertThat(itemsOf(second)).isNotSameAs(items).containsExactly("first", "second");
            items.add("third");
            assertThat(itemsOf(first)).containsExactly("first", "second", "third");
            assertThat(itemsOf(second)).containsExactly("first", "second");
        }
    }

    private static Path compileModels(Path output, Path models) throws Exception {
        Path sources = output.resolve("src/main/java");
        Path classes = Files.createDirectory(output.resolve("classes"));
        // Supply the Jakarta annotations missing from the test classpath and compile the models unchanged.
        Path annotations = Files.createDirectories(sources.resolve("jakarta/annotation"));
        Files.writeString(annotations.resolve("Nullable.java"), "package jakarta.annotation; public @interface Nullable {}");
        Files.writeString(annotations.resolve("Generated.java"), "package jakarta.annotation; public @interface Generated {"
                + "String[] value(); String date() default \"\"; String comments() default \"\"; }");
        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        int result = ToolProvider.getSystemJavaCompiler().run(null, diagnostics, diagnostics,
                "-proc:none", "-classpath", System.getProperty("java.class.path"), "-sourcepath", sources.toString(),
                "-d", classes.toString(), models.resolve("OrderRequest.java").toString(),
                models.resolve("ShipmentRequest.java").toString(), models.resolve("GroupRequest.java").toString());
        assertThat(result).as(diagnostics.toString(StandardCharsets.UTF_8)).isZero();
        return classes;
    }

    @SuppressWarnings("unchecked")
    private static List<String> itemsOf(Object cart) throws ReflectiveOperationException {
        return (List<String>) cart.getClass().getMethod("getItems").invoke(cart);
    }
}
