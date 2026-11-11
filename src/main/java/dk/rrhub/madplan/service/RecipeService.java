package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.repository.HouseholdRepository;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.MentionResponse;
import dk.rrhub.madplan.dto.RecipeDetail;
import dk.rrhub.madplan.dto.RecipeIngredientRequest;
import dk.rrhub.madplan.dto.RecipeIngredientResponse;
import dk.rrhub.madplan.dto.RecipeRequest;
import dk.rrhub.madplan.dto.RecipeStepResponse;
import dk.rrhub.madplan.dto.RecipeSummary;
import dk.rrhub.madplan.dto.StepRequest;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.RecipeStep;
import dk.rrhub.madplan.parse.IngredientMentions;
import dk.rrhub.madplan.parse.IngredientParseService;
import dk.rrhub.madplan.parse.RecipeParseResult;
import dk.rrhub.madplan.parse.RecipeParseService;
import dk.rrhub.madplan.parse.RecipeTextParts;
import dk.rrhub.madplan.repository.ItemRepository;
import dk.rrhub.madplan.repository.PlanMealRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Opskrifter: forhåndsvisning (parse), liste, hent, opret, ret, favorit og slet. Alle opslag filtreres på det
 * indloggede medlems husstand, så et fremmed id giver 404, og en vare fra en anden husstand giver 400.
 *
 * Svarene bygges her, inden transaktionen slutter, fordi trin, ingredienser og varer hentes dovent, og fordi de
 * fede ord i trinteksten ({@code steps[].mentions}) kræver varekataloget.
 */
@Service
public class RecipeService {

    private static final Collator DANISH = Collator.getInstance(Locale.of("da", "DK"));
    private static final String FIX_FIELDS = "Ret de markerede felter.";

    private final RecipeRepository recipes;
    private final ItemRepository items;
    private final HouseholdRepository households;
    private final CurrentHousehold currentHousehold;
    private final RecipeParseService parseService;
    private final IngredientParseService ingredientParseService;
    private final PlanMealRepository planMeals;

    public RecipeService(RecipeRepository recipes, ItemRepository items, HouseholdRepository households,
                         CurrentHousehold currentHousehold, RecipeParseService parseService,
                         IngredientParseService ingredientParseService, PlanMealRepository planMeals) {
        this.recipes = recipes;
        this.items = items;
        this.households = households;
        this.currentHousehold = currentHousehold;
        this.parseService = parseService;
        this.ingredientParseService = ingredientParseService;
        this.planMeals = planMeals;
    }

    /**
     * Forhåndsvisningen fra de tre felter i formularen.
     *
     * @throws InvalidInputException (400) hvis en af teksterne er for lang
     */
    @Transactional(readOnly = true)
    public RecipeParseResult parse(String ingredientsText, String stepsText) {
        return parseService.parse(ingredientsText, stepsText);
    }

    /**
     * En hel indsat opskriftstekst delt i formularens felter (trin 6g). Ingen database.
     *
     * @throws InvalidInputException (400) hvis teksten er for lang
     */
    public RecipeTextParts split(String text) {
        return parseService.split(text);
    }

    /**
     * Husstandens opskrifter, sorteret efter navn i dansk alfabet (æ, ø, å til sidst).
     *
     * @param query    del af navnet, eller null for alle
     * @param favorite true kun favoritter, false kun ikke-favoritter, null alle
     */
    @Transactional(readOnly = true)
    public List<RecipeSummary> search(String query, Boolean favorite) {
        Integer householdId = currentHousehold.householdId();
        Map<Integer, Integer> unknown = new HashMap<>();
        for (Object[] row : recipes.countUnknownByRecipe(householdId)) {
            unknown.put((Integer) row[0], ((Number) row[1]).intValue());
        }
        List<Recipe> found = new ArrayList<>(recipes.search(householdId, ItemService.likePattern(query), favorite));
        found.sort(Comparator.comparing(Recipe::getName, DANISH).thenComparing(Recipe::getId));
        return found.stream().map(r -> RecipeSummary.of(r, unknown.getOrDefault(r.getId(), 0))).toList();
    }

    @Transactional(readOnly = true)
    public RecipeDetail get(Integer id) {
        Recipe recipe = recipes.findWithIngredients(id, currentHousehold.householdId())
                .orElseThrow(RecipeService::notFound);
        return detail(recipe);
    }

    /**
     * @throws InvalidInputException (400) hvis en vare ikke hører til husstanden, eller et stepIndex ikke findes
     */
    @Transactional
    public RecipeDetail create(RecipeRequest request) {
        Integer householdId = currentHousehold.householdId();
        Map<Integer, Item> itemsById = checkedItems(request, householdId);
        Recipe recipe = new Recipe(households.getReferenceById(householdId), request.name(),
                request.servings().shortValue(), request.sourceUrl(), request.notes());
        List<RecipeStep> steps = addSteps(recipe, request);
        // Trinene gemmes først, så ingredienserne kan indsættes med step_id med det samme
        recipes.saveAndFlush(recipe);
        addIngredients(recipe, request, itemsById, steps);
        recipes.flush();
        return detail(recipe);
    }

    /**
     * Retter opskriften og erstatter alle trin og ingredienser i én transaktion.
     *
     * @throws InvalidInputException (400) som ved {@link #create}
     */
    @Transactional
    public RecipeDetail update(Integer id, RecipeRequest request) {
        Recipe recipe = findForUpdate(id);
        Map<Integer, Item> itemsById = checkedItems(request, recipe.getHousehold().getId());
        recipe.update(request.name(), request.servings().shortValue(), request.sourceUrl(), request.notes());
        recipe.clearContent();
        // De gamle trin skal slettes, før de nye indsættes, ellers rammer de UNIQUE (recipe_id, position)
        recipes.flush();
        List<RecipeStep> steps = addSteps(recipe, request);
        // Trinene gemmes før ingredienserne, så step_id indsættes med det samme
        recipes.flush();
        addIngredients(recipe, request, itemsById, steps);
        recipes.flush();
        return detail(recipe);
    }

    @Transactional
    public RecipeSummary setFavorite(Integer id, boolean favorite) {
        Recipe recipe = findForUpdate(id);
        recipe.setFavorite(favorite);
        return RecipeSummary.of(recipe, recipe.unknownCount());
    }

    /**
     * Sletter opskriften med trin og ingredienser. Dage i ugeplanen med retten bliver tomme (hjemme, intet valgt):
     * databasen sætter deres recipe_id til NULL (ON DELETE SET NULL), og restedage fra dem tømmes bagefter, ligesom
     * når en kildedag slettes. Opskrifter slettes altså også, når de er brugt i en plan (ingen 409). Dagene i de uger,
     * hvor retten er planlagt, låses først, så en samtidig planlægning hverken giver deadlock eller en forkert 409.
     */
    @Transactional
    public void delete(Integer id) {
        Recipe recipe = findForUpdate(id);
        Integer householdId = recipe.getHousehold().getId();
        // Låserækkefølge som i WeekPlanService: retten, derefter ugernes dage sorteret efter uge og dag
        planMeals.lockWeeksUsingRecipe(id);
        recipes.delete(recipe);
        recipes.flush();
        planMeals.clearLeftoversWithoutRecipe(householdId);
        // Indkøbslisterne genberegnes ikke her: ændringer i opskrifter slår igennem ved næste planændring eller
        // "Opdater liste" (plan-v1, regel 1)
    }

    // ---------- Gem ----------

    /**
     * Varerne, som ingredienserne peger på, hentet i ét opslag. En vare fra en anden husstand (eller en, der ikke
     * findes) giver en fejl ved feltet, fx {@code ingredients[3].itemId}. stepIndex tjekkes også her, selv om
     * Bean Validation allerede gør det, så servicen aldrig gemmer en ingrediens ved et forkert trin.
     */
    private Map<Integer, Item> checkedItems(RecipeRequest request, Integer householdId) {
        List<RecipeIngredientRequest> ingredients = request.ingredients();
        Set<Integer> ids = ingredients.stream().map(RecipeIngredientRequest::itemId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Integer, Item> found = ids.isEmpty() ? Map.of()
                : items.findAllByIdInAndHouseholdId(ids, householdId).stream()
                .collect(Collectors.toMap(Item::getId, Function.identity()));
        Map<String, String> errors = new LinkedHashMap<>();
        int stepCount = request.steps().size();
        for (int i = 0; i < ingredients.size(); i++) {
            RecipeIngredientRequest ingredient = ingredients.get(i);
            if (ingredient.itemId() != null && !found.containsKey(ingredient.itemId())) {
                errors.put("ingredients[" + i + "].itemId", "Varen findes ikke.");
            }
            Integer stepIndex = ingredient.stepIndex();
            if (stepIndex != null && (stepIndex < 0 || stepIndex >= stepCount)) {
                errors.put("ingredients[" + i + "].stepIndex", "Trinnet findes ikke.");
            }
        }
        if (!errors.isEmpty()) {
            throw InvalidInputException.ofFields(FIX_FIELDS, errors);
        }
        return found;
    }

    /** Lægger trinene på opskriften i rækkefølge og giver dem, så stepIndex kan slås op. */
    private static List<RecipeStep> addSteps(Recipe recipe, RecipeRequest request) {
        List<RecipeStep> steps = new ArrayList<>();
        for (StepRequest step : request.steps()) {
            steps.add(recipe.addStep(step.text()));
        }
        return steps;
    }

    /** Lægger ingredienserne på opskriften i rækkefølge. stepIndex bliver til det tilsvarende trin. */
    private static void addIngredients(Recipe recipe, RecipeRequest request, Map<Integer, Item> itemsById,
                                       List<RecipeStep> steps) {
        for (RecipeIngredientRequest ingredient : request.ingredients()) {
            Item item = ingredient.itemId() == null ? null : itemsById.get(ingredient.itemId());
            RecipeStep step = ingredient.stepIndex() == null ? null : steps.get(ingredient.stepIndex());
            recipe.addIngredient(ingredient.toData(), item, step);
        }
    }

    // ---------- Svar ----------

    private RecipeDetail detail(Recipe recipe) {
        List<RecipeStep> steps = recipe.getSteps();
        List<RecipeIngredient> ingredients = recipe.getIngredients();
        List<Integer> stepIndexes = new ArrayList<>();
        List<RecipeIngredientResponse> ingredientResponses = new ArrayList<>();
        for (RecipeIngredient ingredient : ingredients) {
            Integer stepIndex = stepIndex(ingredient, steps);
            stepIndexes.add(stepIndex);
            ingredientResponses.add(RecipeIngredientResponse.of(ingredient, stepIndex));
        }

        // Samme navne som trinkoblingen (regel 11): varens navn og aliasser, og alle kendte navne i kataloget
        Map<Integer, List<String>> catalog = ingredients.isEmpty() ? Map.of()
                : ingredientParseService.catalogNames();
        Set<String> knownNames = new HashSet<>();
        catalog.values().forEach(knownNames::addAll);
        for (RecipeIngredient ingredient : ingredients) {
            knownNames.add(ingredient.getName());
            if (ingredient.getItem() != null) {
                knownNames.add(ingredient.getItem().getName());
            }
        }

        List<RecipeStepResponse> stepResponses = new ArrayList<>();
        for (int s = 0; s < steps.size(); s++) {
            List<Integer> ingredientIds = new ArrayList<>();
            List<IngredientMentions.Target> targets = new ArrayList<>();
            for (int i = 0; i < ingredients.size(); i++) {
                if (Integer.valueOf(s).equals(stepIndexes.get(i))) {
                    RecipeIngredient ingredient = ingredients.get(i);
                    Item item = ingredient.getItem();
                    ingredientIds.add(ingredient.getId());
                    // Nøglen er ingrediensens index i listen; den bliver til id'et i svaret
                    targets.add(new IngredientMentions.Target(i, ingredient.getName(),
                            item == null ? null : item.getName(),
                            item == null ? List.of() : catalog.getOrDefault(item.getId(), List.of())));
                }
            }
            String text = steps.get(s).getText();
            List<MentionResponse> mentions = IngredientMentions.find(text, targets, knownNames).stream()
                    .map(m -> new MentionResponse(ingredients.get(m.ingredientKey()).getId(), m.start(), m.end()))
                    .toList();
            stepResponses.add(new RecipeStepResponse(s, text, ingredientIds, mentions));
        }

        return new RecipeDetail(recipe.getId(), recipe.getName(), recipe.getServings(), recipe.getSourceUrl(),
                recipe.getNotes(), recipe.isFavorite(), RecipeSummary.imageVersion(recipe), ingredientResponses, stepResponses, recipe.unknownCount());
    }

    /**
     * Trinnets index i opskriften. Sammenlignes også på id, fordi en ingrediens hentet fra databasen kan pege på
     * en Hibernate-proxy for trinnet i stedet for selve objektet i listen.
     */
    private static Integer stepIndex(RecipeIngredient ingredient, List<RecipeStep> steps) {
        RecipeStep step = ingredient.getStep();
        if (step == null) {
            return null;
        }
        for (int s = 0; s < steps.size(); s++) {
            RecipeStep candidate = steps.get(s);
            if (candidate == step || (candidate.getId() != null && candidate.getId().equals(step.getId()))) {
                return s;
            }
        }
        return null;
    }

    /** Opskriften med rækken låst til transaktionen slutter, så samtidige ændringer kommer efter hinanden. */
    private Recipe findForUpdate(Integer id) {
        return recipes.findForUpdate(id, currentHousehold.householdId())
                .orElseThrow(RecipeService::notFound);
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Opskriften findes ikke.");
    }
}
