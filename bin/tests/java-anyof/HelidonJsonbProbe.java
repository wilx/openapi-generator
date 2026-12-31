import example.model.Test;
import example.model.TestB;
import jakarta.json.bind.JsonbBuilder;
import jakarta.json.bind.spi.JsonbProvider;

public class HelidonJsonbProbe {
    public static void main(String[] args) throws Exception {
        String mode = args[0];
        // Use the provider from the generated Helidon SE project. The generator tests use Yasson 3.
        var provider = JsonbProvider.provider().getClass().getProtectionDomain().getCodeSource().getLocation();
        if (!provider.getPath().endsWith("/yasson-2.0.4.jar")) {
            throw new AssertionError("Expected Yasson 2.0.4, loaded " + provider);
        }

        try (var jsonb = JsonbBuilder.create()) {
            // Select the second alternative so always picking the first cannot pass.
            String wire = "{\"type\":\"B\",\"keyB\":\"hello\"}";
            assertTestB(jsonb.fromJson(wire, TestB.class));
            Test value = jsonb.fromJson(wire, Test.class);
            assertTestB(unwrap(value, mode));
            Test copy = jsonb.fromJson(jsonb.toJson(value), Test.class);
            assertTestB(unwrap(copy, mode));
        }
    }

    private static Object unwrap(Test value, String mode) throws ReflectiveOperationException {
        return "wrapper".equals(mode) ? Test.class.getMethod("getActualInstance").invoke(value) : value;
    }

    private static void assertTestB(Object value) {
        if (!(value instanceof TestB item) || !"B".equals(item.getType().toString()) || !"hello".equals(item.getKeyB())) {
            throw new AssertionError("Expected TestB with type B and keyB hello, got " + value);
        }
    }
}
