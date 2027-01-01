package org.openapitools.codegen.cmd;

import org.testng.annotations.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.testng.Assert.assertEquals;
import static org.testng.Assert.assertTrue;

public class ValidateTest {
    @Test
    public void oneOfOverlapIsAdvisoryWithoutRecommendations() throws IOException, InterruptedException {
        Path input = Files.createTempFile("overlap", ".yaml");
        Path output = Files.createTempFile("validation", ".log");
        try {
            Files.writeString(input, "openapi: 3.0.1\ninfo: {title: Test, version: '1'}\npaths: {}\n"
                    + "components:\n  schemas:\n    Amount: {oneOf: [{type: number}, {type: integer}]}\n"
                    + "    Restricted: {allOf: [{oneOf: [{enum: [A]}, {enum: [B]}]}, {enum: [C]}]}\n"
                    + "    Flags:\n      oneOf:\n"
                    + "        - {type: object, properties: {flag: {type: boolean}}}\n"
                    + "        - {type: object, properties: {flag: {enum: [true]}}}\n"
                    + "        - {type: object, properties: {flag: {enum: [false]}}}\n");
            for (boolean enabled : new boolean[]{true, false}) {
                Process process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-Dfile.encoding=UTF-8", // Match Files.readString when the platform default differs.
                        "-Dopenapi.generator.rule.oneof-overlap=" + enabled,
                        "-cp", System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                        "org.openapitools.codegen.OpenAPIGenerator", "validate", "-i", input.toString())
                        .redirectOutput(output.toFile()).redirectErrorStream(true).start();
                try {
                    assertTrue(process.waitFor(30, TimeUnit.SECONDS), "Validation timed out");
                    String log = Files.readString(output);
                    assertEquals(process.exitValue(), 0, log);
                    assertEquals(log.contains("#/components/schemas/Amount/oneOf proven overlap"), enabled, log);
                    assertEquals(log.replaceAll("\\s+", " ").contains("no value satisfies"), enabled, log);
                    assertEquals(log.split("/Restricted/allOf/0/oneOf", -1).length - 1, enabled ? 1 : 0, log);
                    assertEquals(log.split("/Flags/oneOf", -1).length - 1, enabled ? 1 : 0, log);
                    assertEquals(log.replaceAll("\\s+", " ").contains("/flag = true implies 1"), enabled, log);
                } finally {
                    if (process.isAlive()) {
                        process.destroyForcibly().waitFor();
                    }
                }
            }
        } finally {
            Files.deleteIfExists(input);
            Files.deleteIfExists(output);
        }
    }
}
