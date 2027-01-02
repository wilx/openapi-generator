import example.model.Test;
import example.model.TestB;
import io.micronaut.context.ApplicationContext;
import io.micronaut.core.type.Argument;
import io.micronaut.json.JsonMapper;

public class SerdeProbe {
    public static void main(String[] args) throws Exception {
        try (ApplicationContext context = ApplicationContext.run()) {
            JsonMapper mapper = context.getBean(JsonMapper.class);
            Argument<Test> type = Argument.of(Test.class);
            Test value = mapper.readValue("{\"type\":\"B\",\"keyB\":\"hello\"}", type);
            Test copy = mapper.readValue(mapper.writeValueAsBytes(type, value), type);
            Object item = args[0].equals("wrapper") ? Test.class.getMethod("getActualInstance").invoke(copy) : copy;
            if (!(item instanceof TestB) || !"hello".equals(((TestB) item).getKeyB())) {
                throw new AssertionError(copy);
            }
        }
    }
}
