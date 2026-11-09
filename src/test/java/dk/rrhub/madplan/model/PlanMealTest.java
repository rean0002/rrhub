package dk.rrhub.madplan.model;

import dk.rrhub.core.model.Household;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** En dag i ugeplanen er en ret, rester eller tom, aldrig to af dem, og rester genkendes også via id (proxy). */
class PlanMealTest {

    private final WeekPlan week = new WeekPlan(new Household("Testhusstand"), LocalDate.of(2026, 11, 9));
    private final Recipe recipe = new Recipe(new Household("Testhusstand"), "Testret", (short) 4, null, null);

    private PlanMeal meal(int day, Integer id) {
        PlanMeal meal = new PlanMeal(week, (short) day, (short) 2);
        ReflectionTestUtils.setField(meal, "id", id);
        return meal;
    }

    @Test
    void nyDagErTomOgKanIkkeVæreKilde() {
        PlanMeal meal = meal(1, 1);
        assertNull(meal.getRecipe());
        assertFalse(meal.isLeftovers());
        assertFalse(meal.canBeLeftoversSource());
        assertEquals(MealType.DINNER, meal.getMealType());
    }

    @Test
    void dagMedRetKanVæreKilde() {
        PlanMeal meal = meal(1, 1);
        meal.plan((short) 3, recipe, null);
        assertTrue(meal.canBeLeftoversSource());
        assertEquals(3, meal.getPersons());
    }

    @Test
    void restedagKanIkkeSelvVæreKilde() {
        PlanMeal source = meal(1, 1);
        source.plan((short) 2, recipe, null);
        PlanMeal leftovers = meal(3, 3);
        leftovers.plan((short) 2, null, source);
        assertTrue(leftovers.isLeftovers());
        assertFalse(leftovers.canBeLeftoversSource());
        assertSame(source, leftovers.getLeftoversFrom());
    }

    @Test
    void bådeRetOgResterAfvises() {
        PlanMeal source = meal(1, 1);
        source.plan((short) 2, recipe, null);
        PlanMeal meal = meal(2, 2);
        assertThrows(IllegalArgumentException.class, () -> meal.plan((short) 2, recipe, source));
        assertNull(meal.getRecipe());
    }

    @Test
    void resterFraSigSelvAfvises() {
        PlanMeal meal = meal(2, 2);
        assertThrows(IllegalArgumentException.class, () -> meal.plan((short) 2, null, meal));
        assertFalse(meal.isLeftovers());
    }

    @Test
    void resterGenkendesOgsåVedEnAndenInstansMedSammeId() {
        PlanMeal source = meal(1, 7);
        source.plan((short) 2, recipe, null);
        PlanMeal leftovers = meal(3, 9);
        leftovers.plan((short) 2, null, source);

        PlanMeal sameRowOtherInstance = meal(1, 7);
        assertTrue(leftovers.isLeftoversFrom(source));
        assertTrue(leftovers.isLeftoversFrom(sameRowOtherInstance));
        assertFalse(leftovers.isLeftoversFrom(meal(1, 8)));
        assertFalse(leftovers.isLeftoversFrom(null));
        assertFalse(source.isLeftoversFrom(leftovers));
    }

    @Test
    void nyKildeUdenIdGenkendesKunPåInstansen() {
        PlanMeal source = meal(1, null);
        source.plan((short) 2, recipe, null);
        PlanMeal leftovers = meal(3, null);
        leftovers.plan((short) 2, null, source);
        assertTrue(leftovers.isLeftoversFrom(source));
        assertFalse(leftovers.isLeftoversFrom(meal(1, null)));
    }

    @Test
    void tømteResterGiverEnTomDag() {
        PlanMeal source = meal(1, 1);
        source.plan((short) 2, recipe, null);
        PlanMeal leftovers = meal(3, 3);
        leftovers.plan((short) 4, null, source);
        leftovers.clearLeftovers();
        assertFalse(leftovers.isLeftovers());
        assertFalse(leftovers.isLeftoversFrom(source));
        assertNull(leftovers.getRecipe());
        assertEquals(4, leftovers.getPersons());
    }
}
