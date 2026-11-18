package dk.rrhub.madplan.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dk.rrhub.madplan.model.Unit;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Vælg selv" (trin 7d): Jackson ser kun ét felt {@code choosable}, og et manglende felt er null (ikke false). */
class RecipeIngredientRequestTest {

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void serialiseresMedÉtChoosableFeltOgLæsesIgen() throws Exception {
        RecipeIngredientRequest request = new RecipeIngredientRequest("500 g skinke", "Fyld", null,
                new BigDecimal("500"), Unit.G, null, "skinke", null, null, List.of(), null, true);
        JsonNode tree = json.readTree(json.writeValueAsString(request));
        assertTrue(tree.get("choosable").asBoolean());
        assertFalse(tree.has("inChoosableGroup"));

        RecipeIngredientRequest back = json.readValue("""
                {"rawText": "500 g skinke", "group": "Fyld", "name": "skinke", "choosable": true}""",
                RecipeIngredientRequest.class);
        assertEquals(Boolean.TRUE, back.choosable());
        assertTrue(back.toData().choosable());
    }

    @Test
    void manglendeChoosableErNull() throws Exception {
        RecipeIngredientRequest back = json.readValue("{\"rawText\": \"salt\", \"name\": \"salt\"}",
                RecipeIngredientRequest.class);
        assertNull(back.choosable());
        assertFalse(back.inChoosableGroup());
    }
}
