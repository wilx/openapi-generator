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
            if (!(copy.getActualInstance() instanceof TestB) || !"hello".equals(copy.getTestB().getKeyB())) {
                throw new AssertionError(copy);
            }
        }
    }
}
