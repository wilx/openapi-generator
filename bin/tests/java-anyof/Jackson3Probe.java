import example.model.Test;
import example.model.TestB;
import tools.jackson.databind.json.JsonMapper;

public class Jackson3Probe {
    public static void main(String[] args) throws Exception {
        JsonMapper mapper = JsonMapper.builder().build();
        Test union = mapper.readValue("{\"type\":\"B\",\"keyB\":\"hello\"}", Test.class);
        byte[] wire = mapper.writerFor(Test.class).writeValueAsBytes(union);
        Test copy = mapper.readValue(wire, Test.class);
        Object item = args[0].equals("wrapper") ? Test.class.getMethod("getActualInstance").invoke(copy) : copy;
        if (!(item instanceof TestB) || !"hello".equals(((TestB) item).getKeyB())) {
            throw new AssertionError(copy);
        }
    }
}
