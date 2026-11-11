package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.PlanDayRequest;
import dk.rrhub.madplan.dto.PlanDayResponse;
import dk.rrhub.madplan.dto.PlanRecipeResponse;
import dk.rrhub.madplan.dto.WeekPath;
import dk.rrhub.madplan.dto.WeekResponse;
import dk.rrhub.madplan.model.PlanMeal;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.WeekPlan;
import dk.rrhub.madplan.repository.PlanMealRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import dk.rrhub.madplan.repository.WeekPlanRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ugeplanen (trin 7a): vis en uge, sæt en dag til hjemme med ret, rester eller intet valgt, og sæt en dag til ude.
 *
 * <p><b>Ugen oprettes dovent.</b> {@code GET} på en uge, der ikke findes, giver 7 dage "ude" uden at oprette rækker,
 * så det at bladre gennem uger ikke fylder databasen. Den første {@code PUT} opretter ugen.
 *
 * <p><b>Samtidighed.</b> Hver ændring låser ugens række og derefter dens dage (SELECT ... FOR UPDATE). To, der
 * planlægger samme uge, kommer derfor efter hinanden: den sidste vinder pr. dag, og reglerne for rester, som går på
 * tværs af dage, brydes aldrig.
 *
 * <p><b>Rester.</b> En dag kan være rester fra en tidligere dag i samme uge, som selv har en ret og ikke er rester.
 * Restedagen giver ingen varer; kildedagens ret skaleres til egne personer plus restedagenes ({@code totalPersons}).
 * Mister kildedagen sin ret (bliver tom eller selv rester), eller sættes den til ude, bliver restedagene tomme
 * (hjemme, intet valgt). Skifter kildedagen blot ret eller personer, følger restedagene med.
 *
 * <p><b>Indkøbslisten</b> genberegnes efter hver ændring i samme transaktion (ShoppingListService.recalculate), så
 * en afkrydsning bevares, når planen ændres.
 *
 * <p><b>PUT ændrer kun de sendte felter</b> (se {@link PlanDayRequest}), så to, der retter hver sit felt på samme dag,
 * ikke sletter hinandens ændring.
 */
@Service
public class WeekPlanService {

    private static final String FIX_FIELDS = "Ret de markerede felter.";

    private final WeekPlanRepository weeks;
    private final PlanMealRepository meals;
    private final RecipeRepository recipes;
    private final CurrentHousehold currentHousehold;
    private final ShoppingListService shoppingLists;

    public WeekPlanService(WeekPlanRepository weeks, PlanMealRepository meals, RecipeRepository recipes,
                           CurrentHousehold currentHousehold, ShoppingListService shoppingLists) {
        this.weeks = weeks;
        this.meals = meals;
        this.recipes = recipes;
        this.currentHousehold = currentHousehold;
        this.shoppingLists = shoppingLists;
    }

    /**
     * Ugen med 7 dage. En uge, der ikke er oprettet, giver 7 dage ude, uden at noget gemmes.
     *
     * @throws InvalidInputException (400) hvis weekStart ikke er en mandag
     */
    @Transactional(readOnly = true)
    public WeekResponse get(LocalDate weekStart) {
        WeekPath.weekStart(weekStart);
        Household household = household();
        List<PlanMeal> found = weeks.findByHouseholdIdAndWeekStart(household.getId(), weekStart)
                .map(week -> meals.findWithRecipes(week.getId()))
                .orElse(List.of());
        return response(weekStart, household, found);
    }

    /**
     * Sætter dagen til hjemme og ændrer kun de felter, der er sendt (se {@link PlanDayRequest}). Opretter ugen, hvis
     * den ikke findes.
     *
     * <p>Låserækkefølge: retten (FOR SHARE), ugen, ugens dage. RecipeService.delete låser retten og derefter dagene i
     * samme rækkefølge, så en ret, der slettes samtidig, enten venter, til dagen er gemt, eller giver 400 her.
     *
     * @throws InvalidInputException (400) ved en ugyldig uge eller dag, {@code "persons": null}, en ret fra en anden
     *                               husstand (eller slettet), både ret og rester, eller rester fra en dag, der ikke
     *                               må være kilde
     */
    @Transactional
    public WeekResponse setDay(LocalDate weekStart, int dayOfWeek, PlanDayRequest request) {
        WeekPath.weekStart(weekStart);
        WeekPath.dayOfWeek(dayOfWeek);
        Household household = household();
        checkRequest(dayOfWeek, request);
        Recipe newRecipe = request.recipeId() == null ? null
                : recipes.findForShare(request.recipeId(), household.getId())
                .orElseThrow(() -> new InvalidInputException("recipeId", "Retten findes ikke."));

        weeks.insertIfMissing(household.getId(), weekStart);
        WeekPlan week = weeks.findForUpdate(household.getId(), weekStart)
                .orElseThrow(() -> new IllegalStateException("Ugen blev ikke oprettet"));
        List<PlanMeal> weekMeals = new ArrayList<>(meals.findForUpdate(week.getId()));
        PlanMeal meal = byDay(weekMeals, dayOfWeek);

        // Udeladte felter beholder dagens værdi. En ret fjerner rester og omvendt; null fjerner kun sit eget felt
        Recipe recipe;
        PlanMeal source;
        if (newRecipe != null) {
            recipe = newRecipe;
            source = null;
        } else if (request.leftoversFromDay() != null) {
            recipe = null;
            source = checkedSource(byDay(weekMeals, request.leftoversFromDay()));
        } else {
            recipe = request.recipeIdSent() || meal == null ? null : meal.getRecipe();
            source = request.leftoversFromDaySent() || meal == null ? null : meal.getLeftoversFrom();
        }
        short persons = request.persons() != null ? request.persons().shortValue()
                : meal != null ? meal.getPersons() : household.getDefaultPersons();

        if (meal == null) {
            meal = new PlanMeal(week, (short) dayOfWeek, persons);
            meal.plan(persons, recipe, source);
            meals.save(meal);
            weekMeals.add(meal);
        } else {
            meal.plan(persons, recipe, source);
        }
        if (!meal.canBeLeftoversSource()) {
            clearLeftoversFrom(meal, weekMeals);
        }
        meals.flush();
        planChanged(week);
        // Én forespørgsel henter dagene med deres retter til svaret (i stedet for én pr. ret)
        return response(weekStart, household, meals.findWithRecipes(week.getId()));
    }

    /**
     * Sætter dagen til ude: dens måltid slettes, og restedage fra den bliver tomme. Er dagen allerede ude, eller
     * findes ugen ikke, sker der ingenting (og ugen oprettes ikke).
     *
     * @throws InvalidInputException (400) ved en ugyldig uge eller dag
     */
    @Transactional
    public WeekResponse removeDay(LocalDate weekStart, int dayOfWeek) {
        WeekPath.weekStart(weekStart);
        WeekPath.dayOfWeek(dayOfWeek);
        Household household = household();
        WeekPlan week = weeks.findForUpdate(household.getId(), weekStart).orElse(null);
        if (week == null) {
            return response(weekStart, household, List.of());
        }
        List<PlanMeal> weekMeals = new ArrayList<>(meals.findForUpdate(week.getId()));
        PlanMeal meal = byDay(weekMeals, dayOfWeek);
        if (meal != null) {
            // Databasen gør det samme (ON DELETE SET NULL), men så passer de hentede dage også til svaret
            clearLeftoversFrom(meal, weekMeals);
            meals.delete(meal);
            meals.flush();
            planChanged(week);
        }
        return response(weekStart, household, meals.findWithRecipes(week.getId()));
    }

    // ---------- Regler ----------

    /**
     * Tjek, der ikke kræver databasen: personer kan ikke fjernes, ikke både ret og rester, og rester kun fra en
     * tidligere dag.
     */
    private static void checkRequest(int dayOfWeek, PlanDayRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        if (request.personsSentAsNull()) {
            errors.put("persons", "Antal personer skal være mellem 1 og 20.");
        }
        Integer fromDay = request.leftoversFromDay();
        if (request.recipeId() != null && fromDay != null) {
            errors.put("leftoversFromDay", "Vælg enten en ret eller rester, ikke begge.");
        } else if (fromDay != null && fromDay >= dayOfWeek) {
            errors.put("leftoversFromDay", "Rester kan kun være fra en tidligere dag i samme uge.");
        }
        if (!errors.isEmpty()) {
            throw InvalidInputException.ofFields(FIX_FIELDS, errors);
        }
    }

    /** Kildedagen til rester skal være hjemme, have en ret og ikke selv være rester. */
    private static PlanMeal checkedSource(PlanMeal source) {
        String error = null;
        if (source == null) {
            error = "Dagen er ikke planlagt hjemme, så der er ingen rester fra den.";
        } else if (source.isLeftovers()) {
            error = "Dagen er selv rester. Vælg dagen, hvor retten bliver lavet.";
        } else if (source.getRecipe() == null) {
            error = "Dagen har ingen ret endnu, så der er ingen rester fra den.";
        }
        if (error != null) {
            throw InvalidInputException.ofFields(FIX_FIELDS, Map.of("leftoversFromDay", error));
        }
        return source;
    }

    /** Dage, der spiser rester fra {@code source}, bliver tomme (hjemme, intet valgt). */
    private static void clearLeftoversFrom(PlanMeal source, List<PlanMeal> weekMeals) {
        for (PlanMeal other : weekMeals) {
            if (other != source && other.isLeftoversFrom(source)) {
                other.clearLeftovers();
            }
        }
    }

    /**
     * Kaldes efter hver ændring af ugens dage: genberegner ugens indkøbsliste i samme transaktion (trin 9). Ugen og
     * dagene er allerede låst, så låserækkefølgen er ret, uge, dage, liste, linjer.
     */
    private void planChanged(WeekPlan week) {
        shoppingLists.recalculate(week);
    }

    // ---------- Svar ----------

    private Household household() {
        return currentHousehold.currentUser().getHousehold();
    }

    private static PlanMeal byDay(List<PlanMeal> weekMeals, int dayOfWeek) {
        for (PlanMeal meal : weekMeals) {
            if (meal.getDayOfWeek() == dayOfWeek) {
                return meal;
            }
        }
        return null;
    }

    /** Altid 7 dage. Kildedage får restedagene og det samlede antal personer, retten skal laves til. */
    static WeekResponse response(LocalDate weekStart, Household household, List<PlanMeal> weekMeals) {
        List<PlanDayResponse> days = new ArrayList<>();
        for (int day = 1; day <= 7; day++) {
            LocalDate date = weekStart.plusDays(day - 1L);
            PlanMeal meal = byDay(weekMeals, day);
            if (meal == null) {
                days.add(PlanDayResponse.away(day, date));
                continue;
            }
            List<Integer> leftoverDays = new ArrayList<>();
            int totalPersons = meal.getPersons();
            Integer fromDay = null;
            for (PlanMeal other : weekMeals) {
                if (other != meal && other.isLeftoversFrom(meal)) {
                    leftoverDays.add((int) other.getDayOfWeek());
                    totalPersons += other.getPersons();
                }
                if (other != meal && meal.isLeftoversFrom(other)) {
                    fromDay = (int) other.getDayOfWeek();
                }
            }
            leftoverDays.sort(null);
            Recipe recipe = meal.getRecipe();
            days.add(new PlanDayResponse(day, date, true, (int) meal.getPersons(),
                    recipe == null ? null : PlanRecipeResponse.of(recipe), fromDay, List.copyOf(leftoverDays),
                    recipe == null ? null : totalPersons));
        }
        return new WeekResponse(weekStart, household.getDefaultPersons(), days);
    }
}
