package dk.rrhub.madplan.service;

import dk.rrhub.core.model.Household;
import dk.rrhub.madplan.model.DayIngredient;
import dk.rrhub.madplan.model.DayVersion;
import dk.rrhub.madplan.model.PlanMeal;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeAdjustment;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.model.WeekPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Dagens version af en ret (trin 7e) uden database: valg, fjernelse, rettelse, tilføjelse og det, der ikke passer
 * længere. Testpizzaen er opdigtet.
 */
class DayIngredientsCalculatorTest {

    private Household household;
    private PlanMeal mandag;
    private Recipe pizza;
    private RecipeIngredient skinke;
    private RecipeIngredient champignon;
    private RecipeIngredient ananas;
    private RecipeIngredient mel;
    private int nextId = 100;

    private <T> T withId(T entity) {
        ReflectionTestUtils.setField(entity, "id", nextId++);
        return entity;
    }

    @BeforeEach
    void setUp() {
        household = withId(new Household("Testhusstand"));
        WeekPlan week = withId(new WeekPlan(household, LocalDate.of(2026, 11, 16)));
        mandag = withId(new PlanMeal(week, (short) 1, (short) 2));
        pizza = withId(new Recipe(household, "Testpizza", (short) 4, null, null));
        mel = line(pizza, "Dej", "400 g mel", "mel", "400", Unit.G, null, false);
        skinke = line(pizza, "Fyld", "500 g skinke", "skinke", "500", Unit.G, null, true);
        champignon = line(pizza, "Fyld", "250 g champignon", "champignon", "250", Unit.G, null, true);
        ananas = line(pizza, "Fyld", "1 dåse ananas", "ananas", "1", Unit.PK, "dåse", true);
        mandag.plan((short) 2, pizza, null);
    }

    private RecipeIngredient line(Recipe recipe, String group, String raw, String name, String amount, Unit unit,
                                  String label, boolean choosable) {
        return withId(recipe.addIngredient(new RecipeIngredient.Data(group, raw, name, null,
                amount == null ? null : new BigDecimal(amount), unit, label, null, choosable), null, List.of(), null));
    }

    private static List<String> counted(DayVersion version) {
        return version.counted().stream().map(DayIngredient::name).toList();
    }

    private static RecipeAdjustment at(RecipeAdjustment adjustment, int position) {
        adjustment.setPosition(position);
        return adjustment;
    }

    @Test
    void udenTilpasningTællerIntetFraVælgSelvGruppenOgDagenSkalVælge() {
        DayVersion version = DayIngredientsCalculator.version(pizza, List.of());
        assertEquals(List.of("mel"), counted(version));
        assertTrue(version.needsChoice());
        assertFalse(version.adjusted());
        assertEquals(4, version.lines().size());
        assertTrue(version.lines().get(1).choosable());
        assertFalse(version.lines().get(1).chosen());
    }

    @Test
    void valgtFyldTællerOgDagenSkalIkkeLængereVælge() {
        DayVersion version = DayIngredientsCalculator.version(pizza, List.of(
                at(RecipeAdjustment.choose(mandag, pizza, skinke), 0),
                at(RecipeAdjustment.choose(mandag, pizza, champignon), 1)));
        assertEquals(List.of("mel", "skinke", "champignon"), counted(version));
        assertFalse(version.needsChoice());
        assertTrue(version.adjusted());
        assertTrue(version.stale().isEmpty());
    }

    @Test
    void enRettetMængdeErTilForPersonsOgSkaleresTilDagensPersoner() {
        RecipeAdjustment change = RecipeAdjustment.change(mandag, pizza, skinke, null, new BigDecimal("200"), 2);
        DayVersion version = DayIngredientsCalculator.version(pizza, List.of(
                RecipeAdjustment.choose(mandag, pizza, skinke), change));
        DayIngredient line = version.lines().get(1);
        assertTrue(line.changed());
        assertSame(change, line.adjustment());
        assertEquals(2, line.basePersons());
        // Mandag 2 + rester tirsdag 2 = 4 personer: 200 g til 2 er 400 g
        assertEquals(0, new BigDecimal("400").compareTo(line.scale(line.amount(), 4)));
        // Opskriftens linjer er til rettens servings
        assertEquals(4, version.lines().get(0).basePersons());
    }

    @Test
    void fjernetLinjeTællerIkkeMenStårStadigMedMarkering() {
        DayVersion version = DayIngredientsCalculator.version(pizza, List.of(RecipeAdjustment.remove(mandag, pizza,
                mel)));
        assertEquals(List.of(), counted(version));
        assertTrue(version.lines().get(0).removed());
        assertEquals(4, version.lines().size());
    }

    @Test
    void valgtOgFjernetTællerIkkeMenDagenHarValgt() {
        DayVersion version = DayIngredientsCalculator.version(pizza, List.of(
                RecipeAdjustment.choose(mandag, pizza, ananas), RecipeAdjustment.remove(mandag, pizza, ananas)));
        assertEquals(List.of("mel"), counted(version));
        assertFalse(version.needsChoice());
    }

    @Test
    void tilføjedeLinjerKommerTilSidstIGemtRækkefølge() {
        RecipeAdjustment majs = at(RecipeAdjustment.add(mandag, pizza, "1 dåse majs", "majs",
                new RecipeAdjustment.Amount(null, BigDecimal.ONE, Unit.PK, "dåse"), null, null, 2), 1);
        RecipeAdjustment rucola = at(RecipeAdjustment.add(mandag, pizza, "1 håndfuld rucola", "rucola",
                new RecipeAdjustment.Amount(null, BigDecimal.ONE, null, "håndfuld"), null, null, 4), 0);
        DayVersion version = DayIngredientsCalculator.version(pizza, List.of(majs, rucola));
        assertEquals(List.of("mel", "rucola", "majs"), counted(version));
        DayIngredient added = version.lines().get(5);
        assertTrue(added.added());
        assertNull(added.ingredient());
        assertNull(added.group());
        assertEquals(2, added.basePersons());
        assertEquals(0, new BigDecimal("2").compareTo(added.scale(added.amount(), 4)));
    }

    @Test
    void tilpasningenFindesEfterGruppeOgNavnOgOverleverEnRettetOpskrift() {
        // En PUT af opskriften giver nye linjer (nye id'er); gruppe og navn med andre store bogstaver passer stadig
        RecipeAdjustment choose = RecipeAdjustment.choose(mandag, pizza, skinke);
        RecipeAdjustment change = RecipeAdjustment.change(mandag, pizza, skinke, null, new BigDecimal("200"), 2);
        Recipe rettet = withId(new Recipe(household, "Testpizza", (short) 4, null, null));
        ReflectionTestUtils.setField(rettet, "id", pizza.getId());
        line(rettet, " FYLD ", "500 g Skinke", "Skinke", "600", Unit.G, null, true);
        line(rettet, " FYLD ", "1 dåse ananas", "ananas", "1", Unit.PK, "dåse", true);

        DayVersion version = DayIngredientsCalculator.version(rettet, List.of(choose, change));
        assertEquals(List.of("Skinke"), counted(version));
        assertTrue(version.counted().get(0).changed());
        assertTrue(version.stale().isEmpty());
    }

    @Test
    void detDerIkkePasserLængereIgnoreresOgVisesSomStale() {
        RecipeAdjustment oregano;
        RecipeIngredient oreganoLinje = line(pizza, null, "2 tsk oregano", "oregano", "2", Unit.TSK, null, false);
        oregano = RecipeAdjustment.change(mandag, pizza, oreganoLinje, null, new BigDecimal("3"), 2);
        RecipeAdjustment melChange = RecipeAdjustment.change(mandag, pizza, mel, null, new BigDecimal("500"), 4);
        RecipeAdjustment chooseMel = RecipeAdjustment.choose(mandag, pizza, mel);
        // Opskriften rettes: oregano fjernes (en ny ret uden linjen), og mel får en anden enhed
        Recipe rettet = withId(new Recipe(household, "Testpizza", (short) 4, null, null));
        ReflectionTestUtils.setField(rettet, "id", pizza.getId());
        line(rettet, "Dej", "4 dl mel", "mel", "4", Unit.DL, null, false);

        DayVersion version = DayIngredientsCalculator.version(rettet, List.of(oregano, melChange, chooseMel));
        assertEquals(List.of("mel"), counted(version));
        assertFalse(version.counted().get(0).changed());
        assertEquals(0, new BigDecimal("4").compareTo(version.counted().get(0).amount()));
        assertEquals(3, version.stale().size());
        assertTrue(version.isStale(oregano));
        assertTrue(version.isStale(melChange));
        // CHOOSE på en linje uden for en "vælg selv"-gruppe passer heller ikke
        assertTrue(version.isStale(chooseMel));
        assertTrue(version.adjusted());
    }

    @Test
    void enRettelseKræverSammeOrdOgEnMængde() {
        RecipeIngredient hvidloeg = line(pizza, "Dej", "2 fed hvidløg", "hvidløg", "2", null, "fed", false);
        RecipeAdjustment change = RecipeAdjustment.change(mandag, pizza, hvidloeg, null, new BigDecimal("3"), 4);
        assertTrue(DayIngredientsCalculator.fits(change, hvidloeg));
        ReflectionTestUtils.setField(hvidloeg, "unitLabel", " Fed ");
        assertTrue(DayIngredientsCalculator.fits(change, hvidloeg));
        ReflectionTestUtils.setField(hvidloeg, "unitLabel", "skiver");
        assertFalse(DayIngredientsCalculator.fits(change, hvidloeg));
        ReflectionTestUtils.setField(hvidloeg, "unitLabel", "fed");
        ReflectionTestUtils.setField(hvidloeg, "amount", null);
        assertFalse(DayIngredientsCalculator.fits(change, hvidloeg));
    }

    @Test
    void tilpasningerTilEnAndenRetIgnoreres() {
        Recipe suppe = withId(new Recipe(household, "Testsuppe", (short) 2, null, null));
        RecipeAdjustment fremmed = RecipeAdjustment.remove(mandag, pizza, mel);
        ReflectionTestUtils.setField(fremmed, "recipe", suppe);
        DayVersion version = DayIngredientsCalculator.version(pizza, List.of(fremmed));
        assertEquals(List.of("mel"), counted(version));
        assertTrue(version.isStale(fremmed));
    }

    @Test
    void flereVælgSelvGrupperSkalAlleHaveEtValg() {
        RecipeIngredient tomat = line(pizza, "Sauce", "1 dåse tomat", "tomat", "1", Unit.PK, "dåse", true);
        line(pizza, "Sauce", "1 dl pesto", "pesto", "1", Unit.DL, null, true);
        assertTrue(DayIngredientsCalculator.needsChoice(pizza, List.of(RecipeAdjustment.choose(mandag, pizza, skinke))));
        assertFalse(DayIngredientsCalculator.needsChoice(pizza, List.of(RecipeAdjustment.choose(mandag, pizza, skinke),
                RecipeAdjustment.choose(mandag, pizza, tomat))));
    }

    @Test
    void enRetUdenVælgSelvGruppeSkalAldrigVælge() {
        Recipe gryde = withId(new Recipe(household, "Testgryde", (short) 2, null, null));
        line(gryde, null, "1 løg", "løg", "1", Unit.STK, null, false);
        assertFalse(DayIngredientsCalculator.needsChoice(gryde, List.of()));
    }

    @Test
    void sammeNavnToGangeIGruppenRammerKunDenEneLinje() {
        // "2 fed hvidløg" og senere "1 fed hvidløg" i samme gruppe: occurrence skiller dem ad
        Recipe gryde = withId(new Recipe(household, "Testgryde", (short) 2, null, null));
        RecipeIngredient foerste = line(gryde, "Gryde", "2 fed hvidløg", "hvidløg", "2", null, "fed", false);
        line(gryde, "Gryde", "1 løg", "løg", "1", Unit.STK, null, false);
        RecipeIngredient anden = line(gryde, "Gryde", "1 fed Hvidløg", "Hvidløg", "1", null, "fed", false);
        RecipeAdjustment fjern = RecipeAdjustment.remove(mandag, gryde, anden);
        RecipeAdjustment ret = RecipeAdjustment.change(mandag, gryde, foerste, null, new BigDecimal("4"), 2);
        assertEquals(1, fjern.getOccurrence());
        assertEquals(0, ret.getOccurrence());

        DayVersion version = DayIngredientsCalculator.version(gryde, List.of(fjern, ret));
        assertEquals(List.of("hvidløg", "løg"), counted(version));
        assertTrue(version.lines().get(0).changed());
        assertFalse(version.lines().get(0).removed());
        assertTrue(version.lines().get(2).removed());
        assertFalse(version.lines().get(2).changed());

        // Den anden linje er væk fra opskriften: fjernelsen passer ikke længere, rettelsen gælder stadig
        Recipe rettet = withId(new Recipe(household, "Testgryde", (short) 2, null, null));
        ReflectionTestUtils.setField(rettet, "id", gryde.getId());
        line(rettet, "Gryde", "2 fed hvidløg", "hvidløg", "2", null, "fed", false);
        version = DayIngredientsCalculator.version(rettet, List.of(fjern, ret));
        assertTrue(version.isStale(fjern));
        assertFalse(version.isStale(ret));
        assertTrue(version.lines().get(0).changed());
    }

    @Test
    void enRettelsePasserIkkeEfterDlTilLEllerGTilKg() {
        Recipe suppe = withId(new Recipe(household, "Testsuppe", (short) 4, null, null));
        RecipeIngredient floede = line(suppe, null, "2 dl fløde", "fløde", "2", Unit.DL, null, false);
        RecipeIngredient kartofler = line(suppe, null, "800 g kartofler", "kartofler", "800", Unit.G, null, false);
        RecipeAdjustment floedeRet = RecipeAdjustment.change(mandag, suppe, floede, null, new BigDecimal("3"), 4);
        RecipeAdjustment kartoffelRet = RecipeAdjustment.change(mandag, suppe, kartofler, null,
                new BigDecimal("1000"), 4);
        // Samme dimension, men en anden enhed: rettelsen ignoreres, fordi tallet var skrevet i den gamle enhed
        ReflectionTestUtils.setField(floede, "unit", Unit.L);
        ReflectionTestUtils.setField(floede, "amount", new BigDecimal("0.2"));
        ReflectionTestUtils.setField(kartofler, "unit", Unit.KG);
        ReflectionTestUtils.setField(kartofler, "amount", new BigDecimal("0.8"));

        DayVersion version = DayIngredientsCalculator.version(suppe, List.of(floedeRet, kartoffelRet));
        assertTrue(version.isStale(floedeRet));
        assertTrue(version.isStale(kartoffelRet));
        assertEquals(0, new BigDecimal("0.2").compareTo(version.lines().get(0).amount()));
        assertEquals(Unit.KG, version.lines().get(1).unit());
        assertFalse(version.lines().get(1).changed());
    }
}
