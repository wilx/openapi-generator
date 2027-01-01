/*
 * Copyright 2018 OpenAPI-Generator Contributors (https://openapi-generator.tech)
 * Copyright 2018 SmartBear Software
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

package org.openapitools.codegen.java;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.javaparser.JavaParser;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.stmt.ForEachStmt;
import com.github.javaparser.ast.stmt.Statement;
import com.github.javaparser.ast.stmt.IfStmt;
import com.github.javaparser.ast.stmt.TryStmt;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;
import com.google.common.collect.ImmutableMap;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import io.swagger.parser.OpenAPIParser;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.util.SchemaTypeUtil;
import jakarta.json.bind.Jsonb;
import jakarta.json.bind.JsonbBuilder;
import jakarta.json.bind.JsonbConfig;
import jakarta.json.bind.serializer.JsonbDeserializer;
import lombok.Getter;
import lombok.SneakyThrows;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Assertions;
import org.openapitools.codegen.*;
import org.openapitools.codegen.config.CodegenConfigurator;
import org.openapitools.codegen.config.GlobalSettings;
import org.openapitools.codegen.java.assertions.JavaFileAssert;
import org.openapitools.codegen.languages.AbstractJavaCodegen;
import org.openapitools.codegen.languages.JavaClientCodegen;
import org.openapitools.codegen.languages.JavaMicronautAbstractCodegen;
import org.openapitools.codegen.languages.features.BeanValidationFeatures;
import org.openapitools.codegen.languages.features.CXFServerFeatures;
import org.openapitools.codegen.meta.features.SecurityFeature;
import org.openapitools.codegen.model.ModelMap;
import org.openapitools.codegen.model.ModelsMap;
import org.openapitools.codegen.model.OperationMap;
import org.openapitools.codegen.model.OperationsMap;
import org.openapitools.codegen.testutils.ConfigAssert;
import org.openapitools.jackson.nullable.JsonNullable;
import org.openapitools.jackson.nullable.JsonNullableModule;
import org.testng.Assert;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.tools.ToolProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.InstanceOfAssertFactories.FILE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.openapitools.codegen.CodegenConstants.*;
import static org.openapitools.codegen.TestUtils.*;
import static org.openapitools.codegen.languages.AbstractJavaCodegen.USE_ONE_OF_INTERFACES;
import static org.openapitools.codegen.languages.JavaClientCodegen.*;
import static org.testng.Assert.*;

public class JavaClientCodegenTest {

    @Test
    public void testNativeDocumentationModelNameCollisionsAndAsyncImports() {
        Path output = newTempFolder();
        new DefaultGenerator().opts(new CodegenConfigurator()
                .setGeneratorName("java").setLibrary(NATIVE).addAdditionalProperty("asyncNative", true)
                .setInputSpec("src/test/resources/3_1/java/native/documentation-currency.yaml")
                .setOutputDir(output.toString()).toClientOptInput()).generate();
        for (String doc : Arrays.asList("README.md", "docs/DefaultApi.md")) {
            assertThat(output.resolve(doc)).content()
                    .contains("import org.openapitools.client.model.Currency;",
                            "import java.util.concurrent.ExecutionException;", "main(String[] args)",
                            "catch (InterruptedException e)", "Thread.currentThread().interrupt();",
                            "catch (ExecutionException e)", "if (cause instanceof ApiException)")
                    .doesNotContain("import org.openapitools.client.model.*;", "throws Exception",
                            "(ApiException)e.getCause()");
        }
        assertThat(output.resolve("docs/DefaultApi.md")).content().contains("result.get();");
    }

    @Test
    public void testNativeDocumentationUsesConfiguredModelPackage() {
        Path output = newTempFolder();
        new DefaultGenerator().opts(new CodegenConfigurator()
                .setGeneratorName("java").setLibrary(NATIVE).setModelPackage("review.dto").setInvokerPackage("org.openapitools.client")
                .setInputSpec("src/test/resources/3_1/java/native/content-headers-binary.yaml")
                .setOutputDir(output.toString()).toClientOptInput()).generate();
        for (String doc : Arrays.asList("README.md", "docs/DefaultApi.md")) {
            assertThat(output.resolve(doc)).content()
                    .contains("import review.dto.HeaderArg;", "import java.util.*;", "import java.io.File;")
                    .doesNotContain("org.openapitools.client.models.*", "import review.dto.*;");
        }
        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java")).content()
                .contains("connection timeout as a Duration", "Connection timeout as a Duration")
                .doesNotContain("connect timeout (in milliseconds)", "connection timeout in milliseconds");
    }

    private static final String JAVA_GENERATOR = "java";

    @Test
    @SneakyThrows
    public void testOkHttpGsonBatchesModelAdapterRegistrations() {
        Path output = newTempFolder();
        Path spec = output.resolve("many-models.yaml");
        StringBuilder yaml = new StringBuilder("openapi: 3.0.0\ninfo: {title: Batch test, version: '1'}\npaths: {}\ncomponents:\n  schemas:\n");
        for (int i = 0; i < 201; i++) {
            yaml.append("    Model").append(i).append(":\n      type: object\n      properties:\n        value: {type: string}\n");
        }
        Files.write(spec, yaml.toString().getBytes(StandardCharsets.UTF_8));
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(OKHTTP_GSON)
                .setInputSpec(spec.toString())
                .setOutputDir(output.toString());
        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        Path json = output.resolve("src/main/java/org/openapitools/client/JSON.java");
        String code = new String(Files.readAllBytes(json), StandardCharsets.UTF_8);
        StaticJavaParser.parse(code);
        assertThat(code).contains("private static void registerModelAdapters0(GsonBuilder gsonBuilder)",
                "private static void registerModelAdapters1(GsonBuilder gsonBuilder)",
                "registerModelAdapters0(gsonBuilder);", "registerModelAdapters1(gsonBuilder);");
        for (int i = 0; i < 201; i++) {
            assertThat(code).containsOnlyOnce("new org.openapitools.client.model.Model" + i + ".CustomTypeAdapterFactory()");
        }
    }

    @DataProvider
    public Object[][] nativeContentOptions() {
        return new Object[][]{{false, false}, {false, true}, {true, false}, {true, true}};
    }

    @Test(dataProvider = "nativeContentOptions")
    public void testNativeContentHeadersAndBinaryBody(boolean jackson3, boolean gzip) {
        Path output = newTempFolder();
        List<File> files = new DefaultGenerator().opts(new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR).setLibrary(NATIVE)
                .addAdditionalProperty("useJackson3", jackson3)
                .addAdditionalProperty("useGzipFeature", gzip)
                .setInputSpec("src/test/resources/3_1/java/native/content-headers-binary.yaml")
                .setOutputDir(output.toString()).toClientOptInput()).generate();
        validateJavaSourceFiles(files);
        Path api = output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java");
        assertThat(api).content()
                .contains("JsonWriteFeature.ESCAPE_NON_ASCII", "writeValueAsString(xJsonArg)",
                        "writeValueAsString(xVendorJson)", "writeValueAsString(xJsonArray)",
                        "header(\"X-Plain\", xPlain.toString())")
                .doesNotContain("writeValueAsBytes(body)", "xJsonArg.toString()");
        if (gzip) {
            assertThat(api).content().contains("java.nio.file.Files.newInputStream(body.toPath())",
                    "ApiClient.gzipRequestBody(localVarRequestBodySupplier)");
        } else {
            assertThat(api).content().contains("HttpRequest.BodyPublishers.ofFile(body.toPath())");
        }
    }

    @Test
    public void testFeignJacksonBinaryBody() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR).setLibrary(FEIGN)
                .addAdditionalProperty("serializationLibrary", "jackson")
                .setInputSpec("src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing.yaml")
                .setOutputDir(output.toString());
        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        validateJavaSourceFiles(files);
        Path java = output.resolve("src/main/java/org/openapitools/client");
        assertThat(java.resolve("api/FakeApi.java")).content().contains("File body");
        assertThat(java.resolve("ApiClient.java")).content()
                .contains("bodyType == java.io.File.class", "java.nio.file.Files.readAllBytes",
                        "new feign.codec.EncodeException", "super.encode(object, bodyType, template)");
    }

    @Test
    public void testFeignJacksonJsonHeader() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(FEIGN)
                .addAdditionalProperty("serializationLibrary", "jackson")
                .setInputSpec("src/test/resources/3_1/java/feign-jackson-json-header.yaml")
                .setOutputDir(output.toString());
        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        validateJavaSourceFiles(files);
        Path java = output.resolve("src/main/java/org/openapitools/client");
        assertThat(java.resolve("api/DefaultApi.java")).content()
                .contains("@Param(value=\"xJsonArg\", expander=ApiClient.JsonHeaderParamExpander.class)",
                        "@Param(\"xPlain\")");
        assertThat(java.resolve("ApiClient.java")).content()
                .contains("class JsonHeaderParamExpander", "ESCAPE_NON_ASCII", "writeValueAsString(value)");
    }

    @Test
    public void testFeignJacksonResponseHeaderDoesNotEnableRequestExpander() {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(FEIGN)
                .addAdditionalProperty("serializationLibrary", "jackson")
                .setInputSpec("src/test/resources/3_1/java/feign-jackson-response-header.yaml")
                .setOutputDir(output.toString());
        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java"))
                .content().doesNotContain("JsonHeaderParamExpander");
    }

    // This is the kind of information that ideally would be defined and available system-wide
    @Getter
    enum Library {
        APACHE_HTTPCLIENT("apache-httpclient", Serializer.JACKSON),
        FEIGN("feign", Serializer.JACKSON, Set.of(Serializer.GSON)),
        GOOGLE_API_CLIENT("google-api-client", Serializer.JACKSON),
        JERSEY_2("jersey2", Serializer.JACKSON),
        JERSEY_3("jersey3", Serializer.JACKSON),
        MICROPROFILE("microprofile", Serializer.JSONB, Set.of(Serializer.JACKSON)),
        NATIVE("native", Serializer.JACKSON),
        OKHTTP("okhttp", Serializer.GSON, Set.of(Serializer.JACKSON, Serializer.JSONB)),
        OKHTTP_GSON("okhttp-gson", Serializer.GSON),
        REST_ASSURED("rest-assured", Serializer.GSON, Set.of(Serializer.JACKSON)),
        RESTEASY("resteasy", Serializer.JACKSON),
        REST_CLIENT("restclient", Serializer.JACKSON),
        REST_TEMPLATE("resttemplate", Serializer.JACKSON),
        RETROFIT_2("retrofit2", Serializer.GSON),
        VERTX("vertx", Serializer.JACKSON),
        WEBCLIENT("webclient", Serializer.JACKSON);

        public final String value;
        public final Set<Serializer> supportedSerializers;
        public final Serializer defaultSerializer;

        Library(String identifier, Serializer defaultSerializer) {
            this(identifier, defaultSerializer, Set.of());
        }

        Library(String identifier, Serializer defaultSerializer, Set<Serializer> otherSupportedSerializers) {
            otherSupportedSerializers = new HashSet<>(otherSupportedSerializers);
            otherSupportedSerializers.add(defaultSerializer);
            this.supportedSerializers = Set.copyOf(otherSupportedSerializers);
            this.defaultSerializer = defaultSerializer;
            this.value = identifier;
        }
    }

    enum Serializer {
        GSON, JACKSON, JSONB;

        public String toString() {
            return this.name().toLowerCase(Locale.ROOT);
        }
    }

    @DataProvider
    Iterator<Library> supportedLibraries() {
        return Arrays.stream(Library.values()).iterator();
    }

    @DataProvider
    Iterator<Library> librariesSupportingGson() {
        return Arrays.stream(Library.values())
                .filter(library -> library.getSupportedSerializers().contains(Serializer.GSON))
                .iterator();
    }

    @DataProvider
    Iterator<Library> librariesSupportingJackson() {
        return Arrays.stream(Library.values())
                .filter(library -> library.getSupportedSerializers().contains(Serializer.JACKSON))
                .iterator();
    }

    @DataProvider
    Iterator<Library> librariesNotSupportingJackson() {
        return Arrays.stream(Library.values())
                .filter(library -> !library.getSupportedSerializers().contains(Serializer.JACKSON))
                .iterator();
    }


    @Test
    public void testUint32AndUint64Formats() {
        final JavaClientCodegen codegen = new JavaClientCodegen();

        CodegenProperty uint32Property = codegen.fromProperty("uint32Value", new IntegerSchema().format("uint32"));
        Assertions.assertEquals(uint32Property.dataType, "Long");
        Assertions.assertEquals(uint32Property.baseType, "Long");
        Assertions.assertTrue(uint32Property.isLong);
        Assertions.assertFalse(uint32Property.isInteger);

        CodegenProperty uint64Property = codegen.fromProperty("uint64Value", new IntegerSchema().format("uint64"));
        Assertions.assertEquals(uint64Property.dataType, "BigInteger");
        Assertions.assertEquals(uint64Property.baseType, "BigInteger");
        Assertions.assertFalse(uint64Property.isLong);
        Assertions.assertFalse(uint64Property.isInteger);
        Assertions.assertTrue(uint64Property.isNumeric);
    }

    @Test
    public void testSignedIntegerFormatsKeepDefaultFlags() {
        final JavaClientCodegen codegen = new JavaClientCodegen();

        CodegenProperty int32Property = codegen.fromProperty("int32Value", new IntegerSchema().format("int32"));
        Assertions.assertEquals(int32Property.dataType, "Integer");
        Assertions.assertTrue(int32Property.isInteger);
        Assertions.assertTrue(int32Property.isShort);
        Assertions.assertFalse(int32Property.isLong);

        CodegenProperty int64Property = codegen.fromProperty("int64Value", new IntegerSchema().format("int64"));
        Assertions.assertEquals(int64Property.dataType, "Long");
        Assertions.assertTrue(int64Property.isLong);
        Assertions.assertFalse(int64Property.isInteger);
    }

    @Test
    public void testUint64ModelFlags() {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        final Schema<?> schema = new IntegerSchema().format("uint64");
        codegen.setOpenAPI(new OpenAPI().components(new Components().addSchemas("BigEnum", schema)));

        CodegenModel model = codegen.fromModel("BigEnum", schema);
        Assertions.assertEquals(model.dataType, "BigInteger");
        Assertions.assertTrue(model.isNumeric);
        Assertions.assertFalse(model.isInteger);
        Assertions.assertFalse(model.isLong);
        Assertions.assertTrue(model.imports.contains("BigInteger"));
    }

    @DataProvider(name = "unsignedIntegerLibraries")
    public Object[][] unsignedIntegerLibraries() {
        return new Object[][]{{JavaClientCodegen.NATIVE}, {JavaClientCodegen.OKHTTP_GSON}};
    }

    @Test(dataProvider = "unsignedIntegerLibraries")
    public void testUnsignedIntegerFormatsGenerateCompilableCode(String library) {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/unsigned-integer-formats.yaml", library);

        JavaFileAssert.assertThat(files.get("Thing.java"))
                .fileContains(
                        "import java.math.BigInteger;",
                        "private BigInteger big;",
                        "private BigInteger bigWithDefault = new BigInteger(\"5\");",
                        "NUMBER_1(new BigInteger(\"1\"))",
                        "private List<BigInteger> bigList",
                        "private Long small = 5l;")
                .fileDoesNotContain("BigInteger.valueOf(\"");
        JavaFileAssert.assertThat(files.get("BigEnum.java"))
                .fileContains(
                        "import java.math.BigInteger;",
                        "NUMBER_1(new BigInteger(\"1\"))",
                        "NUMBER_9223372036854775807(new BigInteger(\"9223372036854775807\"))");
        JavaFileAssert.assertThat(files.get("DefaultApi.java"))
                .fileContains("import java.math.BigInteger;", "BigInteger id", "Long limit");

        if (JavaClientCodegen.OKHTTP_GSON.equals(library)) {
            // Gson's JsonReader has no nextBigInteger(), read the raw number as string instead
            JavaFileAssert.assertThat(files.get("BigEnum.java"))
                    .fileContains("new BigInteger(jsonReader.nextString())")
                    .fileDoesNotContain("nextBigInteger()");
            JavaFileAssert.assertThat(files.get("Thing.java"))
                    .fileContains("new BigInteger(jsonReader.nextString())")
                    .fileDoesNotContain("nextBigInteger()");
        }
    }

    @Test
    public void testIntegerTypeInferredFromRangeWhenFormatIsMissing() {
        final JavaClientCodegen codegen = new JavaClientCodegen();

        // small range with no format: stays the default Integer
        CodegenProperty smallRange = codegen.fromProperty("smallRange",
                new IntegerSchema().format(null).minimum(BigDecimal.ZERO).maximum(BigDecimal.valueOf(255)));
        Assertions.assertEquals(smallRange.dataType, "Integer");
        Assertions.assertTrue(smallRange.isInteger);
        Assertions.assertFalse(smallRange.isLong);

        // range exceeding Integer bounds with no format: widen to Long
        CodegenProperty exceedsInteger = codegen.fromProperty("exceedsInteger",
                new IntegerSchema().format(null).maximum(BigDecimal.valueOf(Integer.MAX_VALUE).add(BigDecimal.ONE)));
        Assertions.assertEquals(exceedsInteger.dataType, "Long");
        Assertions.assertTrue(exceedsInteger.isLong);
        Assertions.assertFalse(exceedsInteger.isInteger);

        // range exceeding Long bounds with no format: widen to BigInteger
        CodegenProperty exceedsLong = codegen.fromProperty("exceedsLong",
                new IntegerSchema().format(null).maximum(BigDecimal.valueOf(Long.MAX_VALUE).add(BigDecimal.ONE)));
        Assertions.assertEquals(exceedsLong.dataType, "BigInteger");
        Assertions.assertFalse(exceedsLong.isLong);
        Assertions.assertFalse(exceedsLong.isInteger);

        // exclusiveMaximum pushes the effective bound just over the Integer limit
        CodegenProperty exclusiveMax = codegen.fromProperty("exclusiveMax",
                new IntegerSchema().format(null).maximum(BigDecimal.valueOf(Integer.MAX_VALUE).add(BigDecimal.valueOf(2))).exclusiveMaximum(true));
        Assertions.assertEquals(exclusiveMax.dataType, "Long");
        Assertions.assertTrue(exclusiveMax.isLong);
    }

    @Test
    public void testResponseTypeInferredFromRangeKeepsIntegerFlagsInSync() {
        final JavaClientCodegen codegen = new JavaClientCodegen();

        ApiResponse exceedsIntegerResponse = new ApiResponse().content(new Content().addMediaType(
                "application/json",
                new MediaType().schema(new IntegerSchema().format(null).maximum(BigDecimal.valueOf(Integer.MAX_VALUE).add(BigDecimal.ONE)))
        ));
        CodegenResponse longResponse = codegen.fromResponse("200", exceedsIntegerResponse);
        Assertions.assertEquals(longResponse.dataType, "Long");
        Assertions.assertTrue(longResponse.isLong);
        Assertions.assertFalse(longResponse.isInteger);

        ApiResponse exceedsLongResponse = new ApiResponse().content(new Content().addMediaType(
                "application/json",
                new MediaType().schema(new IntegerSchema().format(null).maximum(BigDecimal.valueOf(Long.MAX_VALUE).add(BigDecimal.ONE)))
        ));
        CodegenResponse bigIntegerResponse = codegen.fromResponse("200", exceedsLongResponse);
        Assertions.assertEquals(bigIntegerResponse.dataType, "BigInteger");
        Assertions.assertFalse(bigIntegerResponse.isLong);
        Assertions.assertFalse(bigIntegerResponse.isInteger);
    }

    @Test
    public void arraysInRequestBody() {
        OpenAPI openAPI = TestUtils.createOpenAPI();
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOpenAPI(openAPI);

        RequestBody body1 = new RequestBody();
        body1.setDescription("A list of ids");
        body1.setContent(new Content().addMediaType(
                "application/json",
                new MediaType().schema(new ArraySchema().items(new StringSchema()))
        ));
        CodegenParameter codegenParameter1 = codegen.fromRequestBody(body1, new HashSet<>(), null);
        Assertions.assertEquals(codegenParameter1.description, "A list of ids");
        Assertions.assertEquals(codegenParameter1.dataType, "List<String>");
        Assertions.assertEquals(codegenParameter1.baseType, "String");

        RequestBody body2 = new RequestBody();
        body2.setDescription("A list of list of values");
        body2.setContent(new Content().addMediaType(
                "application/json",
                new MediaType().schema(new ArraySchema().items(new ArraySchema().items(new IntegerSchema())))
        ));
        CodegenParameter codegenParameter2 = codegen.fromRequestBody(body2, new HashSet<>(), null);
        Assertions.assertEquals(codegenParameter2.description, "A list of list of values");
        Assertions.assertEquals(codegenParameter2.dataType, "List<List<Integer>>");
        Assertions.assertEquals(codegenParameter2.baseType, "List");

        RequestBody body3 = new RequestBody();
        body3.setDescription("A list of points");
        body3.setContent(
                new Content()
                        .addMediaType(
                                "application/json",
                                new MediaType()
                                        .schema(
                                                new ArraySchema()
                                                        .items(new ObjectSchema().$ref("#/components/schemas/Point")))));
        ObjectSchema point = new ObjectSchema();
        point.addProperty("message", new StringSchema());
        point.addProperty("x", new IntegerSchema().format(SchemaTypeUtil.INTEGER32_FORMAT));
        point.addProperty("y", new IntegerSchema().format(SchemaTypeUtil.INTEGER32_FORMAT));
        CodegenParameter codegenParameter3 = codegen.fromRequestBody(body3, new HashSet<>(), null);
        Assertions.assertEquals(codegenParameter3.description, "A list of points");
        Assertions.assertEquals(codegenParameter3.dataType, "List<Point>");
        Assertions.assertEquals(codegenParameter3.baseType, "Point");
    }

    @Test
    public void nullValuesInComposedSchema() {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        ComposedSchema schema = new ComposedSchema();
        CodegenModel result = codegen.fromModel("CompSche",
                schema);
        Assertions.assertEquals(result.name, "CompSche");
    }

    @Test
    public void testParametersAreCorrectlyOrderedWhenUsingRetrofit() {
        JavaClientCodegen javaClientCodegen = new JavaClientCodegen();
        javaClientCodegen.setLibrary(JavaClientCodegen.RETROFIT_2);

        CodegenOperation codegenOperation = new CodegenOperation();
        CodegenParameter queryParamRequired = createQueryParam("queryParam1", true);
        CodegenParameter queryParamOptional = createQueryParam("queryParam2", false);
        CodegenParameter pathParam1 = createPathParam("pathParam1");
        CodegenParameter pathParam2 = createPathParam("pathParam2");

        codegenOperation.allParams.addAll(Arrays.asList(queryParamRequired, pathParam1, pathParam2, queryParamOptional));
        OperationMap operations = new OperationMap();
        operations.setOperation(codegenOperation);

        OperationsMap objs = new OperationsMap();
        objs.setOperation(operations);
        objs.setImports(new ArrayList<>());

        javaClientCodegen.postProcessOperationsWithModels(objs, Collections.emptyList());

        Assertions.assertEquals(Arrays.asList(pathParam1, pathParam2, queryParamRequired, queryParamOptional), codegenOperation.allParams);
    }

    @Test
    public void testInitialConfigValues() throws Exception {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.processOpts();
        ConfigAssert configAssert = new ConfigAssert(codegen.additionalProperties());
        configAssert.assertValue(CodegenConstants.HIDE_GENERATION_TIMESTAMP, codegen::isHideGenerationTimestamp, Boolean.FALSE);
        configAssert.assertValue(CodegenConstants.MODEL_PACKAGE, codegen::modelPackage, "org.openapitools.client.model");
        configAssert.assertValue(CodegenConstants.API_PACKAGE, codegen::apiPackage, "org.openapitools.client.api");
        configAssert.assertValue(CodegenConstants.INVOKER_PACKAGE, codegen::getInvokerPackage, "org.openapitools.client");
        assertEquals(codegen.getSerializationLibrary(), JavaClientCodegen.SERIALIZATION_LIBRARY_GSON);
        configAssert.assertValue(JavaClientCodegen.SERIALIZATION_LIBRARY_GSON, "true");
    }

    @Test
    public void testSettersForConfigValues() throws Exception {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setHideGenerationTimestamp(true);
        codegen.setModelPackage("xyz.yyyyy.zzzzzzz.model");
        codegen.setApiPackage("xyz.yyyyy.zzzzzzz.api");
        codegen.setInvokerPackage("xyz.yyyyy.zzzzzzz.invoker");
        codegen.setSerializationLibrary("JACKSON");
        codegen.processOpts();
        ConfigAssert configAssert = new ConfigAssert(codegen.additionalProperties());

        configAssert.assertValue(CodegenConstants.HIDE_GENERATION_TIMESTAMP, codegen::isHideGenerationTimestamp, Boolean.TRUE);
        configAssert.assertValue(CodegenConstants.MODEL_PACKAGE, codegen::modelPackage, "xyz.yyyyy.zzzzzzz.model");
        configAssert.assertValue(CodegenConstants.API_PACKAGE, codegen::apiPackage, "xyz.yyyyy.zzzzzzz.api");
        configAssert.assertValue(CodegenConstants.INVOKER_PACKAGE, codegen::getInvokerPackage, "xyz.yyyyy.zzzzzzz.invoker");
        assertEquals(codegen.getSerializationLibrary(), JavaClientCodegen.SERIALIZATION_LIBRARY_GSON); // the library JavaClientCodegen.OKHTTP_GSON only supports GSON
    }

    @Test
    public void testFailOnUnknownPropertiesAdditionalProperty() {
        final JavaClientCodegen codegen = new JavaClientCodegen();

        codegen.processOpts();

        ConfigAssert configAssert = new ConfigAssert(codegen.additionalProperties());
        configAssert.assertValue(JavaClientCodegen.FAIL_ON_UNKNOWN_PROPERTIES, codegen::isFailOnUnknownProperties, Boolean.FALSE);

        codegen.additionalProperties().put(JavaClientCodegen.FAIL_ON_UNKNOWN_PROPERTIES, true);
        codegen.processOpts();

        configAssert.assertValue(JavaClientCodegen.FAIL_ON_UNKNOWN_PROPERTIES, codegen::isFailOnUnknownProperties, Boolean.TRUE);
    }

    @Test
    public void testAdditionalPropertiesPutForConfigValues() throws Exception {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.additionalProperties().put(CodegenConstants.HIDE_GENERATION_TIMESTAMP, "true");
        codegen
                .additionalProperties()
                .put(CodegenConstants.MODEL_PACKAGE, "xyz.yyyyy.zzzzzzz.mmmmm.model");
        codegen.additionalProperties().put(CodegenConstants.API_PACKAGE, "xyz.yyyyy.zzzzzzz.aaaaa.api");
        codegen
                .additionalProperties()
                .put(CodegenConstants.INVOKER_PACKAGE, "xyz.yyyyy.zzzzzzz.iiii.invoker");
        // this REQUIRES that serialization-library is handled case-insensitively (not sure if that's intentional)
        codegen.additionalProperties().put(CodegenConstants.SERIALIZATION_LIBRARY, "JACKSON");
        codegen.additionalProperties().put(CodegenConstants.LIBRARY, JavaClientCodegen.JERSEY2);
        codegen.processOpts();

        ConfigAssert configAssert = new ConfigAssert(codegen.additionalProperties());
        configAssert.assertValue(CodegenConstants.HIDE_GENERATION_TIMESTAMP, Boolean.TRUE);
        configAssert.assertValue(CodegenConstants.MODEL_PACKAGE, "xyz.yyyyy.zzzzzzz.mmmmm.model");
        configAssert.assertValue(CodegenConstants.API_PACKAGE, "xyz.yyyyy.zzzzzzz.aaaaa.api");
        configAssert.assertValue(CodegenConstants.INVOKER_PACKAGE, "xyz.yyyyy.zzzzzzz.iiii.invoker");
        assertEquals(codegen.getSerializationLibrary(), JavaClientCodegen.SERIALIZATION_LIBRARY_JACKSON);
    }

    @Test
    public void testGeneratedAuthClassesJersey() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.JERSEY3)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing-with-http-signature.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(files).contains(
                output.resolve("src/main/java/xyz/abcdef/auth/ApiKeyAuth.java").toFile(),
                output.resolve("src/main/java/xyz/abcdef/auth/Authentication.java").toFile(),
                output.resolve("src/main/java/xyz/abcdef/auth/HttpBasicAuth.java").toFile(),
                output.resolve("src/main/java/xyz/abcdef/auth/HttpBearerAuth.java").toFile(),
                output.resolve("src/main/java/xyz/abcdef/auth/HttpSignatureAuth.java").toFile()
        );
    }

    @Test
    public void testImportMappingResult() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .addTypeMapping("OffsetDateTime", "Instant")
                .addImportMapping("OffsetDateTime", "java.time.Instant")
                .setGeneratorName(JAVA_GENERATOR)
                .setInputSpec("src/test/resources/3_0/echo_api.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/QueryApi.java"))
                .content().contains("import java.time.Instant;");
    }

    @Test
    public void testRetrofit2GradleAnnotationApiMatchesGeneratedNamespace() {
        for (boolean useJakartaEe : new boolean[]{false, true}) {
            final Map<String, File> files = generateFromContract("src/test/resources/3_0/petstore.yaml", RETROFIT_2,
                    Map.of(JavaClientCodegen.USE_JAKARTA_EE, useJakartaEe));
            final String version = useJakartaEe ? "2.1.1" : "1.3.5";

            assertThat(files.get("Pet.java")).content()
                    .contains(useJakartaEe ? "@jakarta.annotation.Generated" : "@javax.annotation.Generated");
            assertThat(files.get("build.gradle")).content()
                    .contains("jakarta_annotation_version = \"" + version + "\"",
                            "jakarta.annotation:jakarta.annotation-api:$jakarta_annotation_version");
        }
    }

    @Test
    public void testRetrofit2CookieParamsOmittedFromSignature() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RETROFIT_2)
                .setInputSpec("src/test/resources/3_0/java/retrofit2-cookie-params.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        // Retrofit2 has no annotation for cookie parameters, so they are omitted from the
        // interface method signature. Previously the cookie param was dropped while its
        // separator comma was kept, producing an uncompilable signature such as
        // "cookieLast(@Header(...) String xApiVersion, );". validateJavaSourceFiles parses
        // every generated file, so a stray leading/trailing comma fails the parse here.
        validateJavaSourceFiles(files);

        Map<String, File> fileMap = files.stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(fileMap.get("DefaultApi.java"))
                // cookie param is last -> no trailing comma, cookie param omitted
                .assertMethod("cookieLast", "String")
                .assertParameter("xApiVersion")
                .toMethod()
                .toFileAssert()
                // cookie param is first -> no leading comma, remaining params kept
                .assertMethod("cookieFirst", "String", "String")
                .assertParameter("xApiVersion")
                .toMethod()
                .assertParameter("filter")
                .toMethod()
                .toFileAssert()
                // only a cookie param -> empty parameter list
                .assertMethod("cookieOnly");
    }

    @Test(description = "https://github.com/OpenAPITools/openapi-generator/issues/5598")
    public void testRetrofit2PlayApiWithModelNamedResponse() throws IOException {
        assertPlayApiSupportsModelNamedResponse(new JavaClientCodegen(), "CompletionStage");
    }

    @DataProvider
    public static Object[][] legacyPlayApiTemplates() {
        return new Object[][]{{"play24/api.mustache", "F.Promise"}, {"play25/api.mustache", "CompletionStage"}};
    }

    @Test(dataProvider = "legacyPlayApiTemplates",
            description = "the play24 and play25 templates still ship, but only a customized generator selects them")
    public void testRetrofit2LegacyPlayApiWithModelNamedResponse(String template, String asyncType) throws IOException {
        JavaClientCodegen codegen = new JavaClientCodegen() {
            @Override
            public void processOpts() {
                super.processOpts();
                apiTemplateFiles.remove("play26/api.mustache");
                apiTemplateFiles.put(template, ".java");
            }
        };

        assertPlayApiSupportsModelNamedResponse(codegen, asyncType);
    }

    private static void assertPlayApiSupportsModelNamedResponse(JavaClientCodegen codegen, String asyncType) throws IOException {
        Path output = newTempFolder();
        codegen.setLibrary(JavaClientCodegen.RETROFIT_2);
        codegen.setOutputDir(output.toString());
        codegen.additionalProperties().put(USE_PLAY_WS, true);
        codegen.additionalProperties().put(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON);

        List<File> files = new DefaultGenerator().opts(new ClientOptInput()
                .openAPI(TestUtils.parseFlattenSpec("src/test/resources/3_0/java/retrofit2-response-model.yaml"))
                .config(codegen)).generate();
        validateJavaSourceFiles(files);

        CompilationUnit api = StaticJavaParser.parse(output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java"));
        // Two single-type imports sharing a simple name do not compile, so only the model may be imported.
        assertThat(api.getImports().stream()
                .filter(i -> !i.isAsterisk() && i.getName().getIdentifier().equals("Response"))
                .map(i -> i.getNameAsString()))
                .containsExactly("org.openapitools.client.model.Response");
        assertThat(api.findAll(MethodDeclaration.class).stream()
                .collect(Collectors.toMap(MethodDeclaration::getNameAsString, MethodDeclaration::getTypeAsString)))
                .containsOnly(
                        entry("getResponse", asyncType + "<retrofit2.Response<Response>>"),
                        entry("deleteResponse", asyncType + "<retrofit2.Response<Void>>"));
    }

    @Test
    public void testSupportedSecuritySchemesJersey() {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.additionalProperties().put(CodegenConstants.LIBRARY, JavaClientCodegen.JERSEY3);
        codegen.processOpts();

        Assertions.assertTrue(codegen.getFeatureSet().getSecurityFeatures().contains(SecurityFeature.SignatureAuth));
    }

    @Test
    public void testPackageNamesSetInvokerDerivedFromApi() {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.additionalProperties().put(CodegenConstants.MODEL_PACKAGE, "xyz.yyyyy.zzzzzzz.mmmmm.model");
        codegen.additionalProperties().put(CodegenConstants.API_PACKAGE, "xyz.yyyyy.zzzzzzz.aaaaa.api");

        codegen.processOpts();

        ConfigAssert configAssert = new ConfigAssert(codegen.additionalProperties());
        configAssert.assertValue(CodegenConstants.MODEL_PACKAGE, codegen::modelPackage, "xyz.yyyyy.zzzzzzz.mmmmm.model");
        configAssert.assertValue(CodegenConstants.API_PACKAGE, codegen::apiPackage, "xyz.yyyyy.zzzzzzz.aaaaa.api");
        configAssert.assertValue(CodegenConstants.INVOKER_PACKAGE, codegen::getInvokerPackage, "xyz.yyyyy.zzzzzzz.aaaaa");
    }

    @Test
    public void testPackageNamesSetInvokerDerivedFromModel() {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.additionalProperties().put(CodegenConstants.MODEL_PACKAGE, "xyz.yyyyy.zzzzzzz.mmmmm.model");

        codegen.processOpts();

        ConfigAssert configAssert = new ConfigAssert(codegen.additionalProperties());
        configAssert.assertValue(CodegenConstants.MODEL_PACKAGE, codegen::modelPackage, "xyz.yyyyy.zzzzzzz.mmmmm.model");
        configAssert.assertValue(CodegenConstants.API_PACKAGE, codegen::apiPackage, "org.openapitools.client.api");
        configAssert.assertValue(CodegenConstants.INVOKER_PACKAGE, codegen::getInvokerPackage, "xyz.yyyyy.zzzzzzz.mmmmm");
    }

    @Test
    public void testGetSchemaTypeWithComposedSchemaWithAllOf() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/2_0/composed-allof.yaml");
        Operation operation = openAPI.getPaths().get("/ping").getPost();

        CodegenOperation co = new JavaClientCodegen().fromOperation("/ping", "POST", operation, null);

        assertThat(co.allParams).hasSize(1)
                .first().hasFieldOrPropertyWithValue("baseType", "MessageEventCoreWithTimeListEntries");
    }

    @Test
    public void updateCodegenPropertyEnum() {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        CodegenProperty array = codegenPropertyWithArrayOfIntegerValues();

        codegen.updateCodegenPropertyEnum(array);

        var enumVars = (List<Map<String, String>>) array.getItems().getAllowableValues().get("enumVars");
        Assertions.assertNotNull(enumVars);
        Map<String, String> testedEnumVar = enumVars.get(0);
        Assertions.assertNotNull(testedEnumVar);
        Assertions.assertEquals(testedEnumVar.getOrDefault("name", ""), "NUMBER_1");
        Assertions.assertEquals(testedEnumVar.getOrDefault("value", ""), "1");
    }

    @DataProvider
    public Object[][] propertyRefEnumDefaults() {
        return new Object[][] {
                {"String", "ARCHIVE"},
                {"Date", "2026-01-01"},
                {"UUID", "123e4567-e89b-12d3-a456-426614174000"},
                {"BigDecimal", "1.5"}
        };
    }

    @Test(dataProvider = "propertyRefEnumDefaults")
    public void testPropertyRefDiscriminatorDoesNotQualifyScalarDefault(String dataType, String value) {
        JavaClientCodegen codegen = new JavaClientCodegen();
        CodegenProperty property = new CodegenProperty();
        property.dataType = dataType;
        property.datatypeWithEnum = dataType;
        property.setRef("#/components/schemas/Source/properties/category");
        property.isEnumRef = true;
        property.isDiscriminator = true;
        property.defaultValue = "String".equals(dataType) ? value : codegen.toEnumValue(value, dataType);
        property.allowableValues = new HashMap<>();
        property.allowableValues.put("values", List.of(value));

        codegen.updateCodegenPropertyEnum(property);

        Assertions.assertNull(property.defaultValue);
    }

    @Test
    public void testPropertyRefPreservesOrdinaryStringDefault() {
        JavaClientCodegen codegen = new JavaClientCodegen();
        CodegenProperty property = new CodegenProperty();
        property.dataType = "String";
        property.datatypeWithEnum = "String";
        property.setRef("#/components/schemas/Source/properties/category");
        property.isEnumRef = true;
        property.defaultValue = "ARCHIVE";
        property.allowableValues = new HashMap<>();
        property.allowableValues.put("values", List.of("ARCHIVE"));

        codegen.updateCodegenPropertyEnum(property);

        Assertions.assertEquals("\"ARCHIVE\"", property.defaultValue);
    }

    @Test
    public void updateCodegenPropertyEnumWithCustomNames() {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        CodegenProperty array = codegenPropertyWithArrayOfIntegerValues();
        array.getItems().setVendorExtensions(Map.of(X_ENUM_VARNAMES, Collections.singletonList("ONE")));

        codegen.updateCodegenPropertyEnum(array);

        var enumVars = (List<Map<String, String>>) array.getItems().getAllowableValues().get("enumVars");
        Assertions.assertNotNull(enumVars);
        Map<String, String> testedEnumVar = enumVars.get(0);
        Assertions.assertNotNull(testedEnumVar);
        Assertions.assertEquals(testedEnumVar.getOrDefault("name", ""), "ONE");
        Assertions.assertEquals(testedEnumVar.getOrDefault("value", ""), "1");
    }

    @Test
    public void testGeneratePing() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/ping.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(files).hasSize(40).map(File::toPath).contains(
                output.resolve(".gitignore"),
                output.resolve(".openapi-generator-ignore"),
                output.resolve(".openapi-generator/FILES"),
                output.resolve(".openapi-generator/VERSION"),
                output.resolve(".travis.yml"),
                output.resolve("build.gradle"),
                output.resolve("build.sbt"),
                output.resolve("docs/DefaultApi.md"),
                output.resolve("git_push.sh"),
                output.resolve("gradle.properties"),
                output.resolve("gradle/wrapper/gradle-wrapper.jar"),
                output.resolve("gradle/wrapper/gradle-wrapper.properties"),
                output.resolve("gradlew.bat"),
                output.resolve("gradlew"),
                output.resolve("pom.xml"),
                output.resolve("README.md"),
                output.resolve("settings.gradle"),
                output.resolve("api/openapi.yaml"),
                output.resolve("src/main/AndroidManifest.xml"),
                output.resolve("src/main/java/xyz/abcdef/api/DefaultApi.java"),
                output.resolve("src/main/java/xyz/abcdef/ApiCallback.java"),
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                output.resolve("src/main/java/xyz/abcdef/ApiException.java"),
                output.resolve("src/main/java/xyz/abcdef/ApiResponse.java"),
                output.resolve("src/main/java/xyz/abcdef/ServerVariable.java"),
                output.resolve("src/main/java/xyz/abcdef/auth/ApiKeyAuth.java"),
                output.resolve("src/main/java/xyz/abcdef/ServerConfiguration.java"),
                output.resolve("src/main/java/xyz/abcdef/auth/Authentication.java"),
                output.resolve("src/main/java/xyz/abcdef/auth/HttpBasicAuth.java"),
                output.resolve("src/main/java/xyz/abcdef/auth/HttpBearerAuth.java"),
                output.resolve("src/main/java/xyz/abcdef/Configuration.java"),
                output.resolve("src/main/java/xyz/abcdef/GzipRequestInterceptor.java"),
                output.resolve("src/main/java/xyz/abcdef/JSON.java"),
                output.resolve("src/main/java/xyz/abcdef/ProgressRequestBody.java"),
                output.resolve("src/main/java/xyz/abcdef/Pair.java"),
                output.resolve("src/main/java/xyz/abcdef/ProgressResponseBody.java"),
                output.resolve("src/main/java/xyz/abcdef/StringUtil.java"),
                output.resolve("src/test/java/xyz/abcdef/api/DefaultApiTest.java")
        );
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/DefaultApi.java")).content()
                .contains("public class DefaultApi");
    }

    @Test
    public void testComplexDefaultsGenerateValidJava() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setInputSpec("src/test/resources/bugs/issue_24993.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/ComplexDefaults.java"))
                .content()
                .contains(
                        "new ArrayList<>(Arrays.asList(new DefaultObject().name(\"first\").count(1).status(Status.ACTIVE), "
                                + "new DefaultObject().name(\"second\").count(2).status(Status.INACTIVE)))",
                        "new ArrayList<>(Arrays.asList(10l, 20l))",
                        "new DefaultObject().name(\"all-of\").count(3).status(Status.ACTIVE)",
                        "new ComplexDefaultsObjectOneOf(new DefaultObject().name(\"one-of\").count(4).status(Status.ACTIVE))",
                        "new ComplexDefaultsObjectAnyOf().name(\"any-of\").count(5).status(Status.INACTIVE)",
                        "java.util.Base64.getDecoder().decode(\"ZGVmYXVsdA==\")",
                        "private File binaryValue = null;")
                .containsPattern("new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*Arrays\\.asList\\s*\\(\\s*"
                        + "new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*Arrays\\.asList\\s*\\(\\s*"
                        + "\\\"h1\\\"\\s*,\\s*\\\"Header 1\\\"\\s*\\)\\s*\\)\\s*,\\s*"
                        + "new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*Arrays\\.asList\\s*\\(\\s*"
                        + "\\\"h2\\\"\\s*,\\s*\\\"Header 2\\\"\\s*\\)\\s*\\)\\s*\\)\\s*\\)")
                .doesNotContain("Arrays.asList(, )", "= {", "[B@");
    }

    @Test
    public void testNestedArrayDefaultDoesNotSeedAddItemWithDefault() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/petstore-with-fake-endpoints-models-for-testing-okhttp-gson.yaml",
                JavaClientCodegen.OKHTTP_GSON);

        assertThat(files.get("NestedArrayWithDefaultValues.java").toPath()).content()
                .containsPattern("private\\s+List\\s*<\\s*List\\s*<\\s*String\\s*>\\s*>\\s+nestedArray\\s*=\\s*"
                        + "new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*Arrays\\.asList\\s*\\(\\s*"
                        + "new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*Arrays\\.asList\\s*\\(\\s*"
                        + "\\\"h1\\\"\\s*,\\s*\\\"Header 1\\\"\\s*\\)\\s*\\)\\s*,")
                .containsPattern("if\\s*\\(\\s*this\\.nestedArray\\s*==\\s*null\\s*\\)\\s*\\{\\s*"
                        + "this\\.nestedArray\\s*=\\s*new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*\\)\\s*;")
                .doesNotContainPattern("this\\.nestedArray\\s*=\\s*new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*Arrays\\.asList\\s*\\(");
    }

    @Test
    public void testNestedArrayDefaultDoesNotSeedAddItemWithDefaultOkHttp() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/petstore-with-fake-endpoints-models-for-testing-okhttp-gson.yaml",
                JavaClientCodegen.OKHTTP);

        assertThat(files.get("NestedArrayWithDefaultValues.java").toPath()).content()
                .containsPattern("private\\s+List\\s*<\\s*List\\s*<\\s*String\\s*>\\s*>\\s+nestedArray\\s*=\\s*"
                        + "new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*Arrays\\.asList\\s*\\(\\s*"
                        + "new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*Arrays\\.asList\\s*\\(\\s*"
                        + "\\\"h1\\\"\\s*,\\s*\\\"Header 1\\\"\\s*\\)\\s*\\)\\s*,")
                .containsPattern("if\\s*\\(\\s*this\\.nestedArray\\s*==\\s*null\\s*\\)\\s*\\{\\s*"
                        + "this\\.nestedArray\\s*=\\s*new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*\\)\\s*;")
                .doesNotContainPattern("this\\.nestedArray\\s*=\\s*new\\s+ArrayList\\s*<\\s*>\\s*\\(\\s*Arrays\\.asList\\s*\\(");
    }

    @Test
    public void testJersey3NullableContainerDefaultIsDeclared() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/spring/petstore-with-fake-endpoints-models-for-testing.yaml",
                "jersey3",
                Map.of(JavaClientCodegen.OPENAPI_NULLABLE, true));

        validateJavaSourceFiles(List.copyOf(files.values()));
        assertThat(files.get("ContainerDefaultValue.java").toPath()).content()
                .contains("private JsonNullable<List<String>> nullableArrayWithDefault = "
                        + "JsonNullable.<List<String>>of(new ArrayList<>(Arrays.asList(\"foo\", \"bar\")));"
                )
                .contains("this.nullableArrayWithDefault = JsonNullable.<List<String>>of(new ArrayList<>());")
                .doesNotContain("this.nullableArrayWithDefault = JsonNullable.<List<String>>of(new ArrayList<>(Arrays.asList(");
    }

    @Test
    public void testJersey3NullableNullDefaultRemainsUndefined() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/bugs/issue_24993.yaml",
                "jersey3",
                Map.of(JavaClientCodegen.OPENAPI_NULLABLE, true));

        assertThat(files.get("ComplexDefaults.java").toPath()).content()
                .containsPattern("nullableObject\\s*=\\s*JsonNullable\\.<[^>]+>undefined\\(\\);")
                .containsPattern("nullableArrayWithNullDefault\\s*=\\s*JsonNullable\\.<List<String>>undefined\\(\\);")
                .doesNotContain("JsonNullable.<DefaultObject>of(null)")
                .doesNotContain("JsonNullable.<List<String>>of(null)");
    }

    @Test
    public void testJsonContentHeaderUsesJsonSerialization() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .setInputSpec("src/test/resources/3_1/java/json-header-content.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);

        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java"))
                .content()
                .contains("public String parameterToJsonString(Object param)");

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java"))
                .content()
                .contains(
                        "localVarHeaderParams.put(\"X-Json-Arg\", localVarApiClient.parameterToJsonString(xJsonArg));"
                )
                .doesNotContain(
                        "localVarHeaderParams.put(\"X-Json-Arg\", localVarApiClient.parameterToString(xJsonArg));"
                );
    }

    @Test
    public void testDynamicJsonContentHeaderUsesJsonSerialization() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .setInputSpec("src/test/resources/3_1/java/json-header-content.yaml")
                .addAdditionalProperty("dynamicOperations", true)
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);

        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java"))
                .content()
                .contains("if (param.getContent() != null && param.getContent().containsKey(\"application/json\")) {")
                .contains("public String parameterToJsonString(Object param) {\n        if (param == null) {\n            return \"\";\n        }")
                .contains("headerParams.put(param.getName(), parameterToJsonString(value));")
                .contains("headerParams.put(param.getName(), parameterToString(value));");

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java"))
                .content()
                .contains("paramMap.put(\"X-Json-Arg\", xJsonArg);")
                .contains("paramMap.put(\"X-Plain-Arg\", xPlainArg);");
    }

    @Test
    public void testJsonContentHeaderUsesJsonSerializationOkHttp() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP)
                .setInputSpec("src/test/resources/3_1/java/json-header-content.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);

        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java"))
                .content()
                .contains("public String parameterToJsonString(Object param)");

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java"))
                .content()
                .contains(
                        "localVarHeaderParams.put(\"X-Json-Arg\", localVarApiClient.parameterToJsonString(xJsonArg));"
                )
                .doesNotContain(
                        "localVarHeaderParams.put(\"X-Json-Arg\", localVarApiClient.parameterToString(xJsonArg));"
                )
                .contains(
                        "localVarHeaderParams.put(\"X-Plain-Arg\", localVarApiClient.parameterToString(xPlainArg));"
                );
    }

    @Test
    public void testDynamicJsonContentHeaderUsesJsonSerializationOkHttp() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP)
                .setInputSpec("src/test/resources/3_1/java/json-header-content.yaml")
                .addAdditionalProperty("dynamicOperations", true)
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);

        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java"))
                .content()
                .contains("if (param.getContent() != null && param.getContent().containsKey(\"application/json\")) {")
                .contains("headerParams.put(param.getName(), parameterToJsonString(value));")
                .contains("headerParams.put(param.getName(), parameterToString(value));");

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java"))
                .content()
                .contains("paramMap.put(\"X-Json-Arg\", xJsonArg);")
                .contains("paramMap.put(\"X-Plain-Arg\", xPlainArg);");
    }

    @Test
    public void testGeneratePingSomeObj() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "zz.yyyy.model.xxxx")
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "zz.yyyy.api.xxxx")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "zz.yyyy.invoker.xxxx")
                .addAdditionalProperty(AbstractJavaCodegen.BOOLEAN_GETTER_PREFIX, "is")
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .setInputSpec("src/test/resources/3_0/pingSomeObj.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/zz/yyyy/model/xxxx/SomeObj.java")).content()
                .contains("public class SomeObj", "Boolean isActive()");
        assertThat(files).hasSize(43).map(File::toPath).contains(
                output.resolve(".gitignore"),
                output.resolve(".openapi-generator-ignore"),
                output.resolve(".openapi-generator/FILES"),
                output.resolve(".openapi-generator/VERSION"),
                output.resolve(".travis.yml"),
                output.resolve("build.gradle"),
                output.resolve("build.sbt"),
                output.resolve("docs/PingApi.md"),
                output.resolve("docs/SomeObj.md"),
                output.resolve("git_push.sh"),
                output.resolve("gradle.properties"),
                output.resolve("gradle/wrapper/gradle-wrapper.jar"),
                output.resolve("gradle/wrapper/gradle-wrapper.properties"),
                output.resolve("gradlew.bat"),
                output.resolve("gradlew"),
                output.resolve("pom.xml"),
                output.resolve("README.md"),
                output.resolve("settings.gradle"),
                output.resolve("api/openapi.yaml"),
                output.resolve("src/main/AndroidManifest.xml"),
                output.resolve("src/main/java/zz/yyyy/api/xxxx/PingApi.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/ApiCallback.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/ApiClient.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/ApiException.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/ApiResponse.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/ServerConfiguration.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/ServerVariable.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/auth/ApiKeyAuth.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/auth/Authentication.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/auth/HttpBasicAuth.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/auth/HttpBearerAuth.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/Configuration.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/GzipRequestInterceptor.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/JSON.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/Pair.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/ProgressRequestBody.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/ProgressResponseBody.java"),
                output.resolve("src/main/java/zz/yyyy/invoker/xxxx/StringUtil.java"),
                output.resolve("src/main/java/zz/yyyy/model/xxxx/SomeObj.java"),
                output.resolve("src/test/java/zz/yyyy/api/xxxx/PingApiTest.java"),
                output.resolve("src/test/java/zz/yyyy/model/xxxx/SomeObjTest.java")
        );
    }

    @Test
    public void testJdkHttpClient() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/ping.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(files).hasSize(34);
        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/DefaultApi.java")).content().contains(
                "public class DefaultApi",
                "import java.net.http.HttpClient;",
                "import java.net.http.HttpRequest;",
                "import java.net.http.HttpResponse;"
        );
        assertThat(output.resolve("src/main/java/xyz/abcdef/ApiClient.java")).content().contains(
                "public class ApiClient",
                "import java.net.http.HttpClient;",
                "import java.net.http.HttpRequest;"
        );
    }

    @Test
    public void testJdkHttpClientWithUseBeanValidationEnabled() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_BEANVALIDATION, true)
                .addAdditionalProperty(JavaClientCodegen.USE_JAKARTA_EE, true)
                .setInputSpec("src/test/resources/3_1/issue-17485.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/UserApi.java")).content()
                .contains("@Pattern", "import jakarta.validation.constraints.*");
    }

    @Test
    public void testUseBeanValidationGeneratesEmailAnnotation() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(JavaClientCodegen.USE_BEANVALIDATION, true)
                .addAdditionalProperty(JavaClientCodegen.USE_JAKARTA_EE, true)
                .setInputSpec("src/test/resources/3_1/issue-17485.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        // format: email is validated with @Email (required, so @NotNull too); the constraint
        // package comes from the wildcard "import jakarta.validation.constraints.*"
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/User.java")).content()
                .contains("@Email", "@NotNull", "import jakarta.validation.constraints.*");
    }

    @Test
    public void testUseBeanValidationGeneratesEmailAnnotationWithJavax() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(JavaClientCodegen.USE_BEANVALIDATION, true)
                .addAdditionalProperty(JavaClientCodegen.USE_JAKARTA_EE, false)
                .setInputSpec("src/test/resources/3_1/issue-17485.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/User.java")).content()
                .contains("@Email", "import javax.validation.constraints.*");
    }

    @Test
    public void testWithoutBeanValidationDoesNotGenerateEmailAnnotation() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(JavaClientCodegen.USE_BEANVALIDATION, false)
                .setInputSpec("src/test/resources/3_1/issue-17485.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/User.java")).content()
                .doesNotContain("@Email");
    }

    @Test
    public void testJdkHttpClientWithAndWithoutDiscriminator() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .setInputSpec("src/test/resources/2_0/petstore-with-fake-endpoints-models-for-testing.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "true");
        List<File> files = generator.opts(configurator.toClientOptInput()).generate();

        assertThat(files).hasSize(153);
        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Dog.java")).content()
                .contains("import xyz.abcdef.invoker.JSON;");
    }

    @Test
    public void testJdkHttpAsyncClient() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.ASYNC_NATIVE, true)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setInputSpec("src/test/resources/3_0/pingSomeObj.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(files).hasSize(37);

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/PingApi.java")).content().contains(
                "public class PingApi",
                "import java.net.http.HttpClient;",
                "import java.net.http.HttpRequest;",
                "import java.net.http.HttpResponse;",
                "import java.util.concurrent.CompletableFuture;"
        );
        assertThat(output.resolve("src/main/java/xyz/abcdef/ApiClient.java")).content().contains(
                "public class ApiClient",
                "import java.net.http.HttpClient;",
                "import java.net.http.HttpRequest;"
        );
    }

    @Test
    public void testJdkHttpClientWithJackson3() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, true)
                .addAdditionalProperty(JavaClientCodegen.OPENAPI_NULLABLE, false)
                .setInputSpec("src/test/resources/3_0/ping.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/JSON.java")).content()
                .contains("import com.fasterxml.jackson.annotation.*;")
                .contains("import tools.jackson.databind.*;")
                .doesNotContain("import com.fasterxml.jackson.databind");
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/ApiClient.java")).content()
                .contains("import tools.jackson.databind.ObjectMapper;")
                .doesNotContain("import com.fasterxml.jackson.databind");
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/DefaultApi.java")).content()
                .contains("import tools.jackson.core.type.TypeReference;")
                .doesNotContain("import com.fasterxml.jackson.core.type.TypeReference");
        assertThat(output.resolve("pom.xml")).content()
                .contains("<groupId>tools.jackson.core</groupId>")
                .contains("<groupId>com.fasterxml.jackson.core</groupId>");
    }

    @Test
    public void testJdkHttpClientWithJackson3AndOpenApiNullable() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, true)
                .addAdditionalProperty(JavaClientCodegen.OPENAPI_NULLABLE, true)
                .setInputSpec("src/test/resources/3_0/ping.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/ApiClient.java")).content()
                .contains("import org.openapitools.jackson.nullable.JsonNullableJackson3Module;")
                .contains("new JsonNullableJackson3Module()")
                .doesNotContain("JsonNullableModule");
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/JSON.java")).content()
                .contains("import org.openapitools.jackson.nullable.JsonNullableJackson3Module;")
                .contains("new JsonNullableJackson3Module()")
                .doesNotContain("JsonNullableModule");
        assertThat(output.resolve("pom.xml")).content()
                .contains("jackson-databind-nullable");
    }

    @Test
    public void testApacheHttpClientWithJackson3() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.APACHE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, true)
                .addAdditionalProperty(JavaClientCodegen.OPENAPI_NULLABLE, true)
                .setInputSpec("src/test/resources/3_0/ping.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/ApiClient.java")).content()
                .contains("import tools.jackson.databind.*")
                .contains("import tools.jackson.databind.json.JsonMapper;")
                .contains("import org.openapitools.jackson.nullable.JsonNullableJackson3Module;")
                .contains("new JsonNullableJackson3Module()")
                .doesNotContain("import com.fasterxml.jackson.databind");
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/DefaultApi.java")).content()
                .contains("import tools.jackson.core.type.TypeReference;")
                .doesNotContain("import com.fasterxml.jackson.core.type.TypeReference");
        assertThat(output.resolve("pom.xml")).content()
                .contains("<groupId>tools.jackson.core</groupId>")
                .contains("<groupId>com.fasterxml.jackson.core</groupId>")
                .contains("jackson-databind-nullable");
    }

    @Test
    public void testRestAssuredWithJackson3() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.REST_ASSURED)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, "jackson")
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, true)
                .addAdditionalProperty(JavaClientCodegen.OPENAPI_NULLABLE, true)
                .setInputSpec("src/test/resources/3_0/ping.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/JacksonObjectMapper.java")).content()
                .contains("extends Jackson3Mapper")
                .contains("import io.restassured.path.json.mapper.factory.Jackson3ObjectMapperFactory;")
                .contains("import tools.jackson.databind.json.JsonMapper;")
                .contains("new JsonNullableJackson3Module()")
                .doesNotContain("com.fasterxml.jackson.databind")
                .doesNotContain("Jackson2");
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/RFC3339JavaTimeModule.java")).doesNotExist();
        assertThat(output.resolve("pom.xml")).content()
                .contains("<groupId>tools.jackson</groupId>")
                .contains("<rest-assured.version>6.0.1</rest-assured.version>")
                .contains("<groupId>com.fasterxml.jackson.core</groupId>")
                .doesNotContain("jackson-datatype-jsr310");
    }

    @Test
    public void testGradleJacksonAnnotationsVersion() throws IOException {
        SoftAssertions softly = new SoftAssertions();
        for (String library : List.of(REST_ASSURED, RESTEASY, VERTX)) {
            Map<String, File> files = generateFromContract("src/test/resources/3_0/ping.yaml", library,
                    Map.of(SERIALIZATION_LIBRARY, "jackson", USE_JACKSON_3, false),
                    configurator -> configurator.addGlobalProperty(SUPPORTING_FILES, "build.gradle"));
            List<String> lines = readGenerated(files, "build.gradle").lines().map(String::trim).collect(Collectors.toList());

            softly.assertThat(lines.stream().filter(line -> line.matches("jackson_annotations_version\\s*=.*")).collect(Collectors.toList()))
                    .as("%s build.gradle jackson-annotations version declaration", library)
                    .containsExactly("jackson_annotations_version = \"2.21\"");
            softly.assertThat(lines.stream().filter(line -> line.contains("jackson-annotations:")).collect(Collectors.toList()))
                    .as("%s build.gradle jackson-annotations dependency", library)
                    .isNotEmpty()
                    .allSatisfy(line -> assertThat(line)
                            .contains("jackson-annotations:$jackson_annotations_version\"")
                            .doesNotContain("$jackson_version"));
        }
        softly.assertAll();
    }

    @DataProvider
    public static Object[][] retrofit2JakartaAnnotationVersions() {
        return new Object[][]{{true, "2.1.1"}, {false, "1.3.5"}};
    }

    @Test(dataProvider = "retrofit2JakartaAnnotationVersions")
    public void testRetrofit2GradleJakartaAnnotationVersion(boolean useJakartaEe, String version) throws IOException {
        Map<String, File> files = generateFromContract("src/test/resources/3_0/ping.yaml", RETROFIT_2,
                Map.of(USE_JAKARTA_EE, useJakartaEe),
                configurator -> configurator.addGlobalProperty(SUPPORTING_FILES, "build.gradle"));
        List<String> lines = readGenerated(files, "build.gradle").lines().map(String::trim).collect(Collectors.toList());

        assertThat(lines.stream().filter(line -> line.startsWith("jakarta_annotation_version =")).collect(Collectors.toList()))
                .containsExactly("jakarta_annotation_version = \"" + version + "\"");
    }

    @Test
    public void testMicroprofileWithJackson3() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, "jackson")
                .addAdditionalProperty(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0")
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, true)
                .setInputSpec("src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        // jackson-annotations keeps the com.fasterxml.jackson.annotation package in Jackson 3; everything else moved
        for (File file : files) {
            if (file.getName().endsWith(".java")) {
                assertThat(file).content()
                        .doesNotContain("com.fasterxml.jackson.core")
                        .doesNotContain("com.fasterxml.jackson.databind")
                        .doesNotContain("com.fasterxml.jackson.datatype");
            }
        }
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/RFC3339InstantDeserializer.java")).content()
                .contains("import tools.jackson.databind.ext.javatime.deser.InstantDeserializer;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/RFC3339JavaTimeModule.java")).content()
                .contains("import tools.jackson.databind.module.SimpleModule;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/RFC3339DateFormat.java")).content()
                .contains("import tools.jackson.databind.util.StdDateFormat;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Pet.java")).content()
                .contains("import com.fasterxml.jackson.annotation.JsonProperty;");
        assertThat(output.resolve("pom.xml")).content()
                .contains("<groupId>tools.jackson.core</groupId>")
                .contains("<jackson.version>3.1.7</jackson.version>")
                .contains("<version>${jackson-annotations.version}</version>")
                .contains("<java.version>17</java.version>")
                .doesNotContain("jackson-datatype-jsr310");
    }

    @Test
    public void testMicroprofileWithJackson3UsesJackson3JsonDeserializeForSets() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, "jackson")
                .addAdditionalProperty(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0")
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, true)
                .setInputSpec("src/test/resources/3_0/issue_9848.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/UniqueArray.java")).content()
                .contains("import tools.jackson.databind.annotation.JsonDeserialize;")
                .contains("@JsonDeserialize(as = LinkedHashSet.class)")
                .doesNotContain("com.fasterxml.jackson.databind");
    }

    @Test
    public void testMicroprofileWithJackson3AndXml() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, "jackson")
                .addAdditionalProperty(CodegenConstants.WITH_XML, true)
                .addAdditionalProperty(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0")
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, true)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Pet.java")).content()
                .contains("import tools.jackson.dataformat.xml.annotation.*;")
                .doesNotContain("com.fasterxml.jackson.dataformat");
        assertThat(output.resolve("pom.xml")).content()
                .contains("<groupId>tools.jackson.dataformat</groupId>");
    }

    @Test
    public void testMicroprofileWithJackson2IsUnchanged() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, "jackson")
                .addAdditionalProperty(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0")
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/RFC3339InstantDeserializer.java")).content()
                .contains("import com.fasterxml.jackson.datatype.jsr310.deser.InstantDeserializer;")
                .doesNotContain("tools.jackson");
        assertThat(output.resolve("pom.xml")).content()
                .contains("<jackson.version>2.18.11</jackson.version>")
                .contains("jackson-datatype-jsr310")
                .doesNotContain("tools.jackson");
    }

    @Test(expectedExceptions = IllegalArgumentException.class,
            expectedExceptionsMessageRegExp = "useJackson3 for the microprofile library requires microprofileRestClientVersion=3.0")
    public void testMicroprofileWithJackson3RejectsJavaxRestClient() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, "jackson")
                .addAdditionalProperty(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "2.0")
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, true)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
    }

    @Test(expectedExceptions = IllegalArgumentException.class,
            expectedExceptionsMessageRegExp = "useJackson3 for the microprofile library requires serializationLibrary=jackson")
    public void testMicroprofileWithJackson3RejectsJsonb() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, "jsonb")
                .addAdditionalProperty(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0")
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, true)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
    }

    @Test(dataProvider = "springBoot4Jackson3Libraries")
    void supportsJackson3WithOpenApiNullableForSpringBoot4Libraries(String library) {
        String outputDir = newTempFolder().toString();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .addAdditionalProperty(USE_JACKSON_3, true)
                .addAdditionalProperty(USE_SPRING_BOOT4, true)
                .addAdditionalProperty(JavaClientCodegen.OPENAPI_NULLABLE, true)
                .setInputSpec("src/test/resources/3_0/java/autoset_constant.yaml")
                .setOutputDir(outputDir);

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(files).isNotEmpty();
        assertThat(new File(outputDir, "src/main/java/org/openapitools/client/ApiClient.java"))
                .content()
                .contains("JsonNullableJackson3Module");
    }

    @Test
    public void testOkHttpGsonValidatesStringEnumExcludedByNot() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .setInputSpec("src/test/resources/3_1/java/oneof-not-enum.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);

        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Other.java"))
                .content()
                .contains(
                        "if (jsonObj.get(\"kind\") != null",
                        "jsonObj.get(\"kind\").isJsonPrimitive()",
                        "jsonObj.get(\"kind\").getAsJsonPrimitive().isString()",
                        "\"known\".equals(jsonObj.get(\"kind\").getAsString())",
                        "matches a value disallowed by `not`"
                )
                .doesNotContain(
                        "jsonObj.get(\"not_schema\")"
                );
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/OtherWithEnumRef.java"))
                .content()
                .contains(
                        "if (jsonObj.get(\"kind\") != null",
                        "jsonObj.get(\"kind\").isJsonPrimitive()",
                        "jsonObj.get(\"kind\").getAsJsonPrimitive().isString()",
                        "\"known\".equals(jsonObj.get(\"kind\").getAsString())",
                        "matches a value disallowed by `not`"
                )
                .doesNotContain(
                        "jsonObj.get(\"not_schema\")"
                );
    }

    @Test
    public void testReferencedHeader() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/issue855.yaml");
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOpenAPI(openAPI);

        ApiResponse ok_200 = openAPI.getComponents().getResponses().get("OK_200");
        CodegenResponse response = codegen.fromResponse("200", ok_200);

        Assertions.assertEquals(response.headers.size(), 1);
        CodegenProperty header = response.headers.get(0);
        Assertions.assertEquals(header.dataType, "UUID");
        Assertions.assertEquals(header.baseName, "Request");
    }

    @Test
    public void testAuthorizationScopeValues_Issue392() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/issue392.yaml");

        final DefaultGenerator defaultGenerator = new DefaultGenerator();

        final ClientOptInput clientOptInput = new ClientOptInput();
        clientOptInput.openAPI(openAPI);
        clientOptInput.config(new JavaClientCodegen());

        defaultGenerator.opts(clientOptInput);
        final List<CodegenOperation> codegenOperations =
                defaultGenerator.processPaths(openAPI.getPaths()).get("Pet");

        // Verify GET only has 'read' scope
        final CodegenOperation getCodegenOperation =
                codegenOperations.stream()
                        .filter(it -> it.httpMethod.equals("GET"))
                        .collect(Collectors.toList())
                        .get(0);
        assertTrue(getCodegenOperation.hasAuthMethods);
        assertEquals(getCodegenOperation.authMethods.size(), 1);
        final List<Map<String, Object>> getScopes = getCodegenOperation.authMethods.get(0).scopes;
        assertEquals(getScopes.size(), 1, "GET scopes don't match. actual::" + getScopes);

        // POST operation should have both 'read' and 'write' scope on it
        final CodegenOperation postCodegenOperation =
                codegenOperations.stream()
                        .filter(it -> it.httpMethod.equals("POST"))
                        .collect(Collectors.toList())
                        .get(0);
        assertTrue(postCodegenOperation.hasAuthMethods);
        assertEquals(postCodegenOperation.authMethods.size(), 1);
        final List<Map<String, Object>> postScopes = postCodegenOperation.authMethods.get(0).scopes;
        assertEquals(postScopes.size(), 2, "POST scopes don't match. actual:" + postScopes);
    }

    @Test
    public void testAuthorizationScopeValues_Issue6733() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTEASY)
                .setValidateSpec(false)
                .setInputSpec("src/test/resources/3_0/regression-6734.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_TESTS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_DOCS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "true");
        // tests if NPE will crash generation when path in yaml arent provided
        generator.setGeneratorPropertyDefault(CodegenConstants.SUPPORTING_FILES, "false");
        generator.setGenerateMetadata(false);
        List<File> files = generator.opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        Assertions.assertEquals(files.size(), 1);
    }

    @Test
    public void testTypedAndNonTypedComposedSchemaGeneration_3_1() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTEASY)
                .setValidateSpec(false)
                .setInputSpec("src/test/resources/3_1/composed-schemas-with-and-without-type.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_TESTS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_DOCS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.SUPPORTING_FILES, "false");
        generator.setGenerateMetadata(false);
        List<File> files = generator.opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        Assertions.assertEquals(files.size(), 9);
    }

    @Test
    public void testMultiPartSpecifiesFileName_Issue17367() throws IOException {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTEASY)
                .setValidateSpec(false)
                .setInputSpec("src/test/resources/3_0/issue-17367.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_TESTS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_DOCS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.SUPPORTING_FILES, "true");
        generator.setGenerateMetadata(false);
        List<File> files = generator.opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        File apiClient = files.stream()
                .filter(f -> f.getName().equals("ApiClient.java"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("ApiClient.java not found"));
        var contents = Arrays.stream(Files.readString(apiClient.toPath(), StandardCharsets.UTF_8).split("\n"));
        // https://docs.jboss.org/resteasy/docs/6.2.5.Final/javadocs/org/jboss/resteasy/plugins/providers/multipart/MultipartFormDataOutput.html#addFormData(java.lang.String,java.lang.Object,jakarta.ws.rs.core.MediaType,java.lang.String)
        assertTrue(contents.anyMatch(l -> l.matches(
                ".*multipart\\.addFormData\\(param.getKey\\(\\),\\s*" +
                        "new\\s+FileInputStream\\(file\\),\\s*" +
                        "MediaType\\.APPLICATION_OCTET_STREAM_TYPE,\\s*" +
                        "file.getName\\(\\)\\);.*")));
    }

    @Test
    public void testAuthorizationsMethodsSizeWhenFiltered() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/issue4584.yaml");
        final ClientOptInput clientOptInput = new ClientOptInput().openAPI(openAPI).config(new JavaClientCodegen());
        final DefaultGenerator defaultGenerator = new DefaultGenerator();
        defaultGenerator.opts(clientOptInput);

        final List<CodegenOperation> codegenOperations = defaultGenerator.processPaths(openAPI.getPaths()).get("Pet");

        final CodegenOperation getCodegenOperation = codegenOperations.stream()
                .filter(it -> it.httpMethod.equals("GET"))
                .collect(Collectors.toList())
                .get(0);
        assertTrue(getCodegenOperation.hasAuthMethods);
        assertEquals(getCodegenOperation.authMethods.size(), 2);
    }

    @Test
    public void testFreeFormObjects() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/issue796.yaml");
        JavaClientCodegen codegen = new JavaClientCodegen();

        Schema<?> test1 = openAPI.getComponents().getSchemas().get("MapTest1");
        codegen.setOpenAPI(openAPI);
        CodegenModel cm1 = codegen.fromModel("MapTest1", test1);
        Assertions.assertEquals(cm1.getDataType(), "Map");
        Assertions.assertEquals(cm1.getParent(), "HashMap<String, Object>");
        Assertions.assertEquals(cm1.getClassname(), "MapTest1");

        Schema<?> test2 = openAPI.getComponents().getSchemas().get("MapTest2");
        codegen.setOpenAPI(openAPI);
        CodegenModel cm2 = codegen.fromModel("MapTest2", test2);
        Assertions.assertEquals(cm2.getDataType(), "Map");
        Assertions.assertEquals(cm2.getParent(), "HashMap<String, Object>");
        Assertions.assertEquals(cm2.getClassname(), "MapTest2");

        Schema<?> test3 = openAPI.getComponents().getSchemas().get("MapTest3");
        codegen.setOpenAPI(openAPI);
        CodegenModel cm3 = codegen.fromModel("MapTest3", test3);
        Assertions.assertEquals(cm3.getDataType(), "Map");
        Assertions.assertEquals(cm3.getParent(), "HashMap<String, Object>");
        Assertions.assertEquals(cm3.getClassname(), "MapTest3");

        Schema<?> other = openAPI.getComponents().getSchemas().get("OtherObj");
        codegen.setOpenAPI(openAPI);
        CodegenModel cm = codegen.fromModel("OtherObj", other);
        Assertions.assertEquals(cm.getDataType(), "Object");
        Assertions.assertEquals(cm.getClassname(), "OtherObj");
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/3589
     */
    @Test
    public void testSchemaMapping() throws IOException {
        final Path output = newTempFolder();
        final ClientOptInput clientOptInput = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTEASY)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setSchemaMappings(Map.of("TypeAlias", "foo.bar.TypeAlias"))
                .setGenerateAliasAsModel(true)
                .setInputSpec("src/test/resources/3_0/type-alias.yaml")
                .setOutputDir(output.toString().replace("\\", "/"))
                .toClientOptInput();

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_TESTS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_DOCS, "false");
        generator.setGenerateMetadata(false);
        List<File> files = generator.opts(clientOptInput).generate();

        validateJavaSourceFiles(files);
        Assertions.assertEquals(clientOptInput.getConfig().schemaMapping().get("TypeAlias"), "foo.bar.TypeAlias");
        assertThat(files).hasSize(1)
                .contains(output.resolve("src/main/java/org/openapitools/client/model/ParentType.java").toFile());

        File file = files.stream().filter(f -> f.getName().endsWith("ParentType.java")).findFirst().get();
        String parentTypeContents = Files.readString(file.toPath());

        final Pattern FIELD_PATTERN = Pattern.compile(".* private (.*?) typeAlias;.*", Pattern.DOTALL);
        Matcher fieldMatcher = FIELD_PATTERN.matcher(parentTypeContents);
        Assertions.assertTrue(fieldMatcher.matches());

        // this is the type of the field 'typeAlias'. With a working schemaMapping it should
        // be 'foo.bar.TypeAlias' or just 'TypeAlias'
        Assertions.assertEquals(fieldMatcher.group(1), "foo.bar.TypeAlias");
    }

    @Test
    public void testBearerAuth() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/pingBearerAuth.yaml");

        List<CodegenSecurity> security = new JavaClientCodegen().fromSecurity(openAPI.getComponents().getSecuritySchemes());

        assertThat(security).hasSize(1)
                .first()
                .hasFieldOrPropertyWithValue("isBasic", Boolean.TRUE)
                .hasFieldOrPropertyWithValue("isBasicBasic", Boolean.FALSE)
                .hasFieldOrPropertyWithValue("isBasicBearer", Boolean.TRUE);
    }

    @Test
    public void testVertXAuthInfoWithHyphenSeparatedSecurityScheme() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.VERTX)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/ping-with-hyphen-separated-security-scheme.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        // Test that hyphen-separated security scheme names does not
        // break the Java VertX client code generation
        validateJavaSourceFiles(files);

        // Test that the name was correctly transformed to camelCase
        // starting with an uppercase letter
        assertThat(output.resolve("src/main/java/xyz/abcdef/ApiClient.java")).content()
                .contains(
                        "public static class AuthInfo {",
                        "public void addHyphenatedNameTestAuthentication(String bearerToken) {",
                        "public static AuthInfo forHyphenatedNameTestAuthentication(String bearerToken) {"
                );
    }

    private CodegenProperty codegenPropertyWithArrayOfIntegerValues() {
        CodegenProperty array = new CodegenProperty();
        final CodegenProperty items = new CodegenProperty();
        items.setAllowableValues(new HashMap<>(Map.of("values", Collections.singletonList(1))));
        items.dataType = "Integer";
        array.setItems(items);
        array.dataType = "Array";
        array.mostInnerItems = items;
        return array;
    }

    private CodegenParameter createPathParam(String name) {
        CodegenParameter codegenParameter = createStringParam(name);
        codegenParameter.isPathParam = true;
        return codegenParameter;
    }

    private CodegenParameter createQueryParam(String name, boolean required) {
        CodegenParameter codegenParameter = createStringParam(name);
        codegenParameter.isQueryParam = true;
        codegenParameter.required = required;
        return codegenParameter;
    }

    private CodegenParameter createStringParam(String name) {
        CodegenParameter codegenParameter = new CodegenParameter();
        codegenParameter.paramName = name;
        codegenParameter.baseName = name;
        codegenParameter.dataType = "String";
        return codegenParameter;
    }

    @Test
    public void escapeName() {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        assertEquals(codegen.toApiVarName("Default"), "_default");
        assertEquals(codegen.toApiVarName("int"), "_int");
        assertEquals(codegen.toApiVarName("pony"), "pony");
    }

    @Test
    public void testAnyType() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/any_type.yaml");
        JavaClientCodegen codegen = new JavaClientCodegen();

        Schema<?> test1 = openAPI.getComponents().getSchemas().get("AnyValueModel");
        codegen.setOpenAPI(openAPI);
        CodegenModel cm1 = codegen.fromModel("AnyValueModel", test1);
        Assertions.assertEquals(cm1.getClassname(), "AnyValueModel");

        final CodegenProperty property1 = cm1.allVars.get(0);
        Assertions.assertEquals(property1.baseName, "any_value");
        Assertions.assertEquals(property1.dataType, "Object");
        Assertions.assertTrue(property1.isPrimitiveType);
        Assertions.assertFalse(property1.isContainer);
        Assertions.assertFalse(property1.isFreeFormObject);
        Assertions.assertTrue(property1.isAnyType);

        final CodegenProperty property2 = cm1.allVars.get(1);
        Assertions.assertEquals(property2.baseName, "any_value_with_desc");
        Assertions.assertEquals(property2.dataType, "Object");
        Assertions.assertFalse(property2.required);
        Assertions.assertTrue(property2.isPrimitiveType);
        Assertions.assertFalse(property2.isContainer);
        Assertions.assertFalse(property2.isFreeFormObject);
        Assertions.assertTrue(property2.isAnyType);

        final CodegenProperty property3 = cm1.allVars.get(2);
        Assertions.assertEquals(property3.baseName, "any_value_nullable");
        Assertions.assertEquals(property3.dataType, "Object");
        Assertions.assertFalse(property3.required);
        Assertions.assertTrue(property3.isPrimitiveType);
        Assertions.assertFalse(property3.isContainer);
        Assertions.assertFalse(property3.isFreeFormObject);
        Assertions.assertTrue(property3.isAnyType);

        Schema<?> test2 = openAPI.getComponents().getSchemas().get("AnyValueModelInline");
        codegen.setOpenAPI(openAPI);
        CodegenModel cm2 = codegen.fromModel("AnyValueModelInline", test2);
        Assertions.assertEquals(cm2.getClassname(), "AnyValueModelInline");

        final CodegenProperty cp1 = cm2.vars.get(0);
        Assertions.assertEquals(cp1.baseName, "any_value");
        Assertions.assertEquals(cp1.dataType, "Object");
        Assertions.assertFalse(cp1.required);
        Assertions.assertTrue(cp1.isPrimitiveType);
        Assertions.assertFalse(cp1.isContainer);
        Assertions.assertFalse(cp1.isFreeFormObject);
        Assertions.assertTrue(cp1.isAnyType);

        final CodegenProperty cp2 = cm2.vars.get(1);
        Assertions.assertEquals(cp2.baseName, "any_value_with_desc");
        Assertions.assertEquals(cp2.dataType, "Object");
        Assertions.assertFalse(cp2.required);
        Assertions.assertTrue(cp2.isPrimitiveType);
        Assertions.assertFalse(cp2.isContainer);
        Assertions.assertFalse(cp2.isFreeFormObject);
        Assertions.assertTrue(cp2.isAnyType);

        final CodegenProperty cp3 = cm2.vars.get(2);
        Assertions.assertEquals(cp3.baseName, "any_value_nullable");
        Assertions.assertEquals(cp3.dataType, "Object");
        Assertions.assertFalse(cp3.required);
        Assertions.assertTrue(cp3.isPrimitiveType);
        Assertions.assertFalse(cp3.isContainer);
        Assertions.assertFalse(cp3.isFreeFormObject);
        Assertions.assertTrue(cp3.isAnyType);

        // map
        // Should allow in any type including map, https://github.com/swagger-api/swagger-parser/issues/1603
        final CodegenProperty cp4 = cm2.vars.get(3);
        Assertions.assertEquals(cp4.baseName, "map_free_form_object");
        Assertions.assertEquals(cp4.dataType, "Map<String, Object>");
        Assertions.assertFalse(cp4.required);
        Assertions.assertTrue(cp4.isPrimitiveType);
        Assertions.assertTrue(cp4.isContainer);
        Assertions.assertTrue(cp4.isMap);
        Assertions.assertTrue(cp4.isFreeFormObject);
        Assertions.assertFalse(cp4.isAnyType);
        Assertions.assertFalse(cp4.isModel);

        // Should allow in any type including map, https://github.com/swagger-api/swagger-parser/issues/1603
        final CodegenProperty cp5 = cm2.vars.get(4);
        Assertions.assertEquals(cp5.baseName, "map_any_value_with_desc");
        Assertions.assertEquals(cp5.dataType, "Map<String, Object>");
        Assertions.assertFalse(cp5.required);
        Assertions.assertTrue(cp5.isPrimitiveType);
        Assertions.assertTrue(cp5.isContainer);
        Assertions.assertTrue(cp5.isMap);
        Assertions.assertTrue(cp5.isFreeFormObject);
        Assertions.assertFalse(cp5.isAnyType);
        Assertions.assertFalse(cp5.isModel);

        // Should allow in any type including map, https://github.com/swagger-api/swagger-parser/issues/1603
        final CodegenProperty cp6 = cm2.vars.get(5);
        Assertions.assertEquals(cp6.baseName, "map_any_value_nullable");
        Assertions.assertEquals(cp6.dataType, "Map<String, Object>");
        Assertions.assertFalse(cp6.required);
        Assertions.assertTrue(cp6.isPrimitiveType);
        Assertions.assertTrue(cp6.isContainer);
        Assertions.assertTrue(cp6.isMap);
        Assertions.assertTrue(cp6.isFreeFormObject);
        Assertions.assertFalse(cp6.isAnyType);

        // array
        // Should allow in any type including array, https://github.com/swagger-api/swagger-parser/issues/1603
        final CodegenProperty cp7 = cm2.vars.get(6);
        Assertions.assertEquals(cp7.baseName, "array_any_value");
        Assertions.assertEquals(cp7.dataType, "List<Object>");
        Assertions.assertFalse(cp7.required);
        Assertions.assertTrue(cp7.isPrimitiveType);
        Assertions.assertTrue(cp7.isContainer);
        Assertions.assertTrue(cp7.isArray);
        Assertions.assertFalse(cp7.isFreeFormObject);
        Assertions.assertFalse(cp7.isAnyType);

        // Should allow in any type including array, https://github.com/swagger-api/swagger-parser/issues/1603
        final CodegenProperty cp8 = cm2.vars.get(7);
        Assertions.assertEquals(cp8.baseName, "array_any_value_with_desc");
        Assertions.assertEquals(cp8.dataType, "List<Object>");
        Assertions.assertFalse(cp8.required);
        Assertions.assertTrue(cp8.isPrimitiveType);
        Assertions.assertTrue(cp8.isContainer);
        Assertions.assertTrue(cp8.isArray);
        Assertions.assertFalse(cp8.isFreeFormObject);
        Assertions.assertFalse(cp8.isAnyType);

        // Should allow in any type including array, https://github.com/swagger-api/swagger-parser/issues/1603
        final CodegenProperty cp9 = cm2.vars.get(8);
        Assertions.assertEquals(cp9.baseName, "array_any_value_nullable");
        Assertions.assertEquals(cp9.dataType, "List<Object>");
        Assertions.assertFalse(cp9.required);
        Assertions.assertTrue(cp9.isPrimitiveType);
        Assertions.assertTrue(cp9.isContainer);
        Assertions.assertTrue(cp9.isArray);
        Assertions.assertFalse(cp9.isFreeFormObject);
        Assertions.assertFalse(cp9.isAnyType);
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/4803
     * <p>
     * UPDATE: the following test has been ignored due to https://github.com/OpenAPITools/openapi-generator/pull/11081/
     * We will contact the contributor of the following test to see if the fix will break their use cases and
     * how we can fix it accordingly.
     */
    @Test(enabled = false)
    public void testRestTemplateFormMultipart() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/form-multipart-binary-array.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/MultipartApi.java")).content()
                .contains(
                        "multipartArrayWithHttpInfo(List<File> files)",
                        "formParams.addAll(\"files\","
                                + " files.stream().map(FileSystemResource::new).collect(Collectors.toList()));",

                        // mixed
                        "multipartMixedWithHttpInfo(File file, MultipartMixedMarker marker)",
                        "formParams.add(\"file\", new FileSystemResource(file));",

                        // single file
                        "multipartSingleWithHttpInfo(File file)",
                        "formParams.add(\"file\", new FileSystemResource(file));"
                );
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/4803
     * <p>
     * UPDATE: the following test has been ignored due to https://github.com/OpenAPITools/openapi-generator/pull/11081/
     * We will contact the contributor of the following test to see if the fix will break their use cases and
     * how we can fix it accordingly.
     */
    @Test(enabled = false)
    public void testWebClientFormMultipart() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/form-multipart-binary-array.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/MultipartApi.java")).content()
                .contains(
                        // multiple files
                        "multipartArray(List<File> files)",
                        "formParams.addAll(\"files\","
                                + " files.stream().map(FileSystemResource::new).collect(Collectors.toList()));",

                        // mixed
                        "multipartMixed(File file, MultipartMixedMarker marker)",
                        "formParams.add(\"file\", new FileSystemResource(file));",

                        // single file
                        "multipartSingle(File file)",
                        "formParams.add(\"file\", new FileSystemResource(file));"
                );
    }

    @Test
    public void shouldGenerateBlockingAndNoBlockingOperationsForWebClient() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.WEBCLIENT_BLOCKING_OPERATIONS, true)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setInputSpec("src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        DefaultGenerator generator = new DefaultGenerator();
        Map<String, File> files = generator.opts(configurator.toClientOptInput()).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("StoreApi.java"))
                .assertMethod("getInventory")
                .hasReturnType(
                        "Mono<Map<String, Integer>>") // explicit 'x-webclient-blocking: false' which overrides
                // global config
                .toFileAssert()
                .assertMethod("placeOrder")
                .hasReturnType("Order"); // use global config

        JavaFileAssert.assertThat(files.get("PetApi.java"))
                .assertMethod("findPetsByStatus")
                .hasReturnType(
                        "List<Pet>"); // explicit 'x-webclient-blocking: true' which overrides global config
    }

    @Test
    public void testAllowModelWithNoProperties() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .setInputSpec("src/test/resources/2_0/emptyBaseModel.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/RealCommand.java"))
                .content().contains("class RealCommand {");
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Command.java"))
                .content().contains("class Command {");
        assertThat(files).hasSize(49).contains(
                output.resolve("src/main/java/org/openapitools/client/model/RealCommand.java").toFile(),
                output.resolve("src/main/java/org/openapitools/client/model/Command.java").toFile()
        );
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/6715
     * <p>
     * UPDATE: the following test has been ignored due to https://github.com/OpenAPITools/openapi-generator/pull/11081/
     * We will contact the contributor of the following test to see if the fix will break their use cases and
     * how we can fix it accordingly.
     */
    @Test(enabled = false)
    public void testRestTemplateWithUseAbstractionForFiles() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_ABSTRACTION_FOR_FILES, true)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setInputSpec("src/test/resources/3_0/form-multipart-binary-array.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("/src/main/java/xyz/abcdef/api/MultipartApi.java")).content().contains(
                // multiple files
                "multipartArray(java.util.Collection<org.springframework.core.io.Resource> files)",
                "multipartArrayWithHttpInfo(java.util.Collection<org.springframework.core.io.Resource>"
                        + " files)",
                "formParams.addAll(\"files\", files.stream().collect(Collectors.toList()));",

                // mixed
                "multipartMixed(org.springframework.core.io.Resource file, MultipartMixedMarker marker)",
                "multipartMixedWithHttpInfo(org.springframework.core.io.Resource file, MultipartMixedMarker"
                        + " marker)",
                "formParams.add(\"file\", file);",

                // single file
                "multipartSingle(org.springframework.core.io.Resource file)",
                "multipartSingleWithHttpInfo(org.springframework.core.io.Resource file)",
                "formParams.add(\"file\", file);"
        );
    }

    @Test
    void testNotDuplicateOauth2FlowsScopes() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/issue_7614.yaml");
        final ClientOptInput clientOptInput = new ClientOptInput().openAPI(openAPI).config(new JavaClientCodegen());
        final DefaultGenerator defaultGenerator = new DefaultGenerator();
        defaultGenerator.opts(clientOptInput);

        final Map<String, List<CodegenOperation>> paths = defaultGenerator.processPaths(openAPI.getPaths());

        final List<CodegenOperation> codegenOperations = paths.values().stream().flatMap(Collection::stream).collect(Collectors.toList());
        final CodegenOperation getWithBasicAuthAndOauth = getByOperationId(codegenOperations, "getWithBasicAuthAndOauth");
        List<CodegenSecurity> sortedAuthMethods = new ArrayList<>(getWithBasicAuthAndOauth.authMethods);
        sortedAuthMethods.sort(Comparator.comparing(am -> am.name));
        assertEquals(sortedAuthMethods.size(), 3);
        assertEquals(sortedAuthMethods.get(0).name, "basic_auth");

        final Map<String, Object> passwordFlowScope = sortedAuthMethods.get(1).scopes.get(0);
        assertEquals(passwordFlowScope.get("scope"), "something:create");
        assertEquals(passwordFlowScope.get("description"), "create from password flow");

        final Map<String, Object> clientCredentialsFlow = sortedAuthMethods.get(2).scopes.get(0);
        assertEquals(clientCredentialsFlow.get("scope"), "something:create");
        assertEquals(clientCredentialsFlow.get("description"), "create from client credentials flow");

        final CodegenOperation getWithOauthAuth = getByOperationId(codegenOperations, "getWithOauthAuth");
        List<CodegenSecurity> sortedOauthAuthMethods = new ArrayList<>(getWithOauthAuth.authMethods);
        sortedOauthAuthMethods.sort(Comparator.comparing(am -> am.name));
        assertEquals(sortedOauthAuthMethods.size(), 2);

        final Map<String, Object> passwordFlow = sortedOauthAuthMethods.get(0).scopes.get(0);
        assertEquals(passwordFlow.get("scope"), "something:create");
        assertEquals(passwordFlow.get("description"), "create from password flow");

        final Map<String, Object> clientCredentialsCreateFlow = sortedOauthAuthMethods.get(1).scopes.get(0);
        assertEquals(clientCredentialsCreateFlow.get("scope"), "something:create");
        assertEquals(clientCredentialsCreateFlow.get("description"), "create from client credentials flow");

        final Map<String, Object> clientCredentialsProcessFlow = sortedOauthAuthMethods.get(1).scopes.get(1);
        assertEquals(clientCredentialsProcessFlow.get("scope"), "something:process");
        assertEquals(clientCredentialsProcessFlow.get("description"), "process from client credentials flow");
    }

    private CodegenOperation getByOperationId(List<CodegenOperation> codegenOperations, String operationId) {
        return getByCriteria(codegenOperations, (co) -> co.operationId.equals(operationId))
                .orElseThrow(
                        () -> new IllegalStateException(
                                String.format(Locale.ROOT, "Operation with id [%s] does not exist", operationId)
                        )
                );
    }

    private Optional<CodegenOperation> getByCriteria(List<CodegenOperation> codegenOperations, Predicate<CodegenOperation> filter) {
        return codegenOperations.stream()
                .filter(filter)
                .findFirst();
    }

    @Test
    public void testCustomMethodParamsAreCamelizedWhenUsingFeign() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(FEIGN)
                .setInputSpec("src/test/resources/3_0/issue_7791.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        final ClientOptInput clientOptInput = configurator.toClientOptInput();
        DefaultGenerator generator = new DefaultGenerator();
        List<File> files = generator.opts(clientOptInput).generate();

        validateJavaSourceFiles(files);
        var defaultApiFile = output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java");
        assertThat(files).contains(defaultApiFile.toFile());
        assertThat(defaultApiFile).content()
                .doesNotContain("event_id")
                .contains(
                        "@RequestLine(\"POST /events/{eventId}:undelete\")",
                        // baseName is kept for form parameters
                        "@Param(\"some_file\") @javax.annotation.Nullable File someFile"
                );
    }

    /**
     * see https://github.com/OpenAPITools/openapi-generator/issues/19895
     */
    @Test
    public void testCharsetInContentTypeCorrectlyEncodedForFeignApi_issue19895() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(FEIGN)
                .setInputSpec("src/test/resources/3_0/issue_19895.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        final ClientOptInput clientOptInput = configurator.toClientOptInput();
        DefaultGenerator generator = new DefaultGenerator();
        List<File> files = generator.opts(clientOptInput).generate();

        validateJavaSourceFiles(files);
        var defaultApiFile = output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java");
        assertThat(files).contains(defaultApiFile.toFile());
        assertThat(defaultApiFile).content()
                .doesNotContain(
                        "Content-Type: application/json;charset&#x3D;utf-8",
                        "Accept: application/json;charset&#x3D;utf-8")
                .contains(
                        "Content-Type: application/json;charset=utf-8",
                        "Accept: application/json;charset=utf-8"
                );
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/6715
     */
    @Test
    public void testWebClientWithUseAbstractionForFiles() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_ABSTRACTION_FOR_FILES, true)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setInputSpec("src/test/resources/3_0/form-multipart-binary-array.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/MultipartApi.java"),
                // multiple files
                "multipartArray(@javax.annotation.Nullable java.util.Collection<org.springframework.core.io.Resource> files)",
                "formParams.addAll(\"files\", files.stream().collect(Collectors.toList()));",

                // mixed
                "multipartMixed(@javax.annotation.Nonnull MultipartMixedStatus status, @javax.annotation.Nonnull org.springframework.core.io.Resource _file, @javax.annotation.Nullable MultipartMixedRequestMarker marker, @javax.annotation.Nullable List<MultipartMixedStatus> statusArray)",
                "formParams.add(\"file\", _file);",

                // single file
                "multipartSingle(@javax.annotation.Nullable org.springframework.core.io.Resource _file)",
                "formParams.add(\"file\", _file);"
       );
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/8352
     */
    @Test
    public void testRestTemplateWithFreeFormInQueryParameters() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/issue8352.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(output.resolve("src/main/java/xyz/abcdef/ApiClient.java")).content()
                .contains("value instanceof Map");
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/8352
     */
    @Test
    public void testWebClientWithFreeFormInQueryParameters() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/issue8352.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        final List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/ApiClient.java")).content()
                .contains("value instanceof Map");
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/11242
     */
    @Test
    public void testNativeClientWhiteSpacePathParamEncoding() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/issue11242.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(files).hasSize(37);
        assertFileContains(output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "public static String urlEncode(String s) { return URLEncoder.encode(s,"
                        + " UTF_8).replaceAll(\"\\\\+\", \"%20\"); }"
        );
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/4808
     */
    @Test
    public void testNativeClientExplodedQueryParamObject() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/issue4808.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(files).hasSize(40);
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/DefaultApi.java")).content()
                .contains(
                        "localVarQueryParams.addAll(ApiClient.parameterToPairs(\"since\", queryObject.getSince()));",
                        "localVarQueryParams.addAll(ApiClient.parameterToPairs(\"sinceBuild\", queryObject.getSinceBuild()));",
                        "localVarQueryParams.addAll(ApiClient.parameterToPairs(\"maxBuilds\", queryObject.getMaxBuilds()));",
                        "localVarQueryParams.addAll(ApiClient.parameterToPairs(\"maxWaitSecs\", queryObject.getMaxWaitSecs()));"
                );
    }

    @Test
    public void testDefaultMicroprofileRestClientVersion() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(files).contains(output.resolve("pom.xml").toFile());
        assertThat(output.resolve("src/main/java/org/openapitools/client/api/PetApi.java")).content()
                .contains("import javax.");
        assertThat(output.resolve("pom.xml")).content()
                .contains(
                        "<microprofile.rest.client.api.version>2.0</microprofile.rest.client.api.version>",
                        "<smallrye.rest.client.version>1.2.1</smallrye.rest.client.version>",
                        "<java.version>1.8</java.version>"
                );
    }

    @Test
    public void testMicroprofileRestClientVersion_1_4_1() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setAdditionalProperties(Map.of(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "1.4.1"))
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(files).contains(output.resolve("pom.xml").toFile());
        assertThat(output.resolve("src/main/java/org/openapitools/client/api/PetApi.java")).content()
                .contains("import javax.");
        assertThat(output.resolve("pom.xml")).content()
                .contains(
                        "<microprofile.rest.client.api.version>1.4.1</microprofile.rest.client.api.version>",
                        "<smallrye.rest.client.version>1.2.1</smallrye.rest.client.version>",
                        "<java.version>1.8</java.version>"
                );
    }

    @Test(
            expectedExceptions = IllegalArgumentException.class,
            expectedExceptionsMessageRegExp =
                    "Version incorrectVersion of MicroProfile Rest Client is not supported or incorrect."
                            + " Supported versions are 1.4.1, 2.0, 3.0"
    )
    public void testMicroprofileRestClientIncorrectVersion() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setAdditionalProperties(Map.of(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "incorrectVersion"))
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        fail("Expected an exception that did not occur");
    }

    @Test
    public void testMicroprofileRestClientVersion_3_0() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setAdditionalProperties(Map.of(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0"))
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(files).contains(output.resolve("pom.xml").toFile());
        assertThat(output.resolve("src/main/java/org/openapitools/client/api/PetApi.java")).content()
                .contains("import jakarta.");
        assertThat(output.resolve("pom.xml")).content()
                .contains(
                        "<microprofile.rest.client.api.version>3.0</microprofile.rest.client.api.version>",
                        "<jersey.mp.rest.client.version>3.0.4</jersey.mp.rest.client.version>",
                        "<java.version>11</java.version>"
                );
    }

    @Test
    public void testMicroprofileGenerateCorrectJsonbCreator_issue12622() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setAdditionalProperties(Map.of(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0"))
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .setInputSpec("src/test/resources/bugs/issue_12622.json")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate()
                .stream().collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("Foo.java"))
                .assertConstructor("String", "Integer")
                .hasParameter("b")
                .assertParameterAnnotations()
                .containsWithNameAndAttributes(
                        "JsonbProperty", ImmutableMap.of("value", "\"b\"", "nillable", "true"))
                .toParameter()
                .toConstructor()
                .hasParameter("c")
                .assertParameterAnnotations()
                .containsWithNameAndAttributes("JsonbProperty", ImmutableMap.of("value", "\"c\""));
    }

    @Test
    public void testMicroprofileGenerateCorrectJacksonGenerator_issue18336() throws Exception {
        Map<String, Object> properties = new HashMap<>();
        properties.put(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0");
        properties.put(CodegenConstants.SERIALIZATION_LIBRARY, JavaClientCodegen.SERIALIZATION_LIBRARY_JACKSON);

        File output = Files.createTempDirectory("test").toFile();
        output.deleteOnExit();

        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setAdditionalProperties(properties)
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .setInputSpec("src/test/resources/bugs/issue_18336.yaml")
                .setOutputDir(output.getAbsolutePath().replace("\\", "/"));

        final ClientOptInput clientOptInput = configurator.toClientOptInput();
        DefaultGenerator generator = new DefaultGenerator();
        Map<String, File> files = generator.opts(clientOptInput).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("Pet.java"))
                .assertConstructor("String")
                .assertConstructorAnnotations()
                .containsWithName("JsonCreator")
                .toConstructor()
                .hasParameter("name")
                .assertParameterAnnotations()
                .containsWithNameAndAttributes("JsonProperty", ImmutableMap.of("value", "JSON_PROPERTY_NAME", "required", "true"));
    }

    @Test
    public void testJavaClientDefaultValues_issueNoNumber() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setAdditionalProperties(Map.of(JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0"))
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setOutputDir(output.toString().replace("\\", "/"))
                .setInputSpec("src/test/resources/bugs/java-codegen-empty-array-as-default-value/issue_wrong-default.yaml");

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate()
                .stream().collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("DefaultValuesType.java"))
                .assertProperty("stringDefault")
                .asString().endsWith("= new ArrayList<>();");
        JavaFileAssert.assertThat(files.get("DefaultValuesType.java"))
                .assertProperty("stringDefault2")
                .asString().endsWith("= new ArrayList<>(Arrays.asList(\"Hallo\", \"Huhu\"));");
        JavaFileAssert.assertThat(files.get("DefaultValuesType.java"))
                .assertProperty("objectDefault")
                .asString().endsWith("= new ArrayList<>();");
    }

    @Test
    public void testObjectDefaultWithEnumProperty_issue24298() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setInputSpec("src/test/resources/bugs/issue_24298.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        // The `format` field's default is an OutputFormat whose `order` property is an inline enum. It must
        // be rendered as the enum constant, not a raw quoted string, otherwise the code does not compile (#24298).
        JavaFileAssert.assertThat(files.get("Formatter.java"))
                .assertProperty("format")
                .asString()
                .contains("new OutputFormat().order(OutputFormat.OrderEnum.SIMILARITY).limit(10)");
    }

    @Test
    public void testDiscriminatorPropertyRefToEnumDoesNotEmitInvalidDefault_issue24874() {
        Map<String, File> files = generateFromContract("src/test/resources/bugs/issue_24874.yaml", OKHTTP_GSON,
                Map.of(MODEL_NAME_PREFIX, "Stock"));

        // CategoryEvent.category is a discriminator property that is a `$ref` to another schema's
        // (CategorySource) inline enum property, not to a named enum schema and not an inline enum
        // itself. There is no enum type at this use site to qualify the discriminator mapping value
        // with, so no default must be emitted here; previously this rendered the uncompilable
        // `this.category = String.ARCHIVE;` (see #24874).
        JavaFileAssert.assertThat(files.get("StockArchiveCategoryEvent.java"))
                .fileDoesNotContain("String.ARCHIVE");
        JavaFileAssert.assertThat(files.get("StockOrdinaryCategory.java"))
                .assertProperty("category")
                .asString()
                .contains("CategoryEnum category = CategoryEnum.ARCHIVE");
    }

    @Test
    public void testWebClientJsonCreatorWithNullable_issue12790() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setAdditionalProperties(Map.of(AbstractJavaCodegen.OPENAPI_NULLABLE, "true"))
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setInputSpec("src/test/resources/bugs/issue_12790.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("TestObject.java"))
                .printFileContent()
                .assertConstructor("String", "String")
                .bodyContainsLines(
                        "this.nullableProperty = nullableProperty == null ? JsonNullable.<String>undefined() :"
                                + " JsonNullable.of(nullableProperty);",
                        "this.notNullableProperty = notNullableProperty;");
    }

    @Test
    public void testRestTemplateResponseTypeWithUseAbstractionForFiles() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_ABSTRACTION_FOR_FILES, true)
                .setInputSpec("src/test/resources/3_0/issue13146_file_abstraction_response.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/ResourceApi.java")).content()
                .contains(
                        "org.springframework.core.io.Resource resourceInResponse()",
                        "ResponseEntity<org.springframework.core.io.Resource> resourceInResponseWithHttpInfo()",
                        "ParameterizedTypeReference<org.springframework.core.io.Resource> localReturnType = new"
                                + " ParameterizedTypeReference<org.springframework.core.io.Resource>()"
                );
    }

    @Test(dataProvider = "supportedLibraries")
    void testExtraAnnotations(Library library) {
        final Path output = newTempFolder();
        final String outputPath = output.toString().replace('\\', '/');
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library.value)
                .setAdditionalProperties(Map.of(CXFServerFeatures.LOAD_TEST_DATA_FROM_FILE, "true"))
                .setInputSpec("src/test/resources/3_0/issue_11772.yml")
                .setOutputDir(outputPath);

        final DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_TESTS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_DOCS, "false");
        generator.opts(configurator.toClientOptInput()).generate();

        TestUtils.assertExtraAnnotationFiles(outputPath + "/src/main/java/org/openapitools/client/model");
    }

    /**
     * See https://github.com/OpenAPITools/openapi-generator/issues/11340
     */
    @Test
    public void testReferencedHeader2() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setAdditionalProperties(Map.of(BeanValidationFeatures.USE_BEANVALIDATION, "true"))
                .setInputSpec("src/test/resources/3_0/issue-11340.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("DefaultApi.java"))
                .assertMethod("operationWithHttpInfo")
                .assertParameter("requestBody")
                .assertParameterAnnotations()
                .containsWithName("NotNull")
                .toParameter().toMethod()
                .assertParameter("xNonNullHeaderParameter")
                .assertParameterAnnotations()
                .containsWithName("NotNull");
    }

    private static final String MAP_VALUE_KEY_PATTERN = "\"%s(?:meta|one_of_0|any_of_0)%s%s=%s\", prefix, suffix,\\s*"
            + "\"\"\\.equals\\(suffix\\) \\? \"\" : String\\.format\\(java\\.util\\.Locale\\.ROOT, "
            + "\"%s%s%s\", containerPrefix, _key, containerSuffix\\),\\s*"
            + "(?:ApiClient\\.urlEncode|URLEncoder\\.encode)\\(";

    @DataProvider
    public static Object[] urlQueryLibraries() {
        return new Object[]{NATIVE, OKHTTP, RESTCLIENT, RESTTEMPLATE, WEBCLIENT, APACHE, FEIGN};
    }

    @Test(dataProvider = "urlQueryLibraries")
    public void mapValuesInUrlQueryString(String library) {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .setInputSpec("src/test/resources/3_0/java/map-query-parameter.yaml")
                .setOutputDir(output.toString().replace("\\", "/"))
                .addAdditionalProperty(SUPPORT_URL_QUERY, true);

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        final String modelDir = "src/main/java/org/openapitools/client/model/";
        if (!OKHTTP.equals(library)) {
            // okhttp renders toUrlQueryString on composed models only
            JavaFileAssert.assertThat(output.resolve(modelDir + "QueryOptions.java"))
                    .fileContains(
                            "String toUrlQueryString(String prefix)",
                            "getRecords().get(_key).toUrlQueryString(")
                    .fileDoesNotContain("getMeta().get(_key),")
                    .fileDoesNotContain("\"%s%d%s\", containerPrefix, _key, containerSuffix")
                    .fileContainsPattern(MAP_VALUE_KEY_PATTERN);
        }

        // the oneOf/anyOf templates of native and okhttp carry their own copy of the map branches
        // (native's oneOf copy already formats correctly, so it is not asserted)
        final List<String> composed = new ArrayList<>();
        if (OKHTTP.equals(library)) {
            composed.addAll(List.of("OneOfMapStrings", "OneOfMapRecords"));
        }
        if (OKHTTP.equals(library) || NATIVE.equals(library)) {
            composed.addAll(List.of("AnyOfMapStrings", "AnyOfMapRecords"));
        }
        for (String model : composed) {
            JavaFileAssert fileAssert = JavaFileAssert.assertThat(output.resolve(modelDir + model + ".java"))
                    .fileContains("String toUrlQueryString(String prefix)")
                    .fileDoesNotContain("\"%s%d%s\", containerPrefix, _key, containerSuffix");
            if (model.endsWith("Strings")) {
                fileAssert.fileDoesNotContain("getActualInstance().get(_key), ApiClient.urlEncode")
                        .fileContainsPattern(MAP_VALUE_KEY_PATTERN);
            }
        }
    }

    @Test
    public void containerItemHelpersUseConfiguredInstantiationTypes() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setInputSpec("src/test/resources/bugs/issue_25642.yaml")
                .addInstantiationType("map", "LinkedHashMap")
                .addInstantiationType("array", "LinkedList")
                .addInstantiationType("set", "TreeSet")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        JavaFileAssert.assertThat(output.resolve("src/main/java/org/openapitools/client/model/Basket.java"))
                .hasImports("java.util.LinkedHashMap", "java.util.LinkedList", "java.util.TreeSet")
                .assertMethod("putEntriesItem", "String", "String")
                .bodyContainsLines("this.entries = new LinkedHashMap<>();")
                .toFileAssert()
                .assertMethod("addTagsItem", "String")
                .bodyContainsLines("this.tags = new LinkedList<>();")
                .toFileAssert()
                .assertMethod("addLabelsItem", "String")
                .bodyContainsLines("this.labels = new TreeSet<>();");
    }

    @Test
    public void containerItemHelpersImportConfiguredTypesWhenFieldsDefaultToNull() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setInputSpec("src/test/resources/bugs/issue_25642.yaml")
                .addAdditionalProperty(AbstractJavaCodegen.CONTAINER_DEFAULT_TO_NULL, true)
                .addInstantiationType("array", "LinkedList")
                .addInstantiationType("map", "java.util.concurrent.ConcurrentHashMap")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        JavaFileAssert.assertThat(output.resolve("src/main/java/org/openapitools/client/model/Basket.java"))
                .hasImports("java.util.LinkedList")
                .hasNoImports("org.openapitools.client.model.LinkedList", "java.util.concurrent.ConcurrentHashMap")
                .assertMethod("addTagsItem", "String")
                .bodyContainsLines("this.tags = new LinkedList<>();")
                .toFileAssert()
                .assertMethod("putEntriesItem", "String", "String")
                .bodyContainsLines("this.entries = new java.util.concurrent.ConcurrentHashMap<>();");
    }

    @Test
    public void testReturnTypeMapping() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setInputSpec("src/test/resources/3_0/issue14525.yaml")
                .addTypeMapping("array", "Stack")
                .addImportMapping("Stack", "java.util.Stack")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java")).content()
                .contains("import java.util.Stack;");
    }

    @Test
    public void testNativeClientExplodedQueryParamWithArrayProperty() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/exploded-query-param-array.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertFileContains(
                Paths.get(output + "/src/main/java/xyz/abcdef/api/DefaultApi.java"),
                "localVarQueryParams.addAll(ApiClient.parameterToPairs(\"multi\", \"values\","
                        + " queryObject.getValues()));");
    }

    @Test
    public void testJdkHttpClientWithAndWithoutParentExtension() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                // use default `okhttp-gson`
                //.setLibrary(JavaClientCodegen.NATIVE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .setInputSpec("src/test/resources/3_0/allOf_extension_parent.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "true");
        List<File> files = generator.opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(files).hasSize(48);
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Child.java"))
                .content().contains("public class Child extends Person {");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Adult.java"))
                .content().contains("public class Adult extends Person {");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/SchemaWithTwoAllOfRefs.java"))
                .content().contains("public class SchemaWithTwoAllOfRefs {");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/AnotherChild.java"))
                .content().contains("public class AnotherChild {");
    }

    @DataProvider
    Object[][] librariesDeclaringTheGsonBagOncePerHierarchy() {
        return new Object[][]{{Library.OKHTTP_GSON}, {Library.OKHTTP}};
    }

    @Test(dataProvider = "librariesDeclaringTheGsonBagOncePerHierarchy")
    public void testAdditionalPropertiesFieldIsDeclaredOncePerHierarchyForGson(Library library) {
        final Path output = generateWithAdditionalProperties(library, "src/test/resources/3_0/allOf_extension_parent.yaml");

        // exactly one class per hierarchy declares the bag; descendants inherit it
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Person.java"))
                .content().contains("private Map<String, Object> additionalProperties;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Child.java"))
                .content()
                .contains("public class Child extends Person {")
                .contains("public Child putAdditionalProperty(String key, Object value) {")
                .doesNotContain("Map<String, Object> additionalProperties;");
        // a model without an allOf parent declares its own bag, as before
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/PersonA.java"))
                .content().contains("private Map<String, Object> additionalProperties;");
    }

    @Test(dataProvider = "librariesDeclaringTheGsonBagOncePerHierarchy")
    public void testAdditionalPropertiesFieldIsDeclaredOnceAcrossMultiLevelAllOfForGson(Library library) {
        final Path output = generateWithAdditionalProperties(library, "src/test/resources/3_0/java/okhttp-gson-additional-properties-allof-chain.yaml");

        // exactly one class per hierarchy declares the bag, also across Root <- Middle <- Leaf
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Root.java"))
                .content().contains("private Map<String, Object> additionalProperties;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Middle.java"))
                .content()
                .contains("public class Middle extends Root {")
                .contains("public Middle putAdditionalProperty(String key, Object value) {")
                .doesNotContain("Map<String, Object> additionalProperties;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Leaf.java"))
                .content()
                .contains("public class Leaf extends Middle {")
                .contains("public Leaf putAdditionalProperty(String key, Object value) {")
                .doesNotContain("Map<String, Object> additionalProperties;");
    }

    @Test
    public void testAdditionalPropertiesFieldIsDeclaredBelowOneOfAndAnyOfParentsForGson() {
        final Path output = generateWithAdditionalProperties(Library.OKHTTP_GSON, "src/test/resources/3_0/java/okhttp-gson-additional-properties-composed-parent.yaml");

        // a oneOf/anyOf wrapper has no bag to inherit, so its allOf children declare their own
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Pet.java"))
                .content()
                .contains("public class Pet extends AbstractOpenApiSchema")
                .doesNotContain("Map<String, Object> additionalProperties;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/ExtendedPet.java"))
                .content()
                .contains("public class ExtendedPet extends Pet {")
                .contains("private Map<String, Object> additionalProperties;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/ExtendedShape.java"))
                .content()
                .contains("public class ExtendedShape extends Shape {")
                .contains("private Map<String, Object> additionalProperties;");
        // below the first class that declares it, the bag is inherited as usual
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/ExtendedPetLeaf.java"))
                .content()
                .contains("public class ExtendedPetLeaf extends ExtendedPet {")
                .contains("public ExtendedPetLeaf putAdditionalProperty(String key, Object value) {")
                .doesNotContain("Map<String, Object> additionalProperties;");
    }

    @Test
    public void testAdditionalPropertiesFieldIsInheritedFromOneOfAndAnyOfParentsForOkHttp() {
        final Path output = generateWithAdditionalProperties(Library.OKHTTP, "src/test/resources/3_0/java/okhttp-gson-additional-properties-composed-parent.yaml");

        // unlike okhttp-gson, the okhttp oneOf/anyOf wrapper declares the bag (it keeps the properties the
        // matched schema did not consume), so it is the topmost holder and its allOf children inherit it
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Pet.java"))
                .content()
                .contains("public class Pet extends AbstractOpenApiSchema")
                .contains("private Map<String, Object> additionalProperties;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/ExtendedPet.java"))
                .content()
                .contains("public class ExtendedPet extends Pet {")
                .contains("public ExtendedPet putAdditionalProperty(String key, Object value) {")
                .doesNotContain("Map<String, Object> additionalProperties;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/ExtendedShape.java"))
                .content()
                .contains("public class ExtendedShape extends Shape {")
                .contains("public ExtendedShape putAdditionalProperty(String key, Object value) {")
                .doesNotContain("Map<String, Object> additionalProperties;");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/ExtendedPetLeaf.java"))
                .content()
                .contains("public class ExtendedPetLeaf extends ExtendedPet {")
                .contains("public ExtendedPetLeaf putAdditionalProperty(String key, Object value) {")
                .doesNotContain("Map<String, Object> additionalProperties;");
    }

    private Path generateWithAdditionalProperties(Library library, String inputSpec) {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library.value)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .addAdditionalProperty("disallowAdditionalPropertiesIfNotPresent", "false")
                .setInputSpec(inputSpec)
                .setOutputDir(output.toString().replace("\\", "/"));

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        List<File> files = generator.opts(configurator.toClientOptInput()).generate();
        validateJavaSourceFiles(files);
        return output;
    }

    @Test
    public void allOfWithSeveralRefsAndRefAsParentInAllOfNormalizationIsTrue() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .addOpenapiNormalizer("REF_AS_PARENT_IN_ALLOF", "true")
                .setInputSpec("src/test/resources/3_0/allOf_extension_parent.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "true");
        List<File> files = generator.opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(files).hasSize(48);
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Child.java"))
                .content().contains("public class Child extends Person {");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Adult.java"))
                .content().contains("public class Adult extends Person {");
        // The class does not extend a parent since the REF_AS_PARENT_IN_ALLOF normalizer will assign it two parents
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/SchemaWithTwoAllOfRefsOneIsMarkedAsParent.java"))
                .content().contains("public class SchemaWithTwoAllOfRefsOneIsMarkedAsParent {");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/AnotherChild.java"))
                .content().contains("public class AnotherChild extends AnotherPerson {");
    }

    @Test
    public void allOfWithSeveralRefsButOnlyOneIsMarkedAsParent() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(CodegenConstants.MODEL_PACKAGE, "xyz.abcdef.model")
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .setInputSpec("src/test/resources/3_0/allOf_extension_parent.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "true");
        List<File> files = generator.opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(files).hasSize(48);
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Child.java"))
                .content().contains("public class Child extends Person {");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/Adult.java"))
                .content().contains("public class Adult extends Person {");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/SchemaWithTwoAllOfRefsOneIsMarkedAsParent.java"))
                .content().contains("public class SchemaWithTwoAllOfRefsOneIsMarkedAsParent extends PersonAExplicitParent {");
        assertThat(output.resolve("src/main/java/xyz/abcdef/model/AnotherChild.java"))
                .content().contains("public class AnotherChild {");
    }

    @Test
    public void testDiscriminatorWithMappingIssue14731() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = new OpenAPIParser()
                .readLocation("src/test/resources/bugs/issue_14731.yaml", null, new ParseOptions())
                .getOpenAPI();

        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());
        codegen.additionalProperties().put(CXFServerFeatures.LOAD_TEST_DATA_FROM_FILE, "true");
        codegen.setUseOneOfInterfaces(true);
        codegen.setUseOneOfInterfaces(true);
        codegen.setLegacyDiscriminatorBehavior(false);
        codegen.setUseJakartaEe(true);
        codegen.setModelNameSuffix("DTO");

        final ClientOptInput input = new ClientOptInput().openAPI(openAPI).config(codegen);

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.LEGACY_DISCRIMINATOR_BEHAVIOR, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_TESTS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_DOCS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.SUPPORTING_FILES, "false");
        generator.opts(input).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/model/ChildWithMappingADTO.java"))
                .content().doesNotContain("@JsonTypeName");
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/ChildWithMappingBDTO.java"))
                .content().doesNotContain("@JsonTypeName");
    }

    @Test
    public void testOneOfInterfaceInheritedEnumDiscriminator() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = new OpenAPIParser()
                .readLocation("src/test/resources/3_0/oneOfDiscriminator.yaml", null, new ParseOptions())
                .getOpenAPI();

        // resttemplate (unlike the default okhttp-gson) renders oneOf as interfaces, so it uses the
        // base Java/oneof_interface template that emits the discriminator getter type.
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setLibrary("resttemplate");
        codegen.setOutputDir(output.toString());
        codegen.setUseOneOfInterfaces(true);
        codegen.setLegacyDiscriminatorBehavior(false);

        final ClientOptInput input = new ClientOptInput().openAPI(openAPI).config(codegen);

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_TESTS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_DOCS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.SUPPORTING_FILES, "false");
        generator.opts(input).generate();

        // Issue #22541: the inline-enum discriminator inherited from a base schema via allOf must
        // resolve to the enum type in the oneOf interface getter, not String.
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/PetResponseEnumDisc.java"))
                .content().contains("public PetTypeEnum getPetType();");
    }

    @Test
    public void testDiscriminatorWithoutMappingIssue14731() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = new OpenAPIParser()
                .readLocation("src/test/resources/bugs/issue_14731.yaml", null, new ParseOptions())
                .getOpenAPI();
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());
        codegen.additionalProperties().put(CXFServerFeatures.LOAD_TEST_DATA_FROM_FILE, "true");
        codegen.setUseOneOfInterfaces(true);
        codegen.setUseOneOfInterfaces(true);
        codegen.setLegacyDiscriminatorBehavior(false);
        codegen.setUseJakartaEe(true);
        codegen.setModelNameSuffix("DTO");
        codegen.setLibrary(JavaClientCodegen.RESTTEMPLATE);

        final ClientOptInput input = new ClientOptInput().openAPI(openAPI).config(codegen);

        DefaultGenerator generator = new DefaultGenerator();
        generator.setGeneratorPropertyDefault(CodegenConstants.MODELS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.LEGACY_DISCRIMINATOR_BEHAVIOR, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_TESTS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.MODEL_DOCS, "false");
        generator.setGeneratorPropertyDefault(CodegenConstants.APIS, "true");
        generator.setGeneratorPropertyDefault(CodegenConstants.SUPPORTING_FILES, "false");
        generator.opts(input).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/model/ChildWithoutMappingADTO.java"))
                .content().contains("@JsonTypeName");
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/ChildWithoutMappingBDTO.java"))
                .content().contains("@JsonTypeName");
    }

    @Test
    public void testForJavaNativeJsonSubtype() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = new OpenAPIParser()
                .readLocation("src/test/resources/bugs/issue_14917.yaml", null, new ParseOptions())
                .getOpenAPI();
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setLibrary(JavaClientCodegen.NATIVE);
        codegen.setOutputDir(output.toString());

        new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen)).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Cat.java")).content()
                .contains("mappings.put(\"Cat\", Cat.class)")
                .doesNotContain(
                        "@JsonSubTypes",
                        "mappings.put(\"cat\", Cat.class);",
                        "mappings.put(\"dog\", Dog.class);",
                        "mappings.put(\"lizard\", Lizard.class);"
                );
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Pet.java")).content()
                .contains(
                        "@JsonSubTypes.Type(value = Cat.class, name = \"cat\")",
                        "@JsonSubTypes.Type(value = Dog.class, name = \"dog\")",
                        "@JsonSubTypes.Type(value = Lizard.class, name = \"lizard\")",
                        "mappings.put(\"cat\", Cat.class)",
                        "mappings.put(\"dog\", Dog.class)",
                        "mappings.put(\"lizard\", Lizard.class)",
                        "mappings.put(\"Pet\", Pet.class)"
                ).doesNotContain(
                        "@JsonSubTypes.Type(value = Cat.class, name = \"Cat\")",
                        "@JsonSubTypes.Type(value = Dog.class, name = \"Dog\")",
                        "@JsonSubTypes.Type(value = Lizard.class, name = \"Lizard\")"
                );
    }

    @Test
    public void shouldProperlyExplodeRestTemplateQueryParameters_issue907() {

        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/explode-query-parameter.yaml",
                JavaClientCodegen.RESTTEMPLATE
        );

        JavaFileAssert.assertThat(files.get("DefaultApi.java"))
                .printFileContent()
                .assertMethod("searchWithHttpInfo")
                .bodyContainsLines(
                        "localVarQueryParams.putAll(apiClient.parameterToMultiValueMap(null, \"regular-param\","
                                + " regularParam));")
                .bodyContainsLines(
                        "localVarQueryParams.putAll(apiClient.parameterToMultiValueMap(null, \"someString\","
                                + " objectParam.getSomeString()));")
                .bodyContainsLines(
                        "localVarQueryParams.putAll(apiClient.parameterToMultiValueMap(null, \"someBoolean\","
                                + " objectParam.getSomeBoolean()));")
                .bodyContainsLines(
                        "localVarQueryParams.putAll(apiClient.parameterToMultiValueMap(null, \"someInteger\","
                                + " objectParam.getSomeInteger()));");
    }

    @Test
    public void shouldProperlyExplodeWebClientQueryParameters() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/explode-query-parameter.yaml",
                JavaClientCodegen.WEBCLIENT
        );

        JavaFileAssert.assertThat(files.get("DefaultApi.java"))
                .printFileContent()
                .assertMethod("searchRequestCreation")
                .bodyContainsLines(
                        "localVarQueryParams.putAll(apiClient.parameterToMultiValueMap(null, \"regular-param\","
                                + " regularParam));")
                .bodyContainsLines(
                        "localVarQueryParams.putAll(apiClient.parameterToMultiValueMap(null, \"someString\","
                                + " objectParam.getSomeString()));")
                .bodyContainsLines(
                        "localVarQueryParams.putAll(apiClient.parameterToMultiValueMap(null, \"someBoolean\","
                                + " objectParam.getSomeBoolean()));")
                .bodyContainsLines(
                        "localVarQueryParams.putAll(apiClient.parameterToMultiValueMap(null, \"someInteger\","
                                + " objectParam.getSomeInteger()));");
    }

    @DataProvider
    public static Object[][] explodedObjectQueryLibraries() {
        final String formObject = "/query/style_form/explode_true/object";
        final String deepObject = "/query/style_deepObject/explode_true/object";
        final String apacheHttpClient = Library.APACHE_HTTPCLIENT.value;
        final String[] petGetters = {"queryObject.getId()", "queryObject.getName()", "queryObject.getCategory()",
                "queryObject.getPhotoUrls()", "queryObject.getTags()", "queryObject.getStatus()"};
        final String[] formSerialization = {"queryObject.toUrlQueryString()"};
        final String[] deepSerialization = {"queryObject.toUrlQueryString(\"query_object\")"};
        return new Object[][]{
                {WEBCLIENT, formObject, petGetters},
                {NATIVE, formObject, petGetters},
                {apacheHttpClient, formObject, petGetters},
                {NATIVE, formObject + "/allOf", formSerialization},
                {apacheHttpClient, deepObject, deepSerialization},
                {apacheHttpClient, formObject + "/allOf", formSerialization},
                {apacheHttpClient, deepObject + "/allOf", deepSerialization},
        };
    }

    @Test(dataProvider = "explodedObjectQueryLibraries")
    public void guardsOptionalExplodedObjectQueryParameter(String library, String path, String[] expectedCalls)
            throws IOException {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/echo_api.yaml", library);
        final String pathLiteral = "\"" + path + "\"";
        final MethodDeclaration request = StaticJavaParser.parse(files.get("QueryApi.java"))
                .findAll(MethodDeclaration.class).stream()
                .filter(method -> method.getBody().map(body -> body.toString().contains(pathLiteral)).orElse(false))
                .findFirst().orElseThrow(() -> new AssertionError(library + " missing request for " + path));
        final List<MethodCallExpr> calls = request.findAll(MethodCallExpr.class,
                call -> call.getScope().map(scope -> scope.toString().equals("queryObject")).orElse(false));
        assertThat(calls).extracting(MethodCallExpr::toString).containsExactlyInAnyOrder(expectedCalls);

        final List<IfStmt> nullChecks = request.findAll(IfStmt.class,
                guard -> guard.getCondition().toString().equals("queryObject != null"));
        for (MethodCallExpr call : calls) {
            assertTrue(nullChecks.stream().anyMatch(guard -> guard.getThenStmt().isAncestorOf(call)),
                    library + " " + path + " must guard " + call + " with if (queryObject != null)");
        }
    }

    private static Map<String, File> generateFromContract(final String pathToSpecification, final String library) {
        return generateFromContract(pathToSpecification, library, new HashMap<>());
    }

    @SneakyThrows
    private static Map<String, File> generateFromContract(
            final String pathToSpecification,
            final String library,
            final Map<String, Object> properties
    ) {
        return generateFromContract(pathToSpecification, library, properties, configurator -> {
        });
    }

    @SneakyThrows
    private static Map<String, File> generateFromContract(
            final String pathToSpecification,
            final String library,
            final Map<String, Object> properties,
            final Consumer<CodegenConfigurator> consumer
    ) {
        final Path output = newTempFolder();

        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .setAdditionalProperties(properties)
                .setInputSpec(pathToSpecification)
                .setOutputDir(output.toString());
        consumer.accept(configurator);
        return new DefaultGenerator().opts(configurator.toClientOptInput()).generate()
                .stream().collect(Collectors.toMap(JavaClientCodegenTest::getUniqueName, Function.identity()));
    }

    private static String getUniqueName(File file) {
        String name = file.getName();
        if ("package-info.java".equals(name)) {
            return file.getParentFile().getName() + "/" + name;
        }
        return name;
    }

    @Test
    public void testForJavaApacheHttpClientJsonSubtype() {
        final Path output = newTempFolder();
        OpenAPI openAPI = new OpenAPIParser()
                .readLocation("src/test/resources/bugs/issue_14917.yaml", null, new ParseOptions())
                .getOpenAPI();

        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setLibrary(JavaClientCodegen.APACHE);
        codegen.setOutputDir(output.toString());

        new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen)).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Cat.java")).content()
                .contains(
                        "@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property ="
                                + " \"petType\", visible = true)"
                ).doesNotContain(
                        "mappings.put",
                        "@JsonSubTypes.Type(value = Cat.class, name = \"cat\")",
                        "@JsonSubTypes.Type(value = Dog.class, name = \"dog\")",
                        "@JsonSubTypes.Type(value = Lizard.class, name = \"lizard\")"
                );

        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Pet.java")).content()
                .contains(
                        "@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property ="
                                + " \"petType\", visible = true)",
                        "@JsonSubTypes.Type(value = Cat.class, name = \"cat\")",
                        "@JsonSubTypes.Type(value = Dog.class, name = \"dog\")",
                        "@JsonSubTypes.Type(value = Lizard.class, name = \"lizard\")"
                ).doesNotContain(
                        "@JsonSubTypes.Type(value = Cat.class, name = \"Cat\")",
                        "@JsonSubTypes.Type(value = Dog.class, name = \"Dog\")",
                        "@JsonSubTypes.Type(value = Lizard.class, name = \"Lizard\")"
                );
    }

    @Test
    public void testIsOverriddenProperty() {
        final OpenAPI openAPI =
                TestUtils.parseFlattenSpec("src/test/resources/3_0/allOf_composition_discriminator.yaml");
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOpenAPI(openAPI);

        CodegenModel cm1 = codegen.fromModel("Cat", openAPI.getComponents().getSchemas().get("Cat"));

        CodegenProperty cp0 = cm1.getAllVars().get(0);
        Assertions.assertEquals(cp0.getName(), "petType");
        Assertions.assertEquals(cp0.isOverridden, true);

        CodegenProperty cp1 = cm1.getAllVars().get(1);
        Assertions.assertEquals(cp1.getName(), "name");
        Assertions.assertEquals(cp1.isOverridden, false);
    }

    @Test
    public void testForJavaApacheHttpClientOverrideSetter() {
        final Path output = newTempFolder();
        OpenAPI openAPI = new OpenAPIParser()
                .readLocation("src/test/resources/3_0/allOf_composition_discriminator.yaml", null, null)
                .getOpenAPI();

        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());
        codegen.setLibrary(JavaClientCodegen.APACHE);

        new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen)).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Cat.java")).content()
                .contains("  @Override\n" + "  public Cat petType(@javax.annotation.Nonnull String petType) {");
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Pet.java")).content()
                .contains("  }\n" + "\n" + "  public Pet petType(@javax.annotation.Nonnull String petType) {\n");
    }

    @Test
    public void testForJavaNativeClientOverrideSetter() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = new OpenAPIParser()
                .readLocation("src/test/resources/3_0/allOf_composition_discriminator.yaml", null, null)
                .getOpenAPI();
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());
        codegen.setLibrary(JavaClientCodegen.NATIVE);

        new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen)).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Cat.java")).content()
                .contains("  @Override\n" + "  public Cat petType(@javax.annotation.Nonnull String petType) {");
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Pet.java")).content()
                .contains("  }\n" + "\n" + "  public Pet petType(@javax.annotation.Nonnull String petType) {\n");
    }

    @Test
    public void testDeprecatedProperty() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .setInputSpec("src/test/resources/3_0/deprecated-properties.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/model/BigDog.java"),
                "@Deprecated\n public BigDog declawed(@javax.annotation.Nullable Boolean declawed) {", // deprecated builder method
                "@Deprecated\n @javax.annotation.Nullable\n\n public Boolean getDeclawed() {", // deprecated getter
                "@Deprecated\n" + " public void setDeclawed(@javax.annotation.Nullable Boolean declawed) {" // deprecated setter
        );
    }

    @Test
    public void testDeprecatedPropertyJersey3() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.JERSEY3)
                .setInputSpec("src/test/resources/3_0/deprecated-properties.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/model/BigDog.java"),
                "@Deprecated\n public BigDog declawed(@jakarta.annotation.Nullable Boolean declawed) {", // deprecated builder method
                "@Deprecated\n @jakarta.annotation.Nullable\n @JsonProperty(value = JSON_PROPERTY_DECLAWED, required = false)\n"
                        + " @JsonInclude(value = JsonInclude.Include.USE_DEFAULTS)\n\n"
                        + " public Boolean getDeclawed() {", // deprecated getter
                "@Deprecated\n @JsonProperty(value = JSON_PROPERTY_DECLAWED, required = false)\n"
                        + " @JsonInclude(value = JsonInclude.Include.USE_DEFAULTS)\n"
                        + " public void setDeclawed(@jakarta.annotation.Nullable Boolean declawed) {" // deprecated setter
        );
    }

    @Test
    public void testDeprecatedPropertyApacheHttpClient() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.APACHE)
                .setInputSpec("src/test/resources/3_0/deprecated-properties.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/model/BigDog.java"),
                "@Deprecated\n @javax.annotation.Nullable\n private Boolean declawed;", // deprecated field
                "@Deprecated\n public BigDog declawed(@javax.annotation.Nullable Boolean declawed) {", // deprecated builder method
                "@Deprecated\n @javax.annotation.Nullable\n @JsonProperty(value = JSON_PROPERTY_DECLAWED, required = false)\n"
                        + " @JsonInclude(value = JsonInclude.Include.USE_DEFAULTS)\n\n"
                        + " public Boolean getDeclawed() {", // deprecated getter
                "@Deprecated\n @JsonProperty(value = JSON_PROPERTY_DECLAWED, required = false)\n"
                        + " @JsonInclude(value = JsonInclude.Include.USE_DEFAULTS)\n"
                        + " public void setDeclawed(@javax.annotation.Nullable Boolean declawed) {", // deprecated setter
                "@Deprecated\n @Override\n public BigDog color(@javax.annotation.Nullable String color) {", // deprecated inherited property, fluent setter override
                "@Override\n public BigDog className(@javax.annotation.Nonnull String className) {" // inherited non-deprecated property, fluent setter override
        );
        // the fluent setter override of an inherited non-deprecated property stays unannotated
        assertFileNotContains(
                output.resolve("src/main/java/org/openapitools/client/model/BigDog.java"),
                "@Deprecated\n @Override\n public BigDog className(@javax.annotation.Nonnull String className) {"
        );
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/model/Dog.java"),
                "@Deprecated\n @Override\n public Dog color(@javax.annotation.Nullable String color) {" // deprecated inherited property, fluent setter override
        );
    }

    @Test
    public void testDeprecatedPropertyFeign() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.FEIGN)
                .setInputSpec("src/test/resources/3_0/deprecated-properties.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/model/BigDog.java"),
                "@Deprecated\n @javax.annotation.Nullable\n private Boolean declawed;", // deprecated field
                "@Deprecated\n public BigDog declawed(@javax.annotation.Nullable Boolean declawed) {", // deprecated builder method
                "@Deprecated\n @javax.annotation.Nullable\n @JsonProperty(value = JSON_PROPERTY_DECLAWED, required = false)\n"
                        + " @JsonInclude(value = JsonInclude.Include.USE_DEFAULTS)\n\n"
                        + " public Boolean getDeclawed() {", // deprecated getter
                "@Deprecated\n @JsonProperty(value = JSON_PROPERTY_DECLAWED, required = false)\n"
                        + " @JsonInclude(value = JsonInclude.Include.USE_DEFAULTS)\n"
                        + " public void setDeclawed(@javax.annotation.Nullable Boolean declawed) {" // deprecated setter
        );
    }

    @Test
    public void testDeprecatedPropertyNative() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setInputSpec("src/test/resources/3_0/deprecated-properties.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/model/BigDog.java"),
                "@Deprecated\n @javax.annotation.Nullable\n private Boolean declawed;", // deprecated field
                "@Deprecated\n public BigDog declawed(@javax.annotation.Nullable Boolean declawed) {", // deprecated builder method
                "@Deprecated\n @javax.annotation.Nullable\n @JsonProperty(value = JSON_PROPERTY_DECLAWED, required = false)\n"
                        + " @JsonInclude(value = JsonInclude.Include.USE_DEFAULTS)\n"
                        + " public Boolean getDeclawed() {", // deprecated getter
                "@Deprecated\n @JsonProperty(value = JSON_PROPERTY_DECLAWED, required = false)\n"
                        + " @JsonInclude(value = JsonInclude.Include.USE_DEFAULTS)\n"
                        + " public void setDeclawed(@javax.annotation.Nullable Boolean declawed) {", // deprecated setter
                "@Deprecated\n @Override\n public BigDog color(@javax.annotation.Nullable String color) {", // deprecated inherited property, fluent setter override
                "@Override\n public BigDog className(@javax.annotation.Nonnull String className) {" // inherited non-deprecated property, fluent setter override
        );
        // the fluent setter override of an inherited non-deprecated property stays unannotated
        assertFileNotContains(
                output.resolve("src/main/java/org/openapitools/client/model/BigDog.java"),
                "@Deprecated\n @Override\n public BigDog className(@javax.annotation.Nonnull String className) {"
        );
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/model/Dog.java"),
                "@Deprecated\n @Override\n public Dog color(@javax.annotation.Nullable String color) {" // deprecated inherited property, fluent setter override
        );
    }

    @Test
    public void testDeprecatedPropertyMicroprofile() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .setInputSpec("src/test/resources/3_0/deprecated-properties.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/model/BigDog.java"),
                "@Deprecated\n @JsonbProperty(\"declawed\")\n protected Boolean declawed;", // deprecated field
                "@Deprecated\n public BigDog declawed(Boolean declawed) {", // deprecated builder method
                "@Deprecated\n public Boolean getDeclawed() {", // deprecated getter
                "@Deprecated\n public void setDeclawed(Boolean declawed) {" // deprecated setter
        );
    }

    @DataProvider
    public static Object[][] librariesToRegressionTestForIssue15684() {
        return new Object[][]{{"okhttp-gson"}, {"jersey2"}, {"jersey3"}, {"native"}};
    }

    @Test(dataProvider = "librariesToRegressionTestForIssue15684")
    public void shouldNotAddAdditionalModelAnnotationsToAbstractOpenApiSchema_issue15684(String library) {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .addAdditionalProperty(AbstractJavaCodegen.ADDITIONAL_MODEL_TYPE_ANNOTATIONS, "@annotation1;@annotation2")
                .setInputSpec("src/test/resources/3_0/deprecated-properties.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("AbstractOpenApiSchema.java"))
                .assertTypeAnnotations()
                .doesNotContainWithName("annotation1")
                .doesNotContainWithName("annotation2");
        JavaFileAssert.assertThat(files.get("Animal.java"))
                .assertTypeAnnotations()
                .containsWithName("annotation1")
                .containsWithName("annotation2");
    }

    @Test
    public void testRestTemplateWithGeneratedClientAsBeanDisabled() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.GENERATE_CLIENT_AS_BEAN, false)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        TestUtils.assertFileNotContains(output.resolve("src/main/java/xyz/abcdef/ApiClient.java"), "@Component");
        TestUtils.assertFileNotContains(output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"), "@Component");
    }

    @Test
    public void testRestTemplateWithGeneratedClientAsBeanEnabled() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.GENERATE_CLIENT_AS_BEAN, true)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(output.resolve("src/main/java/xyz/abcdef/ApiClient.java"), "@Component");
        assertFileContains(output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"), "@Component");
    }

    @Test
    public void testInheritedInlineEnumIsDroppedFromChildModel() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setInputSpec("src/test/resources/3_0/inherited_inline_enum.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        validateJavaSourceFiles(files);

        Path modelDir = output.resolve("src/main/java/org/openapitools/client/model");

        // parent keeps the full enum
        assertFileContains(modelDir.resolve("Animal.java"),
                "public enum StatusEnum", "ACTIVE(String.valueOf(\"ACTIVE\"))", "INACTIVE(String.valueOf(\"INACTIVE\"))");

        // child inherits from parent and must not redeclare identical status enum/property
        assertFileContains(modelDir.resolve("Cat.java"), "public class Cat extends Animal", "private String mood;");
        assertFileNotContains(modelDir.resolve("Cat.java"), "public enum StatusEnum", "private StatusEnum status", "JSON_PROPERTY_STATUS");
    }

    @Test
    public void testNarrowedDiscriminatorUsesInheritedInlineEnum() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setInputSpec("src/test/resources/3_0/inherited_inline_enum.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        validateJavaSourceFiles(files);

        Path modelDir = output.resolve("src/main/java/org/openapitools/client/model");

        // parent retains the broader discriminator enum
        assertFileContains(modelDir.resolve("Animal.java"),
                "public enum TypeEnum", "CAT(String.valueOf(\"cat\"))", "DOG(String.valueOf(\"dog\"))");

        assertFileContains(modelDir.resolve("Dog.java"), "public class Dog extends Animal",
                "super.setType(TypeEnum.DOG)", "public void setType(TypeEnum type)", "public Dog type(TypeEnum type)");
        assertFileNotContains(modelDir.resolve("Dog.java"), "public enum TypeEnum", "private TypeEnum type");
    }

    @Test
    public void testRestTemplateWithUseBeanValidationEnabled() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_BEANVALIDATION, true)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(output.resolve("pom.xml"), "<artifactId>jakarta.validation-api</artifactId>");
        assertFileContains(output.resolve("src/main/java/org/openapitools/client/model/Pet.java"), "@Valid");
    }

    @Test
    public void testRestTemplateWithUseBeanValidationDisabled() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_BEANVALIDATION, false)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        TestUtils.assertFileNotContains(output.resolve("pom.xml"), "<artifactId>jakarta.validation-api</artifactId>");
        TestUtils.assertFileNotContains(output.resolve("src/main/java/org/openapitools/client/model/Pet.java"), "@Valid");
    }

    @Test
    public void testBeanValidationOnContainerTypeArgument_issue23614() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .addAdditionalProperty(JavaClientCodegen.USE_BEANVALIDATION, true)
                .setInputSpec("src/test/resources/3_0/spring/petstore-with-fake-endpoints-models-for-testing.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        validateJavaSourceFiles(files);

        // Array elements keep @Valid on the type argument; the container itself is no longer
        // annotated with @Valid, which Hibernate Validator 9.1+ deprecates (HV000271).
        Path pet = output.resolve("src/main/java/org/openapitools/client/model/Pet.java");
        assertFileContains(pet, "List<@Valid Tag> getTags()");
        TestUtils.assertFileNotContains(pet, "@Valid List<");

        // Map values carry @Valid on the value type argument rather than on the map itself,
        // preserving cascade validation without the deprecated container-level annotation.
        Path mixed = output.resolve("src/main/java/org/openapitools/client/model/MixedPropertiesAndAdditionalPropertiesClass.java");
        assertFileContains(mixed, "Map<String, @Valid Animal> getMap()");
        TestUtils.assertFileNotContains(mixed, "@Valid Map<String, Animal>");
    }

    @Test
    public void testRestTemplateWithPerformBeanValidationEnabled() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.PERFORM_BEANVALIDATION, true)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(output.resolve("pom.xml"), "<artifactId>hibernate-validator</artifactId>");
        TestUtils.assertFileExists(output.resolve("src/main/java/xyz/abcdef/BeanValidationException.java"));
    }

    @Test
    public void testRestTemplateWithPerformBeanValidationDisabled() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.PERFORM_BEANVALIDATION, false)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        TestUtils.assertFileNotContains(output.resolve("pom.xml"), "<artifactId>hibernate-validator</artifactId>");
        TestUtils.assertFileNotExists(output.resolve("src/main/java/org/openapitools/client/invoker/BeanValidationException.java"));
    }

    @Test
    public void testLogicToAvoidStackOverflow() {
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.GENERATE_CLIENT_AS_BEAN, true)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setInputSpec("src/test/resources/3_0/issue_12929.yaml")
                .setOutputDir(newTempFolder().toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        // shouldn't throw stackoverflow exception
    }

    @Test
    public void testWebClientSupportListOfStringReturnType_issue7118() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_ABSTRACTION_FOR_FILES, true)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setInputSpec("src/test/resources/bugs/issue_7118.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/UsersApi.java")).content()
                .contains(
                        // set of string
                        "ParameterizedTypeReference<Set<String>> localVarReturnType = new"
                                + " ParameterizedTypeReference<Set<String>>() {};",
                        "getUserIdSetRequestCreation().toEntity(localVarReturnType)",
                        // list of string
                        "ParameterizedTypeReference<List<String>> localVarReturnType = new"
                                + " ParameterizedTypeReference<List<String>>() {};",
                        "getUserIdListRequestCreation().toEntity(localVarReturnType)"
                );
    }

    @Test
    public void testEnumCaseInsensitive_issue8084() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/2_0/issue8084.yaml");
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOpenAPI(openAPI);
        codegen.setOutputDir(newTempFolder().toString());
        codegen.additionalProperties().put(USE_ENUM_CASE_INSENSITIVE, "true");

        Map<String, File> files = new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen))
                .generate().stream().collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("EnumTest.java"))
                .assertMethod("fromValue")
                .bodyContainsLines("if (b.value.equalsIgnoreCase(value)) {");
    }

    @Test
    public void testEnumCaseSensitive_issue8084() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/2_0/issue8084.yaml");
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOpenAPI(openAPI);
        codegen.setOutputDir(newTempFolder().toString());
        codegen.additionalProperties().put(USE_ENUM_CASE_INSENSITIVE, "false");

        Map<String, File> files = new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen))
                .generate().stream().collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("EnumTest.java"))
                .assertMethod("fromValue")
                .bodyContainsLines("if (b.value.equals(value)) {");
    }

    @Test
    public void testMapOfInnerEnum_issue19393() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/issue_19393_map_of_inner_enum.yaml");
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOpenAPI(openAPI);
        codegen.setOutputDir(newTempFolder().toString());

        Map<String, File> files = new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen))
                .generate().stream().collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("EmployeeWithMapOfEnum.java"))
                .assertProperty("projectRole")
                .withType("Map<String, InnerEnum>");

        JavaFileAssert.assertThat(files.get("EmployeeWithMultiMapOfEnum.java"))
                .assertProperty("projectRoles")
                .withType("Map<String, Set<InnerEnum>>");
    }

    @Test
    public void testWebClientResponseTypeWithUseAbstractionForFiles_issue16589() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_ABSTRACTION_FOR_FILES, true)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setInputSpec("src/test/resources/3_0/issue13146_file_abstraction_response.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(output.resolve("src/main/java/xyz/abcdef/api/ResourceApi.java"),
                "Mono<org.springframework.core.io.Resource> resourceInResponse()",
                "Mono<ResponseEntity<org.springframework.core.io.Resource>> resourceInResponseWithHttpInfo()",
                "ParameterizedTypeReference<org.springframework.core.io.Resource> localVarReturnType = new ParameterizedTypeReference<org.springframework.core.io.Resource>()"
        );
    }

    @Test
    public void testHandleConstantParams() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/java/autoset_constant.yaml");
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());
        codegen.additionalProperties().put(CodegenConstants.AUTOSET_CONSTANTS, "true");
        codegen.setAutosetConstants(true);

        Map<String, File> files = new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen))
                .generate().stream().collect(Collectors.toMap(File::getName, Function.identity()));

        File apiFile = files.get("HelloExampleApi.java");
        Assertions.assertNotNull(apiFile);
        JavaFileAssert.assertThat(apiFile)
                .assertMethod("helloCall", "String", "ApiCallback")
                .bodyContainsLines("localVarHeaderParams.put(\"X-CUSTOM_CONSTANT_HEADER\", \"CONSTANT_VALUE\")");
    }

    @Test
    public void testAllOfWithSinglePrimitiveTypeRef() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/allof_primitive.yaml");
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());
        codegen.setAutosetConstants(true);

        Map<String, File> files = new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen))
                .generate().stream().collect(Collectors.toMap(File::getName, Function.identity()));

        assertNull(files.get("AllOfDatetime.java"));
    }

    @Test
    public void testOpenapiGeneratorIgnoreListOption() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/allof_primitive.yaml");
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());
        codegen.setAutosetConstants(true);
        codegen.openapiGeneratorIgnoreList().add("README.md");
        codegen.openapiGeneratorIgnoreList().add("pom.xml");

        Map<String, File> files = new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen))
                .generate().stream().collect(Collectors.toMap(File::getName, Function.identity()));

        // make sure README.md and pom.xml are not generated
        assertNull(files.get("README.md"));
        assertNull(files.get("pom.xml"));
    }

    @Test
    public void testEnumDiscriminatorDefaultValueIsNotString() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = TestUtils.parseFlattenSpec(
                "src/test/resources/3_0/enum_discriminator_inheritance.yaml");
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());

        Map<String, File> files = new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen))
                .generate().stream().collect(Collectors.toMap(File::getName, Function.identity()));

        Map<String, String> expectedContents = Map.of(
                "Cat", "this.petType = PetTypeEnum.CATTY",
                "Dog", "this.petType = PetTypeEnum.DOG",
                "Gecko", "this.petType = PetTypeEnum.GECKO",
                "Chameleon", "this.petType = PetTypeEnum.CAMO",
                "MiniVan", "this.carType = CarType.MINI_VAN",
                "CargoVan", "this.carType = CarType.CARGO_VAN",
                "SUV", "this.carType = CarType.SUV",
                "Truck", "this.carType = CarType.TRUCK",
                "Sedan", "this.carType = CarType.SEDAN"

        );
        for (Map.Entry<String, String> e : expectedContents.entrySet()) {
            String modelName = e.getKey();
            String expectedContent = e.getValue();
            File entityFile = files.get(modelName + ".java");
            assertNotNull(entityFile);
            assertThat(entityFile).content().doesNotContain("Type = this.getClass().getSimpleName();");
            assertThat(entityFile).content().contains(expectedContent);
        }
    }

    @Test
    public void testRestTemplateHandleURIEnum() {
        String[] expectedInnerEnumLines = new String[]{
                "V1_SCHEMA_JSON(URI.create(\"https://example.com/v1/schema.json\"))",
                "V2_SCHEMA_JSON(URI.create(\"https://example.com/v2/schema.json\"))"
        };

        String[] expectedEnumLines = new String[]{
                "V1_METADATA_JSON(URI.create(\"https://example.com/v1/metadata.json\"))",
                "V2_METADATA_JSON(URI.create(\"https://example.com/v2/metadata.json\"))"
        };

        testHandleURIEnum(JavaClientCodegen.RESTTEMPLATE, expectedInnerEnumLines, expectedEnumLines);
    }

    @Test
    public void testOkHttpBinaryResponseDetectionIndependentOfSerializer() {
        // Jackson's TypeReference and JSON-B's GenericType resolve byte[] to the raw class (toString() "class [B"),
        // so the binary-response check in ApiClient must not rely on Gson's TypeToken.toString() == "byte[]" alone.
        for (String serializer : List.of("gson", "jackson", "jsonb")) {
            final Path output = newTempFolder();
            final CodegenConfigurator configurator = new CodegenConfigurator()
                    .setGeneratorName(JAVA_GENERATOR)
                    .setLibrary(JavaClientCodegen.OKHTTP)
                    .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, serializer)
                    .setInputSpec("src/test/resources/3_0/issue13146_file_abstraction_response.yaml")
                    .setOutputDir(output.toString().replace("\\", "/"));

            List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
            validateJavaSourceFiles(files);

            assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java"))
                    .content()
                    .contains("if (byte[].class.equals(returnType) || \"byte[]\".equals(returnType.toString())) {");
        }
    }

    @Test
    public void testOkHttpBuilderAdditionalPropertiesHelperDoesNotShadowSetters() {
        // the builder's additional-properties helper must not share its name with a generated
        // property setter, otherwise a declared property named `additionalProperties` of type
        // Map<String, Object> on an additionalProperties:true schema produces an uncompilable Builder
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/petstore-with-fake-endpoints-models-for-testing-okhttp-gson.yaml",
                JavaClientCodegen.OKHTTP,
                Map.of(AbstractJavaCodegen.GENERATE_BUILDERS, Boolean.TRUE,
                        CodegenConstants.SERIALIZATION_LIBRARY, "jackson",
                        CodegenConstants.DISALLOW_ADDITIONAL_PROPERTIES_IF_NOT_PRESENT, Boolean.FALSE));

        assertThat(files.get("AdditionalPropertiesClass.java").toPath()).content()
                .contains("public AdditionalPropertiesClass.Builder putAdditionalProperties(Map<String, Object> additionalProperties) {")
                .contains(".putAdditionalProperties(getAdditionalProperties())")
                .doesNotContain("Builder additionalProperties(Map<String, Object>");
    }

    @Test
    public void testOkHttpGsonHandleURIEnum() {
        String[] expectedInnerEnumLines = new String[]{
                "V1_SCHEMA_JSON(URI.create(\"https://example.com/v1/schema.json\"))",
                "V2_SCHEMA_JSON(URI.create(\"https://example.com/v2/schema.json\"))",
                "jsonWriter.value(enumeration.getValue().toASCIIString())",
                "URI value =  URI.create(jsonReader.nextString())",
                "URI value = URI.create(jsonElement.getAsString())"
        };

        String[] expectedEnumLines = new String[]{
                "V1_METADATA_JSON(URI.create(\"https://example.com/v1/metadata.json\"))",
                "V2_METADATA_JSON(URI.create(\"https://example.com/v2/metadata.json\"))",
                "jsonWriter.value(enumeration.getValue().toASCIIString())",
                "URI value = URI.create(jsonReader.nextString())",
                "URI value = URI.create(jsonElement.getAsString())"
        };

        testHandleURIEnum(JavaClientCodegen.OKHTTP_GSON, expectedInnerEnumLines, expectedEnumLines);
    }

    @Test
    public void testMicroprofileHandleURIEnum() {
        String[] expectedInnerEnumLines = new String[]{
                "V1_SCHEMA_JSON(URI.create(\"https://example.com/v1/schema.json\"))",
                "V2_SCHEMA_JSON(URI.create(\"https://example.com/v2/schema.json\"))",
                "generator.write(obj.value.toASCIIString())"
        };

        String[] expectedEnumLines = new String[]{
                "V1_METADATA_JSON(URI.create(\"https://example.com/v1/metadata.json\"))",
                "V2_METADATA_JSON(URI.create(\"https://example.com/v2/metadata.json\"))"
        };

        testHandleURIEnum(JavaClientCodegen.MICROPROFILE, expectedInnerEnumLines, expectedEnumLines);
    }

    @Test
    public void testHandleURIEnumWithXml() {
        for (String library : List.of(
                JavaClientCodegen.OKHTTP_GSON,
                JavaClientCodegen.OKHTTP,
                JavaClientCodegen.RESTTEMPLATE,
                JavaClientCodegen.NATIVE)) {
            final Path output = newTempFolder();
            final CodegenConfigurator configurator = new CodegenConfigurator()
                    .setGeneratorName(JAVA_GENERATOR)
                    .setLibrary(library)
                    .addAdditionalProperty(CodegenConstants.WITH_XML, true)
                    .setInputSpec("src/test/resources/3_0/enum-and-inner-enum-uri.yaml")
                    .setOutputDir(output.toString().replace("\\", "/"));

            Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate()
                    .stream().collect(Collectors.toMap(File::getName, Function.identity()));

            File modelFile = files.get("Metadata.java");
            Assertions.assertNotNull(modelFile);
            JavaFileAssert.assertThat(modelFile).fileContains(
                    "@XmlEnumValue(\"https://example.com/v1/metadata.json\")",
                    "V1_METADATA_JSON(URI.create(\"https://example.com/v1/metadata.json\"))");

            File innerEnumFile = files.get("V1SchemasGetDefaultResponse.java");
            Assertions.assertNotNull(innerEnumFile);
            JavaFileAssert.assertThat(innerEnumFile).fileContains(
                    "@XmlEnumValue(\"https://example.com/v1/schema.json\")",
                    "V1_SCHEMA_JSON(URI.create(\"https://example.com/v1/schema.json\"))");
        }
    }

    @Test
    public void testXmlEnumEscapesRawValueAsJavaStringLiteral() {
        StringSchema enumSchema = new StringSchema();
        enumSchema.setEnum(List.of("say \"hello\" \\ path"));
        OpenAPI openAPI = TestUtils.createOpenAPIWithOneSchema("EscapedEnum", enumSchema);

        final Path output = newTempFolder();
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());
        codegen.additionalProperties().put(CodegenConstants.WITH_XML, true);

        Map<String, File> files = new DefaultGenerator()
                .opts(new ClientOptInput().openAPI(openAPI).config(codegen))
                .generate().stream().collect(Collectors.toMap(File::getName, Function.identity()));

        File modelFile = files.get("EscapedEnum.java");
        Assertions.assertNotNull(modelFile);
        JavaFileAssert.assertThat(modelFile).fileContains(
                "@XmlEnumValue(\"say \\\"hello\\\" \\\\ path\")");
    }

    private void testHandleURIEnum(String library, String[] expectedInnerEnumLines, String[] expectedEnumLines) {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .setInputSpec("src/test/resources/3_0/enum-and-inner-enum-uri.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate()
                .stream().collect(Collectors.toMap(File::getName, Function.identity()));

        // enum
        File modelFile = files.get("Metadata.java");
        Assertions.assertNotNull(modelFile);
        JavaFileAssert.assertThat(modelFile).fileContains(expectedEnumLines);

        // Inner enum
        File apiFile = files.get("V1SchemasGetDefaultResponse.java");
        Assertions.assertNotNull(apiFile);
        JavaFileAssert.assertThat(apiFile).fileContains(expectedInnerEnumLines);
    }

    @Test
    public void testQueryParamsExploded_whenQueryParamIsNull() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/issue_17555.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(output.resolve("src/main/java/xyz/abcdef/api/DepartmentApi.java"), "if (filter != null) {");
    }

    @Test
    public void testQueryParamsExploded_whenQueryParamIsNull_restclient() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/issue_17555.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(output.resolve("src/main/java/xyz/abcdef/api/DepartmentApi.java"), "if (filter != null) {");
    }

    @DataProvider
    public Iterator<AllOfClient> allOfClientLibraries() {
        List<AllOfClient> clients = new ArrayList<>();
        for (Library library : Library.values()) {
            clients.add(new AllOfClient(JAVA_GENERATOR, library.value, library.defaultSerializer));
        }
        clients.add(new AllOfClient(JAVA_GENERATOR, FEIGN_HC5, Serializer.JACKSON));
        androidClientLibraries().forEachRemaining(clients::add);
        clients.add(new AllOfClient("java-helidon-client", "mp", Serializer.JACKSON));
        clients.add(new AllOfClient("java-helidon-client", "se", Serializer.JACKSON));
        clients.add(new AllOfClient("java-micronaut-client", null, Serializer.JACKSON));
        clients.add(new AllOfClient("jaxrs-cxf-client", null, Serializer.JACKSON));
        return clients.iterator();
    }

    @DataProvider
    public Iterator<AllOfClient> androidClientLibraries() {
        return List.of(new AllOfClient("android", "volley", Serializer.GSON),
                new AllOfClient("android", "httpclient", Serializer.GSON)).iterator();
    }

    @DataProvider
    public Iterator<Boolean> openApiNullableModes() {
        return List.of(false, true).iterator();
    }

    @DataProvider
    public Iterator<AllOfClient> nullableClientLibraries() {
        return withNullableVariants(allOfClientLibraries());
    }

    @DataProvider
    public Iterator<AllOfClient> nullableClients() {
        return withNullableVariants(discriminatorClients());
    }

    private static Iterator<AllOfClient> withNullableVariants(Iterator<AllOfClient> clients) {
        List<AllOfClient> variants = new ArrayList<>();
        clients.forEachRemaining(client -> {
            variants.add(client);
            // Android ignores the option. MicroProfile and okhttp force it off.
            // okhttp-gson is a separate library and does use the option.
            if (!client.isAndroid() && !MICROPROFILE.equals(client.library) && !OKHTTP.equals(client.library)) {
                variants.add(new AllOfClient(client.generator, client.library, client.serializer, true));
            }
        });
        return variants.iterator();
    }

    private static final class AllOfClient {
        final String generator;
        final String library;
        final Serializer serializer;
        final boolean openApiNullable;

        AllOfClient(String generator, String library, Serializer serializer) {
            this(generator, library, serializer, false);
        }

        AllOfClient(String generator, String library, Serializer serializer, boolean openApiNullable) {
            this.generator = generator;
            this.library = library;
            this.serializer = serializer;
            this.openApiNullable = openApiNullable;
        }

        @Override
        public String toString() {
            return generator + (library == null ? "" : "/" + library) + "/" + serializer
                    + " openApiNullable=" + openApiNullable;
        }

        boolean hasReadOnlyConstructor() {
            return JAVA_GENERATOR.equals(generator);
        }

        boolean isAndroid() {
            return "android".equals(generator);
        }

        boolean usesDiscriminator() {
            return serializer != Serializer.GSON && (JAVA_GENERATOR.equals(generator) || isMicronaut());
        }

        boolean usesConstructorDelegation() {
            return OKHTTP_GSON.equals(library) || NATIVE.equals(library);
        }

        boolean hasFluentMethods() {
            return !isAndroid();
        }

        boolean hasValueEquality() {
            return !"java-helidon-client".equals(generator);
        }

        boolean hasGeneratedGsonMethods() {
            return serializer == Serializer.GSON && (OKHTTP_GSON.equals(library) || OKHTTP.equals(library));
        }

        boolean isMicronaut() {
            return "java-micronaut-client".equals(generator);
        }

        Map<String, File> models(String fixture) {
            return generate(fixture, config -> {
                if (isMicronaut()) {
                    // Plain Jackson cannot use Micronaut's introspected required-argument constructor.
                    config.addAdditionalProperty(JavaMicronautAbstractCodegen.OPT_REQUIRED_PROPERTIES_IN_CONSTRUCTOR, false);
                }
            });
        }

        Map<String, File> constructorModels(String fixture) {
            return generate(fixture, config -> {
                if (NATIVE.equals(library)) {
                    config.addAdditionalProperty(JavaClientCodegen.USE_JAKARTA_EE, true);
                }
            });
        }

        Map<String, File> generate(String fixture, Consumer<CodegenConfigurator> customize) {
            return generateFromSpec("src/test/resources/3_0/java/" + fixture + ".yaml", customize);
        }

        Map<String, File> documentedModels(String fixture) {
            return generateModels(inputWithSerializer(fixture));
        }

        ClientOptInput inputWithSerializer(String fixture) {
            return modelInput("src/test/resources/" + fixture + ".yaml", config -> {
                if (JAVA_GENERATOR.equals(generator)) {
                    config.addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, serializer.toString());
                }
            });
        }

        Map<String, File> generateFromSpec(String inputSpec, Consumer<CodegenConfigurator> customize) {
            return generateModels(modelInput(inputSpec, customize));
        }

        private ClientOptInput modelInput(String inputSpec, Consumer<CodegenConfigurator> customize) {
            CodegenConfigurator config = new CodegenConfigurator()
                    .setGeneratorName(generator)
                    .setInputSpec(inputSpec)
                    .setOutputDir(newTempFolder().toString())
                    .setModelPackage("org.openapitools.client.model")
                    .addGlobalProperty(MODELS, "")
                    .addGlobalProperty(MODEL_TESTS, "false")
                    .addGlobalProperty(MODEL_DOCS, "false")
                    .addAdditionalProperty(SUPPORT_URL_QUERY, false)
                    .addAdditionalProperty(JavaClientCodegen.OPENAPI_NULLABLE, openApiNullable)
                    .addAdditionalProperty(BeanValidationFeatures.USE_BEANVALIDATION, false);
            if (library != null) {
                config.setLibrary(library);
            }
            if (MICROPROFILE.equals(library)) {
                // Use the Jakarta JSON-B version available on the test classpath.
                config.addAdditionalProperty(MICROPROFILE_REST_CLIENT_VERSION, "3.0");
            }
            customize.accept(config);
            return config.toClientOptInput();
        }

        Map<String, File> generateModels(ClientOptInput input) {
            return new DefaultGenerator().opts(input).generate().stream()
                    // Vert.x also generates an RxJava wrapper with the same API file name.
                    .filter(file -> !"rxjava".equals(file.getParentFile().getName()))
                    .collect(Collectors.toMap(JavaClientCodegenTest::getUniqueName, Function.identity()));
        }

        boolean wrapsOptionalNullableProperties() {
            return openApiNullable && JAVA_GENERATOR.equals(generator) && serializer == Serializer.JACKSON;
        }

        private ObjectMapper objectMapper() {
            ObjectMapper mapper = new ObjectMapper();
            return openApiNullable ? mapper.registerModule(new JsonNullableModule()) : mapper;
        }

        Object read(String json, Class<?> type) throws Exception {
            if (hasGeneratedGsonMethods()) {
                return type.getMethod("fromJson", String.class).invoke(null, json);
            }
            if (serializer == Serializer.GSON) {
                return new Gson().fromJson(json, type);
            }
            if (serializer == Serializer.JSONB) {
                JsonbConfig config = new JsonbConfig();
                if (OKHTTP.equals(library)) {
                    // The OkHttp JSON helper registers these at runtime, outside the model package.
                    Class<?> adapter = type.getClassLoader().loadClass(type.getName() + "$CustomJsonbDeserializer");
                    config.withDeserializers((JsonbDeserializer<?>) adapter.getConstructor().newInstance());
                }
                try (Jsonb binding = JsonbBuilder.create(config)) {
                    return binding.fromJson(json, type);
                }
            }
            ObjectMapper mapper = objectMapper();
            if (!hasReadOnlyConstructor() && "EnumBundle".equals(type.getSimpleName())) {
                // These clients expose the read-only $type through get$Type() without a
                // Jackson mutator. The round-trip assertion checks the inherited id.
                mapper.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
            }
            return mapper.readValue(json, type);
        }

        boolean validatesRequiredFields() {
            return hasGeneratedGsonMethods() || (OKHTTP.equals(library) && serializer == Serializer.JSONB);
        }

        Object readResponse(String json, Class<?> type) throws Exception {
            if (hasGeneratedGsonMethods()) {
                // The model-only JSON stub has no registered factories. Install the same
                // generated validator that the HTTP client's JSON helper registers.
                Class<?> factory = type.getClassLoader().loadClass(type.getName() + "$CustomTypeAdapterFactory");
                return new com.google.gson.GsonBuilder()
                        .registerTypeAdapterFactory((com.google.gson.TypeAdapterFactory) factory.getConstructor().newInstance())
                        .create().fromJson(json, type);
            }
            return read(json, type);
        }

        Object readSubtype(String json, Class<?> parent, Class<?> child) throws Exception {
            // Some clients bind concrete models without discriminator dispatch.
            return read(json, usesDiscriminator() ? parent : child);
        }

        String write(Object model) throws Exception {
            if (hasGeneratedGsonMethods()) {
                return (String) model.getClass().getMethod("toJson").invoke(model);
            }
            if (serializer == Serializer.GSON) {
                return new Gson().toJson(model);
            }
            if (serializer == Serializer.JSONB) {
                try (Jsonb binding = JsonbBuilder.create()) {
                    return binding.toJson(model);
                }
            }
            return objectMapper().writeValueAsString(model);
        }
    }

    @Test(dataProvider = "androidClientLibraries")
    public void testAndroidNprStringDefault(AllOfClient client) throws Exception {
        Map<String, File> files = client.documentedModels("2_0/java/android-npr-string-default");
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> document = loader.loadClass("org.openapitools.client.model.CollectionDocument");
            Method version = document.getMethod("getVersion");
            Object value = document.getConstructor().newInstance();
            assertThat(version.invoke(value)).isEqualTo("1.0");
            String json = client.write(value);
            assertThat(JsonParser.parseString(json)).isEqualTo(JsonParser.parseString("{\"version\":\"1.0\"}"));
            assertThat(version.invoke(client.read(json, document))).isEqualTo("1.0");
            assertThat(version.invoke(client.read("{\"version\":\"2.0\"}", document))).isEqualTo("2.0");
        }
    }

    @Test(dataProvider = "androidClientLibraries")
    public void testAndroidJsonUtilWithErrorModel(AllOfClient client) throws Exception {
        Map<String, File> files = client.generateFromSpec("src/test/resources/2_0/java/android-npr-error.yaml",
                config -> config.addGlobalProperty(SUPPORTING_FILES, "JsonUtil.java"));
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> error = loader.loadClass("org.openapitools.client.model.Error");
            Class<?> jsonUtil = loader.loadClass("org.openapitools.client.JsonUtil");
            String json = "{\"code\":400,\"text\":\"Bad request\"}";
            Object value = jsonUtil.getMethod("deserializeToObject", String.class, Class.class).invoke(null, json, error);
            assertThat(value).isInstanceOf(error);

            String serialized = (String) jsonUtil.getMethod("serialize", Object.class).invoke(null, value);
            assertThat(JsonParser.parseString(serialized)).isEqualTo(JsonParser.parseString(json));
            List<?> errors = (List<?>) jsonUtil.getMethod("deserializeToList", String.class, Class.class)
                    .invoke(null, "[" + serialized + "]", error);
            assertThat(errors).hasSize(1);
            assertThat(errors.get(0)).isInstanceOf(error);
            assertThat(error.getMethod("getCode").invoke(errors.get(0))).isEqualTo(400);
        }
    }

    @Test(dataProvider = "androidClientLibraries")
    public void testAndroidStringDefaults(AllOfClient client) throws Exception {
        Path output = compileAllOfModels(client.models("android-string-defaults"), client, null);
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.StringDefaults");
            Object value = type.getConstructor().newInstance();
            assertThat(type.getMethod("getMissing").invoke(value)).isNull();
            JsonElement expected = new Gson().toJsonTree(Map.of(
                    "label", "ordinary", "empty", "", "nullText", "null", "trueText", "true",
                    "escaped", "\"quoted\" \\path\n\t\u2603", "count", 42, "enabled", true));
            String json = client.write(value);
            assertThat(JsonParser.parseString(json)).isEqualTo(expected);
            assertThat(JsonParser.parseString(client.write(client.read(json, type)))).isEqualTo(expected);
        }
    }

    @Test(dataProvider = "androidClientLibraries")
    public void testAndroidDollarProperties(AllOfClient client) throws Exception {
        Path output = compileAllOfModels(client.models("android-dollar-properties"), client, null);
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> plain = loader.loadClass("org.openapitools.client.model.PlainItem");
            String json = "{\"$type\":\"plain\",\"type\":\"task\",\"foo$bar\":\"one\",\"nam$$e\":\"two\"}";
            Object item = client.read(json, plain);
            assertThat(plain.getMethod("get$Type").invoke(item)).isEqualTo("plain");
            assertThat(plain.getMethod("getType").invoke(item)).isEqualTo("task");
            assertThat(JsonParser.parseString(client.write(item))).isEqualTo(JsonParser.parseString(json));

            Class<?> parent = loader.loadClass("org.openapitools.client.model.BaseWorkItem");
            Class<?> child = loader.loadClass("org.openapitools.client.model.IssueWorkItem");
            Class<?> type = loader.loadClass("org.openapitools.client.model.WorkItemType");
            assertThat(child.getSuperclass()).isEqualTo(parent);
            Object issue = child.getConstructor().newInstance();
            parent.getMethod("set$Type", String.class).invoke(issue, "IssueWorkItem");
            Object workType = type.getConstructor().newInstance();
            type.getMethod("setName", String.class).invoke(workType, "Development");
            child.getMethod("setType", type).invoke(issue, workType);

            String serialized = client.write(issue);
            assertThat(JsonParser.parseString(serialized)).isEqualTo(JsonParser.parseString(
                    "{\"$type\":\"IssueWorkItem\",\"type\":{\"name\":\"Development\"}}"));
            Object restored = client.read(serialized, child);
            assertThat(parent.getMethod("get$Type").invoke(restored)).isEqualTo("IssueWorkItem");
            assertThat(type.getMethod("getName").invoke(child.getMethod("getType").invoke(restored)))
                    .isEqualTo("Development");
        }
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testInheritedReadOnlyProperty(AllOfClient client) throws Exception {
        Map<String, File> files = client.constructorModels("issue_19537");
        // Protected fields can also be initialized directly. Check the resulting value.
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.CustomFieldActivityItem");
            assertThat(type.getSuperclass().getSimpleName()).isEqualTo("ActivityItem");
            Object child;
            if (client.hasReadOnlyConstructor()) {
                child = type.getConstructor(String.class).newInstance("member");
            } else if (client.isAndroid()) {
                child = type.getConstructor().newInstance();
                type.getMethod("setTargetMember", String.class).invoke(child, "member");
            } else {
                child = client.isMicronaut() ? type.getConstructor(String.class).newInstance("CustomFieldActivityItem")
                        : type.getConstructor().newInstance();
                new ObjectMapper().readerForUpdating(child).readValue("{\"targetMember\":\"member\"}");
            }
            assertThat(type.getMethod("getTargetMember").invoke(child)).isEqualTo("member");
        }
        assertOnlyRootDeclares(client, files, "targetMember", "ActivityItem", "CustomFieldActivityItem");
        if (!client.usesConstructorDelegation()) {
            return;
        }
        JavaFileAssert.assertThat(files.get("ActivityItem.java"))
                .assertConstructor("String").hasParameter("targetMember");
        JavaFileAssert child = JavaFileAssert.assertThat(files.get("CustomFieldActivityItem.java"))
                .extendsClass("ActivityItem");
        Assertions.assertAll(client.toString(),
                () -> child.assertConstructor("String")
                        .bodyContainsLines("super(targetMember);")
                        .toFileAssert().fileDoesNotContain("this.targetMember ="),
                () -> child.hasNoMethod("targetMember"));
    }

    @Test(dataProvider = "nullableClientLibraries")
    public void testMultilevelReadOnlyConstructor(AllOfClient client) throws Exception {
        Map<String, File> files = client.constructorModels("issue_19537_multilevel");
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.FieldChange");
            assertThat(type.getSuperclass().getSuperclass().getSimpleName()).isEqualTo("Event");
            Object child;
            if (client.hasReadOnlyConstructor()) {
                var constructor = type.getConstructor(String.class, String.class, Long.class, Integer.class);
                child = constructor.newInstance("edited", "Change", 123L, 7);
                assertThat(type.getMethod("getKind").invoke(constructor.newInstance("edited", "custom", 123L, 7))).isEqualTo("custom");
                assertThat(type.getMethod("getKind").invoke(constructor.newInstance("edited", null, 123L, 7))).isNull();
            } else if (client.isAndroid()) {
                child = type.getConstructor().newInstance();
                type.getMethod("setDetail", String.class).invoke(child, "edited");
                type.getMethod("setTimestamp", Long.class).invoke(child, 123L);
                type.getMethod("setSequence", Integer.class).invoke(child, 7);
            } else {
                if (client.isMicronaut()) {
                    var constructor = type.getConstructor(String.class, String.class);
                    child = constructor.newInstance("Change", "FieldChange");
                    Object custom = constructor.newInstance("custom", "category");
                    assertThat(type.getMethod("getKind").invoke(custom)).isEqualTo("custom");
                    assertThat(type.getMethod("getCategory").invoke(custom)).isEqualTo("category");
                    Object empty = constructor.newInstance(null, null);
                    assertThat(type.getMethod("getKind").invoke(empty)).isNull();
                    assertThat(type.getMethod("getCategory").invoke(empty)).isNull();
                } else {
                    child = type.getConstructor().newInstance();
                }
                client.objectMapper().readerForUpdating(child).readValue("{\"detail\":\"edited\",\"timestamp\":123,\"sequence\":7}");
            }
            if (!client.isMicronaut()) {
                Object defaults = type.getConstructor().newInstance();
                assertThat(type.getMethod("getKind").invoke(defaults)).isEqualTo("Change");
                assertThat(type.getMethod("getCategory").invoke(defaults)).isEqualTo("FieldChange");
            }
            assertThat(type.getMethod("getKind").invoke(child)).isEqualTo("Change");
            assertThat(type.getMethod("getCategory").invoke(child)).isEqualTo("FieldChange");
            assertThat(type.getMethod("getTimestamp").invoke(child)).isEqualTo(123L);
            assertThat(type.getMethod("getSequence").invoke(child)).isEqualTo(7);
            assertThat(type.getMethod("getDetail").invoke(child)).isEqualTo("edited");
        }
        assertOnlyRootDeclares(client, files, "timestamp", "Event", "Change", "FieldChange");
        assertOnlyRootDeclares(client, files, "sequence", "Change", "FieldChange");
        if (!client.usesConstructorDelegation()) {
            return;
        }
        JavaFileAssert.assertThat(files.get("Change.java"))
                .assertConstructor("Integer", "String", "String", "Long")
                .bodyContainsLines("super(kind, target, timestamp);", "this.sequence = sequence;");
        // FieldChange redeclares target as writable. Its other parameters must still reach
        // Change in constructor order, including the nullable timestamp declared by Event.
        JavaFileAssert fieldChange = JavaFileAssert.assertThat(files.get("FieldChange.java"))
                .hasNoMethod("timestamp")
                .hasNoMethod("sequence")
                .fileDoesNotContain("this.timestamp =", "this.sequence =", "this.kind =");
        var constructor = fieldChange.assertConstructor("String", "String", "Long", "Integer")
                .bodyContainsLines("super(sequence, kind, null, timestamp);");
        if (NATIVE.equals(client.library)) {
            fieldChange.assertMethod("actor", "String");
        }
        constructor.bodyContainsLines(NATIVE.equals(client.library) && client.openApiNullable
                ? "this.detail = detail == null ? JsonNullable.<String>undefined() : JsonNullable.of(detail);"
                : "this.detail = detail;");
    }

    private static boolean existingWrapper(AllOfClient client) {
        return JAVA_GENERATOR.equals(client.generator)
                && Set.of(NATIVE, JERSEY2, JERSEY3, OKHTTP, OKHTTP_GSON).contains(client.library);
    }

    private static ClientOptInput anyOfInput(AllOfClient client, String mode, boolean open) {
        ClientOptInput input = compositionInput(client, "issue_19009");
        input.getConfig().additionalProperties().put("anyOfRepresentation", mode);
        if (client.isMicronaut()) {
            input.getConfig().additionalProperties().put(JavaMicronautAbstractCodegen.OPT_REQUIRED_PROPERTIES_IN_CONSTRUCTOR, false);
        }
        if (open) {
            Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
            schemas.values().forEach(schema -> schema.setAdditionalProperties(null));
            schemas.get("Test").addRequiredItem("type");
        }
        return input;
    }

    @DataProvider
    public Iterator<AllOfClient> existingWrapperClients() {
        List<AllOfClient> clients = new ArrayList<>();
        nullableClients().forEachRemaining(client -> {
            if (existingWrapper(client)) {
                clients.add(client);
            }
        });
        return clients.iterator();
    }

    @Test
    public void testRestClientPrimitiveOneOfPreservesInterfaceAndExternalMappings() throws IOException {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, RESTCLIENT, Serializer.JACKSON);
        Map<String, File> interfaces = client.generate("oneof-primitives",
                config -> config.addAdditionalProperty("useOneOfInterfaces", true));
        assertThat(readGenerated(interfaces, "LogsGroupByTotal.java")).contains("public interface LogsGroupByTotal");
        for (boolean schemaMapping : List.of(true, false)) {
            Map<String, File> mapped = client.generate("oneof-primitives", config -> {
                if (schemaMapping) {
                    config.addSchemaMapping("LogsGroupByTotalString", "example.External");
                } else {
                    config.addImportMapping("LogsGroupByTotalString", "example.External");
                }
            });
            assertThat(readGenerated(mapped, "LogsGroupByTotal.java")).doesNotContain("extends AbstractOpenApiSchema");
            assertThat(readGenerated(mapped, "ExactAmount.java")).contains("extends AbstractOpenApiSchema");
        }
    }

    @Test
    public void testRestClientPrimitiveOneOf() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, RESTCLIENT, Serializer.JACKSON);
        ClientOptInput input = compositionInput(client, "oneof-primitives");
        Map<String, File> files = client.generateModels(input);
        assertThat(files).containsKeys("AbstractOpenApiSchema.java", "LogsGroupByTotal.java");
        assertThat(readGenerated(files, "AnyNumber.java")).doesNotContain("extends AbstractOpenApiSchema");
        String usage = "import org.openapitools.client.model.*;\n"
                + "class ModelUsage { void use(LogsGroupBy group) {\n"
                + "  group.setTotal(new LogsGroupByTotal(false)); Boolean flag = group.getTotal().getBoolean();\n"
                + "  String text = new LogsGroupByTotal(\"false\").getString();\n"
                + "  Double number = new LogsGroupByTotal(1.25).getDouble();\n"
                + "  AbstractOpenApiSchema total = new LogsGroupByTotal(); total.setActualInstance(true);\n"
                + "  Long id = new NullableLabel(1L).getLong(); Integer count = new BoundedCount(1).getInteger();\n"
                + "} }";
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, usage))) {
            Class<?> group = loader.loadClass("org.openapitools.client.model.LogsGroupBy");
            Class<?> total = loader.loadClass("org.openapitools.client.model.LogsGroupByTotal");
            ObjectMapper mapper = client.objectMapper();
            for (Object expected : List.of(false, true, "false", "bucket", 1.25)) {
                String json = mapper.writeValueAsString(Map.of("total", expected));
                Object value = mapper.readValue(json, group);
                Object wrapper = group.getMethod("getTotal").invoke(value);
                assertThat(total.getMethod("getActualInstance").invoke(wrapper)).isEqualTo(expected);
                Object constructed = total.getConstructor(expected.getClass()).newInstance(expected);
                assertThat(wrapper).isEqualTo(constructed).hasSameHashCodeAs(constructed);
                assertThat(mapper.writeValueAsString(value)).isEqualTo(json);
            }
            Object absent = mapper.readValue("{}", group);
            assertThat(group.getMethod("getTotal").invoke(absent)).isNull();
            assertThat(mapper.writeValueAsString(absent)).isEqualTo("{}");
            for (String invalid : List.of("null", "[]", "{}", "1e309", "1e-500")) {
                assertThatThrownBy(() -> mapper.readValue("{\"total\":" + invalid + "}", group))
                        .isInstanceOf(IOException.class);
            }
            assertThat(mapper.readValue("null", loader.loadClass("org.openapitools.client.model.NullableLabel"))).isNull();
        }
    }

    @Test
    public void testRestClientPrimitiveOneOfDefault() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, RESTCLIENT, Serializer.JACKSON);
        ClientOptInput input = compositionInput(client, "oneof-primitives");
        input.getOpenAPI().getComponents().getSchemas().get("LogsGroupByTotal").setDefault(false);
        Map<String, File> files = client.generateModels(input);
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> group = loader.loadClass("org.openapitools.client.model.LogsGroupBy");
            ObjectMapper mapper = client.objectMapper();
            assertThat(mapper.writeValueAsString(group.getConstructor().newInstance())).isEqualTo("{\"total\":false}");
            assertThat(mapper.writeValueAsString(mapper.readValue("{}", group))).isEqualTo("{\"total\":false}");
            for (String token : List.of("true", "\"false\"", "1.25")) {
                String wire = "{\"total\":" + token + "}";
                assertThat(mapper.writeValueAsString(mapper.readValue(wire, group))).isEqualTo(wire);
            }
        }
    }

    @Test
    public void testRestClientPrimitiveOneOfNumericDefaults() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, RESTCLIENT, Serializer.JACKSON);
        ClientOptInput input = compositionInput(client, "oneof-primitives");
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        schemas.put("RoundedAmount", new ComposedSchema().addOneOfItem(new IntegerSchema())
                .addOneOfItem(new NumberSchema().format("float")));
        Schema<?> ratio = schemas.get("Ratio");
        ratio.getOneOf().get(0).maximum(BigDecimal.ONE).exclusiveMaximum(true);
        // Ambiguous, below the minimum, equal to an exclusive maximum, and ambiguous after float conversion.
        schemas.get("OneNumber").setDefault(1.0);
        schemas.get("BoundedCount").setDefault(0);
        ratio.setDefault(1.0);
        schemas.get("RoundedAmount").setDefault(1.00000001);
        // These integral decimals select exactly one integer branch.
        schemas.get("SplitCount").setDefault(1.0);
        schemas.get("NullableLabel").setDefault(7.0);
        Schema<?> group = schemas.get("LogsGroupBy");
        for (String name : List.of("OneNumber", "BoundedCount", "Ratio", "RoundedAmount", "SplitCount", "NullableLabel")) {
            group.addProperty(name, new Schema<>().$ref("#/components/schemas/" + name));
        }
        Map<String, File> files = client.generateModels(input);
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.LogsGroupBy");
            ObjectMapper mapper = client.objectMapper();
            JsonNode defaults = mapper.valueToTree(type.getConstructor().newInstance());
            for (String key : List.of("OneNumber", "BoundedCount", "Ratio", "RoundedAmount")) {
                assertThat(defaults.hasNonNull(key)).as(key).isFalse();
            }
            assertThat(defaults.get("SplitCount").intValue()).isEqualTo(1);
            assertThat(defaults.get("NullableLabel").longValue()).isEqualTo(7L);
            assertThat(mapper.<JsonNode>valueToTree(mapper.readValue("{}", type))).isEqualTo(defaults);
        }
    }

    @Test
    public void testRestClientOneOfAndAnyOfNumericOverlap() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, RESTCLIENT, Serializer.JACKSON);
        ClientOptInput input = compositionInput(client, "oneof-primitives");
        input.getConfig().additionalProperties().put("anyOfRepresentation", "wrapper");
        Map<String, File> files = client.generateModels(input);
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> one = loader.loadClass("org.openapitools.client.model.OneNumber");
            Class<?> any = loader.loadClass("org.openapitools.client.model.AnyNumber");
            ObjectMapper mapper = client.objectMapper();
            for (String ambiguous : List.of("1", "1.0", "1e2", "2147483648")) {
                assertThatThrownBy(() -> mapper.readValue(ambiguous, one)).isInstanceOf(IOException.class);
            }
            Object value = mapper.readValue("1.25", one);
            assertThat(one.getMethod("getSchemaType").invoke(value)).isEqualTo("oneOf");
            assertThat(one.getMethod("getDouble").invoke(value)).isEqualTo(1.25);
            assertThatThrownBy(() -> one.getMethod("setActualInstance", Object.class).invoke(value, 1))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(one.getMethod("getDouble").invoke(value)).isEqualTo(1.25);
            Object first = mapper.readValue("1", any);
            assertThat(any.getMethod("getSchemaType").invoke(first)).isEqualTo("anyOf");
            assertThat(any.getMethod("getActualInstance").invoke(first)).isEqualTo(1);
        }
    }

    @Test(dataProvider = "existingWrapperClients")
    public void testExplicitAnyOfWrapper(AllOfClient client) throws Exception {
        checkAnyOfWrapper(client);
    }

    private void checkAnyOfWrapper(AllOfClient client) throws Exception {
        boolean jersey = JERSEY2.equals(client.library) || JERSEY3.equals(client.library);
        String registry = jersey ? (JERSEY2.equals(client.library) ? "javax" : "jakarta") + ".ws.rs.core.GenericType" : "Class";
        String usage = "import org.openapitools.client.model.*;\n"
                + "class ModelUsage { void use(TestA a, TestB b) {\n"
                + "  TestBase base = a; Test t = new Test(a); Test u = new Test(b);\n"
                + "  AbstractOpenApiSchema union = t; TestA first = t.getTestA();\n"
                + "  java.util.Map<String, " + registry + "<?>> types = union.getSchemas();\n"
                + "  t.setActualInstance(b); TestB second = t.getTestB();\n"
                + (OKHTTP_GSON.equals(client.library) ? "  Test raw = new Test((Object) a);\n" : "")
                + "} }";
        for (boolean open : List.of(false, true)) {
            ClientOptInput input = anyOfInput(client, "wrapper", open);
            Map<String, File> files = client.generateModels(input);
            assertThat(files).containsKeys("Test.java", "TestBase.java", "TestA.java", "TestB.java");
            assertThat(input.getOpenAPI().getComponents().getSchemas()).doesNotContainKey("TestBase");
            assertThat(input.getOpenAPI().getComponents().getSchemas().get("TestA").getAllOf().get(0))
                    .extracting(item -> ((Schema<?>) item).get$ref()).isEqualTo("#/components/schemas/Test");
            Path classes = compileAllOfModels(files, client, usage);
            if (!open) {
                continue;
            }
            try (URLClassLoader loader = modelLoader(classes)) {
                Class<?> union = loader.loadClass("org.openapitools.client.model.Test");
                Class<?> base = loader.loadClass("org.openapitools.client.model.TestBase");
                assertThat(base.getDeclaredField("type")).isNotNull();
                assertThat(base.getDeclaredFields()).noneMatch(field -> field.getName().startsWith("key"));
                Object value = union.getConstructor().newInstance();
                assertThat(union.getMethod("getSchemaType").invoke(value)).isEqualTo("anyOf");
                for (String tag : List.of("A", "B")) {
                    Class<?> leaf = loader.loadClass("org.openapitools.client.model.Test" + tag);
                    assertThat(leaf.getSuperclass().getName()).isEqualTo(base.getName());
                    assertThat(leaf.getDeclaredFields()).noneMatch(field -> field.getName().equals("type"));
                    Object child = leaf.getConstructor().newInstance();
                    String expected = tag.equals("A") ? "X" : "hello";
                    Class<?> type = leaf.getDeclaredField("key" + tag).getType();
                    leaf.getMethod("setKey" + tag, type).invoke(child, tag.equals("A") ? type.getEnumConstants()[0] : expected);
                    union.getMethod("setActualInstance", Object.class).invoke(value, child);
                    assertThat(union.getMethod("getActualInstanceRecursively").invoke(value)).isSameAs(child);
                    Assert.expectThrows(InvocationTargetException.class,
                            () -> union.getMethod("setActualInstance", Object.class).invoke(value, "invalid"));
                    assertThat(union.getMethod("getActualInstance").invoke(value)).isSameAs(child);
                    String wire = writeUnion(client, loader, union, value);
                    assertThat(wire).containsOnlyOnce("\"type\"").containsOnlyOnce("\"key" + tag + "\"");
                    assertThat(new ObjectMapper().readTree(wire)).isEqualTo(new ObjectMapper().createObjectNode()
                            .put("type", tag).put("key" + tag, expected));
                    Object restored = readUnion(client, loader, union, wire);
                    Object actual = union.getMethod("getTest" + tag).invoke(restored);
                    assertThat(actual).isExactlyInstanceOf(leaf);
                    assertThat(leaf.getMethod("getKey" + tag).invoke(actual).toString()).isEqualTo(expected);
                }
            }
        }
    }

    private static String writeUnion(AllOfClient client, ClassLoader loader, Class<?> type, Object value) throws Exception {
        if (OKHTTP.equals(client.library) && client.serializer == Serializer.JSONB) {
            return ((Jsonb) loader.loadClass("org.openapitools.client.JSON").getMethod("getJsonb").invoke(null)).toJson(value, type);
        }
        return client.write(value);
    }

    private static Object readUnion(AllOfClient client, ClassLoader loader, Class<?> type, String wire) throws Exception {
        if (OKHTTP.equals(client.library) && client.serializer == Serializer.JSONB) {
            return ((Jsonb) loader.loadClass("org.openapitools.client.JSON").getMethod("getJsonb").invoke(null)).fromJson(wire, type);
        }
        return client.read(wire, type);
    }

    private Iterator<AllOfClient> newWrapperClients(Serializer serializer) {
        List<AllOfClient> clients = new ArrayList<>();
        nprDocumentClients().forEachRemaining(client -> {
            if (!existingWrapper(client) && client.serializer == serializer) {
                clients.add(client);
            }
        });
        return clients.iterator();
    }

    @DataProvider
    public Iterator<AllOfClient> jacksonWrapperClients() {
        return newWrapperClients(Serializer.JACKSON);
    }

    @Test(dataProvider = "jacksonWrapperClients")
    public void testJacksonAnyOfWrapper(AllOfClient client) throws Exception {
        checkAnyOfWrapper(client);
    }

    @DataProvider
    public Iterator<AllOfClient> gsonWrapperClients() {
        return newWrapperClients(Serializer.GSON);
    }

    @Test(dataProvider = "gsonWrapperClients")
    public void testGsonAnyOfWrapper(AllOfClient client) throws Exception {
        checkAnyOfWrapper(client);
    }

    @DataProvider
    public Iterator<AllOfClient> jsonbWrapperClients() {
        return newWrapperClients(Serializer.JSONB);
    }

    @Test(dataProvider = "jsonbWrapperClients")
    public void testJsonbAnyOfWrapper(AllOfClient client) throws Exception {
        checkAnyOfWrapper(client);
    }

    @Test(dataProvider = "nprDocumentClients")
    public void testExplicitAnyOfInheritance(AllOfClient client) throws Exception {
        checkAnyOfPolymorphism(client, "inheritance");
    }

    private void checkAnyOfPolymorphism(AllOfClient client, String mode) throws Exception {
        Map<String, File> files = client.generateModels(anyOfInput(client, mode, true));
        Path classes = compileAllOfModels(files, client, "import org.openapitools.client.model.*; "
                + "class ModelUsage { Test value = new TestB(); Object type = value.getType(); }");
        try (URLClassLoader loader = modelLoader(classes)) {
            String prefix = "org.openapitools.client.model.";
            Class<?> union = loader.loadClass(prefix + "Test");
            Class<?> leaf = loader.loadClass(prefix + "TestB");
            assertThat(union.isInterface()).isEqualTo("interface".equals(mode));
            if (!union.isInterface()) {
                assertThat(leaf.getSuperclass()).isEqualTo(union);
            }
            Object value = leaf.getConstructor().newInstance();
            leaf.getMethod("setKeyB", String.class).invoke(value, "hello");
            String wire = writeUnion(client, loader, union, value);
            assertThat(wire).containsOnlyOnce("\"type\"").containsOnlyOnce("\"keyB\"");
            Object copy = readUnion(client, loader, union, wire);
            assertThat(copy).isExactlyInstanceOf(leaf);
            assertThat(union.getMethod("getType").invoke(copy).toString()).isEqualTo("B");
            assertThat(leaf.getMethod("getKeyB").invoke(copy)).isEqualTo("hello");
        }
    }

    private static ClientOptInput membershipInput(AllOfClient client, String mode) {
        ClientOptInput input = compositionInput(client, "anyof-memberships");
        input.getConfig().additionalProperties().put("anyOfRepresentation", mode);
        return input;
    }

    @Test(dataProvider = "nprDocumentClients")
    public void testAnyOfInterfaceHierarchy(AllOfClient client) throws Exception {
        Map<String, File> files = client.generateModels(anyOfInput(client, "interface", false));
        String type = "jaxrs-cxf-client".equals(client.generator) ? "String" : "TestBase.TypeEnum";
        Path classes = compileAllOfModels(files, client, "import org.openapitools.client.model.*; "
                + "class ModelUsage { TestBase a = new TestA(); Test t = a; Test u = new TestB(); "
                + type + " type = t.getType(); }");
        try (URLClassLoader loader = modelLoader(classes)) {
            Class<?> union = loader.loadClass("org.openapitools.client.model.Test");
            assertThat(union.isInterface()).isTrue();
            assertThat(loader.loadClass("org.openapitools.client.model.TestBase").getDeclaredField("type")).isNotNull();
            assertThat(union.getDeclaredFields()).noneMatch(field -> field.getName().startsWith("key"));
        }
    }

    @Test(dataProvider = "nprDocumentClients")
    public void testAnyOfInterfaceMemberships(AllOfClient client) throws Exception {
        Map<String, File> files = client.generateModels(membershipInput(client, "interface"));
        String usage = "import org.openapitools.client.model.*; "
                + "class ModelUsage { void use(User user, Article article, Project project, Envelope envelope) {"
                + "Result r = user; Auditable a = user; r = article; a = project; envelope.setResult(r); } }";
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, usage))) {
            for (String name : List.of("Result", "Auditable")) {
                assertThat(loader.loadClass("org.openapitools.client.model." + name).isInterface()).isTrue();
            }
            Class<?> user = loader.loadClass("org.openapitools.client.model.User");
            assertThat(user.getSuperclass()).isEqualTo(Object.class);
            assertThat(user.getDeclaredFields()).noneMatch(field -> Set.of("headline", "projectId").contains(field.getName()));
        }
    }

    @Test(dataProvider = "nprDocumentClients")
    public void testAnyOfInterfacePolymorphism(AllOfClient client) throws Exception {
        checkAnyOfPolymorphism(client, "interface");
    }

    @Test(dataProvider = "nprDocumentClients")
    public void testAnyOfInterfaceBinding(AllOfClient client) throws Exception {
        ClientOptInput input = membershipInput(client, "interface");
        if (client.isMicronaut()) {
            input.getConfig().additionalProperties().put(JavaMicronautAbstractCodegen.OPT_REQUIRED_PROPERTIES_IN_CONSTRUCTOR, false);
        }
        try (URLClassLoader loader = modelLoader(compileAllOfModels(client.generateModels(input), client, null))) {
            String prefix = "org.openapitools.client.model.";
            Class<?> envelope = loader.loadClass(prefix + "Envelope");
            Class<?> user = loader.loadClass(prefix + "User");
            Class<?> result = loader.loadClass(prefix + "Result");
            Class<?> auditable = loader.loadClass(prefix + "Auditable");
            String wire = "{\"result\":{\"username\":\"alice\"}}";
            Object container = readUnion(client, loader, envelope, wire);
            assertThat(envelope.getMethod("getResult").invoke(container)).isExactlyInstanceOf(user);
            assertThat(new ObjectMapper().readTree(writeUnion(client, loader, envelope, container)))
                    .isEqualTo(new ObjectMapper().readTree(wire));
            assertThat(readUnion(client, loader, result, "{\"headline\":\"news\"}"))
                    .isExactlyInstanceOf(loader.loadClass(prefix + "Article"));
            assertThat(readUnion(client, loader, auditable, "{\"username\":\"alice\"}")).isExactlyInstanceOf(user);
            assertThat(readUnion(client, loader, auditable, "{\"projectId\":123}"))
                    .isExactlyInstanceOf(loader.loadClass(prefix + "Project"));
            assertThatThrownBy(() -> readUnion(client, loader, result, "{}")).isInstanceOf(Exception.class);
        }
    }

    @Test(dataProvider = "nprDocumentClients")
    public void testAnyOfFallbacks(AllOfClient client) throws Exception {
        ClientOptInput input = membershipInput(client, "inheritance");
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        schemas.put("Identifier", new io.swagger.v3.oas.models.media.ComposedSchema()
                .addAnyOfItem(new io.swagger.v3.oas.models.media.StringSchema()).addAnyOfItem(new io.swagger.v3.oas.models.media.IntegerSchema()));
        if (client.isMicronaut()) {
            input.getConfig().additionalProperties().put(JavaMicronautAbstractCodegen.OPT_REQUIRED_PROPERTIES_IN_CONSTRUCTOR, false);
        }
        try (URLClassLoader loader = modelLoader(compileAllOfModels(client.generateModels(input), client, null))) {
            String prefix = "org.openapitools.client.model.";
            Class<?> wrapper = loader.loadClass(prefix + "AbstractOpenApiSchema");
            Class<?> result = loader.loadClass(prefix + "Result");
            Class<?> identifier = loader.loadClass(prefix + "Identifier");
            assertThat(wrapper.isAssignableFrom(result)).isTrue();
            assertThat(wrapper.isAssignableFrom(identifier)).isTrue();
            Method actual = wrapper.getMethod("getActualInstance");
            Object article = readUnion(client, loader, result, "{\"headline\":\"news\"}");
            assertThat(actual.invoke(article)).isExactlyInstanceOf(loader.loadClass(prefix + "Article"));
            for (String wire : List.of("123", "\"id\"")) {
                Object value = readUnion(client, loader, identifier, wire);
                assertThat(writeUnion(client, loader, identifier, value)).isEqualTo(wire);
            }
        }
    }

    @Test(dataProvider = "nprDocumentClients")
    public void testAnyOfMixedRepresentations(AllOfClient client) throws Exception {
        ClientOptInput input = compositionInput(client, "anyof-mixed");
        input.getConfig().additionalProperties().put("anyOfRepresentation", "interface");
        if (client.isMicronaut()) {
            input.getConfig().additionalProperties().put(JavaMicronautAbstractCodegen.OPT_REQUIRED_PROPERTIES_IN_CONSTRUCTOR, false);
        }
        try (URLClassLoader loader = modelLoader(compileAllOfModels(client.generateModels(input), client, null))) {
            String prefix = "org.openapitools.client.model.";
            assertThat(loader.loadClass(prefix + "Result").isInterface()).isTrue();
            Class<?> wrapper = loader.loadClass(prefix + "AbstractOpenApiSchema");
            Method actual = wrapper.getMethod("getActualInstance");
            Class<?> items = loader.loadClass(prefix + "Items");
            Class<?> labels = loader.loadClass(prefix + "Labels");
            assertThat(wrapper.isAssignableFrom(items)).isTrue();
            assertThat(wrapper.isAssignableFrom(labels)).isTrue();
            String wire = "[{\"username\":\"alice\"}]";
            Object list = readUnion(client, loader, items, wire);
            assertThat(((List<?>) actual.invoke(list)).get(0)).isExactlyInstanceOf(loader.loadClass(prefix + "User"));
            assertThat(writeUnion(client, loader, items, list)).isEqualTo(wire);
            String mapping = "{\"key\":\"hello\"}";
            Object map = readUnion(client, loader, labels, mapping);
            assertThat(actual.invoke(map)).isEqualTo(Map.of("key", "hello"));
            assertThat(writeUnion(client, loader, labels, map)).isEqualTo(mapping);
        }
    }

    @Test
    public void testAnyOfInterfaceGetterWithXml() throws IOException {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, MICROPROFILE, Serializer.JACKSON);
        ClientOptInput input = anyOfInput(client, "interface", true);
        input.getConfig().additionalProperties().put(CodegenConstants.WITH_XML, true);
        Map<String, File> files = client.generateModels(input);
        assertThat(readGenerated(files, "TestBase.java")).contains("public String getType()");
        assertThat(readGenerated(files, "Test.java")).contains("String getType();");
    }

    @Test(dataProvider = "discriminatorClients")
    public void testAnyOfSyntheticBaseForwardsNarrowedCollection(AllOfClient client) throws IOException {
        for (String mode : List.of("wrapper", "interface")) {
            ClientOptInput input = compositionInput(client, "allof-narrowed-collection");
            input.getConfig().additionalProperties().put("anyOfRepresentation", mode);
            Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
            schemas.put("OtherBundle", new ComposedSchema().addAllOfItem(new Schema<>().$ref("#/components/schemas/BaseBundle")));
            schemas.get("BaseBundle").setAnyOf(new ArrayList<>(List.of(new Schema<>().$ref("#/components/schemas/OtherBundle"),
                    new Schema<>().$ref("#/components/schemas/EnumBundle"))));
            schemas.put("BaseBundleBase", new ObjectSchema().addProperty("flag", new StringSchema()));
            schemas.put("Envelope", new ObjectSchema().addProperty("bundle", new Schema<>().$ref("#/components/schemas/BaseBundle")));
            schemas.put("BaseBundle", schemas.remove("BaseBundle"));
            String value = mode.equals("wrapper") ? "new BaseBundle(child)" : "child";
            compileAllOfModels(client.generateModels(input), client, "import org.openapitools.client.model.*;\n"
                    + "class ModelUsage {\n"
                    + "  EnumBundleElement first(EnumBundle child, java.util.List<EnumBundleElement> values, Envelope envelope) {\n"
                    + "    BaseBundleBase2<EnumBundleElement> parent = child;\n"
                    + "    parent.setValues(values);\n"
                    + "    envelope.setBundle(" + value + ");\n"
                    + "    return child.getValues().get(0);\n"
                    + "  }\n"
                    + "}\n");
        }
    }

    @Test(dataProvider = "androidClientLibraries")
    public void testAndroidAnyOfAutoPreservesClassDeclaration(AllOfClient client) throws IOException {
        ClientOptInput input = membershipInput(client, "auto");
        // Android has never consumed x-implements. Only generated anyOf memberships should be added.
        input.getOpenAPI().getComponents().getSchemas().get("User").addExtension("x-implements", List.of("Existing"));
        Map<String, File> files = client.generateModels(input);
        assertThat(readGenerated(files, "User.java"))
                .doesNotContain("implements Existing")
                .containsPattern("public class User \\{\\R\\h*@SerializedName");
    }

    private static ClientOptInput compositionInput(AllOfClient client, String fixture) {
        return client.modelInput("src/test/resources/3_0/java/" + fixture + ".yaml", config -> {
            config.addGlobalProperty(SUPPORTING_FILES, "AbstractOpenApiSchema.java");
            if (JAVA_GENERATOR.equals(client.generator) || "java-helidon-client".equals(client.generator)) {
                config.addAdditionalProperty(SERIALIZATION_LIBRARY, client.serializer.toString());
                if (Set.of(NATIVE, JERSEY2, JERSEY3, OKHTTP, OKHTTP_GSON).contains(client.library)) {
                    // Compile with the actual serializers, including JSON.GenericType for narrowed collections.
                    config.addGlobalProperty(SUPPORTING_FILES, "JSON.java,AbstractOpenApiSchema.java,ApiException.java,"
                            + "RFC3339DateFormat.java,RFC3339InstantDeserializer.java,RFC3339JavaTimeModule.java");
                }
            }
        });
    }

    @DataProvider
    public Iterator<Object[]> oneOfClientVariants() {
        List<Object[]> cases = new ArrayList<>();
        nprDocumentClients().forEachRemaining(client -> {
            cases.add(new Object[]{client, false});
            cases.add(new Object[]{client, true});
        });
        return cases.iterator();
    }

    private static ClientOptInput orderedOneOfInput(AllOfClient client, String fixture, String union, boolean reversed) {
        ClientOptInput input = compositionInput(client, fixture);
        if (reversed) {
            Collections.reverse(input.getOpenAPI().getComponents().getSchemas().get(union).getOneOf());
        }
        return input;
    }

    @Test(dataProvider = "oneOfClientVariants")
    public void testOneOfAlternativeDiscriminatorPropertyOwnership(AllOfClient client, boolean reversed) throws IOException {
        ClientOptInput input = orderedOneOfInput(client, "oneof-alternative-discriminator", "Event", reversed);
        Map<String, File> files = client.generateModels(input);
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        assertThat(schemas.get("Event").getOneOf()).hasSize(2);
        JavaFileAssert.assertThat(files.get("CpuMetricEvent.java")).extendsClass("MetricEvent");

        // A discriminator on MetricEvent does not make it the superclass of the union.
        // Flattened models need both alternatives' fields. Wrappers expose the alternatives directly.
        List<String> fields = List.of("category", "id", "metricName", "reading");
        Map<String, List<String>> properties = Map.of(
                "Event", fields,
                "PlainEvent", List.of("category", "id"),
                "MetricEvent", List.of("category", "metricName", "reading"));
        SoftAssertions softly = new SoftAssertions();
        for (String name : properties.keySet()) {
            TypeDeclaration<?> model = StaticJavaParser.parse(files.get(name + ".java")).getType(0);
            String label = client + " reversed=" + reversed + " " + name;
            CodegenModel metadata = input.getConfig().fromModel(name, schemas.get(name));
            List<String> expected = properties.get(name);
            softly.assertThat(metadata.parent).as("%s parent", label).isNull();
            softly.assertThat(metadata.allVars).as("%s effective properties", label)
                    .extracting(p -> p.baseName).containsExactlyInAnyOrderElementsOf(expected);
            List<String> declared = expected;
            if (name.equals("Event") && existingWrapper(client)) {
                declared = List.of();
                for (String alternative : List.of("PlainEvent", "MetricEvent")) {
                    softly.assertThat(model.getMethodsByName("get" + alternative)).as("%s get%s", label, alternative)
                            .extracting(MethodDeclaration::getTypeAsString).containsExactly(alternative);
                }
            } else {
                softly.assertThat(metadata.vars).as("%s local properties", label)
                        .extracting(p -> p.baseName).containsExactlyInAnyOrderElementsOf(expected);
                if (name.equals("Event")) {
                    softly.assertThat(metadata.vars).as("%s required read-only properties", label)
                            .filteredOn(p -> p.required && p.isReadOnly && Boolean.FALSE.equals(p.isOverridden))
                            .extracting(p -> p.baseName).containsExactly("metricName");
                    softly.assertThat(metadata.vars).as("%s optional nullable properties", label)
                            .filteredOn(p -> !p.required && p.isNullable && !p.isReadOnly)
                            .extracting(p -> p.baseName).containsExactly("reading");
                }
            }
            for (String field : fields) {
                boolean owner = declared.contains(field);
                softly.assertThat(model.getFieldByName(field).isPresent()).as("%s declares %s", label, field).isEqualTo(owner);
                String getter = "get" + Character.toUpperCase(field.charAt(0)) + field.substring(1);
                softly.assertThat(!model.getMethodsByName(getter).isEmpty())
                        .as("%s declares %s", label, getter).isEqualTo(owner);
            }
            softly.assertThat(!model.getMethodsByName("setReading").isEmpty()).as("%s declares setReading", label)
                    .isEqualTo(declared.contains("reading"));
        }
        softly.assertAll();
    }

    @Test(dataProvider = "oneOfClientVariants")
    public void testOneOfAlternativeDiscriminatorModelsCompile(AllOfClient client, boolean reversed) throws IOException {
        ClientOptInput input = orderedOneOfInput(client, "oneof-alternative-discriminator", "Event", reversed);
        Path classes = compileAllOfModels(client.generateModels(input), client, null);
        for (String name : List.of("Event", "PlainEvent", "MetricEvent", "CpuMetricEvent")) {
            assertThat(classes.resolve("org/openapitools/client/model/" + name + ".class"))
                    .as("%s reversed=%s compiled %s", client, reversed, name).isRegularFile();
        }
    }

    @Test
    public void testOneOfAlternativeDiscriminatorPreservesSharedType() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, RESTCLIENT, Serializer.JACKSON);
        for (boolean reversed : List.of(false, true)) {
            ClientOptInput input = orderedOneOfInput(client, "oneof-alternative-discriminator", "Event", reversed);
            Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
            // Like Atlas AlertViewForNdsGroup, the alternatives already expose different currentValue types.
            schemas.put("HostMetricValue", new ObjectSchema().addProperty("units", new StringSchema()));
            schemas.put("NumberMetricValue", new ObjectSchema().addProperty("number", new NumberSchema()));
            schemas.get("PlainEvent").addProperty("currentValue",
                    new Schema<>().$ref("#/components/schemas/HostMetricValue"));
            schemas.get("MetricEvent").addProperty("currentValue",
                    new Schema<>().$ref("#/components/schemas/NumberMetricValue"));
            try (URLClassLoader loader = modelLoader(compileAllOfModels(client.generateModels(input), client, null))) {
                String pkg = "org.openapitools.client.model.";
                Class<?> event = loader.loadClass(pkg + "Event");
                assertThat(event.getMethod("getCurrentValue").getReturnType())
                        .isEqualTo(loader.loadClass(pkg + "HostMetricValue"));
                assertThat(loader.loadClass(pkg + "MetricEvent").getMethod("getCurrentValue").getReturnType())
                        .isEqualTo(loader.loadClass(pkg + "NumberMetricValue"));
                Object value = client.read("{\"category\":\"metric\",\"metricName\":\"cpu\",\"reading\":\"42\"}", event);
                assertThat(event.getMethod("getMetricName").invoke(value)).isEqualTo("cpu");
                assertThat(event.getMethod("getReading").invoke(value)).isEqualTo("42");
            }
        }
    }

    @Test
    public void testOneOfAlternativeDiscriminatorPreservesInterface() throws IOException {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, RESTCLIENT, Serializer.JACKSON);
        ClientOptInput input = compositionInput(client, "oneof-alternative-discriminator");
        input.getConfig().additionalProperties().put(USE_ONE_OF_INTERFACES, true);
        Map<String, File> files = client.generateModels(input);
        compileAllOfModels(files, client, null);
        JavaFileAssert.assertThat(files.get("Event.java")).isInterface().hasNoMethod("getMetricName");
        JavaFileAssert.assertThat(files.get("PlainEvent.java")).implementsInterfaces("Event")
                .hasNoMethod("getMetricName").hasNoMethod("getReading");
        JavaFileAssert.assertThat(files.get("MetricEvent.java")).implementsInterfaces("Event").hasNoMethod("getId");
        JavaFileAssert.assertThat(files.get("CpuMetricEvent.java")).extendsClass("MetricEvent");
    }

    @Test(dataProvider = "oneOfClientVariants")
    public void testCircularOneOfPropertyOwnership(AllOfClient client, boolean reversed) throws IOException {
        ClientOptInput input = orderedOneOfInput(client, "oneof-circular-inheritance", "ProviderSettings", reversed);
        Map<String, File> files = client.generateModels(input);
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        assertThat(schemas.get("ProviderSettings").getOneOf()).hasSize(2);
        JavaParser parser = new JavaParser();
        SoftAssertions softly = new SoftAssertions();
        for (String name : List.of("ProviderSettings", "AwsSettings", "AzureSettings")) {
            // Inspect ownership independently of javac, including clients with string-valued enum getters.
            TypeDeclaration<?> model = parser.parse(files.get(name + ".java")).getResult().orElseThrow().getType(0);
            String label = client + " reversed=" + reversed + " " + name;
            boolean parent = name.equals("ProviderSettings");
            boolean aws = name.equals("AwsSettings");
            String local = aws ? "bucketName" : "accountName";
            List<String> expected = parent ? List.of("provider") : List.of("provider", "region", local);
            CodegenModel metadata = input.getConfig().fromModel(name, schemas.get(name));
            softly.assertThat(metadata.allVars).as("%s effective properties", label)
                    .extracting(p -> p.baseName).containsExactlyInAnyOrderElementsOf(expected);
            softly.assertThat(model.getFieldByName("provider").isPresent()).as("%s declares provider", label).isEqualTo(parent);
            for (String field : List.of("region", "bucketName", "accountName")) {
                boolean owner = !parent && expected.contains(field);
                softly.assertThat(model.getFieldByName(field).isPresent()).as("%s declares %s", label, field).isEqualTo(owner);
                for (String prefix : List.of("get", "set")) {
                    String method = prefix + Character.toUpperCase(field.charAt(0)) + field.substring(1);
                    softly.assertThat(!model.getMethodsByName(method).isEmpty()).as("%s declares %s", label, method).isEqualTo(owner);
                }
            }
            Optional<EnumDeclaration> region = model.getMembers().stream()
                    .flatMap(member -> member.toEnumDeclaration().stream())
                    .filter(type -> type.getNameAsString().equals("RegionEnum")).findFirst();
            softly.assertThat(region.isPresent()).as("%s declares RegionEnum", label).isEqualTo(!parent);
            if (!parent && region.isPresent()) {
                softly.assertThat(region.get().getEntries()).as("%s.RegionEnum", label)
                        .extracting(entry -> entry.getNameAsString()).containsExactlyInAnyOrderElementsOf(
                                aws ? List.of("EAST", "WEST") : List.of("NORTH", "SOUTH"));
            }
        }
        softly.assertAll();
    }

    @Test(dataProvider = "oneOfClientVariants")
    public void testCircularOneOfModelsCompile(AllOfClient client, boolean reversed) throws IOException {
        ClientOptInput input = orderedOneOfInput(client, "oneof-circular-inheritance", "ProviderSettings", reversed);
        Map<String, File> files = client.generateModels(input);
        compileAllOfModels(files, client, null);
        JavaFileAssert.assertThat(files.get("AwsSettings.java")).extendsClass("ProviderSettings");
        JavaFileAssert.assertThat(files.get("AzureSettings.java")).extendsClass("ProviderSettings");
    }

    @Test(dataProvider = "oneOfClientVariants")
    public void testCircularOneOfNarrowedDiscriminator(AllOfClient client, boolean reversed) throws Exception {
        ClientOptInput input = orderedOneOfInput(client, "oneof-circular-discriminator", "LogIntegrationRequest", reversed);
        Map<String, File> files = client.generateModels(input);
        assertThat(input.getOpenAPI().getComponents().getSchemas().get("LogIntegrationRequest").getOneOf()).hasSize(2);
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            assertOnlyRootDeclares(client, files, "type", "LogIntegrationRequest", "AzureLogIntegrationRequest", "S3LogIntegrationRequest");
            Assertions.assertAll(client.toString(),
                    () -> assertNarrowedDiscriminator(loader, client, "LogIntegrationRequest",
                            "AzureLogIntegrationRequest", "AZURE_LOG_EXPORT", "S3_LOG_EXPORT"),
                    () -> assertNarrowedDiscriminator(loader, client, "LogIntegrationRequest",
                            "S3LogIntegrationRequest", "S3_LOG_EXPORT", "AZURE_LOG_EXPORT"));
        }
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testCircularOneOfModelTests(AllOfClient client) throws IOException {
        for (boolean useInterface : List.of(false, true)) {
            Map<String, File> files = client.generate("oneof-circular-inheritance", config -> {
                config.addGlobalProperty(MODEL_TESTS, "true");
                config.addAdditionalProperty(USE_ONE_OF_INTERFACES, useInterface);
            });
            // Some libraries do not generate model test stubs.
            if (files.containsKey("AwsSettingsTest.java")) {
                String owner = useInterface ? "ProviderSettingsBase" : "ProviderSettings";
                assertThat(readGenerated(files, owner + "Test.java")).doesNotContain("new " + owner + "(");
            }
        }
    }

    @Test
    public void testCircularOneOfMicroProfileJavaxJsonb() throws IOException {
        // The runtime matrix uses Jakarta JSON-B. Yasson 1 requires a provider-created
        // parser when reading a buffered value through the older javax API.
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, MICROPROFILE, Serializer.JSONB);
        for (boolean useInterface : List.of(false, true)) {
            Map<String, File> files = client.generate("oneof-circular-discriminator", config -> {
                config.addAdditionalProperty(MICROPROFILE_REST_CLIENT_VERSION, "2.0");
                config.addAdditionalProperty(SERIALIZATION_LIBRARY, "jsonb");
                config.addAdditionalProperty(USE_ONE_OF_INTERFACES, useInterface);
            });
            assertThat(readGenerated(files, "LogIntegrationRequest.java"))
                    .contains("javax.json.bind.JsonbBuilder.create()", "jsonb.fromJson(json,")
                    .doesNotContain("context.deserialize(");
        }
    }

    @Test
    public void testCircularOneOfSealedInterfaces() throws Exception {
        if (Runtime.version().feature() < 17) {
            throw new org.testng.SkipException("Sealed interfaces require Java 17");
        }
        for (String library : List.of(RESTCLIENT, WEBCLIENT, MICROPROFILE)) {
            AllOfClient client = new AllOfClient(JAVA_GENERATOR, library, Serializer.JACKSON);
            ClientOptInput input = compositionInput(client, "oneof-circular-inheritance");
            input.getConfig().additionalProperties().put(USE_ONE_OF_INTERFACES, true);
            input.getConfig().additionalProperties().put(USE_SEALED_ONE_OF_INTERFACES, true);
            input.getConfig().additionalProperties().put("anyOfRepresentation", "wrapper");
            Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
            schemas.put("ProviderSettingsBase", new ObjectSchema().addProperty("label", new StringSchema()));
            schemas.get("ProviderSettings").getDiscriminator().setMapping(null);
            Map<String, File> files = client.generateModels(input);
            try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
                String pkg = "org.openapitools.client.model.";
                Class<?> parent = loader.loadClass(pkg + "ProviderSettings");
                Class<?> child = loader.loadClass(pkg + "AwsSettings");
                assertThat(child.getSuperclass().getSimpleName()).isEqualTo("ProviderSettingsBase2");
                assertThat(readUnion(client, loader, parent, "{\"provider\":\"AwsSettings\"}")).isExactlyInstanceOf(child);
                assertThat(Files.readString(files.get("ProviderSettings.java").toPath()))
                        .contains("sealed interface ProviderSettings permits ProviderSettingsBase2");
            }
        }
    }

    @Test(dataProvider = "oneOfClientVariants")
    public void testCircularOneOfJson(AllOfClient client, boolean useInterface) throws Exception {
        ClientOptInput input = compositionInput(client, "oneof-circular-inheritance");
        input.getConfig().additionalProperties().put(USE_ONE_OF_INTERFACES, useInterface);
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        schemas.putAll(TestUtils.parseSpec("src/test/resources/3_0/java/oneof-circular-discriminator.yaml")
                .getComponents().getSchemas());
        Schema<?> settings = schemas.get("ProviderSettings");
        // Atlas omits some discriminator properties from required. Dispatch still needs a tag.
        settings.setRequired(null);
        settings.getDiscriminator().mapping("THIRD", "#/components/schemas/ThirdSettings");
        settings.getDiscriminator().mapping("ALIAS", "#/components/schemas/ThirdSettings");
        // Two additional alternatives claim the same implicit tag. Neither can be selected by it.
        for (String name : List.of("FirstSettings", "SecondSettings", "ThirdSettings")) {
            Schema<?> extra = new ComposedSchema().addAllOfItem(new Schema<>().$ref("#/components/schemas/ProviderSettings"))
                    .addAllOfItem(new ObjectSchema().addProperty("label", new StringSchema()));
            if (!"ThirdSettings".equals(name)) {
                extra.addExtension("x-discriminator-value", "CONFLICT");
            }
            settings.addOneOfItem(new Schema<>().$ref("#/components/schemas/" + name));
            schemas.put(name, extra);
        }
        schemas.put("Envelope", new ObjectSchema().addProperty("settings", new Schema<>().$ref("#/components/schemas/ProviderSettings")));
        Map<String, File> files = client.generateModels(input);
        String pkg = "org.openapitools.client.model.";
        ObjectMapper mapper = new ObjectMapper();
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> parent = loader.loadClass(pkg + "ProviderSettings");
            Class<?> log = loader.loadClass(pkg + "LogIntegrationRequest");
            Class<?> envelope = loader.loadClass(pkg + "Envelope");
            assertThat(parent.isInterface()).isEqualTo(useInterface);
            assertThat(log.isInterface()).isEqualTo(useInterface);
            if (useInterface) {
                assertOnlyRootDeclares(client, files, "provider", "ProviderSettingsBase", "ProviderSettings", "AwsSettings", "AzureSettings");
                assertOnlyRootDeclares(client, files, "type", "LogIntegrationRequestBase", "LogIntegrationRequest",
                        "AzureLogIntegrationRequest", "S3LogIntegrationRequest");
                assertThat(log.getMethods()).extracting(Method::getName).doesNotContain("setType");
                assertNarrowedDiscriminator(loader, client, "LogIntegrationRequestBase",
                        "AzureLogIntegrationRequest", "AZURE_LOG_EXPORT", "S3_LOG_EXPORT");
            }
            for (boolean aws : List.of(true, false)) {
                Class<?> child = loader.loadClass(pkg + (aws ? "AwsSettings" : "AzureSettings"));
                assertThat(child.getSuperclass().getSimpleName()).isEqualTo(useInterface ? "ProviderSettingsBase" : "ProviderSettings");
                String tag = aws ? "AWS" : "AZURE";
                String wire = aws ? "{\"provider\":\"AWS\",\"region\":\"EAST\",\"bucketName\":\"logs\"}"
                        : "{\"provider\":\"AZURE\",\"region\":\"SOUTH\",\"accountName\":\"my-account\"}";
                Object value = readUnion(client, loader, parent, wire);
                assertThat(value).isExactlyInstanceOf(child);
                assertThat(parent.getMethod("getProvider").invoke(value)).hasToString(tag);
                String encoded = writeUnion(client, loader, parent, value);
                if (client.serializer == Serializer.GSON) {
                    Gson gson = client.hasGeneratedGsonMethods()
                            ? (Gson) loader.loadClass("org.openapitools.client.JSON").getMethod("getGson").invoke(null)
                            : new Gson();
                    assertThat(mapper.readTree(gson.toJson(value, parent))).isEqualTo(mapper.readTree(wire));
                }
                assertThat(encoded).containsOnlyOnce("\"provider\"").containsOnlyOnce("\"region\"");
                assertThat(mapper.readTree(encoded)).isEqualTo(mapper.readTree(wire));
                assertThat(readUnion(client, loader, child, encoded)).isExactlyInstanceOf(child);
                String nested = "{\"settings\":" + wire + "}";
                Object container = readUnion(client, loader, envelope, nested);
                assertThat(envelope.getMethod("getSettings").invoke(container)).isExactlyInstanceOf(child);
                assertThat(mapper.readTree(writeUnion(client, loader, envelope, container)))
                        .isEqualTo(mapper.readTree(nested));

                Class<?> request = loader.loadClass(pkg + (aws ? "S3LogIntegrationRequest" : "AzureLogIntegrationRequest"));
                String discriminator = aws ? "S3_LOG_EXPORT" : "AZURE_LOG_EXPORT";
                String json = writeUnion(client, loader, log, request.getConstructor().newInstance());
                assertThat(json).containsOnlyOnce("\"type\"");
                Object restored = readUnion(client, loader, log, json);
                assertThat(restored).isExactlyInstanceOf(request);
                assertThat(log.getMethod("getType").invoke(restored)).hasToString(discriminator);
                assertThat(readUnion(client, loader, request, json)).isExactlyInstanceOf(request);
            }
            for (String invalid : List.of("{}", "{\"type\":\"UNKNOWN\"}", "{\"type\":null}")) {
                assertThatThrownBy(() -> readUnion(client, loader, log, invalid), "%s %s", client, invalid)
                        .isInstanceOf(Exception.class);
            }
            assertThat(readUnion(client, loader, parent, "{\"provider\":\"ALIAS\"}"))
                    .isExactlyInstanceOf(loader.loadClass(pkg + "ThirdSettings"));
            for (String invalid : List.of("{}", "{\"provider\":\"UNKNOWN\"}", "{\"provider\":null}",
                    "{\"provider\":\"CONFLICT\"}", "{\"provider\":\"ProviderSettings\"}")) {
                assertThatThrownBy(() -> readUnion(client, loader, parent, invalid), "%s %s", client, invalid)
                        .isInstanceOf(Exception.class);
            }
        }
    }

    @Test(dataProvider = "nullableClients")
    public void testAnyOfChildPropertyOwnership_issue19009(AllOfClient client) throws IOException {
        ClientOptInput input = compositionInput(client, "issue_19009");
        Map<String, File> files = client.generateModels(input);
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        assertThat(schemas.get("Test").getAnyOf()).hasSize(2);
        JavaParser parser = new JavaParser();
        SoftAssertions softly = new SoftAssertions();
        for (String name : List.of("Test", "TestA", "TestB")) {
            // Recover declarations even when a malformed method body fails the separate compilation test.
            TypeDeclaration<?> model = parser.parse(files.get(name + ".java")).getResult().orElseThrow().getType(0);
            boolean parent = name.equals("Test");
            softly.assertThat(model.getFieldByName("type").isPresent()).as("%s declares type", name).isEqualTo(parent);
            softly.assertThat(model.getMembers().stream().anyMatch(member -> member.isEnumDeclaration()
                    && member.asEnumDeclaration().getNameAsString().equals("TypeEnum")))
                    .as("%s declares TypeEnum", name).isEqualTo(parent);
            CodegenModel metadata = input.getConfig().fromModel(name, schemas.get(name));
            List<String> expected = parent ? List.of("type") : List.of("type", "key" + name.substring("Test".length()));
            softly.assertThat(metadata.allVars).as("%s %s effective properties", client, name)
                    .extracting(p -> p.baseName).containsExactlyInAnyOrderElementsOf(expected);
            for (String suffix : List.of("A", "B")) {
                boolean owner = name.equals("Test" + suffix);
                softly.assertThat(model.getFieldByName("key" + suffix).isPresent())
                        .as("%s %s declares key%s", client, name, suffix).isEqualTo(owner);
                for (String method : List.of("getKey" + suffix, "setKey" + suffix)) {
                    softly.assertThat(!model.getMethodsByName(method).isEmpty())
                            .as("%s %s declares %s", client, name, method).isEqualTo(owner);
                }
            }
            Optional<EnumDeclaration> keyAEnum = model.getMembers().stream()
                    .flatMap(member -> member.toEnumDeclaration().stream())
                    .filter(type -> type.getNameAsString().equals("KeyAEnum")).findFirst();
            softly.assertThat(keyAEnum.isPresent()).as("%s %s declares KeyAEnum", client, name)
                    .isEqualTo(name.equals("TestA"));
            keyAEnum.ifPresent(type -> softly.assertThat(type.getEntries()).as("%s %s.KeyAEnum", client, name)
                    .extracting(entry -> entry.getNameAsString()).containsExactlyInAnyOrder("X", "Y"));
        }
        softly.assertAll();
    }

    @Test(dataProvider = "nullableClients")
    public void testAnyOfChildModelsCompile_issue19009(AllOfClient client) throws IOException {
        Map<String, File> files = client.generateModels(compositionInput(client, "issue_19009"));
        Path classes = compileAllOfModels(files, client, null);
        for (String name : List.of("Test", "TestA", "TestB")) {
            assertThat(classes.resolve("org/openapitools/client/model/" + name + ".class"))
                    .as("%s compiled %s", client, name).isRegularFile();
        }
        JavaFileAssert.assertThat(files.get("TestA.java")).extendsClass("Test");
        JavaFileAssert.assertThat(files.get("TestB.java")).extendsClass("Test");
    }

    @Test(dataProvider = "discriminatorClients")
    public void testAnyOfParentForwardsNarrowedCollection_issue19009(AllOfClient client) throws IOException {
        ClientOptInput input = compositionInput(client, "allof-narrowed-collection");
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        schemas.put("OtherBundle", new ComposedSchema().addAllOfItem(new Schema<>().$ref("#/components/schemas/BaseBundle")));
        schemas.get("BaseBundle").setAnyOf(List.of(new Schema<>().$ref("#/components/schemas/OtherBundle"),
                new Schema<>().$ref("#/components/schemas/EnumBundle")));
        // Generate the children first to exercise parent reconstruction during model processing.
        schemas.put("BaseBundle", schemas.remove("BaseBundle"));
        compileAllOfModels(client.generateModels(input), client, "import org.openapitools.client.model.*;\n"
                + "class ModelUsage {\n"
                + "  EnumBundleElement first(EnumBundle child, java.util.List<EnumBundleElement> values) {\n"
                + "    BaseBundle<EnumBundleElement> parent = child;\n"
                + "    parent.setValues(values);\n"
                + "    return child.getValues().get(0);\n"
                + "  }\n"
                + "}\n");
    }

    @DataProvider
    public Iterator<Object[]> okhttpAnyOfClients() {
        List<Object[]> clients = new ArrayList<>();
        nullableClients().forEachRemaining(client -> {
            if (OKHTTP_GSON.equals(client.library) || OKHTTP.equals(client.library)) {
                clients.add(new Object[]{client, "3.0.3"});
                clients.add(new Object[]{client, "3.1.0"});
            }
        });
        return clients.iterator();
    }

    @Test(dataProvider = "okhttpAnyOfClients")
    public void testOkhttpAnyOfDiscriminatorRoundTrip_issue19009(AllOfClient client, String version) throws Exception {
        ClientOptInput input = compositionInput(client, "issue_19009");
        if ("3.1.0".equals(version)) {
            String spec = Files.readString(Paths.get("src/test/resources/3_0/java/issue_19009.yaml"));
            input.openAPI(new OpenAPIParser().readContents(spec.replace("3.0.3", version), null, null).getOpenAPI());
            Map<String, Schema> reversed = input.getOpenAPI().getComponents().getSchemas();
            Collections.reverse(reversed.get("Test").getAnyOf());
            reversed.put("Test", reversed.remove("Test"));
        }
        // The original schemas independently forbid each other's properties. Open them
        // for binding and require the discriminator, keeping both composition edges.
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        schemas.values().forEach(schema -> schema.setAdditionalProperties(null));
        schemas.get("Test").addRequiredItem("type");
        Map<String, File> files = client.generateModels(input);
        Path classes = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "public class ModelUsage {\n"
                + "  public static Test createA() { TestA a = new TestA(); a.setKeyA(TestA.KeyAEnum.X); return a; }\n"
                + "  public static Test createB() { TestB b = new TestB(); b.setKeyB(\"hello\"); return b; }\n"
                + "}");
        try (URLClassLoader loader = modelLoader(classes)) {
            Class<?> parent = loader.loadClass("org.openapitools.client.model.Test");
            Class<?> json = loader.loadClass("org.openapitools.client.JSON");
            Class<?> usage = loader.loadClass("ModelUsage");
            Method getter = parent.getMethod("getType");
            ObjectMapper mapper = new ObjectMapper();
            boolean jsonb = client.serializer == Serializer.JSONB;
            try (Jsonb plain = jsonb ? (Jsonb) json.getMethod("getPlainJsonb").invoke(null) : null;
                 Jsonb binding = jsonb ? (Jsonb) json.getMethod("getJsonb").invoke(null) : null) {
                for (String tag : List.of("A", "B")) {
                    Object value = usage.getMethod("create" + tag).invoke(null);
                    assertThat(getter.invoke(value).toString()).isEqualTo(tag);
                    String key = "key" + tag;
                    String expected = tag.equals("A") ? "X" : "hello";
                    for (Class<?> target : List.of(parent, value.getClass())) {
                        String wire;
                        Object copy;
                        if (jsonb) {
                            wire = binding.toJson(value, target);
                            copy = binding.fromJson(wire, target);
                        } else if (client.serializer == Serializer.GSON) {
                            Gson gson = (Gson) json.getMethod("getGson").invoke(null);
                            wire = gson.toJson(value, target);
                            copy = gson.fromJson(wire, target);
                        } else {
                            ObjectMapper jackson = (ObjectMapper) json.getMethod("getMapper").invoke(null);
                            wire = jackson.writerFor(target).writeValueAsString(value);
                            copy = jackson.readValue(wire, target);
                        }
                        assertThat(wire).containsOnlyOnce("\"type\"").containsOnlyOnce("\"" + key + "\"");
                        assertThat(mapper.readTree(wire)).isEqualTo(mapper.createObjectNode().put("type", tag).put(key, expected));
                        assertThat(copy).isExactlyInstanceOf(value.getClass());
                        assertThat(getter.invoke(copy)).isEqualTo(getter.invoke(value));
                        assertThat(copy.getClass().getMethod("getKey" + tag).invoke(copy).toString()).isEqualTo(expected);
                    }
                }
            }
        }
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testInheritedIdDeclaredOnce(AllOfClient client) throws IOException {
        Map<String, File> files = client.models("allof-inherited-id");
        JavaFileAssert.assertThat(files.get("BaseBundle.java")).extendsClass("Bundle");
        JavaFileAssert.assertThat(files.get("EnumBundle.java")).extendsClass("BaseBundle");

        assertOnlyRootDeclares(client, files, "id", "Bundle", "BaseBundle", "EnumBundle");
    }

    // Jackson can round-trip a property even when each class has a separate backing field.
    private static void assertOnlyRootDeclares(AllOfClient client, Map<String, File> files, String field,
                                               String... hierarchy) throws IOException {
        List<String> owners = new ArrayList<>();
        for (String name : hierarchy) {
            if (StaticJavaParser.parse(files.get(name + ".java")).getType(0).getFieldByName(field).isPresent()) {
                owners.add(name);
            }
        }
        assertThat(owners).as("%s classes declaring %s", client, field).containsExactly(hierarchy[0]);
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testInheritedIdJsonRoundTrip(AllOfClient client) throws Exception {
        Path output = compileAllOfModels(client.models("allof-inherited-id"), client, null);
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.EnumBundle");
            Object original = client.hasReadOnlyConstructor()
                    ? type.getConstructor(String.class, Boolean.class, String.class).newInstance("B-1", true, "EnumBundle")
                    : client.read("{\"id\":\"B-1\",\"isUpdateable\":true,\"$type\":\"EnumBundle\"}", type);
            type.getMethod("setLabel", String.class).invoke(original, "Priority");
            type.getMethod("setTag", String.class).invoke(original, "urgent");

            Object restored = assertAllOfRoundTrip(client, original, "B-1");
            assertThat(type.getMethod("getLabel").invoke(restored)).isEqualTo("Priority");
            assertThat(type.getMethod("getTag").invoke(restored)).isEqualTo("urgent");
        }
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testPropertiesIntroducedByIntermediateParent(AllOfClient client) throws Exception {
        Map<String, File> files = client.models("allof-inherited-properties");

        // Android renders RankedFolder's unrelated string default as an unquoted identifier.
        if (client.isAndroid()) {
            files.remove("RankedFolder.java");
        }
        // SharedFolder repeats Entity.id across a gap, plus Folder's read-only and writable properties.
        // Each fluent method must still return SharedFolder, even when Folder owns the field.
        String update = client.hasFluentMethods()
                ? "    return folder.label(\"Priority\").tags(new ArrayList<>()).addTagsItem(\"urgent\")\n"
                + "        .attributes(new HashMap<>()).putAttributesItem(\"color\", \"red\");\n"
                : "    folder.setLabel(\"Priority\"); folder.setTags(List.of(\"urgent\"));\n"
                + "    folder.setAttributes(Map.of(\"color\", \"red\")); return folder;\n";
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "import java.util.*;\n"
                + "public class ModelUsage {\n"
                + "  public static SharedFolder update(SharedFolder folder) {\n" + update
                + "  }\n"
                + "}\n");
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> folder = loader.loadClass("org.openapitools.client.model.SharedFolder");
            Class<?> alias = loader.loadClass("org.openapitools.client.model.FolderAlias");
            Object initial = client.hasReadOnlyConstructor()
                    ? alias.getConstructor(String.class, String.class, Integer.class).newInstance("F-1", "FolderAlias", 7)
                    : client.read("{\"id\":\"F-1\",\"kind\":\"FolderAlias\",\"rank\":7}", alias);
            Object original = loader.loadClass("ModelUsage").getMethod("update", folder).invoke(null, initial);
            Class<?> type = original.getClass();
            for (Class<?> child : List.of(type, type.getSuperclass())) {
                assertThat(child.getDeclaredFields()).as("%s fields declared by %s", client, child.getSimpleName())
                        .extracting(field -> field.getName())
                        .doesNotContain("id", "rank", "label", "tags", "attributes");
            }
            assertThat(type.getMethod("getRank").getDeclaringClass().getSimpleName()).isEqualTo("Folder");
            assertThat(original.toString()).containsOnlyOnce("id: ").containsOnlyOnce("rank: ");
            if (OKHTTP_GSON.equals(client.library)) {
                // FolderAlias has no local properties, but its validator must accept every inherited key.
                assertThat(type.getField("openapiFields").get(null))
                        .isEqualTo(Set.of("id", "kind", "rank", "label", "tags", "attributes"));
            }
            Object restored = assertAllOfRoundTrip(client, original, "F-1");
            assertThat(type.getMethod("getRank").invoke(restored)).isEqualTo(7);
            assertThat(type.getMethod("getLabel").invoke(restored)).isEqualTo("Priority");
            assertThat(type.getMethod("getTags").invoke(restored)).isEqualTo(List.of("urgent"));
            assertThat(type.getMethod("getAttributes").invoke(restored)).isEqualTo(Map.of("color", "red"));
        }
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testRedeclaredPropertiesWithDifferentContracts(AllOfClient client) throws IOException {
        Map<String, File> files = client.models("allof-inherited-properties");
        JavaFileAssert ranked = JavaFileAssert.assertThat(files.get("RankedFolder.java"));
        // Android does not quote string defaults. A different contract must still be retained.
        if (!client.isAndroid()) {
            ranked.fileContains("String label = \"Inbox\";");
        } else {
            ranked.assertMethod("getLabel");
        }
        assertOnlyRootDeclares(client, files, "rank", "Folder", "RankedFolder");
        if (JAVA_GENERATOR.equals(client.generator) && client.serializer != Serializer.JSONB) {
            String annotations = JERSEY3.equals(client.library) || RESTCLIENT.equals(client.library) ? "jakarta" : "javax";
            ranked.assertMethod("getRank").hasAnnotation(annotations + ".annotation.Nonnull");
        }
    }

    private static Object assertAllOfRoundTrip(AllOfClient client, Object original, String expectedId) throws Exception {
        Class<?> type = original.getClass();
        String json = client.write(original);
        Object restored = client.read(json, type);
        assertThat(json).containsOnlyOnce("\"id\"");
        assertThat(type.getMethod("getId").invoke(restored)).isEqualTo(expectedId);
        if (client.hasValueEquality()) {
            assertThat(restored).isEqualTo(original).hasSameHashCodeAs(original);
        }
        return restored;
    }

    @DataProvider
    public Iterator<AllOfClient> discriminatorClients() {
        List<AllOfClient> clients = new ArrayList<>();
        allOfClientLibraries().forEachRemaining(clients::add);
        clients.add(new AllOfClient(JAVA_GENERATOR, FEIGN, Serializer.GSON));
        clients.add(new AllOfClient(JAVA_GENERATOR, FEIGN_HC5, Serializer.GSON));
        clients.add(new AllOfClient(JAVA_GENERATOR, OKHTTP, Serializer.JACKSON));
        clients.add(new AllOfClient(JAVA_GENERATOR, OKHTTP, Serializer.JSONB));
        clients.add(new AllOfClient(JAVA_GENERATOR, MICROPROFILE, Serializer.JACKSON));
        clients.add(new AllOfClient(JAVA_GENERATOR, REST_ASSURED, Serializer.JACKSON));
        clients.add(new AllOfClient(JAVA_GENERATOR, RETROFIT_2, Serializer.JACKSON));
        return clients.iterator();
    }

    @DataProvider
    public Iterator<Object[]> petComponentOrders() {
        List<Object[]> cases = new ArrayList<>();
        discriminatorClients().forEachRemaining(client -> {
            cases.add(new Object[]{client, false});
            cases.add(new Object[]{client, true});
        });
        return cases.iterator();
    }

    private static ClientOptInput petInput(AllOfClient client, boolean oneOfFirst) {
        ClientOptInput input = client.inputWithSerializer("3_0/java/issue_24778");
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        if (!oneOfFirst) {
            // The control differs only in the position of the oneOf referencing both children.
            schemas.put("MyPets", schemas.remove("MyPets"));
        }
        assertThat(schemas.keySet()).first().isEqualTo(oneOfFirst ? "MyPets" : "Pet");
        return input;
    }

    @Test(dataProvider = "petComponentOrders")
    public void testInheritedPropertyFlags_issue24778(AllOfClient client, boolean oneOfFirst) {
        try {
            ClientOptInput input = petInput(client, oneOfFirst);
            CodegenConfig codegen = input.getConfig();
            codegen.processOpts();
            codegen.setOpenAPI(input.getOpenAPI());
            Map<String, CodegenModel> models = new HashMap<>();
            // Visit every component in declaration order. Generating Cat in isolation misses the bug.
            input.getOpenAPI().getComponents().getSchemas().forEach((name, schema) ->
                    models.put(name, codegen.fromModel(name, schema)));
            SoftAssertions softly = new SoftAssertions();
            for (String child : List.of("Cat", "Dog")) {
                softly.assertThat(models.get(child).allVars)
                        .as("%s (%s) inherited properties of %s, MyPets first = %s", client, client.serializer, child, oneOfFirst)
                        .filteredOn(p -> Boolean.TRUE.equals(p.isOverridden))
                        .extracting(p -> p.baseName).containsExactly("petType");
            }
            softly.assertAll();
        } finally {
            GlobalSettings.reset();
        }
    }

    @Test(dataProvider = "petComponentOrders")
    public void testInheritedFluentSetterComponentOrder_issue24778(AllOfClient client, boolean oneOfFirst) throws IOException {
        Map<String, File> files = client.generateModels(petInput(client, oneOfFirst));
        // Generate MyPets to trigger the traversal, but its wrapper needs the full client runtime.
        files.remove("MyPets.java");
        String setters;
        if (!client.hasFluentMethods()) {
            setters = "    cat.setPetType(\"Cat\"); cat.setName(\"Milo\");\n"
                    + "    dog.setPetType(\"Dog\"); dog.setBark(\"Woof\");\n";
        } else {
            setters = "    cat = cat.petType(\"Cat\").name(\"Milo\");\n"
                    + "    dog = dog.petType(\"Dog\").bark(\"Woof\");\n";
        }
        compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "public class ModelUsage {\n"
                + "  public static void update(Cat cat, Dog dog) {\n"
                + setters
                + "  }\n"
                + "}");
    }

    @Test(dataProvider = "nullableClients")
    public void testInheritedFluentMethods_issue1904(AllOfClient client) throws Exception {
        Map<String, File> files = client.documentedModels("3_0/java/issue_1904");
        String update = client.hasFluentMethods()
                ? "    Bar bar = new Bar().a(\"a\").b(\"b\");\n"
                + "    return value.a(bar.getA()).state(Foo.StateEnum.OPEN).note(null).b(bar.getB())\n"
                + "        .tags(new ArrayList<>()).addTagsItem(\"red\")\n"
                + "        .labels(new HashSet<>()).addLabelsItem(\"blue\")\n"
                + "        .attributes(new HashMap<>()).putAttributesItem(\"key\", \"value\").c(\"c\");\n"
                : "    value.setA(\"a\"); value.setState(Foo.StateEnum.OPEN); value.setNote(null);\n"
                + "    value.setB(\"b\"); value.setTags(List.of(\"red\")); value.setLabels(Set.of(\"blue\"));\n"
                + "    value.setAttributes(Map.of(\"key\", \"value\")); value.setC(\"c\"); return value;\n";
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "import java.util.*;\n"
                + "public class ModelUsage {\n"
                + "  public static Baz update(Baz value) {\n" + update + "  }\n"
                + "}");
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> foo = loader.loadClass("org.openapitools.client.model.Foo");
            Class<?> bar = loader.loadClass("org.openapitools.client.model.Bar");
            Class<?> baz = loader.loadClass("org.openapitools.client.model.Baz");
            assertThat(baz.getSuperclass()).isEqualTo(bar);
            assertThat(bar.getSuperclass()).isEqualTo(foo);
            Object value = baz.getConstructor().newInstance();
            assertThat(foo.getDeclaredField("note").getType())
                    .isEqualTo(client.wrapsOptionalNullableProperties() ? JsonNullable.class : String.class);
            if (client.wrapsOptionalNullableProperties()) {
                assertThat(client.write(value)).doesNotContain("\"note\"");
            }
            assertThat(loader.loadClass("ModelUsage").getMethod("update", baz).invoke(null, value)).isSameAs(value);
            // Android already declares setId on Foo. Neither child should introduce a writer.
            for (Class<?> child : List.of(bar, baz)) {
                assertThat(child.getDeclaredMethods()).extracting(Method::getName).doesNotContain("id", "setId");
            }
            if (client.hasFluentMethods() && foo.getMethod("note", String.class).isAnnotationPresent(Deprecated.class)) {
                assertThat(baz.getMethod("note", String.class).isAnnotationPresent(Deprecated.class)).isTrue();
            }
            String json = client.write(value);
            Object restored = client.read(json, baz);
            if (client.wrapsOptionalNullableProperties()) {
                // The inherited fluent call note(null) must change undefined to explicit null.
                assertThat(json).containsOnlyOnce("\"note\":null");
                assertThat(client.write(restored)).containsOnlyOnce("\"note\":null");
            }
            for (Object instance : List.of(value, restored)) {
                assertThat(foo.getMethod("getNote").invoke(instance)).isNull();
                assertThat(foo.getMethod("getA").invoke(instance)).isEqualTo("a");
                assertThat(foo.getMethod("getState").invoke(instance).toString()).isEqualTo("OPEN");
                assertThat(bar.getMethod("getB").invoke(instance)).isEqualTo("b");
                assertThat(bar.getMethod("getTags").invoke(instance)).isEqualTo(List.of("red"));
                assertThat(bar.getMethod("getLabels").invoke(instance)).isEqualTo(Set.of("blue"));
                assertThat(bar.getMethod("getAttributes").invoke(instance)).isEqualTo(Map.of("key", "value"));
                assertThat(baz.getMethod("getC").invoke(instance)).isEqualTo("c");
            }
        }
    }

    @Test(dataProvider = "discriminatorClients")
    public void testExampleOnlyPropertiesInAllOf_issue7980(AllOfClient client) throws Exception {
        Map<String, File> files = client.documentedModels("2_0/java/issue_7980");
        for (String field : List.of("id", "type", "sequence", "note", "active")) {
            assertOnlyRootDeclares(client, files, field, "CaseEvent", "CaseStatusEvent");
        }
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "public class ModelUsage {\n"
                + "  public static Integer update(CaseStatusEvent event, CaseEvent.TypeEnum type) {\n"
                + "    CaseEvent parent = event;\n"
                + "    parent.setId(51);\n"
                + "    parent.setType(type);\n"
                + "    event.setNewStatus(\"closed\");\n"
                + "    return event.getId();\n"
                + "  }\n"
                + "}");
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> parent = loader.loadClass("org.openapitools.client.model.CaseEvent");
            Class<?> child = loader.loadClass("org.openapitools.client.model.CaseStatusEvent");
            Class<?> type = loader.loadClass(parent.getName() + "$TypeEnum");
            Object status = Arrays.stream(type.getEnumConstants()).filter(v -> "CaseStatusEvent".equals(v.toString()))
                    .findFirst().orElseThrow();
            Object event = client.isMicronaut() ? child.getConstructor(type).newInstance(status)
                    : child.getConstructor().newInstance();
            assertThat(child.getDeclaredClasses()).extracting(Class::getSimpleName).doesNotContain("TypeEnum");
            // An example neither initializes the id nor restricts the enum to that one value.
            assertThat(child.getMethod("getId").invoke(event)).isNull();
            Object note = Arrays.stream(type.getEnumConstants()).filter(v -> "CaseNoteEvent".equals(v.toString()))
                    .findFirst().orElseThrow();
            parent.getMethod("setType", type).invoke(event, note);
            assertThat(child.getMethod("getType").invoke(event)).hasToString("CaseNoteEvent");
            assertThat(loader.loadClass("ModelUsage").getMethod("update", child, type).invoke(null, event, status))
                    .isEqualTo(51);
            String json = client.write(event);
            assertThat(json).containsOnlyOnce("\"id\"").containsOnlyOnce("\"type\"");
            assertThat(new ObjectMapper().readTree(json).path("type").asText()).isEqualTo("CaseStatusEvent");
            // Plain Jackson cannot invoke Micronaut's introspected required-argument constructor.
            Object restored = client.isMicronaut()
                    ? new ObjectMapper().readerForUpdating(child.getConstructor(type).newInstance(status)).readValue(json)
                    : client.readSubtype(json, parent, child);
            assertThat(restored).isExactlyInstanceOf(child);
            assertThat(parent.getMethod("getId").invoke(restored)).isEqualTo(51);
            assertThat(child.getMethod("getType").invoke(restored)).hasToString("CaseStatusEvent");
            assertThat(child.getMethod("getNewStatus").invoke(restored)).isEqualTo("closed");
        }
    }

    @Test(dataProvider = "nullableClients")
    public void testFlattenedDocumentationInAllOf_issue7980(AllOfClient client) throws Exception {
        Map<String, File> files = client.documentedModels("3_0/java/allof-documentation");
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            for (String name : List.of("FlatRecord", "ReverseRecord")) {
                Class<?> record = loader.loadClass("org.openapitools.client.model." + name);
                assertThat(record.getSuperclass()).isEqualTo(Object.class);
                assertThat(record.getDeclaredField("number").getType()).isEqualTo(Long.class);
                assertThat(record.getDeclaredField("name").getType())
                        .isEqualTo(client.wrapsOptionalNullableProperties() ? JsonNullable.class : String.class);
                assertThat(record.getMethod("getName").getReturnType()).isEqualTo(String.class);
                assertThat(record.getMethod("getDetails").getReturnType().getSimpleName()).isEqualTo("Details");
                assertThat(record.getMethod("getTags").getGenericReturnType().getTypeName())
                        .isEqualTo("java.util.List<java.lang.String>");
            }
        }
    }

    @Test
    public void testDocumentedPropertyConstructorsAndBuilders_issue7980() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, WEBCLIENT, Serializer.JACKSON);
        Map<String, File> files = client.generateFromSpec("src/test/resources/2_0/java/issue_7980.yaml", config ->
                config.addAdditionalProperty(AbstractJavaCodegen.GENERATE_BUILDERS, true)
                        .addAdditionalProperty(AbstractJavaCodegen.GENERATE_CONSTRUCTOR_WITH_ALL_ARGS, true));
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "public class ModelUsage {\n"
                + "  public static CaseStatusEvent build() {\n"
                + "    return CaseStatusEvent.builder().id(51).newStatus(\"closed\").build();\n"
                + "  }\n"
                + "  public static CaseStatusEvent construct() {\n"
                + "    return new CaseStatusEvent(51, CaseEvent.TypeEnum.CASE_STATUS_EVENT, 7L, \"note\", true, \"closed\");\n"
                + "  }\n"
                + "}");
        try (URLClassLoader loader = modelLoader(output)) {
            for (String method : List.of("build", "construct")) {
                Object event = loader.loadClass("ModelUsage").getMethod(method).invoke(null);
                assertThat(event.getClass().getMethod("getId").invoke(event)).isEqualTo(51);
                assertThat(event.getClass().getMethod("getNewStatus").invoke(event)).isEqualTo("closed");
            }
        }
    }

    @Test(dataProvider = "nullableClients")
    public void testInheritedDocumentationInAllOf_issue7980(AllOfClient client) throws Exception {
        Map<String, File> files = client.documentedModels("3_1/java/allof-documentation");
        assertOnlyRootDeclares(client, files, "id", "Entity", "Record", "DetailedRecord");
        assertOnlyRootDeclares(client, files, "label", "Record", "DetailedRecord");
        assertOnlyRootDeclares(client, files, "tags", "Record", "DetailedRecord");
        compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "class ModelUsage {\n"
                + "  Integer update(DetailedRecord record) {\n"
                + (client.hasFluentMethods() ? "    DetailedRecord updated = record.label(\"new\").addTagsItem(\"one\");\n"
                                             : "    record.setLabel(\"new\");\n")
                + "    return record.getId();\n"
                + "  }\n"
                + "}");
    }

    @DataProvider
    public Iterator<AllOfClient> jsonPropertyOrderClients() {
        List<AllOfClient> clients = new ArrayList<>();
        discriminatorClients().forEachRemaining(client -> {
            if (client.serializer == Serializer.JACKSON && (JAVA_GENERATOR.equals(client.generator) || client.isMicronaut())) {
                clients.add(client);
            }
        });
        return clients.iterator();
    }

    @Test(dataProvider = "jsonPropertyOrderClients")
    public void testInheritedJsonPropertyOrder(AllOfClient client) throws Exception {
        Map<String, File> files = client.documentedModels("3_0/java/allof-inherited-property-order");
        assertOnlyRootDeclares(client, files, "id", "Entity", "Bar");
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> parent = loader.loadClass("org.openapitools.client.model.Entity");
            Class<?> child = loader.loadClass("org.openapitools.client.model.Bar");
            assertThat(child.getSuperclass()).isEqualTo(parent);
            Object bar = client.isMicronaut() ? child.getConstructor(String.class).newInstance("initial")
                    : child.getConstructor().newInstance();
            parent.getMethod("setId", String.class).invoke(bar, "42");
            parent.getMethod("setHref", String.class).invoke(bar, "link");
            child.getMethod("setBarPropA", String.class).invoke(bar, "A");
            child.getMethod("setFooPropB", String.class).invoke(bar, "B");

            // Bar redeclares id, so it keeps its position even though Entity owns the field.
            // Only href follows the properties explicitly ordered by Bar.
            Assertions.assertAll(client.toString(),
                    () -> assertJsonPropertyOrder(parent, "href", "id"),
                    () -> assertJsonPropertyOrder(child, "id", "barPropA", "fooPropB"),
                    () -> assertThat(client.write(bar)).isEqualTo(
                            "{\"id\":\"42\",\"barPropA\":\"A\",\"fooPropB\":\"B\",\"href\":\"link\"}"));
        }
    }

    private static void assertJsonPropertyOrder(Class<?> model, String... properties) {
        JsonPropertyOrder order = model.getDeclaredAnnotation(JsonPropertyOrder.class);
        assertThat(order).as("@JsonPropertyOrder on %s", model).isNotNull();
        assertThat(order.value()).as("property order of %s", model).containsExactly(properties);
    }

    @Test(dataProvider = "nullableClients")
    public void testRequiredInheritedProperties_issue13158(AllOfClient client) throws Exception {
        Map<String, File> files = client.documentedModels("3_0/java/issue_13158");
        assertOnlyRootDeclares(client, files, "param", "BaseValue", "RequiredValue", "RepeatedValue",
                "DocumentedValue", "IntermediateValue", "RankedValue", "OptionalValue");
        assertOnlyRootDeclares(client, files, "rank", "IntermediateValue", "RankedValue");
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "public class ModelUsage {\n"
                + "  public static String update(RepeatedValue value) {\n"
                + "    BaseValue parent = value; parent.setParam(\"first\");\n"
                + "    if (!\"first\".equals(value.getParam())) throw new AssertionError();\n"
                + (client.hasFluentMethods() ? "    value = value.param(\"second\");\n" : "    value.setParam(\"second\");\n")
                + "    return parent.getParam();\n"
                + "  }\n"
                + "  public static void state(RequiredAttributes value, Attributes.StateEnum state) { value.setState(state); }\n"
                + "}");
        try (URLClassLoader loader = modelLoader(output)) {
            String pkg = "org.openapitools.client.model.";
            Class<?> parent = loader.loadClass(pkg + "BaseValue");
            Method getter = parent.getMethod("getParam");
            for (String name : List.of("RequiredValue", "RepeatedValue", "DocumentedValue")) {
                Class<?> child = loader.loadClass(pkg + name);
                assertThat(child.getSuperclass()).isEqualTo(parent);
                if (JAVA_GENERATOR.equals(client.generator) && client.serializer == Serializer.JACKSON) {
                    ObjectMapper mapper = client.objectMapper();
                    assertThat(mapper.getDeserializationConfig().introspect(mapper.constructType(child)).findProperties())
                            .filteredOn(p -> "param".equals(p.getName())).singleElement()
                            .satisfies(p -> assertThat(p.isRequired()).isTrue());
                }
                Object value;
                if (client.isMicronaut()) {
                    value = child.getConstructor(String.class).newInstance("initial");
                    assertThat(getter.invoke(value)).isEqualTo("initial");
                } else {
                    value = child.getConstructor().newInstance();
                }
                if ("RepeatedValue".equals(name)) {
                    assertThat(loader.loadClass("ModelUsage").getMethod("update", child).invoke(null, value)).isEqualTo("second");
                }
                child.getMethod("setParam", String.class).invoke(value, "updated");
                assertThat(getter.invoke(value)).isEqualTo("updated");
                String json = client.write(value);
                assertThat(json).containsOnlyOnce("\"param\"");
                Object restored = client.isMicronaut()
                        ? client.objectMapper().readerForUpdating(child.getConstructor(String.class).newInstance("old")).readValue(json)
                        : client.readResponse(json, child);
                assertThat(getter.invoke(restored)).isEqualTo("updated");
                if (client.validatesRequiredFields()) {
                    assertThatThrownBy(() -> client.readResponse("{}", child)).hasStackTraceContaining("param");
                    if (client.hasGeneratedGsonMethods()) {
                        assertThatThrownBy(() -> client.readResponse("{\"param\":null}", child)).hasStackTraceContaining("param");
                    }
                }
            }
            Class<?> flat = loader.loadClass(pkg + "FlatValue");
            assertThat(flat.getSuperclass()).isEqualTo(Object.class);
            assertThat(flat.getDeclaredField("param").getType()).isEqualTo(String.class);
            Class<?> ranked = loader.loadClass(pkg + "RankedValue");
            assertThat(ranked.getSuperclass().getSimpleName()).isEqualTo("IntermediateValue");
            // Android already exposes a setter for every field, including read-only fields.
            assertThat(ranked.getDeclaredMethods()).extracting(Method::getName).doesNotContain("setRank");
            if (!client.isAndroid()) {
                assertThat(ranked.getMethods()).extracting(Method::getName).doesNotContain("setRank");
            }
            if (client.hasReadOnlyConstructor() || client.isMicronaut()) {
                Object value = client.isMicronaut()
                        ? ranked.getConstructor(String.class, Integer.class).newInstance("provided", 17)
                        : ranked.getConstructor(Integer.class).newInstance(17);
                assertThat(ranked.getMethod("getRank").invoke(value)).isEqualTo(17);
                if (client.isMicronaut()) {
                    assertThat(parent.getMethod("getParam").invoke(value)).isEqualTo("provided");
                }
            }
            if (client.validatesRequiredFields()) {
                Class<?> attributes = loader.loadClass(pkg + "RequiredAttributes");
                // A response may omit the write-only secret. A nullable property still needs a key.
                client.readResponse("{\"note\":null,\"sequence\":2,\"state\":\"open\"}", attributes);
                assertThatThrownBy(() -> client.readResponse("{\"sequence\":2,\"state\":\"open\"}", attributes))
                        .hasStackTraceContaining("note");
                assertThatThrownBy(() -> client.readResponse("{\"param\":\"ok\"}", ranked)).hasStackTraceContaining("rank");
                assertThatThrownBy(() -> client.readResponse("{\"note\":null}", flat)).hasStackTraceContaining("param");
                client.readResponse("{\"param\":\"ok\",\"note\":null}", flat);
                client.readResponse("{}", loader.loadClass(pkg + "OptionalValue"));
            }
        }
    }

    @Test
    public void testInheritedRequiredConstructor_issue13158() throws Exception {
        AllOfClient client = new AllOfClient("java-micronaut-client", null, Serializer.JACKSON);
        Map<String, File> files = client.constructorModels("issue_13158");
        files.keySet().retainAll(List.of("BaseValue.java", "RequiredValue.java"));
        // Test the required-only path independently of the repeated declarations.
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.RequiredValue");
            Object value = type.getConstructor(String.class).newInstance("provided");
            assertThat(type.getMethod("getParam").invoke(value)).isEqualTo("provided");
        }
    }

    @Test(dataProvider = "openApiNullableModes")
    public void testRequiredAccessorAnnotations_issue13158(boolean openApiNullable) throws IOException {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, NATIVE, Serializer.JACKSON, openApiNullable);
        Map<String, File> files = client.generate("issue_13158", config -> config
                .addAdditionalProperty(BeanValidationFeatures.USE_BEANVALIDATION, true));
        for (String name : List.of("RequiredValue", "RepeatedValue", "DocumentedValue", "IntermediateValue")) {
            JavaFileAssert.assertThat(files.get(name + ".java")).assertMethod("getParam").hasAnnotation("NotNull");
            assertThat(readGenerated(files, name + ".java")).contains("@JsonProperty(value = JSON_PROPERTY_PARAM, required = true)");
        }
        assertThat(readGenerated(files, "OptionalValue.java")).doesNotContain("@NotNull");
        assertThat(readGenerated(files, "BaseValue.java")).contains("@Size(min=2)").doesNotContain("@NotNull");
        assertThat(readGenerated(files, "Attributes.java"))
                .contains(openApiNullable ? "JsonNullable<String> note" : "private String note;");
        String attributes = readGenerated(files, "RequiredAttributes.java");
        assertThat(attributes).doesNotContain("private JsonNullable", "private String note");
        if (openApiNullable) {
            assertThat(attributes).doesNotContain("@JsonProperty(value = JSON_PROPERTY_NOTE");
        } else {
            assertThat(attributes).contains("@JsonProperty(value = JSON_PROPERTY_NOTE, required = false)");
        }
        JavaFileAssert.assertThat(files.get("RequiredAttributes.java")).assertMethod("getSecret").hasAnnotation("NotNull");
        for (String name : List.of("RequiredAttributes", "FlatValue")) {
            assertThat(StaticJavaParser.parse(files.get(name + ".java")).getType(0).getMethodsByName("getNote"))
                    .singleElement().satisfies(method -> assertThat(method.getAnnotationByName("NotNull")).isEmpty());
        }
    }

    @Test
    public void testRequiredEnumGetterWithXml_issue13158() throws IOException {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, MICROPROFILE, Serializer.JACKSON);
        Map<String, File> files = client.generate("issue_13158", config -> config
                .addAdditionalProperty(SERIALIZATION_LIBRARY, "jackson")
                .addAdditionalProperty(CodegenConstants.WITH_XML, true));
        for (String name : List.of("Attributes", "RequiredAttributes")) {
            assertThat(readGenerated(files, name + ".java")).contains("public String getState()", "void setState(StateEnum state)");
        }
    }

    @Test(dataProvider = "openApiNullableModes")
    public void testRequiredNullableBuilder_issue13158(boolean openApiNullable) throws IOException {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, WEBCLIENT, Serializer.JACKSON, openApiNullable);
        Map<String, File> files = client.generate("issue_13158", config -> config
                .addAdditionalProperty(AbstractJavaCodegen.GENERATE_BUILDERS, true));
        assertThat(readGenerated(files, "RequiredAttributes.java"))
                .contains("super.note(note);")
                .doesNotContain("this.instance.note =");
    }

    @Test
    public void testRequiredBuilderAndConstructor_issue13158() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, WEBCLIENT, Serializer.JACKSON);
        Map<String, File> files = client.generate("issue_13158", config -> config
                .addAdditionalProperty(AbstractJavaCodegen.GENERATE_BUILDERS, true)
                .addAdditionalProperty(AbstractJavaCodegen.GENERATE_CONSTRUCTOR_WITH_ALL_ARGS, true));
        files.keySet().retainAll(List.of("BaseValue.java", "RepeatedValue.java"));
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "public class ModelUsage {\n"
                + "  public static RepeatedValue build() { return RepeatedValue.builder().param(\"built\").build(); }\n"
                + "  public static RepeatedValue construct() { return new RepeatedValue(\"built\"); }\n"
                + "}");
        try (URLClassLoader loader = modelLoader(output)) {
            Method getter = loader.loadClass("org.openapitools.client.model.BaseValue").getMethod("getParam");
            Class<?> usage = loader.loadClass("ModelUsage");
            for (String method : List.of("build", "construct")) {
                Object value = usage.getMethod(method).invoke(null);
                assertThat(getter.invoke(value)).isEqualTo("built");
            }
        }
    }

    @Test(dataProvider = "discriminatorClients")
    public void testAutomaticDiscriminatorInitialization_issue10992(AllOfClient client) throws Exception {
        assertAutomaticDiscriminators(client, "", "");
    }

    @Test(dataProvider = "discriminatorClients")
    public void testAutomaticDiscriminatorWithRenamedModels_issue10992(AllOfClient client) throws Exception {
        assertAutomaticDiscriminators(client, "Api", "Dto");
    }

    @Test
    public void testAutomaticDiscriminatorBuildersAndDefaults_issue10992() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, WEBCLIENT, Serializer.JACKSON);
        ClientOptInput input = client.modelInput("src/test/resources/3_0/java/issue_10992.yaml", config ->
                config.addAdditionalProperty(AbstractJavaCodegen.GENERATE_BUILDERS, true));
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        schemas.get("Snake").addExtension("x-discriminator-value", "snake-id");
        Schema<?> rootSchema = schemas.get("A");
        rootSchema.getProperties().get("petType").setDefault("second");
        try (URLClassLoader loader = modelLoader(compileAllOfModels(client.generateModels(input), client,
                "import org.openapitools.client.model.*;\n"
                + "public class ModelUsage {\n"
                + "  public static Snake build() { return Snake.builder().build(); }\n"
                + "  public static B construct(String type) { return B.builder().petType(type).build(); }\n"
                + "}"))) {
            Class<?> usage = loader.loadClass("ModelUsage");
            Object snake = usage.getMethod("build").invoke(null);
            assertThat(snake.getClass().getMethod("getPetType").invoke(snake)).isEqualTo("snake-id");
            snake.getClass().getMethod("setPetType", String.class).invoke(snake, "custom");
            assertThat(snake.getClass().getMethod("getPetType").invoke(snake)).isEqualTo("custom");
            // Jackson's default type id still follows the runtime type after a caller changes the field.
            assertThat(new ObjectMapper().readTree(client.write(snake)).path("petType").textValue()).isEqualTo("snake-id");
            Class<?> root = loader.loadClass("org.openapitools.client.model.A");
            Method getter = root.getMethod("getPetType");
            assertThat(getter.invoke(root.getConstructor().newInstance())).isEqualTo("root");
            Class<?> ambiguous = loader.loadClass("org.openapitools.client.model.Ambiguous");
            Object choice = ambiguous.getConstructor().newInstance();
            assertThat(getter.invoke(choice)).isEqualTo("second");
            assertThat(new ObjectMapper().readTree(client.write(choice)).path("petType").textValue()).isEqualTo("second");
            Method construct = usage.getMethod("construct", String.class);
            assertThat(getter.invoke(construct.invoke(null, "custom"))).isEqualTo("custom");
            assertThat(getter.invoke(construct.invoke(null, (Object) null))).isNull();
        }
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testDiscriminatorDeclaredBelowItsField_issue19332(AllOfClient client) throws Exception {
        ClientOptInput input = client.inputWithSerializer("3_0/java/issue_10992");
        Map<String, Schema> schemas = input.getOpenAPI().getComponents().getSchemas();
        schemas.clear();
        Schema<?> parent = new ObjectSchema().addProperty("petType", new StringSchema());
        // The helper must not collide with an existing fluent method on the owner.
        parent.addProperty("initializePetType", new StringSchema());
        parent.addExtension("x-parent", true);
        schemas.put("Extensible", parent);
        Schema<?> leaf = new ComposedSchema().addAllOfItem(new Schema<>().$ref("#/components/schemas/Extensible"));
        leaf.setDiscriminator(new Discriminator().propertyName("petType").mapping("message", "#/components/schemas/Message"));
        schemas.put("Message", leaf);
        try (URLClassLoader loader = modelLoader(compileAllOfModels(client.generateModels(input), client, null))) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.Message");
            assertThat(type.getSuperclass().getSimpleName()).isEqualTo("Extensible");
            assertThat(type.getMethod("getPetType").invoke(type.getConstructor().newInstance())).isEqualTo("message");
        }
    }

    private void assertAutomaticDiscriminators(AllOfClient client, String prefix, String suffix) throws Exception {
        Map<String, File> files = client.generate("issue_10992", config -> {
            config.setModelNamePrefix(prefix).setModelNameSuffix(suffix);
            if (client.hasGeneratedGsonMethods()) {
                // Exercise the actual parent discriminator lookup on the JSON written by the new model.
                configureOkhttpGson(client, config);
            } else if (JAVA_GENERATOR.equals(client.generator)) {
                config.addAdditionalProperty(SERIALIZATION_LIBRARY, client.serializer.toString());
            }
            if (client.isMicronaut()) {
                // Exercise construction without a caller-supplied discriminator.
                config.addAdditionalProperty(JavaMicronautAbstractCodegen.OPT_REQUIRED_PROPERTIES_IN_CONSTRUCTOR, false);
                // Include implicit descendants such as C alongside the explicit mappings on A.
                config.addAdditionalProperty(LEGACY_DISCRIMINATOR_BEHAVIOR, false);
            }
        });
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            String pkg = "org.openapitools.client.model." + prefix;
            Class<?> pet = loader.loadClass(pkg + "Pet" + suffix);
            Class<?> reptile = loader.loadClass(pkg + "Reptile" + suffix);
            // An unmapped root retains the library's existing initialization policy.
            if (client.hasGeneratedGsonMethods() || NATIVE.equals(client.library)) {
                Object root = pet.getConstructor().newInstance();
                assertThat(pet.getMethod("getPetType").invoke(root))
                        .isEqualTo(client.hasGeneratedGsonMethods() ? pet.getSimpleName() : null);
            }
            Class<?> mappedRoot = loader.loadClass(pkg + "A" + suffix);
            Class<?> mappedParent = loader.loadClass(pkg + "B" + suffix);
            Class<?> mappedLeaf = loader.loadClass(pkg + "MappedLeaf" + suffix);
            Assertions.assertAll(client.toString(),
                    () -> assertAutomaticDiscriminator(client, "Reptile", reptile, pet),
                    () -> assertAutomaticDiscriminator(client, "Snake", loader.loadClass(pkg + "Snake" + suffix), reptile, pet),
                    () -> assertAutomaticDiscriminator(client, "Lizard", loader.loadClass(pkg + "Lizard" + suffix), reptile, pet),
                    () -> assertAutomaticDiscriminator(client, "root", mappedRoot),
                    () -> assertAutomaticDiscriminator(client, "b", mappedParent, mappedRoot),
                    () -> assertAutomaticDiscriminator(client, "C", loader.loadClass(pkg + "C" + suffix), mappedParent, mappedRoot),
                    () -> assertAutomaticDiscriminator(client, "mapped-leaf", mappedLeaf, mappedParent, mappedRoot),
                    () -> {
                        Object ambiguous = loader.loadClass(pkg + "Ambiguous" + suffix).getConstructor().newInstance();
                        // Neither alias is preferred, and the intermediate parent's "b" would select the wrong model.
                        assertThat(mappedRoot.getMethod("getPetType").invoke(ambiguous)).as("ambiguous mappings").isNull();
                    });
        }
    }

    private static void assertAutomaticDiscriminator(AllOfClient client, String expected, Class<?>... hierarchy) throws Exception {
        Class<?> concrete = hierarchy[0];
        Object model = concrete.getConstructor().newInstance();
        Method getter = hierarchy[hierarchy.length - 1].getMethod("getPetType");
        Class<?>[] targets = client.usesDiscriminator() || client.hasGeneratedGsonMethods()
                ? hierarchy : new Class<?>[]{concrete};
        // Jackson can emit the right type id even when the Java field is still null.
        Assertions.assertAll(concrete.getSimpleName(),
                () -> assertThat(getter.invoke(model)).as("new instance").isEqualTo(expected),
                () -> {
                    String json = client.write(model);
                    assertThat(json).containsOnlyOnce("\"petType\"");
                    assertThat(new ObjectMapper().readTree(json).path("petType").textValue())
                            .as("serialized discriminator").isEqualTo(expected);
                    for (Class<?> target : targets) {
                        Object restored = client.read(json, target);
                        assertThat(restored).as("read through %s", target).isExactlyInstanceOf(concrete);
                        assertThat(getter.invoke(restored)).as("restored through %s", target).isEqualTo(expected);
                    }
                });
    }

    @DataProvider
    public Iterator<Object[]> jacksonEnumDiscriminatorClients() {
        List<Object[]> cases = new ArrayList<>();
        discriminatorClients().forEachRemaining(client -> {
            if (client.serializer == Serializer.JACKSON && client.usesDiscriminator()) {
                cases.add(new Object[]{client, ""});
                cases.add(new Object[]{client, "Dto"});
            }
        });
        return cases.iterator();
    }

    @Test(dataProvider = "jacksonEnumDiscriminatorClients")
    public void testJacksonEnumDiscriminatorTypeName(AllOfClient client, String suffix) throws Exception {
        Map<String, File> files = client.generate("allof-enum-discriminator-mapping", config -> {
            config.setModelNameSuffix(suffix).addAdditionalProperty(SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON);
            if (client.isMicronaut()) {
                config.addAdditionalProperty(JavaMicronautAbstractCodegen.OPT_REQUIRED_PROPERTIES_IN_CONSTRUCTOR, false);
            }
        });
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            String pkg = "org.openapitools.client.model.";
            Class<?> parent = loader.loadClass(pkg + "Signal" + suffix);
            Class<?> child = loader.loadClass(pkg + "Started" + suffix);
            Class<?> ambiguous = loader.loadClass(pkg + "Stopped" + suffix);
            JsonTypeName typeName = ambiguous.getDeclaredAnnotation(JsonTypeName.class);
            if (typeName != null) {
                assertThat(typeName.value()).as("neither alias is preferred").isNotIn("stop", "end");
            }
            Object value = child.getConstructor().newInstance();
            child.getMethod("setMessage", String.class).invoke(value, "hello");
            ObjectMapper mapper = client.objectMapper();
            // A writer declared as Signal can find the mapping on the parent even when
            // serializing the runtime class directly would use the Java class name.
            for (String json : List.of(mapper.writeValueAsString(value), mapper.writerFor(parent).writeValueAsString(value))) {
                assertThat(json).as("%s %s", client, child).containsOnlyOnce("\"kind\"");
                assertThat(mapper.readTree(json).path("kind").asText()).as("%s %s", client, child).isEqualTo("start");
                for (Class<?> target : List.of(parent, child)) {
                    Object copy = mapper.readValue(json, target);
                    assertThat(copy).isExactlyInstanceOf(child);
                    assertThat(child.getMethod("getMessage").invoke(copy)).isEqualTo("hello");
                    assertThat(parent.getMethod("getKind").invoke(copy).toString()).isEqualTo("start");
                }
            }
        }
    }

    @Test(dataProvider = "discriminatorClients")
    public void testNarrowedDiscriminatorEnumInAllOf_issue25429(AllOfClient client) throws Exception {
        Map<String, File> files = client.generateFromSpec("src/test/resources/3_1/java/issue_25429.yaml", config -> {
            if (JAVA_GENERATOR.equals(client.generator)) {
                config.addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, client.serializer.toString());
            }
            if (WEBCLIENT.equals(client.library)) {
                config.addAdditionalProperty(JavaClientCodegen.DATE_LIBRARY, "java8")
                        .addAdditionalProperty(JavaClientCodegen.USE_JAKARTA_EE, true);
            }
        });
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Assertions.assertAll(client.toString(),
                    () -> assertDiscriminatorSubsets(loader, client),
                    () -> assertNarrowedDiscriminator(loader, client, "ItemDefinition", "HtmlComment", "HTML_COMMENT", "TEXTFIELD"),
                    () -> assertNarrowedDiscriminator(loader, client, "ItemDefinition", "Textfield", "TEXTFIELD", "HTML_COMMENT"));
        }
    }

    @Test
    public void testNarrowedDiscriminatorBuildersAndConstructors() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, WEBCLIENT, Serializer.JACKSON);
        Map<String, File> files = client.generateFromSpec("src/test/resources/3_1/java/issue_25429.yaml", config ->
                config.addAdditionalProperty(JavaClientCodegen.DATE_LIBRARY, "java8")
                        .addAdditionalProperty(JavaClientCodegen.USE_JAKARTA_EE, true)
                        .addAdditionalProperty(AbstractJavaCodegen.GENERATE_BUILDERS, true)
                        .addAdditionalProperty(AbstractJavaCodegen.GENERATE_CONSTRUCTOR_WITH_ALL_ARGS, true));
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client,
                "import org.openapitools.client.model.*;\n"
                + "public class ModelUsage {\n"
                + "  public static Text build(Content.KindEnum kind) { return Text.builder().kind(kind).build(); }\n"
                + "  public static Text construct(Content.KindEnum kind) { return new Text(kind); }\n"
                + "}"))) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.Content$KindEnum");
            for (String path : List.of("build", "construct")) {
                Method create = loader.loadClass("ModelUsage").getMethod(path, type);
                Object block = type.getField("BLOCK").get(null);
                Object item = create.invoke(null, block);
                assertThat(item.getClass().getMethod("getKind").invoke(item)).isSameAs(block);
                assertThatThrownBy(() -> create.invoke(null, type.getField("SCRIPT").get(null)))
                        .hasCauseInstanceOf(IllegalArgumentException.class);
            }
        }
    }

    private static void assertNarrowedDiscriminator(ClassLoader loader, AllOfClient client, String parentName, String subtype,
                                                    String discriminator, String siblingDiscriminator) throws Exception {
        Class<?> parent = loader.loadClass("org.openapitools.client.model." + parentName);
        Class<?> child = loader.loadClass("org.openapitools.client.model." + subtype);
        Class<?> type = loader.loadClass(parent.getName() + "$TypeEnum");
        Method setter = parent.getMethod("setType", type);
        Method getter = parent.getMethod("getType");
        Object item = child.getConstructor().newInstance();

        assertThat(getter.invoke(item)).as("%s default", subtype).hasToString(discriminator);
        assertThat(child.getDeclaredFields()).extracting(Field::getName).doesNotContain("type");
        assertThat(child.getDeclaredClasses()).extracting(Class::getSimpleName).doesNotContain("TypeEnum");

        // CXF exposes String getters, so conflicting enum fields can compile but lose a parent write.
        setter.invoke(item, type.getField(discriminator).get(null));
        assertThat(child.getMethod("getType").invoke(item)).as(subtype).hasToString(discriminator);

        String json = client.write(item);
        assertThat(json).containsOnlyOnce("\"type\"");
        assertThat(new ObjectMapper().readTree(json).path("type").asText()).isEqualTo(discriminator);
        Object restored = client.readSubtype(json, parent, child);
        assertThat(restored).isExactlyInstanceOf(child);
        assertThat(getter.invoke(restored)).hasToString(discriminator);

        assertThat(getter.invoke(client.read(json, child))).hasToString(discriminator);

        // Both constants are legal on the parent, but a child must retain its singleton value.
        Object invalid = type.getField(siblingDiscriminator).get(null);
        assertThatThrownBy(() -> setter.invoke(restored, invalid))
                .hasCauseInstanceOf(IllegalArgumentException.class).cause()
                .hasMessageContaining("type").hasMessageContaining(discriminator).hasMessageContaining(siblingDiscriminator);
        assertThat(getter.invoke(restored)).as("%s after a parent write of %s", subtype, siblingDiscriminator)
                .hasToString(discriminator);
        assertThatThrownBy(() -> setter.invoke(restored, new Object[]{null}))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        assertThat(getter.invoke(restored)).hasToString(discriminator);
        if (client.hasFluentMethods()) {
            Method fluent = parent.getMethod("type", type);
            assertThatThrownBy(() -> fluent.invoke(restored, invalid)).hasCauseInstanceOf(IllegalArgumentException.class);
            assertThat(getter.invoke(restored)).hasToString(discriminator);
            assertThat(child.getMethod("type", type).getReturnType()).isEqualTo(child);
            assertThat(fluent.invoke(restored, type.getField(discriminator).get(null))).isSameAs(restored);
        }
        assertThatThrownBy(() -> client.read("{\"type\":\"" + siblingDiscriminator + "\"}", child))
                .as("binding an invalid %s", subtype).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> client.read("{\"type\":null}", child)).isInstanceOf(Exception.class);
    }

    private static void assertDiscriminatorSubsets(ClassLoader loader, AllOfClient client) throws Exception {
        String pkg = "org.openapitools.client.model.";
        Class<?> parent = loader.loadClass(pkg + "Content");
        Class<?> child = loader.loadClass(pkg + "Text");
        Class<?> type = loader.loadClass(parent.getName() + "$KindEnum");
        Method setter = parent.getMethod("setKind", type);
        Method getter = parent.getMethod("getKind");
        Object text = child.getConstructor().newInstance();
        assertThat(getter.invoke(text)).as("ambiguous mappings").isNull();
        Object snippet = loader.loadClass(pkg + "Snippet").getConstructor().newInstance();
        assertThat(getter.invoke(snippet)).as("out-of-subset parent default").isNull();
        for (String constant : List.of("LINE", "BLOCK")) {
            Object value = type.getField(constant).get(null);
            setter.invoke(text, value);
            String json = client.write(text);
            String wire = "LINE".equals(constant) ? "text-line" : "text-block";
            assertThat(json).containsOnlyOnce("\"kind\"");
            assertThat(new ObjectMapper().readTree(json).path("kind").asText()).isEqualTo(wire);
            Object restored = client.readSubtype(json, parent, child);
            assertThat(restored).isExactlyInstanceOf(child);
            assertThat(getter.invoke(restored)).isEqualTo(getter.invoke(text));
        }
        assertThatThrownBy(() -> client.read("{\"kind\":\"code\"}", child)).isInstanceOf(Exception.class);
        assertThatThrownBy(() -> setter.invoke(text, type.getField("SCRIPT").get(null)))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        Object line = loader.loadClass(pkg + "Line").getConstructor().newInstance();
        assertThatThrownBy(() -> setter.invoke(line, type.getField("BLOCK").get(null)))
                .hasCauseInstanceOf(IllegalArgumentException.class);
        for (Map.Entry<String, String> entry : Map.of("Line", "text-line", "Code", "code", "Verbatim", "raw").entrySet()) {
            Object item = loader.loadClass(pkg + entry.getKey()).getConstructor().newInstance();
            assertThat(new ObjectMapper().readTree(client.write(item)).path("kind").asText())
                    .as("%s default", entry.getKey()).isEqualTo(entry.getValue());
        }
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedServerDeclaredOnce(AllOfClient client) throws IOException {
        assertOnlyRootDeclares(client, client.models("allof-narrowed-server"), "server",
                "ChangesProcessor", "VcsHostingChangesProcessor", "GitHubChangesProcessor");
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedServerThroughParent(AllOfClient client) throws Exception {
        // The static type of the receiver selects the setter overload. Both writes
        // must be visible through the GitHub-specific getter without a cast.
        Path output = compileAllOfModels(client.models("allof-narrowed-server"), client,
                "import org.openapitools.client.model.*;\n"
                + "public class ModelUsage {\n"
                + "  public static GitHubServer throughParent(GitHubServer server) {\n"
                + "    GitHubChangesProcessor child = new GitHubChangesProcessor();\n"
                + "    ChangesProcessor parent = child;\n"
                + "    parent.setServer(server);\n"
                + "    return child.getServer();\n"
                + "  }\n"
                + "  public static GitHubServer throughHosting(GitHubServer server) {\n"
                + "    GitHubChangesProcessor child = new GitHubChangesProcessor();\n"
                + "    VcsHostingChangesProcessor hosting = child;\n"
                + "    hosting.setServer(server);\n"
                + "    return child.getServer();\n"
                + "  }\n"
                + "}\n");
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> usage = loader.loadClass("ModelUsage");
            Class<?> type = loader.loadClass("org.openapitools.client.model.GitHubServer");
            Object server = type.getConstructor().newInstance();
            Assertions.assertAll(client.toString(),
                    () -> assertThat(usage.getMethod("throughParent", type).invoke(null, server))
                            .as("ChangesProcessor.setServer").isSameAs(server),
                    () -> assertThat(usage.getMethod("throughHosting", type).invoke(null, server))
                            .as("VcsHostingChangesProcessor.setServer").isSameAs(server));
        }
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedServerTypeSafety(AllOfClient client) throws IOException {
        String writes = client.hasFluentMethods()
                ? "    child = child.server(github); hosting = hosting.server(github);\n"
                + "    sibling = sibling.server(jenkins);\n"
                + "    registry.primary(parent).hosting(child).addProcessorsItem(child).addProcessorsItem(sibling);\n"
                : "    child.setServer(github); hosting.setServer(github); sibling.setServer(jenkins);\n"
                + "    registry.setPrimary(parent); registry.setHosting(child);\n"
                + "    registry.setProcessors(java.util.Arrays.asList(child, sibling));\n";
        Path output = compileAllOfModels(client.models("allof-narrowed-server"), client,
                "import org.openapitools.client.model.*;\n"
                + "class ModelUsage {\n"
                + "  void check(GitHubServer github, JenkinsServer jenkins) {\n"
                + "    GitHubChangesProcessor child = new GitHubChangesProcessor();\n"
                + "    VcsHostingChangesProcessor<GitHubServer> hosting = child;\n"
                + "    ChangesProcessor<GitHubServer> parent = hosting;\n"
                + "    parent.setServer(github);\n"
                + "    GitHubServer server = parent.getServer();\n"
                + "    JenkinsChangesProcessor sibling = new JenkinsChangesProcessor();\n"
                + "    QueuedChangesProcessor<JenkinsServer> queued = sibling;\n"
                + "    JenkinsServer other = queued.getServer();\n"
                + "    ProcessorRegistry registry = new ProcessorRegistry();\n"
                + writes
                + "    java.util.List<ChangesProcessor<?>> processors = registry.getProcessors();\n"
                + "    VcsServer any = registry.getPrimary().getServer();\n"
                + "  }\n"
                + "}\n");

        assertIncompatibleModelUsage(output,
                "void set(ChangesProcessor<GitHubServer> parent, JenkinsServer server) { parent.setServer(server); }",
                "GitHubServer");
        assertIncompatibleModelUsage(output,
                "void set(GitHubChangesProcessor child, VcsServer server) { child."
                        + (client.hasFluentMethods() ? "server" : "setServer") + "(server); }", "GitHubServer");
        assertIncompatibleModelUsage(output,
                "void set(ProcessorRegistry registry, GitHubServer server) { registry.getPrimary().setServer(server); }",
                "GitHubServer");
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedServerJsonRoundTrip(AllOfClient client) throws Exception {
        Path output = compileAllOfModels(client.models("allof-narrowed-server"), client, null);
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> child = loader.loadClass("org.openapitools.client.model.GitHubChangesProcessor");
            Class<?> parent = loader.loadClass("org.openapitools.client.model.ChangesProcessor");
            String json = "{\"kind\":\"GitHubChangesProcessor\",\"server\":{\"kind\":\"GitHubServer\","
                    + "\"url\":\"https://example.com\",\"organization\":\"acme\",\"team\":\"tools\"}}";
            ObjectMapper mapper = new ObjectMapper();
            Object processor = client.readSubtype(json, parent, child);
            String serialized = client.write(processor);
            assertThat(processor).isExactlyInstanceOf(child);
            Object server = parent.getMethod("getServer").invoke(processor);
            assertThat(server).isExactlyInstanceOf(loader.loadClass("org.openapitools.client.model.GitHubServer"));
            assertThat(child.getMethod("getServer").invoke(processor)).isSameAs(server);
            assertThat(serialized).containsOnlyOnce("\"server\"");
            assertThat(mapper.readTree(serialized)).isEqualTo(mapper.readTree(json));
        }
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedServerBounds(AllOfClient client) throws Exception {
        Path output = compileAllOfModels(client.models("allof-narrowed-server"), client, null);
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> registry = loader.loadClass("org.openapitools.client.model.ProcessorRegistry");
            Class<?> hosting = loader.loadClass("org.openapitools.client.model.VcsHostingChangesProcessor");
            Class<?> server = loader.loadClass("org.openapitools.client.model.VcsHostingServer");
            String json = "{\"kind\":\"VcsHostingChangesProcessor\","
                    + "\"server\":{\"kind\":\"VcsHostingServer\",\"organization\":\"acme\"}}";
            List<?> processors;
            if (client.serializer == Serializer.GSON) {
                // Discriminator lookup selects a raw class. A reference from another model uses a wildcard.
                Object raw = client.read(json, hosting);
                Gson gson = new Gson();
                Object wildcard = gson.fromJson(json, registry.getMethod("getHosting").getGenericReturnType());
                processors = List.of(raw, wildcard);

                // An explicit type argument must win over the bound.
                Class<?> github = loader.loadClass("org.openapitools.client.model.GitHubServer");
                Object typed = gson.fromJson("{\"server\":{\"kind\":\"GitHubServer\",\"team\":\"tools\"}}",
                        TypeToken.getParameterized(hosting, github).getType());
                assertThat(hosting.getMethod("getServer").invoke(typed)).isExactlyInstanceOf(github);
            } else if (client.usesDiscriminator()) {
                // Retain the bound through both direct and list references to the root.
                Object value = client.read("{\"primary\":" + json + ",\"processors\":[" + json + "]}", registry);
                List<?> list = (List<?>) registry.getMethod("getProcessors").invoke(value);
                processors = List.of(registry.getMethod("getPrimary").invoke(value), list.get(0));
            } else {
                Object value = client.read("{\"hosting\":" + json + "}", registry);
                processors = List.of(client.read(json, hosting), registry.getMethod("getHosting").invoke(value));
            }
            for (Object processor : processors) {
                assertThat(processor).isExactlyInstanceOf(hosting);
                Object nested = hosting.getMethod("getServer").invoke(processor);
                assertThat(nested).isExactlyInstanceOf(server);
                assertThat(server.getMethod("getOrganization").invoke(nested)).isEqualTo("acme");
            }
        }
    }

    private static Map<String, File> unconstrainedValueModels(AllOfClient client) {
        return unconstrainedValueModels(client, "3_0/java/allof-unconstrained-value");
    }

    private static Map<String, File> unconstrainedValueModels(AllOfClient client, String fixture) {
        return refinementModels(client, fixture, false);
    }

    private static Map<String, File> refinementModels(AllOfClient client, String fixture, boolean refAsParent) {
        return client.generateFromSpec("src/test/resources/" + fixture + ".yaml", config -> {
            if (refAsParent) {
                config.addOpenapiNormalizer("REF_AS_PARENT_IN_ALLOF", "true");
            }
            if (client.hasGeneratedGsonMethods()) {
                configureOkhttpGson(client, config);
            } else if (JAVA_GENERATOR.equals(client.generator) || "java-helidon-client".equals(client.generator)) {
                config.addAdditionalProperty(SERIALIZATION_LIBRARY, client.serializer.toString());
                if (OKHTTP.equals(client.library) && client.serializer == Serializer.JSONB) {
                    config.addGlobalProperty(SUPPORTING_FILES, "JSON.java,AbstractOpenApiSchema.java");
                }
            } else if (client.isMicronaut()) {
                config.addAdditionalProperty(JavaMicronautAbstractCodegen.OPT_REQUIRED_PROPERTIES_IN_CONSTRUCTOR, false);
            }
        });
    }

    @Test(dataProvider = "discriminatorClients")
    public void testConstrainedObjectDoesNotBecomeUnconstrained(AllOfClient client) throws IOException {
        Map<String, File> files = unconstrainedValueModels(client, "3_0/java/allof-constrained-value");
        assertThat(readGenerated(files, "Constrained.java")).doesNotContain("class Constrained<");
        assertThat(readGenerated(files, "Detail.java")).doesNotContain("extends Constrained<");
    }

    @Test(dataProvider = "openApiNullableModes")
    public void testUnconstrainedValueJsonNullable(boolean openApiNullable) throws IOException {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, NATIVE, Serializer.JACKSON, openApiNullable);
        Map<String, File> files = client.generate("allof-unconstrained-value", config -> config
                .addAdditionalProperty(SUPPORT_URL_QUERY, true));
        assertThat(readGenerated(files, "ValueHolder.java"))
                .contains(openApiNullable ? "JsonNullable<TValue> value = JsonNullable.<TValue>undefined()" : "private TValue value",
                        "TValue getValue()", "void setValue(");
        assertThat(readGenerated(files, "UserListValue.java"))
                .contains("extends LabeledValue<List<User>>", "addValueItem(User valueItem)")
                .doesNotContain("private List<User> value", "private JsonNullable");
        assertThat(readGenerated(files, "StateSetValue.java")).contains("for (ValueEnum _item : getValue())");
    }

    @Test(dataProvider = "nullableClients")
    public void testUnconstrainedValueDeclaredOnce(AllOfClient client) throws IOException {
        assertOnlyRootDeclares(client, unconstrainedValueModels(client), "value", "ValueHolder", "LabeledValue",
                "UserValue", "UserListValue", "UserSetValue", "UserMapValue", "WordsValue", "FlagValue", "CountValue", "DecimalValue", "TextValue",
                "StateValue", "StateListValue", "StateSetValue", "StateMapValue", "CodeValue", "PlainValue",
                "Album", "PhotoAlbum");
    }

    @Test(dataProvider = "nullableClients")
    public void testUnconstrainedValueTypeSafety(AllOfClient client) throws IOException {
        Path output = compileAllOfModels(unconstrainedValueModels(client), client,
                "import org.openapitools.client.model.*;\n"
                + "import java.util.*;\n"
                + "class ModelUsage {\n"
                + "  <T> T update(ValueHolder<T> parent, T value) {\n"
                + "    parent.setValue(value);\n"
                + "    return parent.getValue();\n"
                + "  }\n"
                + "  void check(User user) {\n"
                + "    User single = update(new UserValue(), user);\n"
                + "    LabeledValue<List<User>> middle = new UserListValue();\n"
                + "    List<User> users = update(middle, List.of(user));\n"
                + "    Set<User> unique = update(new UserSetValue(), Set.of(user));\n"
                + "    Map<String, User> names = update(new UserMapValue(), Map.of(\"author\", user));\n"
                + "    List<String> words = update(new WordsValue(), List.of(\"hello\"));\n"
                + "    Boolean flag = update(new FlagValue(), true);\n"
                + "    Long count = update(new CountValue(), 4294967296L);\n"
                + "    java.math.BigDecimal decimal = update(new DecimalValue(), java.math.BigDecimal.ONE);\n"
                + "    String text = update(new TextValue(), \"hello\");\n"
                + "    StateValue.ValueEnum state = update(new StateValue(), new StateValue().getValue());\n"
                + "    List<StateListValue.ValueEnum> states = update(new StateListValue(), List.of());\n"
                + "    Set<StateSetValue.ValueEnum> distinct = update(new StateSetValue(), Set.of());\n"
                + "    Map<String, StateMapValue.InnerEnum> map = update(new StateMapValue(), Map.of());\n"
                + "    ValueHolder<Object> plain = new PlainValue();\n"
                + "    Album<Photo> album = new PhotoAlbum();\n"
                + "    List<Photo> photos = update(album, List.of(new Photo()));\n"
                + "    ValueHolder<?> any = new References().getSingle();\n"
                + "    List<LabeledValue<?>> many = new References().getMany();\n"
                + "  }\n"
                + "}\n");
        assertIncompatibleModelUsage(output,
                "void set(ValueHolder<Boolean> parent) { parent.setValue(\"wrong\"); }", "Boolean");
        assertIncompatibleModelUsage(output,
                "void set(UserListValue child) { child.setValue(java.util.List.of(\"wrong\")); }", "User");
        assertIncompatibleModelUsage(output,
                "void set(StateValue child) { child.setValue(\"done\"); }", "ValueEnum");
    }

    @Test(dataProvider = "nullableClients")
    public void testUnconstrainedReadOnlyValues(AllOfClient client) throws Exception {
        Map<String, File> files = unconstrainedValueModels(client, "3_1/java/allof-unconstrained-readonly");
        for (String field : List.of("added", "removed")) {
            assertOnlyRootDeclares(client, files, field, "Event", "Change", "Rename", "Tags", "StatusChange");
        }
        Path output = compileAllOfModels(files, client,
                "import org.openapitools.client.model.*;\n"
                + "import java.util.*;\n"
                + "class ModelUsage {\n"
                + "  void check(Rename rename, Tags tags) {\n"
                + "    Event<String, Long> event = rename;\n"
                + "    Change<List<String>, List<String>> change = tags;\n"
                + "    Long previous = event.getRemoved();\n"
                + "    List<String> current = change.getAdded();\n"
                + "  }\n"
                + "}\n");
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> parent = loader.loadClass("org.openapitools.client.model.Event");
            Class<?> rename = loader.loadClass("org.openapitools.client.model.Rename");
            Class<?> tags = loader.loadClass("org.openapitools.client.model.Tags");
            if (client.hasReadOnlyConstructor()) {
                Object event = rename.getConstructor(String.class, Long.class).newInstance("alice", 42L);
                assertThat(parent.getMethod("getAdded").invoke(event)).isEqualTo("alice");
                assertThat(parent.getMethod("getRemoved").invoke(event)).isEqualTo(42L);
                assertThat(parent.getMethods()).extracting(Method::getName).doesNotContain("setAdded", "setRemoved");
                Object item = tags.getConstructor(List.class).newInstance(List.of("old"));
                assertThat(parent.getMethod("getRemoved").invoke(item)).isEqualTo(List.of("old"));
                Object empty = tags.getConstructor(List.class).newInstance(new Object[]{null});
                assertThat(parent.getMethod("getRemoved").invoke(empty)).isNull();
            }
            Object item = tags.getConstructor().newInstance();
            List<String> current = new ArrayList<>(List.of("new"));
            tags.getMethod("setAdded", List.class).invoke(item, current);
            assertThat(parent.getMethod("getAdded").invoke(item)).isSameAs(current);
            if (client.hasFluentMethods()) {
                assertThat(tags.getMethod("addAddedItem", String.class).invoke(item, "more")).isSameAs(item);
                assertThat(current).containsExactly("new", "more");
            }
            String json = "{\"kind\":\"Tags\",\"added\":[\"new\"],\"removed\":[\"old\"]}";
            Object restored = client.read(json, client.usesDiscriminator() || client.hasGeneratedGsonMethods() ? parent : tags);
            assertThat(restored).isExactlyInstanceOf(tags);
            assertThat(parent.getMethod("getAdded").invoke(restored)).isEqualTo(List.of("new"));
            assertThat(parent.getMethod("getRemoved").invoke(restored)).isEqualTo(List.of("old"));
            assertThat(JsonParser.parseString(client.write(restored))).isEqualTo(JsonParser.parseString(json));

            Class<?> status = loader.loadClass("org.openapitools.client.model.StatusChange");
            Class<?> type = loader.loadClass(status.getName() + "$AddedEnum");
            Object change = status.getConstructor().newInstance();
            Object done = type.getField("DONE").get(null);
            status.getMethod("setAdded", type).invoke(change, done);
            assertThat(parent.getMethod("getAdded").invoke(change)).isSameAs(done);
        }
    }

    @Test(dataProvider = "nullableClients")
    public void testUnconstrainedValueParentAccess(AllOfClient client) throws Exception {
        Path output = compileAllOfModels(unconstrainedValueModels(client), client, null);
        try (URLClassLoader loader = modelLoader(output)) {
            String pkg = "org.openapitools.client.model.";
            Class<?> parent = loader.loadClass(pkg + "ValueHolder");
            Object user = loader.loadClass(pkg + "User").getConstructor().newInstance();
            Map<String, Object> values = Map.of("UserValue", user, "UserListValue", List.of(user),
                    "UserSetValue", Set.of(user), "UserMapValue", Map.of("author", user),
                    "WordsValue", List.of("hello"), "FlagValue", true, "CountValue", 4294967296L, "TextValue", "hello");
            // Exercise the erased parent setter independently of the generic API and JSON binding.
            Method setter = parent.getMethod("setValue", Object.class);
            Assertions.assertAll(client.toString(), values.entrySet().stream().map(entry -> () -> {
                Class<?> child = loader.loadClass(pkg + entry.getKey());
                Object model = child.getConstructor().newInstance();
                if (entry.getValue() instanceof Collection || entry.getValue() instanceof Map) {
                    Object initial = parent.getMethod("getValue").invoke(model);
                    if (client.isAndroid() || client.isMicronaut() || client.generator.equals("java-helidon-client")
                            || MICROPROFILE.equals(client.library)) {
                        assertThat(initial).as("%s initial value", child).isNull();
                    } else {
                        assertThat(initial).as("%s initial value", child).isEqualTo(entry.getValue() instanceof List
                                ? List.of() : entry.getValue() instanceof Set ? Set.of() : Map.of());
                    }
                    if (client.hasFluentMethods()) {
                        setter.invoke(model, new Object[]{null});
                        if (entry.getValue() instanceof Map) {
                            assertThat(child.getMethod("putValueItem", String.class, user.getClass())
                                    .invoke(model, "author", user)).isSameAs(model);
                        } else {
                            Object item = ((Collection<?>) entry.getValue()).iterator().next();
                            assertThat(child.getMethod("addValueItem", item.getClass()).invoke(model, item)).isSameAs(model);
                        }
                        assertThat(parent.getMethod("getValue").invoke(model)).isEqualTo(entry.getValue());
                    }
                }
                setter.invoke(model, entry.getValue());
                assertThat(child.getMethod("getValue").invoke(model)).as("%s child getter", child).isSameAs(entry.getValue());
                assertThat(parent.getMethod("getValue").invoke(model)).as("%s parent getter", child).isSameAs(entry.getValue());
            }));
        }
    }

    @Test(dataProvider = "nullableClients")
    public void testUnconstrainedValueJsonRoundTrip(AllOfClient client) throws Exception {
        Path output = compileAllOfModels(unconstrainedValueModels(client), client, null);
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> parent = loader.loadClass("org.openapitools.client.model.ValueHolder");
            Class<?> user = loader.loadClass("org.openapitools.client.model.User");
            String alice = "{\"login\":\"alice\"}";
            String pkg = parent.getPackageName() + ".";
            Assertions.assertAll(client.toString(),
                    () -> assertValueRoundTrip(client, parent, "StateValue", "\"in-progress\"",
                            loader.loadClass(pkg + "StateValue$ValueEnum"), null),
                    () -> assertValueRoundTrip(client, parent, "CodeValue", "42",
                            loader.loadClass(pkg + "CodeValue$ValueEnum"), null),
                    () -> assertValueRoundTrip(client, parent, "StateListValue", "[\"in-progress\"]",
                            List.class, loader.loadClass(pkg + "StateListValue$ValueEnum")),
                    () -> assertValueRoundTrip(client, parent, "StateSetValue", "[\"in-progress\"]",
                            Set.class, loader.loadClass(pkg + "StateSetValue$ValueEnum")),
                    () -> assertValueRoundTrip(client, parent, "StateMapValue", "{\"author\":\"in-progress\"}",
                            Map.class, loader.loadClass(pkg + "StateMapValue$InnerEnum")),
                    () -> assertValueRoundTrip(client, parent, "UserValue", alice, user, null),
                    () -> assertValueRoundTrip(client, parent, "PhotoAlbum", "[{\"kind\":\"Photo\",\"title\":\"sea\"}]",
                            List.class, loader.loadClass(pkg + "Photo")),
                    () -> assertValueRoundTrip(client, parent, "UserListValue", "[" + alice + "]", List.class, user),
                    () -> assertValueRoundTrip(client, parent, "UserSetValue", "[" + alice + "]", Set.class, user),
                    () -> assertValueRoundTrip(client, parent, "UserMapValue", "{\"author\":" + alice + "}", Map.class, user),
                    () -> assertValueRoundTrip(client, parent, "WordsValue", "[\"hello\"]", List.class, String.class),
                    () -> assertValueRoundTrip(client, parent, "FlagValue", "true", Boolean.class, null),
                    () -> assertValueRoundTrip(client, parent, "CountValue", "4294967296", Long.class, null),
                    () -> assertValueRoundTrip(client, parent, "DecimalValue", "12.75", java.math.BigDecimal.class, null),
                    () -> assertValueRoundTrip(client, parent, "TextValue", "\"hello\"", String.class, null));
        }
    }

    private static void assertValueRoundTrip(AllOfClient client, Class<?> parent, String name, String jsonValue,
                                             Class<?> valueType, Class<?> elementType) throws Exception {
        Class<?> child = parent.getClassLoader().loadClass(parent.getPackageName() + "." + name);
        Class<?> declared = client.usesDiscriminator() || client.hasGeneratedGsonMethods() ? parent : child;
        String kind = "\"kind\":\"" + name + "\"";
        String label = name.equals("UserListValue") ? ",\"label\":\"people\"" : "";
        String json = "{" + kind + label + ",\"value\":" + jsonValue + "}";
        Assertions.assertAll(name,
                // Duplicate fields can prevent Gson from binding even when the optional value is absent.
                () -> assertThat(client.read("{" + kind + "}", declared)).isExactlyInstanceOf(child),
                () -> {
                    String serialized = client.write(client.read(json, child));
                    assertThat(serialized).containsOnlyOnce("\"value\"");
                    assertThat(JsonParser.parseString(serialized)).isEqualTo(JsonParser.parseString(json));

                    Object restored = client.read(serialized, declared);
                    assertThat(restored).isExactlyInstanceOf(child);
                    Object value = parent.getMethod("getValue").invoke(restored);
                    assertThat(value).as("%s.value", name).isInstanceOf(valueType);
                    assertThat(child.getMethod("getValue").invoke(restored)).isSameAs(value);
                    if (value instanceof Collection) {
                        assertThat((Collection<?>) value).singleElement().isInstanceOf(elementType);
                    } else if (value instanceof Map) {
                        assertThat(((Map<?, ?>) value).get("author")).isInstanceOf(elementType);
                    }
                });
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedObjectDeclaredOnce(AllOfClient client) throws IOException {
        Map<String, File> files = client.models("allof-narrowed-object");
        Assertions.assertAll(client.toString(),
                () -> assertOnlyRootDeclares(client, files, "value",
                        "IssueCustomField", "DatabaseSingleValueIssueCustomField", "SingleUserIssueCustomField"),
                () -> assertOnlyRootDeclares(client, files, "added", "ActivityItem", "WorkItemAuthorActivityItem"),
                () -> assertOnlyRootDeclares(client, files, "removed", "ActivityItem", "WorkItemAuthorActivityItem"),
                () -> assertOnlyRootDeclares(client, files, "target", "ActivityItem", "WorkItemAuthorActivityItem"));
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedObjectParentAccessAndToString(AllOfClient client) throws Exception {
        // A writable child must still share the read-only parent's storage.
        String firstWrite = client.hasFluentMethods() ? "    child = child.value(first);\n" : "    child.setValue(first);\n";
        Path output = compileAllOfModels(client.models("allof-narrowed-object"), client,
                "import org.openapitools.client.model.*;\n"
                + "import static org.junit.jupiter.api.Assertions.assertSame;\n"
                + "public class ModelUsage {\n"
                + "  public static SingleUserIssueCustomField field() {\n"
                + "    User first = new User(); first.setLogin(\"alice\");\n"
                + "    SingleUserIssueCustomField child = new SingleUserIssueCustomField();\n"
                + firstWrite
                + "    DatabaseSingleValueIssueCustomField middle = child;\n"
                + "    IssueCustomField parent = middle;\n"
                + "    assertSame(first, parent.getValue());\n"
                + "    User second = new User(); second.setLogin(\"bob\");\n"
                + "    child.setValue(second);\n"
                + "    User current = child.getValue();\n"
                + "    assertSame(second, current);\n"
                + "    assertSame(current, middle.getValue());\n"
                + "    assertSame(current, parent.getValue());\n"
                + "    return child;\n"
                + "  }\n"
                + "  public static void activity(WorkItemAuthorActivityItem child) {\n"
                + "    ActivityItem parent = child;\n"
                + "    User author = child.getAdded();\n"
                + "    User previous = child.getRemoved();\n"
                + "    IssueWorkItem item = child.getTarget();\n"
                + "    assertSame(author, parent.getAdded());\n"
                + "    assertSame(previous, parent.getRemoved());\n"
                + "    assertSame(item, parent.getTarget());\n"
                + "  }\n"
                + "}\n");
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> usage = loader.loadClass("ModelUsage");
            String field = usage.getMethod("field").invoke(null).toString();
            Class<?> type = loader.loadClass("org.openapitools.client.model.WorkItemAuthorActivityItem");
            Object change;
            if (client.hasReadOnlyConstructor() || client.isAndroid()) {
                Class<?> user = loader.loadClass("org.openapitools.client.model.User");
                Class<?> item = loader.loadClass("org.openapitools.client.model.IssueWorkItem");
                Object added = user.getConstructor().newInstance();
                Object removed = user.getConstructor().newInstance();
                Object target = item.getConstructor().newInstance();
                if (client.isAndroid()) {
                    change = type.getConstructor().newInstance();
                    type.getMethod("setAdded", user).invoke(change, added);
                    type.getMethod("setRemoved", user).invoke(change, removed);
                    type.getMethod("setTarget", item).invoke(change, target);
                } else {
                    change = type.getConstructor(user, user, item).newInstance(added, removed, target);
                }
                assertThat(type.getMethod("getAdded").invoke(change)).isSameAs(added);
                assertThat(type.getMethod("getRemoved").invoke(change)).isSameAs(removed);
                assertThat(type.getMethod("getTarget").invoke(change)).isSameAs(target);
            } else {
                change = client.read(ACTIVITY_JSON, type);
                for (String getter : List.of("getAdded", "getRemoved", "getTarget")) {
                    assertThat(type.getMethod(getter).invoke(change)).isNotNull();
                }
            }
            usage.getMethod("activity", type).invoke(null, change);
            String activity = change.toString();
            // Virtual getters can agree even when the parent still prints a separate null field.
            Assertions.assertAll(client.toString(),
                    () -> assertThat(field).containsOnlyOnce("value: "),
                    () -> assertThat(activity).containsOnlyOnce("added: "),
                    () -> assertThat(activity).containsOnlyOnce("removed: "),
                    () -> assertThat(activity).containsOnlyOnce("target: "));
        }
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedObjectTypeSafety(AllOfClient client) throws IOException {
        Map<String, File> files = client.models("allof-narrowed-object");
        if (NATIVE.equals(client.library) || OKHTTP_GSON.equals(client.library)) {
            JavaFileAssert.assertThat(files.get("IssueCustomField.java"))
                    .fileContains("private TValue value;", "protected final void assignValue")
                    .hasNoMethod("setValue").hasNoMethod("value");
            JavaFileAssert.assertThat(files.get("ActivityItem.java"))
                    .fileDoesNotContain("protected final void assign");
            JavaFileAssert.assertThat(files.get("LinkedIssueCustomField.java"))
                    .fileContains("IssueCustomField<?> getSource()", "List<ActivityItem<?, ?, ?>> getActivities()");
        }

        String assign = client.hasFluentMethods()
                ? "    linked = linked.value(item).assignValue(item);\n"
                + "    IssueCustomField<IssueWorkItem> sibling = linked.source(parent).addActivitiesItem(change);\n"
                : "    linked.setValue(item); linked.setAssignValue(item); linked.setSource(parent);\n"
                + "    linked.setActivities(java.util.Collections.singletonList(change));\n"
                + "    IssueCustomField<IssueWorkItem> sibling = linked;\n";
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "class ModelUsage {\n"
                + "  void check(User user, IssueWorkItem item, WorkItemAuthorActivityItem activity) {\n"
                + "    SingleUserIssueCustomField child = new SingleUserIssueCustomField();\n"
                + "    child.setValue(user);\n"
                + "    DatabaseSingleValueIssueCustomField<User> middle = child;\n"
                + "    IssueCustomField<User> parent = middle;\n"
                + "    User current = parent.getValue();\n"
                + "    ActivityItem<User, User, IssueWorkItem> change = activity;\n"
                + "    User author = change.getAdded();\n"
                + "    IssueWorkItem target = change.getTarget();\n"
                + "    LinkedIssueCustomField linked = new LinkedIssueCustomField();\n"
                + assign
                + "    IssueWorkItem other = sibling.getValue();\n"
                + "  }\n"
                + "}\n");
        assertIncompatibleModelUsage(output,
                "void set(SingleUserIssueCustomField child, IssueWorkItem item) { child.setValue(item); }", "User");
        if (!client.isAndroid()) {
            assertIncompatibleModelUsage(output,
                    "void set(IssueCustomField<User> parent, User user) { parent.setValue(user); }", "setValue");
        }
    }

    private static final String ACTIVITY_JSON = "{\"kind\":\"WorkItemAuthorActivityItem\",\"added\":{\"login\":\"bob\"},"
            + "\"removed\":{\"login\":\"alice\"},\"target\":{\"id\":\"W-1\"}}";

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedObjectJsonRoundTrip(AllOfClient client) throws Exception {
        Path output = compileAllOfModels(client.models("allof-narrowed-object"), client, null);
        try (URLClassLoader loader = modelLoader(output)) {
            Assertions.assertAll(client.toString(),
                    () -> assertNarrowedObjectRoundTrip(loader, client, "IssueCustomField",
                            "{\"kind\":\"SingleUserIssueCustomField\",\"value\":{\"login\":\"alice\"}}",
                            Map.of("value", "User")),
                    () -> assertNarrowedObjectRoundTrip(loader, client, "ActivityItem",
                            ACTIVITY_JSON,
                            Map.of("added", "User", "removed", "User", "target", "IssueWorkItem")));
        }
    }

    private static void assertNarrowedObjectRoundTrip(ClassLoader loader, AllOfClient client, String root,
                                                      String json, Map<String, String> properties) throws Exception {
        String model = "org.openapitools.client.model.";
        ObjectMapper mapper = new ObjectMapper();
        JsonNode expected = mapper.readTree(json);
        Class<?> parent = loader.loadClass(model + root);
        Class<?> child = loader.loadClass(model + expected.get("kind").asText());
        Object original = client.readSubtype(json, parent, child);
        String serialized = client.write(original);
        Object restored = client.readSubtype(serialized, parent, child);
        assertThat(mapper.readTree(serialized)).isEqualTo(expected);
        assertThat(restored).isExactlyInstanceOf(child);
        if (client.hasValueEquality()) {
            assertThat(restored).isEqualTo(original).hasSameHashCodeAs(original);
        }
        for (Map.Entry<String, String> property : properties.entrySet()) {
            String name = property.getKey();
            assertThat(serialized).containsOnlyOnce("\"" + name + "\"");
            String getter = "get" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
            Object value = parent.getMethod(getter).invoke(restored);
            assertThat(value).isExactlyInstanceOf(loader.loadClass(model + property.getValue()));
            assertThat(child.getMethod(getter).invoke(restored)).isSameAs(value);
        }
    }

    @DataProvider
    public Iterator<AllOfClient> nprDocumentClients() {
        List<AllOfClient> clients = new ArrayList<>();
        discriminatorClients().forEachRemaining(clients::add);
        clients.add(new AllOfClient("java-helidon-client", "mp", Serializer.JSONB));
        clients.add(new AllOfClient("java-helidon-client", "se", Serializer.JSONB));
        return withNullableVariants(clients.iterator());
    }

    private static final String NPR_DOCUMENTS = "2_0/java/allof-npr-documents";

    @Test(dataProvider = "nprDocumentClients")
    public void testNprDocumentFieldsDeclaredOnce(AllOfClient client) {
        Map<String, File> files = refinementModels(client, NPR_DOCUMENTS, true);
        Assertions.assertAll(client.toString(),
                () -> assertOnlyRootDeclares(client, files, "attributes", "CollectionDocument", "ErrorDocument", "UserDocument"),
                () -> assertOnlyRootDeclares(client, files, "links", "CollectionDocument", "ErrorDocument", "UserDocument"));
    }

    @Test(dataProvider = "nprDocumentClients")
    public void testNprDocumentParentTypes(AllOfClient client) throws IOException {
        Map<String, File> files = refinementModels(client, NPR_DOCUMENTS, true);
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "class ModelUsage {\n"
                + "  void update(UserDocument user, ErrorDocument error, UserData data, Object details) {\n"
                + "    CollectionDocument<UserData> parent = user;\n"
                + "    parent.setAttributes(data);\n"
                + "    UserData fromChild = user.getAttributes();\n"
                + "    user.setAttributes(fromChild);\n"
                + "    UserData fromParent = parent.getAttributes();\n"
                + "    CollectionDocument<Object> other = error;\n"
                + "    other.setAttributes(details);\n"
                + "    error.setAttributes(other.getAttributes());\n"
                + "  }\n"
                + "}\n");
        assertIncompatibleModelUsage(output, "void set(UserDocument user) { user.setAttributes(new Object()); }", "UserData");
        assertIncompatibleModelUsage(output,
                "void set(CollectionDocument<UserData> parent) { parent.setAttributes(new Object()); }", "UserData");
    }

    @Test(dataProvider = "nprDocumentClients")
    public void testNprDocumentJsonRoundTripAndParentAccess(AllOfClient client) throws Exception {
        Map<String, File> files = refinementModels(client, NPR_DOCUMENTS, true);
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Assertions.assertAll(client.toString(),
                    () -> assertNprDocumentRoundTrip(client, loader, "ErrorDocument", "{\"detail\":\"missing\"}"),
                    () -> assertNprDocumentRoundTrip(client, loader, "UserDocument", "{\"id\":\"alice\"}"));
        }
    }

    private static void assertNprDocumentRoundTrip(AllOfClient client, ClassLoader loader, String name,
                                                   String attributes) throws Exception {
        String pkg = "org.openapitools.client.model.";
        Class<?> parent = loader.loadClass(pkg + "CollectionDocument");
        Class<?> child = loader.loadClass(pkg + name);
        assertThat(child.getSuperclass()).isEqualTo(parent);
        String json = "{\"href\":\"/doc\",\"attributes\":" + attributes + ",\"links\":{\"self\":\"/doc\"}}";
        String wire = client.write(client.readResponse(json, child));
        assertThat(wire).containsOnlyOnce("\"attributes\"").containsOnlyOnce("\"links\"");
        assertThat(JsonParser.parseString(wire)).isEqualTo(JsonParser.parseString(json));
        Object restored = client.readResponse(wire, child);
        Object value = parent.getMethod("getAttributes").invoke(restored);
        assertThat(child.getMethod("getAttributes").invoke(restored)).isNotNull().isSameAs(value);
        assertThat(child.getMethod("getLinks").invoke(restored)).isNotNull().isSameAs(parent.getMethod("getLinks").invoke(restored));

        // A covariant getter can hide a write to a second field by the parent's setAttributes(Object).
        Object replacement = Map.of("detail", "updated");
        if ("UserDocument".equals(name)) {
            Class<?> data = loader.loadClass(pkg + "UserData");
            assertThat(value).isExactlyInstanceOf(data);
            assertThat(data.getMethod("getId").invoke(value)).isEqualTo("alice");
            replacement = data.getConstructor().newInstance();
            data.getMethod("setId", String.class).invoke(replacement, "bob");
        }
        parent.getMethod("setAttributes", Object.class).invoke(restored, replacement);
        assertThat(child.getMethod("getAttributes").invoke(restored)).isSameAs(replacement);
        assertThat(parent.getMethod("getAttributes").invoke(restored)).isSameAs(replacement);
        Object links = Map.of("self", "/updated");
        child.getMethod("setLinks", Object.class).invoke(restored, links);
        assertThat(parent.getMethod("getLinks").invoke(restored)).isSameAs(links);

        if (client.validatesRequiredFields()) {
            for (String field : List.of("attributes", "links")) {
                var missing = JsonParser.parseString(json).getAsJsonObject();
                missing.remove(field);
                assertThatThrownBy(() -> client.readResponse(missing.toString(), child))
                        .hasStackTraceContaining("required field `" + field + "`");
            }
        }
    }

    @Test
    public void testOkhttpJsonbInheritedObjectThroughIntermediate() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, OKHTTP, Serializer.JSONB);
        Map<String, File> files = refinementModels(client, "3_0/java/allof-free-form-object-hierarchy", true);
        for (String field : List.of("attributes", "links")) {
            assertOnlyRootDeclares(client, files, field, "Document", "LabeledDocument", "UserDocument", "PlainDocument");
        }
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "class ModelUsage {\n"
                + "  UserData update(UserDocument child, UserData data) {\n"
                + "    LabeledDocument<UserData> middle = child;\n"
                + "    Document<UserData> parent = middle;\n"
                + "    parent.setAttributes(data);\n"
                + "    return child.getAttributes();\n"
                + "  }\n"
                + "}\n");
        try (URLClassLoader loader = modelLoader(output)) {
            String pkg = "org.openapitools.client.model.";
            String json = "{\"attributes\":{\"id\":\"alice\"},\"links\":{}}";
            for (String name : List.of("UserDocument", "PlainDocument")) {
                Class<?> child = loader.loadClass(pkg + name);
                Object value = client.readResponse(json, child);
                assertThat(JsonParser.parseString(client.write(value))).isEqualTo(JsonParser.parseString(json));
                Object attributes = loader.loadClass(pkg + "Document").getMethod("getAttributes").invoke(value);
                if ("UserDocument".equals(name)) {
                    assertThat(attributes).isExactlyInstanceOf(loader.loadClass(pkg + "UserData"));
                } else {
                    assertThat(attributes).isInstanceOf(Map.class);
                }
            }
        }
    }

    @DataProvider
    public Iterator<String> micronautSerializationLibraries() {
        return Arrays.stream(JavaMicronautAbstractCodegen.SERIALIZATION_LIBRARY_TYPE.values()).map(Enum::name).iterator();
    }

    @Test(dataProvider = "micronautSerializationLibraries")
    public void testNprDocumentRequiredConstructorsMicronaut(String serializer) throws IOException {
        // The JSON tests disable Micronaut's required-argument constructor for plain Jackson.
        // With it enabled, losing requiredness leaves attributes and links unbound in super(...).
        AllOfClient client = new AllOfClient("java-micronaut-client", null, Serializer.JACKSON);
        Map<String, File> files = client.generateFromSpec("src/test/resources/" + NPR_DOCUMENTS + ".yaml",
                config -> config.addOpenapiNormalizer("REF_AS_PARENT_IN_ALLOF", "true")
                        .addAdditionalProperty(SERIALIZATION_LIBRARY, serializer)
                        .addAdditionalProperty(JavaMicronautAbstractCodegen.OPT_REQUIRED_PROPERTIES_IN_CONSTRUCTOR, true));
        compileAllOfModels(files, client, null);
    }

    @Test(dataProvider = "nullableClients")
    public void testNarrowedFreeFormListItems(AllOfClient client) throws Exception {
        Map<String, File> files = refinementModels(client, "2_0/java/allof-free-form-list-items", true);
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "import java.util.*;\n"
                + "public class ModelUsage {\n"
                + "  public static CollectionDocument<ApiError> update(ErrorDocument child) {\n"
                + "    CollectionDocument<ApiError> parent = child;\n"
                + "    List<ApiError> errors = parent.getErrors();\n"
                + "    ApiError item = errors.get(0);\n"
                + "    child.setErrors(List.of());\n"
                + "    if (!parent.getErrors().isEmpty()) throw new AssertionError(\"child.setErrors\");\n"
                + "    parent.setErrors(List.of(item));\n"
                + "    List<ApiError> fromChild = child.getErrors();\n"
                + "    if (fromChild.get(0) != item) throw new AssertionError(\"parent.setErrors\");\n"
                + (client.hasFluentMethods()
                ? "    ErrorDocument updated = child.errors(new ArrayList<>()).addErrorsItem(item);\n"
                + "    if (updated != child) throw new AssertionError(\"addErrorsItem\");\n" : "")
                + "    return parent;\n"
                + "  }\n"
                + "  public static CollectionDocument<ApiWarning> update(WarningDocument child) {\n"
                + "    CollectionDocument<ApiWarning> parent = child;\n"
                + "    List<ApiWarning> warnings = child.getErrors();\n"
                + "    parent.setErrors(warnings);\n"
                + "    child.setErrors(parent.getErrors());\n"
                + "    return parent;\n"
                + "  }\n"
                + "  List<Object> plain(PlainDocument child, List<Object> errors) {\n"
                + "    CollectionDocument<Object> parent = child;\n"
                + "    parent.setErrors(errors);\n"
                + "    return child.getErrors();\n"
                + "  }\n"
                + "}\n");
        assertOnlyRootDeclares(client, files, "errors", "CollectionDocument", "ErrorDocument", "WarningDocument", "PlainDocument");
        assertIncompatibleModelUsage(output,
                "void set(ErrorDocument doc, java.util.List<ApiWarning> warnings) { doc.setErrors(warnings); }", "ApiError");
        assertIncompatibleModelUsage(output,
                "void set(CollectionDocument<ApiError> doc, java.util.List<ApiWarning> warnings) { doc.setErrors(warnings); }",
                "ApiError");
        assertIncompatibleModelUsage(output, client.hasFluentMethods()
                ? "void add(ErrorDocument doc, ApiWarning warning) { doc.addErrorsItem(warning); }"
                : "void add(ErrorDocument doc, ApiWarning warning) { doc.getErrors().add(warning); }", "ApiError");

        try (URLClassLoader loader = modelLoader(output)) {
            assertDocumentRoundTrip(client, loader, "ErrorDocument", "ApiError", List.class,
                    "{\"href\":\"/errors\",\"errors\":[{\"message\":\"missing\"}]}");
            assertDocumentRoundTrip(client, loader, "WarningDocument", "ApiWarning", List.class,
                    "{\"href\":\"/warnings\",\"errors\":[{\"severity\":\"low\"}]}");
            // Only CollectionDocument declares errors required. Clients that check
            // response keys must distinguish an empty array from an absent key.
            Class<?> child = loader.loadClass("org.openapitools.client.model.ErrorDocument");
            client.readResponse("{\"href\":\"/doc\",\"errors\":[]}", child);
            String missing = "{\"href\":\"/doc\"}";
            if (client.validatesRequiredFields()) {
                assertThatThrownBy(() -> client.readResponse(missing, child)).hasStackTraceContaining("errors");
            } else {
                client.readResponse(missing, child);
            }
        }
    }

    @Test(dataProvider = "nullableClients")
    public void testNarrowedFreeFormSetItems(AllOfClient client) throws Exception {
        Map<String, File> files = refinementModels(client, "3_0/java/allof-free-form-set-items", true);
        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "import java.util.*;\n"
                + "public class ModelUsage {\n"
                + "  public static CollectionDocument<ApiError> update(ErrorDocument child) {\n"
                + "    LabeledDocument<ApiError> middle = child;\n"
                + "    CollectionDocument<ApiError> parent = middle;\n"
                + "    Set<ApiError> errors = parent.getErrors();\n"
                + "    ApiError item = errors.iterator().next();\n"
                + "    child.setErrors(Set.of());\n"
                + "    if (!parent.getErrors().isEmpty()) throw new AssertionError(\"child.setErrors\");\n"
                + "    parent.setErrors(Set.of(item));\n"
                + "    Set<ApiError> fromChild = child.getErrors();\n"
                + "    if (fromChild.iterator().next() != item) throw new AssertionError(\"parent.setErrors\");\n"
                + (client.hasFluentMethods()
                ? "    ErrorDocument updated = child.errors(new HashSet<>()).addErrorsItem(item);\n"
                + "    if (updated != child) throw new AssertionError(\"addErrorsItem\");\n" : "")
                + "    return parent;\n"
                + "  }\n"
                + "}\n");
        assertOnlyRootDeclares(client, files, "errors", "CollectionDocument", "LabeledDocument", "ErrorDocument");
        assertIncompatibleModelUsage(output,
                "void set(ErrorDocument doc, java.util.Set<Object> errors) { doc.setErrors(errors); }", "ApiError");
        try (URLClassLoader loader = modelLoader(output)) {
            assertDocumentRoundTrip(client, loader, "ErrorDocument", "ApiError", Set.class,
                    "{\"href\":\"/errors\",\"label\":\"unique\",\"errors\":[{\"message\":\"missing\"}]}");
            client.readResponse("{}", loader.loadClass("org.openapitools.client.model.ErrorDocument"));
        }
    }

    @Test
    public void testUnconstrainedItemsAreNotFreeFormObjects() throws IOException {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, NATIVE, Serializer.JACKSON);
        // Change the input before parsing. Swagger 2 conversion supplies a synthetic
        // object type for items: {}, even though scalar values are also permitted.
        for (String fixture : List.of("2_0/java/allof-free-form-list-items.yaml", "3_0/java/allof-free-form-set-items.yaml")) {
            String spec = Files.readString(Path.of("src/test/resources", fixture));
            Path input = Files.writeString(newTempFolder().resolve("any-items.yaml"),
                    spec.replace("items: { type: object }", "items: {}"));
            Map<String, File> files = client.generateFromSpec(input.toString(),
                    config -> config.addOpenapiNormalizer("REF_AS_PARENT_IN_ALLOF", "true"));
            assertThat(readGenerated(files, "CollectionDocument.java")).as(fixture).doesNotContain("class CollectionDocument<");
        }
    }

    @Test
    public void testOkhttpJsonbNarrowedCollectionItems() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, OKHTTP, Serializer.JSONB);
        Map<String, File> files = refinementModels(client, "3_0/java/allof-narrowed-collection-hierarchy", false);
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            String pkg = "org.openapitools.client.model.";
            Class<?> item = loader.loadClass(pkg + "BlueItem");
            // Reflecting on Box's fields alone loses the concrete element type in both descendants.
            for (String name : List.of("BlueBox", "UniqueBox")) {
                Class<?> box = loader.loadClass(pkg + name);
                String property = name.equals("BlueBox") ? "values" : "entries";
                String json = "{\"kind\":\"" + name + "\",\"" + property + "\":[{\"kind\":\"BlueItem\",\"shade\":\"navy\"}]}";
                String wire = client.write(client.read(json, box));
                assertThat(wire).containsOnlyOnce("\"" + property + "\"").contains("\"shade\":\"navy\"");
                Object restored = client.read(wire, box);
                Method getter = box.getMethod(name.equals("BlueBox") ? "getValues" : "getEntries");
                assertThat((Collection<?>) getter.invoke(restored)).singleElement().isExactlyInstanceOf(item);
            }
        }
    }

    private static void assertDocumentRoundTrip(AllOfClient client, ClassLoader loader, String document,
                                                String element, Class<?> collection, String json) throws Exception {
        String pkg = "org.openapitools.client.model.";
        Class<?> child = loader.loadClass(pkg + document);
        Class<?> parent = loader.loadClass(pkg + "CollectionDocument");
        Method update = loader.loadClass("ModelUsage").getMethod("update", child);
        // There is no discriminator. Bind the concrete child before accessing it through the typed parent.
        String serialized = client.write(client.read(json, child));
        assertThat(serialized).containsOnlyOnce("\"errors\"");
        assertThat(JsonParser.parseString(serialized)).isEqualTo(JsonParser.parseString(json));

        Object restored = client.read(serialized, child);
        assertThat(restored).isExactlyInstanceOf(child);
        Object errors = parent.getMethod("getErrors").invoke(restored);
        assertThat(errors).isInstanceOf(collection);
        assertThat(child.getMethod("getErrors").invoke(restored)).isSameAs(errors);
        assertThat((Collection<?>) errors).singleElement().isExactlyInstanceOf(loader.loadClass(pkg + element));

        Object throughParent = update.invoke(null, restored);
        assertThat(throughParent).isSameAs(restored);
        String updated = client.write(throughParent);
        assertThat(updated).containsOnlyOnce("\"errors\"");
        assertThat(JsonParser.parseString(updated)).isEqualTo(JsonParser.parseString(json));
    }

    @Test(dataProvider = "allOfClientLibraries")
    public void testNarrowedCollectionInAllOfCompiles(AllOfClient client) throws IOException {
        Map<String, File> files = client.models("allof-narrowed-collection");

        // Inheriting only the parent's List<BundleElement> would lose the narrower item type.
        compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "class ModelUsage {\n"
                + "  EnumBundleElement first(EnumBundle bundle, java.util.List<EnumBundleElement> values) {\n"
                + "    bundle.setValues(values);\n"
                + (client.hasFluentMethods() ? "    bundle.values(values);\n" : "")
                + "    return bundle.getValues().get(0);\n"
                + "  }\n"
                + "}\n");
    }

    @Test(dataProvider = "nullableClientLibraries")
    public void testNarrowedCollectionReferences(AllOfClient client) throws IOException {
        Map<String, File> files = client.generate("allof-narrowed-collection-hierarchy", config -> config
                .addGlobalProperty(APIS, "").addGlobalProperty(API_TESTS, "false").addGlobalProperty(API_DOCS, "false"));
        String api = readGenerated(files, "DefaultApi.java");
        if (NATIVE.equals(client.library) || OKHTTP_GSON.equals(client.library)) {
            assertThat(api).contains("Box<?, ?> processBox(", "Box<?, ?> box)");
        } else {
            // Results can be wrapped (e.g. Mono<Box>), passed to a callback, or returned by a builder.
            assertThat(api).as("%s request", client).contains("Box<?, ?> box");
            if (VERTX.equals(client.library)) {
                assertThat(api).contains("AsyncResult<Box<?, ?>>");
            } else {
                assertThat(api).containsPattern("Box<\\?, \\?>>*\\s+(?:processBox|executeAs)\\s*\\(");
            }
        }
        assertThat(readGenerated(files, "Shelf.java")).contains("List<Box<?, ?>> getBoxes()");
        if (NATIVE.equals(client.library) && client.openApiNullable) {
            assertThat(readGenerated(files, "Box.java")).contains("equalsNullable(JsonNullable<?> a, JsonNullable<?> b)");
        }
    }

    @Test(dataProvider = "nullableClientLibraries")
    public void testNarrowedCollectionHierarchy(AllOfClient client) throws Exception {
        Map<String, File> files = client.models("allof-narrowed-collection-hierarchy");
        String addValues = client.hasFluentMethods()
                ? "    BlueBox blue = new BlueBox().values(new ArrayList<>()).addValuesItem(item);\n"
                : "    BlueBox blue = new BlueBox(); blue.setValues(Collections.singletonList(item));\n";
        String addEntries = client.hasFluentMethods()
                ? "    Shelf shelf = new Shelf().addBoxesItem(parent);\n"
                + "    labeled = labeled.addValuesItem(item).label(\"box\");\n"
                + "    blue = blue.label(\"blue\").addValuesItem(item);\n"
                + "    UniqueBox unique = new UniqueBox().entries(new HashSet<>()).addEntriesItem(item);\n"
                : "    Shelf shelf = new Shelf(); shelf.setBoxes(Collections.singletonList(parent));\n"
                + "    UniqueBox unique = new UniqueBox(); unique.setEntries(Collections.singleton(item));\n";

        Path output = compileAllOfModels(files, client, "import org.openapitools.client.model.*;\n"
                + "import java.util.*;\n"
                + "class ModelUsage {\n"
                + "  void check(BlueItem item) {\n"
                + addValues
                + "    List<BlueItem> values = blue.getValues();\n"
                + "    TaggedBox<BlueItem> tagged = blue;\n"
                + "    LabeledBox<BlueItem> labeled = tagged;\n"
                + "    Box<?, ?> parent = labeled;\n"
                + addEntries
                + "    Set<BlueItem> entries = unique.getEntries();\n"
                + "    List<Item> other = unique.getValues();\n"
                + "    new PlainBox().setValues(other);\n"
                + "  }\n"
                + "}\n");

        // The inherited mutator must not offer a wider overload alongside the narrowed one.
        assertIncompatibleModelUsage(output, client.hasFluentMethods()
                ? "void add(BlueBox box, Item item) { box.addValuesItem(item); }"
                : "void add(BlueBox box, Item item) { box.getValues().add(item); }", "BlueItem");

        // BlueBox only declares the narrowed property. It must still be recognized and
        // deserialized through both intermediate classes with exactly one backing field.
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.BlueBox");
            String json = "{\"kind\":\"BlueBox\",\"values\":[{\"kind\":\"BlueItem\",\"shade\":\"navy\"}]}";
            Object value = client.read(json, type);
            String serialized = client.write(value);
            Object item = ((List<?>) type.getMethod("getValues").invoke(value)).get(0);
            Assert.assertEquals(item.getClass(), loader.loadClass("org.openapitools.client.model.BlueItem"));
            assertThat(serialized).containsOnlyOnce("\"values\"").contains("\"shade\":\"navy\"");

            // The set is optional and nullable. Its wire value and narrowed element type
            // must survive both storage modes, including access through the generic parent.
            Class<?> unique = loader.loadClass("org.openapitools.client.model.UniqueBox");
            String entries = "{\"kind\":\"UniqueBox\",\"entries\":[{\"kind\":\"BlueItem\",\"shade\":\"blue\"}]}";
            String wire = client.write(client.read(entries, unique));
            assertThat(wire).containsOnlyOnce("\"entries\"").contains("\"shade\":\"blue\"");
            Object restored = client.read(wire, unique);
            Set<?> items = (Set<?>) unique.getSuperclass().getMethod("getEntries").invoke(restored);
            assertThat(items).singleElement().isExactlyInstanceOf(item.getClass());
        }
    }

    private URLClassLoader modelLoader(Path output) throws IOException {
        return new URLClassLoader(new URL[]{output.toUri().toURL()}, getClass().getClassLoader());
    }

    private static void assertIncompatibleModelUsage(Path output, String method, String expectedType) throws IOException {
        Path invalid = Files.writeString(output.resolve("Invalid.java"), "import org.openapitools.client.model.*;\n"
                + "class Invalid { " + method + " }");
        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        int result = ToolProvider.getSystemJavaCompiler().run(null, diagnostics, diagnostics, "-proc:none",
                "-classpath", output + File.pathSeparator + System.getProperty("java.class.path"), invalid.toString());
        Assert.assertEquals(result, 1, diagnostics.toString(StandardCharsets.UTF_8));
        assertThat(diagnostics.toString(StandardCharsets.UTF_8)).contains(expectedType);
    }

    private static Path compileAllOfModels(Map<String, File> files, AllOfClient client, String usage) throws IOException {
        // Compile the actual model hierarchy without the HTTP client or a nested Maven build.
        Path output = newTempFolder();
        Path classes = Files.createDirectory(output.resolve("classes"));
        List<String> args = new ArrayList<>(List.of("-proc:none", "-classpath", System.getProperty("java.class.path"),
                "-d", classes.toString()));
        for (String name : files.keySet()) {
            // Model tests are disabled in modelInput. A model itself can be named Test.
            if (!name.endsWith(".java")) {
                continue;
            }
            // Keep the model code and serialization annotations intact. The generator test
            // classpath has JSR-305, but not the generated-code or Micronaut annotations.
            String source = readGenerated(files, name)
                    .replaceAll("(?m)^\\h*@(?:(?:javax|jakarta)\\.annotation\\.)?Generated\\([^\\n)]*\\)(?:\\R)?", "")
                    .replace("import javax.annotation.Generated;", "")
                    .replace("import io.micronaut.core.annotation.*;", "")
                    .replace("@io.micronaut.serde.annotation.Serdeable", "")
                    .replace("@jakarta.annotation.Nullable", "@javax.annotation.Nullable")
                    .replace("@jakarta.annotation.Nonnull", "@javax.annotation.Nonnull");
            args.add(Files.writeString(output.resolve(name), source).toString());
        }
        if (!files.containsKey("JSON.java")) {
            args.add(Files.writeString(output.resolve("JSON.java"),
                    "package org.openapitools.client;\n"
                    + "public class JSON {\n"
                    + "  public static com.google.gson.Gson getGson() { return new com.google.gson.Gson(); }\n"
                    + "  public static jakarta.json.bind.Jsonb getJsonb() { return jakarta.json.bind.JsonbBuilder.create(); }\n"
                    + "  public static jakarta.json.bind.Jsonb getPlainJsonb() { return getJsonb(); }\n"
                    + "  public static void registerDiscriminator(Class<?> type, String property, java.util.Map<String, Class<?>> mappings) {}\n"
                    + "}\n").toString());
        }

        if (usage != null) {
            args.add(Files.writeString(output.resolve("ModelUsage.java"), usage).toString());
        }
        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        int result = ToolProvider.getSystemJavaCompiler().run(null, diagnostics, diagnostics, args.toArray(new String[0]));
        Assert.assertEquals(result, 0, client + "\n" + diagnostics.toString(StandardCharsets.UTF_8));
        return classes;
    }

    @DataProvider
    public Iterator<Object[]> allArgsConstructorClients() {
        // Only these Java client POJO templates implement generateConstructorWithAllArgs.
        Set<String> libraries = Set.of(APACHE, GOOGLE_API_CLIENT, OKHTTP, REST_ASSURED, RESTEASY,
                RESTCLIENT, RESTTEMPLATE, RETROFIT_2, VERTX, WEBCLIENT);
        Set<String> jackson3Libraries = Set.of(APACHE, OKHTTP, REST_ASSURED, RESTCLIENT, RESTTEMPLATE, WEBCLIENT);
        List<Object[]> cases = new ArrayList<>();
        discriminatorClients().forEachRemaining(client -> {
            if (JAVA_GENERATOR.equals(client.generator) && libraries.contains(client.library)) {
                cases.add(new Object[]{client, false});
                if (client.serializer == Serializer.JACKSON && jackson3Libraries.contains(client.library)) {
                    cases.add(new Object[]{client, true});
                }
            }
        });
        return cases.iterator();
    }

    private static Map<String, File> allArgsConstructorModels(AllOfClient client, boolean jackson3, String fixture) {
        return client.generate(fixture, config -> {
            config.addAdditionalProperty(SERIALIZATION_LIBRARY, client.serializer.toString())
                    .addAdditionalProperty(AbstractJavaCodegen.GENERATE_CONSTRUCTOR_WITH_ALL_ARGS, true);
            if (jackson3) {
                config.addAdditionalProperty(USE_JACKSON_3, true);
                if (Set.of(RESTCLIENT, RESTTEMPLATE, WEBCLIENT).contains(client.library)) {
                    config.addAdditionalProperty(USE_SPRING_BOOT4, true);
                }
            }
        });
    }

    @Test(dataProvider = "allArgsConstructorClients")
    public void testAllArgsConstructorThroughEmptyIntermediate(AllOfClient client, boolean jackson3) throws Exception {
        Map<String, File> files = allArgsConstructorModels(client, jackson3, "issue_10992");
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> pet = loader.loadClass("org.openapitools.client.model.Pet");
            Class<?> reptile = loader.loadClass("org.openapitools.client.model.Reptile");
            Class<?> snake = loader.loadClass("org.openapitools.client.model.Snake");
            assertThat(reptile.getSuperclass()).isEqualTo(pet);
            assertThat(snake.getSuperclass()).isEqualTo(reptile);
            Method getter = pet.getMethod("getPetType");
            assertThat(getter.invoke(reptile.getConstructor(String.class).newInstance("custom"))).isEqualTo("custom");
            var constructor = snake.getConstructor(Boolean.class, String.class);
            Object child = constructor.newInstance(false, "supplied");
            assertThat(getter.invoke(child)).isEqualTo("supplied");
            assertThat(snake.getMethod("getHasLegs").invoke(child)).isEqualTo(false);
            assertThat(getter.invoke(constructor.newInstance(true, null))).isNull();

            // C adds no fields either, so compilation alone cannot detect its missing constructor.
            Class<?> leaf = loader.loadClass("org.openapitools.client.model.C");
            Object value = leaf.getConstructor(String.class).newInstance("alias");
            assertThat(leaf.getMethod("getPetType").invoke(value)).isEqualTo("alias");
        }
    }

    @Test(dataProvider = "allArgsConstructorClients")
    public void testEmptyIntermediateWithReadOnlyAndAllArgsConstructors(AllOfClient client, boolean jackson3) throws Exception {
        Map<String, File> files = allArgsConstructorModels(client, jackson3, "allof-empty-intermediate");
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> base = loader.loadClass("org.openapitools.client.model.BaseRecord");
            Class<?> middle = loader.loadClass("org.openapitools.client.model.IntermediateRecord");
            Class<?> leaf = loader.loadClass("org.openapitools.client.model.LeafRecord");
            assertThat(middle.getSuperclass()).isEqualTo(base);
            assertThat(leaf.getSuperclass()).isEqualTo(middle);
            Method id = base.getMethod("getId");
            Method name = base.getMethod("getName");
            assertThat(id.invoke(middle.getConstructor().newInstance())).isNull();
            assertThat(id.invoke(middle.getConstructor(Integer.class).newInstance(7))).isEqualTo(7);
            Object parent = middle.getConstructor(String.class, Integer.class).newInstance("parent", 8);
            assertThat(name.invoke(parent)).isEqualTo("parent");
            assertThat(id.invoke(parent)).isEqualTo(8);
            Object child = leaf.getConstructor(Boolean.class, String.class, Integer.class).newInstance(true, "child", 9);
            assertThat(name.invoke(child)).isEqualTo("child");
            assertThat(id.invoke(child)).isEqualTo(9);
            assertThat(leaf.getMethod("getEnabled").invoke(child)).isEqualTo(true);
        }
    }

    @Test
    public void generateAllArgsConstructor() {
        Map<String, File> files = generateFromContract("src/test/resources/3_0/java/all_args_constructor.yaml", JavaClientCodegen.RESTTEMPLATE,
                Map.of(AbstractJavaCodegen.GENERATE_CONSTRUCTOR_WITH_ALL_ARGS, Boolean.TRUE),
                codegenConfigurator -> codegenConfigurator.addOpenapiNormalizer("REFACTOR_ALLOF_WITH_PROPERTIES_ONLY", "false"));
        JavaFileAssert.assertThat(files.get("Pet.java"))
                .fileContains("protected String name", "protected String type")
                .assertConstructor("String")
                .hasParameter("type").toConstructor()
                .toFileAssert()
                .assertConstructor("LocalDate", "String", "String")
                // all-args constructor parameters must carry the same nullability annotations as the fields/setters (#24109)
                .hasParameter("dateOfBirth").assertParameterAnnotations().containsWithName("javax.annotation.Nullable").toParameter().toConstructor()
                .hasParameter("name").assertParameterAnnotations().containsWithName("javax.annotation.Nullable").toParameter().toConstructor()
                .hasParameter("type").assertParameterAnnotations().containsWithName("javax.annotation.Nonnull").toParameter().toConstructor();
        JavaFileAssert.assertThat(files.get("Cat.java"))
                .assertConstructor("Integer", "String", "LocalDate", "String", "String");

        // test readonly constructor
        JavaFileAssert.assertThat(files.get("Page.java"))
                .assertConstructor("Integer")
                .toFileAssert()
                .fileContains("Constructor with only readonly parameters and all parameters");

        JavaFileAssert.assertThat(files.get("PageOfPets.java"))
                .assertConstructor("Integer")
                .hasParameter("count").toConstructor()
                .toFileAssert()
                .assertConstructor("Integer", "List<Pet>")
                .hasParameter("count").toConstructor()
                .hasParameter("_list").toConstructor();
    }

    @Test
    public void generateAllArgsConstructor_REFACTOR_ALLOF_WITH_PROPERTIES_ONLY() {
        // try the generation with some additional OpenAPINormalizers

        Map<String, File> files = generateFromContract("src/test/resources/3_0/java/all_args_constructor.yaml", JavaClientCodegen.RESTTEMPLATE,
                Map.of(AbstractJavaCodegen.GENERATE_CONSTRUCTOR_WITH_ALL_ARGS, Boolean.TRUE),
                codegenConfigurator -> codegenConfigurator.addOpenapiNormalizer("REFACTOR_ALLOF_WITH_PROPERTIES_ONLY", "true"));
        JavaFileAssert.assertThat(files.get("Pet.java"))
                .fileContains("protected String name", "protected String type")
                .assertConstructor("String")
                .hasParameter("type").toConstructor()
                .toFileAssert()
                .assertConstructor("LocalDate", "String", "String")
                .hasParameter("dateOfBirth").toConstructor()
                .hasParameter("name").toConstructor()
                .hasParameter("type").toConstructor();

        JavaFileAssert.assertThat(files.get("PageOfPets.java"))
                .assertConstructor("Integer", "List<Pet>")
                .hasParameter("count").toConstructor()
                .hasParameter("_list").toConstructor()
                .toFileAssert()
                .assertConstructor("Integer")
                .hasParameter("count").toConstructor();

        JavaFileAssert.assertThat(files.get("Cat.java"))
                .assertConstructor("Integer", "String", "LocalDate", "String", "String");
    }

    @Test
    public void testRestClientFormMultipart() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/form-multipart-binary-array.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/MultipartApi.java"),
                // multiple files
                "multipartArray(@jakarta.annotation.Nullable List<File> files)",
                "formParams.addAll(\"files\","
                        + " files.stream().map(FileSystemResource::new).collect(Collectors.toList()));",

                // mixed
                "multipartMixed(@jakarta.annotation.Nonnull MultipartMixedStatus status, @jakarta.annotation.Nonnull File _file, @jakarta.annotation.Nullable MultipartMixedRequestMarker marker, @jakarta.annotation.Nullable List<MultipartMixedStatus> statusArray)",
                "formParams.add(\"file\", new FileSystemResource(_file));",

                // single file
                "multipartSingle(@jakarta.annotation.Nullable File _file)",
                "formParams.add(\"file\", new FileSystemResource(_file));"
        );
    }

    @Test(description = "Regression test for issue #25944: restclient multipart JSON parts must use the openApiNullable-aware ObjectMapper")
    public void testRestClientMultipartObjectPartUsesNullableAwareMapper_issue25944() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        JavaClientCodegen.OPENAPI_NULLABLE, true
                ))
                .setInputSpec("src/test/resources/3_0/java/restclient-multipart-jsonnullable.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "import org.springframework.http.converter.FormHttpMessageConverter;",
                "List<HttpMessageConverter<?>> partConverters = new ArrayList<>(formConverter.getPartConverters());",
                "if (part instanceof MappingJackson2HttpMessageConverter) {",
                "return new MappingJackson2HttpMessageConverter(mapper);",
                "formConverter.setPartConverters(partConverters);"
        );
    }

    @Test(description = "Regression test for issue #25944: restclient multipart XML parts must use the openApiNullable-aware XmlMapper")
    public void testRestClientMultipartXmlPartUsesNullableAwareMapper_issue25944() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.WITH_XML, true,
                        JavaClientCodegen.OPENAPI_NULLABLE, true
                ))
                .setInputSpec("src/test/resources/3_0/java/restclient-multipart-jsonnullable.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "xmlMapper.registerModule(new JsonNullableModule());",
                "if (part instanceof MappingJackson2XmlHttpMessageConverter) {",
                "return new MappingJackson2XmlHttpMessageConverter(xmlMapper);",
                "formConverter.setPartConverters(partConverters);"
        );
    }

    @Test
    public void testRestClientWithUseAbstractionForFiles() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_ABSTRACTION_FOR_FILES, true)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setInputSpec("src/test/resources/3_0/form-multipart-binary-array.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/MultipartApi.java"),
                // multiple files
                "multipartArray(@jakarta.annotation.Nullable java.util.Collection<org.springframework.core.io.Resource> files)",
                "formParams.addAll(\"files\", files.stream().collect(Collectors.toList()));",

                // mixed
                "multipartMixed(@jakarta.annotation.Nonnull MultipartMixedStatus status, @jakarta.annotation.Nonnull org.springframework.core.io.Resource _file, @jakarta.annotation.Nullable MultipartMixedRequestMarker marker, @jakarta.annotation.Nullable List<MultipartMixedStatus> statusArray)",
                "formParams.add(\"file\", _file);",

                // single file
                "multipartSingle(@jakarta.annotation.Nullable org.springframework.core.io.Resource _file)",
                "formParams.add(\"file\", _file);"
        );
    }

    @Test
    public void testRestClientWithFreeFormInQueryParameters() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/issue8352.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        final List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(output.resolve("src/main/java/xyz/abcdef/ApiClient.java"), "value instanceof Map");
    }

    @Test
    public void testRestClientJsonCreatorWithNullable_issue12790() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .addAdditionalProperty(AbstractJavaCodegen.OPENAPI_NULLABLE, "true")
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setInputSpec("src/test/resources/bugs/issue_12790.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("TestObject.java"))
                .printFileContent()
                .assertConstructor("String", "String")
                .bodyContainsLines(
                        "this.nullableProperty = nullableProperty == null ? JsonNullable.<String>undefined() :"
                                + " JsonNullable.of(nullableProperty);",
                        "this.notNullableProperty = notNullableProperty;"
                );
    }

    @Test
    public void testRestClientSupportListOfStringReturnType_issue7118() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_ABSTRACTION_FOR_FILES, true)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setInputSpec("src/test/resources/bugs/issue_7118.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/UsersApi.java"),
                // set of string
                "ParameterizedTypeReference<Set<String>> localVarReturnType = new"
                        + " ParameterizedTypeReference<>() {};",
                "getUserIdSetRequestCreation().toEntity(localVarReturnType)",
                // list of string
                "ParameterizedTypeReference<List<String>> localVarReturnType = new"
                        + " ParameterizedTypeReference<>() {};",
                "getUserIdListRequestCreation().toEntity(localVarReturnType)"
        );
    }

    @Test
    public void testRestClientResponseTypeWithUseAbstractionForFiles_issue16589() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .addAdditionalProperty(JavaClientCodegen.USE_ABSTRACTION_FOR_FILES, true)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setInputSpec("src/test/resources/3_0/issue13146_file_abstraction_response.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/ResourceApi.java"),
                "org.springframework.core.io.Resource resourceInResponse()",
                "ResponseEntity<org.springframework.core.io.Resource> resourceInResponseWithHttpInfo()",
                "ParameterizedTypeReference<org.springframework.core.io.Resource> localVarReturnType = new ParameterizedTypeReference<>()"
        );
    }

    @Test
    void testBuilderJavaClient() {
        Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/builder.yaml",
                JavaClientCodegen.RESTTEMPLATE,
                Map.of(AbstractJavaCodegen.GENERATE_BUILDERS, Boolean.TRUE)
        );

        JavaFileAssert.assertThat(files.get("Pet.java"))
                .fileContains(
                        "protected String petReadonlyProperty", "toBuilder()", "builder()", "public static class Builder {"
                );
        JavaFileAssert.assertThat(files.get("Snake.java"))
                .fileContains(
                        "toBuilder()",
                        "builder()",
                        "public static class Builder extends Reptile.Builder {",
                        ".petType(getPetType())",
                        ".name(getName())",
                        "hasLegs(getHasLegs())"
                );
    }

    /**
     * The shallow copy made by toBuilder() carries the additionalProperties map of the model, for a plain model, an
     * allOf model whose member declares the map and an allOf model under a discriminator parent.
     */
    @Test
    void testToBuilderCopiesAdditionalProperties() throws IOException {
        for (String library : List.of(JavaClientCodegen.NATIVE, JavaClientCodegen.RESTTEMPLATE,
                JavaClientCodegen.WEBCLIENT, JavaClientCodegen.RESTCLIENT)) {
            Map<String, File> files = generateFromContract(
                    "src/test/resources/3_0/allof-member-additional-properties.yaml",
                    library,
                    Map.of(AbstractJavaCodegen.GENERATE_BUILDERS, Boolean.TRUE)
            );

            for (String model : List.of("PlainStr", "FlatInlineStr", "FlatRefStr", "ChildInlineStr", "ChildRefStr")) {
                String source = Files.readString(files.get(model + ".java").toPath());
                assertThat(methodBody(source, model + ".Builder toBuilder()"))
                        .as("%s.toBuilder() in %s", model, library)
                        .contains("dditionalProperties");
            }
        }
    }

    /**
     * A model that inherits the additionalProperties map from a parent or a grandparent keeps it through
     * toBuilder().build(), and the parent's builder setters stay in the generated chain.
     */
    @Test
    void testToBuilderCopiesInheritedAdditionalProperties() throws IOException {
        for (String library : List.of(JavaClientCodegen.NATIVE, JavaClientCodegen.RESTTEMPLATE,
                JavaClientCodegen.WEBCLIENT, JavaClientCodegen.RESTCLIENT)) {
            Map<String, File> files = generateFromContract(
                    "src/test/resources/3_0/allof-inherited-additional-properties.yaml",
                    library,
                    Map.of(AbstractJavaCodegen.GENERATE_BUILDERS, Boolean.TRUE)
            );

            for (String model : List.of("Child", "GrandChild")) {
                String source = Files.readString(files.get(model + ".java").toPath());
                assertThat(methodBody(source, model + ".Builder toBuilder()"))
                        .as("%s.toBuilder() in %s", model, library)
                        .contains("dditionalProperties");
            }

            String chain = Files.readString(files.get("Parent.java").toPath())
                    + Files.readString(files.get("Child.java").toPath())
                    + Files.readString(files.get("GrandChild.java").toPath());
            assertThat(chain).as("parent builder setter in %s", library).contains("Builder a(String a)");
        }
    }

    /** The text of the method whose declaration starts with the signature, braces balanced. */
    private static String methodBody(String source, String signature) {
        int start = source.indexOf(signature);
        assertThat(start).as("%s is generated", signature).isNotNegative();
        int open = source.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            if (source.charAt(i) == '{') {
                depth++;
            } else if (source.charAt(i) == '}' && --depth == 0) {
                return source.substring(start, i + 1);
            }
        }
        throw new AssertionError("unbalanced braces after " + signature);
    }

    @DataProvider
    Iterator<String> serializationLibraries() {
        return new JavaClientCodegen().supportedLibraries().keySet().iterator();
    }

    @DataProvider
    Iterator<String> springBoot4Jackson3Libraries() {
        return Arrays.asList(JavaClientCodegen.RESTTEMPLATE, JavaClientCodegen.WEBCLIENT, JavaClientCodegen.RESTCLIENT).iterator();
    }

    @Test(dataProvider = "serializationLibraries")
    void setsDefaultSerializationLibrary(String library) {
        var codegen = new JavaClientCodegen();
        codegen.setLibrary(library);
        codegen.processOpts();

        assertThat(codegen.additionalProperties())
                .containsAnyOf(
                        entry(SERIALIZATION_LIBRARY_GSON, "true"),
                        entry(SERIALIZATION_LIBRARY_JACKSON, "true"),
                        entry(SERIALIZATION_LIBRARY_JSONB, "true")
                );
    }

    @Test(dataProvider = "springBoot4Jackson3Libraries")
    void supportsJackson3ForSpringBoot4Libraries(String library) {
        String outputDir = newTempFolder().toString();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .addAdditionalProperty(USE_JACKSON_3, true)
                .addAdditionalProperty(USE_SPRING_BOOT4, true)
                .addAdditionalProperty(JavaClientCodegen.OPENAPI_NULLABLE, false)
                .setInputSpec("src/test/resources/3_0/java/autoset_constant.yaml")
                .setOutputDir(outputDir);

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(files).isNotEmpty();
        if (library.equals(JavaClientCodegen.RESTTEMPLATE) || library.equals(JavaClientCodegen.WEBCLIENT)) {
            assertThat(new File(outputDir, "src/main/java/org/openapitools/client/RFC3339DateFormat.java"))
                    .content().contains("tools.jackson.databind.util.StdDateFormat");
            assertThat(new File(outputDir, "src/main/java/org/openapitools/client/RFC3339InstantDeserializer.java"))
                    .content().contains("tools.jackson.databind.cfg.DateTimeFeature");
            assertThat(new File(outputDir, "src/main/java/org/openapitools/client/RFC3339JavaTimeModule.java"))
                    .content().contains("tools.jackson.databind.module.SimpleModule");
        }
    }

    /**
     * Regression test for <a href="https://github.com/OpenAPITools/openapi-generator/issues/18515">#18515</a>:
     * When GSON is selected as serializer, there should not be any jackson references
     * (except jackson-databind-nullable that is, which is only added when openApiNullable=true)
     */
    @Test(dataProvider = "librariesSupportingGson")
    void gsonCodeDoesNotContainJacksonReferences(Library library) {
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .addAdditionalProperty(SERIALIZATION_LIBRARY, Serializer.GSON)
                .addAdditionalProperty(JavaClientCodegen.OPENAPI_NULLABLE, "false")
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library.getValue())
                .setInputSpec("src/test/resources/3_0/java/autoset_constant.yaml")
                .setOutputDir(newTempFolder().toString());
        var generator = new DefaultGenerator();
        generator.setGenerateMetadata(false);

        List<File> files = generator.opts(configurator.toClientOptInput()).generate();

        assertThat(files).allSatisfy(
                file -> assertThat(file).content().doesNotContainIgnoringCase("jackson")
        );
    }

    /**
     * Regression test for <a href="https://github.com/OpenAPITools/openapi-generator/issues/6496">#6496</a>
     */
    @Test
    void doesNotGenerateJacksonJsonFormatAnnotation_whenLibraryIsGson_andSerializeBigDecimalAsStringIsTrue() {
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_GSON)
                .addAdditionalProperty(CodegenConstants.SERIALIZE_BIG_DECIMAL_AS_STRING, true)
                .addGlobalProperty(CodegenConstants.MODELS, "FormatTest")
                .addGlobalProperty(CodegenConstants.MODEL_DOCS, "false")
                .addGlobalProperty(CodegenConstants.MODEL_TESTS, "false")
                .setInputSpec("src/test/resources/2_0/java/issue-6496.yaml")
                .setOutputDir(newTempFolder().toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(files).hasSize(1).first(FILE).content()
                .doesNotContain(
                        "@JsonDeserialize(as = LinkedHashSet.class)",
                        "@JsonFormat(shape = JsonFormat.Shape.STRING)",
                        "com.fasterxml.jackson.databind.annotation.JsonDeserialize"
                );
    }

    /**
     * Test that fix for <a href="https://github.com/OpenAPITools/openapi-generator/issues/6496">#6496</a> has
     * no unwanted side effects on the existing feature (Jackson + bigDecimalAsString)
     */
    @Test
    void generatesJacksonJsonFormatAnnotation_whenLibraryIsJackson_andSerializeBigDecimalAsStringIsTrue() {
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON)
                .addAdditionalProperty(CodegenConstants.SERIALIZE_BIG_DECIMAL_AS_STRING, true)
                .addAdditionalProperty(JavaClientCodegen.OPENAPI_NULLABLE, false)
                .addGlobalProperty(CodegenConstants.MODELS, "FormatTest")
                .addGlobalProperty(CodegenConstants.MODEL_DOCS, "false")
                .addGlobalProperty(CodegenConstants.MODEL_TESTS, "false")
                .setInputSpec("src/test/resources/2_0/java/issue-6496.yaml")
                .setOutputDir(newTempFolder().toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(files).hasSize(1).first(FILE).content()
                .contains(
                        "@JsonDeserialize(as = LinkedHashSet.class)",
                        "@JsonFormat(shape = JsonFormat.Shape.STRING)",
                        "com.fasterxml.jackson.databind.annotation.JsonDeserialize"
                );
    }

    /**
     * General XML annotations test (both JAXB and Jackson)
     * <br>
     * Includes regression tests for:
     * - <a href="https://github.com/OpenAPITools/openapi-generator/issues/2417">Correct Jackson annotation when `wrapped: false`</a>
     * - <a href="https://github.com/OpenAPITools/openapi-generator/issues/18869">Microprofile generator missing Jackson annotations and namespaces</a>
     */
    @Test(dataProvider = "librariesSupportingJackson")
    void shouldGenerateCorrectXmlAnnotations(Library library) {
        // Arrange
        final CodegenConfigurator config = new CodegenConfigurator()
                .addAdditionalProperty(CodegenConstants.WITH_XML, true)
                .addAdditionalProperty(SERIALIZATION_LIBRARY, "jackson")
                .addGlobalProperty(CodegenConstants.MODELS, "Pet")
                .addGlobalProperty(CodegenConstants.MODEL_DOCS, null)
                .addGlobalProperty(CodegenConstants.MODEL_TESTS, null)
                .setGeneratorName(JAVA_GENERATOR)
                .setInputSpec("src/test/resources/3_0/java/xml-annotations-test.yaml")
                .setLibrary(library.value)
                .setOutputDir(newTempFolder().toString());

        // Act
        final List<File> files = new DefaultGenerator().opts(config.toClientOptInput()).generate();

        // Assert
        JavaFileAssert.assertThat(files.get(0))
                .assertTypeAnnotations()
                .containsWithNameAndAttributes("XmlAccessorType", Map.of("value", "XmlAccessType.FIELD"))
                .containsWithNameAndAttributes("XmlRootElement", Map.of("name", "\"Pet\"", "namespace", "\"urn:jacksonxml\""))
                .containsWithNameAndAttributes("JacksonXmlRootElement", Map.of("localName", "\"Pet\"", "namespace", "\"urn:jacksonxml\""))
                .toType()

                // ↓ test custom-name on wrapper element (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Use%20xml/name%20to%20give%20different%20names)
                .assertProperty("tags").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"Tag\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"TagList\""))
                .toProperty().toType()
                .assertMethod("getTags")
                .hasAnnotation("JacksonXmlProperty", Map.of("localName", "\"Tag\""))
                .hasAnnotation("JacksonXmlElementWrapper", Map.of("localName", "\"TagList\"", "useWrapping", "true"))
                .toFileAssert()

                // ↓ custom internal xml-array element name, non-wrapped (1st example in https://spec.openapis.org/oas/v3.0.0#xml-arrays)
                .assertProperty("friends").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"friend-pet\""))
                .toProperty().toType()
                .assertMethod("getFriends")
                .hasAnnotation("JacksonXmlProperty", Map.of("localName", "\"friend-pet\""))
                .hasAnnotation("JacksonXmlElementWrapper", Map.of("useWrapping", "false"))
                .toFileAssert()

                // ↓ test custom element name (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Change%20Element%20Names)
                .assertProperty("status").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"PetStatus\""))
                .toProperty().toType()
                .assertMethod("getStatus")
                .doesNotHaveAnnotation("JacksonXmlElementWrapper")
                .hasAnnotation("JacksonXmlProperty", Map.of("localName", "\"PetStatus\""))
                .toFileAssert()

                // ↓ test same-name wrapping element (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Wrapping%20Arrays)
                //   maps to 3rd example in https://spec.openapis.org/oas/v3.0.0#xml-arrays
                .assertProperty("photoUrls").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"photoUrls\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"photoUrls\""))
                .toProperty().toType()
                .assertMethod("getPhotoUrls")
                .hasAnnotation("JacksonXmlProperty", Map.of("localName", "\"photoUrls\""))
                .hasAnnotation("JacksonXmlElementWrapper", Map.of("localName", "\"photoUrls\"", "useWrapping", "true"))
                .toFileAssert()

                // ↓ test attribute generation (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Convert%20Property%20to%20an%20Attribute)
                .assertProperty("name").assertPropertyAnnotations()
                .doesNotContainWithName("XmlElement")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlAttribute", Map.of("name", "\"name\""))
                .toProperty().toType()
                .assertMethod("getName")
                .doesNotHaveAnnotation("JacksonXmlElementWrapper")
                .hasAnnotation("JacksonXmlProperty", Map.of("isAttribute", "true", "localName", "\"name\""))
                .toFileAssert()

                // ↓ test XML namespace and prefix (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Prefixes%20and%20Namespaces)
                .assertProperty("id").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"id\"", "namespace", "\"http://example.com/schema\""))
                .toProperty().toType()
                .assertMethod("getId")
                .doesNotHaveAnnotation("JacksonXmlElementWrapper")
                .hasAnnotation("JacksonXmlProperty", Map.of("localName", "\"id\"", "namespace", "\"http://example.com/schema\""))
                .toFileAssert()

                // ↓ external xml-array element name only (last example in https://spec.openapis.org/oas/v3.0.0#xml-arrays)
                .assertProperty("foods").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"yummy-yummy\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"yummy-yummy\""))
                .toProperty().toType()
                .assertMethod("getFoods")
                .hasAnnotation("JacksonXmlProperty", Map.of("localName", "\"yummy-yummy\""))
                .hasAnnotation("JacksonXmlElementWrapper", Map.of("localName", "\"yummy-yummy\""))
                .toFileAssert()

                // ↓ internal xml-array element name (4th example in https://spec.openapis.org/oas/v3.0.0#xml-arrays)
                .assertProperty("colors").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"color\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"colors\""))
                .toProperty().toType()
                .assertMethod("getColors")
                .hasAnnotation("JacksonXmlProperty", Map.of("localName", "\"color\""))
                .hasAnnotation("JacksonXmlElementWrapper", Map.of("localName", "\"colors\""))
                .toFileAssert()

                // ↓ ignored external xml-array element name, non-wrapped (2nd example in https://spec.openapis.org/oas/v3.0.0#xml-arrays)
                .assertProperty("categories").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"Category\""))
                .toProperty().toType()
                .assertMethod("getCategories")
                .hasAnnotation("JacksonXmlProperty", Map.of("localName", "\"Category\""))
                // ↓ specific regression test for #2417: (useWrapping=false) needs to be present
                .hasAnnotation("JacksonXmlElementWrapper", Map.of("useWrapping", "false"))
                .toFileAssert()

                // ↓ test custom-name on wrapper AND children (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Use%20xml/name%20to%20give%20different%20names)
                //   maps to 5th example in https://spec.openapis.org/oas/v3.0.0#xml-arrays
                .assertProperty("activities").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"item\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"activities-array\""))
                .toProperty().toType()
                .assertMethod("getActivities")
                .hasAnnotation("JacksonXmlProperty", Map.of("localName", "\"item\""))
                .hasAnnotation("JacksonXmlElementWrapper", Map.of("localName", "\"activities-array\""));
    }

    /**
     * General XML annotations test (only JAXB)
     */
    @Test(dataProvider = "librariesNotSupportingJackson")
    void shouldGenerateCorrectJaxbAnnotations(Library library) {
        // Arrange
        final CodegenConfigurator config = new CodegenConfigurator()
                .addAdditionalProperty(CodegenConstants.WITH_XML, true)
                .addGlobalProperty(CodegenConstants.MODELS, "Pet")
                .addGlobalProperty(CodegenConstants.MODEL_DOCS, null)
                .addGlobalProperty(CodegenConstants.MODEL_TESTS, null)
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library.value)
                .setInputSpec("src/test/resources/3_0/java/xml-annotations-test.yaml")
                .setOutputDir(newTempFolder().toString());

        // Act
        final List<File> files = new DefaultGenerator().opts(config.toClientOptInput()).generate();

        // Assert
        JavaFileAssert.assertThat(files.get(0))
                .assertTypeAnnotations()
                .containsWithNameAndAttributes("XmlRootElement", Map.of("name", "\"Pet\"", "namespace", "\"urn:jacksonxml\""))
                .containsWithNameAndAttributes("XmlAccessorType", Map.of("value", "XmlAccessType.FIELD"))
                .toType()

                // ↓ test custom-name on wrapper element (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Use%20xml/name%20to%20give%20different%20names)
                .assertProperty("tags").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"Tag\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"TagList\""))
                .toProperty().toType()

                // ↓ custom internal xml-array element name, non-wrapped (1st example in https://spec.openapis.org/oas/v3.0.0#xml-arrays)
                .assertProperty("friends").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"friend-pet\""))
                .toProperty().toType()

                // ↓ test custom element name (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Change%20Element%20Names)
                .assertProperty("status").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"PetStatus\""))
                .toProperty().toType()

                // ↓ test same-name wrapping element (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Wrapping%20Arrays)
                //   maps to 3rd example in https://spec.openapis.org/oas/v3.0.0#xml-arrays
                .assertProperty("photoUrls").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"photoUrls\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"photoUrls\""))
                .toProperty().toType()

                // ↓ test attribute generation (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Convert%20Property%20to%20an%20Attribute)
                .assertProperty("name").assertPropertyAnnotations()
                .doesNotContainWithName("XmlElement")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlAttribute", Map.of("name", "\"name\""))
                .toProperty().toType()

                // ↓ test XML namespace and prefix (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Prefixes%20and%20Namespaces)
                .assertProperty("id").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"id\"", "namespace", "\"http://example.com/schema\""))
                .toProperty().toType()

                // ↓ external xml-array element name only (last example in https://spec.openapis.org/oas/v3.0.0#xml-arrays)
                .assertProperty("foods").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"yummy-yummy\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"yummy-yummy\""))
                .toProperty().toType()

                // ↓ internal xml-array element name (4th example in https://spec.openapis.org/oas/v3.0.0#xml-arrays)
                .assertProperty("colors").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"color\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"colors\""))
                .toProperty().toType()

                // ↓ ignored external xml-array element name, non-wrapped (2nd example in https://spec.openapis.org/oas/v3.0.0#xml-arrays)
                .assertProperty("categories").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .doesNotContainWithName("XmlElementWrapper")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"Category\""))
                .toProperty().toType()

                // ↓ test custom-name on wrapper AND children (https://swagger.io/docs/specification/data-models/representing-xml/#:~:text=Use%20xml/name%20to%20give%20different%20names)
                //   maps to 5th example in https://spec.openapis.org/oas/v3.0.0#xml-arrays
                .assertProperty("activities").assertPropertyAnnotations()
                .doesNotContainWithName("XmlAttribute")
                .containsWithNameAndAttributes("XmlElement", Map.of("name", "\"item\""))
                .containsWithNameAndAttributes("XmlElementWrapper", Map.of("name", "\"activities-array\""));
    }


    @Test
    public void testRestTemplateWithGeneratedOAuthTokenSuppliers() {

        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/oauth.yaml",
                JavaClientCodegen.RESTTEMPLATE
        );

        final JavaFileAssert apiClient = JavaFileAssert.assertThat(files.get("ApiClient.java"))
                .printFileContent();
        apiClient
                .assertMethod("setAccessToken", "String")
                .bodyContainsLines("setAccessToken(() -> accessToken);");
        apiClient
                .assertMethod("setAccessToken", "Supplier<String>")
                .bodyContainsLines("((OAuth) auth).setAccessToken(tokenSupplier);");

        final JavaFileAssert oAuth = JavaFileAssert.assertThat(files.get("OAuth.java"))
                .printFileContent();
        oAuth
                .assertMethod("setAccessToken", "String")
                .bodyContainsLines("setAccessToken(() -> accessToken);");
        oAuth
                .assertMethod("setAccessToken", "Supplier<String>")
                .bodyContainsLines("this.tokenSupplier = tokenSupplier;");
        oAuth
                .assertMethod("applyToParams")
                .bodyContainsLines("Optional.ofNullable(tokenSupplier).map(Supplier::get).ifPresent(accessToken ->")
                .bodyContainsLines("headerParams.add(HttpHeaders.AUTHORIZATION, \"Bearer \" + accessToken)");

    }

    @Test
    public void testRestTemplateWithDefaultUserAgent() {

        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_1/java/petstore.yaml",
                JavaClientCodegen.RESTTEMPLATE
        );

        final JavaFileAssert apiClient = JavaFileAssert.assertThat(files.get("ApiClient.java"))
                .printFileContent();
        apiClient
                .assertMethod("init")
                .bodyContainsLines("setUserAgent(\"OpenAPI-Generator/1.0.0/java\");");
    }

    @Test
    public void testRestTemplateWithCustomUserAgent() {

        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setValidateSpec(false)
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setHttpUserAgent("MyAwesomeCustomService/0.0.1")
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        final Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate()
                .stream().collect(Collectors.toMap(File::getName, Function.identity()));

        final JavaFileAssert apiClient = JavaFileAssert.assertThat(files.get("ApiClient.java"))
                .printFileContent();
        apiClient
                .assertMethod("init")
                .bodyContainsLines("setUserAgent(\"MyAwesomeCustomService/0.0.1\");");
    }

    @Test
    public void testRestClientWithGeneratedOAuthTokenSuppliers() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/oauth.yaml",
                JavaClientCodegen.RESTCLIENT
        );

        final JavaFileAssert oAuth = JavaFileAssert.assertThat(files.get("OAuth.java"))
                .printFileContent();
        oAuth
                .assertMethod("setAccessToken", "String")
                .bodyContainsLines("setAccessToken(() -> accessToken);");
        oAuth
                .assertMethod("setAccessToken", "Supplier<String>")
                .bodyContainsLines("this.tokenSupplier = tokenSupplier;");
        oAuth
                .assertMethod("applyToParams")
                .bodyContainsLines("Optional.ofNullable(tokenSupplier).map(Supplier::get).ifPresent(accessToken ->")
                .bodyContainsLines("headerParams.add(HttpHeaders.AUTHORIZATION, \"Bearer \" + accessToken)");
    }

    @Test
    public void testRestClientWithXML_issue_19137() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.WITH_XML, true
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "import com.fasterxml.jackson.dataformat.xml.XmlMapper;",
                "import com.fasterxml.jackson.dataformat.xml.ser.ToXmlGenerator;"
        );
    }

    @Test(description = "Regression test for issue #23860: with useJackson3=true the generated"
            + " restclient ApiClient must build XmlMapper via the immutable Builder API,"
            + " because XmlMapper.configure(...) and registerModule(...) were removed in Jackson 3.")
    public void testRestClientWithXMLAndJackson3_issue_23860() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.WITH_XML, true,
                        JavaClientCodegen.USE_JACKSON_3, true,
                        JavaClientCodegen.USE_SPRING_BOOT4, true,
                        JavaClientCodegen.OPENAPI_NULLABLE, false
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "import tools.jackson.dataformat.xml.XmlMapper;",
                "import tools.jackson.dataformat.xml.XmlWriteFeature;",
                "XmlMapper xmlMapper = XmlMapper.builder()",
                ".enable(XmlWriteFeature.WRITE_XML_DECLARATION)",
                ".build();"
        );
        TestUtils.assertFileNotContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "xmlMapper.configure(",
                "xmlMapper.registerModule(",
                "import tools.jackson.dataformat.xml.ser.ToXmlGenerator;"
        );
    }

    @Test(description = "Regression test for issue #23860: with useJackson3=true and"
            + " openApiNullable=true, the JsonNullableJackson3Module must be wired via the"
            + " XmlMapper.Builder#addModule API.")
    public void testRestClientWithXMLAndJackson3AndOpenApiNullable_issue_23860() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.WITH_XML, true,
                        JavaClientCodegen.USE_JACKSON_3, true,
                        JavaClientCodegen.USE_SPRING_BOOT4, true,
                        JavaClientCodegen.OPENAPI_NULLABLE, true
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "import org.openapitools.jackson.nullable.JsonNullableJackson3Module;",
                "XmlMapper xmlMapper = XmlMapper.builder()",
                ".addModule(new JsonNullableJackson3Module())",
                ".build();"
        );
        TestUtils.assertFileNotContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "xmlMapper.registerModule("
        );
    }

    @Test(description = "Regression test for issue #24588: with useJackson3=true the generated"
            + " createDefaultMapper must fall back to createDefaultDateFormat() when called with"
            + " null, like the Jackson 2 branch does. Otherwise date-time fields serialize as"
            + " epoch numbers instead of RFC 3339.")
    public void testJackson3DefaultMapperFallsBackToDefaultDateFormat_issue_24588() {
        for (String library : new String[]{JavaClientCodegen.RESTCLIENT, JavaClientCodegen.WEBCLIENT}) {
            final Path output = newTempFolder();
            final CodegenConfigurator configurator = new CodegenConfigurator()
                    .setGeneratorName(JAVA_GENERATOR)
                    .setLibrary(library)
                    .setAdditionalProperties(Map.of(
                            CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                            JavaClientCodegen.USE_JACKSON_3, true,
                            JavaClientCodegen.USE_SPRING_BOOT4, true,
                            JavaClientCodegen.OPENAPI_NULLABLE, false
                    ))
                    .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                    .setOutputDir(output.toString().replace("\\", "/"));

            List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

            validateJavaSourceFiles(files);
            assertFileContains(
                    output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                    "public static JsonMapper createDefaultMapper(@Nullable DateFormat dateFormat) {",
                    "if (null == dateFormat) {",
                    "dateFormat = createDefaultDateFormat();"
            );
        }
    }

    @Test(description = "Regression test for issue #24587: restclient with useJackson3=true must call"
            + " builder.registerDefaults().withJsonConverter(...) inside configureMessageConverters so default Spring converters"
            + " (ByteArray, String, Resource) are registered with Jackson as the JSON converter.")
    public void testRestClientJackson3RegistersDefaults_issue_24587() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        JavaClientCodegen.USE_JACKSON_3, true,
                        JavaClientCodegen.USE_SPRING_BOOT4, true,
                        JavaClientCodegen.OPENAPI_NULLABLE, false
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "Consumer<HttpMessageConverters.ClientBuilder> messageConverters = builder -> {",
                "builder.registerDefaults().withJsonConverter(new JacksonJsonHttpMessageConverter(mapper));"
        );
    }


    @Test
    public void testRestClientWithUseSingleRequestParameter_issue_19406() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.USE_SINGLE_REQUEST_PARAMETER, "true"
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"),
                "public record DeletePetRequest(@jakarta.annotation.Nonnull Long petId, @jakarta.annotation.Nullable String apiKey){}",
                "public void deletePet(DeletePetRequest requestParameters) throws RestClientResponseException {",
                "public ResponseEntity<Void> deletePetWithHttpInfo(DeletePetRequest requestParameters) throws RestClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(DeletePetRequest requestParameters) throws RestClientResponseException {",
                "public void deletePet(@jakarta.annotation.Nonnull Long petId, @jakarta.annotation.Nullable String apiKey) throws RestClientResponseException {",
                "public ResponseEntity<Void> deletePetWithHttpInfo(@jakarta.annotation.Nonnull Long petId, @jakarta.annotation.Nullable String apiKey) throws RestClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(@jakarta.annotation.Nonnull Long petId, @jakarta.annotation.Nullable String apiKey) throws RestClientResponseException {"
        );
    }

    @Test
    public void testRestClientWithUseSingleRequestParameter_static_issue_20668() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.USE_SINGLE_REQUEST_PARAMETER, "static"
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"),
                "public static class DeletePetRequest {",
                "DeletePetRequest(@jakarta.annotation.Nonnull Long petId, @jakarta.annotation.Nullable String apiKey)",
                "Long petId()",
                "DeletePetRequest petId(@jakarta.annotation.Nonnull Long petId) {",
                "String apiKey()",
                "DeletePetRequest apiKey(@jakarta.annotation.Nullable String apiKey) {",
                "public void deletePet(DeletePetRequest requestParameters) throws RestClientResponseException {",
                "Pet getPetById(@jakarta.annotation.Nonnull Long petId) throws RestClientResponseException",
                "public ResponseEntity<Void> deletePetWithHttpInfo(DeletePetRequest requestParameters) throws RestClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(DeletePetRequest requestParameters) throws RestClientResponseException {",
                "public void deletePet(@jakarta.annotation.Nonnull Long petId, @jakarta.annotation.Nullable String apiKey) throws RestClientResponseException {",
                "public ResponseEntity<Void> deletePetWithHttpInfo(@jakarta.annotation.Nonnull Long petId, @jakarta.annotation.Nullable String apiKey) throws RestClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(@jakarta.annotation.Nonnull Long petId, @jakarta.annotation.Nullable String apiKey) throws RestClientResponseException {"
        );
        TestUtils.assertFileNotContains(output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"),
                "public record DeletePetRequest(Long petId, String apiKey){}");
    }

    @Test
    public void testDuplicatedOperationId() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setValidateSpec(false)
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.USE_SINGLE_REQUEST_PARAMETER, "true"
                ))
                .setInputSpec("src/test/resources/3_0/duplicated_operationid.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"),
                " void getObject("
        );

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/UserApi.java"),
                " void getObject("
        );

        TestUtils.assertFileNotContains(
                output.resolve("src/main/java/xyz/abcdef/api/UserApi.java"),
                " void getObject_0("
        );

        TestUtils.assertFileNotContains(
                output.resolve("src/main/java/xyz/abcdef/api/UserApi.java"),
                " void getObject0("
        );
    }

    @Test
    public void testWebClientWithUseSingleRequestParameter_issue_19407() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.USE_SINGLE_REQUEST_PARAMETER, "true"
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"),
                "public class DeletePetRequest {",
                "DeletePetRequest(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey)",
                "Long petId()",
                "String apiKey()",
                "public Mono<Void> deletePet(DeletePetRequest requestParameters) throws WebClientResponseException {",
                "public Mono<ResponseEntity<Void>> deletePetWithHttpInfo(DeletePetRequest requestParameters) throws WebClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(DeletePetRequest requestParameters) throws WebClientResponseException {",
                "public Mono<Void> deletePet(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws WebClientResponseException {",
                "public Mono<ResponseEntity<Void>> deletePetWithHttpInfo(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws WebClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws WebClientResponseException {"
        );
    }

    @Test
    public void testWebClientWithUseSingleRequestParameter_static() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.USE_SINGLE_REQUEST_PARAMETER, "static"
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"),
                "public static class DeletePetRequest {",
                "DeletePetRequest(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey)",
                "Long petId()",
                "String apiKey()",
                "public Mono<Void> deletePet(DeletePetRequest requestParameters) throws WebClientResponseException {",
                "public Mono<ResponseEntity<Void>> deletePetWithHttpInfo(DeletePetRequest requestParameters) throws WebClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(DeletePetRequest requestParameters) throws WebClientResponseException {",
                "public Mono<Void> deletePet(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws WebClientResponseException {",
                "public Mono<ResponseEntity<Void>> deletePetWithHttpInfo(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws WebClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws WebClientResponseException {"
        );
    }

    @Test
    public void testWebClientWithUseSingleRequestParameter_static_issue_20668() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.WEBCLIENT)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.USE_SINGLE_REQUEST_PARAMETER, "static"
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"),
                "public static class DeletePetRequest {",
                "DeletePetRequest(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey)",
                "Long petId()",
                "DeletePetRequest petId(@javax.annotation.Nonnull Long petId) {",
                "String apiKey()",
                "DeletePetRequest apiKey(@javax.annotation.Nullable String apiKey) {",
                "public Mono<Void> deletePet(DeletePetRequest requestParameters) throws WebClientResponseException {",
                "public Mono<ResponseEntity<Void>> deletePetWithHttpInfo(DeletePetRequest requestParameters) throws WebClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(DeletePetRequest requestParameters) throws WebClientResponseException {",
                "public Mono<Void> deletePet(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws WebClientResponseException {",
                "public Mono<ResponseEntity<Void>> deletePetWithHttpInfo(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws WebClientResponseException {",
                "public ResponseSpec deletePetWithResponseSpec(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws WebClientResponseException {"
        );
    }

    @Test
    public void testGenerateParameterId() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setValidateSpec(false)
                .setGeneratorName(JAVA_GENERATOR)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api"
                ))
                .setInputSpec("src/test/resources/3_1/issue_20239.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/ATagApi.java"),
                " getCall(@javax.annotation.Nonnull String pathParameter, @javax.annotation.Nullable Integer queryParameter, final ApiCallback _callback)"
        );

        TestUtils.assertFileNotContains(
                output.resolve("src/main/java/xyz/abcdef/api/ATagApi.java"),
                " getCall(Integer queryParameter, final ApiCallback _callback)"
        );
    }

    @Test
    public void callNativeServiceWithEmptyResponseSync() throws IOException {
        Map<String, Object> properties = new HashMap<>();
        properties.put(CodegenConstants.API_PACKAGE, "xyz.abcdef.api");
        properties.put("asyncNative", "false");

        File output = Files.createTempDirectory("test").toFile();
        output.deleteOnExit();

        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setAdditionalProperties(properties)
                .setInputSpec("src/test/resources/3_0/java/native/issue13968.yaml")
                .setOutputDir(output.getAbsolutePath().replace("\\", "/"));

        final ClientOptInput clientOptInput = configurator.toClientOptInput();
        DefaultGenerator generator = new DefaultGenerator();

        Map<String, File> files = generator.opts(clientOptInput).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        File apiFile = files.get("DefaultApi.java");
        assertNotNull(apiFile);

        JavaFileAssert.assertThat(apiFile).fileContains(
                // reading the body into a string after decompression, then checking if it is blank.
                "localVarResponseBody = ApiClient.getResponseBody(localVarResponse);",
                "String responseBody = new String(localVarResponseBody.readAllBytes());",
                "responseBody.isBlank()? null: memberVarObjectMapper.readValue(responseBody, new TypeReference<LocationData>() {})"
        );
    }

    @Test
    public void annotationLibraryDoesNotCauseImportConflicts() throws IOException {
        Map<String, Object> properties = new HashMap<>();
        properties.put("annotationLibrary", "none");

        File output = Files.createTempDirectory("test").toFile();
        output.deleteOnExit();

        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setAdditionalProperties(properties)
                .setInputSpec("src/test/resources/3_0/java/native/issue21991.yaml")
                .setOutputDir(output.getAbsolutePath().replace("\\", "/"));

        final ClientOptInput clientOptInput = configurator.toClientOptInput();
        DefaultGenerator generator = new DefaultGenerator();

        Map<String, File> files = generator.opts(clientOptInput).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        File apiFile = files.get("Schema.java");
        assertNotNull(apiFile);

        JavaFileAssert.assertThat(apiFile).fileDoesNotContain(
                "import io.swagger.v3.oas.annotations.media.Schema;"
        );
    }

    @Test
    public void annotationLibraryGeneratesCorrectImports() throws IOException {
        Map<String, Object> properties = new HashMap<>();
        properties.put("annotationLibrary", "swagger2");

        File output = Files.createTempDirectory("test").toFile();
        output.deleteOnExit();

        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setAdditionalProperties(properties)
                .setInputSpec("src/test/resources/3_0/java/native/issue21991.yaml")
                .setOutputDir(output.getAbsolutePath().replace("\\", "/"));

        final ClientOptInput clientOptInput = configurator.toClientOptInput();
        DefaultGenerator generator = new DefaultGenerator();

        Map<String, File> files = generator.opts(clientOptInput).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        File apiFile = files.get("Schema.java");
        assertNotNull(apiFile);

        JavaFileAssert.assertThat(apiFile).fileContains(
                "import io.swagger.v3.oas.annotations.media.Schema;"
        );
    }


    /**
     * This checks that the async client is not affected by this fix.
     * See https://github.com/OpenAPITools/openapi-generator/issues/13968
     */
    @Test
    public void callNativeServiceWithEmptyResponseAsync() throws IOException {
        Map<String, Object> properties = new HashMap<>();
        properties.put(CodegenConstants.API_PACKAGE, "xyz.abcdef.api");
        properties.put("asyncNative", "true");

        File output = Files.createTempDirectory("test").toFile();
        output.deleteOnExit();

        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setAdditionalProperties(properties)
                .setInputSpec("src/test/resources/3_0/java/native/issue13968.yaml")
                .setOutputDir(output.getAbsolutePath().replace("\\", "/"));

        final ClientOptInput clientOptInput = configurator.toClientOptInput();
        DefaultGenerator generator = new DefaultGenerator();

        Map<String, File> files = generator.opts(clientOptInput).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        File apiFile = files.get("DefaultApi.java");
        assertNotNull(apiFile);

        JavaFileAssert.assertThat(apiFile).fileContains(
                // async path should also decompress before reading the body.
                "InputStream localVarResponseBody = ApiClient.getResponseBody(localVarResponse);",
                "String responseBody = new String(localVarResponseBody.readAllBytes());",
                "responseBody.isBlank()? null: memberVarObjectMapper.readValue(responseBody, new TypeReference<LocationData>() {})"
        );
    }

    /**
     * oneOf/anyOf members that are arrays or maps must not generate invalid Java such as
     * {@code getList<String>()} or {@code List<String>.class}.
     * See https://github.com/OpenAPITools/openapi-generator/issues/22304 and
     * https://github.com/OpenAPITools/openapi-generator/issues/22249
     */
    @Test
    public void testNativeOneOfAnyOfWithContainerMembers() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.NATIVE)
                .setInputSpec("src/test/resources/3_0/java/native/issue22304.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        final Path modelDir = output.resolve("src/main/java/org/openapitools/client/model");
        assertThat(modelDir.resolve("Projects.java")).content()
                .contains(
                        "public Projects(List<String> o) {",
                        "deserialized = tree.traverse(jp.getCodec()).readValueAs(new TypeReference<List<String>>() {});",
                        "schemas.put(\"List<String>\", List.class);",
                        "if (JSON.isInstanceOf(List.class, instance, new HashSet<Class<?>>())) {",
                        "public List<String> getListString() throws ClassCastException {",
                        "public UUID getUUID() throws ClassCastException {")
                .doesNotContain("getList<String>()", "List<String>.class");
        assertThat(modelDir.resolve("ProjectsRequestProjects.java")).content()
                .contains("public List<String> getListString() throws ClassCastException {")
                .doesNotContain("getList<String>()", "List<String>.class");
        // List<BigDecimal> and List<Integer> have the same erasure: only one constructor and
        // one instance check, but a getter for each.
        assertThat(modelDir.resolve("Numbers.java")).content()
                .contains(
                        "public Numbers(List<BigDecimal> o) {",
                        "public List<BigDecimal> getListBigDecimal() throws ClassCastException {",
                        "public List<Integer> getListInteger() throws ClassCastException {")
                .doesNotContain("public Numbers(List<Integer> o) {");
        assertThat(modelDir.resolve("PetOrPets.java")).content()
                .contains(
                        "public List<Pet> getListPet() throws ClassCastException {",
                        "if (getActualInstance() instanceof List) {")
                .doesNotContain("instanceof List<Pet>");
        assertThat(modelDir.resolve("CountsOrName.java")).content()
                .contains(
                        "readValueAs(new TypeReference<Map<String, Integer>>() {});",
                        "public Map<String, Integer> getMapStringInteger() throws ClassCastException {",
                        "if (getActualInstance() instanceof Map) {")
                .doesNotContain("Map<String, Integer>.class", "instanceof Map<String, Integer>");
        assertThat(modelDir.resolve("TagsOrLabel.java")).content()
                .contains(
                        "public TagsOrLabel(List<String> o) {",
                        "readValueAs(new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {});",
                        "schemas.put(\"List<String>\", List.class);",
                        "public List<String> getListString() throws ClassCastException {",
                        "public Integer getInteger() throws ClassCastException {")
                .doesNotContain("getList<String>()", "List<String>.class");
    }

    @Test
    public void testEnumWithImplements() {
        final Path output = newTempFolder();
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/enum-implements.yaml");
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setOutputDir(output.toString());

        Map<String, File> files = new DefaultGenerator().opts(new ClientOptInput().openAPI(openAPI).config(codegen))
                .generate().stream().collect(Collectors.toMap(File::getName, Function.identity()));

        JavaFileAssert.assertThat(files.get("Type.java")).fileContains("Type implements java.io.Serializable {");
    }

    @Test
    public void testSerializableModelAddsSerializableToInnerEnums_issue23082() {
        Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/issue_23082.yaml",
                JavaClientCodegen.OKHTTP_GSON,
                Map.of(SERIALIZABLE_MODEL, true));

        JavaFileAssert.assertThat(files.get("ExampleWithInnerEnums.java")).fileContains(
                "class ExampleWithInnerEnums implements Serializable {",
                "enum ExampleInnerEnum implements Serializable {",
                "enum NestedExamplesEnum implements Serializable {");
    }

    @Test
    public void testSerializableModelTraversesEveryNestedPropertyLocation_issue23082() {
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.additionalProperties().put(SERIALIZABLE_MODEL, true);
        codegen.processOpts();

        CodegenModel model = new CodegenModel();
        CodegenProperty container = new CodegenProperty();
        // components.schemas.Model.properties.container
        model.vars.add(container);

        CodegenProperty directEnum = newEnumProperty();
        // properties.directEnum
        container.vars.add(directEnum);

        CodegenProperty arrayEnum = newEnumProperty();
        CodegenProperty nestedArray = new CodegenProperty();
        // type: array
        // items:
        //   type: array
        //   items: { type: string, enum: [...] }
        nestedArray.setItems(arrayEnum);
        container.setItems(nestedArray);

        CodegenProperty additionalPropertiesEnum = newEnumProperty();
        // additionalProperties: { type: string, enum: [...] }
        container.setAdditionalProperties(additionalPropertiesEnum);

        CodegenProperty containsEnum = newEnumProperty();
        // contains: { type: string, enum: [...] } (OpenAPI 3.1)
        container.setContains(containsEnum);

        CodegenProperty requiredPropertyEnum = newEnumProperty();
        // required: [requiredProperty]
        // properties.requiredProperty: { type: string, enum: [...] }
        container.setRequiredVarsMap(Map.of("requiredProperty", requiredPropertyEnum));

        CodegenProperty allOfEnum = newEnumProperty();
        CodegenProperty oneOfEnum = newEnumProperty();
        CodegenProperty anyOfEnum = newEnumProperty();
        CodegenProperty notEnum = newEnumProperty();
        // allOf: [{ type: string, enum: [...] }]
        // oneOf: [{ type: string, enum: [...] }]
        // anyOf: [{ type: string, enum: [...] }]
        // not: { type: string, enum: [...] }
        container.setComposedSchemas(new CodegenComposedSchemas(
                List.of(allOfEnum), List.of(oneOfEnum), List.of(anyOfEnum), notEnum));

        // Exercise model-level schema locations as well as property-level locations.
        CodegenProperty modelItemsEnum = newEnumProperty();
        // components.schemas.Model: { type: array, items: { type: string, enum: [...] } }
        model.setItems(modelItemsEnum);
        CodegenProperty modelAdditionalPropertiesEnum = newEnumProperty();
        // components.schemas.Model: { type: object, additionalProperties: { type: string, enum: [...] } }
        model.setAdditionalProperties(modelAdditionalPropertiesEnum);
        CodegenProperty modelContainsEnum = newEnumProperty();
        // components.schemas.Model: { type: array, contains: { type: string, enum: [...] } }
        model.setContains(modelContainsEnum);

        // A malformed or mutually recursive graph must not cause unbounded traversal.
        container.vars.add(container);

        ModelMap modelMap = new ModelMap();
        modelMap.setModel(model);
        ModelsMap modelsMap = new ModelsMap();
        modelsMap.setModels(List.of(modelMap));
        modelsMap.setImports(new ArrayList<>());

        codegen.postProcessModels(modelsMap);

        List<CodegenProperty> nestedEnums = List.of(
                directEnum,
                arrayEnum,
                additionalPropertiesEnum,
                containsEnum,
                requiredPropertyEnum,
                allOfEnum,
                oneOfEnum,
                anyOfEnum,
                notEnum,
                modelItemsEnum,
                modelAdditionalPropertiesEnum,
                modelContainsEnum);
        for (CodegenProperty nestedEnum : nestedEnums) {
            assertThat(nestedEnum.getVendorExtensions())
                    .containsEntry(X_IMPLEMENTS, List.of("Serializable"));
        }
    }

    private static CodegenProperty newEnumProperty() {
        CodegenProperty property = new CodegenProperty();
        property.isEnum = true;
        return property;
    }

    /**
     * This checks bug issue-20718
     * A situation when schemaMapping is used and oneOf also is used with one of the schema-mapped dataTypes and the dataType
     * contains a package definition
     * The dataType needs to be sanitized to generate compileable code
     */
    @Test
    public void testClassesAreValidJavaJersey2() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JERSEY2)
                .setSchemaMappings(Map.of(
                        "A", "some.pkg.A",
                        "B", "some.pkg.B"))
                .setInputSpec("src/test/resources/bugs/issue_20718-dataType_with_schema_mapping.yml")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        File oneOfFile = files.get("ResultObjectOneOf.java");
        assertNotNull(oneOfFile);

        JavaFileAssert.assertThat(oneOfFile).fileContains(
                "public some.pkg.A getsomepkgA() throws ClassCastException {",
                "public some.pkg.B getsomepkgB() throws ClassCastException {"
        );
        File anyOfFile = files.get("ResultObjectAnyOf.java");
        assertNotNull(anyOfFile);

        JavaFileAssert.assertThat(anyOfFile).fileContains(
                "public some.pkg.A getsomepkgA() throws ClassCastException {",
                "public some.pkg.B getsomepkgB() throws ClassCastException {"
        );
    }

    /**
     * This checks bug issue-20718
     * A situation when schemaMapping is used and oneOf also is used with one of the schema-mapped dataTypes and the dataType
     * contains a package definition
     * The dataType needs to be sanitized to generate compileable code
     */
    @Test
    public void testClassesAreValidJavaJersey3() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JERSEY3)
                .setSchemaMappings(Map.of(
                        "A", "some.pkg.A",
                        "B", "some.pkg.B"))
                .setInputSpec("src/test/resources/bugs/issue_20718-dataType_with_schema_mapping.yml")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        File oneOfFile = files.get("ResultObjectOneOf.java");
        assertNotNull(oneOfFile);

        JavaFileAssert.assertThat(oneOfFile).fileContains(
                "public some.pkg.A getsomepkgA() throws ClassCastException {",
                "public some.pkg.B getsomepkgB() throws ClassCastException {"
        );
        File anyOfFile = files.get("ResultObjectAnyOf.java");
        assertNotNull(anyOfFile);

        JavaFileAssert.assertThat(anyOfFile).fileContains(
                "public some.pkg.A getsomepkgA() throws ClassCastException {",
                "public some.pkg.B getsomepkgB() throws ClassCastException {"
        );
    }

    /**
     * This checks bug issue-20718
     * A situation when schemaMapping is used and oneOf also is used with one of the schema-mapped dataTypes and the dataType
     * contains a package definition
     * The dataType needs to be sanitized to generate compileable code
     */
    @Test
    public void testClassesAreValidJavaOkHttpGson() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(OKHTTP_GSON)
                .setSchemaMappings(Map.of(
                        "A", "some.pkg.A",
                        "B", "some.pkg.B"))
                .setInputSpec("src/test/resources/bugs/issue_20718-dataType_with_schema_mapping.yml")
                .setOutputDir(output.toString().replace("\\", "/"));

        Map<String, File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate().stream()
                .collect(Collectors.toMap(File::getName, Function.identity()));

        File oneOfFile = files.get("ResultObjectOneOf.java");
        assertNotNull(oneOfFile);

        JavaFileAssert.assertThat(oneOfFile).fileContains(
                "final TypeAdapter<some.pkg.A> adaptersomepkgA = gson.getDelegateAdapter(this, TypeToken.get(some.pkg.A.class));",
                "final TypeAdapter<some.pkg.B> adaptersomepkgB = gson.getDelegateAdapter(this, TypeToken.get(some.pkg.B.class));",
                "public some.pkg.A getsomepkgA() throws ClassCastException {",
                "public some.pkg.B getsomepkgB() throws ClassCastException {"
        );

        File anyOfFile = files.get("ResultObjectAnyOf.java");
        assertNotNull(anyOfFile);

        JavaFileAssert.assertThat(anyOfFile).fileContains(
                "final TypeAdapter<some.pkg.A> adaptersomepkgA = gson.getDelegateAdapter(this, TypeToken.get(some.pkg.A.class));",
                "final TypeAdapter<some.pkg.B> adaptersomepkgB = gson.getDelegateAdapter(this, TypeToken.get(some.pkg.B.class));",
                "public some.pkg.A getsomepkgA() throws ClassCastException {",
                "public some.pkg.B getsomepkgB() throws ClassCastException {"
        );
    }

    @Test
    public void testRequiredAndNullableAreBothTrue() throws IOException {
        File output = Files.createTempDirectory("test").toFile();
        output.deleteOnExit();

        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName("java")
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .setInputSpec("src/test/resources/bugs/issue_18516.yaml")
                .setOutputDir(output.getAbsolutePath().replace("\\", "/"));


        DefaultGenerator generator = new DefaultGenerator();
        List<File> files = generator.opts(configurator.toClientOptInput()).generate();
        files.forEach(File::deleteOnExit);

        validateJavaSourceFiles(files);

        Path modelFile = Paths.get(output + "/src/main/java/org/openapitools/client/model/SomeObject.java");
        TestUtils.assertFileContains(
                modelFile,
                "} else if (!jsonObj.get(\"ids\").isJsonArray()  && !jsonObj.get(\"ids\").isJsonNull()) {",
                "if (jsonObj.get(\"users\") != null && !jsonObj.get(\"users\").isJsonNull()) {",
                "if (!jsonObj.get(\"users\").isJsonArray()) {",
                "if (jsonObj.get(\"user\") != null && !jsonObj.get(\"user\").isJsonNull()) {",
                "if (jsonObj.get(\"role\") != null && !jsonObj.get(\"role\").isJsonNull()) {",
                "if (jsonObj.get(\"custom\") != null && !jsonObj.get(\"custom\").isJsonNull()) {");
    }

    @Test(description = "Issue #21051")
    public void givenComplexObjectHasDefaultValueWhenGenerateThenDefaultAssignmentsAreValid() throws Exception {
        File output = Files.createTempDirectory("test").toFile().getCanonicalFile();
        output.deleteOnExit();

        Map<String, Object> properties = new HashMap<>();
        properties.put(APIS, false);
        properties.put(API_DOCS, false);
        properties.put(API_TESTS, false);
        properties.put(MODEL_DOCS, false);
        properties.put(MODEL_TESTS, false);

        Generator generator = new DefaultGenerator();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setInputSpec("src/test/resources/3_1/issue_21051.yaml")
                .setGeneratorName(JAVA_GENERATOR)
                .setAdditionalProperties(properties)
                .setOutputDir(output.getAbsolutePath());
        ClientOptInput clientOptInput = configurator.toClientOptInput();
        generator.opts(clientOptInput)
                .generate();
        System.out.println("Generator Settings: " + clientOptInput.getGeneratorSettings());
        String outputPath = output.getAbsolutePath() + "/src/main/java/org/openapitools";
        File testModel = new File(outputPath, "/client/model/TestCase.java");
        String fileContent = Files.readString(testModel.toPath());

        System.out.println(fileContent);
        TestUtils.assertValidJavaSourceCode(fileContent);
        CompilationUnit compilationUnit = StaticJavaParser.parse(testModel);
        Map<String, FieldDeclaration> defaultFields = compilationUnit.getType(0).getFields().stream()
                .collect(Collectors.toMap((f) -> f.getVariable(0).getName().asString(), (f) -> f));
        //chain method calls for object initialization
        class MethodCallVisitor extends VoidVisitorAdapter<Void> {
            Map<String, Expression> expressionMap = new HashMap<>();

            @Override
            public void visit(MethodCallExpr n, Void arg) {
                expressionMap.put(n.getNameAsString(), n.getArgument(0));
                if (n.getScope().isPresent()) {
                    n.getScope().get().accept(this, arg);
                }
            }

        }
        MethodCallVisitor visitor = new MethodCallVisitor();
        defaultFields.get("testComplexInlineObject").getVariable(0).getInitializer().get().asMethodCallExpr()
                .accept(visitor, null);
        Map<String, Expression> expressionMap = visitor.expressionMap;
        assertTrue(expressionMap.get("foo").isStringLiteralExpr());
        assertTrue(expressionMap.get("fooInt").isIntegerLiteralExpr());
        assertTrue(expressionMap.get("fooLong").isLongLiteralExpr());
        assertTrue(expressionMap.get("fooBool").isBooleanLiteralExpr());
        assertTrue(expressionMap.get("fooFloat").isDoubleLiteralExpr());
        assertTrue(expressionMap.get("fooDouble").isDoubleLiteralExpr());
        assertTrue(expressionMap.containsKey("_void"));

        assertFalse(expressionMap.containsKey("nonExistentDefault"));
        assertFalse(expressionMap.containsKey("nonDefaultedProperty"));

        assertTrue(defaultFields.get("testEmptyInlineObject").getVariable(0).getInitializer().get().isObjectCreationExpr());
        assertTrue(defaultFields.get("testNullableEmptyInlineObject").getVariable(0).getInitializer().get().isObjectCreationExpr());
        assertTrue(defaultFields.get("testNullableComplexInlineObject").getVariable(0).getInitializer().get().isMethodCallExpr());
        assertTrue(defaultFields.get("testEmptyReference").getVariable(0).getInitializer().get().isObjectCreationExpr());
        assertTrue(defaultFields.get("testComplexReference").getVariable(0).getInitializer().get().isMethodCallExpr());
        assertTrue(defaultFields.get("testNullableEmptyReference").getVariable(0).getInitializer().get().isObjectCreationExpr());
        assertTrue(defaultFields.get("testNullableComplexReference").getVariable(0).getInitializer().get().isMethodCallExpr());
    }

    @Test
    public void testNativeClientWithUseSingleRequestParameter() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(NATIVE)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.API_PACKAGE, "xyz.abcdef.api",
                        CodegenConstants.USE_SINGLE_REQUEST_PARAMETER, "true"
                ))
                .setInputSpec("src/test/resources/3_1/java/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"),
                "public static final class APIDeletePetRequest {",
                "private APIDeletePetRequest(Builder builder) {",
                "public Builder petId(@javax.annotation.Nonnull Long petId) {",
                "public Builder apiKey(@javax.annotation.Nullable String apiKey) {",
                "Long petId()",
                "String apiKey()",
                "public void deletePet(APIDeletePetRequest apiRequest) throws ApiException {",
                "Pet getPetById(@javax.annotation.Nonnull Long petId) throws ApiException",
                "public ApiResponse<Void> deletePetWithHttpInfo(APIDeletePetRequest apiRequest) throws ApiException {",
                "public void deletePet(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws ApiException {",
                "public ApiResponse<Void> deletePetWithHttpInfo(@javax.annotation.Nonnull Long petId, @javax.annotation.Nullable String apiKey) throws ApiException {"
        );
        TestUtils.assertFileNotContains(output.resolve("src/main/java/xyz/abcdef/api/PetApi.java"),
                "public record DeletePetRequest(Long petId, String apiKey){}");
    }

    @Test(dataProvider = "librariesNotSupportingJackson")
    public void givenOneOfUsesInterfacesAndLibraryNotJacksonWhenGenerateThenOneOfInterfaceDoesNotHaveJacksonImports(Library library) throws Exception {
        File output = Files.createTempDirectory("test").toFile().getCanonicalFile();
        output.deleteOnExit();

        Map<String, Object> properties = new HashMap<>();
        properties.put(USE_ONE_OF_INTERFACES, true);

        Generator generator = new DefaultGenerator();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setInputSpec("src/test/resources/3_0/oneOf.yaml")
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library.value)
                .setAdditionalProperties(properties)
                .setOutputDir(output.getAbsolutePath());
        ClientOptInput clientOptInput = configurator.toClientOptInput();
        generator.opts(clientOptInput)
                .generate();
        String outputPath = output.getAbsolutePath() + "/src/main/java/org/openapitools";
        File testModel = new File(outputPath, "/client/model/Fruit.java");
        String fileContent = Files.readString(testModel.toPath());
        TestUtils.assertValidJavaSourceCode(fileContent);
        TestUtils.assertFileNotContains(testModel.toPath(), "com.fasterxml.jackson");
    }

    @Test
    public void oneOfInterfaceMicroprofileJackson() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(MICROPROFILE)
                .setAdditionalProperties(Map.of(
                        USE_ONE_OF_INTERFACES, "true",
                        CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON
                ))
                .setInputSpec("src/test/resources/3_0/java/oneof_interface_petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        final Path model = output.resolve("src/main/java/org/openapitools/client/model");
        // oneOf schema rendered as an interface (not a pojo); the discriminator getter resolves to the enum
        assertFileContains(model.resolve("PetRequest.java"), "public interface PetRequest {");
        assertFileContains(model.resolve("PetRequest.java"), "public PetType getPetType();");
        // children implement the interface
        assertFileContains(model.resolve("CatRequest.java"), "implements PetRequest");
        assertFileContains(model.resolve("DogRequest.java"), "implements PetRequest");
        // not sealed (useSealedOneOfInterfaces not set)
        assertFileNotContains(model.resolve("PetRequest.java"), "sealed interface");
        assertFileNotContains(model.resolve("CatRequest.java"), "public final class");
    }

    @Test
    public void sealedOneOfInterfaceMicroprofileJackson() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(MICROPROFILE)
                .setAdditionalProperties(Map.of(
                        USE_ONE_OF_INTERFACES, "true",
                        USE_SEALED_ONE_OF_INTERFACES, "true",
                        CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON,
                        JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0"
                ))
                .setInputSpec("src/test/resources/3_0/java/oneof_interface_petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        final Path model = output.resolve("src/main/java/org/openapitools/client/model");
        assertFileContains(model.resolve("PetRequest.java"), "public sealed interface PetRequest permits CatRequest, DogRequest {");
        assertFileContains(model.resolve("CatRequest.java"), "public final class CatRequest");
        assertFileContains(model.resolve("CatRequest.java"), "implements PetRequest");
        assertFileContains(model.resolve("DogRequest.java"), "public final class DogRequest");
        // sealed requires Java 17 in the generated pom
        assertFileContains(output.resolve("pom.xml"), "<java.version>17</java.version>");
        assertFileNotContains(output.resolve("pom.xml"), "<java.version>11</java.version>");
    }

    @DataProvider(name = "sealedInterfaceScenarios")
    public static Object[][] sealedInterfaceScenarios() {
        return new Object[][]{
                {"oneof_polymorphism_and_inheritance.yaml", Map.of(
                        "Foo.java", "public final class Foo extends Entity implements FooRefOrValue",
                        "FooRef.java", "public final class FooRef extends EntityRef implements FooRefOrValue",
                        "FooRefOrValue.java", "public sealed interface FooRefOrValue permits Foo, FooRef {")},
                {"oneOf_additionalProperties.yaml", Map.of(
                        "SchemaA.java", "public final class SchemaA implements PostRequest  {",
                        "PostRequest.java", "public sealed interface PostRequest permits SchemaA {")},
                {"oneOf_array.yaml", Map.of(
                        "MyExampleGet200Response.java", "public sealed interface MyExampleGet200Response",
                        "OneOf1.java", "public final class OneOf1 implements MyExampleGet200Response  {")},
                {"oneOf_duplicateArray.yaml", Map.of(
                        "Example.java", "public interface Example  {")},
                {"oneOf_nonPrimitive.yaml", Map.of(
                        "Example.java", "public interface Example  {")},
                {"oneOf_primitive.yaml", Map.of(
                        "Child.java", "public final class Child implements Example  {",
                        "Example.java", "public sealed interface Example permits Child {")},
                {"oneOf_primitiveAndArray.yaml", Map.of(
                        "Example.java", "public interface Example  {")},
                {"oneOf_reuseRef.yaml", Map.of(
                        "Fruit.java", "public sealed interface Fruit permits Apple, Banana {",
                        "Banana.java", "public final class Banana implements Fruit  {",
                        "Apple.java", "public final class Apple implements Fruit  {")},
                {"oneOf_twoPrimitives.yaml", Map.of(
                        "MyExamplePostRequest.java", "public interface MyExamplePostRequest  {")},
                {"oneOfArrayMapImport.yaml", Map.of(
                        "Fruit.java", "public interface Fruit  {",
                        "Grape.java", "public class Grape  {",
                        "Apple.java", "public class Apple  {")},
                {"oneOfDiscriminator.yaml", Map.of(
                        "FruitAllOfDisc.java", "public sealed interface FruitAllOfDisc permits AppleAllOfDisc, BananaAllOfDisc {",
                        "AppleAllOfDisc.java", "public final class AppleAllOfDisc implements FruitAllOfDisc  {",
                        "BananaAllOfDisc.java", "public final class BananaAllOfDisc implements FruitAllOfDisc  {",
                        "FruitReqDisc.java", "public sealed interface FruitReqDisc permits AppleReqDisc, BananaReqDisc {",
                        "AppleReqDisc.java", "public final class AppleReqDisc implements FruitReqDisc  {",
                        "BananaReqDisc.java", "public final class BananaReqDisc implements FruitReqDisc  {")}
        };
    }

    @Test(dataProvider = "sealedInterfaceScenarios")
    public void sealedInterfaceScenariosRestClient(String apiFile, Map<String, String> definitions) {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(RESTCLIENT)
                .setAdditionalProperties(Map.of(
                        USE_ONE_OF_INTERFACES, "true",
                        USE_SEALED_ONE_OF_INTERFACES, "true"
                ))
                .setInputSpec("src/test/resources/3_0/" + apiFile)
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        definitions.forEach((file, check) ->
                assertFileContains(output.resolve("src/main/java/org/openapitools/client/model/" + file), check));
    }

    @Test(dataProvider = "sealedInterfaceScenarios")
    public void sealedInterfaceScenariosWebClient(String apiFile, Map<String, String> definitions) {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(WEBCLIENT)
                .setAdditionalProperties(Map.of(
                        USE_ONE_OF_INTERFACES, "true",
                        USE_SEALED_ONE_OF_INTERFACES, "true"
                ))
                .setInputSpec("src/test/resources/3_0/" + apiFile)
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        definitions.forEach((file, check) ->
                assertFileContains(output.resolve("src/main/java/org/openapitools/client/model/" + file), check));
        assertFileContains(output.resolve("pom.xml"), "<source>17</source>");
        assertFileNotContains(output.resolve("pom.xml"), "<source>1.8</source>");
    }

    @Test(dataProvider = "springClients")
    public void queryParameterJsonSerialization(String library) {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .setInputSpec("src/test/resources/3_0/echo_api.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/api/QueryApi.java"),
                "localVarQueryParams.putAll(apiClient.parameterToMultiValueMapJson(null, \"json_serialized_object_ref_string_query\", jsonSerializedObjectRefStringQuery));"
        );
        assertFileContains(
                output.resolve("src/main/java/org/openapitools/client/api/QueryApi.java"),
                "localVarQueryParams.putAll(apiClient.parameterToMultiValueMapJson(ApiClient.CollectionFormat" +
                        ".valueOf(\"csv\".toUpperCase(Locale.ROOT)), \"json_serialized_object_array_ref_string_query\", jsonSerializedObjectArrayRefStringQuery));"
        );
    }

    @DataProvider(name = "springClients")
    public static Object[] springClients() {
        return new Object[]{RESTCLIENT, WEBCLIENT};
    }

    @DataProvider(name = "recordsLibraries")
    public static Object[] recordsLibraries() {
        return new Object[]{RESTCLIENT, WEBCLIENT, RESTTEMPLATE, NATIVE, JERSEY3, APACHE, JERSEY2};
    }

    @Test(description = "test oneOf (OAS3)")
    public void oneOfTest() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/oneOf.yaml");
        final JavaClientCodegen codegen = new JavaClientCodegen();

        final Schema schema = openAPI.getComponents().getSchemas().get("fruit");
        codegen.setOpenAPI(openAPI);
        CodegenModel fruit = codegen.fromModel("Fruit", schema);

        Set<String> oneOf = new TreeSet<String>();
        oneOf.add("Apple");
        oneOf.add("Banana");
        oneOf.add("Orange");
        Assert.assertEquals(fruit.oneOf, oneOf);

        assertEquals(4, fruit.optionalVars.size());
        assertEquals(4, fruit.vars.size());
    }

    @Test
    public void oneOfWithInnerModelTest() {
        final OpenAPI openAPI = TestUtils.parseFlattenSpec("src/test/resources/3_0/oneOf_innerModel.yaml");
        final JavaClientCodegen codegen = new JavaClientCodegen();

        final Schema schema = openAPI.getComponents().getSchemas().get("RandomAnimalsResponse_animals_inner");
        codegen.setOpenAPI(openAPI);
        CodegenModel randomAnimalsResponseInner = codegen.fromModel("RandomAnimalsResponse_animals_inner", schema);

        Set<String> oneOf = new TreeSet<>();
        oneOf.add("Mouse");
        oneOf.add("Cat");
        oneOf.add("Dog");
        assertEquals(oneOf, randomAnimalsResponseInner.oneOf);
        assertEquals(4, randomAnimalsResponseInner.vars.size());
        // make sure that RandomAnimalsResponseInner has the property species
        boolean speciesSeen = false;
        for (CodegenProperty cp : randomAnimalsResponseInner.vars) {
            if ("species".equals(cp.name)) {
                speciesSeen = true;
                break;
            }
        }
        assertTrue(speciesSeen);
    }

    @Test(dataProvider = "supportedLibraries")
    public void testAllOfClassWithAnnotations(Library library) {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/allOf-with-annotations.yaml",
                library.value,
                Map.of(),
                configurator -> configurator
                        .addGlobalProperty(MODELS, "Animal,Bird,Cat,Dog,Fish")
                        .addGlobalProperty(MODEL_TESTS, "false")
                        .addGlobalProperty(MODEL_DOCS, "false"));
        JavaFileAssert.assertThat(files.get("Cat.java"))
                .isNormalClass()
                .assertTypeAnnotations().containsWithName("SuppressWarnings");
        JavaFileAssert.assertThat(files.get("Dog.java"))
                .isNormalClass()
                .assertTypeAnnotations()
                .containsWithName("SuppressWarnings")
                .containsWithName("Deprecated");
        JavaFileAssert.assertThat(files.get("Bird.java"))
                .isNormalClass()
                .assertTypeAnnotations()
                .containsWithName("SuppressWarnings")
                .containsWithName("Deprecated");
        JavaFileAssert.assertThat(files.get("Fish.java"))
                .isNormalClass()
                .assertTypeAnnotations().containsWithName("Deprecated");
    }

    @Test
    public void testWebClientDeprecatedOperation() {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/petstore.yaml", WEBCLIENT);
        JavaFileAssert.assertThat(files.get("PetApi.java"))
                .assertMethod("findPetsByTags").hasAnnotation("Deprecated").commentContainsLines("@deprecated")
                .toFileAssert()
                .assertMethod("findPetsByTagsWithHttpInfo").hasAnnotation("Deprecated").commentContainsLines("@deprecated")
                .toFileAssert()
                .assertMethod("findPetsByTagsWithResponseSpec").hasAnnotation("Deprecated").commentContainsLines("@deprecated")
                .toFileAssert()
                .assertMethod("findPetsByStatus").doesNotHaveAnnotation("Deprecated")
                .toFileAssert()
                .assertMethod("findPetsByStatusWithHttpInfo").doesNotHaveAnnotation("Deprecated")
                .toFileAssert()
                .assertMethod("findPetsByStatusWithResponseSpec").doesNotHaveAnnotation("Deprecated");
    }

    @DataProvider
    public static Object[] springBasedClients() {
        return new Object[]{RESTTEMPLATE, RESTCLIENT, WEBCLIENT};
    }

    @Test(dataProvider = "springBasedClients")
    public void shouldNotNullCheckRequiredParametersTwice(String library) {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing.yaml", library);
        final Path fakeApi = files.get("FakeApi.java").toPath();

        // required parameters are already validated to be non-null, so they are added unconditionally
        assertFileContains(fakeApi,
                "Params.add(\"required_boolean_group\", apiClient.parameterToString(requiredBooleanGroup));",
                "Params.add(\"number\", number);");
        assertFileNotContains(fakeApi, "if (requiredBooleanGroup != null)", "if (number != null)");
        // optional parameters are null-checked, with braces
        assertFileContains(fakeApi,
                "if (booleanGroup != null) {",
                "if (integer != null) {");
        // the request body is passed to invokeAPI directly
        assertFileNotContains(fakeApi, "postBody", "PostBody");
    }

    @Test(dataProvider = "springBasedClients")
    public void shouldUseDiamondOperatorWhereSupported(String library) {
        for (boolean useJakartaEe : new boolean[]{false, true}) {
            final Map<String, File> files = generateFromContract("src/test/resources/3_0/petstore.yaml", library,
                    Map.of(JavaClientCodegen.USE_JAKARTA_EE, useJakartaEe));
            final Path petApi = files.get("PetApi.java").toPath();

            assertFileContains(petApi, "new LinkedMultiValueMap<>()");
            assertFileNotContains(petApi, "new LinkedMultiValueMap<String", "new HashMap<String");
            // the diamond operator is only supported for anonymous classes since Java 9
            final boolean targetsJava17 = RESTCLIENT.equals(library) || useJakartaEe;
            if (targetsJava17) {
                assertFileContains(petApi, "new ParameterizedTypeReference<>() {}");
            } else {
                assertFileContains(petApi, "new ParameterizedTypeReference<Pet>() {}");
                assertFileNotContains(petApi, "new ParameterizedTypeReference<>() {}");
            }
        }
    }

    @Test
    public void testOneOfClassWithAnnotation() {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/oneOf-with-annotations.yaml", RESTCLIENT);
        JavaFileAssert.assertThat(files.get("Fruit.java"))
                .isNormalClass()
                .assertTypeAnnotations().containsWithName("SuppressWarnings");
    }

    @Test
    public void testOneOfInterfaceWithAnnotation() {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/oneOf-with-annotations.yaml", RESTCLIENT,
                Map.of(USE_ONE_OF_INTERFACES, "true"));
        JavaFileAssert.assertThat(files.get("Fruit.java"))
                .isInterface()
                .assertTypeAnnotations().containsWithName("SuppressWarnings");
    }

    @Test
    public void disableDiscriminatorJsonIgnorePropertiesIsTrueThenJsonIgnorePropertiesShouldBeNotAdded() {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/issue12777.yaml", RESTCLIENT,
                Map.of(DISABLE_DISCRIMINATOR_JSON_IGNORE_PROPERTIES, "true", BeanValidationFeatures.USE_BEANVALIDATION, "true"));
        JavaFileAssert.assertThat(files.get("BaseConfiguration.java"))
                .assertTypeAnnotations().doesNotContainWithName("JsonIgnoreProperties");
        JavaFileAssert.assertThat(files.get("BaseConfiguration.java"))
                .assertMethod("getType").hasAnnotation("NotNull");
    }

    @Test
    public void disableDiscriminatorJsonIgnorePropertiesIsFalseThenJsonIgnorePropertiesShouldBeAdded() {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/issue12777.yaml", RESTCLIENT,
                Map.of(DISABLE_DISCRIMINATOR_JSON_IGNORE_PROPERTIES, "false", BeanValidationFeatures.USE_BEANVALIDATION, "true"));
        JavaFileAssert.assertThat(files.get("BaseConfiguration.java"))
                .assertTypeAnnotations().containsWithName("JsonIgnoreProperties");
        JavaFileAssert.assertThat(files.get("BaseConfiguration.java"))
                .assertMethod("getType").doesNotHaveAnnotation("NotNull");
    }

    @Test
    public void testOneOfInterfaceWithEnumDiscriminatorHavingCustomDescription3_1() {
        final Map<String, File> files = generateFromContract("src/test/resources/3_1/oneof_polymorphism_and_inheritance.yaml", WEBCLIENT,
                Map.of(USE_ONE_OF_INTERFACES, "true"));
        JavaFileAssert.assertThat(files.get("Fruit.java"))
                .isInterface()
                .fileContains("public FruitType getFruitType()");
    }

    /**
     * Regression: without a user-provided template dir, feign-hc5 should still resolve
     * built-in templates from the "feign" folder (same behaviour as before the fix).
     */
    @Test
    public void testFeignHc5TemplateDirDefaultsToFeign() {
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setLibrary(FEIGN_HC5);
        codegen.processOpts();

        assertEquals(codegen.templateDir(), FEIGN,
                "feign-hc5 without a custom templateDir should use the 'feign' built-in template directory");
    }

    /**
     * Bug fix: a user-provided templateDir must not be overwritten when library=feign-hc5.
     * Previously setTemplateDir(FEIGN) was called unconditionally and silently replaced the
     * user's path.
     */
    @Test
    public void testFeignHc5CustomTemplateDirIsPreserved() {
        final String customTemplateDir = "/custom/templates";
        final JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setLibrary(FEIGN_HC5);
        codegen.additionalProperties().put(CodegenConstants.TEMPLATE_DIR, customTemplateDir);
        codegen.processOpts();

        assertEquals(codegen.templateDir(), customTemplateDir,
                "feign-hc5 must preserve a user-provided templateDir and not overwrite it with 'feign'");
    }

    @Test(description = "Regression test for multipart/form-data list handling in restclient ApiClient to avoid IndexOutOfBoundsException on empty lists")
    public void testRestClientMultipartFormParamsGuardAgainstEmptyLists() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTCLIENT)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/form-multipart-binary-array.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);

        assertFileContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "if (v instanceof java.util.ArrayList && !v.isEmpty()) {",
                "first.getClass().isEnum()"
        );

        TestUtils.assertFileNotContains(
                output.resolve("src/main/java/xyz/abcdef/ApiClient.java"),
                "if (v instanceof java.util.ArrayList) {",
                "o.getClass().getEnumConstants() != null"
        );
    }

    @DataProvider(name = "jspecifyLibraries")
    public Object[][] jspecifyLibraries() {
        return new Object[][]{
                {"restclient", 3, true},
                {"restclient", 4, false},
                {"webclient", 3, true},
                {"webclient", 4, false},
                {"resttemplate", 3, true},
                {"resttemplate", 4, true},
                {"native", 3, true}
        };
    }

    @DataProvider(name = "jspecifyAdditionalPropertiesLibraries")
    public Object[][] jspecifyAdditionalPropertiesLibraries() {
        return new Object[][]{{RESTCLIENT}, {WEBCLIENT}, {RESTTEMPLATE}, {NATIVE}, {MICROPROFILE}};
    }

    @Test(dataProvider = "jspecifyAdditionalPropertiesLibraries")
    public void testJspecifyNullableAdditionalPropertiesAndObjectParameters(String library) {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/jspecify-additional-properties.yaml", library,
                Map.of(USE_JSPECIFY, true,
                        CodegenConstants.SERIALIZATION_LIBRARY, "jackson",
                        ANNOTATION_LIBRARY, "none"),
                codegenConfigurator -> codegenConfigurator.addTypeMapping("DateTime", "java.time.Instant"));

        JavaFileAssert.assertThat(files.get("Extensible.java"))
                .fileContains(
                        "import org.jspecify.annotations.Nullable;",
                        "private @Nullable Map<String, String> additionalProperties;",
                        "public @Nullable Map<String, String> getAdditionalProperties()",
                        "public @Nullable String getAdditionalProperty(String key)",
                        "public boolean equals(@Nullable Object o)",
                        "String toIndentedString(@Nullable Object o)");
        // a qualified type takes the annotation on its simple name
        JavaFileAssert.assertThat(files.get("ExtensibleWithTimestamps.java"))
                .fileContains("public java.time.@Nullable Instant getAdditionalProperty(String key)");
    }

    @Test(dataProvider = "jspecifyAdditionalPropertiesLibraries")
    public void testNullableAdditionalPropertiesOnlyWithJspecify(String library) {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/jspecify-additional-properties.yaml", library,
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, "jackson",
                        ANNOTATION_LIBRARY, "none"));

        JavaFileAssert.assertThat(files.get("Extensible.java"))
                .fileContains(
                        "private Map<String, String> additionalProperties;",
                        "public Map<String, String> getAdditionalProperties()",
                        "public String getAdditionalProperty(String key)",
                        "public boolean equals(Object o)",
                        "String toIndentedString(Object o)");
    }

    @Test(dataProvider = "jspecifyLibraries")
    public void testJspecify(String library, int springBootVersion, boolean hasJspecifyDependency) throws IOException {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/jspecify.yaml", library,
                Map.of(USE_JSPECIFY, true,
                        "containerDefaultToNull", true,
                        USE_SPRING_BOOT4, springBootVersion == 4,
                        JavaClientCodegen.OPENAPI_NULLABLE, false,
                        GENERATE_CONSTRUCTOR_WITH_ALL_ARGS, true,
                        GENERATE_BUILDERS, true,
                        USE_ABSTRACTION_FOR_FILES, true,
                        ANNOTATION_LIBRARY, "swagger2"
                        ),
                codegenConfigurator ->
                        codegenConfigurator
                                .setValidateSpec(false)
                                .addTypeMapping("OffsetDateTime", "java.time.Instant")
                                .addTypeMapping("BigDecimal", "java.math.BigDecimal"));

        if (hasJspecifyDependency) {
            assertThat(files.get("build.gradle")).content()
                    .contains("implementation \"org.jspecify:jspecify:1.0.0\"")
                    .doesNotContain("findbugs");
            assertThat(files.get("pom.xml")).content()
                    .contains(
                            "<groupId>org.jspecify</groupId>",
                            "<artifactId>jspecify</artifactId>",
                            "<version>1.0.0</version>")
                    .doesNotContain("findbugs");
        } else {
            assertThat(files.get("build.gradle")).content()
                    .doesNotContain("org.jspecify");
            assertThat(files.get("pom.xml")).content()
                    .doesNotContain("org.jspecify");
        }
        JavaFileAssert.assertThat(files.get("Foo.java"))
                .fileContains(
                        "import org.jspecify.annotations.Nullable;",
                        "private java.time.@Nullable Instant dt;",
                        "setDt(java.time.@Nullable Instant dt)",
                        "dt(java.time.@Nullable Instant dt)",
                        "setBinary(@Nullable File binary)",
                        "public @Nullable File getBinary()",
                        "@Nullable List<java.time.Instant> getListOfDt()",
                        "private java.time.@Nullable Instant nullableDt;",
                        "private @Nullable List<java.time.Instant> listOfDt;",
                        "setListOfDt(@Nullable List<java.time.Instant> listOfDt)",
                        "Foo.Builder dt(java.time.@Nullable Instant dt)",
                        "Foo.Builder requiredDt(java.time.Instant requiredDt)",
                        "Foo.Builder nullableNumber(java.math.@Nullable BigDecimal nullableNumber) ");
        if (!NATIVE.equals(library)) { // native library does not generate all arg constructors
            JavaFileAssert.assertThat(files.get("Foo.java"))
                    .fileContains(
                        "public Foo(@JsonProperty(JSON_PROPERTY_DT) java.time.@Nullable Instant dt, @JsonProperty(JSON_PROPERTY_NULLABLE_DT) java.time.@Nullable Instant nullableDt, @JsonProperty(JSON_PROPERTY_BINARY) @Nullable File binary, @JsonProperty(JSON_PROPERTY_NULLABLE_BINARY) @Nullable File nullableBinary, @JsonProperty(JSON_PROPERTY_LIST_OF_DT) @Nullable List<java.time.Instant> listOfDt, @JsonProperty(JSON_PROPERTY_LIST_MIN_INTEMS) @Nullable List<java.time.Instant> listMinIntems, @JsonProperty(JSON_PROPERTY_NULLABLE_LIST_MIN_INTEMS) @Nullable List<java.time.Instant> nullableListMinIntems, @JsonProperty(JSON_PROPERTY_REQUIRED_DT) java.time.Instant requiredDt, @JsonProperty(JSON_PROPERTY_NUMBER) java.math.@Nullable BigDecimal number, @JsonProperty(JSON_PROPERTY_NULLABLE_NUMBER) java.math.@Nullable BigDecimal nullableNumber, @JsonProperty(JSON_PROPERTY_COLOR) @Nullable String color, @JsonProperty(JSON_PROPERTY_REQUIRED_COLOR) String requiredColor, @JsonProperty(JSON_PROPERTY_NULLABLE_COLOR) @Nullable String nullableColor) {");
        }
        JavaFileAssert.assertThat(files.get("RequiredAndNullable.java"))
                .fileContains(
                        "void setStr(@Nullable String str)",
                        "RequiredAndNullable str(@Nullable String str)",
                        "@Schema(requiredMode = Schema.RequiredMode.REQUIRED, description = \"\", nullable = true)");
        JavaFileAssert.assertThat(files.get("FileContent.java"))
                .fileContains(
                        "private @Nullable VirusScanEnum virusScan",
                        "FileContent.Builder virusScan(@Nullable VirusScanEnum virusScan)"
                );
        JavaFileAssert.assertThat(files.get("FooApi.java"))
                .fileContains("fooDtParamGet(java.time.@Nullable Instant dtParam, java.time.@Nullable Instant dtQuery, java.time.@Nullable Instant dtCookie, @Nullable String color)");
        JavaFileAssert.assertThat(files.get("FooApi.java"))
                .fileContains(
                        "import org.jspecify.annotations.Nullable;",
                        "(java.time.@Nullable Instant dtParam, java.time.@Nullable Instant dtQuery, java.time.@Nullable Instant dtCookie, @Nullable String color)"
                );
        JavaFileAssert.assertThat(files.get("api/package-info.java"))
                .fileContains("@org.jspecify.annotations.NullMarked");
        JavaFileAssert.assertThat(files.get("model/package-info.java"))
                .fileContains("@org.jspecify.annotations.NullMarked");
        JavaFileAssert.assertThat(files.get("client/package-info.java"))
                .fileContains("@org.jspecify.annotations.NullMarked");
    }

    @Test(dataProvider = "jspecifyLibraries")
    public void testJspecify_openapiNullable(String library, int springBootVersion, boolean hasJspecifyDependency) throws IOException {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/jspecify.yaml", library,
                Map.of(USE_JSPECIFY, true,
                        "containerDefaultToNull", true,
                        USE_SPRING_BOOT4, springBootVersion == 4,
                        JavaClientCodegen.OPENAPI_NULLABLE, true,
                        GENERATE_CONSTRUCTOR_WITH_ALL_ARGS, true,
                        GENERATE_BUILDERS, true,
                        ANNOTATION_LIBRARY, "swagger2"
                ),
                codegenConfigurator ->
                        codegenConfigurator
                                .setValidateSpec(false)
                                .addTypeMapping("OffsetDateTime", "java.time.Instant")
                                .addTypeMapping("BigDecimal", "java.math.BigDecimal"));

        if (hasJspecifyDependency) {
            assertThat(files.get("build.gradle")).content()
                    .contains("implementation \"org.jspecify:jspecify:1.0.0\"")
                    .doesNotContain("findbugs");
            assertThat(files.get("pom.xml")).content()
                    .contains(
                            "<groupId>org.jspecify</groupId>",
                            "<artifactId>jspecify</artifactId>",
                            "<version>1.0.0</version>")
                    .doesNotContain("findbugs");
        } else {
            assertThat(files.get("build.gradle")).content()
                    .doesNotContain("org.jspecify");
            assertThat(files.get("pom.xml")).content()
                    .doesNotContain("org.jspecify");
        }
        JavaFileAssert.assertThat(files.get("Foo.java"))
                .fileContains(
                        "import org.jspecify.annotations.Nullable;",
                        "private java.time.@Nullable Instant dt;",
                        "setDt(java.time.@Nullable Instant dt)",
                        "Foo dt(java.time.@Nullable Instant dt)",
                        "setBinary(@Nullable File binary)",
                        "public @Nullable File getBinary()",
                        "@Nullable List<java.time.Instant> getListOfDt()",
                        "setListOfDt(@Nullable List<java.time.Instant> listOfDt)",
                        "JsonNullable<java.time.Instant> nullableDt = JsonNullable.<java.time.Instant>undefined()",
                        "private JsonNullable<File> nullableBinary = JsonNullable.<File>undefined();");
        if (!NATIVE.equals(library)) { // native library does not generate all arg constructors
            JavaFileAssert.assertThat(files.get("Foo.java"))
                    .fileContains(
                            "public Foo(@JsonProperty(JSON_PROPERTY_DT) java.time.@Nullable Instant dt, @JsonProperty(JSON_PROPERTY_NULLABLE_DT) java.time.@Nullable Instant nullableDt, @JsonProperty(JSON_PROPERTY_BINARY) @Nullable File binary, @JsonProperty(JSON_PROPERTY_NULLABLE_BINARY) @Nullable File nullableBinary, @JsonProperty(JSON_PROPERTY_LIST_OF_DT) @Nullable List<java.time.Instant> listOfDt, @JsonProperty(JSON_PROPERTY_LIST_MIN_INTEMS) @Nullable List<java.time.Instant> listMinIntems, @JsonProperty(JSON_PROPERTY_NULLABLE_LIST_MIN_INTEMS) @Nullable List<java.time.Instant> nullableListMinIntems, @JsonProperty(JSON_PROPERTY_REQUIRED_DT) java.time.Instant requiredDt, @JsonProperty(JSON_PROPERTY_NUMBER) java.math.@Nullable BigDecimal number, @JsonProperty(JSON_PROPERTY_NULLABLE_NUMBER) java.math.@Nullable BigDecimal nullableNumber, @JsonProperty(JSON_PROPERTY_COLOR) @Nullable String color, @JsonProperty(JSON_PROPERTY_REQUIRED_COLOR) String requiredColor, @JsonProperty(JSON_PROPERTY_NULLABLE_COLOR) @Nullable String nullableColor) {"
                    );
        }
        JavaFileAssert.assertThat(files.get("FooApi.java"))
                .fileContains("fooDtParamGet(java.time.@Nullable Instant dtParam, java.time.@Nullable Instant dtQuery, java.time.@Nullable Instant dtCookie, @Nullable String color)");
        JavaFileAssert.assertThat(files.get("FooApi.java"))
                .fileContains(
                        "import org.jspecify.annotations.Nullable;",
                        "(java.time.@Nullable Instant dtParam, java.time.@Nullable Instant dtQuery, java.time.@Nullable Instant dtCookie, @Nullable String color)"
                );
        JavaFileAssert.assertThat(files.get("api/package-info.java"))
                .fileContains("@org.jspecify.annotations.NullMarked");
        JavaFileAssert.assertThat(files.get("model/package-info.java"))
                .fileContains("@org.jspecify.annotations.NullMarked");
        JavaFileAssert.assertThat(files.get("client/package-info.java"))
                .fileContains("@org.jspecify.annotations.NullMarked");
    }

    @Test
    public void testJspecify_microprofile() throws IOException {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/jspecify.yaml", MICROPROFILE,
                Map.of(USE_JSPECIFY, true,
                        "containerDefaultToNull", true,
                        JavaClientCodegen.OPENAPI_NULLABLE, false,
                        CodegenConstants.SERIALIZATION_LIBRARY, "jackson",
                        ANNOTATION_LIBRARY, "none"
                ),
                codegenConfigurator ->
                        codegenConfigurator
                                .setValidateSpec(false)
                                .addTypeMapping("BigDecimal", "java.math.BigDecimal"));

        // microprofile has no build.gradle, only a pom
        assertThat(files.get("pom.xml")).content()
                .contains(
                        "<groupId>org.jspecify</groupId>",
                        "<artifactId>jspecify</artifactId>",
                        "<version>1.0.0</version>");

        // @Nullable on optional properties, and nothing on required ones. Annotations on a
        // qualified type must be placed type-use style (java.math.@Nullable BigDecimal).
        JavaFileAssert.assertThat(files.get("Foo.java"))
                .fileContains(
                        "import org.jspecify.annotations.Nullable;",
                        "protected @Nullable File binary;",
                        "protected java.math.@Nullable BigDecimal number;",
                        "public java.math.@Nullable BigDecimal getNumber() {",
                        "public void setNumber(java.math.@Nullable BigDecimal number) {",
                        "public Foo number(java.math.@Nullable BigDecimal number) {",
                        "public void setBinary(@Nullable File binary) {")
                .fileDoesNotContain(
                        "@Nullable Date requiredDt",
                        "@Nullable String requiredColor");

        // JAX-RS parameter annotations and @Nullable coexist on operation parameters.
        JavaFileAssert.assertThat(files.get("FooApi.java"))
                .fileContains(
                        "import org.jspecify.annotations.Nullable;",
                        "@PathParam(\"dtParam\") @Nullable Date dtParam",
                        "@QueryParam(\"dtQuery\") @Nullable Date dtQuery");

        // readOnly properties are set through a generated constructor; its parameters are
        // assigned to @Nullable fields, so they must carry the annotation too.
        JavaFileAssert.assertThat(files.get("FileContent.java"))
                .fileContains("@JsonProperty(value = JSON_PROPERTY_SIZE) @Nullable Integer size,");

        // an optional enum-typed property: its getter must be annotated like any other
        JavaFileAssert.assertThat(files.get("FileContent.java"))
                .fileContains(
                        "protected @Nullable VirusScanEnum virusScan;",
                        "public @Nullable VirusScanEnum getVirusScan() {");

        // optional file form parameters. Their type is a literal in the template rather than a
        // {{>nullableDataType}} call, so it must still be routed through the jSpecifyDatatype
        // lambda, or the annotation stashed by nullable_var_annotations is silently dropped.
        JavaFileAssert.assertThat(files.get("UploadApi.java"))
                .fileContains(
                        "@FormParam(\"file\") @Nullable File _fileDetail",
                        "@FormParam(\"file\") @Nullable List<File> _fileDetail");

        JavaFileAssert.assertThat(files.get("api/package-info.java"))
                .fileContains("@org.jspecify.annotations.NullMarked");
        JavaFileAssert.assertThat(files.get("model/package-info.java"))
                .fileContains("@org.jspecify.annotations.NullMarked");
        JavaFileAssert.assertThat(files.get("client/package-info.java"))
                .fileContains("@org.jspecify.annotations.NullMarked");
    }

    /**
     * The withXml enum getter is a separate template branch that returns null explicitly
     * ("if (x == null) return null;"). Under @NullMarked an unannotated return type there is a
     * direct contradiction, so it must be annotated like every other getter.
     */
    @Test
    public void testJspecify_microprofile_withXmlEnumGetter() throws IOException {
        final Map<String, File> files = generateFromContract("src/test/resources/3_0/java/jspecify.yaml", MICROPROFILE,
                Map.of(USE_JSPECIFY, true,
                        JavaClientCodegen.OPENAPI_NULLABLE, false,
                        CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON,
                        ANNOTATION_LIBRARY, "none",
                        "withXml", true
                ),
                codegenConfigurator -> codegenConfigurator.setValidateSpec(false));

        JavaFileAssert.assertThat(files.get("FileContent.java"))
                .fileContains("public @Nullable String getVirusScan() {")
                .fileDoesNotContain("public String getVirusScan() {");
    }

    /**
     * useJspecify and useSealedOneOfInterfaces are independent, and must compose: the oneOf
     * interface is sealed, its children are final, and JSpecify annotates only the optional
     * properties of those children.
     */
    @Test
    public void testJspecify_microprofile_sealedOneOfInterfaces() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(MICROPROFILE)
                .addTypeMapping("Double", "java.lang.Double")
                .setAdditionalProperties(Map.of(
                        USE_JSPECIFY, true,
                        USE_ONE_OF_INTERFACES, "true",
                        USE_SEALED_ONE_OF_INTERFACES, "true",
                        CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON,
                        JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0"
                ))
                .setInputSpec("src/test/resources/3_0/java/jspecify_sealed_oneof.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        final Path model = output.resolve("src/main/java/org/openapitools/client/model");

        // the sealing is unaffected by jspecify
        assertFileContains(model.resolve("PetRequest.java"),
                "public sealed interface PetRequest permits CatRequest, DogRequest {");
        assertFileContains(model.resolve("CatRequest.java"), "public final class CatRequest");
        assertFileContains(model.resolve("CatRequest.java"), "implements PetRequest");

        // optional properties of a sealed child are annotated, required ones are not
        assertFileContains(model.resolve("CatRequest.java"),
                "import org.jspecify.annotations.Nullable;",
                "protected @Nullable String nickname;",
                "protected @Nullable Boolean declawed;",
                "public @Nullable Boolean getDeclawed() {",
                "public void setDeclawed(@Nullable Boolean declawed) {");
        assertFileNotContains(model.resolve("CatRequest.java"),
                "@Nullable PetType petType",
                "@Nullable String name;",
                "@Nullable Boolean indoor");

        // a qualified type keeps type-use placement inside a sealed child
        assertFileContains(model.resolve("CatRequest.java"),
                "protected java.lang.@Nullable Double weightKg;",
                "public java.lang.@Nullable Double getWeightKg() {");

        assertFileContains(model.resolve("DogRequest.java"),
                "public final class DogRequest",
                "protected @Nullable String breed;");

        assertFileContains(output.resolve("src/main/java/org/openapitools/client/model/package-info.java"),
                "@org.jspecify.annotations.NullMarked");

        // sealed still forces Java 17, and jspecify still contributes its dependency
        assertFileContains(output.resolve("pom.xml"),
                "<java.version>17</java.version>",
                "<artifactId>jspecify</artifactId>");
    }

    @DataProvider(name = "replaceOneOf")
    public Object[][] replaceOneOf() {
        return new Object[][]{
                {"src/test/resources/3_0/oneOf_issue_23527.yaml"},
                {"src/test/resources/3_0/oneOf_issue_23527_1.yaml"},
                {"src/test/resources/3_0/oneOf_issue_23527_2.yaml"}
        };
    }

    @Test(dataProvider = "replaceOneOf" )
    void replaceOneOfByDiscriminatorMapping(String file) {
        Map<String, File> files = generateFromContract(file, APACHE, Map.of(),
                codegen -> codegen.addOpenapiNormalizer("REPLACE_ONE_OF_BY_DISCRIMINATOR_MAPPING", "true"));

        JavaFileAssert.assertThat(files.get("GeoJsonObject.java"))
                .isNormalClass()
                .doesNotExtendsClasses()
                .fileContains("String type")
                .fileDoesNotContain("coordinates")
                .assertTypeAnnotations()
                .containsWithName("JsonSubTypes")
                .recursivelyContainsWithNameAndAttributes("JsonSubTypes.Type", Map.of("value", "MultiPolygon.class", "name", "\"MultiPolygon\""))
                .recursivelyContainsWithNameAndAttributes("JsonSubTypes.Type", Map.of("value", "Polygon.class", "name", "\"Polygon\""));

        JavaFileAssert.assertThat(files.get("Polygon.java"))
                .extendsClass("GeoJsonObject")
                .doesNotImplementInterfaces("GeoJsonObject")
                .fileContains("List<Double> coordinates");
    }

    @Test
    void oneOf_issue_912() {
        Map<String, File> files = generateFromContract("src/test/resources/3_0/java/issue_912.yaml", APACHE,
                Map.of(),
                codegen -> codegen.addOpenapiNormalizer("REPLACE_ONE_OF_BY_DISCRIMINATOR_MAPPING", "true")
                        .addInlineSchemaOption("REFACTOR_ALLOF_INLINE_SCHEMAS", "true"));
        JavaFileAssert.assertThat(files.get("CatalogEntity.java"))
                .isNormalClass()
                .doesNotExtendsClasses()
                .fileContains("String entityType")
                .assertTypeAnnotations()
                .containsWithNameAndAttributes("JsonTypeInfo", Map.of("include", "JsonTypeInfo.As.PROPERTY", "property", "\"entityType\""))
                .containsWithName("JsonSubTypes")
                .recursivelyContainsWithNameAndAttributes("JsonSubTypes.Type", Map.of("value", "Folder.class", "name", "\"folder\""))
                .recursivelyContainsWithNameAndAttributes("JsonSubTypes.Type", Map.of("value", "Source.class", "name", "\"source\""));
    }

    @Test
    public void testUseDeductionForOneInterfaces() {
        final Map<String, File> files = generateFromContract("src/test/resources/3_1/oneof_polymorphism_and_inheritance.yaml", RESTCLIENT,
                Map.of(USE_ONE_OF_INTERFACES, "true", USE_DEDUCTION_FOR_ONE_OF_INTERFACES, "true"));
        JavaFileAssert.assertThat(files.get("Animal.java")).fileContains("@JsonSubTypes")
                .isInterface()
                .assertTypeAnnotations().containsWithName("JsonSubTypes")
                .recursivelyContainsWithNameAndAttributes("JsonSubTypes.Type", Map.of("value", "Dog.class"))
                .recursivelyContainsWithNameAndAttributes("JsonSubTypes.Type", Map.of("value", "Cat.class"))
                .containsWithNameAndAttributes("JsonTypeInfo", Map.of("use", "JsonTypeInfo.Id.DEDUCTION"));

    }

    @Test
    public void testSwagger2TagImportRestAssured() throws IOException {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore.yaml",
                JavaClientCodegen.REST_ASSURED,
                Map.of(ANNOTATION_LIBRARY, "swagger2")
        );

        // find the generated API file
        File apiFile = files.values().stream()
                .filter(f -> f.getName().endsWith("Api.java"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No API file generated"));

        String content = Files.readString(apiFile.toPath());

        // verify tags import is present when swagger2 is used with rest-assured
        assertThat(content)
                .contains("import io.swagger.v3.oas.annotations.tags.*;")
                .contains("@Tag(");
    }

    // ========== x-jackson-default-impl / typeInfoDefaultImpls tests ==========

    @Test(description = "x-jackson-default-impl on deduction schema emits defaultImpl in @JsonTypeInfo (Java client)")
    public void xJacksonDefaultImplOnDeductionSchemaEmitsDefaultImpl() throws IOException {
        Map<String, Object> additionalProperties = new HashMap<>();
        additionalProperties.put(USE_DEDUCTION_FOR_ONE_OF_INTERFACES, "true");
        additionalProperties.put(USE_ONE_OF_INTERFACES, "true");

        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/spring/jackson-default-impl.yaml",
                JavaClientCodegen.RESTTEMPLATE,
                additionalProperties);

        File animalFile = files.get("Animal.java");
        assertThat(animalFile).isNotNull();
        assertFileContains(animalFile.toPath(),
                "@JsonTypeInfo(use = JsonTypeInfo.Id.DEDUCTION, defaultImpl = Dog.class)");
    }

    @Test(description = "x-jackson-default-impl on discriminator schema emits defaultImpl in @JsonTypeInfo (Java client)")
    public void xJacksonDefaultImplOnDiscriminatorSchemaEmitsDefaultImpl() throws IOException {
        Map<String, Object> additionalProperties = new HashMap<>();
        additionalProperties.put(USE_ONE_OF_INTERFACES, "true");

        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/spring/jackson-default-impl.yaml",
                JavaClientCodegen.RESTTEMPLATE,
                additionalProperties);

        File fruitFile = files.get("Fruit.java");
        assertThat(fruitFile).isNotNull();
        assertFileContains(fruitFile.toPath(),
                "@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = \"fruitType\", visible = true, defaultImpl = Apple.class)");
    }

    @Test(description = "typeInfoDefaultImpls config option emits defaultImpl in @JsonTypeInfo (Java client)")
    public void typeInfoDefaultImplsConfigOptionEmitsDefaultImpl() throws IOException {
        Map<String, Object> additionalProperties = new HashMap<>();
        additionalProperties.put(USE_DEDUCTION_FOR_ONE_OF_INTERFACES, "true");
        additionalProperties.put(USE_ONE_OF_INTERFACES, "true");
        additionalProperties.put(TYPE_INFO_DEFAULT_IMPLS, Map.of("Animal", "Dog"));

        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/oneof_polymorphism_and_inheritance.yaml",
                JavaClientCodegen.RESTTEMPLATE,
                additionalProperties);

        File animalFile = files.get("Animal.java");
        assertThat(animalFile).isNotNull();
        assertFileContains(animalFile.toPath(),
                "@JsonTypeInfo(use = JsonTypeInfo.Id.DEDUCTION, defaultImpl = Dog.class)");
    }

    @Test(description = "no defaultImpl when neither x-jackson-default-impl nor typeInfoDefaultImpls is set (Java client)")
    public void noDefaultImplWhenNeitherSourceIsSet() throws IOException {
        Map<String, Object> additionalProperties = new HashMap<>();
        additionalProperties.put(USE_DEDUCTION_FOR_ONE_OF_INTERFACES, "true");
        additionalProperties.put(USE_ONE_OF_INTERFACES, "true");

        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/oneof_polymorphism_and_inheritance.yaml",
                JavaClientCodegen.RESTTEMPLATE,
                additionalProperties);

        File animalFile = files.get("Animal.java");
        assertThat(animalFile).isNotNull();
        assertFileNotContains(animalFile.toPath(), "defaultImpl");
    }

    @DataProvider(name = "rxJavaOptions")
    public static Object[][] rxJavaOptions() {
        return new Object[][]{
                {Map.of(USE_RX_JAVA2, true, USE_RX_JAVA3, true), Map.of(USE_RX_JAVA2, false, USE_RX_JAVA3, true)},
                {Map.of(USE_RX_JAVA2, true), Map.of(USE_RX_JAVA2, true)}
        };
    }

    @Test(dataProvider = "rxJavaOptions")
    public void processOptsConfiguresRxJavaOptions(Map<String, Object> properties, Map<String, Object> expectedProperties) {
        JavaClientCodegen codegen = newRetrofit2Codegen(properties);

        codegen.processOpts();

        assertThat(codegen.additionalProperties())
                .containsAllEntriesOf(expectedProperties)
                .doesNotContainKey(DO_NOT_USE_RX);
    }

    @Test
    public void processOptsConvertsConfiguredSupportUrlQuery() {
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setLibrary(JavaClientCodegen.APACHE);
        codegen.additionalProperties().put(SUPPORT_URL_QUERY, "false");

        codegen.processOpts();

        assertThat(codegen.additionalProperties())
                .containsEntry(SUPPORT_URL_QUERY, false);
    }

    @DataProvider
    Iterator<Library> uniqueEnumItemsUrlQueryLibraries() {
        // okhttp renders toUrlQueryString only on composed models, not on plain ones
        return List.of(Library.NATIVE, Library.APACHE_HTTPCLIENT, Library.REST_CLIENT,
                Library.REST_TEMPLATE, Library.WEBCLIENT, Library.FEIGN).iterator();
    }

    @Test(dataProvider = "uniqueEnumItemsUrlQueryLibraries")
    public void testUniqueInlineEnumItemsInUrlQueryString(Library library) {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library.value)
                .setInputSpec("src/test/resources/3_0/java/unique-enum-items-url-query.yaml")
                .setOutputDir(output.toString())
                .addAdditionalProperty(SUPPORT_URL_QUERY, true)
                .setGlobalProperties(Map.of(MODELS, "", MODEL_TESTS, "false", MODEL_DOCS, "false"));
        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        // the getters return Set<OperatorsEnum> and Set<List<OperatorGroupsEnum>>
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/EnumFilter.java")).content()
                .contains("for (OperatorsEnum _item : getOperators())")
                .contains("for (List<OperatorGroupsEnum> _item : getOperatorGroups())");
    }

    @DataProvider
    Iterator<Library> uniqueItemsUrlQueryLibraries() {
        return List.of(Library.NATIVE, Library.OKHTTP, Library.APACHE_HTTPCLIENT, Library.REST_CLIENT,
                Library.REST_TEMPLATE, Library.WEBCLIENT, Library.FEIGN).iterator();
    }

    @Test(dataProvider = "uniqueItemsUrlQueryLibraries")
    public void testUniqueItemsAdvanceUrlQueryIndexes(Library library) throws IOException {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library.value)
                .setInputSpec("src/test/resources/3_0/java/unique-items-url-query.yaml")
                .setOutputDir(output.toString())
                .addAdditionalProperty(SUPPORT_URL_QUERY, true)
                .setGlobalProperties(Map.of(MODELS, "", MODEL_TESTS, "false", MODEL_DOCS, "false"));
        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        Path modelDir = output.resolve("src/main/java/org/openapitools/client/model");
        // the uniqueItems loops (they iterate with `_item`) must advance the index inside the loop body
        // and write that same index into the emitted key
        List<String> brokenLoops = new ArrayList<>();
        List<String> indexedCollections = new ArrayList<>();
        // the oneOf/anyOf model templates of native and okhttp carry their own copy of the block;
        // okhttp renders toUrlQueryString only on composed models, not on plain ones
        List<String> models = new ArrayList<>();
        if (library != Library.OKHTTP) {
            models.add("QueryFilter");
        }
        if (library == Library.NATIVE || library == Library.OKHTTP) {
            models.addAll(List.of("OneOfStrings", "OneOfModels", "AnyOfStrings", "AnyOfModels"));
        }
        for (String model : models) {
            int loops = 0;
            for (MethodDeclaration method : StaticJavaParser.parse(modelDir.resolve(model + ".java"))
                    .getType(0).getMethodsByName("toUrlQueryString")) {
                if (method.getParameters().size() != 1) {
                    continue;
                }
                for (ForEachStmt loop : method.findAll(ForEachStmt.class)) {
                    if (!loop.getVariable().getVariable(0).getNameAsString().equals("_item")) {
                        continue;
                    }
                    loops++;
                    List<Statement> body = loop.getBody().asBlockStmt().getStatements();
                    boolean advances = body.stream().anyMatch(statement -> statement.toString().equals("i++;"));
                    boolean keyUsesIndex = loop.getBody().toString().contains("containerPrefix, i, containerSuffix");
                    if (advances && keyUsesIndex) {
                        indexedCollections.add(model + ":" + loop.getIterable());
                    } else {
                        brokenLoops.add(model + ":" + loop.getIterable());
                    }
                }
            }
            assertThat(loops).as("%s %s uniqueItems loops", library.value, model).isPositive();
        }

        assertThat(brokenLoops)
                .as("%s uniqueItems loops that do not advance and use the index `i` in the loop body", library.value)
                .isEmpty();
        assertThat(indexedCollections).hasSize(library == Library.OKHTTP ? 4 : library == Library.NATIVE ? 6 : 2);
    }

    /**
     * An array of binary form properties must keep its array dimension. Previously the array was
     * collapsed onto the scalar File type, generating the same signature as a single-file upload.
     */
    @Test
    public void testMicroprofileFormMultipartArray() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .setAdditionalProperties(Map.of(CodegenConstants.API_PACKAGE, "xyz.abcdef.api"))
                .setInputSpec("src/test/resources/3_0/form-multipart-binary-array.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/xyz/abcdef/api/MultipartApi.java")).content()
                .contains(
                        // multiple files sharing one part name
                        "@FormParam(\"files\") List<File> filesDetail",
                        // a single binary property is still bound to a scalar File
                        "@FormParam(\"file\") File _fileDetail",
                        // a file next to a non-file array: only the file type is affected
                        "@FormParam(\"file\") File _fileDetail, @FormParam(\"marker\")  MultipartMixedRequestMarker marker,"
                                + " @FormParam(\"statusArray\")  List<MultipartMixedStatus> statusArray");
    }

    @Test
    public void testMicroprofileNullableRequiredContainers_issue24776() {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.MICROPROFILE)
                .setAdditionalProperties(Map.of(
                        CodegenConstants.MODEL_PACKAGE, "org.openapitools.client.model",
                        JavaClientCodegen.MICROPROFILE_REST_CLIENT_VERSION, "3.0"
                ))
                .setInputSpec("src/test/resources/3_1/microprofile-nullable-container.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        validateJavaSourceFiles(files);
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Thing.java")).content()
                .contains("protected Map<String, Object> nullableMap = null;")
                .contains("protected List<String> nullableArray = null;")
                .contains("protected List<String> regularArray = new ArrayList<>();")
                .doesNotContain(" = ;");
    }

    private static JavaClientCodegen newRetrofit2Codegen(Map<String, Object> properties) {
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setLibrary(JavaClientCodegen.RETROFIT_2);
        codegen.additionalProperties().putAll(properties);
        return codegen;
    }

    private static JavaClientCodegen newOkhttpCodegen(Map<String, Object> properties) {
        JavaClientCodegen codegen = new JavaClientCodegen();
        codegen.setLibrary(JavaClientCodegen.OKHTTP);
        codegen.additionalProperties().putAll(properties);
        codegen.processOpts();
        return codegen;
    }

    @Test(description = "the okhttp library drives Gson, Jackson and JSON-B from one template set, so it "
            + "must expose the resolved serialization library as three mutually exclusive mustache flags")
    public void testOkhttpDefaultsToGson() {
        JavaClientCodegen codegen = newOkhttpCodegen(Map.of());

        assertEquals(codegen.getSerializationLibrary(), SERIALIZATION_LIBRARY_GSON);
        assertThat(codegen.additionalProperties())
                .contains(entry("isGson", true), entry("isJackson", false), entry("isJsonb", false));
    }

    @Test
    public void testOkhttpWithJackson() {
        JavaClientCodegen codegen = newOkhttpCodegen(
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON));

        assertEquals(codegen.getSerializationLibrary(), SERIALIZATION_LIBRARY_JACKSON);
        assertThat(codegen.additionalProperties())
                .contains(entry("isGson", false), entry("isJackson", true), entry("isJsonb", false));
    }

    @Test(description = "openApiNullable is jackson-databind-nullable, which the okhttp pom omits for "
            + "JSON-B; leaving the flag on would emit JsonNullable references that cannot resolve")
    public void testOkhttpWithJsonbForcesOpenApiNullableOff() {
        JavaClientCodegen codegen = newOkhttpCodegen(
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JSONB,
                        JavaClientCodegen.OPENAPI_NULLABLE, true));

        assertEquals(codegen.getSerializationLibrary(), SERIALIZATION_LIBRARY_JSONB);
        assertThat(codegen.additionalProperties())
                .contains(entry("isGson", false), entry("isJackson", false), entry("isJsonb", true),
                        entry(JavaClientCodegen.OPENAPI_NULLABLE, false));
    }

    @Test
    public void testOkhttpWithJackson3() {
        JavaClientCodegen codegen = newOkhttpCodegen(
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON,
                        USE_JACKSON_3, true));

        assertThat(codegen.additionalProperties())
                .contains(entry("isJackson", true), entry(USE_JACKSON_3, true),
                        entry("jacksonPackage", "tools.jackson"));
    }

    @Test(description = "useJspecify must be accepted by the okhttp library")
    public void testOkhttpWithJspecify() {
        JavaClientCodegen codegen = newOkhttpCodegen(Map.of(USE_JSPECIFY, true));

        assertThat(codegen.additionalProperties()).contains(entry(USE_JSPECIFY, true));
    }

    @Test(description = "okhttp's RetryingOAuth is self-contained, so it must not pull in "
            + "OAuthOkHttpClient or the Apache Oltu dependency that okhttp-gson needs")
    public void testOkhttpOAuthDoesNotUseOltu() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore.yaml", JavaClientCodegen.OKHTTP);

        assertThat(files).containsKey("RetryingOAuth.java");
        assertThat(files).doesNotContainKey("OAuthOkHttpClient.java");
        assertThat(files.get("RetryingOAuth.java")).content()
                .contains("public static class TokenRequestBuilder")
                .doesNotContain("org.apache.oltu");
        assertThat(files.get("pom.xml")).content()
                .contains("<artifactId>okhttp-bom</artifactId>")
                .doesNotContain("oltu");
    }

    @DataProvider(name = "okhttpSerializers")
    public Object[][] okhttpSerializers() {
        return new Object[][]{
                {SERIALIZATION_LIBRARY_GSON}, {SERIALIZATION_LIBRARY_JACKSON}, {SERIALIZATION_LIBRARY_JSONB}
        };
    }

    @Test(dataProvider = "okhttpSerializers",
            description = "every serialization library must produce a compilable client from the same templates")
    public void testOkhttpGeneratesForEverySerializer(String serializationLibrary) {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore.yaml", JavaClientCodegen.OKHTTP,
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, serializationLibrary));

        assertThat(files).containsKeys("ApiClient.java", "JSON.java", "ApiCallback.java", "Pet.java");
        // JsonNullable and JsonIgnore are Jackson types; they must not leak into Gson or JSON-B output
        if (!SERIALIZATION_LIBRARY_JACKSON.equals(serializationLibrary)) {
            assertThat(files.get("Pet.java")).content().doesNotContain("JsonNullable");
        }
    }

    @Test(description = "the okhttp templates never emit JsonNullable fields, so openApiNullable "
            + "must be forced off for every serializer instead of emitting dead helpers")
    public void testOkhttpForcesOpenApiNullableOff() {
        JavaClientCodegen codegen = newOkhttpCodegen(
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON,
                        JavaClientCodegen.OPENAPI_NULLABLE, true));

        assertThat(codegen.additionalProperties()).contains(entry(JavaClientCodegen.OPENAPI_NULLABLE, false));
    }

    @Test(description = "okhttp+Jackson3 must keep the lenient RFC3339 date handling the Jackson2 "
            + "variant has, instead of silently falling back to stock jsr310 parsing")
    public void testOkhttpJackson3GetsRfc3339Module() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore.yaml", JavaClientCodegen.OKHTTP,
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON,
                        USE_JACKSON_3, true));

        assertThat(files).containsKeys("RFC3339JavaTimeModule.java", "RFC3339InstantDeserializer.java");
        assertThat(files.get("JSON.java")).content().contains("new RFC3339JavaTimeModule()");
    }

    @DataProvider
    public Iterator<AllOfClient> okhttpGsonClients() {
        return List.of(new AllOfClient(JAVA_GENERATOR, OKHTTP_GSON, Serializer.GSON),
                new AllOfClient(JAVA_GENERATOR, OKHTTP, Serializer.GSON)).iterator();
    }

    private static void configureOkhttpGson(AllOfClient client, CodegenConfigurator config) {
        // Use the generated JSON helper so the models share the client's actual adapter cache.
        String support = OKHTTP.equals(client.library) ? "JSON.java,AbstractOpenApiSchema.java" : "JSON.java";
        config.addAdditionalProperty(SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_GSON)
                .addGlobalProperty(SUPPORTING_FILES, support);
    }

    private static Path compileOkhttpGsonFolders(AllOfClient client) throws IOException {
        return compileOkhttpGsonFolders(client, true);
    }

    private static Path compileOkhttpGsonFolders(AllOfClient client, boolean caseSensitive) throws IOException {
        ClientOptInput input = client.modelInput("src/test/resources/3_0/java/okhttp-jsonb-inherited-discriminator.yaml", config -> {
            configureOkhttpGson(client, config);
            config.addAdditionalProperty(AbstractJavaCodegen.DISCRIMINATOR_CASE_SENSITIVE, caseSensitive);
        });
        Components components = input.getOpenAPI().getComponents();
        components.getSchemas().get("IssueFolder").getDiscriminator().mapping("favorite", "#/components/schemas/StarWatchFolder");
        components.addSchemas("Subscription", new ObjectSchema()
                .addProperty("folder", new Schema<>().$ref("#/components/schemas/WatchFolder")));
        return compileAllOfModels(client.generateModels(input), client, null);
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testOkhttpGsonRejectsSiblingDiscriminator(AllOfClient client) throws Exception {
        assertWatchFolderRejects(client, "Project");
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testOkhttpGsonRejectsParentDiscriminator(AllOfClient client) throws Exception {
        assertWatchFolderRejects(client, "IssueFolder");
    }

    private void assertWatchFolderRejects(AllOfClient client, String discriminator) throws Exception {
        try (URLClassLoader loader = modelLoader(compileOkhttpGsonFolders(client))) {
            Class<?> watch = loader.loadClass("org.openapitools.client.model.WatchFolder");
            String json = "{\"$type\":\"" + discriminator + "\",\"id\":\"F\"}";
            assertThatThrownBy(() -> client.read(json, watch)).hasCauseInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testOkhttpGsonValidFolderDiscriminators(AllOfClient client) throws Exception {
        try (URLClassLoader loader = modelLoader(compileOkhttpGsonFolders(client))) {
            Class<?> folder = loader.loadClass("org.openapitools.client.model.IssueFolder");
            Class<?> watch = loader.loadClass("org.openapitools.client.model.WatchFolder");
            Class<?> star = loader.loadClass("org.openapitools.client.model.StarWatchFolder");
            Object item = client.read("{\"$type\":\"WatchFolder\",\"owner\":\"alice\"}", watch);
            assertThat(item).isExactlyInstanceOf(watch);
            assertThat(folder.getMethod("get$Type").invoke(item)).isEqualTo("WatchFolder");
            assertThat(watch.getMethod("getOwner").invoke(item)).isEqualTo("alice");
            for (Class<?> declared : List.of(folder, watch)) {
                Object child = client.read("{\"$type\":\"StarWatchFolder\",\"owner\":\"bob\",\"color\":\"blue\"}", declared);
                assertThat(child).isExactlyInstanceOf(star);
                assertThat(folder.getMethod("get$Type").invoke(child)).isEqualTo("StarWatchFolder");
                assertThat(watch.getMethod("getOwner").invoke(child)).isEqualTo("bob");
                assertThat(star.getMethod("getColor").invoke(child)).isEqualTo("blue");
            }
        }
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testOkhttpGsonParentDispatchAfterRejectedDiscriminator(AllOfClient client) throws Exception {
        Path output = compileOkhttpGsonFolders(client);
        try (URLClassLoader loader = modelLoader(output)) {
            assertProjectThroughIssueFolder(client, loader);
        }
        // Start with a fresh static Gson instance. The failed child read must be the first
        // lookup, and the subsequent parent read must use that same instance.
        try (URLClassLoader loader = modelLoader(output)) {
            Class<?> watch = loader.loadClass("org.openapitools.client.model.WatchFolder");
            Throwable rejection = catchThrowable(() -> client.read("{\"$type\":\"IssueFolder\",\"id\":\"F\"}", watch));
            assertProjectThroughIssueFolder(client, loader);
            assertThat(rejection).hasCauseInstanceOf(IllegalArgumentException.class);
        }
    }

    private static void assertProjectThroughIssueFolder(AllOfClient client, ClassLoader loader) throws Exception {
        Class<?> folder = loader.loadClass("org.openapitools.client.model.IssueFolder");
        Class<?> project = loader.loadClass("org.openapitools.client.model.Project");
        Object item = client.read("{\"$type\":\"Project\",\"id\":\"P\",\"key\":\"API\"}", folder);
        assertThat(item).isExactlyInstanceOf(project);
        assertThat(folder.getMethod("get$Type").invoke(item)).isEqualTo("Project");
        assertThat(folder.getMethod("getId").invoke(item)).isEqualTo("P");
        assertThat(project.getMethod("getKey").invoke(item)).isEqualTo("API");
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testOkhttpGsonDispatchAfterSuccessfulParentRead(AllOfClient client) throws Exception {
        try (URLClassLoader loader = modelLoader(compileOkhttpGsonFolders(client))) {
            Class<?> folder = loader.loadClass("org.openapitools.client.model.IssueFolder");
            Class<?> watch = loader.loadClass("org.openapitools.client.model.WatchFolder");
            Class<?> star = loader.loadClass("org.openapitools.client.model.StarWatchFolder");
            assertThat(client.read("{\"$type\":\"WatchFolder\"}", folder)).isExactlyInstanceOf(watch);
            Assertions.assertAll(
                    () -> assertThat(client.read("{\"$type\":\"StarWatchFolder\"}", watch)).isExactlyInstanceOf(star),
                    () -> assertThatThrownBy(() -> client.read("{\"$type\":\"Project\"}", watch))
                            .hasCauseInstanceOf(IllegalArgumentException.class),
                    () -> assertProjectThroughIssueFolder(client, loader));
        }
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testOkhttpGsonDiscriminatorAliasBeforeAndAfterSerialization(AllOfClient client) throws Exception {
        Path output = compileOkhttpGsonFolders(client);
        for (boolean serializeFirst : List.of(false, true)) {
            try (URLClassLoader loader = modelLoader(output)) {
                Class<?> folder = loader.loadClass("org.openapitools.client.model.IssueFolder");
                Class<?> watch = loader.loadClass("org.openapitools.client.model.WatchFolder");
                Class<?> star = loader.loadClass("org.openapitools.client.model.StarWatchFolder");
                if (serializeFirst) {
                    client.write(star.getConstructor().newInstance());
                }
                String json = "{\"$type\":\"favorite\",\"owner\":\"bob\",\"color\":\"blue\"}";
                for (Class<?> declared : List.of(folder, watch, star)) {
                    Object item = client.read(json, declared);
                    assertThat(item).isExactlyInstanceOf(star);
                    assertThat(JsonParser.parseString(client.write(item))).isEqualTo(JsonParser.parseString(json));
                }
            }
        }
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testOkhttpGsonNarrowedDiscriminatorAliases(AllOfClient client) throws Exception {
        Map<String, File> files = client.generateFromSpec("src/test/resources/3_1/java/issue_25429.yaml",
                config -> configureOkhttpGson(client, config));
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> content = loader.loadClass("org.openapitools.client.model.Content");
            Class<?> text = loader.loadClass("org.openapitools.client.model.Text");
            for (String value : List.of("text-line", "text-block")) {
                String json = "{\"kind\":\"" + value + "\"}";
                for (Class<?> declared : List.of(text, content)) {
                    Object item = client.read(json, declared);
                    assertThat(item).isExactlyInstanceOf(text);
                    assertThat(content.getMethod("getKind").invoke(item)).hasToString(value);
                }
            }
            assertThatThrownBy(() -> client.read("{\"kind\":\"code\"}", text))
                    .hasCauseInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testOkhttpGsonValidatesInheritedDiscriminator(AllOfClient client) throws Exception {
        try (URLClassLoader loader = modelLoader(compileOkhttpGsonFolders(client))) {
            Class<?> folder = loader.loadClass("org.openapitools.client.model.IssueFolder");
            Class<?> watch = loader.loadClass("org.openapitools.client.model.WatchFolder");
            Class<?> subscription = loader.loadClass("org.openapitools.client.model.Subscription");
            for (String value : List.of("Project", "IssueFolder", "Unknown", "watchfolder")) {
                String json = "{\"$type\":\"" + value + "\"}";
                assertThatThrownBy(() -> watch.getMethod("validateJsonElement", JsonElement.class)
                        .invoke(null, JsonParser.parseString(json))).hasCauseInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> client.read("{\"folder\":" + json + "}", subscription))
                        .hasCauseInstanceOf(IllegalArgumentException.class);
            }
            for (String json : List.of("{}", "{\"$type\":\"Unknown\"}", "{\"$type\":\"watchfolder\"}")) {
                assertThatThrownBy(() -> client.read(json, watch)).hasCauseInstanceOf(IllegalArgumentException.class);
            }
            folder.getMethod("validateJsonElement", JsonElement.class).invoke(null, JsonParser.parseString("{\"$type\":\"IssueFolder\"}"));
        }
    }

    @Test(dataProvider = "okhttpGsonClients")
    public void testOkhttpGsonNestedDiscriminatorDispatch(AllOfClient client) throws Exception {
        try (URLClassLoader loader = modelLoader(compileOkhttpGsonFolders(client, false))) {
            Class<?> subscription = loader.loadClass("org.openapitools.client.model.Subscription");
            Class<?> watch = loader.loadClass("org.openapitools.client.model.WatchFolder");
            Class<?> star = loader.loadClass("org.openapitools.client.model.StarWatchFolder");
            for (String value : List.of("WatchFolder", "wAtChFoLdEr", "FAVORITE")) {
                String json = "{\"folder\":{\"$type\":\"" + value + "\",\"owner\":\"alice\"}}";
                Object item = client.read(json, subscription);
                Object child = subscription.getMethod("getFolder").invoke(item);
                assertThat(child).isExactlyInstanceOf(value.equals("FAVORITE") ? star : watch);
                assertThat(JsonParser.parseString(client.write(item))).isEqualTo(JsonParser.parseString(json));
            }
        }
    }

    @Test
    public void testOkhttpJsonbInheritedDiscriminatorRoundTrip() throws Exception {
        AllOfClient client = new AllOfClient(JAVA_GENERATOR, OKHTTP, Serializer.JSONB);
        Map<String, File> files = client.generate("okhttp-jsonb-inherited-discriminator", config -> config
                .addAdditionalProperty(SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JSONB)
                // Match the Java field to get$Type() so Yasson honors @JsonbProperty("$type").
                .addAdditionalProperty(AbstractJavaCodegen.CAMEL_CASE_DOLLAR_SIGN, true)
                .addGlobalProperty(SUPPORTING_FILES, "JSON.java,AbstractOpenApiSchema.java"));
        // WatchFolder has its own deserializer because it has a child. Only IssueFolder's
        // deserializer can also return IssueFolder itself or its other child, Project.
        try (URLClassLoader loader = modelLoader(compileAllOfModels(files, client, null))) {
            Class<?> folder = loader.loadClass("org.openapitools.client.model.IssueFolder");
            Class<?> watch = loader.loadClass("org.openapitools.client.model.WatchFolder");
            Class<?> star = loader.loadClass("org.openapitools.client.model.StarWatchFolder");
            Class<?> project = loader.loadClass("org.openapitools.client.model.Project");
            Class<?> json = loader.loadClass("org.openapitools.client.JSON");
            String watchJson = "{\"$type\":\"WatchFolder\",\"id\":\"W\",\"owner\":\"alice\"}";
            String starJson = "{\"$type\":\"StarWatchFolder\",\"id\":\"S\",\"owner\":\"bob\",\"color\":\"blue\"}";
            try (Jsonb plain = (Jsonb) json.getMethod("getPlainJsonb").invoke(null);
                 Jsonb jsonb = (Jsonb) json.getMethod("getJsonb").invoke(null)) {
                assertOkhttpJsonbRoundTrip(jsonb, folder, folder, "{\"$type\":\"IssueFolder\",\"id\":\"F\"}");
                assertOkhttpJsonbRoundTrip(jsonb, folder, watch, watchJson);
                assertOkhttpJsonbRoundTrip(jsonb, watch, watch, watchJson);
                assertOkhttpJsonbRoundTrip(jsonb, folder, star, starJson);
                assertOkhttpJsonbRoundTrip(jsonb, watch, star, starJson);
                assertOkhttpJsonbRoundTrip(jsonb, folder, project, "{\"$type\":\"Project\",\"id\":\"P\",\"key\":\"API\"}");
            }
        }
    }

    private static void assertOkhttpJsonbRoundTrip(Jsonb jsonb, Class<?> declared, Class<?> concrete, String json)
            throws Exception {
        Object original = jsonb.fromJson(json, declared);
        assertThat(original).isExactlyInstanceOf(concrete);
        String serialized = jsonb.toJson(original, declared);
        assertThat(serialized).containsOnlyOnce("\"$type\"");
        ObjectMapper mapper = new ObjectMapper();
        JsonNode expected = mapper.readTree(json);
        assertThat(mapper.readTree(serialized)).isEqualTo(expected);

        Object restored = jsonb.fromJson(serialized, declared);
        assertThat(restored).isExactlyInstanceOf(concrete).isEqualTo(original);
        assertThat(declared.getMethod("get$Type").invoke(restored)).isEqualTo(expected.get("$type").asText());
        assertThat(declared.getMethod("getId").invoke(restored)).isEqualTo(expected.get("id").asText());
    }

    @Test(description = "JSON-B has no workable native polymorphism for discriminators that are "
            + "also bean properties (Yasson rejects the key collision), so hierarchy roots need "
            + "generated TypeSelector-style (de)serializers wired into the Jsonb config")
    public void testOkhttpJsonbEmitsPolymorphismSerializers() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing-with-http-signature.yaml",
                JavaClientCodegen.OKHTTP,
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JSONB));

        assertThat(files.get("Animal.java")).content()
                .contains("public static class CustomJsonbDeserializer implements JsonbDeserializer<Animal>")
                .contains("if (\"Cat\".equals(discriminatorValue)) {")
                .doesNotContain("@JsonbTypeInfo");
        assertThat(files.get("JSON.java")).content()
                .contains("plainJsonb = JsonbBuilder.create(config);")
                .contains("config.withDeserializers(new org.openapitools.client.model.Animal.CustomJsonbDeserializer());");
        // subtypes must not run the discriminator dispatch, or root delegation would recurse
        assertThat(files.get("Cat.java")).content().doesNotContain("discriminatorValue");
    }

    @Test(description = "a JSON-B parent without a discriminator (x-parent) gets the delegating root "
            + "(de)serializers, since the leaf ones are skipped for every model with children")
    public void testOkhttpJsonbParentWithoutDiscriminator() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/allOf_extension_parent.yaml",
                JavaClientCodegen.OKHTTP,
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JSONB));

        assertThat(files.get("Person.java")).content()
                .contains("public static class CustomJsonbSerializer implements JsonbSerializer<Person>")
                .contains("public static class CustomJsonbDeserializer implements JsonbDeserializer<Person>")
                .contains("validateRequiredFields(jsonObj, openapiRequiredFields, \"Person\");")
                .doesNotContain("discriminatorValue");
        assertThat(files.get("JSON.java")).content()
                .contains("config.withSerializers(new org.openapitools.client.model.Person.CustomJsonbSerializer());")
                .contains("config.withDeserializers(new org.openapitools.client.model.Person.CustomJsonbDeserializer());");
    }

    @Test(description = "okhttp Gson and JSON-B reject a string value excluded by `not: enum`, so a oneOf "
            + "with a complementary branch resolves unambiguously (port of #25066)")
    public void testOkhttpValidatesStringEnumExcludedByNot() {
        Map<String, File> files = generateFromContract(
                "src/test/resources/3_1/java/oneof-not-enum.yaml", JavaClientCodegen.OKHTTP);
        for (String model : List.of("Other.java", "OtherWithEnumRef.java")) {
            assertThat(files.get(model)).content()
                    .contains("\"known\".equals(jsonElement.getAsJsonObject().get(\"kind\").getAsString())",
                            "matches a value disallowed by `not`");
        }

        // a child model enforces the `not` constraint of an inherited property too
        files = generateFromContract("src/test/resources/3_1/java/not-enum-inherited.yaml", JavaClientCodegen.OKHTTP);
        assertThat(files.get("Derived.java")).content()
                .contains("public class Derived extends Base")
                .contains("\"known\".equals(jsonElement.getAsJsonObject().get(\"kind\").getAsString())");
        files = generateFromContract("src/test/resources/3_1/java/not-enum-inherited.yaml", JavaClientCodegen.OKHTTP,
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JSONB));
        assertThat(files.get("Derived.java")).content()
                .contains("\"known\".equals(((jakarta.json.JsonString) jsonObj.get(\"kind\")).getString())");

        files = generateFromContract("src/test/resources/3_1/java/oneof-not-enum.yaml", JavaClientCodegen.OKHTTP,
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JSONB));
        for (String model : List.of("Other.java", "OtherWithEnumRef.java")) {
            assertThat(files.get(model)).content()
                    .contains("\"known\".equals(((jakarta.json.JsonString) jsonObj.get(\"kind\")).getString())",
                            "matches a value disallowed by `not`");
        }
    }

    @Test(description = "okhttp Jackson models import Arrays and Map only when the template uses them")
    public void testOkhttpJacksonModelImportsArraysAndMapOnlyWhenUsed() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing-with-http-signature.yaml",
                JavaClientCodegen.OKHTTP,
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON));

        assertThat(files.get("Category.java")).content()
                .doesNotContain("import java.util.Arrays;")
                .doesNotContain("import java.util.Map;");
        // byte[] equals/hashCode
        assertThat(files.get("FormatTest.java")).content().contains("import java.util.Arrays;");
        // openApiNullable is off for okhttp, so no JsonNullable hash helper is emitted and nothing here uses Arrays
        assertThat(files.get("NullableClass.java")).content().doesNotContain("import java.util.Arrays;");
    }

    @Test(description = "composed oneOf models must keep okhttp-gson's fromJson/toJson helpers "
            + "so migrating consumers do not lose API surface")
    public void testOkhttpOneOfModelsKeepJsonHelpers() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing-with-http-signature.yaml",
                JavaClientCodegen.OKHTTP);

        assertThat(files.get("Fruit.java")).content()
                .contains("public static Fruit fromJson(String jsonString) throws IOException {")
                .contains("public String toJson() {");
    }

    @Test(description = "serializing a free-form additional property whose value is null must emit "
            + "JSON null instead of crashing on JsonNull.getAsJsonObject()")
    public void testOkhttpGsonAdditionalPropertiesNullSafe() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing-with-http-signature.yaml",
                JavaClientCodegen.OKHTTP);

        assertThat(files.get("NullableClass.java")).content()
                .contains("if (jsonElement.isJsonNull()) {")
                .contains("obj.add(entry.getKey(), com.google.gson.JsonNull.INSTANCE);");
        // null is not an instance of anything: non-nullable oneOf must reject it
        assertThat(files.get("JSON.java")).content()
                .doesNotContain("if (instance == null) {\n            return true;");
    }

    @Test(description = "JSON-B has no any-getter/any-setter, so additionalProperties=true models "
            + "need generated custom (de)serializers wired into the Jsonb config to round-trip "
            + "undeclared fields")
    public void testOkhttpJsonbAdditionalPropertiesRoundTrip() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore-with-fake-endpoints-models-for-testing-with-http-signature.yaml",
                JavaClientCodegen.OKHTTP,
                Map.of(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JSONB));

        assertThat(files.get("NullableClass.java")).content()
                .contains("public static class CustomJsonbSerializer implements JsonbSerializer<NullableClass>")
                .contains("public static class CustomJsonbDeserializer implements JsonbDeserializer<NullableClass>");
        assertThat(files.get("JSON.java")).content()
                .contains("config.withSerializers(new org.openapitools.client.model.NullableClass.CustomJsonbSerializer());")
                .contains("config.withDeserializers(new org.openapitools.client.model.NullableClass.CustomJsonbDeserializer());");
        // a model without additionalProperties must not get the custom (de)serializers
        assertThat(files.get("Pet.java")).content().doesNotContain("CustomJsonbSerializer");
    }

    @Test(description = "the setVerifyingSsl(false) insecure-TLS hook is generated unless opted out")
    public void testOkhttpInsecureTlsHookGeneratedByDefault() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore.yaml", JavaClientCodegen.OKHTTP);

        assertThat(files.get("ApiClient.java")).content()
                .contains("public ApiClient setVerifyingSsl(boolean verifyingSsl)")
                .contains("checkClientTrusted");
    }

    @Test(description = "generateInsecureTlsHook=false must omit setVerifyingSsl and the trust-all "
            + "TrustManager, e.g. for consumers whose static analysis flags that code")
    public void testOkhttpInsecureTlsHookOmittedWhenDisabled() {
        final Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/petstore.yaml", JavaClientCodegen.OKHTTP,
                Map.of(GENERATE_INSECURE_TLS_HOOK, false));

        assertThat(files.get("ApiClient.java")).content()
                .doesNotContain("verifyingSsl")
                .doesNotContain("checkClientTrusted")
                .doesNotContain("import java.security.cert.CertificateException;");
    }

    @DataProvider(name = "jerseyLibraries")
    public static Object[][] jerseyLibraries() {
        return new Object[][]{{JavaClientCodegen.JERSEY2}, {JavaClientCodegen.JERSEY3}};
    }

    @Test(dataProvider = "jerseyLibraries")
    public void testInsecureTlsHookGeneratedByDefault(String library) {
        Path output = generateJerseyClient(library, null);

        JavaFileAssert.assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/ApiClient.java").toFile())
                .assertMethod("disableCertificateValidation");
    }

    @Test(dataProvider = "jerseyLibraries")
    public void testInsecureTlsHookOmittedWhenDisabled(String library) {
        Path output = generateJerseyClient(library, false);

        assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/ApiClient.java")).content()
                .doesNotContain("disableCertificateValidation")
                .doesNotContain("X509TrustManager")
                .doesNotContain("import javax.net.ssl.SSLContext;")
                .doesNotContain("import java.security.SecureRandom;")
                .doesNotContain("import java.security.KeyManagementException;")
                .doesNotContain("import java.security.NoSuchAlgorithmException;")
                .doesNotContain("import java.security.cert.X509Certificate;");
    }

    @Test(dataProvider = "jerseyLibraries")
    public void testArrayPathParamSerializedAsCollection(String library) {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .addAdditionalProperty(CodegenConstants.API_PACKAGE, "xyz.abcdef.api")
                .setInputSpec("src/test/resources/3_0/java/array-path-param.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(output.resolve("src/main/java/xyz/abcdef/api/DefaultApi.java")).content()
                .contains("apiClient.collectionPathParameterToString(\"csv\", ids)")
                .contains("apiClient.escapeString(id.toString())")
                .doesNotContain("apiClient.escapeString(ids.toString())");
        JavaFileAssert.assertThat(output.resolve("src/main/java/xyz/abcdef/invoker/ApiClient.java").toFile())
                .assertMethod("collectionPathParameterToString", "String", "Collection<?>");
    }

    private static Path generateJerseyClient(String library, Boolean generateInsecureTlsHook) {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .addAdditionalProperty(CodegenConstants.INVOKER_PACKAGE, "xyz.abcdef.invoker")
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));
        if (generateInsecureTlsHook != null) {
            configurator.addAdditionalProperty(GENERATE_INSECURE_TLS_HOOK, generateInsecureTlsHook);
        }

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        return output;
    }

    /**
     * Regression test for <a href="https://github.com/OpenAPITools/openapi-generator/issues/20657">#20657</a>:
     * When generateClientAsBean is false (default), Spring @Component and @Autowired imports
     * should not be included in ApiClient and API classes for the resttemplate library.
     */
    @Test
    public void testRestTemplateGenerateClientAsBeanDefaultFalse() {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .setInputSpec("src/test/resources/3_0/ping.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java")).content()
                .doesNotContain("import org.springframework.beans.factory.annotation.Autowired;")
                .doesNotContain("import org.springframework.stereotype.Component;");

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java")).content()
                .doesNotContain("import org.springframework.beans.factory.annotation.Autowired;")
                .doesNotContain("import org.springframework.stereotype.Component;");
    }

    @Test
    public void testRestTemplateGenerateClientAsBeanTrue() {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.RESTTEMPLATE)
                .addAdditionalProperty(JavaClientCodegen.GENERATE_CLIENT_AS_BEAN, true)
                .setInputSpec("src/test/resources/3_0/ping.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java")).content()
                .contains("import org.springframework.beans.factory.annotation.Autowired;")
                .contains("import org.springframework.stereotype.Component;");

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java")).content()
                .contains("import org.springframework.beans.factory.annotation.Autowired;")
                .contains("import org.springframework.stereotype.Component;");
    }

    @DataProvider
    Object[][] librariesSharingTheOkHttpCallTemplate() {
        return new Object[][]{{Library.OKHTTP_GSON}, {Library.OKHTTP}};
    }

    @Test(dataProvider = "librariesSharingTheOkHttpCallTemplate")
    public void testOkHttpGsonParametersNamedLikeCallLocalsAreRenamed_issue25566(Library library) {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library.value)
                .setInputSpec("src/test/resources/3_0/java/issue_25566.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));

        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/DefaultApi.java")).content()
                .contains("String paramBasePath, @javax.annotation.Nullable String paramLocalBasePaths, @javax.annotation.Nullable String paramLocalCustomBaseUrl, @javax.annotation.Nullable String paramLocalHostIndex, final ApiCallback _callback)")
                .contains("localVarQueryParams.addAll(localVarApiClient.parameterToPair(\"basePath\", paramBasePath));")
                .contains("localVarQueryParams.addAll(localVarApiClient.parameterToPair(\"localBasePaths\", paramLocalBasePaths));")
                .contains("localVarQueryParams.addAll(localVarApiClient.parameterToPair(\"localCustomBaseUrl\", paramLocalCustomBaseUrl));")
                .contains("localVarQueryParams.addAll(localVarApiClient.parameterToPair(\"localHostIndex\", paramLocalHostIndex));");
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Item.java")).content()
                .contains("private String basePath;")
                .contains("public String getBasePath()");
    }

    @DataProvider
    Object[][] okHttpSerializers() {
        return new Object[][]{{"gson", false}, {"jackson", false}, {"jackson", true}, {"jsonb", false}};
    }

    private Path generateOkHttpPetstore(String serializer, boolean jackson3) {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP)
                .addAdditionalProperty(CodegenConstants.SERIALIZATION_LIBRARY, serializer)
                .addAdditionalProperty(JavaClientCodegen.USE_JACKSON_3, jackson3)
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setOutputDir(output.toString().replace("\\", "/"));
        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        return output;
    }

    /**
     * A 2xx response whose body does not match the declared type used to surface differently per
     * serializer (unchecked Gson/JSON-B/Jackson 3 exceptions, an ApiException with code 0 for
     * Jackson 2). The okhttp ApiClient reports all of them as an ApiException that keeps the
     * status and headers of the response.
     */
    @Test(dataProvider = "okHttpSerializers")
    public void testOkHttpReportsDeserializationFailuresAsApiException(String serializer, boolean jackson3) {
        Path output = generateOkHttpPetstore(serializer, jackson3);

        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiClient.java")).content()
                .contains("} catch (IOException | RuntimeException e) {")
                .contains("\"Failed to deserialize the response body as \" + returnType + \": \" + e.getMessage(),");
    }

    @Test(dataProvider = "okHttpSerializers")
    public void testOkHttpModelsAndApisImportOnlyWhatTheyUse(String serializer, boolean jackson3) {
        Path output = generateOkHttpPetstore(serializer, jackson3);
        Path model = output.resolve("src/main/java/org/openapitools/client/model");

        // Category has no enum, no container and no sibling reference
        assertThat(model.resolve("Category.java")).content()
                .doesNotContain("import com.google.gson.GsonBuilder;")
                .doesNotContain("import com.google.gson.JsonArray;")
                .doesNotContain("import com.google.gson.JsonNull;")
                .doesNotContain("import com.google.gson.annotations.JsonAdapter;")
                .doesNotContain("import com.fasterxml.jackson.annotation.JsonCreator;")
                .doesNotContain("import com.fasterxml.jackson.annotation.JsonValue;")
                .doesNotContain("import jakarta.json.bind.adapter.JsonbAdapter;")
                .doesNotContain("import jakarta.json.bind.annotation.JsonbTypeAdapter;")
                .doesNotContain("import java.util.List;");
        // Pet declares the status enum, so the enum annotations stay; its siblings need no import
        assertThat(model.resolve("Pet.java")).content()
                .doesNotContain("import org.openapitools.client.model.Category;")
                .doesNotContain("import org.openapitools.client.model.Tag;")
                .contains("import java.util.List;");
        if ("gson".equals(serializer)) {
            assertThat(model.resolve("Pet.java")).content().contains("import com.google.gson.annotations.JsonAdapter;");
        } else if ("jackson".equals(serializer)) {
            assertThat(model.resolve("Pet.java")).content()
                    .contains("import com.fasterxml.jackson.annotation.JsonCreator;")
                    .contains("import com.fasterxml.jackson.annotation.JsonValue;");
            assertThat(model.resolve("Category.java")).content().doesNotContain("import java.util.Arrays;");
        } else {
            assertThat(model.resolve("Pet.java")).content()
                    .contains("import jakarta.json.bind.adapter.JsonbAdapter;")
                    .contains("import jakarta.json.bind.annotation.JsonbTypeAdapter;");
            assertThat(model.resolve("Category.java")).content().doesNotContain("import java.util.Map;");
        }

        assertThat(output.resolve("src/main/java/org/openapitools/client/api/PetApi.java")).content()
                .doesNotContain("import org.openapitools.client.ProgressRequestBody;")
                .doesNotContain("import org.openapitools.client.ProgressResponseBody;")
                .doesNotContain("import java.io.IOException;");
        assertThat(output.resolve("src/main/java/org/openapitools/client/ApiCallback.java")).content()
                .doesNotContain("import java.io.IOException;");
    }

    @Test(description = "test useOneOfDiscriminatorLookup in validateJsonElement for okhttp-gson")
    public void testOneOfDiscriminatorLookupValidateJsonElement() {
        Map<String, Object> additionalProperties = new HashMap<>();
        additionalProperties.put(CodegenConstants.USE_ONEOF_DISCRIMINATOR_LOOKUP, true);
        additionalProperties.put(CodegenConstants.DISALLOW_ADDITIONAL_PROPERTIES_IF_NOT_PRESENT, false);

        Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/oneof-discriminator-lookup.yaml",
                JavaClientCodegen.OKHTTP_GSON,
                additionalProperties
        );

        File petFile = files.get("Pet.java");
        assertNotNull(petFile);

        // Verify validateJsonElement contains discriminator check before the oneOf loop
        JavaFileAssert.assertThat(petFile)
                .fileContains(
                        "if (jsonElement.isJsonObject()) {",
                        "JsonObject jsonObject = jsonElement.getAsJsonObject();",
                        "JsonElement discriminatorElement = jsonObject.get(\"petType\");",
                        "if (discriminatorElement != null && discriminatorElement.isJsonPrimitive()) {",
                        "String discriminatorValue = discriminatorElement.getAsString();",
                        "if (\"cat\".equals(discriminatorValue)) {",
                        "    try {",
                        "        Cat.validateJsonElement(jsonElement);",
                        "        return;",
                        "    } catch (IOException e) {",
                        "        throw e;",
                        "    } catch (Exception e) {",
                        "        throw new IOException(\"Failed to validate against the discriminated schema 'Cat'\", e);",
                        "    }",
                        "}",
                        "if (\"dog\".equals(discriminatorValue)) {",
                        "    try {",
                        "        Dog.validateJsonElement(jsonElement);",
                        "        return;",
                        "    } catch (IOException e) {",
                        "        throw e;",
                        "    } catch (Exception e) {",
                        "        throw new IOException(\"Failed to validate against the discriminated schema 'Dog'\", e);",
                        "    }",
                        "}"
                )
                .fileContainsPattern("if \\(jsonElement\\.isJsonObject\\(\\)\\) \\{[\\s\\S]*?// validate the json string with Cat");
    }

    @DataProvider
    public Object[][] jacksonOneOfOptions() {
        return new Object[][]{{NATIVE, false}, {NATIVE, true}, {OKHTTP, false}, {OKHTTP, true}};
    }

    @Test(dataProvider = "jacksonOneOfOptions")
    public void testJacksonOneOfScalarChecks_issue17620(String library, boolean jackson3) throws IOException {
        Map<String, File> files = generateFromContract("src/test/resources/3_0/java/issue_17620.yaml", library,
                Map.of(SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON, USE_JACKSON_3, jackson3));

        assertThat(oneOfGuards(files.get("Mammal.java"))).containsExactly("", "");
        String coercion = jackson3 ? "" : "typeCoercion || ";
        String integer = coercion + "token == JsonToken.VALUE_NUMBER_INT";
        String floating = coercion + "token == JsonToken.VALUE_NUMBER_FLOAT";
        // Each entry corresponds to a oneOf alternative in declaration order. UUID and maps
        // are always attempted, while only native checks the token before reading an array.
        assertThat(oneOfGuards(files.get("MixedValue.java"))).containsExactly(
                integer, integer, floating, floating,
                coercion + "token == JsonToken.VALUE_FALSE || token == JsonToken.VALUE_TRUE",
                coercion + "token == JsonToken.VALUE_STRING || token == JsonToken.VALUE_NULL",
                "", NATIVE.equals(library) ? "token == JsonToken.START_ARRAY" : "", "");
    }

    private static List<String> oneOfGuards(File model) throws IOException {
        MethodDeclaration decoder = StaticJavaParser.parse(model)
                .findFirst(MethodDeclaration.class, method -> method.getNameAsString().equals("deserialize"))
                .orElseThrow();
        assertThat(decoder.toString()).as(model.getName()).doesNotContain(".class.equals(");
        return decoder.findAll(TryStmt.class).stream()
                .map(attempt -> attempt.getTryBlock().findFirst(IfStmt.class)
                        .map(guard -> guard.getCondition().toString()).orElse(""))
                .collect(Collectors.toList());
    }

    @DataProvider(name = "jacksonComposedSchemaLibraries")
    public static Object[][] jacksonComposedSchemaLibraries() {
        return new Object[][]{{JERSEY2}, {JERSEY3}, {NATIVE}, {OKHTTP}};
    }

    @Test(dataProvider = "jacksonComposedSchemaLibraries",
            description = "a oneOf or anyOf mismatch is reported as a JsonMappingException with Jackson 2")
    public void testComposedSchemaMismatchThrowsJsonMappingException(String library) {
        Map<String, Object> properties = new HashMap<>();
        properties.put(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON);

        Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/oneof-anyof-jackson-mismatch.yaml", library, properties);

        JavaFileAssert.assertThat(files.get("Pet.java"))
                .fileContains("throw JsonMappingException.from(jp, String.format(java.util.Locale.ROOT, "
                        + "\"Failed deserialization for Pet: %d classes match result, expected 1\", match));")
                .fileDoesNotContain("throw new IOException(String.format(java.util.Locale.ROOT, "
                        + "\"Failed deserialization for Pet");
        JavaFileAssert.assertThat(files.get("Fruit.java"))
                .fileContains("throw JsonMappingException.from(jp, ", "Failed deserialization for Fruit: no match found")
                .fileDoesNotContain(
                        "throw new IOException(\"Failed deserialization for Fruit",
                        "throw new IOException(String.format(java.util.Locale.ROOT, \"Failed deserialization for Fruit"
                );
    }

    @Test(dataProvider = "jacksonComposedSchemaLibraries",
            description = "with the discriminator lookup, a payload without the discriminator falls back to the schema matching")
    public void testOneOfDiscriminatorLookupToleratesAMissingDiscriminator(String library) {
        Map<String, Object> properties = new HashMap<>();
        properties.put(CodegenConstants.SERIALIZATION_LIBRARY, SERIALIZATION_LIBRARY_JACKSON);
        properties.put(CodegenConstants.USE_ONEOF_DISCRIMINATOR_LOOKUP, true);

        Map<String, File> files = generateFromContract(
                "src/test/resources/3_0/java/oneof-anyof-jackson-mismatch.yaml", library, properties);

        JavaFileAssert.assertThat(files.get("Pet.java"))
                .fileContainsPattern("if \\(discriminatorValue != null\\) \\{\\s+switch \\(discriminatorValue\\) \\{");
    }

    @DataProvider(name = "taggedOneOfLibraries")
    public static Object[][] taggedOneOfLibraries() {
        return new Object[][]{{FEIGN}, {JavaClientCodegen.RESTTEMPLATE}};
    }

    @Test(dataProvider = "taggedOneOfLibraries")
    public void testJacksonTaggedOneOf(String library) throws Exception {
        final Path output = newTempFolder();
        final CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .addAdditionalProperty("serializationLibrary", "jackson")
                .setInputSpec("src/test/resources/3_1/java/feign-jackson-tagged-oneof.yaml")
                .setOutputDir(output.toString());
        List<File> files = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        validateJavaSourceFiles(files);
        Path java = output.resolve("src/main/java/org/openapitools/client");
        String fileModel = FEIGN.equals(library) ? "File" : "ModelFile";
        assertThat(java.resolve("model/FileTag.java")).content().contains("public enum FileTag");
        assertThat(java.resolve("model/Metadata.java")).content()
                .contains("interface Metadata", "defaultImpl = Metadata.InvalidVariant.class",
                        "class InvalidVariant implements Metadata",
                        "Unknown or missing oneOf discriminator for Metadata",
                        "org.openapitools.client.model." + fileModel + ".class, name = \"file\"",
                        "org.openapitools.client.model.Folder.class, name = \"folder\"")
                .doesNotContain("abstract class InvalidVariant");
        assertThat(java.resolve("model/OpenMetadata.java")).content()
                .contains("defaultImpl = org.openapitools.client.model.Other.class");
        assertThat(java.resolve("model/" + fileModel + ".java")).content().contains("implements Metadata", "ModelClass", "OpenMetadata");
        assertThat(java.resolve("model/ModelClass.java")).content()
                .contains("JsonTypeInfo", "@Deprecated", "interface ModelClass extends java.io.Serializable");
        verifyTaggedOneOfRuntime(output, java.resolve("model/Metadata.java"), fileModel);
    }

    @Test(dataProvider = "taggedOneOfLibraries")
    public void testTaggedOneOfAnnotations(String library) {
        Path output = newTempFolder();
        CodegenConfigurator configurator = new CodegenConfigurator()
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(library)
                .addAdditionalProperty("serializationLibrary", "jackson")
                .addAdditionalProperty("additionalOneOfTypeAnnotations", "@SuppressWarnings(\"unused\")")
                .addAdditionalProperty("withXml", true)
                .setInputSpec("src/test/resources/3_1/java/feign-jackson-tagged-oneof.yaml")
                .setOutputDir(output.toString());
        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
        assertThat(output.resolve("src/main/java/org/openapitools/client/model/Metadata.java")).content()
                .contains("@SuppressWarnings(\"unused\")", "@XmlRootElement", "@XmlAccessorType", "@JacksonXmlRootElement");
    }

    private static void verifyTaggedOneOfRuntime(Path output, Path generatedInterface, String fileModel) throws Exception {
        Path runtime = Files.createDirectory(output.resolve("tagged-oneof-runtime"));
        Path source = Files.createDirectories(runtime.resolve("org/openapitools/client/model"));
        // Compile the generated interface with minimal variants; the variants' unrelated fields are not needed here.
        String metadata = Files.readString(generatedInterface)
                .replaceAll("(?m)^@javax\\.annotation\\.Generated\\([^\\n]*\\)\\R", "");
        Path metadataFile = Files.writeString(source.resolve("Metadata.java"), metadata);
        String variant = "package org.openapitools.client.model; public class %s implements Metadata { "
                + "@com.fasterxml.jackson.annotation.JsonProperty(\".tag\") public String tag; }";
        Path file = Files.writeString(source.resolve(fileModel + ".java"), String.format(Locale.ROOT, variant, fileModel));
        Path folder = Files.writeString(source.resolve("Folder.java"), String.format(Locale.ROOT, variant, "Folder"));
        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        int result = ToolProvider.getSystemJavaCompiler().run(null, diagnostics, diagnostics,
                "-classpath", System.getProperty("java.class.path"), "-d", runtime.toString(),
                metadataFile.toString(), file.toString(), folder.toString());
        Assert.assertEquals(result, 0, diagnostics.toString(StandardCharsets.UTF_8));
        try (URLClassLoader loader = new URLClassLoader(new URL[]{runtime.toUri().toURL()}, JavaClientCodegenTest.class.getClassLoader())) {
            Class<?> type = loader.loadClass("org.openapitools.client.model.Metadata");
            ObjectMapper mapper = new ObjectMapper();
            Assert.assertEquals(mapper.readValue("{\".tag\":\"file\"}", type).getClass().getSimpleName(), fileModel);
            Assert.assertEquals(mapper.readValue("{\".tag\":\"folder\"}", type).getClass().getSimpleName(), "Folder");
            for (String json : List.of("{\".tag\":\"unknown\"}", "{}")) {
                JsonMappingException error = Assert.expectThrows(JsonMappingException.class, () -> mapper.readValue(json, type));
                assertThat(error.getMessage()).contains("Unknown or missing oneOf discriminator for Metadata");
            }
        }
    }


    @Test(description = "useRecords is read only by generators that offer it; a java client library without records ignores it")
    public void useRecordsIsIgnoredByJavaClientGenerator() throws Exception {
        File output = Files.createTempDirectory("test").toFile().getCanonicalFile();
        output.deleteOnExit();

        Map<String, Object> properties = new HashMap<>();
        properties.put("useRecords", true);
        properties.put(APIS, false);
        properties.put(API_DOCS, false);
        properties.put(API_TESTS, false);
        properties.put(MODEL_DOCS, false);
        properties.put(MODEL_TESTS, false);

        CodegenConfigurator configurator = new CodegenConfigurator()
                .setInputSpec("src/test/resources/3_0/petstore.yaml")
                .setGeneratorName(JAVA_GENERATOR)
                .setLibrary(JavaClientCodegen.OKHTTP_GSON)
                .setAdditionalProperties(properties)
                .setOutputDir(output.getAbsolutePath());
        new DefaultGenerator().opts(configurator.toClientOptInput()).generate();

        File petModel = new File(output, "src/main/java/org/openapitools/client/model/Pet.java");
        String content = Files.readString(petModel.toPath());
        assertTrue(content.contains("public class Pet"));
        assertFalse(content.contains("record Pet"));
    }

    private static final String RECORDS_RESTCLIENT_SPEC = "src/test/resources/3_0/java/records-restclient.yaml";

    private static String readGenerated(Map<String, File> files, String name) throws IOException {
        assertThat(files).containsKey(name);
        return Files.readString(files.get(name).toPath());
    }

    @Test(description = "useRecords generates the expected shapes for each supported library", dataProvider = "recordsLibraries")
    @SuppressWarnings("unchecked")
    public void useRecordsOutputTable(String library) throws IOException {
        Map<String, Object> properties = new HashMap<>();
        properties.put("useRecords", true);
        properties.put("openApiNullable", true);
        Map<String, File> files = generateFromContract(RECORDS_RESTCLIENT_SPEC, library, properties);

        // row: file, strings it must contain, strings it must not contain
        List<Object[]> rows = new ArrayList<>(List.of(
                new Object[]{"plain object model is a record", "Filter.java",
                        List.of("public record Filter("), List.of("public class Filter")},
                new Object[]{"required property is always included and not marked required", "Pet.java",
                        List.of("@JsonInclude(value = JsonInclude.Include.ALWAYS)", "@JsonProperty(\"name\")", "String name,"),
                        List.of("required =", "public class Pet")},
                new Object[]{"optional nullable property is a JsonNullable with an undefined default", "Pet.java",
                        List.of("JsonNullable<String> nickname,", "JsonNullable.<String>undefined()"), List.of()},
                new Object[]{"optional nullable property with a default keeps it when the key is absent", "Pet.java",
                        List.of("JsonNullable.<String>of(\"abc\")", "nick == null || !nick.isPresent()"), List.of()},
                new Object[]{"required nullable property stays a plain type", "Person.java",
                        List.of("String middleName"), List.of("JsonNullable<String> middleName", "undefined()")},
                new Object[]{"additionalProperties is a component fed by JsonAnySetter", "Counters.java",
                        List.of("@JsonAnySetter", "Map<String, Integer> additionalProperties"), List.of("public class Counters")},
                new Object[]{"password is masked in toString", "Account.java",
                        List.of("public record Account(", "password=\" + \"*\""), List.of("password=\" + password")},
                new Object[]{"model with a byte[] property stays a class", "Blob.java",
                        List.of("public class Blob"), List.of("public record Blob")}
        ));
        if (JERSEY3.equals(library) || JERSEY2.equals(library)) {
            rows.add(new Object[]{library + " passes the entire query object to the API client", "DefaultApi.java",
                    List.of("parameterToPairs(\"\", \"queryObject\", queryObject)"), List.of("getId()")});
            rows.add(new Object[]{library + " README requires Java 17", "README.md", List.of("Java 17+"), List.of()});
            rows.add(new Object[]{library + " record model test does not construct an empty Filter or call its setter", "FilterTest.java",
                    List.of("class FilterTest"), List.of("new Filter()", "model.set")});
            rows.add(new Object[]{library + " record model test does not construct an empty Pet or call its setter", "PetTest.java",
                    List.of("class PetTest"), List.of("new Pet()", "model.set")});
            // the jersey2 class initializes a container with undefined() whatever its default, so the record does the same
            rows.add(new Object[]{library + " record keeps the optional nullable array default as the class does", "Pet.java",
                    List.of("labels == null || !labels.isPresent()", JERSEY2.equals(library)
                            ? "labels = JsonNullable.<List<String>>undefined()"
                            : "labels = JsonNullable.<List<String>>of(new ArrayList<>(Arrays.asList(\"adoptable\")))"),
                    List.of(JERSEY2.equals(library) ? "Arrays.asList(\"adoptable\")"
                            : "labels = JsonNullable.<List<String>>undefined()")});
        } else {
            rows.add(new Object[]{"exploded object query parameter calls the record accessor", "DefaultApi.java",
                    List.of("queryObject.id()"), List.of("queryObject.getId()")});
        }
        if (JavaClientCodegen.WEBCLIENT.equals(library) || JavaClientCodegen.RESTTEMPLATE.equals(library) || APACHE.equals(library) || JERSEY2.equals(library)) {
            rows.add(new Object[]{library + " project is generated with the Java 17 setting", "pom.xml",
                    List.of("<source>17</source>", "<target>17</target>"), List.of()});
        }
        if (JERSEY2.equals(library)) {
            rows.add(new Object[]{"jersey2 Gradle project uses Java 17, on Android too", "build.gradle",
                    List.of("sourceCompatibility = JavaVersion.VERSION_17"), List.of("VERSION_1_8")});
        }
        if (APACHE.equals(library)) {
            rows.add(new Object[]{"apache-httpclient README requires Java 17", "README.md", List.of("Java 17+"), List.of()});
            rows.add(new Object[]{"apache-httpclient Gradle project uses Java 17, on Android too", "build.gradle",
                    List.of("sourceCompatibility = JavaVersion.VERSION_17"), List.of("VERSION_1_8")});
        }
        if (NATIVE.equals(library) || "jersey3".equals(library) || JERSEY2.equals(library)) {
            rows.add(new Object[]{library + " model with a oneOf component stays a class", "Drawing.java",
                    List.of("public class Drawing"), List.of("public record Drawing")});
        } else {
            rows.add(new Object[]{library + " model with a oneOf component is a record", "Drawing.java",
                    List.of("public record Drawing("), List.of("public class Drawing")});
        }
        rows.add(new Object[]{library + " model with a nullable oneOf component is a record", "NullableDrawing.java",
                List.of("public record NullableDrawing("), List.of("public class NullableDrawing")});
        if (NATIVE.equals(library) || "jersey3".equals(library) || JERSEY2.equals(library)) {
            rows.add(new Object[]{library + " nullable oneOf wrapper returns null for a JSON null", "NullableShape.java",
                    List.of("getNullValue(", "return null;"), List.of()});
        }
        if (NATIVE.equals(library)) {
            rows.add(new Object[]{"native Maven project uses Java 17", "pom.xml",
                    List.of("<maven.compiler.source>17</maven.compiler.source>",
                            "<maven.compiler.target>17</maven.compiler.target>"), List.of()});
            rows.add(new Object[]{"native Gradle project uses Java 17", "build.gradle",
                    List.of("sourceCompatibility = JavaVersion.VERSION_17",
                            "targetCompatibility = JavaVersion.VERSION_17"), List.of()});
        }
        if (NATIVE.equals(library) || APACHE.equals(library)) {
            rows.add(new Object[]{library + " record query serialization has both overloads", "Pet.java",
                    List.of("public record Pet(", "public String toUrlQueryString()",
                            "public String toUrlQueryString(String prefix)"), List.of()});
            rows.add(new Object[]{library + " record query serialization unwraps JsonNullable", "Pet.java",
                    List.of("nickname().orElse(null)"), List.of()});
            rows.add(new Object[]{library + " record query serialization calls the nested model through its record accessor", "Pet.java",
                    List.of("owner().toUrlQueryString("), List.of("getOwner().toUrlQueryString(")});
        }
        SoftAssertions softly = new SoftAssertions();
        for (Object[] row : rows) {
            String source = readGenerated(files, (String) row[1]);
            for (String expected : (List<String>) row[2]) {
                softly.assertThat(source).as(row[0] + ": " + row[1]).contains(expected);
            }
            for (String unexpected : (List<String>) row[3]) {
                softly.assertThat(source).as(row[0] + ": " + row[1]).doesNotContain(unexpected);
            }
        }
        if (NATIVE.equals(library) || APACHE.equals(library)) {
            properties.put(USE_JACKSON_3, true);
            Map<String, File> jackson3Files = generateFromContract(RECORDS_RESTCLIENT_SPEC, library, properties);
            softly.assertThat(readGenerated(jackson3Files, "ApiClient.java")).as(library + " Jackson 3 client enables JsonNullable")
                    .contains("JsonNullableJackson3Module");
            softly.assertThat(readGenerated(jackson3Files, "Pet.java")).as(library + " Jackson 3 generates a record with JsonNullable")
                    .contains("public record Pet(", "JsonNullable<String> nickname,");
            softly.assertThat(readGenerated(jackson3Files, "Counters.java")).as(library + " Jackson 3 generates a record with additional properties")
                    .contains("public record Counters(", "@JsonAnySetter", "Map<String, Integer> additionalProperties");
        }
        softly.assertAll();
        if (JavaClientCodegen.RESTTEMPLATE.equals(library)) {
            // row: the variants of a tagged oneOf stay classes and the sources compile
            CodegenConfigurator configurator = new CodegenConfigurator()
                    .setGeneratorName(JAVA_GENERATOR)
                    .setLibrary(library)
                    .addAdditionalProperty("useRecords", true)
                    .addAdditionalProperty("serializationLibrary", "jackson")
                    .setInputSpec("src/test/resources/3_1/java/feign-jackson-tagged-oneof.yaml")
                    .setOutputDir(newTempFolder().toString());
            List<File> generated = new DefaultGenerator().opts(configurator.toClientOptInput()).generate();
            validateJavaSourceFiles(generated);
            String folder = Files.readString(generated.stream()
                    .filter(f -> f.getName().equals("Folder.java")).findFirst().orElseThrow().toPath());
            assertThat(folder).contains("public class Folder").doesNotContain("public record Folder");
        }
    }

    @Test(dataProvider = "recordsLibraries")
    public void apiDocUsesCanonicalConstructorForRecordBody(String library) throws IOException {
        Map<String, File> files = generateFromContract(RECORDS_RESTCLIENT_SPEC, library, Map.of("useRecords", true));

        assertThat(readGenerated(files, "DefaultApi.md")).contains("Pet pet = new Pet(null, null, null, null, null, null);");
    }

    @Test(dataProvider = "recordsLibraries")
    public void apiDocUsesNoArgConstructorForClassBody(String library) throws IOException {
        Map<String, File> files = generateFromContract(RECORDS_RESTCLIENT_SPEC, library, Map.of("useRecords", false));

        assertThat(readGenerated(files, "DefaultApi.md")).contains("Pet pet = new Pet();");
    }

    @Test(description = "useRecords validates option compatibility for each supported library", dataProvider = "recordsLibraries")
    public void useRecordsRefusalTable(String library) throws IOException {
        SoftAssertions softly = new SoftAssertions();
        for (String option : List.of("withXml", "useReflectionEqualsHashCode", "supportUrlQuery",
                "parcelableModel", "generateBuilders")) {
            if ((NATIVE.equals(library) || APACHE.equals(library)) && "supportUrlQuery".equals(option)) {
                continue;
            }
            Map<String, Object> properties = new HashMap<>();
            properties.put("useRecords", true);
            properties.put(option, true);
            softly.assertThatCode(() -> generateFromContract(RECORDS_RESTCLIENT_SPEC, library, properties))
                    .as(library + ": " + option)
                    .isInstanceOfSatisfying(IllegalArgumentException.class,
                            error -> assertThat(error).hasMessageContaining(option));
        }
        if (NATIVE.equals(library) || APACHE.equals(library)) {
            Map<String, File> files = generateFromContract(RECORDS_RESTCLIENT_SPEC, library, Map.of("useRecords", true));
            softly.assertThat(readGenerated(files, "Pet.java")).as(library + " accepts supportUrlQuery enabled by default")
                    .contains("public record Pet(", "public String toUrlQueryString(String prefix)");
        } else if (JERSEY2.equals(library)) {
            List<String> messages = captureLogMessages(JavaClientCodegen.class, () -> {
                Map<String, File> files = generateFromContract(RECORDS_RESTCLIENT_SPEC, FEIGN, Map.of("useRecords", true));
                softly.assertThat(files.get("Pet.java")).as("feign ignores useRecords").content()
                        .contains("public class Pet").doesNotContain("public record Pet");
            });
            softly.assertThat(messages).as("feign warns when useRecords is requested")
                    .anySatisfy(message -> assertThat(message).contains("library 'feign'", "Ignoring useRecords"));
        }
        softly.assertAll();
    }
}
