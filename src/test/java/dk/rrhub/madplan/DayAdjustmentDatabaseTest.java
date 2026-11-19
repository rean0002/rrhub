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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * Tilpas til i dag (trin 7e) mod en rigtig PostgreSQL: plan 7e's "færdig når" med Testpizza, indkøbslisten med dagens
 * version, en rettet opskrift, skift af ret, sletning, en gammel side uden {@code adjustments}, fejlene 400/409/404,
 * databasens regler og to samtidige PUT på samme dag.
 *
 * <p><b>Kører kun mod en engangsdatabase</b>, når {@code RRHUB_TEST_DATABASE_URL} er sat (se README og
 * ShoppingListDatabaseTest). Testen sletter planer, opskrifter og varer. Alle data er opdigtede.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RRHUB_TEST_DATABASE_URL", matches = "jdbc:postgresql:.+")
class DayAdjustmentDatabaseTest {

    private static final String WEEK = "/api/weeks/2026-11-16";
    private static final String COUNT = "SELECT count(*) FROM recipe_adjustment";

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
    private int skinke;
    private int champignon;
    private int ananas;
    private int hvidloeg;
    private int majs;
    private int pizza;

    @BeforeEach
    void setUp() throws Exception {
        household = jdbc.queryForObject("SELECT id FROM household ORDER BY id LIMIT 1", Integer.class);
        jdbc.update("DELETE FROM shopping_list_line");
        jdbc.update("DELETE FROM shopping_list");
        jdbc.update("DELETE FROM plan_meal");
        jdbc.update("DELETE FROM week_plan");
        jdbc.update("DELETE FROM recipe_ingredient WHERE component_recipe_id IS NOT NULL");
        jdbc.update("DELETE FROM recipe");
        jdbc.update("DELETE FROM item_alias");
        jdbc.update("DELETE FROM item WHERE household_id <> ? OR name <> 'Vand'", household);
        jdbc.update("DELETE FROM app_user WHERE household_id <> ?", household);
        jdbc.update("DELETE FROM department WHERE household_id <> ?", household);
        jdbc.update("DELETE FROM household WHERE id <> ?", household);

        int koed = department("Kød & fisk");
        int groent = department("Frugt & grønt");
        int konserves = department("Konserves");
        skinke = item("Testskinke", koed, "G", null, null);
        champignon = item("Testchampignon", groent, "G", "250", "bakke");
        ananas = item("Testananas", konserves, "PK", "1", "dåse");
        hvidloeg = item("Testhvidløg", groent, "STK", null, null);
        majs = item("Testmajs", konserves, "PK", "1", "dåse");
        pizza = create(pizzaBody("500 g testskinke", 500, GRAM));
    }

    // ---------- Hjælpere ----------

    private int department(String name) {
        return jdbc.queryForObject("SELECT id FROM department WHERE household_id = ? AND name = ?", Integer.class,
                household, name);
    }

    private int item(String name, int department, String unit, String packageSize, String packageLabel) {
        return jdbc.queryForObject("""
                INSERT INTO item (household_id, name, department_id, unit, package_size, package_label)
                VALUES (?, ?, ?, ?, CAST(? AS NUMERIC), ?) RETURNING id""",
                Integer.class, household, name, department, unit, packageSize, packageLabel);
    }

    private static final String GRAM = "\"unit\": \"G\"";

    /** Testpizza til 4: Fyld (vælg) med skinke ({@code skinkeUnit} er enheden som JSON), champignon og ananas. */
    private String pizzaBody(String skinkeText, int skinkeAmount, String skinkeUnit) {
        return """
                {"name": "Testpizza", "servings": 4, "steps": [{"text": "Fordel fyldet."}],
                 "ingredients": [
                   {"choosable": false, "rawText": "2 fed testhvidløg", "group": "Dej", "amount": 2, "unitLabel": "fed",
                    "name": "testhvidløg", "itemId": %d},
                   {"choosable": true, "rawText": "%s", "group": "Fyld", "amount": %d, %s,
                    "name": "testskinke", "itemId": %d},
                   {"choosable": true, "rawText": "250 g testchampignon", "group": "Fyld", "amount": 250, "unit": "G",
                    "name": "testchampignon", "itemId": %d},
                   {"choosable": true, "rawText": "1 dåse testananas", "group": "Fyld", "amount": 1, "unit": "PK",
                    "unitLabel": "dåse", "name": "testananas", "itemId": %d}
                 ]}""".formatted(hvidloeg, skinkeText, skinkeAmount, skinkeUnit, skinke, champignon, ananas);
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

    private JsonNode expect(int status, MvcResult result) throws Exception {
        String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertEquals(status, result.getResponse().getStatus(), body);
        return body.isEmpty() ? null : json.readTree(body);
    }

    private int create(String body) throws Exception {
        return expect(201, perform(post("/api/recipes"), body)).get("id").asInt();
    }

    private JsonNode day(int day) throws Exception {
        return expect(200, perform(get(WEEK + "/days/" + day), null));
    }

    /** Linjens id i dagens version ud fra navnet. */
    private static int ingredientId(JsonNode day, String name) {
        for (JsonNode line : day.get("ingredients")) {
            if (name.equals(line.get("name").asText()) && !line.get("ingredientId").isNull()) {
                return line.get("ingredientId").asInt();
            }
        }
        throw new AssertionError("Ingen linje " + name + " i " + day);
    }

    private static JsonNode listLine(JsonNode list, String name) {
        for (JsonNode department : list.get("departments")) {
            for (JsonNode line : department.get("lines")) {
                if (name.equals(line.get("name").asText())) {
                    return line;
                }
            }
        }
        return null;
    }

    private JsonNode shoppingList() throws Exception {
        return expect(200, perform(get(WEEK + "/shopping-list"), null));
    }

    /** Mandag Testpizza til 2 og rester tirsdag til 2: 4 portioner. */
    private void planPizzaWithLeftovers() throws Exception {
        expect(200, perform(put(WEEK + "/days/1"), "{\"persons\": 2, \"recipeId\": " + pizza + "}"));
        expect(200, perform(put(WEEK + "/days/2"), "{\"persons\": 2, \"leftoversFromDay\": 1}"));
    }

    /** Plan 7e: skinke og champignon valgt, skinke 200 g til 2, hvidløg fjernet og "1 dåse testmajs" til 2. */
    private String acceptanceAdjustments(JsonNode day) {
        return """
                {"adjustments": [
                  {"kind": "CHOOSE", "ingredientId": %d},
                  {"kind": "CHOOSE", "ingredientId": %d},
                  {"kind": "CHANGE", "ingredientId": %d, "amountText": "200", "forPersons": 2},
                  {"kind": "REMOVE", "ingredientId": %d},
                  {"kind": "ADD", "text": "1 dåse testmajs", "forPersons": 2}
                ]}""".formatted(ingredientId(day, "testskinke"), ingredientId(day, "testchampignon"),
                ingredientId(day, "testskinke"), ingredientId(day, "testhvidløg"));
    }

    // ---------- Plan 7e: færdig når ----------

    @Test
    void testpizzaMedResterGiverDetValgteFyldDenRettedeMængdeOgDenTilføjedeLinje() throws Exception {
        planPizzaWithLeftovers();
        JsonNode week = expect(200, perform(get(WEEK), null));
        assertTrue(week.get("days").get(0).get("needsChoice").asBoolean());
        assertFalse(week.get("days").get(0).get("adjusted").asBoolean());
        // Intet valgt: intet fra fyldet på listen
        JsonNode list = shoppingList();
        assertNull(listLine(list, "Testskinke"));
        assertNull(listLine(list, "Testananas"));
        assertEquals("2 fed", listLine(list, "Testhvidløg").get("amountText").asText());

        week = expect(200, perform(put(WEEK + "/days/1"), acceptanceAdjustments(day(1))));
        JsonNode monday = week.get("days").get(0);
        assertTrue(monday.get("adjusted").asBoolean());
        assertFalse(monday.get("needsChoice").asBoolean());
        // Restedage og ude-dage har ingen mærker
        assertFalse(week.get("days").get(1).get("adjusted").asBoolean());
        assertFalse(week.get("days").get(1).get("needsChoice").asBoolean());

        list = shoppingList();
        assertEquals("400 g", listLine(list, "Testskinke").get("amountText").asText());
        assertEquals("250 g", listLine(list, "Testchampignon").get("amountText").asText());
        assertNull(listLine(list, "Testananas"));
        assertNull(listLine(list, "Testhvidløg"));
        JsonNode majsLine = listLine(list, "Testmajs");
        assertEquals("2 dåse", majsLine.get("amountText").asText());
        assertEquals(2, majsLine.get("packages").asInt());
        // "Fra hvilke retter" er stadig kun retten
        assertEquals("Testpizza", majsLine.get("recipeNames").asText());

        // Dagen og restedagen viser samme version med mængder til 4
        for (int d : new int[] {1, 2}) {
            JsonNode detail = day(d);
            assertEquals(4, detail.get("totalPersons").asInt());
            JsonNode skinkeLine = detail.get("ingredients").get(1);
            assertEquals("testskinke", skinkeLine.get("name").asText());
            assertEquals(400, skinkeLine.get("amount").asInt());
            assertEquals(500, skinkeLine.get("originalAmount").asInt());
            assertTrue(skinkeLine.get("changed").asBoolean());
            assertTrue(detail.get("ingredients").get(0).get("removed").asBoolean());
            assertFalse(detail.get("ingredients").get(3).get("counts").asBoolean());
            JsonNode added = detail.get("ingredients").get(4);
            assertTrue(added.get("added").asBoolean());
            assertEquals(majs, added.get("itemId").asInt());
            assertEquals(2, added.get("amount").asInt());
            assertEquals(5, detail.get("adjustments").size());
            assertEquals(2, detail.get("adjustments").get(2).get("forPersons").asInt());
        }
        assertEquals(1, day(2).get("leftoversFromDay").asInt());
    }

    @Test
    void skiftAfRetSletterTilpasningenOgUdeOgSletningRyderOp() throws Exception {
        planPizzaWithLeftovers();
        expect(200, perform(put(WEEK + "/days/1"), acceptanceAdjustments(day(1))));
        assertEquals(5, jdbc.queryForObject(COUNT, Integer.class));
        int gryde = create("""
                {"name": "Testgryde", "servings": 2, "steps": [], "ingredients": []}""");

        // Samme ret igen er ikke et skift
        expect(200, perform(put(WEEK + "/days/1"), "{\"recipeId\": " + pizza + "}"));
        assertEquals(5, jdbc.queryForObject(COUNT, Integer.class));
        expect(200, perform(put(WEEK + "/days/1"), "{\"recipeId\": " + gryde + "}"));
        assertEquals(0, jdbc.queryForObject(COUNT, Integer.class));
        assertNull(listLine(shoppingList(), "Testskinke"));

        // Ude (DELETE af dagen) og sletning af retten rydder op i databasen (CASCADE)
        expect(200, perform(put(WEEK + "/days/1"), "{\"recipeId\": " + pizza + "}"));
        expect(200, perform(put(WEEK + "/days/1"), acceptanceAdjustments(day(1))));
        expect(200, perform(delete(WEEK + "/days/1"), null));
        assertEquals(0, jdbc.queryForObject(COUNT, Integer.class));
        expect(200, perform(put(WEEK + "/days/1"), "{\"recipeId\": " + pizza + "}"));
        expect(200, perform(put(WEEK + "/days/1"), acceptanceAdjustments(day(1))));
        expect(204, perform(delete("/api/recipes/" + pizza), null));
        assertEquals(0, jdbc.queryForObject(COUNT, Integer.class));
        assertTrue(day(1).get("recipe").isNull());
    }

    @Test
    void fremmedVareGammeltIdOgFremmedDagGiver400_409_404() throws Exception {
        planPizzaWithLeftovers();
        JsonNode monday = day(1);
        int other = jdbc.queryForObject("INSERT INTO household (name) VALUES ('Anden testhusstand') RETURNING id",
                Integer.class);
        int otherDepartment = jdbc.queryForObject("""
                INSERT INTO department (household_id, name, sort_order) VALUES (?, 'Kolonial', 1) RETURNING id""",
                Integer.class, other);
        int foreignItem = jdbc.queryForObject("""
                INSERT INTO item (household_id, name, department_id, unit) VALUES (?, 'Fremmed majs', ?, 'PK')
                RETURNING id""", Integer.class, other, otherDepartment);

        // Fremmed vare: 400 ved feltet
        JsonNode error = expect(400, perform(put(WEEK + "/days/1"), """
                {"adjustments": [{"kind": "ADD", "text": "1 dåse majs", "forPersons": 2, "itemId": %d}]}"""
                .formatted(foreignItem)));
        assertEquals("Varen findes ikke.", error.get("fields").get("adjustments[0].itemId").asText());

        // Gammelt id: opskriften er rettet (nye ingrediens-id'er), mens arket var åbent
        expect(200, perform(put("/api/recipes/" + pizza), pizzaBody("500 g testskinke", 500, GRAM)));
        error = expect(409, perform(put(WEEK + "/days/1"), acceptanceAdjustments(monday)));
        assertEquals("Testpizza er ændret, mens du tilpassede. Tjek linjerne, og gem igen.",
                error.get("message").asText());
        assertEquals(0, jdbc.queryForObject(COUNT, Integer.class));

        // Fremmed dag: ude, en uge, der ikke findes, og en anden husstands uge
        expect(404, perform(get(WEEK + "/days/5"), null));
        expect(404, perform(get("/api/weeks/2026-11-23/days/1"), null));
        int foreignWeek = jdbc.queryForObject(
                "INSERT INTO week_plan (household_id, week_start) VALUES (?, '2026-11-30') RETURNING id",
                Integer.class, other);
        jdbc.update("INSERT INTO plan_meal (week_plan_id, day_of_week, persons) VALUES (?, 1, 2)", foreignWeek);
        expect(404, perform(get("/api/weeks/2026-11-30/days/1"), null));

        // Restedagen har ingen egen tilpasning: ændringer giver 400, en tom liste ændrer ingenting
        error = expect(400, perform(put(WEEK + "/days/2"),
                "{\"adjustments\": [{\"kind\": \"ADD\", \"text\": \"1 dåse testmajs\", \"forPersons\": 2}]}"));
        assertEquals("Rester følger dagen, hvor retten laves. Tilpas den dag.",
                error.get("fields").get("adjustments").asText());
        expect(200, perform(put(WEEK + "/days/2"), "{\"adjustments\": []}"));
        expect(200, perform(put(WEEK + "/days/3"), "{\"leftoversFromDay\": 1, \"adjustments\": []}"));
        expect(200, perform(put(WEEK + "/days/1"), "{\"recipeId\": null, \"adjustments\": []}"));
        assertEquals(0, jdbc.queryForObject(COUNT, Integer.class));
    }

    @Test
    void enTilføjetDelOpskriftEllerEnForLangLinjeGiver400() throws Exception {
        expect(200, perform(put(WEEK + "/days/1"), "{\"persons\": 2, \"recipeId\": " + pizza + "}"));
        create("""
                {"name": "Testguacamole", "servings": 2, "steps": [], "ingredients": []}""");
        JsonNode error = expect(400, perform(put(WEEK + "/days/1"), """
                {"adjustments": [{"kind": "ADD", "text": "1 portion testguacamole", "forPersons": 2}]}"""));
        assertEquals("Tilføj del-opskrifter i opskriften.", error.get("fields").get("adjustments[0].text").asText());
        error = expect(400, perform(put(WEEK + "/days/1"), """
                {"adjustments": [{"kind": "ADD", "text": "1 %s", "forPersons": 2}]}""".formatted("x".repeat(150))));
        assertEquals("Linjen er for lang. Skriv den kortere.", error.get("fields").get("adjustments[0].text").asText());
        assertEquals(0, jdbc.queryForObject(COUNT, Integer.class));
    }

    @Test
    void sammeNavnToGangeIGruppenRammerKunDenEneLinje() throws Exception {
        // Dejen har "2 fed testhvidløg" og senere "1 fed testhvidløg": kun den anden fjernes
        int gryde = create("""
                {"name": "Testgryde", "servings": 2, "steps": [],
                 "ingredients": [
                   {"choosable": false, "rawText": "2 fed testhvidløg", "group": "Dej", "amount": 2, "unitLabel": "fed",
                    "name": "testhvidløg", "itemId": %d},
                   {"choosable": false, "rawText": "1 fed Testhvidløg", "group": "Dej", "amount": 1, "unitLabel": "fed",
                    "name": "Testhvidløg", "itemId": %d}
                 ]}""".formatted(hvidloeg, hvidloeg));
        expect(200, perform(put(WEEK + "/days/1"), "{\"persons\": 2, \"recipeId\": " + gryde + "}"));
        assertEquals("3 fed", listLine(shoppingList(), "Testhvidløg").get("amountText").asText());
        JsonNode lines = day(1).get("ingredients");
        int second = lines.get(1).get("ingredientId").asInt();
        int first = lines.get(0).get("ingredientId").asInt();
        expect(200, perform(put(WEEK + "/days/1"), """
                {"adjustmentsForRecipeId": %d, "adjustments": [{"kind": "REMOVE", "ingredientId": %d},
                 {"kind": "CHANGE", "ingredientId": %d, "amountText": "4", "forPersons": 2}]}"""
                .formatted(gryde, second, first)));
        assertEquals(List.of(1, 0), jdbc.queryForList(
                "SELECT occurrence FROM recipe_adjustment ORDER BY position", Integer.class));
        assertEquals("4 fed", listLine(shoppingList(), "Testhvidløg").get("amountText").asText());
        lines = day(1).get("ingredients");
        assertTrue(lines.get(0).get("changed").asBoolean());
        assertFalse(lines.get(0).get("removed").asBoolean());
        assertTrue(lines.get(1).get("removed").asBoolean());
    }

    @Test
    void intervalSkaleresMedResterOgListenBrugerDenHøjeVærdi() throws Exception {
        planPizzaWithLeftovers();
        int champignonId = ingredientId(day(1), "testchampignon");
        expect(200, perform(put(WEEK + "/days/1"), """
                {"adjustments": [{"kind": "CHOOSE", "ingredientId": %d},
                 {"kind": "CHANGE", "ingredientId": %d, "amountText": "100-150", "forPersons": 2}]}"""
                .formatted(champignonId, champignonId)));
        JsonNode line = day(1).get("ingredients").get(2);
        assertEquals(200, line.get("amountMin").asInt());
        assertEquals(300, line.get("amount").asInt());
        JsonNode listLine = listLine(shoppingList(), "Testchampignon");
        assertEquals("300 g", listLine.get("amountText").asText());
        assertEquals(2, listLine.get("packages").asInt());
    }

    @Test
    void adjustmentsTilEnAndenRetGiver409() throws Exception {
        planPizzaWithLeftovers();
        int gryde = create("""
                {"name": "Testgryde", "servings": 2, "steps": [], "ingredients": []}""");
        // Den anden har skiftet mandag til Testgryde, mens arket for Testpizza var åbent
        expect(200, perform(put(WEEK + "/days/1"), "{\"recipeId\": " + gryde + "}"));
        JsonNode error = expect(409, perform(put(WEEK + "/days/1"), """
                {"adjustmentsForRecipeId": %d,
                 "adjustments": [{"kind": "ADD", "text": "1 dåse testmajs", "forPersons": 2}]}""".formatted(pizza)));
        assertEquals("Dagen har fået en anden ret, mens du tilpassede. Tjek dagen, og gem igen.",
                error.get("message").asText());
        assertEquals(0, jdbc.queryForObject(COUNT, Integer.class));
    }

    // ---------- Rettet opskrift og gamle sider ----------

    @Test
    void tilpasningenOverleverEnRettetOpskriftOgDetDerIkkePasserErStale() throws Exception {
        planPizzaWithLeftovers();
        expect(200, perform(put(WEEK + "/days/1"), acceptanceAdjustments(day(1))));

        // Samme linjer med nye id'er: alt passer stadig
        expect(200, perform(put("/api/recipes/" + pizza), pizzaBody("500 g testskinke", 500, GRAM)));
        expect(200, perform(post(WEEK + "/shopping-list/regenerate"), null));
        assertEquals("400 g", listLine(shoppingList(), "Testskinke").get("amountText").asText());
        JsonNode detail = day(1);
        for (JsonNode adjustment : detail.get("adjustments")) {
            assertFalse(adjustment.get("stale").asBoolean(), adjustment.toString());
        }

        // Skinke får en anden enhed: rettelsen ignoreres og "findes ikke længere", valget gælder stadig
        String changedUnit = pizzaBody("5 skiver testskinke", 5, "\"unitLabel\": \"skiver\"");
        expect(200, perform(put("/api/recipes/" + pizza), changedUnit));
        expect(200, perform(post(WEEK + "/shopping-list/regenerate"), null));
        assertEquals("5 skiver", listLine(shoppingList(), "Testskinke").get("amountText").asText());
        detail = day(1);
        assertTrue(detail.get("adjustments").get(2).get("stale").asBoolean());
        assertEquals("CHANGE", detail.get("adjustments").get(2).get("kind").asText());
        assertFalse(detail.get("adjustments").get(0).get("stale").asBoolean());
        assertTrue(detail.get("adjusted").asBoolean());
    }

    @Test
    void enGammelSideUdenAdjustmentsBeholderTilpasningenOgAfkrydsningenBevares() throws Exception {
        planPizzaWithLeftovers();
        expect(200, perform(put(WEEK + "/days/1"), acceptanceAdjustments(day(1))));
        JsonNode skinkeLine = listLine(shoppingList(), "Testskinke");
        expect(200, perform(patch("/api/shopping-list-lines/" + skinkeLine.get("id").asInt()),
                "{\"status\": \"HAVE\"}"));

        // Ugeplanen fra før trin 7e sender kun det ændrede felt
        expect(200, perform(put(WEEK + "/days/1"), "{\"persons\": 1}"));
        assertEquals(5, jdbc.queryForObject(COUNT, Integer.class));
        // 200 g til 2 på en dag til 1 + 2 rester = 300 g; behovet falder, så afkrydsningen bevares
        skinkeLine = listLine(shoppingList(), "Testskinke");
        assertEquals("300 g", skinkeLine.get("amountText").asText());
        assertEquals("HAVE", skinkeLine.get("status").asText());
        // Stiger behovet, bliver linjen OPEN og "ændret" som ved enhver planændring
        expect(200, perform(put(WEEK + "/days/1"), "{\"persons\": 3}"));
        skinkeLine = listLine(shoppingList(), "Testskinke");
        assertEquals("500 g", skinkeLine.get("amountText").asText());
        assertEquals("OPEN", skinkeLine.get("status").asText());
        assertTrue(skinkeLine.get("needsRecheck").asBoolean());

        // En tom liste fjerner tilpasningen
        expect(200, perform(put(WEEK + "/days/1"), "{\"adjustments\": []}"));
        assertEquals(0, jdbc.queryForObject(COUNT, Integer.class));
        assertNull(listLine(shoppingList(), "Testskinke"));
    }

    // ---------- Databasens regler ----------

    @Test
    void databasenAfviserUgyldigeTilpasninger() throws Exception {
        expect(200, perform(put(WEEK + "/days/1"), "{\"persons\": 2, \"recipeId\": " + pizza + "}"));
        int meal = jdbc.queryForObject("SELECT id FROM plan_meal", Integer.class);
        String insert = """
                INSERT INTO recipe_adjustment (plan_meal_id, recipe_id, position, kind, name, group_key, name_key,
                    raw_text, amount, for_persons) VALUES (?, ?, ?, ?, 'x', ?, ?, ?, CAST(? AS NUMERIC), ?)""";
        // CHOOSE uden nøgle, ADD uden tekst, CHANGE uden mængde, REMOVE med mængde
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update(insert, meal, pizza, 0, "CHOOSE", null, null, null, null, null));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update(insert, meal, pizza, 0, "ADD", null, null, null, "1", 2));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update(insert, meal, pizza, 0, "CHANGE", "fyld", "x", null, null, 2));
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update(insert, meal, pizza, 0, "REMOVE", "fyld", "x", null, "1", null));
        // Samme linje fjernet to gange
        jdbc.update(insert, meal, pizza, 0, "REMOVE", "", "x", null, null, null);
        assertThrows(DataIntegrityViolationException.class,
                () -> jdbc.update(insert, meal, pizza, 1, "REMOVE", "", "x", null, null, null));
        jdbc.update(insert, meal, pizza, 1, "ADD", null, null, "1 x", "1", 2);
        jdbc.update(insert, meal, pizza, 2, "ADD", null, null, "1 x", "1", 2);
        assertEquals(3, jdbc.queryForObject(COUNT, Integer.class));
        // En slettet vare gør en tilføjet linje ukendt
        jdbc.update("UPDATE recipe_adjustment SET item_id = ? WHERE position = 1", majs);
        jdbc.update("DELETE FROM item WHERE id = ?", majs);
        assertNull(jdbc.queryForObject("SELECT item_id FROM recipe_adjustment WHERE position = 1", Integer.class));
    }

    // ---------- Samtidighed ----------

    @Test
    void tilpasningenVenterPåRettenFørUgensLås() throws Exception {
        // Låserækkefølge: retten (FOR SHARE) før ugen. Mens en PUT af opskriften holder retten, venter tilpasningen
        // uden at holde ugen, så en anden kan gemme en anden dag i samme uge imens
        planPizzaWithLeftovers();
        String adjustments = acceptanceAdjustments(day(1));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement("SELECT id FROM recipe WHERE id = ? FOR UPDATE")) {
                lock.setInt(1, pizza);
                lock.executeQuery();
            }
            Future<MvcResult> adjust = pool.submit(() -> perform(put(WEEK + "/days/1"), adjustments));
            Thread.sleep(500);
            assertFalse(adjust.isDone(), "Tilpasningen skal vente på rettens lås");
            Future<MvcResult> other = pool.submit(() -> perform(put(WEEK + "/days/4"), "{\"persons\": 2}"));
            assertEquals(200, other.get(10, TimeUnit.SECONDS).getResponse().getStatus());
            assertFalse(adjust.isDone(), "Tilpasningen venter stadig på retten");
            blocker.commit();
            assertEquals(200, adjust.get(10, TimeUnit.SECONDS).getResponse().getStatus());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(5, jdbc.queryForObject(COUNT, Integer.class));
    }

    @Test
    void toSamtidigePutPåSammeDagBeholderBeggesFelter() throws Exception {
        planPizzaWithLeftovers();
        String adjustments = acceptanceAdjustments(day(1));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            // En tredje transaktion holder ugens lås, så begge PUT venter på den samtidig
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement(
                    "SELECT id FROM week_plan WHERE week_start = '2026-11-16' FOR UPDATE")) {
                lock.executeQuery();
            }
            Future<MvcResult> persons = pool.submit(() -> perform(put(WEEK + "/days/1"), "{\"persons\": 3}"));
            Future<MvcResult> adjust = pool.submit(() -> perform(put(WEEK + "/days/1"), adjustments));
            Thread.sleep(500);
            assertFalse(persons.isDone(), "PUT skal vente på ugens lås");
            assertFalse(adjust.isDone(), "PUT skal vente på ugens lås");
            blocker.commit();
            assertEquals(200, persons.get(10, TimeUnit.SECONDS).getResponse().getStatus());
            assertEquals(200, adjust.get(10, TimeUnit.SECONDS).getResponse().getStatus());
        } finally {
            pool.shutdownNow();
        }
        assertEquals(3, jdbc.queryForObject("SELECT persons FROM plan_meal WHERE day_of_week = 1", Integer.class));
        assertEquals(5, jdbc.queryForObject(COUNT, Integer.class));
        assertEquals("500 g", listLine(shoppingList(), "Testskinke").get("amountText").asText());
    }
}
