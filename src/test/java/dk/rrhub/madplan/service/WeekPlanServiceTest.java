package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.AdjustmentRequest;
import dk.rrhub.madplan.dto.DayIngredientResponse;
import dk.rrhub.madplan.dto.PlanDayDetail;
import dk.rrhub.madplan.dto.PlanDayRequest;
import dk.rrhub.madplan.dto.PlanDayResponse;
import dk.rrhub.madplan.dto.WeekResponse;
import dk.rrhub.madplan.model.AdjustmentKind;
import dk.rrhub.madplan.model.PlanMeal;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeAdjustment;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.model.WeekPlan;
import dk.rrhub.madplan.parse.IngredientParseService;
import dk.rrhub.madplan.parse.ParsedIngredient;
import dk.rrhub.madplan.repository.ItemRepository;
import dk.rrhub.madplan.repository.PlanMealRepository;
import dk.rrhub.madplan.repository.RecipeAdjustmentRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import dk.rrhub.madplan.repository.WeekPlanRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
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
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Reglerne for ugeplanen og rester, uden database. Repositories er mocket med en liste i hukommelsen, der svarer
 * til ugens rækker i plan_meal. Alle retter er opdigtede.
 */
@SuppressWarnings("unchecked")
class WeekPlanServiceTest {

    private static final int HOUSEHOLD = 1;
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 9);

    private final WeekPlanRepository weeks = mock(WeekPlanRepository.class);
    private final PlanMealRepository meals = mock(PlanMealRepository.class);
    private final RecipeRepository recipes = mock(RecipeRepository.class);
    private final CurrentHousehold current = mock(CurrentHousehold.class);
    private final ShoppingListService shoppingLists = mock(ShoppingListService.class);
    private final RecipeAdjustmentRepository adjustments = mock(RecipeAdjustmentRepository.class);
    private final ItemRepository items = mock(ItemRepository.class);
    private final IngredientParseService parser = mock(IngredientParseService.class);
    private final WeekPlanService service = new WeekPlanService(weeks, meals, recipes, current, shoppingLists,
            adjustments, items, parser);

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
        // Dagens ret uden lås (trin 7e), som databasen ville give den
        when(meals.findRecipeId(anyInt(), any(), anyShort())).thenAnswer(i -> stored.stream()
                .filter(m -> m.getDayOfWeek() == (short) i.getArgument(2) && m.getRecipe() != null)
                .map(m -> m.getRecipe().getId()).findFirst());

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

    // ---------- Tilpas til i dag (trin 7e) ----------

    /** Testgryde får en "vælg selv"-gruppe: Fyld med skinke (id 21) og ananas (id 22), og 400 g mel (id 20). */
    private void grydeMedFyld() {
        gryde.addIngredient(new RecipeIngredient.Data(null, "400 g mel", "mel", null, new BigDecimal("400"),
                Unit.G, null, null), null, null);
        gryde.addIngredient(new RecipeIngredient.Data("Fyld", "500 g skinke", "skinke", null,
                new BigDecimal("500"), Unit.G, null, null, true), null, List.of(), null);
        gryde.addIngredient(new RecipeIngredient.Data("Fyld", "1 dåse ananas", "ananas", null, BigDecimal.ONE,
                Unit.PK, "dåse", null, true), null, List.of(), null);
        for (int i = 0; i < 3; i++) {
            withId(gryde.getIngredients().get(i), 20 + i);
        }
        when(recipes.findAllWithIngredients(any(), anyInt())).thenReturn(List.of(gryde));
        when(recipes.findWithIngredients(7, HOUSEHOLD)).thenReturn(Optional.of(gryde));
    }

    /** Parseren tolker {@code text} som {@code line} (hver tekst i parseEach for sig). */
    private void parses(String text, ParsedIngredient line) {
        when(parser.parseEach(anyList())).thenAnswer(i -> ((List<String>) i.getArgument(0)).stream()
                .map(t -> t.equals(text) ? List.of(line) : List.<ParsedIngredient>of()).toList());
    }

    private static PlanDayRequest adjust(AdjustmentRequest... adjustments) {
        return new PlanDayRequest().withAdjustments(List.of(adjustments));
    }

    @SuppressWarnings("unchecked")
    private List<RecipeAdjustment> saved() {
        ArgumentCaptor<List<RecipeAdjustment>> captor = ArgumentCaptor.forClass(List.class);
        verify(adjustments).saveAll(captor.capture());
        return captor.getValue();
    }

    @Test
    void udenAdjustmentsRøresTilpasningenIkke() {
        // En side åbnet før trin 7e sender kun personer (eller ret); tilpasningen må ikke forsvinde
        storedDay(1, 2, gryde, null);
        service.setDay(MONDAY, 1, PlanDayRequest.persons(3));
        service.setDay(MONDAY, 1, recipe(null, 7));
        verify(adjustments, never()).deleteForMeal(anyInt());
        verify(adjustments, never()).saveAll(any());
    }

    @Test
    void skiftAfRetEllerResterSletterTilpasningen() {
        PlanMeal mandag = storedDay(1, 2, gryde, null);
        PlanMeal onsdag = storedDay(3, 2, suppe, null);
        service.setDay(MONDAY, 1, recipe(null, 8));
        verify(adjustments).deleteForMeal(mandag.getId());
        service.setDay(MONDAY, 3, leftovers(null, 1));
        verify(adjustments).deleteForMeal(onsdag.getId());
    }

    @Test
    void adjustmentsErstatterDagensTilpasningMedGruppeOgNavn() {
        grydeMedFyld();
        PlanMeal mandag = storedDay(1, 2, gryde, null);
        parses("1 dåse majs", new ParsedIngredient("1 dåse majs", null, null, null,
                BigDecimal.ONE, Unit.PK, "dåse", "majs", null, null, null, null, false));

        service.setDay(MONDAY, 1, adjust(AdjustmentRequest.choose(21), AdjustmentRequest.choose(21),
                AdjustmentRequest.change(21, "3-4", 2), AdjustmentRequest.remove(20),
                AdjustmentRequest.add("1 dåse majs", null, 2)));

        InOrder order = inOrder(adjustments, shoppingLists);
        order.verify(adjustments).deleteForMeal(mandag.getId());
        order.verify(adjustments).saveAll(any());
        order.verify(shoppingLists).recalculate(week);
        List<RecipeAdjustment> rows = saved();
        assertEquals(List.of(AdjustmentKind.CHOOSE, AdjustmentKind.CHANGE, AdjustmentKind.REMOVE, AdjustmentKind.ADD),
                rows.stream().map(RecipeAdjustment::getKind).toList());
        assertEquals(List.of(0, 1, 2, 3), rows.stream().map(r -> (int) r.getPosition()).toList());
        assertEquals("fyld", rows.get(0).getGroupKey());
        assertEquals("skinke", rows.get(0).getNameKey());
        assertEquals("", rows.get(2).getGroupKey());
        assertEquals(0, new BigDecimal("3").compareTo(rows.get(1).getAmountMin()));
        assertEquals(0, new BigDecimal("4").compareTo(rows.get(1).getAmount()));
        assertEquals(Unit.G, rows.get(1).getUnit());
        assertEquals(2, rows.get(1).getForPersons());
        assertEquals("majs", rows.get(3).getName());
        assertEquals(Unit.PK, rows.get(3).getUnit());
        assertSame(gryde, rows.get(3).getRecipe());
    }

    @Test
    void tomListeFjernerTilpasningen() {
        grydeMedFyld();
        PlanMeal mandag = storedDay(1, 2, gryde, null);
        service.setDay(MONDAY, 1, adjust());
        verify(adjustments).deleteForMeal(mandag.getId());
        assertEquals(List.of(), saved());
    }

    @Test
    void etGammeltIngrediensIdGiver409() {
        grydeMedFyld();
        storedDay(1, 2, gryde, null);
        ConflictException e = assertThrows(ConflictException.class,
                () -> service.setDay(MONDAY, 1, adjust(AdjustmentRequest.remove(999))));
        assertEquals("Testgryde er ændret, mens du tilpassede. Tjek linjerne, og gem igen.", e.getMessage());
        verify(adjustments, never()).saveAll(any());
        verify(shoppingLists, never()).recalculate(any());
    }

    @Test
    void ugyldigeTilpasningerGiver400VedFeltet() {
        grydeMedFyld();
        storedDay(1, 2, gryde, null);
        Map<String, String> fields = fieldsOf(() -> service.setDay(MONDAY, 1, adjust(
                AdjustmentRequest.choose(20), AdjustmentRequest.change(21, "200", 2),
                AdjustmentRequest.change(21, "300", 2), AdjustmentRequest.remove(22),
                AdjustmentRequest.change(22, "2", 2))));
        assertEquals("Linjen står ikke i en »vælg selv«-gruppe.", fields.get("adjustments[0].ingredientId"));
        assertEquals("Linjen er rettet to gange.", fields.get("adjustments[2].ingredientId"));
        assertEquals("Linjen kan ikke både fjernes og rettes.", fields.get("adjustments[4].ingredientId"));
        verify(adjustments, never()).saveAll(any());
    }

    @Test
    void manglendeFelterOgUgyldigMængdeGiver400FørLåsene() {
        Map<String, String> fields = fieldsOf(() -> service.setDay(MONDAY, 1, adjust(
                new AdjustmentRequest(AdjustmentKind.CHANGE, null, "0", null, null, null),
                new AdjustmentRequest(AdjustmentKind.CHANGE, 21, "to", 2, null, null),
                new AdjustmentRequest(AdjustmentKind.ADD, null, null, 2, "  ", null))));
        assertEquals("Vælg linjen, der ændres.", fields.get("adjustments[0].ingredientId"));
        assertEquals("Antal personer mangler.", fields.get("adjustments[0].forPersons"));
        assertEquals("Skriv et tal over 0, eller fjern linjen.", fields.get("adjustments[0].amountText"));
        assertEquals("Skriv et tal over 0, eller fjern linjen.", fields.get("adjustments[1].amountText"));
        assertEquals("Skriv mængde og vare, fx »1 dåse majs«.", fields.get("adjustments[2].text"));
        verify(weeks, never()).findForUpdate(anyInt(), any());

        fields = fieldsOf(() -> service.setDay(MONDAY, 1, new PlanDayRequest().withAdjustments(null)));
        assertEquals("Send dagens ændringer som en liste (en tom liste fjerner dem).", fields.get("adjustments"));
    }

    @Test
    void enVareFraEnAndenHusstandGiver400() {
        grydeMedFyld();
        storedDay(1, 2, gryde, null);
        parses("1 dåse majs", new ParsedIngredient("1 dåse majs", null, null, null,
                BigDecimal.ONE, Unit.PK, "dåse", "majs", null, null, null, null, false));
        when(items.findAllByIdInAndHouseholdId(any(), anyInt())).thenReturn(List.of());
        Map<String, String> fields = fieldsOf(() -> service.setDay(MONDAY, 1,
                adjust(AdjustmentRequest.add("1 dåse majs", 77, 2))));
        assertEquals("Varen findes ikke.", fields.get("adjustments[0].itemId"));
    }

    @Test
    void tilpasningPåRestedagEllerTomDagGiver400() {
        grydeMedFyld();
        PlanMeal mandag = storedDay(1, 2, gryde, null);
        storedDay(2, 2, null, mandag);
        storedDay(3, 2, null, null);
        assertEquals("Rester følger dagen, hvor retten laves. Tilpas den dag.",
                fieldsOf(() -> service.setDay(MONDAY, 2, adjust(AdjustmentRequest.remove(20)))).get("adjustments"));
        assertEquals("Vælg en ret, før dagen tilpasses.",
                fieldsOf(() -> service.setDay(MONDAY, 3, adjust(AdjustmentRequest.remove(20)))).get("adjustments"));
    }

    @Test
    void enTomListePåEnDagUdenEgenRetÆndrerIngenting() {
        PlanMeal mandag = storedDay(1, 2, gryde, null);
        storedDay(2, 2, null, mandag);
        storedDay(3, 2, null, null);
        service.setDay(MONDAY, 2, adjust());
        service.setDay(MONDAY, 3, adjust());
        // Også når samme PUT fjerner retten eller gør dagen til rester
        service.setDay(MONDAY, 1, adjust().withRecipeId(null));
        storedDay(1).plan((short) 2, gryde, null);
        service.setDay(MONDAY, 4, adjust().withLeftoversFromDay(1));
        verify(adjustments, never()).saveAll(any());
    }

    @Test
    void sammeNavnToGangeIGruppenRammerKunDenValgteLinje() {
        gryde.addIngredient(new RecipeIngredient.Data("Dej", "2 fed hvidløg", "hvidløg", null, new BigDecimal("2"),
                null, "fed", null), null, null);
        gryde.addIngredient(new RecipeIngredient.Data("Dej", "1 fed Hvidløg", "Hvidløg", null, BigDecimal.ONE,
                null, "fed", null), null, null);
        withId(gryde.getIngredients().get(0), 30);
        withId(gryde.getIngredients().get(1), 31);
        storedDay(1, 2, gryde, null);
        service.setDay(MONDAY, 1, adjust(AdjustmentRequest.remove(31), AdjustmentRequest.change(30, "3", 4)));
        List<RecipeAdjustment> rows = saved();
        assertEquals(1, rows.get(0).getOccurrence());
        assertEquals(0, rows.get(1).getOccurrence());
        assertEquals(rows.get(0).getNameKey(), rows.get(1).getNameKey());
    }

    @Test
    void enTilføjetLinjeSomDelOpskriftEllerForLangGiver400() {
        grydeMedFyld();
        storedDay(1, 2, gryde, null);
        parses("1 portion guacamole", new ParsedIngredient("1 portion guacamole", null, null, null, BigDecimal.ONE,
                null, "portion", "guacamole", null, null, null, null, false, null, null, 42, "Guacamole"));
        assertEquals("Tilføj del-opskrifter i opskriften.", fieldsOf(() -> service.setDay(MONDAY, 1,
                adjust(AdjustmentRequest.add("1 portion guacamole", null, 2)))).get("adjustments[0].text"));

        String longName = "x".repeat(101);
        parses("1 " + longName, new ParsedIngredient("1 " + longName, null, null, null, BigDecimal.ONE, Unit.STK,
                null, longName, null, null, null, null, false));
        assertEquals("Linjen er for lang. Skriv den kortere.", fieldsOf(() -> service.setDay(MONDAY, 1,
                adjust(AdjustmentRequest.add("1 " + longName, null, 2)))).get("adjustments[0].text"));
        parses("1 lang majs", new ParsedIngredient("1 lang majs", null, null, null, BigDecimal.ONE, Unit.PK,
                "y".repeat(21), "majs", "z".repeat(101), null, null, null, false));
        assertEquals("Linjen er for lang. Skriv den kortere.", fieldsOf(() -> service.setDay(MONDAY, 1,
                adjust(AdjustmentRequest.add("1 lang majs", null, 2)))).get("adjustments[0].text"));
        verify(adjustments, never()).saveAll(any());
    }

    @Test
    void tilføjedeLinjerTolkesMedÉtKatalogopslag() {
        grydeMedFyld();
        storedDay(1, 2, gryde, null);
        when(parser.parseEach(anyList())).thenAnswer(i -> ((List<String>) i.getArgument(0)).stream()
                .map(t -> List.of(new ParsedIngredient(t, null, null, null, BigDecimal.ONE, Unit.STK, null,
                        t.substring(2), null, null, null, null, false))).toList());
        service.setDay(MONDAY, 1, adjust(AdjustmentRequest.add("1 a", null, 2), AdjustmentRequest.remove(20),
                AdjustmentRequest.add("1 b", null, 2)));
        verify(parser).parseEach(List.of("1 a", "1 b"));
        verify(parser, never()).parse(any());
        assertEquals(3, saved().size());
    }

    @Test
    void adjustmentsForEnAndenRetGiver409() {
        grydeMedFyld();
        storedDay(1, 2, gryde, null);
        parses("1 dåse majs", new ParsedIngredient("1 dåse majs", null, null, null,
                BigDecimal.ONE, Unit.PK, "dåse", "majs", null, null, null, null, false));
        ConflictException e = assertThrows(ConflictException.class, () -> service.setDay(MONDAY, 1,
                adjust(AdjustmentRequest.add("1 dåse majs", null, 2)).withAdjustmentsForRecipeId(8)));
        assertEquals("Dagen har fået en anden ret, mens du tilpassede. Tjek dagen, og gem igen.", e.getMessage());
        verify(adjustments, never()).saveAll(any());
        // Den rigtige ret er i orden
        service.setDay(MONDAY, 1, adjust(AdjustmentRequest.remove(20)).withAdjustmentsForRecipeId(7));
        assertEquals(1, saved().size());
    }

    @Test
    void retLåsesFørUgenOgTjekkesIgenEfterLåsene() {
        grydeMedFyld();
        storedDay(1, 2, gryde, null);
        service.setDay(MONDAY, 1, adjust(AdjustmentRequest.remove(20)));
        InOrder order = inOrder(meals, recipes, weeks);
        order.verify(meals).findRecipeId(HOUSEHOLD, MONDAY, (short) 1);
        order.verify(recipes).findForShare(7, HOUSEHOLD);
        order.verify(weeks).findForUpdate(HOUSEHOLD, MONDAY);
        order.verify(meals).findForUpdate(10);

        // Har dagen fået en anden ret mellem opslaget og låsen, giver det 409
        when(meals.findRecipeId(anyInt(), any(), anyShort())).thenReturn(Optional.of(8));
        ConflictException e = assertThrows(ConflictException.class,
                () -> service.setDay(MONDAY, 1, adjust(AdjustmentRequest.remove(20))));
        assertEquals("Dagen er ændret, mens du tilpassede. Prøv igen.", e.getMessage());
    }

    @Test
    void ugenViserMærkerKunPåDageMedRet() {
        grydeMedFyld();
        PlanMeal mandag = storedDay(1, 2, gryde, null);
        storedDay(2, 2, null, mandag);
        storedDay(3, 2, suppe, null);

        WeekResponse response = service.get(MONDAY);
        assertTrue(day(response, 1).needsChoice());
        assertFalse(day(response, 1).adjusted());
        assertFalse(day(response, 2).needsChoice());
        assertFalse(day(response, 3).needsChoice());

        RecipeAdjustment choose = RecipeAdjustment.choose(mandag, gryde, gryde.getIngredients().get(1));
        when(adjustments.findForWeek(10)).thenReturn(List.of(choose));
        response = service.get(MONDAY);
        assertFalse(day(response, 1).needsChoice());
        assertTrue(day(response, 1).adjusted());
        assertFalse(day(response, 2).adjusted());
    }

    @Test
    void dagenViserKildedagensVersionPåEnRestedag() {
        grydeMedFyld();
        PlanMeal mandag = storedDay(1, 2, gryde, null);
        storedDay(2, 2, null, mandag);
        when(adjustments.findForMeal(mandag.getId())).thenReturn(List.of(
                RecipeAdjustment.choose(mandag, gryde, gryde.getIngredients().get(1)),
                RecipeAdjustment.change(mandag, gryde, gryde.getIngredients().get(1), null, new BigDecimal("200"), 2)));

        PlanDayDetail detail = service.getDay(MONDAY, 2);
        assertEquals(1, detail.leftoversFromDay());
        assertEquals(4, detail.totalPersons());
        assertEquals(2, detail.persons());
        assertEquals("Testgryde", detail.recipe().name());
        assertFalse(detail.needsChoice());
        assertEquals(3, detail.ingredients().size());
        DayIngredientResponse skinke = detail.ingredients().get(1);
        assertEquals(21, skinke.ingredientId());
        assertTrue(skinke.counts());
        assertTrue(skinke.changed());
        assertEquals(0, new BigDecimal("400").compareTo(skinke.amount()));
        assertEquals(0, new BigDecimal("500").compareTo(skinke.originalAmount()));
        assertFalse(detail.ingredients().get(2).counts());
        assertEquals(2, detail.adjustments().size());
        assertFalse(detail.adjustments().get(1).stale());
    }

    @Test
    void enDagDerIkkeErHjemmeGiver404() {
        assertThrows(NotFoundException.class, () -> service.getDay(MONDAY, 5));
        when(weeks.findByHouseholdIdAndWeekStart(HOUSEHOLD, MONDAY)).thenReturn(Optional.empty());
        assertThrows(NotFoundException.class, () -> service.getDay(MONDAY, 1));
    }
}
