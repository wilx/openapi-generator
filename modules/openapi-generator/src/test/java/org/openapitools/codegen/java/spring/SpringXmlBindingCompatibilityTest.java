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

package org.openapitools.codegen.java.spring;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidNullException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import com.fasterxml.jackson.dataformat.xml.XmlMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.module.jaxb.JaxbAnnotationModule;
import org.apache.commons.io.FileUtils;
import org.openapitools.codegen.CodegenConstants;
import org.openapitools.codegen.DefaultGenerator;
import org.openapitools.codegen.config.CodegenConfigurator;
import org.openapitools.codegen.config.GlobalSettings;
import org.openapitools.codegen.languages.AbstractJavaCodegen;
import org.openapitools.codegen.languages.SpringCodegen;
import org.openapitools.jackson.nullable.JsonNullable;
import org.openapitools.jackson.nullable.JsonNullableModule;
import org.testng.annotations.AfterClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.tools.ToolProvider;
import javax.xml.bind.JAXBContext;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exercise generated Spring models through JAXB and Jackson, independent of annotation placement.
 * The main matrix shares one compilation per accessor configuration. Compile naming collisions
 * and annotation workarounds separately so that javac failures do not hide binding failures.
 */
public class SpringXmlBindingCompatibilityTest {
    private static final String ISSUE = "bugs/issue_24155.yaml";
    private static final String POLICIES = "3_0/spring/issue_24401_json_include_per_schema.yaml";
    private static final String MODEL_PACKAGE = "org.openapitools.model.";

    private enum Accessors {
        POJO(""), GETTER("@lombok.Getter"), SETTER("@lombok.Setter"),
        BOTH("@lombok.Getter;@lombok.Setter"), DATA("@lombok.Data");

        final String annotations;

        Accessors(String annotations) {
            this.annotations = annotations;
        }
    }

    private enum Binding {
        JAXB(null),
        JSON(new ObjectMapper()),
        JSON_JAXB(new ObjectMapper().registerModule(new JaxbAnnotationModule())),
        XML(new XmlMapper()),
        XML_JAXB(new XmlMapper().registerModule(new JaxbAnnotationModule())),
        JSON_JAXB_SECONDARY(new ObjectMapper().registerModule(
                new JaxbAnnotationModule().setPriority(JaxbAnnotationModule.Priority.SECONDARY))),
        XML_JAXB_SECONDARY(new XmlMapper().registerModule(
                new JaxbAnnotationModule().setPriority(JaxbAnnotationModule.Priority.SECONDARY)));

        final ObjectMapper mapper;

        Binding(ObjectMapper mapper) {
            this.mapper = mapper;
            if (isJson()) {
                mapper.enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
            }
        }

        boolean isJson() {
            return mapper != null && !(mapper instanceof XmlMapper);
        }

        String jsonName(String jsonName, String xmlName) {
            // Only the primary JAXB introspector takes precedence over @JsonProperty.
            return this == JSON_JAXB ? xmlName : jsonName;
        }

        String write(Object model) throws Exception {
            if (this != JAXB) {
                return mapper.writeValueAsString(model);
            }
            StringWriter out = new StringWriter();
            JAXBContext.newInstance(model.getClass()).createMarshaller().marshal(model, out);
            return out.toString();
        }

        Object read(String data, Class<?> type) throws Exception {
            if (this != JAXB) {
                return mapper.readValue(data, type);
            }
            return JAXBContext.newInstance(type).createUnmarshaller().unmarshal(new StringReader(data));
        }
    }

    private final Map<Accessors, ClassLoader> models = new EnumMap<>(Accessors.class);
    private final List<URLClassLoader> loaders = new ArrayList<>();
    private final List<Path> directories = new ArrayList<>();

    private Class<?> model(Accessors accessors, String name) throws IOException, ClassNotFoundException {
        if (!models.containsKey(accessors)) {
            models.put(accessors, compile(accessors, Map.of(
                    "3_0/java/xml-annotations-test.yaml", "Pet,Category,Tag",
                    "3_0/spring/petstore-with-fake-endpoints-models-for-testing.yaml",
                    "AdditionalPropertiesInteger,AdditionalPropertiesAnyType",
                    POLICIES, "OptionalNonNullable,SetterNullsManualFail,SetterNullsManualSkip",
                    ISSUE, "UpperCase,RenamedUpperCase,Aliased,Product,RenamedPolicy,RenamedNullable,RenamedIdentity,DescribedAttribute"),
                    Map.of()));
        }
        return models.get(accessors).loadClass(MODEL_PACKAGE + name);
    }

    private List<File> generate(Path dir, String spec, String names, Accessors accessors, Map<String, Object> options) {
        CodegenConfigurator config = new CodegenConfigurator()
                .setGeneratorName("spring")
                .setInputSpec("src/test/resources/" + spec)
                .setOutputDir(dir.toString())
                .addGlobalProperty(CodegenConstants.MODELS, names)
                .addGlobalProperty(CodegenConstants.MODEL_DOCS, "false")
                .addGlobalProperty(CodegenConstants.MODEL_TESTS, "false")
                .addAdditionalProperty(SpringCodegen.USE_SPRING_BOOT3, false)
                .addAdditionalProperty(AbstractJavaCodegen.USE_JSPECIFY, true)
                .addAdditionalProperty(AbstractJavaCodegen.ADDITIONAL_MODEL_TYPE_ANNOTATIONS, accessors.annotations)
                .addAdditionalProperty(CodegenConstants.WITH_XML, true);
        if (POLICIES.equals(spec)) {
            config.addAdditionalProperty(CodegenConstants.GENERATE_JSON_INCLUDE_ANNOTATIONS, true)
                    .addAdditionalProperty(CodegenConstants.OPTIONAL_NON_NULL_PROPERTY_JSON_INCLUDE, "NON_NULL");
        }
        options.forEach(config::addAdditionalProperty);
        try {
            return new DefaultGenerator().opts(config.toClientOptInput()).generate();
        } finally {
            GlobalSettings.reset();
        }
    }

    private ClassLoader compile(Accessors accessors, Map<String, String> specs, Map<String, Object> options) throws IOException {
        Path dir = Files.createTempDirectory("spring-xml");
        directories.add(dir);
        List<String> args = new ArrayList<>(List.of("--release", "8", "-classpath",
                System.getProperty("java.class.path"), "-d", dir.toString()));
        if (accessors == Accessors.POJO) {
            args.add("-proc:none");
        } else {
            args.addAll(List.of("-processor", "lombok.launch.AnnotationProcessorHider$AnnotationProcessor"));
        }
        specs.forEach((spec, names) -> generate(dir, spec, names, accessors, options).stream()
                .filter(file -> file.getName().endsWith(".java"))
                .map(File::getAbsolutePath).forEach(args::add));

        ByteArrayOutputStream diagnostics = new ByteArrayOutputStream();
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("Compiling generated models requires a JDK").isNotNull();
        int result = compiler.run(null, diagnostics, diagnostics, args.toArray(String[]::new));
        assertThat(result).as("%s", diagnostics.toString(StandardCharsets.UTF_8)).isZero();
        URLClassLoader loader = new URLClassLoader(new URL[]{dir.toUri().toURL()}, getClass().getClassLoader());
        loaders.add(loader);
        return loader;
    }

    @AfterClass(alwaysRun = true)
    public void cleanup() throws IOException {
        for (URLClassLoader loader : loaders) {
            loader.close();
        }
        for (Path dir : directories) {
            FileUtils.deleteDirectory(dir.toFile());
        }
    }

    private Object[][] combinations(Binding... bindings) {
        List<Object[]> rows = new ArrayList<>();
        for (Accessors accessors : Accessors.values()) {
            for (Binding binding : bindings) {
                rows.add(new Object[]{accessors, binding});
            }
        }
        return rows.toArray(Object[][]::new);
    }

    @DataProvider
    public Object[][] allBindings() {
        return combinations(Binding.values());
    }

    @DataProvider
    public Object[][] xml() {
        return combinations(Binding.JAXB, Binding.XML, Binding.XML_JAXB, Binding.XML_JAXB_SECONDARY);
    }

    @DataProvider
    public Object[][] json() {
        return combinations(Binding.JSON, Binding.JSON_JAXB, Binding.JSON_JAXB_SECONDARY);
    }

    @DataProvider
    public Object[][] jackson() {
        return combinations(Binding.JSON, Binding.JSON_JAXB, Binding.XML, Binding.XML_JAXB,
                Binding.JSON_JAXB_SECONDARY, Binding.XML_JAXB_SECONDARY);
    }

    @DataProvider
    public Object[] accessors() {
        return Accessors.values();
    }

    private static Element root(String xml) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement();
    }

    private static List<Element> children(Element parent) {
        List<Element> elements = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element) {
                elements.add((Element) node);
            }
        }
        return elements;
    }

    private static Element child(Element parent, String name) {
        List<Element> matches = children(parent);
        matches.removeIf(e -> !name.equals(e.getLocalName()));
        assertThat(matches).as("Children named %s", name).hasSize(1);
        return matches.get(0);
    }

    private static void assertProperties(Binding binding, String data, Map<String, ?> expected) throws Exception {
        if (binding.isJson()) {
            assertThat(binding.mapper.readTree(data)).isEqualTo(binding.mapper.valueToTree(expected));
        } else {
            List<Element> elements = children(root(data));
            assertThat(elements).as(data).extracting(Element::getLocalName)
                    .containsExactlyInAnyOrderElementsOf(expected.keySet());
            for (Element element : elements) {
                assertThat(element.getTextContent()).isEqualTo(expected.get(element.getLocalName()).toString());
            }
        }
    }

    private static Object get(Object instance, String property) throws Exception {
        return instance.getClass().getMethod("get" + property).invoke(instance);
    }

    private static void set(Object instance, String property, Object value) throws Exception {
        Class<?> type = instance.getClass().getMethod("get" + property).getReturnType();
        instance.getClass().getMethod("set" + property, type).invoke(instance, value);
    }

    @Test(dataProvider = "allBindings")
    public void scalarProperties(Accessors accessors, Binding binding) throws Exception {
        Class<?> type = model(accessors, "Tag");
        Object tag = type.getConstructor().newInstance();
        set(tag, "Id", 8L);
        set(tag, "Name", "red");
        String data = binding.write(tag);
        assertProperties(binding, data, Map.of("name", "red", "id", 8));
        Object copy = binding.read(data, type);
        assertThat(get(copy, "Id")).isEqualTo(8L);
        assertThat(get(copy, "Name")).isEqualTo("red");
    }

    @Test(dataProvider = "allBindings")
    public void uppercasePropertyOccursOnce_issue5705(Accessors accessors, Binding binding) throws Exception {
        String input = binding.isJson() ? "{\"UPPER_CASE_PROPERTY_SNAKE\":\"example\"}"
                : "<UpperCase><UPPER_CASE_PROPERTY_SNAKE>example</UPPER_CASE_PROPERTY_SNAKE></UpperCase>";
        Object model = binding.read(input, model(accessors, "UpperCase"));
        assertProperties(binding, binding.write(model), Map.of("UPPER_CASE_PROPERTY_SNAKE", "example"));
    }

    @Test(dataProvider = "allBindings")
    public void renamedUppercasePropertiesOccurOnce_issue5705(Accessors accessors, Binding binding) throws Exception {
        Class<?> type = model(accessors, "RenamedUpperCase");
        Map<String, String> expected = binding.isJson()
                ? Map.of(binding.jsonName("UPPER_CASE", "external-code"), "abc", binding.jsonName("URL", "website"), "example.com")
                : Map.of("external-code", "abc", "website", "example.com");
        String input = binding.isJson() ? binding.mapper.writeValueAsString(expected)
                : "<RenamedUpperCase><external-code>abc</external-code><website>example.com</website></RenamedUpperCase>";
        assertProperties(binding, binding.write(binding.read(input, type)), expected);
    }

    @Test
    public void respectFieldLevelLombokGetterOverride() throws Exception {
        Class<?> type = compile(Accessors.GETTER, Map.of(ISSUE, "DisabledGetter"), Map.of())
                .loadClass(MODEL_PACKAGE + "DisabledGetter");
        assertThatThrownBy(() -> type.getMethod("getPRIVATE_CODE")).isInstanceOf(NoSuchMethodException.class);
        Object model = Binding.JSON.read("{\"PRIVATE_CODE\":\"abc\"}", type);
        assertProperties(Binding.JSON, Binding.JSON.write(model), Map.of("PRIVATE_CODE", "abc"));
    }

    @DataProvider
    public Object[] classGetterAccess() {
        return new String[]{"PROTECTED", "NONE", "PUBLIC"};
    }

    @Test(dataProvider = "classGetterAccess")
    public void respectClassLevelLombokGetterAccess(String access) throws Exception {
        String annotation = "@lombok.Getter(lombok.AccessLevel." + access + ")";
        Class<?> type = compile(Accessors.GETTER, Map.of(ISSUE, "UpperCase"),
                Map.of(AbstractJavaCodegen.ADDITIONAL_MODEL_TYPE_ANNOTATIONS, annotation))
                .loadClass(MODEL_PACKAGE + "UpperCase");
        String getter = "getUPPER_CASE_PROPERTY_SNAKE";
        if ("NONE".equals(access)) {
            assertThatThrownBy(() -> type.getDeclaredMethod(getter)).isInstanceOf(NoSuchMethodException.class);
        } else if ("PUBLIC".equals(access)) {
            assertThat(Modifier.isPublic(type.getDeclaredMethod(getter).getModifiers())).as(getter).isTrue();
        } else {
            assertThat(Modifier.isProtected(type.getDeclaredMethod(getter).getModifiers())).as(getter).isTrue();
        }
        Object model = Binding.JSON.read("{\"UPPER_CASE_PROPERTY_SNAKE\":\"example\"}", type);
        assertProperties(Binding.JSON, Binding.JSON.write(model), Map.of("UPPER_CASE_PROPERTY_SNAKE", "example"));
    }

    @Test(dataProvider = "json")
    public void renamedCollectionsOccurOnce(Accessors accessors, Binding binding) throws Exception {
        Class<?> type = model(accessors, "Pet");
        Object pet = type.getConstructor().newInstance();
        set(pet, "Name", "Fido");
        set(pet, "PhotoUrls", List.of("photo"));
        set(pet, "Friends", List.of("Rex"));
        set(pet, "Activities", List.of("run"));
        String data = binding.write(pet);
        var json = binding.mapper.readTree(data);
        String friends = binding.jsonName("friends", "friend-pet");
        String activities = binding.jsonName("activities", "item");
        assertThat(json.has("friends") && json.has("friend-pet")).as(data).isFalse();
        assertThat(json.has("activities") && json.has("item")).as(data).isFalse();
        assertThat(json.get(friends)).as(data).isEqualTo(binding.mapper.valueToTree(List.of("Rex")));
        assertThat(json.get(activities)).as(data).isEqualTo(binding.mapper.valueToTree(List.of("run")));
        Object copy = binding.read(data, type);
        assertThat(get(copy, "Friends")).isEqualTo(List.of("Rex"));
        assertThat(get(copy, "Activities")).isEqualTo(List.of("run"));
    }

    private static void assertProductIdRoundTrip(Class<?> type, Binding binding) throws Exception {
        Object model = type.getConstructor().newInstance();
        set(model, "Id", "p1");
        String data = binding.write(model);
        if (binding.isJson()) {
            assertProperties(binding, data, Map.of(binding.jsonName("id", "productID"), "p1"));
        } else {
            Element root = root(data);
            assertThat(root.getAttribute("productID")).as(data).isEqualTo("p1");
            assertThat(children(root)).as(data).isEmpty();
        }
        assertThat(get(binding.read(data, type), "Id")).isEqualTo("p1");
    }

    @Test(dataProvider = "allBindings")
    public void renamedPropertyOccursOnce(Accessors accessors, Binding binding) throws Exception {
        assertProductIdRoundTrip(model(accessors, "RenamedPolicy"), binding);
    }

    @Test(dataProvider = "json")
    public void renamedNullableUsesJsonPropertyName(Accessors accessors, Binding binding) throws Exception {
        Class<?> type = model(accessors, "RenamedNullable");
        ObjectMapper mapper = binding.mapper.copy().registerModule(new JsonNullableModule());
        Map<String, String> expected = Map.of(binding.jsonName("user_id", "identifier"), "p1");
        Object model = mapper.readValue(mapper.writeValueAsString(expected), type);
        assertThat(get(model, "UserId")).isEqualTo(JsonNullable.of("p1"));
        assertProperties(binding, mapper.writeValueAsString(model), expected);
    }

    @Test(dataProvider = "json")
    public void renamedPropertyOmitsNull(Accessors accessors, Binding binding) throws Exception {
        Object model = model(accessors, "RenamedPolicy").getConstructor().newInstance();
        assertProperties(binding, binding.write(model), Map.of());
    }

    @Test(dataProvider = "json")
    public void renamedPropertyRejectsNull(Accessors accessors, Binding binding) throws Exception {
        Class<?> type = model(accessors, "RenamedPolicy");
        String key = binding.jsonName("id", "productID");
        assertThatThrownBy(() -> binding.read("{\"" + key + "\":null}", type)).isInstanceOf(InvalidNullException.class);
        // An unintended second property must not bypass the null policy.
        if (!"id".equals(key)) {
            assertThatThrownBy(() -> binding.read("{\"id\":null}", type))
                    .isInstanceOfAny(UnrecognizedPropertyException.class, InvalidNullException.class);
        }
    }

    @Test(dataProvider = "allBindings")
    public void renamedXmlIdRoundTrips(Accessors accessors, Binding binding) throws Exception {
        assertProductIdRoundTrip(model(accessors, "RenamedIdentity"), binding);
    }

    @Test(dataProvider = "accessors")
    public void quotedAnnotationNameDoesNotOverrideMapping(Accessors accessors) throws Exception {
        assertProductIdRoundTrip(model(accessors, "DescribedAttribute"), Binding.JAXB);
    }

    @Test
    public void preserveCustomJacksonAnnotationsOnRenamedProperties() throws Exception {
        Class<?> type = compile(Accessors.POJO, Map.of(ISSUE, "CustomJackson"), Map.of())
                .loadClass(MODEL_PACKAGE + "CustomJackson");
        Object model = Binding.JSON.read("{\"id\":\"p1\",\"tags\":[\"red\"]}", type);
        set(model, "URL", "example.com");
        assertProperties(Binding.JSON, Binding.JSON.write(model), Map.of("id", "p1", "tags", List.of("red")));
        Element xml = root(Binding.XML.write(model));
        assertThat(xml.getAttribute("productID")).isEqualTo("p1");
        assertThat(child(child(xml, "labels"), "label").getTextContent()).isEqualTo("red");
    }

    @Test(dataProvider = "xml")
    public void xmlNamesAndCollections(Accessors accessors, Binding binding) throws Exception {
        Class<?> type = model(accessors, "Pet");
        Object pet = type.getConstructor().newInstance();
        set(pet, "Id", 8L);
        set(pet, "Name", "Fido");
        set(pet, "PhotoUrls", List.of("photo"));
        set(pet, "Friends", List.of("A", "B"));
        set(pet, "Activities", List.of("run", "jump"));
        set(pet, "Status", type.getMethod("getStatus").getReturnType().getField("AVAILABLE").get(null));
        String data = binding.write(pet);
        Element root = root(data);
        assertThat(root.getLocalName()).isEqualTo("Pet");
        assertThat(root.getNamespaceURI()).isEqualTo("urn:jacksonxml");
        assertThat(root.getAttribute("name")).isEqualTo("Fido");
        Element id = child(root, "id");
        assertThat(id.getNamespaceURI()).isEqualTo("http://example.com/schema");
        assertThat(id.getTextContent()).isEqualTo("8");
        assertThat(child(root, "PetStatus").getTextContent())
                .isEqualTo(binding == Binding.JAXB ? "AVAILABLE" : "available");
        assertThat(child(child(root, "photoUrls"), "photoUrls").getTextContent()).isEqualTo("photo");
        assertThat(children(root)).extracting(Element::getLocalName)
                .doesNotContain("name", "friends", "activities", "item", "status");
        assertThat(children(root)).filteredOn(e -> "friend-pet".equals(e.getLocalName()))
                .extracting(Element::getTextContent).containsExactly("A", "B");
        List<Element> items = children(child(root, "activities-array"));
        assertThat(items).extracting(Element::getLocalName).containsExactly("item", "item");
        assertThat(items).extracting(Element::getTextContent).containsExactly("run", "jump");
        Object copy = binding.read(data, type);
        for (String property : List.of("Id", "Name", "PhotoUrls", "Friends", "Activities", "Status")) {
            assertThat(get(copy, property)).as(property).isEqualTo(get(pet, property));
        }
    }

    @Test(dataProvider = "jackson")
    public void nonNullInclusion(Accessors accessors, Binding binding) throws Exception {
        Object model = model(accessors, "OptionalNonNullable").getConstructor().newInstance();
        assertProperties(binding, binding.write(model), Map.of());
        set(model, "Value", "present");
        assertProperties(binding, binding.write(model), Map.of("value", "present"));
    }

    @Test(dataProvider = "jackson")
    public void fieldAlias(Accessors accessors, Binding binding) throws Exception {
        String data = binding.isJson() ? "{\"alias\":\"red\"}" : "<Aliased><alias>red</alias></Aliased>";
        Object model = binding.read(data, model(accessors, "Aliased"));
        assertThat(get(model, "Name")).isEqualTo("red");
        assertProperties(binding, binding.write(model), Map.of("name", "red"));
    }

    @Test(dataProvider = "jackson")
    public void rejectExplicitNull(Accessors accessors, Binding binding) throws Exception {
        Class<?> type = model(accessors, "SetterNullsManualFail");
        assertThatThrownBy(() -> binding.read(explicitNull(binding), type)).isInstanceOf(InvalidNullException.class);
    }

    @Test(dataProvider = "jackson")
    public void skipExplicitNull(Accessors accessors, Binding binding) throws Exception {
        Object model = model(accessors, "SetterNullsManualSkip").getConstructor().newInstance();
        set(model, "Value", "original");
        binding.mapper.readerForUpdating(model).readValue(explicitNull(binding));
        assertThat(get(model, "Value")).isEqualTo("original");
    }

    private static String explicitNull(Binding binding) {
        return binding.isJson() ? "{\"value\":null}"
                : "<root xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"><value xsi:nil=\"true\"/></root>";
    }

    @Test(dataProvider = "accessors")
    public void xmlIdPreservesAttribute(Accessors accessors) throws Exception {
        assertProductIdRoundTrip(model(accessors, "Product"), Binding.JAXB);
    }

    @Test(dataProvider = "accessors")
    public void adapterPreservesElementName(Accessors accessors) throws Exception {
        Class<?> type = model(accessors, "Product");
        Object product = type.getConstructor().newInstance();
        set(product, "Code", "A   B");
        String xml = Binding.JAXB.write(product);
        assertProperties(Binding.JAXB, xml, Map.of("product-code", "A   B"));
        assertThat(get(Binding.JAXB.read(xml, type), "Code")).isEqualTo("A B");
    }

    @Test(dataProvider = "accessors")
    public void customItemAndWrapperMappingsAreIndependent(Accessors accessors) throws Exception {
        Class<?> type = compile(accessors, Map.of(ISSUE, "CustomCollections"), Map.of())
                .loadClass(MODEL_PACKAGE + "CustomCollections");
        Object model = type.getConstructor().newInstance();
        set(model, "Labels", List.of("red"));
        set(model, "Codes", List.of("A"));
        set(model, "Sizes", List.of("large"));
        set(model, "Aliases", List.of("first", "second"));

        String xml = Binding.JAXB.write(model);
        Element root = root(xml);
        assertThat(root.getAttribute("names")).isEqualTo("first second");
        assertThat(children(root)).extracting(Element::getLocalName)
                .containsExactlyInAnyOrder("custom-labels", "product-codes", "custom-sizes");
        assertThat(child(child(root, "custom-labels"), "label").getTextContent()).isEqualTo("red");
        assertThat(child(child(root, "product-codes"), "custom-code").getTextContent()).isEqualTo("A");
        assertThat(child(child(root, "custom-sizes"), "custom-size").getTextContent()).isEqualTo("large");
        Object copy = Binding.JAXB.read(xml, type);
        for (String property : List.of("Labels", "Codes", "Sizes", "Aliases")) {
            assertThat(get(copy, property)).as(property).isEqualTo(get(model, property));
        }
    }

    @Test(dataProvider = "allBindings")
    public void integerAdditionalProperties(Accessors accessors, Binding binding) throws Exception {
        checkAdditionalProperties(accessors, binding, "AdditionalPropertiesInteger", Integer.class, "age", 8);
    }

    @Test(dataProvider = "allBindings")
    public void untypedAdditionalProperties(Accessors accessors, Binding binding) throws Exception {
        checkAdditionalProperties(accessors, binding, "AdditionalPropertiesAnyType", Object.class, "age", 8);
    }

    @Test(dataProvider = "allBindings")
    public void literalAdditionalPropertiesKey(Accessors accessors, Binding binding) throws Exception {
        checkAdditionalProperties(accessors, binding, "AdditionalPropertiesAnyType", Object.class, "additionalProperties", "literal");
    }

    private void checkAdditionalProperties(Accessors accessors, Binding binding, String modelName,
                                           Class<?> valueType, String key, Object value) throws Exception {
        Class<?> type = model(accessors, modelName);
        Object model = type.getConstructor().newInstance();
        set(model, "Name", "Fido");
        type.getMethod("putAdditionalProperty", String.class, valueType).invoke(model, key, value);
        String data = binding.write(model);
        if (binding == Binding.JAXB) {
            Element root = root(data);
            assertThat(children(root)).extracting(Element::getLocalName)
                    .containsExactlyInAnyOrder("name", "additionalProperties");
            Element entry = child(child(root, "additionalProperties"), "entry");
            assertThat(child(entry, "key").getTextContent()).isEqualTo(key);
            assertThat(child(entry, "value").getTextContent()).isEqualTo(value.toString());
        } else {
            assertProperties(binding, data, Map.of("name", "Fido", key, value));
        }
        Object copy = binding.read(data, type);
        assertThat(get(copy, "Name")).isEqualTo("Fido");
        // Untyped XML scalars have no numeric type information in Jackson's flattened form.
        Object expected = valueType == Object.class && binding.mapper instanceof XmlMapper ? value.toString() : value;
        assertThat(get(copy, "AdditionalProperties")).isEqualTo(Map.of(key, expected));
    }

    @Test
    public void existingFieldWorkaround() throws Exception {
        checkWorkaround(Accessors.POJO, "FieldWorkaround");
    }

    @Test
    public void setterWorkaroundWithLombok() throws Exception {
        checkWorkaround(Accessors.SETTER, "SetterWorkaround");
    }

    private void checkWorkaround(Accessors accessors, String name) throws Exception {
        Class<?> type = compile(accessors, Map.of(ISSUE, name), Map.of()).loadClass(MODEL_PACKAGE + name);
        Object model = type.getConstructor().newInstance();
        set(model, "Name", "red");
        String xml = Binding.JAXB.write(model);
        assertProperties(Binding.JAXB, xml, Map.of("name", "red"));
        assertThat(get(Binding.JAXB.read(xml, type), "Name")).isEqualTo("red");
    }

    @Test
    public void modelNamedXmlTransient() throws Exception {
        ClassLoader loader = compile(Accessors.POJO, Map.of(ISSUE, "XmlTransient,UpperCase"), Map.of());
        loader.loadClass(MODEL_PACKAGE + "XmlTransient");
        loader.loadClass(MODEL_PACKAGE + "UpperCase");
    }

    @Test
    public void nullableWithoutWrapper() throws Exception {
        ClassLoader loader = compile(Accessors.POJO, Map.of(POLICIES, "OptionalNullable"),
                Map.of(CodegenConstants.OPENAPI_NULLABLE, false));
        Class<?> type = loader.loadClass(MODEL_PACKAGE + "OptionalNullable");
        Object model = type.getConstructor().newInstance();
        set(model, "Value", "text");
        for (Binding binding : Binding.values()) {
            String data = binding.write(model);
            assertProperties(binding, data, Map.of("value", "text"));
            assertThat(get(binding.read(data, type), "Value")).isEqualTo("text");
        }
    }

    @Test
    public void xmlDisabled() throws Exception {
        ClassLoader loader = compile(Accessors.POJO, Map.of(ISSUE, "Aliased", POLICIES, "OptionalNonNullable"),
                Map.of(CodegenConstants.WITH_XML, false));
        for (Binding binding : List.of(Binding.JSON, Binding.JSON_JAXB)) {
            Object aliased = binding.read("{\"alias\":\"red\"}", loader.loadClass(MODEL_PACKAGE + "Aliased"));
            assertProperties(binding, binding.write(aliased), Map.of("name", "red"));
            Object empty = loader.loadClass(MODEL_PACKAGE + "OptionalNonNullable").getConstructor().newInstance();
            assertProperties(binding, binding.write(empty), Map.of());
        }
    }

    @Test
    public void jacksonOptionalAndNullableValues() throws Exception {
        ClassLoader loader = compile(Accessors.POJO, Map.of(POLICIES, "OptionalNonNullable,OptionalNullable"),
                Map.of(CodegenConstants.OPENAPI_NULLABLE, true, SpringCodegen.USE_OPTIONAL, true));
        for (Binding binding : List.of(Binding.JSON, Binding.JSON_JAXB, Binding.XML, Binding.XML_JAXB)) {
            ObjectMapper mapper = binding.mapper.copy()
                    .registerModule(new Jdk8Module()).registerModule(new JsonNullableModule());
            String data = binding.isJson() ? "{\"value\":\"text\"}" : "<root><value>text</value></root>";
            Object optional = mapper.readValue(data, loader.loadClass(MODEL_PACKAGE + "OptionalNonNullable"));
            assertThat(get(optional, "Value")).isEqualTo(Optional.of("text"));
            assertProperties(binding, mapper.writeValueAsString(optional), Map.of("value", "text"));
            Object nullable = mapper.readValue(data, loader.loadClass(MODEL_PACKAGE + "OptionalNullable"));
            assertThat(get(nullable, "Value")).isEqualTo(JsonNullable.of("text"));
            assertProperties(binding, mapper.writeValueAsString(nullable), Map.of("value", "text"));
        }
    }
}
