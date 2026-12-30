package org.openapitools.codegen.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.apache.commons.io.file.PathUtils;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;

import static org.testng.Assert.assertEquals;

public class MergedSpecBuilderSerializationTest {

    private static final Path FIXTURES = Path.of("src/test/resources/bugs/mergerTest");

    @DataProvider
    public Object[][] versionsAndFormats() {
        return new Object[][]{
                {"3.0.3", "yaml"},
                {"3.0.3", "json"},
                {"3.1.0", "yaml"},
                {"3.1.0", "json"}
        };
    }

    @Test(dataProvider = "versionsAndFormats")
    public void shouldPreserveSchemaTypesInDeepMerge(String version, String format) throws IOException {
        ObjectMapper mapper = "json".equals(format) ? new ObjectMapper() : new ObjectMapper(new YAMLFactory());
        Path dir = Files.createTempDirectory("deep-merge-types");
        try {
            for (String name : List.of("spec1." + format, "spec2." + format)) {
                ObjectNode spec = mapper.readValue(Files.readString(FIXTURES.resolve(name)), ObjectNode.class);
                spec.put("openapi", version);
                Files.writeString(dir.resolve(name), mapper.writeValueAsString(spec));
            }

            String mergedFile = new MergedSpecBuilder(dir.toString(), "_merged")
                    .withMergeMode(MergedSpecBuilder.MergeMode.DEEP)
                    .buildMergedSpec();

            JsonNode merged = mapper.readTree(Files.readString(Path.of(mergedFile)));
            assertEquals(merged.path("openapi").textValue(), version);
            JsonNode operation = merged.path("paths").path("/spec1/complex/{param1}/path").path("get");
            assertEquals(operation.at("/parameters/0/schema/type").textValue(), "string");
            assertEquals(operation.at("/responses/200/content/application~1json/schema/$ref").textValue(),
                    "#/components/schemas/Spec1Model");
            assertEquals(merged.at("/components/schemas/Spec1Model/properties/spec1Field/type").textValue(), "string");
            assertEquals(merged.at("/components/schemas/Spec2Model/properties/spec2Field/type").textValue(), "number");
        } finally {
            PathUtils.deleteDirectory(dir);
        }
    }

    @Test
    public void shouldPreserveOpenApi31ComponentTypesWithExplicitInputFiles() throws IOException {
        Path spec = FIXTURES.resolve("spec-31-types.yaml").toAbsolutePath();
        Path output = Files.createTempDirectory("deep-merge-components");
        try {
            String mergedFile = new MergedSpecBuilder(List.of(spec.toString()), output.toString(), "merged")
                    .withMergeMode(MergedSpecBuilder.MergeMode.DEEP)
                    .buildMergedSpec();

            ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
            JsonNode merged = mapper.readTree(Files.readString(Path.of(mergedFile)));
            JsonNode example = merged.at("/components/schemas/Example");
            assertEquals(example.path("type").textValue(), "object");
            assertEquals(example.at("/properties/id/type").textValue(), "integer");
            assertEquals(example.at("/properties/id/format").textValue(), "int64");
            assertEquals(mapper.treeToValue(example.at("/properties/message/type"), Set.class), Set.of("string", "null"));
        } finally {
            PathUtils.deleteDirectory(output);
        }
    }
}
