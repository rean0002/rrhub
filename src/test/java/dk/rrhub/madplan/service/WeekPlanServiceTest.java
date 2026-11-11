package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.PlanDayRequest;
import dk.rrhub.madplan.dto.PlanDayResponse;
import dk.rrhub.madplan.dto.WeekResponse;
import dk.rrhub.madplan.model.PlanMeal;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.WeekPlan;
import dk.rrhub.madplan.repository.PlanMealRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import dk.rrhub.madplan.repository.WeekPlanRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Reglerne for ugeplanen og rester, uden database. Repositories er mocket med en liste i hukommelsen, der svarer
 * til ugens rækker i plan_meal. Alle retter er opdigtede.
 */
class WeekPlanServiceTest {

    private static final int HOUSEHOLD = 1;
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 9);

    private final WeekPlanRepository weeks = mock(WeekPlanRepository.class);
    private final PlanMealRepository meals = mock(PlanMealRepository.class);
    private final RecipeRepository recipes = mock(RecipeRepository.class);
    private final CurrentHousehold current = mock(CurrentHousehold.class);
    private final ShoppingListService shoppingLists = mock(ShoppingListService.class);
    private final WeekPlanService service = new WeekPlanService(weeks, meals, recipes, current, shoppingLists);

    /** Ugens rækker i plan_meal, som databasen ville have dem. */
    private final List<PlanMeal> stored = new ArrayList<>();
    private Household household;
    private WeekPlan week;
    private Recipe gryde;
    private Recipe suppe;
    private int nextId = 100;

    @BeforeEach
    void setUp() {
        household = withId(new Household("Testhusstand"), HOUSEHOLD);
        AppUser user = withId(new AppUser(household, "user_test1", "A"), 1);
        when(current.currentUser()).thenReturn(user);
        when(current.householdId()).thenReturn(HOUSEHOLD);

        week = withId(new WeekPlan(household, MONDAY), 10);
        when(weeks.findForUpdate(HOUSEHOLD, MONDAY)).thenReturn(Optional.of(week));
        when(weeks.findByHouseholdIdAndWeekStart(HOUSEHOLD, MONDAY)).thenReturn(Optional.of(week));
        when(meals.findForUpdate(10)).thenAnswer(i -> new ArrayList<>(stored));
        when(meals.findWithRecipes(10)).thenAnswer(i -> new ArrayList<>(stored));
        when(meals.save(any())).thenAnswer(i -> {
            PlanMeal meal = i.getArgument(0);
            withId(meal, nextId++);
            stored.add(meal);
            return meal;
        });
        org.mockito.Mockito.doAnswer(i -> stored.remove((PlanMeal) i.getArgument(0))).when(meals).delete(any());

        gryde = withId(new Recipe(household, "Testgryde", (short) 4, null, null), 7);
        suppe = withId(new Recipe(household, "Testsuppe", (short) 2, null, null), 8);
        when(recipes.findForShare(7, HOUSEHOLD)).thenReturn(Optional.of(gryde));
        when(recipes.findForShare(8, HOUSEHOLD)).thenReturn(Optional.of(suppe));
        when(recipes.findForShare(99, HOUSEHOLD)).thenReturn(Optional.empty());
    }

    private static <T> T withId(T entity, int id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    private void setDefaultPersons(int persons) {
        ReflectionTestUtils.setField(household, "defaultPersons", (short) persons);
    }

    /** En dag, der allerede er gemt. */
    private PlanMeal storedDay(int day, int persons, Recipe recipe, PlanMeal leftoversFrom) {
        PlanMeal meal = withId(new PlanMeal(week, (short) day, (short) persons), nextId++);
        meal.plan((short) persons, recipe, leftoversFrom);
        stored.add(meal);
        return meal;
    }

    private PlanMeal storedDay(int day) {
        return stored.stream().filter(m -> m.getDayOfWeek() == day).findFirst().orElseThrow();
    }

    private static PlanDayRequest recipe(Integer persons, int recipeId) {
        PlanDayRequest request = PlanDayRequest.recipe(recipeId);
        return persons == null ? request : request.withPersons(persons);
    }

    private static PlanDayRequest leftovers(Integer persons, int fromDay) {
        PlanDayRequest request = PlanDayRequest.leftovers(fromDay);
        return persons == null ? request : request.withPersons(persons);
    }

    private static PlanDayResponse day(WeekResponse week, int day) {
        return week.days().get(day - 1);
    }

    private static Map<String, String> fieldsOf(Runnable call) {
        return assertThrows(InvalidInputException.class, call::run).fields();
    }

    // ---------- Vis ugen ----------

    @Test
    void tomUgeGiverSyvDageUdeUdenAtOpretteNoget() {
        when(weeks.findByHouseholdIdAndWeekStart(HOUSEHOLD, MONDAY)).thenReturn(Optional.empty());
        setDefaultPersons(3);

        WeekResponse response = service.get(MONDAY);

        assertEquals(MONDAY, response.weekStart());
        assertEquals(3, response.defaultPersons());
        assertEquals(7, response.days().size());
        for (int d = 1; d <= 7; d++) {
            PlanDayResponse day = day(response, d);
            assertEquals(d, day.dayOfWeek());
            assertEquals(MONDAY.plusDays(d - 1L), day.date());
            assertFalse(day.home());
            assertNull(day.persons());
            assertNull(day.recipe());
            assertNull(day.leftoversFromDay());
            assertEquals(List.of(), day.leftoverDays());
            assertNull(day.totalPersons());
        }
        assertEquals(LocalDate.of(2026, 11, 15), day(response, 7).date());
        verify(weeks, never()).insertIfMissing(anyInt(), any());
        verify(meals, never()).save(any());
    }

    @Test
    void ugenViserRetResterTomDagOgUde() {
        PlanMeal mandag = storedDay(1, 2, gryde, null);
        storedDay(2, 3, null, mandag);
        storedDay(4, 2, null, null);
        java.time.OffsetDateTime imageAt = java.time.OffsetDateTime.parse("2026-11-08T12:00:00.123Z");
        ReflectionTestUtils.setField(gryde, "imageUpdatedAt", imageAt);

        WeekResponse response = service.get(MONDAY);

        PlanDayResponse man = day(response, 1);
        assertTrue(man.home());
        assertEquals(2, man.persons());
        assertEquals(7, man.recipe().id());
        assertEquals("Testgryde", man.recipe().name());
        assertEquals(4, man.recipe().servings());
        assertEquals(imageAt.toInstant().toEpochMilli(), man.recipe().imageVersion());
        assertEquals(List.of(2), man.leftoverDays());
        assertEquals(5, man.totalPersons());

        PlanDayResponse tir = day(response, 2);
        assertTrue(tir.home());
        assertNull(tir.recipe());
        assertEquals(1, tir.leftoversFromDay());
        assertNull(tir.totalPersons());

        assertFalse(day(response, 3).home());
        PlanDayResponse ons = day(response, 4);
        assertTrue(ons.home());
        assertNull(ons.recipe());
        assertNull(ons.leftoversFromDay());
        assertNull(ons.totalPersons());
    }

    // ---------- Hjemme med en ret ----------

    @Test
    void førsteDagOpretterUgenOgBrugerStandardantalPersoner() {
        when(weeks.findForUpdate(HOUSEHOLD, MONDAY)).thenReturn(Optional.of(week));
        setDefaultPersons(3);

        WeekResponse response = service.setDay(MONDAY, 3, recipe(null, 7));

        verify(weeks).insertIfMissing(HOUSEHOLD, MONDAY);
        PlanMeal saved = storedDay(3);
        assertSame(week, saved.getWeekPlan());
        assertEquals(3, saved.getPersons());
        assertSame(gryde, saved.getRecipe());
        PlanDayResponse ons = day(response, 3);
        assertTrue(ons.home());
        assertEquals(3, ons.persons());
        assertEquals(7, ons.recipe().id());
        assertEquals(3, ons.totalPersons());
    }

    @Test
    void låserRettenFørUgenOgUgenFørDagene() {
        service.setDay(MONDAY, 1, recipe(2, 7));
        // Samme rækkefølge som RecipeService.delete (ret, derefter dage), så de to aldrig giver deadlock
        InOrder order = inOrder(recipes, weeks, meals, shoppingLists);
        order.verify(recipes).findForShare(7, HOUSEHOLD);
        order.verify(weeks).insertIfMissing(HOUSEHOLD, MONDAY);
        order.verify(weeks).findForUpdate(HOUSEHOLD, MONDAY);
        order.verify(meals).findForUpdate(10);
        order.verify(meals).flush();
        // Indkøbslisten genberegnes i samme transaktion, efter ugen og dagene (låserækkefølge uge, dage, liste)
        order.verify(shoppingLists).recalculate(week);
        // Svaret hentes med retterne i én forespørgsel, først efter at ændringen er skrevet
        order.verify(meals).findWithRecipes(10);
        verify(recipes, never()).findByIdAndHouseholdId(anyInt(), anyInt());
        verify(weeks, never()).findByHouseholdIdAndWeekStart(anyInt(), any());
    }

    @Test
    void retDerErSlettetImensGiver400UdenAtLåseUgen() {
        // findForShare venter på en samtidig sletning og finder så ingenting
        InvalidInputException e = assertThrows(InvalidInputException.class,
                () -> service.setDay(MONDAY, 3, recipe(null, 99)));
        assertEquals("recipeId", e.field());
        assertEquals("Retten findes ikke.", e.getMessage());
        verify(weeks, never()).findForUpdate(anyInt(), any());
        verify(meals, never()).findForUpdate(anyInt());
    }

    // ---------- Kun de sendte felter ændres ----------

    @Test
    void kunPersonerBeholderRetten() {
        storedDay(2, 2, gryde, null);
        WeekResponse response = service.setDay(MONDAY, 2, PlanDayRequest.persons(3));
        assertSame(gryde, storedDay(2).getRecipe());
        assertEquals(3, storedDay(2).getPersons());
        assertEquals(7, day(response, 2).recipe().id());
        verify(recipes, never()).findForShare(anyInt(), anyInt());
    }

    @Test
    void kunPersonerBeholderResterne() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        storedDay(3, 2, null, man);
        WeekResponse response = service.setDay(MONDAY, 3, PlanDayRequest.persons(4));
        assertTrue(storedDay(3).isLeftoversFrom(man));
        assertEquals(1, day(response, 3).leftoversFromDay());
        assertEquals(6, day(response, 1).totalPersons());
    }

    @Test
    void kunPersonerPåKildedagenBeholderRestedagene() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        PlanMeal ons = storedDay(3, 2, null, man);
        WeekResponse response = service.setDay(MONDAY, 1, PlanDayRequest.persons(4));
        assertTrue(ons.isLeftoversFrom(man));
        assertSame(gryde, man.getRecipe());
        assertEquals(List.of(3), day(response, 1).leftoverDays());
        assertEquals(6, day(response, 1).totalPersons());
    }

    @Test
    void tomForespørgselÆndrerIngentingPåEnPlanlagtDag() {
        PlanMeal man = storedDay(1, 3, gryde, null);
        service.setDay(MONDAY, 1, new PlanDayRequest());
        assertSame(gryde, man.getRecipe());
        assertEquals(3, man.getPersons());
    }

    @Test
    void recipeIdNullFjernerRetten() {
        PlanMeal tir = storedDay(2, 2, gryde, null);
        WeekResponse response = service.setDay(MONDAY, 2, PlanDayRequest.recipe(null));
        assertNull(tir.getRecipe());
        assertTrue(day(response, 2).home());
        assertEquals(2, day(response, 2).persons());
    }

    @Test
    void leftoversFromDayNullFjernerResterne() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        PlanMeal tir = storedDay(2, 2, null, man);
        service.setDay(MONDAY, 2, PlanDayRequest.leftovers(null));
        assertFalse(tir.isLeftovers());
        assertNull(tir.getRecipe());
    }

    @Test
    void nullFjernerKunSitEgetFelt() {
        // "leftoversFromDay": null på en dag med en ret rører ikke retten, og omvendt
        PlanMeal man = storedDay(1, 2, gryde, null);
        PlanMeal tir = storedDay(2, 2, null, man);
        service.setDay(MONDAY, 1, PlanDayRequest.leftovers(null));
        service.setDay(MONDAY, 2, PlanDayRequest.recipe(null));
        assertSame(gryde, man.getRecipe());
        assertTrue(tir.isLeftoversFrom(man));
    }

    @Test
    void retMedNullForResterSætterRetten() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        PlanMeal tir = storedDay(2, 2, null, man);
        service.setDay(MONDAY, 2, PlanDayRequest.recipe(8).withLeftoversFromDay(null));
        assertSame(suppe, tir.getRecipe());
        assertFalse(tir.isLeftovers());
    }

    @Test
    void personerSendtSomNullGiver400() {
        storedDay(1, 2, gryde, null);
        PlanDayRequest request = new PlanDayRequest().withPersons(null);
        assertEquals("Antal personer skal være mellem 1 og 20.",
                fieldsOf(() -> service.setDay(MONDAY, 1, request)).get("persons"));
        assertEquals(2, storedDay(1).getPersons());
    }

    @Test
    void eksisterendeDagBeholderSinePersonerUdenPersonerIForespørgslen() {
        storedDay(2, 5, gryde, null);
        WeekResponse response = service.setDay(MONDAY, 2, recipe(null, 8));
        assertEquals(5, storedDay(2).getPersons());
        assertSame(suppe, storedDay(2).getRecipe());
        assertEquals(5, day(response, 2).persons());
        assertEquals(1, stored.size());
    }

    @Test
    void personerKanÆndres() {
        storedDay(2, 2, gryde, null);
        service.setDay(MONDAY, 2, recipe(6, 7));
        assertEquals(6, storedDay(2).getPersons());
    }

    @Test
    void hjemmeUdenRetGiverEnTomDag() {
        WeekResponse response = service.setDay(MONDAY, 5, new PlanDayRequest());
        PlanDayResponse fre = day(response, 5);
        assertTrue(fre.home());
        assertEquals(2, fre.persons());
        assertNull(fre.recipe());
        assertNull(fre.leftoversFromDay());
        assertNull(fre.totalPersons());
    }

    @Test
    void retFraAndenHusstandGiver400UdenAtOpretteUgen() {
        InvalidInputException e = assertThrows(InvalidInputException.class,
                () -> service.setDay(MONDAY, 1, recipe(2, 99)));
        assertEquals("recipeId", e.field());
        assertEquals("Retten findes ikke.", e.getMessage());
        verify(weeks, never()).insertIfMissing(anyInt(), any());
        verify(meals, never()).save(any());
    }

    // ---------- Ugyldig uge og dag ----------

    @Test
    void ugeDerIkkeStarterMandagGiver400() {
        LocalDate tuesday = MONDAY.plusDays(1);
        assertEquals("weekStart", assertThrows(InvalidInputException.class, () -> service.get(tuesday)).field());
        assertEquals("weekStart",
                assertThrows(InvalidInputException.class, () -> service.setDay(tuesday, 1, recipe(2, 7))).field());
        assertEquals("weekStart",
                assertThrows(InvalidInputException.class, () -> service.removeDay(tuesday, 1)).field());
        verify(weeks, never()).insertIfMissing(anyInt(), any());
    }

    @Test
    void dagUdenForUgenGiver400() {
        assertEquals("dayOfWeek",
                assertThrows(InvalidInputException.class, () -> service.setDay(MONDAY, 0, recipe(2, 7))).field());
        assertEquals("dayOfWeek",
                assertThrows(InvalidInputException.class, () -> service.setDay(MONDAY, 8, recipe(2, 7))).field());
        assertEquals("dayOfWeek",
                assertThrows(InvalidInputException.class, () -> service.removeDay(MONDAY, 8)).field());
    }

    // ---------- Rester: gyldige ----------

    @Test
    void resterFraEnTidligereDagSkalererKildedagen() {
        storedDay(1, 2, gryde, null);
        service.setDay(MONDAY, 2, leftovers(2, 1));
        WeekResponse response = service.setDay(MONDAY, 4, leftovers(1, 1));

        PlanMeal tirsdag = storedDay(2);
        assertTrue(tirsdag.isLeftoversFrom(storedDay(1)));
        assertNull(tirsdag.getRecipe());
        PlanDayResponse man = day(response, 1);
        assertEquals(List.of(2, 4), man.leftoverDays());
        assertEquals(2 + 2 + 1, man.totalPersons());
        assertEquals(1, day(response, 2).leftoversFromDay());
        assertEquals(1, day(response, 4).leftoversFromDay());
        assertNull(day(response, 4).recipe());
    }

    @Test
    void resterFraLørdagTilSøndagErTilladt() {
        storedDay(6, 2, suppe, null);
        WeekResponse response = service.setDay(MONDAY, 7, leftovers(null, 6));
        assertEquals(6, day(response, 7).leftoversFromDay());
        assertEquals(4, day(response, 6).totalPersons());
    }

    @Test
    void restedagKanBlivePåSammeKildeMedNytAntal() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        storedDay(3, 2, null, man);
        WeekResponse response = service.setDay(MONDAY, 3, leftovers(4, 1));
        assertEquals(6, day(response, 1).totalPersons());
    }

    // ---------- Rester: ugyldige ----------

    @Test
    void bådeRetOgResterGiver400() {
        storedDay(1, 2, gryde, null);
        Map<String, String> fields = fieldsOf(() -> service.setDay(MONDAY, 2, recipe(2, 7).withLeftoversFromDay(1)));
        assertEquals("Vælg enten en ret eller rester, ikke begge.", fields.get("leftoversFromDay"));
        verify(weeks, never()).insertIfMissing(anyInt(), any());
    }

    @Test
    void resterFraSammeEllerSenereDagGiver400() {
        storedDay(3, 2, gryde, null);
        storedDay(5, 2, suppe, null);
        String message = "Rester kan kun være fra en tidligere dag i samme uge.";
        assertEquals(message, fieldsOf(() -> service.setDay(MONDAY, 3, leftovers(2, 3))).get("leftoversFromDay"));
        assertEquals(message, fieldsOf(() -> service.setDay(MONDAY, 4, leftovers(2, 5))).get("leftoversFromDay"));
        // Søndag til mandag i ugen efter er ikke med i v1: mandag kan aldrig være rester
        assertEquals(message, fieldsOf(() -> service.setDay(MONDAY, 1, leftovers(2, 7))).get("leftoversFromDay"));
        verify(weeks, never()).insertIfMissing(anyInt(), any());
    }

    @Test
    void resterFraEnDagUdeGiver400() {
        assertEquals("Dagen er ikke planlagt hjemme, så der er ingen rester fra den.",
                fieldsOf(() -> service.setDay(MONDAY, 3, leftovers(2, 1))).get("leftoversFromDay"));
        verify(meals, never()).save(any());
    }

    @Test
    void resterFraEnTomDagGiver400() {
        storedDay(1, 2, null, null);
        assertEquals("Dagen har ingen ret endnu, så der er ingen rester fra den.",
                fieldsOf(() -> service.setDay(MONDAY, 3, leftovers(2, 1))).get("leftoversFromDay"));
    }

    @Test
    void resterFraEnRestedagGiver400() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        storedDay(2, 2, null, man);
        assertEquals("Dagen er selv rester. Vælg dagen, hvor retten bliver lavet.",
                fieldsOf(() -> service.setDay(MONDAY, 3, leftovers(2, 2))).get("leftoversFromDay"));
        assertFalse(stored.stream().anyMatch(m -> m.getDayOfWeek() == 3));
    }

    // ---------- Når kildedagen ændres ----------

    @Test
    void kildedagMedNyRetBeholderSineRestedage() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        PlanMeal tir = storedDay(2, 2, null, man);
        WeekResponse response = service.setDay(MONDAY, 1, recipe(null, 8));
        assertTrue(tir.isLeftoversFrom(man));
        assertEquals(8, day(response, 1).recipe().id());
        assertEquals(List.of(2), day(response, 1).leftoverDays());
        assertEquals(1, day(response, 2).leftoversFromDay());
    }

    @Test
    void kildedagUdenRetTømmerRestedagene() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        PlanMeal tir = storedDay(2, 2, null, man);
        PlanMeal ons = storedDay(3, 2, null, man);
        WeekResponse response = service.setDay(MONDAY, 1, PlanDayRequest.recipe(null).withPersons(2));
        assertFalse(tir.isLeftovers());
        assertFalse(ons.isLeftovers());
        assertTrue(day(response, 2).home());
        assertNull(day(response, 2).leftoversFromDay());
        assertNull(day(response, 2).recipe());
        assertEquals(List.of(), day(response, 1).leftoverDays());
        assertNull(day(response, 1).totalPersons());
    }

    @Test
    void kildedagDerSelvBliverResterTømmerSineRestedage() {
        storedDay(1, 2, suppe, null);
        PlanMeal tir = storedDay(2, 2, gryde, null);
        PlanMeal tor = storedDay(4, 2, null, tir);
        WeekResponse response = service.setDay(MONDAY, 2, leftovers(null, 1));
        assertTrue(tir.isLeftovers());
        assertNull(tir.getRecipe());
        assertFalse(tor.isLeftovers());
        assertEquals(List.of(2), day(response, 1).leftoverDays());
        assertNull(day(response, 4).leftoversFromDay());
    }

    @Test
    void kildedagSatTilUdeTømmerRestedagene() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        PlanMeal tir = storedDay(2, 3, null, man);
        WeekResponse response = service.removeDay(MONDAY, 1);
        verify(meals).delete(man);
        assertFalse(tir.isLeftovers());
        assertFalse(day(response, 1).home());
        PlanDayResponse tirsdag = day(response, 2);
        assertTrue(tirsdag.home());
        assertEquals(3, tirsdag.persons());
        assertNull(tirsdag.leftoversFromDay());
    }

    @Test
    void restedagDerFårEnRetErIkkeLængereRester() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        PlanMeal tir = storedDay(2, 2, null, man);
        WeekResponse response = service.setDay(MONDAY, 2, recipe(null, 8));
        assertFalse(tir.isLeftovers());
        assertSame(suppe, tir.getRecipe());
        assertEquals(List.of(), day(response, 1).leftoverDays());
        assertEquals(2, day(response, 1).totalPersons());
    }

    // ---------- Ude ----------

    @Test
    void udeGørIngentingPåEnDagDerAlleredeErUde() {
        storedDay(1, 2, gryde, null);
        WeekResponse response = service.removeDay(MONDAY, 5);
        verify(meals, never()).delete(any());
        verify(shoppingLists, never()).recalculate(any());
        assertTrue(day(response, 1).home());
        assertFalse(day(response, 5).home());
    }

    @Test
    void udeIEnUgeDerIkkeFindesOpretterIkkeUgen() {
        when(weeks.findForUpdate(HOUSEHOLD, MONDAY)).thenReturn(Optional.empty());
        WeekResponse response = service.removeDay(MONDAY, 2);
        assertEquals(7, response.days().size());
        assertTrue(response.days().stream().noneMatch(PlanDayResponse::home));
        verify(weeks, never()).insertIfMissing(anyInt(), any());
        verify(meals, never()).findForUpdate(anyInt());
        verify(shoppingLists, never()).recalculate(any());
    }

    @Test
    void udeGenberegnerIndkøbslisten() {
        storedDay(1, 2, gryde, null);
        service.removeDay(MONDAY, 1);
        InOrder order = inOrder(meals, shoppingLists);
        order.verify(meals).delete(any());
        order.verify(meals).flush();
        order.verify(shoppingLists).recalculate(week);
    }

    @Test
    void ugyldigDagGenberegnerIkkeListen() {
        assertThrows(InvalidInputException.class, () -> service.setDay(MONDAY, 3, recipe(null, 99)));
        verify(shoppingLists, never()).recalculate(any());
    }

    // ---------- Model ----------

    @Test
    void måltidKanIkkeHaveBådeRetOgRester() {
        PlanMeal man = storedDay(1, 2, gryde, null);
        PlanMeal tir = new PlanMeal(week, (short) 2, (short) 2);
        assertThrows(IllegalArgumentException.class, () -> tir.plan((short) 2, suppe, man));
        assertThrows(IllegalArgumentException.class, () -> tir.plan((short) 2, null, tir));
    }
}
