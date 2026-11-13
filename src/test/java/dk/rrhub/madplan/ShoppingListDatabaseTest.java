package dk.rrhub.madplan;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dk.rrhub.core.security.HouseholdMemberConverter;
import dk.rrhub.core.security.HouseholdMembers;
import dk.rrhub.madplan.model.WeekPlan;
import dk.rrhub.madplan.service.ShoppingListService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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
import org.springframework.transaction.IllegalTransactionStateException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
 * Indkøbslisten mod en rigtig PostgreSQL (trin 9): fletning ved planændring, revision og 204, husstandstjek og
 * samtidige afkrydsninger. Hele vejen fra HTTP til databasen; kun Clerk-tokenet er falsk.
 *
 * <p><b>Kører kun mod en engangsdatabase</b>, når {@code RRHUB_TEST_DATABASE_URL} er sat (fx en midlertidig
 * {@code postgres:16}-container med database/schema.sql, se README). Testen sletter planer, opskrifter og varer, så
 * den må aldrig pege på udviklingsdatabasen. Uden variablen springes den over, og {@code mvn test} kører uden database.
 * Alle data er opdigtede.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "RRHUB_TEST_DATABASE_URL", matches = "jdbc:postgresql:.+")
class ShoppingListDatabaseTest {

    private static final String WEEK = "/api/weeks/2026-11-09";
    private static final String LIST = WEEK + "/shopping-list";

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

    @Autowired
    private ShoppingListService shoppingLists;

    @MockitoBean
    private JwtDecoder jwtDecoder;

    private int household;
    private int gryde;
    private int suppe;
    private int tomater;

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

        int kolonial = department(household, "Kolonial");
        int groent = department(household, "Frugt & grønt");
        tomater = jdbc.queryForObject("""
                INSERT INTO item (household_id, name, department_id, unit, package_size, package_label)
                VALUES (?, 'Testtomater', ?, 'G', 400, 'dåse') RETURNING id""", Integer.class, household, kolonial);
        int loeg = jdbc.queryForObject("""
                INSERT INTO item (household_id, name, department_id, unit) VALUES (?, 'Testløg', ?, 'STK')
                RETURNING id""", Integer.class, household, groent);

        // Testgryde til 4: 400 g tomater, 2 løg og et ukendt krydderi. Testsuppe til 2: 400 g tomater
        gryde = recipe("Testgryde", 4);
        ingredient(gryde, 0, "Testtomater", tomater, "400", "G");
        ingredient(gryde, 1, "Testløg", loeg, "2", "STK");
        ingredient(gryde, 2, "testkrydderi", null, "1", "TSK");
        suppe = recipe("Testsuppe", 2);
        ingredient(suppe, 0, "Testtomater", tomater, "400", "G");
    }

    // ---------- Hjælpere ----------

    private int department(int householdId, String name) {
        return jdbc.queryForObject("SELECT id FROM department WHERE household_id = ? AND name = ?", Integer.class,
                householdId, name);
    }

    private int recipe(String name, int servings) {
        return jdbc.queryForObject("INSERT INTO recipe (household_id, name, servings) VALUES (?, ?, ?) RETURNING id",
                Integer.class, household, name, servings);
    }

    private void ingredient(int recipeId, int position, String name, Integer itemId, String amount, String unit) {
        jdbc.update("""
                INSERT INTO recipe_ingredient (recipe_id, position, raw_text, name, item_id, amount, unit)
                VALUES (?, ?, ?, ?, ?, CAST(? AS NUMERIC), ?)""",
                recipeId, position, amount + " " + name, name, itemId, amount, unit);
    }

    private RequestPostProcessor as(String subject) {
        return jwt().jwt(j -> j.subject(subject)).authorities(new HouseholdMemberConverter(members)::authorities);
    }

    private MvcResult perform(MockHttpServletRequestBuilder request, String body, String subject) throws Exception {
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mvc.perform(request.with(as(subject))).andReturn();
    }

    private void expect(int status, MvcResult result) throws Exception {
        assertEquals(status, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    }

    private void putDay(int day, int persons, int recipeId) throws Exception {
        expect(200, perform(put(WEEK + "/days/" + day),
                "{\"persons\":" + persons + ",\"recipeId\":" + recipeId + "}", "user_test1"));
    }

    private JsonNode list() throws Exception {
        MvcResult result = perform(get(LIST), null, "user_test1");
        expect(200, result);
        return json.readTree(result.getResponse().getContentAsString());
    }

    /** Linjen med navnet, eller null. */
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

    private static int lineCount(JsonNode list) {
        int count = 0;
        for (JsonNode department : list.get("departments")) {
            count += department.get("lines").size();
        }
        return count;
    }

    private void setStatus(int lineId, String status, String subject) throws Exception {
        expect(200, perform(patch("/api/shopping-list-lines/" + lineId), "{\"status\":\"" + status + "\"}", subject));
    }

    private int addManual(String body) throws Exception {
        MvcResult result = perform(post(LIST + "/lines"), body, "user_test1");
        expect(201, result);
        return json.readTree(result.getResponse().getContentAsString()).get("id").asInt();
    }

    private long revision() {
        return jdbc.queryForObject("SELECT revision FROM shopping_list", Long.class);
    }

    // ---------- Fletning ved planændring ----------

    @Test
    void planændringGiverListeGrupperetPrAfdeling() throws Exception {
        putDay(1, 4, gryde);
        JsonNode list = list();
        assertEquals(3, lineCount(list));
        assertEquals("Frugt & grønt", list.get("departments").get(0).get("name").asText());
        JsonNode tomat = line(list, "Testtomater");
        assertEquals("400 g", tomat.get("amountText").asText());
        assertEquals(1, tomat.get("packages").asInt());
        assertEquals("dåse", tomat.get("packageLabel").asText());
        assertEquals("Testgryde", tomat.get("recipeNames").asText());
        assertEquals("OPEN", tomat.get("status").asText());
        // Den ukendte ingrediens står som fri tekst under Kolonial
        JsonNode krydderi = line(list, "testkrydderi");
        assertNotNull(krydderi);
        assertTrue(krydderi.get("itemId").isNull());
    }

    @Test
    void afkrydsningOverleverEnPlanændring() throws Exception {
        putDay(1, 4, gryde);
        int id = line(list(), "Testtomater").get("id").asInt();
        setStatus(id, "HAVE", "user_test1");

        // Færre personer: 300 g er stadig 1 dåse, så afkrydsningen bevares
        putDay(1, 3, gryde);
        JsonNode tomat = line(list(), "Testtomater");
        assertEquals(id, tomat.get("id").asInt());
        assertEquals("HAVE", tomat.get("status").asText());
        assertFalse(tomat.get("needsRecheck").asBoolean());
        assertEquals("A", tomat.get("updatedBy").asText());
        assertEquals("300 g", tomat.get("amountText").asText());
    }

    @Test
    void flerePakkerPåEnAfkrydsetLinjeGiverOpenOgÆndret() throws Exception {
        putDay(1, 4, gryde);
        int id = line(list(), "Testtomater").get("id").asInt();
        setStatus(id, "BOUGHT", "user_test2");

        // Testsuppe til 2 lægger 400 g til: 800 g er 2 dåser
        putDay(2, 2, suppe);
        JsonNode tomat = line(list(), "Testtomater");
        assertEquals(id, tomat.get("id").asInt());
        assertEquals(2, tomat.get("packages").asInt());
        assertEquals("OPEN", tomat.get("status").asText());
        assertTrue(tomat.get("needsRecheck").asBoolean());
        assertTrue(tomat.get("updatedBy").isNull());
        assertEquals("Testgryde, Testsuppe", tomat.get("recipeNames").asText());

        // En ny afkrydsning fjerner "ændret"
        setStatus(id, "BOUGHT", "user_test2");
        tomat = line(list(), "Testtomater");
        assertFalse(tomat.get("needsRecheck").asBoolean());
        assertEquals("B", tomat.get("updatedBy").asText());
    }

    @Test
    void varerDerIkkeLængereSkalBrugesSlettesMenManuelleBliver() throws Exception {
        putDay(1, 4, gryde);
        setStatus(line(list(), "Testløg").get("id").asInt(), "HAVE", "user_test1");
        int manual = addManual("{\"text\":\"Køkkenrulle\"}");

        expect(200, perform(delete(WEEK + "/days/1"), null, "user_test1"));
        JsonNode list = list();
        assertEquals(1, lineCount(list));
        assertEquals(manual, line(list, "Køkkenrulle").get("id").asInt());
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM shopping_list_line", Integer.class));
    }

    @Test
    void opdaterListeRørerIkkeManuelleLinjer() throws Exception {
        putDay(1, 4, gryde);
        int manual = addManual("{\"text\":\"Ekstra tomater\",\"itemId\":" + tomater + "}");
        setStatus(manual, "BOUGHT", "user_test1");
        int generated = line(list(), "Testtomater").get("id").asInt();

        // Opskriften ændres i hånden: slår først igennem ved "Opdater liste"
        jdbc.update("UPDATE recipe_ingredient SET amount = 1200 WHERE recipe_id = ? AND item_id = ?", gryde, tomater);
        assertEquals("400 g", line(list(), "Testtomater").get("amountText").asText());
        expect(200, perform(post(LIST + "/regenerate"), null, "user_test1"));

        JsonNode list = list();
        assertEquals("1200 g", line(list, "Testtomater").get("amountText").asText());
        assertEquals(generated, line(list, "Testtomater").get("id").asInt());
        JsonNode ekstra = line(list, "Ekstra tomater");
        assertEquals(manual, ekstra.get("id").asInt());
        assertEquals("MANUAL", ekstra.get("source").asText());
        assertEquals("BOUGHT", ekstra.get("status").asText());
        assertTrue(ekstra.get("amountText").isNull());
    }

    // ---------- Revision og 204 ----------

    @Test
    void uændretRevisionGiver204() throws Exception {
        // En uge uden liste har revision 0 og oprettes ikke af GET
        assertEquals(204, perform(get(LIST).param("sinceRevision", "0"), null, "user_test1")
                .getResponse().getStatus());
        assertEquals(0, list().get("revision").asLong());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM week_plan", Integer.class));

        putDay(1, 4, gryde);
        long revision = list().get("revision").asLong();
        assertEquals(revision, revision());
        assertEquals(204, perform(get(LIST).param("sinceRevision", String.valueOf(revision)), null, "user_test1")
                .getResponse().getStatus());

        // "Opdater liste" uden ændringer tæller ikke op
        expect(200, perform(post(LIST + "/regenerate"), null, "user_test1"));
        assertEquals(revision, revision());

        setStatus(line(list(), "Testtomater").get("id").asInt(), "HAVE", "user_test1");
        MvcResult changed = perform(get(LIST).param("sinceRevision", String.valueOf(revision)), null, "user_test1");
        expect(200, changed);
        assertEquals(revision + 1, json.readTree(changed.getResponse().getContentAsString()).get("revision").asLong());
    }

    // ---------- Husstand og sletning ----------

    @Test
    void linjeFraEnAndenHusstandGiver404() throws Exception {
        int other = jdbc.queryForObject("INSERT INTO household (name) VALUES ('Anden testhusstand') RETURNING id",
                Integer.class);
        int week = jdbc.queryForObject(
                "INSERT INTO week_plan (household_id, week_start) VALUES (?, DATE '2026-11-09') RETURNING id",
                Integer.class, other);
        int list = jdbc.queryForObject("INSERT INTO shopping_list (week_plan_id) VALUES (?) RETURNING id",
                Integer.class, week);
        int line = jdbc.queryForObject("""
                INSERT INTO shopping_list_line (shopping_list_id, source, text) VALUES (?, 'MANUAL', 'Fremmed vare')
                RETURNING id""", Integer.class, list);

        expect(404, perform(patch("/api/shopping-list-lines/" + line), "{\"status\":\"BOUGHT\"}", "user_test1"));
        expect(404, perform(delete("/api/shopping-list-lines/" + line), null, "user_test1"));
        assertEquals("OPEN", jdbc.queryForObject("SELECT status FROM shopping_list_line WHERE id = ?",
                String.class, line));
        // Og den anden husstands liste vises ikke for samme uge
        assertEquals(0, lineCount(list()));
    }

    @Test
    void genereretLinjeKanIkkeSlettesMenManuelKan() throws Exception {
        putDay(1, 4, gryde);
        int generated = line(list(), "Testtomater").get("id").asInt();
        expect(409, perform(delete("/api/shopping-list-lines/" + generated), null, "user_test1"));
        assertNotNull(line(list(), "Testtomater"));

        int manual = addManual("{\"text\":\"Køkkenrulle\"}");
        long revision = revision();
        expect(204, perform(delete("/api/shopping-list-lines/" + manual), null, "user_test1"));
        assertNull(line(list(), "Køkkenrulle"));
        assertEquals(revision + 1, revision());
    }

    // ---------- Samtidighed ----------

    @Test
    void toSamtidigeAfkrydsningerPåForskelligeLinjerGemmesBegge() throws Exception {
        putDay(1, 4, gryde);
        JsonNode before = list();
        int tomat = line(before, "Testtomater").get("id").asInt();
        int loeg = line(before, "Testløg").get("id").asInt();
        long revision = revision();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = dataSource.getConnection()) {
            // En tredje transaktion holder listens lås, så begge afkrydsninger står og venter på samme tid
            blocker.setAutoCommit(false);
            try (PreparedStatement lock = blocker.prepareStatement("SELECT id FROM shopping_list FOR UPDATE")) {
                lock.executeQuery();
            }
            Future<MvcResult> a = pool.submit(patchLater(tomat, "BOUGHT", "user_test1"));
            Future<MvcResult> b = pool.submit(patchLater(loeg, "HAVE", "user_test2"));
            Thread.sleep(500);
            assertFalse(a.isDone(), "Afkrydsningen skal vente på listens lås");
            assertFalse(b.isDone(), "Afkrydsningen skal vente på listens lås");
            blocker.commit();

            expect(200, a.get(10, TimeUnit.SECONDS));
            expect(200, b.get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        JsonNode after = list();
        assertEquals("BOUGHT", line(after, "Testtomater").get("status").asText());
        assertEquals("A", line(after, "Testtomater").get("updatedBy").asText());
        assertEquals("HAVE", line(after, "Testløg").get("status").asText());
        assertEquals("B", line(after, "Testløg").get("updatedBy").asText());
        assertEquals(revision + 2, revision());
    }

    @Test
    void afkrydsningOgPlanændringSamtidigGiverIngenDeadlock() throws Exception {
        putDay(1, 4, gryde);
        int tomat = line(list(), "Testtomater").get("id").asInt();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<MvcResult>> results = new ArrayList<>();
            for (int i = 0; i < 10; i++) {
                int persons = 3 + i % 2;
                results.add(pool.submit(() -> perform(put(WEEK + "/days/1"),
                        "{\"persons\":" + persons + "}", "user_test1")));
                results.add(pool.submit(patchLater(tomat, i % 2 == 0 ? "HAVE" : "BOUGHT", "user_test2")));
                results.add(pool.submit(() -> perform(post(LIST + "/regenerate"), null, "user_test1")));
            }
            for (Future<MvcResult> result : results) {
                expect(200, result.get(30, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        // Linjen er der stadig, og der er kun én genereret linje pr. vare
        assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM shopping_list_line WHERE item_id = ? AND source = 'GENERATED'",
                Integer.class, tomater));
        assertNotNull(line(list(), "Testtomater"));
    }

    @Test
    void genberegningUdenTransaktionAfvises() {
        // recalculate antager, at ugen allerede er låst i kalderens transaktion (Propagation.MANDATORY)
        WeekPlan week = new WeekPlan(null, java.time.LocalDate.of(2026, 11, 9));
        assertThrows(IllegalTransactionStateException.class, () -> shoppingLists.recalculate(week));
    }

    // ---------- QA trin 9 ----------

    @Test
    void ukendteNavneSomPostgresGørEnsGiverIkke409() throws Exception {
        // Java og Postgres er ikke enige om små bogstaver: toLowerCase giver "οδος" (slut-sigma) for "ΟΔΟΣ" og "οδοσ"
        // for "οδοσ", men lower() i Postgres giver "οδοσ" for begge. Merger og beregner ser to navne, det unikke
        // indeks (shopping_list_id, lower(text)) ser ét, og planændringen fejler med 409 og rulles tilbage.
        int ret = recipe("Testgræsk", 2);
        ingredient(ret, 0, "ΟΔΟΣ", null, "1", "STK");
        ingredient(ret, 1, "οδοσ", null, "1", "STK");
        putDay(1, 2, ret);
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM shopping_list_line WHERE source = 'GENERATED'",
                Integer.class));
    }

    @Test
    void slettetOpskriftIPlanenSlårIgennemVedOpdaterListe() throws Exception {
        putDay(1, 4, gryde);
        int manual = addManual("{\"text\":\"Køkkenrulle\"}");
        setStatus(line(list(), "Testtomater").get("id").asInt(), "BOUGHT", "user_test1");
        long revision = revision();

        expect(204, perform(delete("/api/recipes/" + gryde), null, "user_test1"));
        // Beslutning: sletning af en opskrift genberegner ikke listen
        assertEquals(revision, revision());
        assertNotNull(line(list(), "Testtomater"));

        expect(200, perform(post(LIST + "/regenerate"), null, "user_test1"));
        JsonNode list = list();
        assertEquals(1, lineCount(list));
        assertEquals(manual, line(list, "Køkkenrulle").get("id").asInt());
        assertEquals(revision + 1, revision());
    }

    @Test
    void mangeSamtidigeAfkrydsningerOgPlanændringerMisterIngenOgTællerPræcist() throws Exception {
        int mel = jdbc.queryForObject("""
                INSERT INTO item (household_id, name, department_id, unit, package_size)
                VALUES (?, 'Testmel', ?, 'G', 1000) RETURNING id""", Integer.class, household,
                department(household, "Kolonial"));
        int broed = recipe("Testbrød", 2);
        ingredient(broed, 0, "Testmel", mel, "500", "G");
        putDay(1, 4, gryde);
        JsonNode before = list();
        int[] ids = {line(before, "Testtomater").get("id").asInt(), line(before, "Testløg").get("id").asInt(),
                line(before, "testkrydderi").get("id").asInt()};
        String[] statuses = {"OPEN", "HAVE", "BOUGHT"};
        long start = revision();
        int perLine = 20;
        int toggles = 10;

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<MvcResult>> patches = new ArrayList<>();
            List<Future<?>> plan = new ArrayList<>();
            // Hver linje får sine PATCH i rækkefølge (A og B skiftes), linjerne sideløbende med hinanden
            for (int l = 0; l < ids.length; l++) {
                int id = ids[l];
                int offset = l;
                patches.add(pool.submit(() -> {
                    MvcResult last = null;
                    for (int n = 0; n < perLine; n++) {
                        last = perform(patch("/api/shopping-list-lines/" + id),
                                "{\"status\":\"" + statuses[(n + offset) % 3] + "\"}",
                                n % 2 == 0 ? "user_test1" : "user_test2");
                        expect(200, last);
                    }
                    return last;
                }));
            }
            // Planen ændres samtidig med en ret, der ikke deler varer med de afkrydsede linjer
            plan.add(pool.submit(() -> {
                for (int n = 0; n < toggles / 2; n++) {
                    putDay(2, 2, broed);
                    expect(200, perform(delete(WEEK + "/days/2"), null, "user_test2"));
                }
                return null;
            }));
            plan.add(pool.submit(() -> {
                for (int n = 0; n < 10; n++) {
                    expect(200, perform(post(LIST + "/regenerate"), null, "user_test1"));
                }
                return null;
            }));
            for (Future<MvcResult> f : patches) {
                f.get(60, TimeUnit.SECONDS);
            }
            for (Future<?> f : plan) {
                f.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        JsonNode after = list();
        for (int l = 0; l < ids.length; l++) {
            String expected = statuses[(perLine - 1 + l) % 3];
            assertEquals(expected, jdbc.queryForObject("SELECT status FROM shopping_list_line WHERE id = ?",
                    String.class, ids[l]), "Afkrydsningen på linje " + ids[l] + " er tabt");
            assertEquals("B", jdbc.queryForObject("""
                    SELECT u.initials FROM shopping_list_line l JOIN app_user u ON u.id = l.updated_by
                    WHERE l.id = ?""", String.class, ids[l]));
        }
        assertNull(line(after, "Testmel"));
        assertEquals(3, lineCount(after));
        // Hver PATCH og hver planændring tæller op præcis én gang; "Opdater liste" uden ændringer tæller ikke
        assertEquals(start + (long) ids.length * perLine + toggles, revision());
    }

    @Test
    void samtidigeÆndringerIEnUgeDerIkkeFindesOpretterÉnUgeOgÉnListe() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(12);
        try {
            List<Future<MvcResult>> results = new ArrayList<>();
            for (int day = 1; day <= 7; day++) {
                int d = day;
                results.add(pool.submit(() -> perform(put(WEEK + "/days/" + d),
                        "{\"persons\":2,\"recipeId\":" + (d % 2 == 0 ? gryde : suppe) + "}",
                        d % 2 == 0 ? "user_test1" : "user_test2")));
            }
            for (int i = 0; i < 8; i++) {
                int n = i;
                results.add(pool.submit(() -> perform(post(LIST + "/lines"), "{\"text\":\"Testting " + n + "\"}",
                        n % 2 == 0 ? "user_test1" : "user_test2")));
            }
            for (Future<MvcResult> result : results) {
                int status = result.get(30, TimeUnit.SECONDS).getResponse().getStatus();
                assertTrue(status == 200 || status == 201, "Status " + status);
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM week_plan", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM shopping_list", Integer.class));
        assertEquals(8, jdbc.queryForObject("SELECT count(*) FROM shopping_list_line WHERE source = 'MANUAL'",
                Integer.class));
        assertEquals(7, jdbc.queryForObject("SELECT count(*) FROM plan_meal", Integer.class));
        // Tomater, løg og krydderi: én genereret linje pr. vare og navn
        assertEquals(3, jdbc.queryForObject("SELECT count(*) FROM shopping_list_line WHERE source = 'GENERATED'",
                Integer.class));
    }

    private Callable<MvcResult> patchLater(int lineId, String status, String subject) {
        return () -> perform(patch("/api/shopping-list-lines/" + lineId), "{\"status\":\"" + status + "\"}", subject);
    }
}
