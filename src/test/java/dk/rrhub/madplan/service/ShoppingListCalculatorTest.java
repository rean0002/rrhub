package dk.rrhub.madplan.service;

import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.madplan.model.CalculatedLine;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.PlanMeal;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeAdjustment;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.RecipeStep;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.model.WeekPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reglerne for indkøbslisten (plan-v1, regel 2-3), uden database. Alle retter og tal er opdigtede.
 */
class ShoppingListCalculatorTest {

    private static final int KOLONIAL = 5;
    private static final int GROENT = 1;
    private static final int KOED = 3;

    private final ShoppingListCalculator calculator = new ShoppingListCalculator();
    private final List<PlanMeal> meals = new ArrayList<>();
    private Household household;
    private WeekPlan week;
    private Department groent;
    private Department koed;
    private Department kolonial;
    private int nextId = 100;

    @BeforeEach
    void setUp() {
        household = withId(new Household("Testhusstand"), 1);
        week = withId(new WeekPlan(household, LocalDate.of(2026, 11, 9)), 10);
        groent = withId(new Department(household, "Frugt & grønt", (short) 1), GROENT);
        koed = withId(new Department(household, "Kød & fisk", (short) 3), KOED);
        kolonial = withId(new Department(household, "Kolonial", (short) 5), KOLONIAL);
    }

    // ---------- Hjælpere ----------

    private static <T> T withId(T entity, int id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private Item item(String name, Department department, Unit unit, String packageSize) {
        return withId(new Item(household, name, department, unit,
                packageSize == null ? null : new BigDecimal(packageSize), null, false), nextId++);
    }

    private Item staple(String name, Unit unit) {
        return withId(new Item(household, name, kolonial, unit, null, null, true), nextId++);
    }

    private Recipe recipe(String name, int servings) {
        return withId(new Recipe(household, name, (short) servings, null, null), nextId++);
    }

    private static void ingredient(Recipe recipe, Item item, String name, String amountMin, String amount,
                                   Unit unit, String unitLabel) {
        recipe.addIngredient(new RecipeIngredient.Data(null, name, name,
                amountMin == null ? null : new BigDecimal(amountMin),
                amount == null ? null : new BigDecimal(amount), unit, unitLabel, null), item, null);
    }

    private static void ingredient(Recipe recipe, Item item, String amount, Unit unit) {
        ingredient(recipe, item, item.getName().toLowerCase(), null, amount, unit, null);
    }

    private static void unknown(Recipe recipe, String name, String amount, Unit unit) {
        ingredient(recipe, null, name, null, amount, unit, null);
    }

    private PlanMeal day(int day, int persons, Recipe recipe) {
        PlanMeal meal = withId(new PlanMeal(week, (short) day, (short) persons), nextId++);
        meal.plan((short) persons, recipe, null);
        meals.add(meal);
        return meal;
    }

    private PlanMeal leftovers(int day, int persons, PlanMeal source) {
        PlanMeal meal = withId(new PlanMeal(week, (short) day, (short) persons), nextId++);
        meal.plan((short) persons, null, source);
        meals.add(meal);
        return meal;
    }

    private List<CalculatedLine> calculate() {
        return calculator.calculate(meals, KOLONIAL);
    }

    private CalculatedLine only() {
        List<CalculatedLine> lines = calculate();
        assertEquals(1, lines.size(), () -> "forventede én linje, fik " + lines);
        return lines.get(0);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertTrue(actual != null && new BigDecimal(expected).compareTo(actual) == 0,
                () -> "forventede " + expected + ", fik " + actual);
    }

    // ---------- Skalering ----------

    @Test
    void mængdenSkaleresMedPersonerOverPortioner() {
        Item pasta = item("Pasta", kolonial, Unit.G, "500");
        Recipe gryde = recipe("Testgryde", 4);
        ingredient(gryde, pasta, "400", Unit.G);
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertEquals(pasta.getId(), line.itemId());
        assertNull(line.text());
        assertEquals(KOLONIAL, line.departmentId());
        assertAmount("200", line.neededAmount());
        assertEquals(Unit.G, line.neededUnit());
        assertEquals(1, line.packages());
        assertEquals("200 g", line.amountText());
        assertEquals(List.of("Testgryde"), line.recipeNames());
    }

    @Test
    void vælgSelvGruppenTællerKunDetValgteOgIntetUdenValg() {
        // Trin 7e: i en "vælg selv"-gruppe kommer kun det valgte på listen; er intet valgt, kommer intet fra gruppen
        Item skinke = item("Skinke", koed, Unit.G, null);
        Item ananas = item("Ananas", kolonial, Unit.PK, null);
        Item mel = item("Mel", kolonial, Unit.G, null);
        Recipe pizza = recipe("Testpizza", 4);
        RecipeIngredient skinkeLinje = pizza.addIngredient(new RecipeIngredient.Data("Fyld", "500 g skinke", "skinke",
                null, new BigDecimal("500"), Unit.G, null, null, true), skinke, List.of(), null);
        pizza.addIngredient(new RecipeIngredient.Data("Fyld", "1 dåse ananas", "ananas", null, BigDecimal.ONE,
                Unit.PK, "dåse", null, true), ananas, List.of(), null);
        ingredient(pizza, mel, "400", Unit.G);
        PlanMeal mandag = day(1, 4, pizza);

        List<CalculatedLine> lines = calculate();
        assertEquals(List.of(mel.getId()), lines.stream().map(CalculatedLine::itemId).toList());

        lines = calculator.calculate(meals, Map.of(),
                Map.of(mandag.getId(), List.of(RecipeAdjustment.choose(mandag, pizza, skinkeLinje))), KOLONIAL);
        assertEquals(List.of(skinke.getId(), mel.getId()), lines.stream().map(CalculatedLine::itemId).toList());
        assertEquals("500 g", lines.get(0).amountText());
    }

    // ---------- Dagens tilpasning (trin 7e) ----------

    @Test
    void testpizzaMedResterValgtFyldRettetMængdeFjernetOgTilføjetLinje() {
        // Plan 7e: Testpizza til 4 med 500 g skinke, mandag 2 + rester tirsdag 2. Skinke og champignon valgt, skinke
        // rettet til 200 g til 2 personer giver 400 g og ingen ananas. Fjernet hvidløg er væk, "1 dåse majs" til 2
        // personer giver 2 dåser
        Item skinke = item("Skinke", koed, Unit.G, null);
        Item champignon = item("Champignon", groent, Unit.G, "250");
        Item ananas = item("Ananas", kolonial, Unit.PK, null);
        Item hvidloeg = item("Hvidløg", groent, Unit.STK, null);
        Item majs = withId(new Item(household, "Majs", kolonial, Unit.PK, BigDecimal.ONE, "dåse", false), nextId++);
        Recipe pizza = recipe("Testpizza", 4);
        RecipeIngredient skinkeLinje = pizza.addIngredient(new RecipeIngredient.Data("Fyld", "500 g skinke", "skinke",
                null, new BigDecimal("500"), Unit.G, null, null, true), skinke, List.of(), null);
        RecipeIngredient champignonLinje = pizza.addIngredient(new RecipeIngredient.Data("Fyld", "250 g champignon",
                "champignon", null, new BigDecimal("250"), Unit.G, null, null, true), champignon, List.of(), null);
        pizza.addIngredient(new RecipeIngredient.Data("Fyld", "1 dåse ananas", "ananas", null, BigDecimal.ONE,
                Unit.PK, "dåse", null, true), ananas, List.of(), null);
        RecipeIngredient hvidloegLinje = pizza.addIngredient(new RecipeIngredient.Data("Dej", "2 fed hvidløg",
                "hvidløg", null, new BigDecimal("2"), null, "fed", null), hvidloeg, List.of(), null);
        PlanMeal mandag = day(1, 2, pizza);
        leftovers(2, 2, mandag);

        List<RecipeAdjustment> adjustments = List.of(
                RecipeAdjustment.choose(mandag, pizza, skinkeLinje),
                RecipeAdjustment.choose(mandag, pizza, champignonLinje),
                RecipeAdjustment.change(mandag, pizza, skinkeLinje, null, new BigDecimal("200"), 2),
                RecipeAdjustment.remove(mandag, pizza, hvidloegLinje),
                RecipeAdjustment.add(mandag, pizza, "1 dåse majs", "majs",
                        new RecipeAdjustment.Amount(null, BigDecimal.ONE, Unit.PK, "dåse"), null, majs, 2));
        List<CalculatedLine> lines = calculator.calculate(meals, Map.of(), Map.of(mandag.getId(), adjustments),
                KOLONIAL);

        assertEquals(List.of(skinke.getId(), champignon.getId(), majs.getId()),
                lines.stream().map(CalculatedLine::itemId).toList());
        assertEquals("400 g", lines.get(0).amountText());
        assertEquals("250 g", lines.get(1).amountText());
        assertEquals(1, lines.get(1).packages());
        assertEquals("2 dåse", lines.get(2).amountText());
        assertEquals(2, lines.get(2).packages());
        assertEquals(List.of("Testpizza"), lines.get(2).recipeNames());
    }

    @Test
    void enTilføjetUkendtLinjeKommerUnderKolonialOgLæggesSammenMedSammeNavn() {
        Recipe gryde = recipe("Testgryde", 2);
        unknown(gryde, "Rucola", "50", Unit.G);
        PlanMeal mandag = day(1, 2, gryde);
        RecipeAdjustment rucola = RecipeAdjustment.add(mandag, gryde, "1 pose rucola", "rucola",
                new RecipeAdjustment.Amount(null, new BigDecimal("100"), Unit.G, null), null, null, 4);

        CalculatedLine line = calculator.calculate(meals, Map.of(), Map.of(mandag.getId(), List.of(rucola)), KOLONIAL)
                .get(0);
        assertEquals("Rucola", line.text());
        assertEquals(KOLONIAL, line.departmentId());
        assertEquals("100 g", line.amountText());
    }

    @Test
    void enRettelseMedAndenEnhedEllerTilEnAndenRetIgnoreres() {
        Item mel = item("Mel", kolonial, Unit.G, null);
        Recipe gryde = recipe("Testgryde", 2);
        RecipeIngredient melLinje = gryde.addIngredient(new RecipeIngredient.Data(null, "200 g mel", "mel", null,
                new BigDecimal("200"), Unit.G, null, null), mel, null);
        PlanMeal mandag = day(1, 2, gryde);
        RecipeAdjustment change = RecipeAdjustment.change(mandag, gryde, melLinje, null, new BigDecimal("500"), 2);
        // Opskriften er rettet til dl bagefter: rettelsen passer ikke længere
        ReflectionTestUtils.setField(melLinje, "unit", Unit.DL);
        ReflectionTestUtils.setField(melLinje, "amount", new BigDecimal("3"));
        Recipe andenRet = recipe("Testsuppe", 2);
        RecipeAdjustment fremmed = RecipeAdjustment.remove(mandag, gryde, melLinje);
        ReflectionTestUtils.setField(fremmed, "recipe", andenRet);

        CalculatedLine line = calculator.calculate(meals, Map.of(), Map.of(mandag.getId(), List.of(change, fremmed)),
                KOLONIAL).get(0);
        assertEquals("3 dl", line.amountText());
    }

    @Test
    void delOpskriftensVælgSelvGrupperTællerSomAlleValgtOgEtRettetAntalGangeSkalerer() {
        Item avocado = item("Avocado", groent, Unit.STK, null);
        Item lime = item("Lime", groent, Unit.STK, null);
        Recipe guacamole = recipe("Guacamole", 4);
        guacamole.addIngredient(new RecipeIngredient.Data("Topping", "2 avocado", "avocado", null,
                new BigDecimal("2"), Unit.STK, null, null, true), avocado, List.of(), null);
        guacamole.addIngredient(new RecipeIngredient.Data("Topping", "1 lime", "lime", null, BigDecimal.ONE,
                Unit.STK, null, null, true), lime, List.of(), null);
        Recipe tacos = recipe("Testtacos", 2);
        RecipeIngredient del = tacos.addIngredient(new RecipeIngredient.Data(null, "1 portion guacamole", "guacamole",
                null, BigDecimal.ONE, null, "portion", null), null, List.of(), guacamole);
        PlanMeal mandag = day(1, 2, tacos);
        Map<Integer, Recipe> components = Map.of(guacamole.getId(), guacamole);

        List<CalculatedLine> lines = calculator.calculate(meals, components, Map.of(), KOLONIAL);
        assertEquals(List.of("2 stk", "1 stk"), lines.stream().map(CalculatedLine::amountText).toList());

        // "2 portioner til 4 personer" på en dag til 2 er 1 gang
        RecipeAdjustment halv = RecipeAdjustment.change(mandag, tacos, del, null, new BigDecimal("2"), 4);
        lines = calculator.calculate(meals, components, Map.of(mandag.getId(), List.of(halv)), KOLONIAL);
        assertEquals(List.of("2 stk", "1 stk"), lines.stream().map(CalculatedLine::amountText).toList());
        RecipeAdjustment dobbelt = RecipeAdjustment.change(mandag, tacos, del, null, new BigDecimal("2"), 2);
        lines = calculator.calculate(meals, components, Map.of(mandag.getId(), List.of(dobbelt)), KOLONIAL);
        assertEquals(List.of("4 stk", "2 stk"), lines.stream().map(CalculatedLine::amountText).toList());
    }

    @Test
    void ingrediensVedFlereTrinTællerKunÉnGang() {
        // "Hak løget" og "Steg løget": samme linje ved to trin er stadig ét løg
        Item loeg = item("Løg", groent, Unit.STK, null);
        Recipe gryde = recipe("Testgryde", 2);
        RecipeStep hak = gryde.addStep("Hak løget.");
        RecipeStep steg = gryde.addStep("Steg løget.");
        gryde.addIngredient(new RecipeIngredient.Data(null, "1 løg", "løg", null, new BigDecimal("1"), Unit.STK,
                null, null), loeg, List.of(hak, steg), null);
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertAmount("1", line.neededAmount());
        assertEquals("1 stk", line.amountText());
        assertEquals(List.of("Testgryde"), line.recipeNames());
    }

    @Test
    void absurdMangePakkerGiverIngenPakkerOgIngenFejl() {
        // En tastefejl: 0,001 g pr. pakke og 9.999.999 kg til 20 personer af en ret til 1 ville give 2e17 pakker
        Item mel = item("Mel", kolonial, Unit.G, "0.001");
        Recipe gryde = recipe("Testgryde", 1);
        ingredient(gryde, mel, "9999999.999", Unit.KG);
        day(1, 20, gryde);
        CalculatedLine line = only();
        assertNull(line.packages());
        assertTrue(line.amountText().endsWith(" kg"));
    }

    @Test
    void ligeUnderGrænsenGiverPakker() {
        Item mel = item("Mel", kolonial, Unit.G, "1");
        Recipe gryde = recipe("Testgryde", 1);
        ingredient(gryde, mel, String.valueOf(ShoppingListCalculator.MAX_PACKAGES), Unit.G);
        day(1, 1, gryde);
        assertEquals(ShoppingListCalculator.MAX_PACKAGES, only().packages());

        meals.clear();
        Recipe stor = recipe("Teststor", 1);
        ingredient(stor, mel, String.valueOf(ShoppingListCalculator.MAX_PACKAGES + 1L), Unit.G);
        day(1, 1, stor);
        assertNull(only().packages());
    }

    @Test
    void ukendteNavneMedSammeNøgleLæggesSammenOgsåNårJavaOgPostgresErUenige() {
        Recipe ret = recipe("Testgræsk", 2);
        unknown(ret, "ΟΔΟΣ", "1", Unit.STK);
        unknown(ret, "οδοσ", "1", Unit.STK);
        day(1, 2, ret);
        CalculatedLine line = only();
        assertEquals("ΟΔΟΣ", line.text());
        assertEquals("2 stk", line.amountText());
    }

    @Test
    void halvtSåMangePersonerGiverDecimalerMedKomma() {
        Item agurk = item("Agurk", groent, Unit.STK, null);
        Recipe salat = recipe("Testsalat", 4);
        ingredient(salat, agurk, "1.5", Unit.STK);
        day(1, 2, salat);

        CalculatedLine line = only();
        assertAmount("0.75", line.neededAmount());
        assertEquals("0,75 stk", line.amountText());
    }

    @Test
    void treTilFireAndelårGiverFire() {
        Item andelaar = item("Andelår", koed, Unit.STK, null);
        Recipe and = recipe("Testand", 4);
        ingredient(and, andelaar, "andelår", "3", "4", Unit.STK, null);
        day(1, 4, and);

        CalculatedLine line = only();
        assertAmount("4", line.neededAmount());
        assertEquals(Unit.STK, line.neededUnit());
        assertEquals("4 stk", line.amountText());
        assertEquals(KOED, line.departmentId());
    }

    @Test
    void intervalGiverPakkerUdFraDenHøjeVærdi() {
        Item andelaar = item("Andelår", koed, Unit.STK, "2");
        Recipe and = recipe("Testand", 4);
        ingredient(and, andelaar, "andelår", "3", "4", Unit.STK, null);
        day(1, 4, and);

        assertEquals(2, only().packages());
    }

    // ---------- Rester og tomme dage ----------

    @Test
    void resterSkalererKildedagensRetMedAllePersoner() {
        Item linser = item("Røde linser", kolonial, Unit.G, "500");
        Recipe dal = recipe("Testdal", 2);
        ingredient(dal, linser, "200", Unit.G);
        PlanMeal monday = day(1, 2, dal);
        leftovers(2, 2, monday);
        leftovers(4, 1, monday);

        CalculatedLine line = only();
        assertAmount("500", line.neededAmount());
        assertEquals(1, line.packages());
        assertEquals(List.of("Testdal"), line.recipeNames());
    }

    @Test
    void restedageGiverIntetAlene() {
        Item linser = item("Røde linser", kolonial, Unit.G, "500");
        Recipe dal = recipe("Testdal", 2);
        ingredient(dal, linser, "200", Unit.G);
        PlanMeal monday = day(1, 2, dal);
        leftovers(2, 2, monday);
        // Kildedagen har mistet sin ret: hverken kilde eller restedag giver varer
        monday.plan((short) 2, null, null);

        assertTrue(calculate().isEmpty());
    }

    @Test
    void tommeDageOgSlettedeRetterGiverIntet() {
        Recipe slettet = recipe("Slettet testret", 2);
        ingredient(slettet, item("Ris", kolonial, Unit.G, "1000"), "300", Unit.G);
        PlanMeal deleted = day(1, 2, slettet);
        // ON DELETE SET NULL: dagen findes stadig, men uden ret
        ReflectionTestUtils.setField(deleted, "recipe", null);
        day(2, 2, null);

        assertTrue(calculate().isEmpty());
        assertTrue(calculator.calculate(List.of(), KOLONIAL).isEmpty());
    }

    // ---------- Summering, omregning og pakker ----------

    @Test
    void summenRegnesIGramPåTværsAfRetterOgEnheder() {
        Item kartofler = item("Kartofler", groent, Unit.KG, "1");
        Recipe mos = recipe("Testmos", 2);
        ingredient(mos, kartofler, "0.5", Unit.KG);
        Recipe bage = recipe("Testbagekartofler", 2);
        ingredient(bage, kartofler, "700", Unit.G);
        day(1, 2, mos);
        day(3, 2, bage);

        CalculatedLine line = only();
        assertAmount("1200", line.neededAmount());
        assertEquals(Unit.G, line.neededUnit());
        assertEquals(2, line.packages());
        assertEquals("1200 g", line.amountText());
        assertEquals(List.of("Testmos", "Testbagekartofler"), line.recipeNames());
    }

    @Test
    void volumenOmregnesTilMl() {
        Item floede = item("Madlavningsfløde", kolonial, Unit.L, "0.25");
        Recipe suppe = recipe("Testsuppe", 2);
        ingredient(suppe, floede, "1", Unit.DL);
        ingredient(suppe, floede, "2", Unit.SPSK);
        ingredient(suppe, floede, "1", Unit.TSK);
        day(1, 2, suppe);

        CalculatedLine line = only();
        assertAmount("135", line.neededAmount());
        assertEquals(Unit.ML, line.neededUnit());
        assertEquals("135 ml", line.amountText());
        assertEquals(1, line.packages());
    }

    @Test
    void sammeEnhedVisesSomSkrevet() {
        Item floede = item("Madlavningsfløde", kolonial, Unit.L, "0.25");
        Recipe suppe = recipe("Testsuppe", 2);
        ingredient(suppe, floede, "2", Unit.DL);
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, floede, "1.5", Unit.DL);
        day(1, 2, suppe);
        day(2, 2, gryde);

        CalculatedLine line = only();
        assertEquals("3,5 dl", line.amountText());
        assertAmount("350", line.neededAmount());
        assertEquals(Unit.ML, line.neededUnit());
        assertEquals(2, line.packages());
    }

    @Test
    void summenRundesTilTreDecimalerFørPakker() {
        // 3 × (1 × 2 / 3) = 2,0000000000000001 uden afrunding, hvilket ville give 3 pakker
        Item citron = item("Citron", groent, Unit.STK, "1");
        for (int day = 1; day <= 3; day++) {
            Recipe recipe = recipe("Testret " + day, 3);
            ingredient(recipe, citron, "1", Unit.STK);
            day(day, 2, recipe);
        }

        CalculatedLine line = only();
        assertAmount("2", line.neededAmount());
        assertEquals(2, line.packages());
        assertEquals("2 stk", line.amountText());
    }

    @Test
    void utenPakkestørrelseVisesKunMængden() {
        Item mel = item("Hvedemel", kolonial, Unit.G, null);
        Recipe brod = recipe("Testbrød", 1);
        ingredient(brod, mel, "650", Unit.G);
        day(1, 1, brod);

        CalculatedLine line = only();
        assertNull(line.packages());
        assertAmount("650", line.neededAmount());
        assertEquals("650 g", line.amountText());
    }

    @Test
    void pkLæggesDirekteTilPakker() {
        Item tomater = item("Hakkede tomater", kolonial, Unit.G, "400");
        Recipe gryde = recipe("Testgryde", 4);
        ingredient(gryde, tomater, "hakkede tomater", null, "1", Unit.PK, "dåse");
        Recipe suppe = recipe("Testsuppe", 2);
        ingredient(suppe, tomater, "300", Unit.G);
        day(1, 8, gryde);
        day(2, 2, suppe);

        CalculatedLine line = only();
        // 2 dåser fra PK plus ceil(300 / 400) = 1
        assertEquals(3, line.packages());
        assertEquals("300 g + 2 dåse", line.amountText());
        assertNull(line.neededAmount());
    }

    @Test
    void pkAleneGiverPakkerSomMængde() {
        Item koriander = item("Koriander", groent, Unit.PK, "1");
        Recipe salat = recipe("Testsalat", 2);
        ingredient(salat, koriander, "koriander", null, "1", Unit.PK, "bundt");
        Recipe suppe = recipe("Testsuppe", 2);
        ingredient(suppe, koriander, "koriander", null, "1", Unit.PK, null);
        day(1, 2, salat);
        day(2, 3, suppe);

        CalculatedLine line = only();
        // 1 bundt + 1,5 pk = 2,5 pakker, rundet op til 3
        assertEquals("1 bundt + 1,5 pk", line.amountText());
        assertAmount("2.5", line.neededAmount());
        assertEquals(Unit.PK, line.neededUnit());
        assertEquals(3, line.packages());
    }

    @Test
    void treFedHvidløgGiverTreFedOgEnPakke() {
        Item hvidloeg = item("Hvidløg", groent, Unit.STK, "1");
        Recipe gryde = recipe("Testgryde", 4);
        ingredient(gryde, hvidloeg, "hvidløg", null, "3", null, "fed");
        day(1, 4, gryde);

        CalculatedLine line = only();
        assertEquals("3 fed", line.amountText());
        assertEquals(1, line.packages());
        assertNull(line.neededAmount());
        assertNull(line.neededUnit());
    }

    @Test
    void ordLæggesSammenUdenHensynTilStoreBogstaver() {
        Item hvidloeg = item("Hvidløg", groent, Unit.STK, "1");
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, hvidloeg, "hvidløg", null, "2", null, "fed");
        Recipe dressing = recipe("Testdressing", 2);
        ingredient(dressing, hvidloeg, "hvidløg", null, "1", null, "Fed ");
        day(1, 2, gryde);
        day(2, 2, dressing);

        CalculatedLine line = only();
        assertEquals("3 fed", line.amountText());
        assertEquals(1, line.packages());
    }

    @Test
    void delePåTværsAfDimensionerVisesSomTekst() {
        Item guleroedder = item("Gulerødder", groent, Unit.G, "1000");
        Recipe suppe = recipe("Testsuppe", 2);
        ingredient(suppe, guleroedder, "500", Unit.G);
        Recipe salat = recipe("Testsalat", 2);
        ingredient(salat, guleroedder, "2", Unit.STK);
        day(1, 2, suppe);
        day(2, 2, salat);

        CalculatedLine line = only();
        assertEquals("500 g + 2 stk", line.amountText());
        assertNull(line.neededAmount());
        // ceil(500 / 1000) = 1, og stykkerne kan ikke omregnes, så mindst 1
        assertEquals(1, line.packages());
    }

    @Test
    void delSomIkkeKanOmregnesGiverMindstEnPakke() {
        Item tomater = item("Hakkede tomater", kolonial, Unit.PK, "1");
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, tomater, "200", Unit.G);
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertEquals("200 g", line.amountText());
        assertEquals(1, line.packages());
    }

    @Test
    void ingrediensUdenMængdeKommerPåListenMedEnPakke() {
        Item ris = item("Ris", kolonial, Unit.G, "1000");
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, ris, "kogte ris", null, null, null, null);
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertNull(line.amountText());
        assertNull(line.neededAmount());
        assertEquals(1, line.packages());
    }

    // ---------- Basisvarer ----------

    @Test
    void vandKommerIkkePåListen() {
        Item vand = staple("Vand", Unit.L);
        Item salt = staple("Salt", Unit.G);
        Item kylling = item("Kyllingelår", koed, Unit.G, "1000");
        Recipe gryde = recipe("Testgryde", 4);
        ingredient(gryde, vand, "vand", null, null, null, null);
        ingredient(gryde, vand, "1", Unit.L);
        ingredient(gryde, salt, "1", Unit.TSK);
        ingredient(gryde, kylling, "800", Unit.G);
        day(1, 4, gryde);

        CalculatedLine line = only();
        assertEquals(kylling.getId(), line.itemId());
    }

    // ---------- Ukendte ingredienser ----------

    @Test
    void ukendteMedFlereMellemrumIndeINavnetLæggesSammen() {
        Recipe wok = recipe("Testwok", 2);
        unknown(wok, "Sød  chili\tsauce", "1", Unit.SPSK);
        unknown(wok, "sød chili sauce", "1", Unit.SPSK);
        day(1, 2, wok);

        CalculatedLine line = only();
        assertEquals("Sød chili sauce", line.text());
        assertEquals("2 spsk", line.amountText());
    }

    @Test
    void ukendteIngredienserBliverFriTekstUnderKolonial() {
        Recipe wok = recipe("Testwok", 2);
        unknown(wok, " Fiskesauce", "1", Unit.SPSK);
        Recipe suppe = recipe("Testsuppe", 2);
        unknown(suppe, "fiskesauce ", "2", Unit.SPSK);
        day(1, 2, wok);
        day(2, 2, suppe);

        CalculatedLine line = only();
        assertNull(line.itemId());
        assertEquals("Fiskesauce", line.text());
        assertEquals(KOLONIAL, line.departmentId());
        assertEquals("3 spsk", line.amountText());
        assertAmount("45", line.neededAmount());
        assertEquals(Unit.ML, line.neededUnit());
        assertNull(line.packages());
        assertEquals(List.of("Testwok", "Testsuppe"), line.recipeNames());
    }

    @Test
    void ukendteMedForskelligEnhedVisesSomTekst() {
        Recipe drik = recipe("Testdrik", 2);
        unknown(drik, "Kokosdrik", "2", Unit.DL);
        Recipe grod = recipe("Testgrød", 2);
        unknown(grod, "KOKOSDRIK", "1", Unit.STK);
        day(1, 2, drik);
        day(2, 2, grod);

        CalculatedLine line = only();
        assertEquals("Kokosdrik", line.text());
        assertEquals("2 dl + 1 stk", line.amountText());
        assertNull(line.neededAmount());
        assertNull(line.packages());
    }

    @Test
    void ukendtOgKendtVareMedSammeNavnErToLinjer() {
        Item loeg = item("Løg", groent, Unit.STK, "1");
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, loeg, "1", Unit.STK);
        unknown(gryde, "Rødløg", "1", Unit.STK);
        day(1, 2, gryde);

        List<CalculatedLine> lines = calculate();
        assertEquals(2, lines.size());
        assertEquals(loeg.getId(), lines.get(0).itemId());
        assertEquals(GROENT, lines.get(0).departmentId());
        assertEquals("Rødløg", lines.get(1).text());
        assertEquals(KOLONIAL, lines.get(1).departmentId());
    }

    // ---------- Fra hvilke retter ----------

    @Test
    void retterneStårÉnGangIUgensRækkefølge() {
        Item smoer = item("Smør", kolonial, Unit.G, "250");
        Recipe kage = recipe("Testkage", 4);
        ingredient(kage, smoer, "100", Unit.G);
        ingredient(kage, smoer, "25", Unit.G);
        Recipe sauce = recipe("Testsauce", 4);
        ingredient(sauce, smoer, "50", Unit.G);
        // Lagt ind i tilfældig rækkefølge; ugens rækkefølge (mandag først) bestemmer
        day(3, 4, kage);
        day(2, 4, sauce);
        day(1, 4, kage);

        CalculatedLine line = only();
        assertEquals(List.of("Testkage", "Testsauce"), line.recipeNames());
        assertAmount("300", line.neededAmount());
        assertEquals(2, line.packages());
    }

    // ---------- QA: grænseværdier for personer og portioner ----------

    @Test
    void qaMindstePortionerOgFlestePersoner() {
        // servings 1 og persons 20 er grænserne i schema.sql
        Item aeg = item("Æg", kolonial, Unit.STK, "10");
        Recipe omelet = recipe("Testomelet", 1);
        ingredient(omelet, aeg, "2", Unit.STK);
        day(1, 20, omelet);

        CalculatedLine line = only();
        assertAmount("40", line.neededAmount());
        assertEquals(4, line.packages());
        assertEquals("40 stk", line.amountText());
    }

    @Test
    void qaFlestePortionerOgEnPerson() {
        // servings 50, persons 1: 1 stk × 1 / 50 = 0,02 stk, stadig 1 pakke
        Item citron = item("Citron", groent, Unit.STK, "1");
        Recipe saft = recipe("Testsaft", 50);
        ingredient(saft, citron, "1", Unit.STK);
        day(1, 1, saft);

        CalculatedLine line = only();
        assertAmount("0.02", line.neededAmount());
        assertEquals("0,02 stk", line.amountText());
        assertEquals(1, line.packages());
    }

    @Test
    void qaEnTredjedelRundesTilTreDecimaler() {
        Item citron = item("Citron", groent, Unit.STK, "1");
        Recipe dressing = recipe("Testdressing", 3);
        ingredient(dressing, citron, "1", Unit.STK);
        day(1, 1, dressing);

        CalculatedLine line = only();
        assertEquals(new BigDecimal("0.333"), line.neededAmount());
        assertEquals("0,333 stk", line.amountText());
        assertEquals(1, line.packages());
    }

    @Test
    void qaTreTredjedeleGiverPræcisEnPakke() {
        // 3 × 1000 × 1 / 3 = 999,9999999999999 uden afrunding; rundet er det 1000, altså 1 pakke og ikke 2
        Item mel = item("Hvedemel", kolonial, Unit.G, "1000");
        for (int day = 1; day <= 3; day++) {
            Recipe recipe = recipe("Testbrød " + day, 3);
            ingredient(recipe, mel, "1000", Unit.G);
            day(day, 1, recipe);
        }

        CalculatedLine line = only();
        assertAmount("1000", line.neededAmount());
        assertEquals("1000 g", line.amountText());
        assertEquals(1, line.packages());
    }

    @Test
    void qaRoundOgFormatGrænser() {
        assertEquals(new BigDecimal("0.001"), ShoppingListCalculator.round(new BigDecimal("0.0005")));
        assertEquals(new BigDecimal("0.000"), ShoppingListCalculator.round(new BigDecimal("0.0004999")));
        assertEquals("1000", ShoppingListCalculator.format(new BigDecimal("1E+3")));
        assertEquals("0,75", ShoppingListCalculator.format(new BigDecimal("0.750")));
        assertEquals("2", ShoppingListCalculator.format(new BigDecimal("2.000")));
        assertEquals("0", ShoppingListCalculator.format(new BigDecimal("0.000")));
    }

    @Test
    void qaMængdeMedOverflødigeNullerVisesUdenNuller() {
        // NUMERIC(10,3) giver 2.000 fra databasen
        Item loeg = item("Løg", groent, Unit.STK, null);
        Recipe suppe = recipe("Testsuppe", 2);
        ingredient(suppe, loeg, "2.000", Unit.STK);
        day(1, 2, suppe);

        CalculatedLine line = only();
        assertEquals("2 stk", line.amountText());
        assertAmount("2", line.neededAmount());
    }

    // ---------- QA: pakkestørrelse ----------

    @Test
    void qaSumLigPakkestørrelseGiverIkkeEkstraPakke() {
        Item kartofler = item("Kartofler", groent, Unit.KG, "1");
        Recipe mos = recipe("Testmos", 2);
        ingredient(mos, kartofler, "1000", Unit.G);
        day(1, 2, mos);

        assertEquals(1, only().packages());
    }

    @Test
    void qaLidtOverPakkestørrelsenGiverEnPakkeMere() {
        Item kartofler = item("Kartofler", groent, Unit.KG, "1");
        Recipe mos = recipe("Testmos", 2);
        ingredient(mos, kartofler, "1000.001", Unit.G);
        day(1, 2, mos);

        assertEquals(2, only().packages());
    }

    @Test
    void qaPakkestørrelseIKiloMedDecimal() {
        // 0,5 kg-pose; 1200 g giver ceil(1200 / 500) = 3
        Item ris = item("Ris", kolonial, Unit.KG, "0.5");
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, ris, "1200", Unit.G);
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertEquals(3, line.packages());
        assertEquals("1200 g", line.amountText());
    }

    @Test
    void qaPakkestørrelseIAndenDimensionEndMængden() {
        // Varen sælges i liter, men opskriften skriver gram: kan ikke omregnes, så mindst 1 pakke
        Item yoghurt = item("Yoghurt", kolonial, Unit.L, "1");
        Recipe dip = recipe("Testdip", 2);
        ingredient(dip, yoghurt, "2500", Unit.G);
        day(1, 2, dip);

        CalculatedLine line = only();
        assertEquals("2500 g", line.amountText());
        assertAmount("2500", line.neededAmount());
        assertEquals(Unit.G, line.neededUnit());
        assertEquals(1, line.packages());
    }

    @Test
    void qaPkOgMængdeRundesHverForSig() {
        // Udviklerens valg: ceil(0,5 pk) + ceil(100 / 400) = 1 + 1 = 2 (ikke 1)
        Item tomater = item("Hakkede tomater", kolonial, Unit.G, "400");
        Recipe gryde = recipe("Testgryde", 4);
        ingredient(gryde, tomater, "hakkede tomater", null, "1", Unit.PK, "dåse");
        ingredient(gryde, tomater, "200", Unit.G);
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertEquals("100 g + 0,5 dåse", line.amountText());
        assertEquals(2, line.packages());
    }

    @Test
    void qaPkDelesIkkeMedPakkestørrelsen() {
        // PK tæller som hele pakker, også når varens pakkestørrelse er 2
        Item tortillas = item("Tortillas", kolonial, Unit.PK, "2");
        Recipe wraps = recipe("Testwraps", 2);
        ingredient(wraps, tortillas, "tortillas", null, "3", Unit.PK, null);
        day(1, 2, wraps);

        CalculatedLine line = only();
        assertEquals(3, line.packages());
        assertEquals("3 pk", line.amountText());
    }

    @Test
    void qaPkOrdMedForskelligeStoreBogstaverLæggesSammen() {
        Item boenner = item("Kidneybønner", kolonial, Unit.PK, "1");
        Recipe chili = recipe("Testchili", 2);
        ingredient(chili, boenner, "kidneybønner", null, "1", Unit.PK, "Dåse");
        Recipe salat = recipe("Testsalat", 2);
        ingredient(salat, boenner, "kidneybønner", null, "1", Unit.PK, " dåse");
        day(1, 2, chili);
        day(2, 2, salat);

        CalculatedLine line = only();
        assertEquals("2 Dåse", line.amountText());
        assertEquals(2, line.packages());
        assertAmount("2", line.neededAmount());
        assertEquals(Unit.PK, line.neededUnit());
    }

    @Test
    void qaOrdOgOmregneligMængdeGiverPakkerFraMængden() {
        // 500 g giver ceil(500 / 250) = 2; "2 fed" lægger ikke noget til, da der allerede er mindst 1
        Item hvidloeg = item("Hvidløg", groent, Unit.G, "250");
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, hvidloeg, "500", Unit.G);
        ingredient(gryde, hvidloeg, "hvidløg", null, "2", null, "fed");
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertEquals("500 g + 2 fed", line.amountText());
        assertNull(line.neededAmount());
        assertNull(line.neededUnit());
        assertEquals(2, line.packages());
    }

    @Test
    void qaOrdPåVareUdenPakkestørrelseGiverIngenPakker() {
        Item hvidloeg = item("Hvidløg", groent, Unit.STK, null);
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, hvidloeg, "hvidløg", null, "3", null, "fed");
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertEquals("3 fed", line.amountText());
        assertNull(line.packages());
    }

    @Test
    void qaUdenMængdeOgMedMængdeSammen() {
        // "kogte ris" + 300 g: mængden er 300 g, og der er mindst 1 pakke
        Item ris = item("Ris", kolonial, Unit.G, "1000");
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, ris, "kogte ris", null, null, null, null);
        Recipe salat = recipe("Testsalat", 2);
        ingredient(salat, ris, "300", Unit.G);
        day(1, 2, gryde);
        day(2, 2, salat);

        CalculatedLine line = only();
        assertEquals("300 g", line.amountText());
        assertAmount("300", line.neededAmount());
        assertEquals(1, line.packages());
        assertEquals(List.of("Testgryde", "Testsalat"), line.recipeNames());
    }

    @Test
    void qaUdenMængdeOgUdenPakkestørrelse() {
        Item persille = item("Persille", groent, Unit.PK, null);
        Recipe suppe = recipe("Testsuppe", 2);
        ingredient(suppe, persille, "persille", null, null, null, null);
        day(1, 2, suppe);

        CalculatedLine line = only();
        assertNull(line.amountText());
        assertNull(line.neededAmount());
        assertNull(line.packages());
    }

    @Test
    void qaMængdeUdenEnhedTællesSomStk() {
        Item loeg = item("Løg", groent, Unit.STK, "3");
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, loeg, "løg", null, "2", null, null);
        ingredient(gryde, loeg, "2", Unit.STK);
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertEquals("4 stk", line.amountText());
        assertAmount("4", line.neededAmount());
        assertEquals(Unit.STK, line.neededUnit());
        assertEquals(2, line.packages());
    }

    // ---------- QA: visning i den skrevne enhed ----------

    @Test
    void qaKiloVisesSomKiloNårAlleDeleErKilo() {
        Item kartofler = item("Kartofler", groent, Unit.KG, "1");
        Recipe mos = recipe("Testmos", 2);
        ingredient(mos, kartofler, "0.5", Unit.KG);
        ingredient(mos, kartofler, "0.25", Unit.KG);
        day(1, 2, mos);

        CalculatedLine line = only();
        assertEquals("0,75 kg", line.amountText());
        assertAmount("750", line.neededAmount());
        assertEquals(Unit.G, line.neededUnit());
        assertEquals(1, line.packages());
    }

    @Test
    void qaTskVisesSomTsk() {
        Item spidskommen = item("Spidskommen", kolonial, Unit.G, null);
        Recipe chili = recipe("Testchili", 2);
        ingredient(chili, spidskommen, "3", Unit.TSK);
        ingredient(chili, spidskommen, "1", Unit.TSK);
        day(1, 2, chili);

        CalculatedLine line = only();
        assertEquals("4 tsk", line.amountText());
        assertAmount("20", line.neededAmount());
        assertEquals(Unit.ML, line.neededUnit());
        // Varen er i gram, mængden i ml; uden pakkestørrelse er der ingen pakker
        assertNull(line.packages());
    }

    @Test
    void qaLiterMedTredjedelVisesMedTreDecimaler() {
        Item maelk = item("Mælk", kolonial, Unit.L, "1");
        Recipe grod = recipe("Testgrød", 3);
        ingredient(grod, maelk, "1", Unit.L);
        day(1, 1, grod);

        CalculatedLine line = only();
        assertEquals("0,333 l", line.amountText());
        assertAmount("333.333", line.neededAmount());
        assertEquals(1, line.packages());
    }

    // ---------- QA: rester ----------

    @Test
    void qaResterBrugerKildensPortioner() {
        // Kilden er til 3 portioner: 300 g × (2 + 2) / 3 = 400 g
        Item linser = item("Røde linser", kolonial, Unit.G, "500");
        Recipe dal = recipe("Testdal", 3);
        ingredient(dal, linser, "300", Unit.G);
        PlanMeal monday = day(1, 2, dal);
        leftovers(2, 2, monday);

        CalculatedLine line = only();
        assertAmount("400", line.neededAmount());
        assertEquals(1, line.packages());
    }

    @Test
    void qaResterKendesPåIdNårKildenErEnAndenInstans() {
        // Som en Hibernate-proxy: restedagen peger på et andet objekt med samme id som kildedagen
        Item linser = item("Røde linser", kolonial, Unit.G, "500");
        Recipe dal = recipe("Testdal", 2);
        ingredient(dal, linser, "200", Unit.G);
        PlanMeal monday = day(1, 2, dal);
        PlanMeal proxy = withId(new PlanMeal(week, (short) 1, (short) 2), monday.getId());
        proxy.plan((short) 2, dal, null);
        PlanMeal tuesday = withId(new PlanMeal(week, (short) 2, (short) 3), nextId++);
        tuesday.plan((short) 3, null, proxy);
        meals.add(tuesday);

        assertAmount("500", only().neededAmount());
    }

    @Test
    void qaResterFraEnDagUdenForListenTællerIkke() {
        Item linser = item("Røde linser", kolonial, Unit.G, "500");
        Recipe dal = recipe("Testdal", 2);
        ingredient(dal, linser, "200", Unit.G);
        PlanMeal otherWeek = withId(new PlanMeal(week, (short) 7, (short) 2), nextId++);
        otherWeek.plan((short) 2, dal, null);
        leftovers(1, 2, otherWeek);
        day(3, 2, dal);

        assertAmount("200", only().neededAmount());
    }

    @Test
    void qaSammeRetToDageLæggesSammenOgNævnesÉnGang() {
        Item pasta = item("Pasta", kolonial, Unit.G, "500");
        Recipe gryde = recipe("Testgryde", 4);
        ingredient(gryde, pasta, "400", Unit.G);
        day(1, 2, gryde);
        day(5, 4, gryde);

        CalculatedLine line = only();
        assertAmount("600", line.neededAmount());
        assertEquals(2, line.packages());
        assertEquals(List.of("Testgryde"), line.recipeNames());
    }

    @Test
    void qaLinjerneStårIRækkefølgenDeFørstOptræder() {
        Item pasta = item("Pasta", kolonial, Unit.G, "500");
        Item loeg = item("Løg", groent, Unit.STK, null);
        Item ost = item("Revet ost", kolonial, Unit.G, "200");
        Recipe tirsdag = recipe("Testtirsdag", 2);
        ingredient(tirsdag, loeg, "1", Unit.STK);
        ingredient(tirsdag, pasta, "200", Unit.G);
        Recipe mandag = recipe("Testmandag", 2);
        ingredient(mandag, ost, "100", Unit.G);
        ingredient(mandag, loeg, "1", Unit.STK);
        day(2, 2, tirsdag);
        day(1, 2, mandag);

        List<CalculatedLine> lines = calculate();
        assertEquals(List.of(ost.getId(), loeg.getId(), pasta.getId()),
                lines.stream().map(CalculatedLine::itemId).toList());
        assertEquals(List.of("Testmandag", "Testtirsdag"), lines.get(1).recipeNames());
    }

    // ---------- QA: ukendte ingredienser ----------

    @Test
    void qaUkendteISammeDimensionLæggesSammenIBasisenhed() {
        Recipe drik = recipe("Testdrik", 2);
        unknown(drik, "Kokosdrik", "2", Unit.DL);
        Recipe grod = recipe("Testgrød", 2);
        unknown(grod, "kokosdrik", "1", Unit.L);
        day(1, 2, drik);
        day(2, 2, grod);

        CalculatedLine line = only();
        assertEquals("1200 ml", line.amountText());
        assertAmount("1200", line.neededAmount());
        assertEquals(Unit.ML, line.neededUnit());
        assertNull(line.packages());
    }

    @Test
    void qaUkendtUdenNavnBrugerRåTeksten() {
        Recipe wok = recipe("Testwok", 2);
        wok.addIngredient(new RecipeIngredient.Data(null, " noget grønt ", "  ", null,
                new BigDecimal("1"), Unit.STK, null, null), null, null);
        Recipe suppe = recipe("Testsuppe", 2);
        suppe.addIngredient(new RecipeIngredient.Data(null, "Noget grønt", null, null,
                new BigDecimal("2"), Unit.STK, null, null), null, null);
        day(1, 2, wok);
        day(2, 2, suppe);

        CalculatedLine line = only();
        assertEquals("noget grønt", line.text());
        assertEquals("3 stk", line.amountText());
        assertEquals(KOLONIAL, line.departmentId());
    }

    @Test
    void qaUkendtUdenMængde() {
        Recipe gryde = recipe("Testgryde", 2);
        unknown(gryde, "Eksotisk krydderi", null, null);
        day(1, 2, gryde);

        CalculatedLine line = only();
        assertEquals("Eksotisk krydderi", line.text());
        assertNull(line.amountText());
        assertNull(line.neededAmount());
        assertNull(line.packages());
    }

    @Test
    void qaUkendtMedOrd() {
        Recipe gryde = recipe("Testgryde", 2);
        ingredient(gryde, null, "Testurt", null, "2", null, "kviste");
        day(1, 4, gryde);

        CalculatedLine line = only();
        assertEquals("4 kviste", line.amountText());
        assertNull(line.neededAmount());
        assertNull(line.packages());
    }

    @Test
    void qaBasisvareUdenMængdeOgMedMængdeKommerAldrigPåListen() {
        Item olie = staple("Olie", Unit.ML);
        Recipe wok = recipe("Testwok", 2);
        ingredient(wok, olie, "2", Unit.SPSK);
        ingredient(wok, olie, "olie", null, null, null, null);
        day(1, 2, wok);

        assertTrue(calculate().isEmpty());
    }

    @Test
    void qaRetterMedSammeNavnNævnesÉnGang() {
        // Udviklerens valg: retnavne dedupliceres på navn
        Item smoer = item("Smør", kolonial, Unit.G, "250");
        Recipe a = recipe("Testkage", 4);
        ingredient(a, smoer, "100", Unit.G);
        Recipe b = recipe("Testkage", 4);
        ingredient(b, smoer, "100", Unit.G);
        day(1, 4, a);
        day(2, 4, b);

        assertEquals(List.of("Testkage"), only().recipeNames());
    }

    // ---------- Del-opskrifter (trin 6h) ----------

    /** "1 portion guacamole": antal gange i amount, ordet "portion" og ingen vare. */
    private static void component(Recipe recipe, Recipe component, String times) {
        recipe.addIngredient(new RecipeIngredient.Data(null, times + " portion " + component.getName(),
                component.getName().toLowerCase(), null, new BigDecimal(times), null, "portion", null),
                null, List.of(), component);
    }

    private static CalculatedLine byItem(List<CalculatedLine> lines, Item item) {
        return lines.stream().filter(l -> item.getId().equals(l.itemId())).findFirst().orElse(null);
    }

    @Test
    void delOpskriftFoldesUdMedRettensPortionerOgResterUdenBasisvarer() {
        // Guacamole til 4: 3 avocado, 2 fed hvidløg, 1 lime og salt (basisvare)
        Item avocado = item("Avocado", groent, Unit.STK, null);
        Item hvidloeg = item("Hvidløg", groent, Unit.STK, null);
        Item lime = item("Lime", groent, Unit.STK, null);
        Item salt = staple("Salt", Unit.G);
        Recipe guacamole = recipe("Guacamole", 4);
        ingredient(guacamole, avocado, "3", Unit.STK);
        ingredient(guacamole, hvidloeg, "hvidløg", null, "2", null, "fed");
        ingredient(guacamole, lime, "1", Unit.STK);
        ingredient(guacamole, salt, "salt", null, null, null, null);
        // Retten er til 2 med "1 portion guacamole"; mandag 2 personer og rester tirsdag til 2
        Recipe tacos = recipe("Testtacos", 2);
        component(tacos, guacamole, "1");
        PlanMeal monday = day(1, 2, tacos);
        leftovers(2, 2, monday);

        // Faktor 1 × 4 / 2 = 2: guacamolens egne 4 portioner bruges ikke
        List<CalculatedLine> lines = calculator.calculate(meals, Map.of(guacamole.getId(), guacamole), KOLONIAL);
        assertEquals(3, lines.size(), () -> lines.toString());
        CalculatedLine avocados = byItem(lines, avocado);
        assertEquals("6 stk", avocados.amountText());
        assertAmount("6", avocados.neededAmount());
        assertEquals("4 fed", byItem(lines, hvidloeg).amountText());
        assertEquals("2 stk", byItem(lines, lime).amountText());
        assertNull(byItem(lines, salt));
        // "Fra hvilke retter" viser kun retten, ikke del-opskriften
        assertEquals(List.of("Testtacos"), avocados.recipeNames());
    }

    @Test
    void halvPortionLæggesSammenMedRettensEgneVarerOgUkendteOgIntervaller() {
        Item avocado = item("Avocado", groent, Unit.STK, null);
        Recipe guacamole = recipe("Guacamole", 4);
        ingredient(guacamole, avocado, "3", Unit.STK);
        ingredient(guacamole, null, "chili", "1", "2", Unit.STK, null);
        Recipe salat = recipe("Testsalat", 4);
        component(salat, guacamole, "0.5");
        ingredient(salat, avocado, "1", Unit.STK);
        day(3, 4, salat);

        List<CalculatedLine> lines = calculator.calculate(meals, Map.of(guacamole.getId(), guacamole), KOLONIAL);
        // 3 × 0,5 × 4 / 4 = 1,5 plus rettens egen avocado
        assertEquals("2,5 stk", byItem(lines, avocado).amountText());
        // Ukendt i del-opskriften: fri tekst under Kolonial, den høje værdi i intervallet
        CalculatedLine chili = lines.stream().filter(l -> "chili".equals(l.text())).findFirst().orElseThrow();
        assertEquals(KOLONIAL, chili.departmentId());
        assertEquals("1 stk", chili.amountText());
        assertEquals(List.of("Testsalat"), chili.recipeNames());
    }

    @Test
    void delOpskriftDerIkkeErHentetStårSomUkendtLinje() {
        Recipe guacamole = recipe("Guacamole", 4);
        ingredient(guacamole, item("Avocado", groent, Unit.STK, null), "3", Unit.STK);
        Recipe tacos = recipe("Testtacos", 2);
        component(tacos, guacamole, "1");
        day(1, 2, tacos);

        // Uden del-opskrifterne (fx den gamle metode) forsvinder linjen ikke, men står som tekst
        CalculatedLine line = only();
        assertEquals("guacamole", line.text());
        assertEquals("1 portion", line.amountText());
    }

    @Test
    void sammeDelOpskriftIToRetterOgSelvPlanlagtLæggesSammenMedOmregningOgPakker() {
        // QA: guacamolen bruges i to retter med forskellige gange og planlægges også selv samme uge
        Item avocado = item("Avocado", groent, Unit.STK, null);
        Item floede = item("Madlavningsfløde", kolonial, Unit.L, "0.25");
        Recipe guacamole = recipe("Guacamole", 4);
        ingredient(guacamole, avocado, "3", Unit.STK);
        ingredient(guacamole, floede, "1", Unit.DL);
        Recipe tacos = recipe("Testtacos", 2);
        component(tacos, guacamole, "2");
        Recipe salat = recipe("Testsalat", 4);
        component(salat, guacamole, "0.5");
        ingredient(salat, floede, "0.5", Unit.L);
        day(1, 2, tacos);     // 2 × 2 / 2 = 2 gange: 6 avocado, 200 ml
        day(2, 4, salat);     // 0,5 × 4 / 4 = 0,5 gange: 1,5 avocado, 50 ml, plus salatens 500 ml
        day(3, 2, guacamole); // selv: 2 / 4 = 0,5 gange: 1,5 avocado, 50 ml

        List<CalculatedLine> lines = calculator.calculate(meals, Map.of(guacamole.getId(), guacamole), KOLONIAL);
        assertEquals(2, lines.size(), () -> lines.toString());
        CalculatedLine avocados = byItem(lines, avocado);
        assertAmount("9", avocados.neededAmount());
        assertEquals("9 stk", avocados.amountText());
        assertEquals(List.of("Testtacos", "Testsalat", "Guacamole"), avocados.recipeNames());
        CalculatedLine cream = byItem(lines, floede);
        assertAmount("800", cream.neededAmount());
        assertEquals(Unit.ML, cream.neededUnit());
        assertEquals(4, cream.packages());
        assertEquals(List.of("Testtacos", "Testsalat", "Guacamole"), cream.recipeNames());
    }

    @Test
    void delOpskriftMedKunBasisvarerGiverIngenLinjer() {
        // QA: en del-opskrift med kun basisvarer (salt, vand) må ikke give en tom linje eller en linje med navnet
        Recipe lage = recipe("Testlage", 2);
        ingredient(lage, staple("Salt", Unit.G), "10", Unit.G);
        ingredient(lage, staple("Vand", Unit.DL), "2", Unit.DL);
        Recipe agurk = recipe("Testagurk", 2);
        component(agurk, lage, "1");
        day(1, 4, agurk);

        assertEquals(List.of(), calculator.calculate(meals, Map.of(lage.getId(), lage), KOLONIAL));
    }
}
