package dk.rrhub.madplan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dk.rrhub.core.security.HouseholdMemberConverter;
import dk.rrhub.core.security.HouseholdMembers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Del-opskrifter (trin 6h) mod en rigtig PostgreSQL: gem og hent med {@code components}, forhåndsvisningen,
 * indkøbslisten med rester, 409 ved sletning, databasens regler og to samtidige PUT, der ellers ville give to niveauer.
 * Desuden samme ingrediens ved flere trin (tabellen step_ingredient): gem, hent, ret og slet.
 *
 * <p><b>Kører kun mod en engangsdatabase</b>, når {@code RRHUB_TEST_DATABASE_URL} er sat (se README og
 * ShoppingListDatabaseTest). Testen sletter planer, opskrifter og varer. Alle data er opdigtede.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RRHUB_TEST_DATABASE_URL", matches = "jdbc:postgresql:.+")
class RecipeComponentDatabaseTest {

    private static final String WEEK = "/api/weeks/2026-11-09";

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("RRHUB_TEST_DATABASE_URL"));
        registry.add("spring.datasource.username", () -> env("RRHUB_TEST_DATABASE_USER", "rrhub_test"));
        registry.add("spring.datasource.password", () -> env("RRHUB_TEST_DATABASE_PASSWORD", "rrhub_test"));
        registry.add("rrhub.household-members", () -> "user_test1:A,user_test2:B");
        registry.add("clerk.publishable-key", () -> "pk_test_bm9ibGUtZm94LTEyLmNsZXJrLmFjY291bnRzLmRldiQ");
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }

    @Autowired
    private MockMvc mvc;

    @Autowired
    private HouseholdMembers members;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private ObjectMapper json;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private int household;
    private int guacamole;
    private int avocado;
    private int hvidloeg;
    private int lime;

    @BeforeEach
    void setUp() {
        household = jdbc.queryForObject("SELECT id FROM household ORDER BY id LIMIT 1", Integer.class);
        jdbc.update("DELETE FROM shopping_list_line");
        jdbc.update("DELETE FROM shopping_list");
        jdbc.update("DELETE FROM plan_meal");
        jdbc.update("DELETE FROM week_plan");
        // Del-opskriftslinjerne først: component_recipe_id er RESTRICT
        jdbc.update("DELETE FROM recipe_ingredient WHERE component_recipe_id IS NOT NULL");
        jdbc.update("DELETE FROM recipe");
        jdbc.update("DELETE FROM item_alias");
        jdbc.update("DELETE FROM item WHERE household_id <> ? OR name <> 'Vand'", household);
        jdbc.update("DELETE FROM app_user WHERE household_id <> ?", household);
        jdbc.update("DELETE FROM department WHERE household_id <> ?", household);
        jdbc.update("DELETE FROM household WHERE id <> ?", household);

        int groent = jdbc.queryForObject("SELECT id FROM department WHERE household_id = ? AND name = 'Frugt & grønt'",
                Integer.class, household);
        int kolonial = jdbc.queryForObject("SELECT id FROM department WHERE household_id = ? AND name = 'Kolonial'",
                Integer.class, household);
        avocado = item("Testavocado", groent, false);
        hvidloeg = item("Testhvidløg", groent, false);
        lime = item("Testlime", groent, false);
        int salt = item("Testsalt", kolonial, true);

        // Guacamole til 4: 3 avocado, 2 fed hvidløg, 1 lime og salt (basisvare)
        guacamole = recipe("Guacamole", 4);
        jdbc.update("INSERT INTO recipe_step (recipe_id, position, text) VALUES (?, 0, 'Mos testavocadoen.')",
                guacamole);
        ingredient(guacamole, 0, "Testavocado", avocado, "3", "STK", null);
        ingredient(guacamole, 1, "Testhvidløg", hvidloeg, "2", null, "fed");
        ingredient(guacamole, 2, "Testlime", lime, "1", "STK", null);
        ingredient(guacamole, 3, "Testsalt", salt, null, null, null);
    }

    // ---------- Hjælpere ----------

    private int item(String name, int department, boolean staple) {
        return jdbc.queryForObject("""
                INSERT INTO item (household_id, name, department_id, unit, is_staple) VALUES (?, ?, ?, 'STK', ?)
                RETURNING id""", Integer.class, household, name, department, staple);
    }

    private int recipe(String name, int servings) {
        return jdbc.queryForObject("INSERT INTO recipe (household_id, name, servings) VALUES (?, ?, ?) RETURNING id",
                Integer.class, household, name, servings);
    }

    private void ingredient(int recipeId, int position, String name, Integer itemId, String amount, String unit,
                            String unitLabel) {
        jdbc.update("""
                INSERT INTO recipe_ingredient (recipe_id, position, raw_text, name, item_id, amount, unit, unit_label)
                VALUES (?, ?, ?, ?, ?, CAST(? AS NUMERIC), ?, ?)""",
                recipeId, position, name, name, itemId, amount, unit, unitLabel);
    }

    private RequestPostProcessor as(String subject) {
        return jwt().jwt(j -> j.subject(subject)).authorities(new HouseholdMemberConverter(members)::authorities);
    }

    private MvcResult perform(MockHttpServletRequestBuilder request, String body) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request.with(as("user_test1"))).andReturn();
    }

    private static JsonNode expect(int status, MvcResult result, ObjectMapper json) throws Exception {
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(status, result.getResponse().getStatus(), body);
        return body.isEmpty() ? null : json.readTree(body);
    }

    private JsonNode expect(int status, MvcResult result) throws Exception {
        return expect(status, result, json);
    }

    /** En opskrift til {@code servings} med en del-opskriftslinje ("1 portion …") pr. id i {@code components}. */
    private static String recipeBody(String name, int servings, String times, int... components) {
        List<String> lines = new ArrayList<>();
        for (int component : components) {
            lines.add("""
                    {"choosable": false, "rawText": "%s portion del", "amount": %s, "unitLabel": "portion", "name": "del",
                     "componentRecipeId": %d, "stepIndexes": [0]}""".formatted(times, times, component));
        }
        return """
                {"name": "%s", "servings": %d, "steps": [{"text": "Server med delen."}],
                 "ingredients": [%s]}""".formatted(name, servings, String.join(",", lines));
    }

    private int create(String body) throws Exception {
        return expect(201, perform(post("/api/recipes"), body)).get("id").asInt();
    }

    private static JsonNode line(JsonNode list, String name) {
        for (JsonNode department : list.get("departments")) {
            for (JsonNode line : department.get("lines")) {
                if (name.equals(line.get("name").asText())) {
                    return line;
                }
            }
        }
        return null;
    }

    // ---------- Samme ingrediens ved flere trin (step_ingredient) ----------

    @Test
    void ingrediensVedFlereTrinGemmesRettesOgSlettesMedSineKoblinger() throws Exception {
        String body = """
                {"name": "Testgryde", "servings": 2,
                 "steps": [{"text": "Hak testavocadoen."}, {"text": "Steg testavocadoen med testlime."}],
                 "ingredients": [
                   {"choosable": false, "rawText": "1 testavocado", "amount": 1, "unit": "STK", "name": "testavocado", "itemId": %d,
                    "stepIndexes": [1, 0, 1]},
                   {"choosable": false, "rawText": "1 testlime", "amount": 1, "unit": "STK", "name": "testlime", "itemId": %d,
                    "stepIndexes": [1]}
                 ]}""".formatted(avocado, lime);
        int gryde = create(body);
        String links = """
                SELECT count(*) FROM step_ingredient si JOIN recipe_ingredient ri ON ri.id = si.ingredient_id
                WHERE ri.recipe_id = ?""";
        assertEquals(3, jdbc.queryForObject(links, Integer.class, gryde)); // samme trin to gange er én kobling

        JsonNode detail = expect(200, perform(get("/api/recipes/" + gryde), null));
        JsonNode avocadoLine = detail.get("ingredients").get(0);
        assertEquals("[0,1]", avocadoLine.get("stepIndexes").toString());
        assertEquals("[1]", detail.get("ingredients").get(1).get("stepIndexes").toString());
        int avocadoId = avocadoLine.get("id").asInt();
        assertEquals("[" + avocadoId + "]", detail.get("steps").get(0).get("ingredientIds").toString());
        assertEquals(2, detail.get("steps").get(1).get("ingredientIds").size());
        // De fede ord findes ved begge trin
        assertEquals(1, detail.get("steps").get(0).get("mentions").size());
        assertEquals(2, detail.get("steps").get(1).get("mentions").size());

        // PUT erstatter trin og koblinger i én transaktion
        String changed = """
                {"name": "Testgryde", "servings": 2,
                 "steps": [{"text": "Hak testavocadoen."}, {"text": "Pres testlimen."}, {"text": "Bland det hele."}],
                 "ingredients": [
                   {"choosable": false, "rawText": "1 testavocado", "amount": 1, "unit": "STK", "name": "testavocado", "itemId": %d,
                    "stepIndexes": [0, 2]},
                   {"choosable": false, "rawText": "1 testlime", "amount": 1, "unit": "STK", "name": "testlime", "itemId": %d,
                    "stepIndexes": []}
                 ]}""".formatted(avocado, lime);
        JsonNode updated = expect(200, perform(put("/api/recipes/" + gryde), changed));
        assertEquals("[0,2]", updated.get("ingredients").get(0).get("stepIndexes").toString());
        assertEquals("[]", updated.get("ingredients").get(1).get("stepIndexes").toString());
        assertEquals(2, jdbc.queryForObject(links, Integer.class, gryde));
        JsonNode reread = expect(200, perform(get("/api/recipes/" + gryde), null));
        assertEquals("[0,2]", reread.get("ingredients").get(0).get("stepIndexes").toString());

        // Et trin uden for listen giver 400 ved feltet og ændrer intet
        JsonNode error = expect(400, perform(put("/api/recipes/" + gryde), changed.replace("[0, 2]", "[0, 3]")));
        assertEquals("Trinnet findes ikke.", error.get("fields").get("ingredients[0].stepIndexes").asText());
        assertEquals(2, jdbc.queryForObject(links, Integer.class, gryde));

        // Slettes opskriften, forsvinder koblingerne med (CASCADE)
        expect(204, perform(delete("/api/recipes/" + gryde), null));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM step_ingredient", Integer.class));
    }

    @Test
    void databasenSletterKoblingenMedTrinnetEllerIngrediensen() {
        int gryde = recipe("Testgryde", 2);
        int step0 = jdbc.queryForObject(
                "INSERT INTO recipe_step (recipe_id, position, text) VALUES (?, 0, 'Hak.') RETURNING id",
                Integer.class, gryde);
        int step1 = jdbc.queryForObject(
                "INSERT INTO recipe_step (recipe_id, position, text) VALUES (?, 1, 'Steg.') RETURNING id",
                Integer.class, gryde);
        ingredient(gryde, 0, "Testavocado", avocado, "1", "STK", null);
        int ingredientId = jdbc.queryForObject("SELECT id FROM recipe_ingredient WHERE recipe_id = ?", Integer.class,
                gryde);
        jdbc.update("INSERT INTO step_ingredient (step_id, ingredient_id) VALUES (?, ?), (?, ?)",
                step0, ingredientId, step1, ingredientId);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO step_ingredient (step_id, ingredient_id) VALUES (?, ?)", step0, ingredientId));

        jdbc.update("DELETE FROM recipe_step WHERE id = ?", step0);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM step_ingredient WHERE ingredient_id = ?",
                Integer.class, ingredientId));
        jdbc.update("DELETE FROM recipe_ingredient WHERE id = ?", ingredientId);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM step_ingredient WHERE step_id = ?",
                Integer.class, step1));
    }

    // ---------- Gem, hent og forhåndsvisning ----------

    @Test
    void retMedDelOpskriftGemmesOgHentesMedComponents() throws Exception {
        int tacos = create(recipeBody("Testtacos", 2, "1", guacamole));

        assertEquals("portion", jdbc.queryForObject(
                "SELECT unit_label FROM recipe_ingredient WHERE recipe_id = ?", String.class, tacos));
        JsonNode detail = expect(200, perform(get("/api/recipes/" + tacos), null));
        JsonNode line = detail.get("ingredients").get(0);
        assertEquals(guacamole, line.get("componentRecipeId").asInt());
        assertEquals("Guacamole", line.get("componentRecipeName").asText());
        assertEquals(0, detail.get("unknownCount").asInt());
        JsonNode component = detail.get("components").get(0);
        assertEquals(guacamole, component.get("recipeId").asInt());
        assertEquals(4, component.get("servings").asInt());
        assertEquals(4, component.get("ingredients").size());
        assertEquals("Mos testavocadoen.", component.get("steps").get(0).get("text").asText());

        // Listen tæller ikke del-opskriften som ukendt
        JsonNode list = expect(200, perform(get("/api/recipes"), null));
        for (JsonNode summary : list) {
            assertEquals(0, summary.get("unknownCount").asInt(), summary.toString());
        }
    }

    @Test
    void forhåndsvisningenFinderHusstandensOpskrift() throws Exception {
        JsonNode parsed = expect(200, perform(post("/api/recipes/parse"),
                "{\"ingredientsText\": \"1 portion guacamole\\n1 portion testris\", \"stepsText\": \"\"}"));
        JsonNode first = parsed.get("ingredients").get(0);
        assertEquals(guacamole, first.get("componentRecipeId").asInt());
        assertEquals("Guacamole", first.get("componentRecipeName").asText());
        assertTrue(first.get("matchedAliasId").isNull());
        assertTrue(parsed.get("ingredients").get(1).get("componentRecipeId").isNull());
        assertEquals(1, parsed.get("unknownCount").asInt());
    }

    // ---------- Indkøbslisten ----------

    @Test
    void indkøbslistenFolderDelOpskriftenUdMedRester() throws Exception {
        int tacos = create(recipeBody("Testtacos", 2, "1", guacamole));
        expect(200, perform(put(WEEK + "/days/1"), "{\"persons\": 2, \"recipeId\": " + tacos + "}"));
        expect(200, perform(put(WEEK + "/days/2"), "{\"persons\": 2, \"leftoversFromDay\": 1}"));

        // 1 × (2 + 2) / 2 = 2 gange guacamolen; salt er basisvare
        JsonNode list = expect(200, perform(get(WEEK + "/shopping-list"), null));
        assertEquals("6 stk", line(list, "Testavocado").get("amountText").asText());
        assertEquals("4 fed", line(list, "Testhvidløg").get("amountText").asText());
        assertEquals("2 stk", line(list, "Testlime").get("amountText").asText());
        assertNull(line(list, "Testsalt"));
        assertNull(line(list, "del"));
        assertEquals("Testtacos", line(list, "Testavocado").get("recipeNames").asText());

        // En ændring i del-opskriften slår igennem ved "Opdater liste"
        jdbc.update("UPDATE recipe_ingredient SET amount = 4 WHERE recipe_id = ? AND item_id = ?", guacamole, avocado);
        expect(200, perform(post(WEEK + "/shopping-list/regenerate"), null));
        list = expect(200, perform(get(WEEK + "/shopping-list"), null));
        assertEquals("8 stk", line(list, "Testavocado").get("amountText").asText());
    }

    // ---------- "Vælg selv"-grupper (trin 7d) ----------

    @Test
    void vælgSelvGruppeGemmesHentesOgTællerKunDagensValg() throws Exception {
        String body = """
                {"name": "Testpizza", "servings": 2, "steps": [{"text": "Fordel fyldet."}],
                 "ingredients": [
                   {"choosable": true, "rawText": "1 testavocado", "group": "Fyld", "amount": 1, "unit": "STK",
                    "name": "testavocado", "itemId": %d, "stepIndexes": [0]},
                   {"choosable": true, "rawText": "1 testlime", "group": "Fyld", "amount": 1, "unit": "STK",
                    "name": "testlime", "itemId": %d, "stepIndexes": [0]},
                   {"choosable": false, "rawText": "2 fed testhvidløg", "group": "Dej", "amount": 2, "unitLabel": "fed",
                    "name": "testhvidløg", "itemId": %d}
                 ]}""".formatted(avocado, lime, hvidloeg);
        int pizza = create(body);
        JsonNode detail = expect(200, perform(get("/api/recipes/" + pizza), null));
        assertTrue(detail.get("ingredients").get(0).get("choosable").asBoolean());
        assertTrue(detail.get("ingredients").get(1).get("choosable").asBoolean());
        assertFalse(detail.get("ingredients").get(2).get("choosable").asBoolean());
        String saved = "SELECT count(*) FROM recipe_ingredient WHERE recipe_id = ? AND choosable";
        assertEquals(2, jdbc.queryForObject(saved, Integer.class, pizza));

        // En side uden feltet (åbnet før trin 7d) afvises, og markeringen bliver stående
        JsonNode stale = expect(400, perform(put("/api/recipes/" + pizza),
                body.replace("\"choosable\": true, ", "").replace("\"choosable\": false, ", "")));
        assertEquals("Siden er forældet. Kopiér teksten, og genindlæs siden.", stale.get("message").asText());
        assertEquals(2, jdbc.queryForObject(saved, Integer.class, pizza));

        // Uens i gruppen giver 400 ved linjen og ændrer intet
        JsonNode mixed = expect(400, perform(put("/api/recipes/" + pizza),
                body.replaceFirst("\"choosable\": true", "\"choosable\": false")));
        assertEquals("Hele gruppen skal være »vælg selv«, eller ingen af linjerne.",
                mixed.get("fields").get("ingredients[1].choosable").asText());
        assertEquals(2, jdbc.queryForObject(saved, Integer.class, pizza));

        // Fra trin 7e kommer kun dagens valg på listen: intet valgt giver intet fra gruppen
        expect(200, perform(put(WEEK + "/days/1"), "{\"persons\": 2, \"recipeId\": " + pizza + "}"));
        JsonNode list = expect(200, perform(get(WEEK + "/shopping-list"), null));
        assertNull(line(list, "Testavocado"));
        assertNull(line(list, "Testlime"));
        assertEquals("2 fed", line(list, "Testhvidløg").get("amountText").asText());
        int avocadoLine = detail.get("ingredients").get(0).get("id").asInt();
        expect(200, perform(put(WEEK + "/days/1"),
                "{\"adjustments\": [{\"kind\": \"CHOOSE\", \"ingredientId\": " + avocadoLine + "}]}"));
        list = expect(200, perform(get(WEEK + "/shopping-list"), null));
        assertEquals("1 stk", line(list, "Testavocado").get("amountText").asText());
        assertNull(line(list, "Testlime"));

        // PUT slår gruppen fra igen
        expect(200, perform(put("/api/recipes/" + pizza), body.replace("\"choosable\": true", "\"choosable\": false")));
        assertEquals(0, jdbc.queryForObject(saved, Integer.class, pizza));
    }

    @Test
    void databasenAfviserVælgSelvUdenGruppe() {
        int ret = recipe("Testret", 2);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO recipe_ingredient (recipe_id, position, raw_text, name, choosable)
                VALUES (?, 0, 'salt', 'salt', true)""", ret));
        jdbc.update("""
                INSERT INTO recipe_ingredient (recipe_id, position, group_name, raw_text, name, choosable)
                VALUES (?, 0, 'Fyld', 'salt', 'salt', true)""", ret);
        // Standardværdien er false
        jdbc.update("INSERT INTO recipe_ingredient (recipe_id, position, raw_text, name) VALUES (?, 1, 'x', 'x')", ret);
        assertEquals(List.of(true, false), jdbc.queryForList(
                "SELECT choosable FROM recipe_ingredient WHERE recipe_id = ? ORDER BY position", Boolean.class, ret));
    }

    // ---------- Validering og sletning ----------

    @Test
    void fremmedOpskriftSelvreferenceOgToNiveauerGiver400() throws Exception {
        int other = jdbc.queryForObject("INSERT INTO household (name) VALUES ('Anden testhusstand') RETURNING id",
                Integer.class);
        int foreign = jdbc.queryForObject(
                "INSERT INTO recipe (household_id, name, servings) VALUES (?, 'Fremmed', 2) RETURNING id",
                Integer.class, other);
        String field = "ingredients[0].componentRecipeId";

        JsonNode error = expect(400, perform(post("/api/recipes"), recipeBody("Testtacos", 2, "1", foreign)));
        assertEquals("Del findes ikke længere. Ret navnet, eller fjern linjen.", error.get("fields").get(field).asText());

        int tacos = create(recipeBody("Testtacos", 2, "1", guacamole));
        error = expect(400, perform(put("/api/recipes/" + tacos), recipeBody("Testtacos", 2, "1", tacos)));
        assertEquals("En ret kan ikke bruge sig selv. Fjern linjen.", error.get("fields").get(field).asText());

        // Tacos har en del-opskrift og kan ikke selv bruges som del-opskrift
        error = expect(400, perform(post("/api/recipes"), recipeBody("Testbowl", 2, "1", tacos)));
        assertTrue(error.get("fields").get(field).asText().startsWith("Testtacos har selv en del-opskrift"));
        // Guacamole bruges i tacos og kan ikke få en del-opskrift
        int salsa = recipe("Testsalsa", 2);
        error = expect(400, perform(put("/api/recipes/" + guacamole), recipeBody("Guacamole", 4, "1", salsa)));
        assertTrue(error.get("fields").get(field).asText().contains("bruges selv i Testtacos og kan derfor ikke"));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM recipe_ingredient WHERE component_recipe_id IS NOT NULL",
                Integer.class));
        // Uændret efter afvisningen
        assertEquals(4, jdbc.queryForObject("SELECT count(*) FROM recipe_ingredient WHERE recipe_id = ?",
                Integer.class, guacamole));
    }

    @Test
    void brugtDelOpskriftKanIkkeSlettesFørDenErFjernet() throws Exception {
        int tacos = create(recipeBody("Testtacos", 2, "1", guacamole));
        create(recipeBody("Testbowl", 2, "0.5", guacamole));

        JsonNode error = expect(409, perform(delete("/api/recipes/" + guacamole), null));
        assertEquals("Guacamole bruges i Testbowl og Testtacos. Fjern den derfra først.",
                error.get("message").asText());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM recipe WHERE id = ?", Integer.class, guacamole));

        // Når den er fjernet fra begge, kan den slettes; retten selv kan altid slettes
        expect(204, perform(delete("/api/recipes/" + tacos), null));
        jdbc.update("DELETE FROM recipe_ingredient WHERE component_recipe_id = ?", guacamole);
        expect(204, perform(delete("/api/recipes/" + guacamole), null));
    }

    @Test
    void databasensReglerErSikkerhedsnet() throws Exception {
        int tacos = create(recipeBody("Testtacos", 2, "1", guacamole));
        // RESTRICT: sletning uden om servicen afvises
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update("DELETE FROM recipe WHERE id = ?", guacamole));
        // Samme del-opskrift to gange
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO recipe_ingredient (recipe_id, position, raw_text, name, amount, unit_label,
                                               component_recipe_id)
                VALUES (?, 5, 'x', 'x', 1, 'portion', ?)""", tacos, guacamole));
        // Selvreference
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO recipe_ingredient (recipe_id, position, raw_text, name, amount, unit_label,
                                               component_recipe_id)
                VALUES (?, 5, 'x', 'x', 1, 'portion', ?)""", guacamole, guacamole));
        // Med vare, enhed, interval eller uden mængde
        for (String columns : List.of("item_id, amount", "unit, amount", "amount_min, amount", "note, unit_label")) {
            String values = switch (columns) {
                case "item_id, amount" -> avocado + ", 1";
                case "unit, amount" -> "'STK', 1";
                case "amount_min, amount" -> "1, 2";
                default -> "'x', 'portion'";
            };
            int salsa = recipe("Testsalsa " + columns, 2);
            assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                    "INSERT INTO recipe_ingredient (recipe_id, position, raw_text, name, " + columns
                            + ", component_recipe_id) VALUES (?, 0, 'x', 'x', " + values + ", ?)", salsa, guacamole),
                    columns);
        }
    }

    // ---------- Samtidighed ----------

    @Test
    void toSamtidigePutKanIkkeTilsammenGiveToNiveauer() throws Exception {
        // A får guacamole som del-opskrift, mens guacamole samtidig får salsa. Hver for sig er begge gyldige, men
        // sammen ville de give A -> guacamole -> salsa
        int a = recipe("Testret A", 2);
        int salsa = recipe("Testsalsa", 2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            // En tredje transaktion holder guacamolens lås, så begge PUT står og venter på den samtidig
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement("SELECT id FROM recipe WHERE id = ? FOR UPDATE")) {
                lock.setInt(1, guacamole);
                lock.executeQuery();
            }
            Future<MvcResult> first = pool.submit(() -> perform(put("/api/recipes/" + a),
                    recipeBody("Testret A", 2, "1", guacamole)));
            Future<MvcResult> second = pool.submit(() -> perform(put("/api/recipes/" + guacamole),
                    recipeBody("Guacamole", 4, "1", salsa)));
            Thread.sleep(500);
            assertFalse(first.isDone(), "PUT skal vente på del-opskriftens lås");
            assertFalse(second.isDone(), "PUT skal vente på rettens lås");
            blocker.commit();

            List<Integer> statuses = List.of(first.get(10, TimeUnit.SECONDS).getResponse().getStatus(),
                    second.get(10, TimeUnit.SECONDS).getResponse().getStatus());
            assertTrue(statuses.contains(200) && statuses.contains(400), statuses.toString());
        } finally {
            pool.shutdownNow();
        }
        // Ingen opskrift både har del-opskrifter og bruges som del-opskrift
        assertEquals(0, jdbc.queryForObject("""
                SELECT count(*) FROM recipe_ingredient used
                WHERE EXISTS (SELECT 1 FROM recipe_ingredient own
                              WHERE own.recipe_id = used.component_recipe_id AND own.component_recipe_id IS NOT NULL)""",
                Integer.class));
    }

    @Test
    void sletningOgBrugSamtidigGiverEnten409EllerFremmedOpskrift() throws Exception {
        int a = recipe("Testret A", 2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement("SELECT id FROM recipe WHERE id = ? FOR UPDATE")) {
                lock.setInt(1, guacamole);
                lock.executeQuery();
            }
            Future<MvcResult> use = pool.submit(() -> perform(put("/api/recipes/" + a),
                    recipeBody("Testret A", 2, "1", guacamole)));
            Future<MvcResult> remove = pool.submit(() -> perform(delete("/api/recipes/" + guacamole), null));
            Thread.sleep(500);
            blocker.commit();

            int useStatus = use.get(10, TimeUnit.SECONDS).getResponse().getStatus();
            int removeStatus = remove.get(10, TimeUnit.SECONDS).getResponse().getStatus();
            // Enten blev den brugt (og sletningen fik 409), eller slettet (og PUT fik 400 "Opskriften findes ikke.")
            assertTrue((useStatus == 200 && removeStatus == 409) || (useStatus == 400 && removeStatus == 204),
                    useStatus + " / " + removeStatus);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void toPutDerGørHinandensOpskriftTilDelOpskriftGiverHøjstÉnSucces() throws Exception {
        // QA: A bruger B og B bruger A samtidig. Låsene tages i modsat rækkefølge, så databasen kan afbryde den ene
        // (deadlock, 409 "Prøv igen"); ellers ser den sidste den førstes resultat (400). Aldrig begge 200
        int a = recipe("Testret A", 2);
        int b = recipe("Testret B", 2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement(
                    "SELECT id FROM recipe WHERE id IN (?, ?) ORDER BY id FOR UPDATE")) {
                lock.setInt(1, a);
                lock.setInt(2, b);
                lock.executeQuery();
            }
            Future<MvcResult> first = pool.submit(() -> perform(put("/api/recipes/" + a),
                    recipeBody("Testret A", 2, "1", b)));
            Future<MvcResult> second = pool.submit(() -> perform(put("/api/recipes/" + b),
                    recipeBody("Testret B", 2, "1", a)));
            Thread.sleep(500);
            blocker.commit();

            List<Integer> statuses = new ArrayList<>(List.of(first.get(15, TimeUnit.SECONDS).getResponse().getStatus(),
                    second.get(15, TimeUnit.SECONDS).getResponse().getStatus()));
            statuses.sort(null);
            assertTrue(statuses.equals(List.of(200, 400)) || statuses.equals(List.of(200, 409)), statuses.toString());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM recipe_ingredient WHERE component_recipe_id IN (?, ?)", Integer.class, a, b));
    }

    @Test
    void nyRetMedDelOpskriftSamtidigMedAtDelOpskriftenFårEnGiverHøjstÉnSucces() throws Exception {
        // QA: som toSamtidigePut..., men den nye ret oprettes med POST (ingen egen lås at tage først)
        int salsa = recipe("Testsalsa", 2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement("SELECT id FROM recipe WHERE id = ? FOR UPDATE")) {
                lock.setInt(1, guacamole);
                lock.executeQuery();
            }
            Future<MvcResult> create = pool.submit(() -> perform(post("/api/recipes"),
                    recipeBody("Testret ny", 2, "1", guacamole)));
            Future<MvcResult> nest = pool.submit(() -> perform(put("/api/recipes/" + guacamole),
                    recipeBody("Guacamole", 4, "1", salsa)));
            Thread.sleep(500);
            assertFalse(create.isDone(), "POST skal vente på del-opskriftens lås");
            blocker.commit();

            int createStatus = create.get(10, TimeUnit.SECONDS).getResponse().getStatus();
            int nestStatus = nest.get(10, TimeUnit.SECONDS).getResponse().getStatus();
            assertTrue((createStatus == 201 && nestStatus == 400) || (createStatus == 400 && nestStatus == 200),
                    createStatus + " / " + nestStatus);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(0, jdbc.queryForObject("""
                SELECT count(*) FROM recipe_ingredient used
                WHERE EXISTS (SELECT 1 FROM recipe_ingredient own
                              WHERE own.recipe_id = used.component_recipe_id AND own.component_recipe_id IS NOT NULL)""",
                Integer.class));
    }
}
