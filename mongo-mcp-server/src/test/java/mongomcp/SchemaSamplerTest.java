package mongomcp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import mongomcp.schema.SchemaSampler;
import mongomcp.schema.SchemaSampler.Field;
import org.bson.Document;
import org.junit.jupiter.api.Test;

class SchemaSamplerTest {

    @Test
    void findsNestedFieldsTypesAndHowOftenTheyAppear() {
        List<Document> sample = List.of(
                Document.parse("{\"name\": \"Asha\", \"chips\": 500, \"seat\": {\"table\": 1}, "
                        + "\"hands\": [{\"won\": true}]}"),
                Document.parse("{\"name\": \"Ravi\", \"chips\": 250.5, \"tags\": [\"vip\"]}"));

        Map<String, Field> fields = SchemaSampler.describe(sample).stream()
                .collect(Collectors.toMap(Field::path, f -> f));

        assertEquals(List.of("string"), fields.get("name").types());
        assertEquals(100.0, fields.get("name").percent());
        assertEquals(List.of("double", "int"), fields.get("chips").types());
        assertEquals(List.of("int"), fields.get("seat.table").types());
        assertEquals(50.0, fields.get("seat.table").percent());
        assertEquals(List.of("bool"), fields.get("hands[].won").types());
        assertEquals(List.of("string"), fields.get("tags[]").types());
    }
}
