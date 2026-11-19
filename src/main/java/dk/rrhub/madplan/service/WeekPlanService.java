package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.AdjustmentRequest;
import dk.rrhub.madplan.dto.AdjustmentResponse;
import dk.rrhub.madplan.dto.DayIngredientResponse;
import dk.rrhub.madplan.dto.PlanDayDetail;
import dk.rrhub.madplan.dto.PlanDayRequest;
import dk.rrhub.madplan.dto.PlanDayResponse;
import dk.rrhub.madplan.dto.PlanRecipeResponse;
import dk.rrhub.madplan.dto.WeekPath;
import dk.rrhub.madplan.dto.WeekResponse;
import dk.rrhub.madplan.model.AdjustmentKind;
import dk.rrhub.madplan.model.DayIngredient;
import dk.rrhub.madplan.model.DayVersion;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.PlanMeal;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeAdjustment;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.WeekPlan;
import dk.rrhub.madplan.parse.IngredientParseService;
import dk.rrhub.madplan.parse.IngredientParser;
import dk.rrhub.madplan.parse.ParsedIngredient;
import dk.rrhub.madplan.repository.ItemRepository;
import dk.rrhub.madplan.repository.PlanMealRepository;
import dk.rrhub.madplan.repository.RecipeAdjustmentRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import dk.rrhub.madplan.repository.WeekPlanRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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
 *
 * <p><b>Tilpas til i dag (trin 7e).</b> {@code adjustments} i PUT erstatter dagens tilpasning (recipe_adjustment) under
 * samme lås som resten af dagen; udeladt er den uændret. Tilpasningen gemmes med linjernes gruppe og navn, så den
 * overlever, at opskriften rettes, men et {@code ingredientId}, der ikke (længere) er en linje i dagens ret, giver 409,
 * fordi siden så viser en gammel udgave af retten. Skifter dagen ret (eller bliver den rester, tom eller ude), slettes
 * tilpasningen. En restedag har ingen egen tilpasning: den bruger kildedagens. Dagens version regnes ud af
 * {@link DayIngredientsCalculator}; ugen viser {@code adjusted} og {@code needsChoice}, og {@link #getDay} viser
 * linjerne og de ændringer, der ikke passer længere.
 */
@Service
public class WeekPlanService {

    private static final String FIX_FIELDS = "Ret de markerede felter.";
    private static final String NOT_HOME = "Dagen er ikke planlagt hjemme.";
    private static final String WRITE_LINE = "Skriv mængde og vare, fx »1 dåse majs«.";
    private static final String WRITE_AMOUNT = "Skriv et tal over 0, eller fjern linjen.";
    /** Største mængde, der passer i NUMERIC(10,3). */
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999.999");

    private final WeekPlanRepository weeks;
    private final PlanMealRepository meals;
    private final RecipeRepository recipes;
    private final CurrentHousehold currentHousehold;
    private final ShoppingListService shoppingLists;
    private final RecipeAdjustmentRepository adjustments;
    private final ItemRepository items;
    private final IngredientParseService ingredientParser;

    public WeekPlanService(WeekPlanRepository weeks, PlanMealRepository meals, RecipeRepository recipes,
                           CurrentHousehold currentHousehold, ShoppingListService shoppingLists,
                           RecipeAdjustmentRepository adjustments, ItemRepository items,
                           IngredientParseService ingredientParser) {
        this.weeks = weeks;
        this.meals = meals;
        this.recipes = recipes;
        this.currentHousehold = currentHousehold;
        this.shoppingLists = shoppingLists;
        this.adjustments = adjustments;
        this.items = items;
        this.ingredientParser = ingredientParser;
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
        WeekPlan week = weeks.findByHouseholdIdAndWeekStart(household.getId(), weekStart).orElse(null);
        if (week == null) {
            return response(weekStart, household, List.of(), Map.of());
        }
        return weekResponse(weekStart, household, week);
    }

    /**
     * Én dag, der er hjemme, med dagens version af retten (trin 7e): alle linjer med dagens markeringer og mængder til
     * dagens personer inkl. rester, og de gemte ændringer med {@code stale} på dem, der ikke passer længere. En
     * restedag viser kildedagens ret og tilpasning.
     *
     * @throws InvalidInputException (400) ved en ugyldig uge eller dag
     * @throws NotFoundException     (404) hvis dagen ikke er planlagt hjemme (også en uge, der ikke findes, eller en
     *                               anden husstands uge, som aldrig ses)
     */
    @Transactional(readOnly = true)
    public PlanDayDetail getDay(LocalDate weekStart, int dayOfWeek) {
        WeekPath.weekStart(weekStart);
        WeekPath.dayOfWeek(dayOfWeek);
        Household household = household();
        WeekPlan week = weeks.findByHouseholdIdAndWeekStart(household.getId(), weekStart)
                .orElseThrow(() -> new NotFoundException(NOT_HOME));
        List<PlanMeal> weekMeals = meals.findWithRecipes(week.getId());
        PlanMeal meal = byDay(weekMeals, dayOfWeek);
        if (meal == null) {
            throw new NotFoundException(NOT_HOME);
        }
        PlanMeal cook = meal;
        Integer fromDay = null;
        for (PlanMeal other : weekMeals) {
            if (other != meal && meal.isLeftoversFrom(other)) {
                cook = other;
                fromDay = (int) other.getDayOfWeek();
            }
        }
        LocalDate date = weekStart.plusDays(dayOfWeek - 1L);
        Recipe recipe = cook.getRecipe();
        if (recipe == null) {
            return new PlanDayDetail(dayOfWeek, date, meal.getPersons(), null, fromDay, List.of(), null, false,
                    false, List.of(), List.of());
        }
        recipe = recipes.findWithIngredients(recipe.getId(), household.getId()).orElse(recipe);
        DayVersion version = DayIngredientsCalculator.version(recipe, adjustments.findForMeal(cook.getId()));
        List<Integer> leftoverDays = new ArrayList<>();
        int totalPersons = ShoppingListCalculator.totalPersons(cook, weekMeals);
        for (PlanMeal other : weekMeals) {
            if (other != cook && other.isLeftoversFrom(cook)) {
                leftoverDays.add((int) other.getDayOfWeek());
            }
        }
        leftoverDays.sort(null);
        List<DayIngredientResponse> lines = new ArrayList<>();
        for (DayIngredient line : version.lines()) {
            lines.add(DayIngredientResponse.of(line, totalPersons));
        }
        List<AdjustmentResponse> saved = new ArrayList<>();
        for (RecipeAdjustment adjustment : version.adjustments()) {
            saved.add(AdjustmentResponse.of(adjustment, version.isStale(adjustment)));
        }
        return new PlanDayDetail(dayOfWeek, date, meal.getPersons(), PlanRecipeResponse.of(recipe), fromDay,
                List.copyOf(leftoverDays), totalPersons, version.adjusted(), version.needsChoice(), List.copyOf(lines),
                List.copyOf(saved));
    }

    /**
     * Sætter dagen til hjemme og ændrer kun de felter, der er sendt (se {@link PlanDayRequest}). Opretter ugen, hvis
     * den ikke findes.
     *
     * <p>Låserækkefølge: retten (FOR SHARE), ugen, ugens dage. RecipeService.delete låser retten og derefter dagene i
     * samme rækkefølge, så en ret, der slettes samtidig, enten venter, til dagen er gemt, eller giver 400 her.
     *
     * @throws InvalidInputException (400) ved en ugyldig uge eller dag, {@code "persons": null}, en ret fra en anden
     *                               husstand (eller slettet), både ret og rester, rester fra en dag, der ikke
     *                               må være kilde, eller en ugyldig tilpasning (fx en vare fra en anden husstand, en
     *                               tilpasning på en dag uden egen ret, eller en mængde, der ikke er et tal over 0)
     * @throws ConflictException     (409) hvis en tilpasning peger på en linje ({@code ingredientId}), der ikke er i
     *                               dagens ret, som den er nu (retten er rettet eller skiftet, mens arket var åbent),
     *                               hvis {@code adjustmentsForRecipeId} ikke er dagens ret, eller hvis dagen skiftede
     *                               ret mellem opslaget og låsen
     */
    @Transactional
    public WeekResponse setDay(LocalDate weekStart, int dayOfWeek, PlanDayRequest request) {
        WeekPath.weekStart(weekStart);
        WeekPath.dayOfWeek(dayOfWeek);
        Household household = household();
        checkRequest(dayOfWeek, request);
        // Det, der ikke kræver dagen: tolkning af tilføjede linjer og deres varer. Før låsene
        List<PreparedAdjustment> prepared = request.adjustments() == null ? null
                : prepareAdjustments(request.adjustments(), household.getId());
        Recipe newRecipe = request.recipeId() == null ? null
                : recipes.findForShare(request.recipeId(), household.getId())
                .orElseThrow(() -> new InvalidInputException("recipeId", "Retten findes ikke."));
        // Beholder dagen sin ret, tjekkes tilpasningen mod den: retten låses (FOR SHARE) før ugen, så en samtidig PUT
        // af opskriften (FOR UPDATE) er færdig, før linjerne tjekkes. Låserækkefølgen er stadig ret, derefter dage.
        // Dagens ret læses først uden lås og tjekkes igen efter låsene
        boolean checkKeptRecipe = prepared != null && newRecipe == null && !request.recipeIdSent()
                && request.leftoversFromDay() == null;
        Integer keptRecipeId = null;
        if (checkKeptRecipe) {
            keptRecipeId = meals.findRecipeId(household.getId(), weekStart, (short) dayOfWeek).orElse(null);
            if (keptRecipeId != null) {
                recipes.findForShare(keptRecipeId, household.getId());
            }
        }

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
            Integer oldRecipeId = recipeId(meal.getRecipe());
            meal.plan(persons, recipe, source);
            // Skifter dagen ret (eller bliver den rester eller tom), gælder tilpasningen ikke længere
            if (!Objects.equals(oldRecipeId, recipeId(meal.getRecipe()))) {
                adjustments.deleteForMeal(meal.getId());
            }
        }
        if (prepared != null) {
            Integer dayRecipeId = recipeId(meal.getRecipe());
            if (checkKeptRecipe && !Objects.equals(keptRecipeId, dayRecipeId)) {
                throw new ConflictException(null, "Dagen er ændret, mens du tilpassede. Prøv igen.");
            }
            if (dayRecipeId != null && request.adjustmentsForRecipeId() != null
                    && !request.adjustmentsForRecipeId().equals(dayRecipeId)) {
                throw new ConflictException("adjustmentsForRecipeId",
                        "Dagen har fået en anden ret, mens du tilpassede. Tjek dagen, og gem igen.");
            }
            replaceAdjustments(meal, prepared);
        }
        if (!meal.canBeLeftoversSource()) {
            clearLeftoversFrom(meal, weekMeals);
        }
        meals.flush();
        planChanged(week);
        return weekResponse(weekStart, household, week);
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
            return response(weekStart, household, List.of(), Map.of());
        }
        List<PlanMeal> weekMeals = new ArrayList<>(meals.findForUpdate(week.getId()));
        PlanMeal meal = byDay(weekMeals, dayOfWeek);
        if (meal != null) {
            // Databasen gør det samme (ON DELETE SET NULL), men så passer de hentede dage også til svaret
            clearLeftoversFrom(meal, weekMeals);
            // Dagens tilpasning slettes af databasen (ON DELETE CASCADE)
            meals.delete(meal);
            meals.flush();
            planChanged(week);
        }
        return weekResponse(weekStart, household, week);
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
        if (request.adjustmentsSentAsNull()) {
            errors.put("adjustments", "Send dagens ændringer som en liste (en tom liste fjerner dem).");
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

    // ---------- Tilpas til i dag (trin 7e) ----------

    /**
     * En ændring fra PUT, tjekket uden dagen: ADD er tolket som i formularen og har sin vare; CHANGE har sin mængde.
     *
     * @param index pladsen i {@code adjustments}, til fejlfeltet ({@code adjustments[i].…})
     */
    private record PreparedAdjustment(int index, AdjustmentRequest request, IngredientParser.AmountOnly amount,
                                      ParsedIngredient added, Item item) {
    }

    /**
     * Tjekker de felter, hver slags kræver, tolker tilføjede linjer (én vare pr. linje) og finder deres varer i
     * husstanden. En vare fra en anden husstand (eller en, der ikke findes) giver 400 ved feltet.
     */
    private List<PreparedAdjustment> prepareAdjustments(List<AdjustmentRequest> requests, Integer householdId) {
        Map<String, String> errors = new LinkedHashMap<>();
        // Alle tilføjede linjer tolkes med ét opslag i kataloget, og deres varer findes med ét opslag
        List<String> texts = new ArrayList<>();
        for (AdjustmentRequest a : requests) {
            if (a != null && a.kind() == AdjustmentKind.ADD && a.text() != null && !a.text().isBlank()) {
                texts.add(a.text());
            }
        }
        List<List<ParsedIngredient>> parsedTexts = texts.isEmpty() ? List.of() : ingredientParser.parseEach(texts);
        Map<Integer, ParsedIngredient> addedByIndex = new HashMap<>();
        Set<Integer> itemIds = new HashSet<>();
        int next = 0;
        for (int i = 0; i < requests.size(); i++) {
            AdjustmentRequest a = requests.get(i);
            if (a != null && a.kind() == AdjustmentKind.ADD && a.text() != null && !a.text().isBlank()) {
                ParsedIngredient added = onlyLine(parsedTexts.get(next++));
                if (added != null) {
                    addedByIndex.put(i, added);
                }
                Integer itemId = a.itemId() != null ? a.itemId() : added == null ? null : added.itemId();
                if (itemId != null) {
                    itemIds.add(itemId);
                }
            }
        }
        Map<Integer, Item> itemsById = new HashMap<>();
        if (!itemIds.isEmpty()) {
            for (Item item : items.findAllByIdInAndHouseholdId(itemIds, householdId)) {
                itemsById.put(item.getId(), item);
            }
        }

        List<PreparedAdjustment> prepared = new ArrayList<>();
        for (int i = 0; i < requests.size(); i++) {
            AdjustmentRequest a = requests.get(i);
            String field = "adjustments[" + i + "]";
            if (a == null) {
                errors.put(field, "Ændringen mangler.");
                continue;
            }
            if (a.kind() != AdjustmentKind.ADD && a.ingredientId() == null) {
                errors.put(field + ".ingredientId", "Vælg linjen, der ændres.");
            }
            if ((a.kind() == AdjustmentKind.CHANGE || a.kind() == AdjustmentKind.ADD) && a.forPersons() == null) {
                errors.put(field + ".forPersons", "Antal personer mangler.");
            }
            IngredientParser.AmountOnly amount = null;
            if (a.kind() == AdjustmentKind.CHANGE) {
                amount = IngredientParser.amountOnly(a.amountText());
                if (amount == null || amount.max().compareTo(MAX_AMOUNT) > 0) {
                    errors.put(field + ".amountText", WRITE_AMOUNT);
                }
            }
            ParsedIngredient added = addedByIndex.get(i);
            Item item = null;
            if (a.kind() == AdjustmentKind.ADD) {
                String error = addError(added);
                if (error != null) {
                    errors.put(field + ".text", error);
                }
                Integer itemId = a.itemId() != null ? a.itemId() : added == null ? null : added.itemId();
                if (itemId != null) {
                    item = itemsById.get(itemId);
                    if (item == null) {
                        errors.put(field + ".itemId", "Varen findes ikke.");
                    }
                }
            }
            prepared.add(new PreparedAdjustment(i, a, amount, added, item));
        }
        if (!errors.isEmpty()) {
            throw InvalidInputException.ofFields(FIX_FIELDS, errors);
        }
        return prepared;
    }

    /** Præcis én ingrediens med et navn og uden gruppe, ellers null. */
    private static ParsedIngredient onlyLine(List<ParsedIngredient> parsed) {
        if (parsed.size() != 1 || parsed.get(0).name() == null || parsed.get(0).name().isBlank()
                || parsed.get(0).group() != null) {
            return null;
        }
        return parsed.get(0);
    }

    /**
     * Fejlen ved en tilføjet linje, eller null: den skal være én vare med mængde og navn, ikke en del-opskrift, og
     * navn, note og ord skal passe i kolonnerne (100, 100 og 20 tegn).
     */
    private static String addError(ParsedIngredient added) {
        if (added == null || (added.amount() != null && added.amount().compareTo(MAX_AMOUNT) > 0)) {
            return WRITE_LINE;
        }
        if (added.componentRecipeId() != null) {
            return "Tilføj del-opskrifter i opskriften.";
        }
        if (added.name().length() > 100 || (added.note() != null && added.note().length() > 100)
                || (added.unitLabel() != null && added.unitLabel().length() > 20)) {
            return "Linjen er for lang. Skriv den kortere.";
        }
        return null;
    }

    /**
     * Erstatter dagens tilpasning med {@code prepared}. Kaldes med ugen og dagene låst og efter, at dagen har fået sin
     * ret, så linjerne tjekkes mod retten, som den er nu.
     *
     * En tom liste på en dag uden egen ret er ingen ændring.
     *
     * @throws InvalidInputException (400) med ændringer på en dag uden egen ret, CHOOSE uden for en "vælg selv"-gruppe, CHANGE på en
     *                               linje uden mængde, samme linje rettet to gange, eller fjernet og rettet
     * @throws ConflictException     (409) hvis et {@code ingredientId} ikke er en linje i dagens ret
     */
    private void replaceAdjustments(PlanMeal meal, List<PreparedAdjustment> prepared) {
        Recipe recipe = meal.getRecipe();
        if (recipe == null && prepared.isEmpty()) {
            // En tom liste på en dag uden egen ret ændrer ingenting (der er ingen tilpasning at fjerne)
            return;
        }
        if (recipe == null) {
            String error = meal.isLeftovers()
                    ? "Rester følger dagen, hvor retten laves. Tilpas den dag."
                    : "Vælg en ret, før dagen tilpasses.";
            throw InvalidInputException.ofFields(FIX_FIELDS, Map.of("adjustments", error));
        }
        Map<Integer, RecipeIngredient> lines = new HashMap<>();
        for (RecipeIngredient ingredient : recipe.getIngredients()) {
            lines.put(ingredient.getId(), ingredient);
        }
        Map<String, String> errors = new LinkedHashMap<>();
        List<RecipeAdjustment> rows = new ArrayList<>();
        // Linjen som gruppe, navn (TextKey) og occurrence, som tilpasningen gemmes med
        Set<List<String>> seen = new HashSet<>();
        Set<List<String>> removedOrChanged = new HashSet<>();
        for (PreparedAdjustment p : prepared) {
            AdjustmentRequest a = p.request();
            String field = "adjustments[" + p.index() + "]";
            if (a.kind() == AdjustmentKind.ADD) {
                ParsedIngredient line = p.added();
                rows.add(RecipeAdjustment.add(meal, recipe, line.rawText(), line.name(),
                        new RecipeAdjustment.Amount(line.amountMin(), line.amount(), line.unit(), line.unitLabel()),
                        line.note(), p.item(), a.forPersons()));
                continue;
            }
            RecipeIngredient ingredient = lines.get(a.ingredientId());
            if (ingredient == null) {
                throw new ConflictException(field + ".ingredientId", recipe.getName()
                        + " er ændret, mens du tilpassede. Tjek linjerne, og gem igen.");
            }
            // Samme gruppe og navn to gange i opskriften er to linjer: occurrence skiller dem ad
            List<String> target = List.of(RecipeAdjustment.groupKeyOf(ingredient.getGroupName()),
                    RecipeAdjustment.nameKeyOf(ingredient.getName()),
                    String.valueOf(RecipeAdjustment.occurrenceOf(recipe, ingredient)));
            if (!seen.add(List.of(a.kind().name(), target.get(0), target.get(1), target.get(2)))) {
                // Samme valg eller fjernelse to gange tæller som én; to rettelser af samme linje er en fejl
                if (a.kind() == AdjustmentKind.CHANGE) {
                    errors.put(field + ".ingredientId", "Linjen er rettet to gange.");
                }
                continue;
            }
            if ((a.kind() == AdjustmentKind.REMOVE || a.kind() == AdjustmentKind.CHANGE)
                    && !removedOrChanged.add(target)) {
                errors.put(field + ".ingredientId", "Linjen kan ikke både fjernes og rettes.");
                continue;
            }
            switch (a.kind()) {
                case CHOOSE -> {
                    if (!ingredient.isChoosable()) {
                        errors.put(field + ".ingredientId", "Linjen står ikke i en »vælg selv«-gruppe.");
                    } else {
                        rows.add(RecipeAdjustment.choose(meal, recipe, ingredient));
                    }
                }
                case REMOVE -> rows.add(RecipeAdjustment.remove(meal, recipe, ingredient));
                case CHANGE -> {
                    if (ingredient.getAmount() == null) {
                        errors.put(field + ".amountText",
                                "Linjen har ingen mængde. Fjern den, eller tilføj en ny linje.");
                    } else {
                        rows.add(RecipeAdjustment.change(meal, recipe, ingredient, p.amount().min(),
                                p.amount().max(), a.forPersons()));
                    }
                }
                case ADD -> {
                    // Klaret ovenfor
                }
            }
        }
        if (!errors.isEmpty()) {
            throw InvalidInputException.ofFields(FIX_FIELDS, errors);
        }
        adjustments.deleteForMeal(meal.getId());
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).setPosition(i);
        }
        adjustments.saveAll(rows);
    }

    private static Integer recipeId(Recipe recipe) {
        return recipe == null ? null : recipe.getId();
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

    /**
     * Ugen med dagenes retter og mærker. Én forespørgsel henter dagene med retter, én retternes ingredienser og én
     * ugens tilpasninger (i stedet for én pr. ret).
     */
    private WeekResponse weekResponse(LocalDate weekStart, Household household, WeekPlan week) {
        List<PlanMeal> weekMeals = meals.findWithRecipes(week.getId());
        return response(weekStart, household, weekMeals, versions(week, household, weekMeals));
    }

    /** Dagens version (trin 7e) pr. plan_meal-id for dage med egen ret. */
    private Map<Integer, DayVersion> versions(WeekPlan week, Household household, List<PlanMeal> weekMeals) {
        Set<Integer> recipeIds = new HashSet<>();
        for (PlanMeal meal : weekMeals) {
            if (meal.getRecipe() != null) {
                recipeIds.add(meal.getRecipe().getId());
            }
        }
        if (recipeIds.isEmpty()) {
            return Map.of();
        }
        Map<Integer, Recipe> withIngredients = new HashMap<>();
        for (Recipe recipe : recipes.findAllWithIngredients(recipeIds, household.getId())) {
            withIngredients.put(recipe.getId(), recipe);
        }
        Map<Integer, List<RecipeAdjustment>> byMeal = new HashMap<>();
        for (RecipeAdjustment adjustment : adjustments.findForWeek(week.getId())) {
            byMeal.computeIfAbsent(adjustment.getPlanMeal().getId(), k -> new ArrayList<>()).add(adjustment);
        }
        Map<Integer, DayVersion> versions = new HashMap<>();
        for (PlanMeal meal : weekMeals) {
            if (meal.getRecipe() != null) {
                Recipe recipe = withIngredients.getOrDefault(meal.getRecipe().getId(), meal.getRecipe());
                versions.put(meal.getId(),
                        DayIngredientsCalculator.version(recipe, byMeal.getOrDefault(meal.getId(), List.of())));
            }
        }
        return versions;
    }

    /**
     * Altid 7 dage. Kildedage får restedagene og det samlede antal personer, retten skal laves til, og dage med en ret
     * deres mærker ({@code adjusted}, {@code needsChoice}) fra {@code versions} (pr. plan_meal-id).
     */
    static WeekResponse response(LocalDate weekStart, Household household, List<PlanMeal> weekMeals,
                                 Map<Integer, DayVersion> versions) {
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
            DayVersion version = recipe == null ? null : versions.get(meal.getId());
            days.add(new PlanDayResponse(day, date, true, (int) meal.getPersons(),
                    recipe == null ? null : PlanRecipeResponse.of(recipe), fromDay, List.copyOf(leftoverDays),
                    recipe == null ? null : totalPersons, version != null && version.adjusted(),
                    version != null && version.needsChoice()));
        }
        return new WeekResponse(weekStart, household.getDefaultPersons(), days);
    }
}
