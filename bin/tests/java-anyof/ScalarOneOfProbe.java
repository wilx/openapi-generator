import example.ApiClient;
import example.model.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** Compiled against both Jackson generations and the real Spring RestClient. */
public class ScalarOneOfProbe extends ApiClient {
    public static void main(String[] args) throws Exception {
        new ScalarOneOfProbe().check(args[0].equals("wrapper"));
    }

    private void check(boolean records) throws Exception {
        equal(LogsGroupBy.class.isRecord(), records);
        var total = LogsGroupBy.class.getMethod(records ? "total" : "getTotal");
        // The Jackson 2 client passes a copy of the default mapper to the HTTP converter.
        for (var json : List.of(createDefaultMapper(null), mapper)) {
            for (var expected : List.of(new LogsGroupByTotal(false), new LogsGroupByTotal(true),
                    new LogsGroupByTotal("false"), new LogsGroupByTotal("bucket"), new LogsGroupByTotal(1.25))) {
                String token = json.writeValueAsString(expected.getActualInstance());
                String wire = "{\"total\":" + token + "}";
                equal(json.writeValueAsString(expected), token);
                var group = json.readValue(wire, LogsGroupBy.class);
                equal(total.invoke(group), expected);
                equal(json.writeValueAsString(group), wire);
                var required = json.readValue(wire, RequiredGroup.class);
                equal(json.valueToTree(required).get("total"), json.readTree(token));
            }
            var missing = json.readValue("{}", LogsGroupBy.class);
            equal(total.invoke(missing), null);
            equal(json.writeValueAsString(missing), "{}");
            equal(json.readValue("null", NullableLabel.class), null);
            equal(json.readValue("null", Ratio.class), null);
            equal(json.readValue("false", FlagOrText.class).getBoolean(), false);
            equal(json.readValue("\"false\"", FlagOrText.class).getString(), "false");
            rejects(() -> json.readValue("1", FlagOrText.class));
            equal(json.writeValueAsString(new NullableLabel((Long) null)), "null");
            var explicit = json.readValue("{\"total\":true,\"label\":null}", RequiredGroup.class);
            equal(json.valueToTree(explicit).get("label").isNull(), true);
            if (!records) {
                var absent = json.readValue("{\"total\":true}", RequiredGroup.class);
                equal(json.valueToTree(absent).has("label"), false);
            }
            String decimal = "123456789012345678901234567890.000000000000000001";
            equal(json.readValue(decimal, ExactAmount.class).getBigDecimal(), new BigDecimal(decimal));
            equal(json.writeValueAsString(new ExactAmount(new BigDecimal(decimal))), decimal);
            equal(json.readValue("9223372036854775807", NullableLabel.class).getLong(), Long.MAX_VALUE);
            equal(json.readValue("1.0", BoundedCount.class).getInteger(), 1);
            equal(json.readValue("-1", SplitCount.class), new SplitCount(-1));
            equal(json.readValue("1", SplitCount.class), new SplitCount(1));
            rejects(() -> json.readValue("0", SplitCount.class));
            equal(json.readValue("0.5", Ratio.class).getFloat(), 0.5f);
            equal(json.readValue("1.25", OneNumber.class).getDouble(), 1.25);
            for (String token : List.of("null", "[]", "{}", "1e309", "1e-500")) {
                rejects(() -> json.readValue("{\"total\":" + token + "}", LogsGroupBy.class));
            }
            for (String token : List.of("1", "1.0", "1e2", "2147483648", "false", "\"1.5\"")) {
                rejects(() -> json.readValue(token, OneNumber.class));
            }
            rejects(() -> json.readValue("9223372036854775808", NullableLabel.class));
            rejects(() -> json.readValue("1e39", Ratio.class));
            rejects(() -> json.readValue("0", BoundedCount.class));
            rejects(() -> json.readValue("11", BoundedCount.class));
            rejects(() -> json.readValue("1.5", BoundedCount.class));
            rejects(() -> json.writeValueAsString(new LogsGroupByTotal()));
            rejects(() -> new LogsGroupByTotal(Double.NaN));
            rejects(() -> new OneNumber(1.0));
            rejects(() -> new OneNumber(1));
            if (records) {
                // In explicit anyOf wrapper mode an integral value may match both branches.
                equal(json.writeValueAsString(json.readValue("1", AnyNumber.class)), "1");
            }
        }
    }

    private static void equal(Object actual, Object expected) {
        if (!Objects.equals(actual, expected)) {
            throw new AssertionError("Expected " + expected + ", got " + actual);
        }
    }

    private interface Operation {
        void run() throws Exception;
    }

    private static void rejects(Operation operation) throws Exception {
        try {
            operation.run();
        } catch (IllegalArgumentException expected) {
            return;
        } catch (Exception e) {
            if (e.getClass().getName().contains("jackson.")) {
                return;
            }
            throw e;
        }
        throw new AssertionError("Expected rejection");
    }
}
