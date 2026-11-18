package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.repository.HouseholdRepository;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.MentionResponse;
import dk.rrhub.madplan.dto.RecipeComponentResponse;
import dk.rrhub.madplan.dto.RecipeDetail;
import dk.rrhub.madplan.dto.RecipeIngredientRequest;
import dk.rrhub.madplan.dto.RecipeIngredientResponse;
import dk.rrhub.madplan.dto.RecipeRequest;
import dk.rrhub.madplan.dto.RecipeRequestValidator;
import dk.rrhub.madplan.dto.RecipeStepResponse;
import dk.rrhub.madplan.dto.RecipeSummary;
import dk.rrhub.madplan.dto.StepRequest;
import dk.rrhub.madplan.dto.Texts;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Opskrifter: forhåndsvisning (parse), liste, hent, opret, ret, favorit og slet. Alle opslag filtreres på det
 * indloggede medlems husstand, så et fremmed id giver 404, og en vare fra en anden husstand giver 400.
 *
 * Svarene bygges her, inden transaktionen slutter, fordi trin, ingredienser og varer hentes dovent, og fordi de
 * fede ord i trinteksten ({@code steps[].mentions}) kræver varekataloget.
 *
 * <p><b>Del-opskrifter (trin 6h).</b> En ingrediens kan pege på en anden af husstandens opskrifter
 * ({@code componentRecipeId}, "1 portion guacamole"). Der er kun ét niveau: en opskrift med del-opskrifter kan ikke
 * selv bruges som del-opskrift, og en opskrift, der bruges som del-opskrift, kan ikke få del-opskrifter. En
 * del-opskrift, der er i brug, kan ikke slettes (409).
 *
 * <p><b>Låse.</b> Ret og slet låser opskriften (FOR UPDATE) først. Får retten del-opskrifter, låses de bagefter med
 * en delt lås (FOR SHARE, sorteret efter id), før reglerne tjekkes. En samtidig ændring, der giver en af dem egne
 * del-opskrifter, eller en sletning af den, låser den med FOR UPDATE og venter derfor, og omvendt ser denne ændring
 * deres resultat, når låsen fås. Så kan to samtidige PUT ikke tilsammen give to niveauer. Rækkefølgen ret, derefter
 * del-opskrifter, kommer før alle ugeplanens låse (ret, uge, dage, liste, linjer), så den passer med
 * WeekPlanService og {@link #delete}. To PUT, der samtidig gør hinandens opskrift til del-opskrift, kan give en
 * deadlock; databasen afbryder så den ene, og den får 409 "Prøv igen" (ApiExceptionHandler). Den ville alligevel
 * være blevet afvist som to niveauer.
 */
@Service
public class RecipeService {

    private static final Collator DANISH = Collator.getInstance(Locale.of("da", "DK"));
    private static final String FIX_FIELDS = "Ret de markerede felter.";
    private static final String RECIPE_NOT_FOUND = "Opskriften findes ikke.";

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
     * @throws InvalidInputException (400) hvis en vare eller del-opskrift ikke hører til husstanden, et trin i
     *                               stepIndexes ikke findes, eller en del-opskrift ville give to niveauer
     */
    @Transactional
    public RecipeDetail create(RecipeRequest request) {
        Integer householdId = currentHousehold.householdId();
        Map<String, String> errors = new LinkedHashMap<>();
        Map<Integer, Item> itemsById = checkedItems(request, householdId, errors);
        Map<Integer, Recipe> components = checkedComponents(request, null, householdId, errors);
        throwIfAny(errors);
        Recipe recipe = new Recipe(households.getReferenceById(householdId), request.name(),
                request.servings().shortValue(), request.sourceUrl(), request.notes());
        List<RecipeStep> steps = addSteps(recipe, request);
        // Trinene gemmes først, så ingrediensernes trinkoblinger (step_ingredient) kan indsættes med det samme
        recipes.saveAndFlush(recipe);
        addIngredients(recipe, request, itemsById, components, steps);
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
        Integer householdId = recipe.getHousehold().getId();
        Map<String, String> errors = new LinkedHashMap<>();
        Map<Integer, Item> itemsById = checkedItems(request, householdId, errors);
        // Efter rettens egen lås, se "Låse" øverst
        Map<Integer, Recipe> components = checkedComponents(request, recipe, householdId, errors);
        throwIfAny(errors);
        recipe.update(request.name(), request.servings().shortValue(), request.sourceUrl(), request.notes());
        recipe.clearContent();
        // De gamle trin skal slettes, før de nye indsættes, ellers rammer de UNIQUE (recipe_id, position)
        recipes.flush();
        List<RecipeStep> steps = addSteps(recipe, request);
        // Trinene gemmes før ingredienserne, så trinkoblingerne (step_ingredient) indsættes med det samme
        recipes.flush();
        addIngredients(recipe, request, itemsById, components, steps);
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
     *
     * @throws ConflictException (409) hvis opskriften bruges som del-opskrift i en anden ret. Tjekkes efter låsen, så
     *                           en samtidig PUT, der gør den til del-opskrift (og låser den FOR SHARE), enten er gemt
     *                           og ses her, eller venter og så ikke finder den. RESTRICT i databasen er sikkerhedsnettet
     */
    @Transactional
    public void delete(Integer id) {
        Recipe recipe = findForUpdate(id);
        List<String> parents = new ArrayList<>(recipes.findParentNames(id));
        if (!parents.isEmpty()) {
            parents.sort(DANISH);
            throw new ConflictException(null, recipe.getName() + " bruges i " + danishList(parents)
                    + ". Fjern den derfra først.");
        }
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
     * findes) giver en fejl ved feltet, fx {@code ingredients[3].itemId}. stepIndexes tjekkes også her, selv om
     * Bean Validation allerede gør det, så servicen aldrig gemmer en ingrediens ved et forkert trin.
     */
    private Map<Integer, Item> checkedItems(RecipeRequest request, Integer householdId, Map<String, String> errors) {
        List<RecipeIngredientRequest> ingredients = request.ingredients();
        Set<Integer> ids = ingredients.stream().map(RecipeIngredientRequest::itemId).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Integer, Item> found = ids.isEmpty() ? Map.of()
                : items.findAllByIdInAndHouseholdId(ids, householdId).stream()
                .collect(Collectors.toMap(Item::getId, Function.identity()));
        int stepCount = request.steps().size();
        for (int i = 0; i < ingredients.size(); i++) {
            RecipeIngredientRequest ingredient = ingredients.get(i);
            if (ingredient.itemId() != null && !found.containsKey(ingredient.itemId())) {
                errors.put("ingredients[" + i + "].itemId", "Varen findes ikke.");
            }
            if (!RecipeRequestValidator.validStepIndexes(ingredient.stepIndexes(), stepCount)) {
                errors.put("ingredients[" + i + "].stepIndexes", "Trinnet findes ikke.");
            }
        }
        return found;
    }

    /**
     * Del-opskrifterne, som ingredienserne peger på, låst med FOR SHARE (se "Låse" øverst) og tjekket. Fejlen står ved
     * {@code ingredients[i].componentRecipeId}: en opskrift fra en anden husstand (eller en, der ikke findes),
     * retten selv, en del-opskrift, der selv har del-opskrifter, og en ret, der selv bruges som del-opskrift. At en
     * del-opskrift ikke står to gange og ikke har vare, enhed eller interval, tjekker RecipeRequestValidator.
     *
     * @param parent retten, der rettes, eller null ved oprettelse
     */
    private Map<Integer, Recipe> checkedComponents(RecipeRequest request, Recipe parent, Integer householdId,
                                                   Map<String, String> errors) {
        List<RecipeIngredientRequest> ingredients = request.ingredients();
        Set<Integer> ids = ingredients.stream().map(RecipeIngredientRequest::componentRecipeId)
                .filter(Objects::nonNull).collect(Collectors.toCollection(TreeSet::new));
        if (ids.isEmpty()) {
            return Map.of();
        }
        Integer parentId = parent == null ? null : parent.getId();
        if (parentId != null) {
            ids.remove(parentId); // retten selv er allerede låst og afvises nedenfor
        }
        Map<Integer, Recipe> found = ids.isEmpty() ? Map.of()
                : recipes.findAllForShare(ids, householdId).stream()
                .collect(Collectors.toMap(Recipe::getId, Function.identity()));
        Set<Integer> withComponents = found.isEmpty() ? Set.of()
                : new HashSet<>(recipes.findIdsWithComponents(found.keySet()));
        List<String> usedIn = new ArrayList<>(parentId == null ? List.of() : recipes.findParentNames(parentId));
        usedIn.sort(DANISH);
        for (int i = 0; i < ingredients.size(); i++) {
            RecipeIngredientRequest ingredient = ingredients.get(i);
            Integer componentId = ingredient.componentRecipeId();
            if (componentId == null) {
                continue;
            }
            String field = "ingredients[" + i + "].componentRecipeId";
            if (componentId.equals(parentId)) {
                errors.put(field, "En ret kan ikke bruge sig selv. Fjern linjen.");
            } else if (!found.containsKey(componentId)) {
                errors.put(field, componentNotFound(ingredient.name()));
            } else if (withComponents.contains(componentId)) {
                errors.put(field, found.get(componentId).getName()
                        + " har selv en del-opskrift og kan ikke bruges her. Skriv ingredienserne ind i stedet.");
            } else if (!usedIn.isEmpty()) {
                errors.put(field, "Retten bruges selv i " + danishList(usedIn)
                        + " og kan derfor ikke have en del-opskrift. Skriv ingredienserne ind i stedet.");
            }
        }
        return found;
    }

    /** "Guacamole findes ikke længere. Ret navnet, eller fjern linjen." med navnet, som det står på linjen. */
    static String componentNotFound(String name) {
        String shown = Texts.capitalized(name == null ? null : name.strip());
        return (shown == null || shown.isEmpty() ? "Opskriften" : shown)
                + " findes ikke længere. Ret navnet, eller fjern linjen.";
    }

    private static void throwIfAny(Map<String, String> errors) {
        if (!errors.isEmpty()) {
            throw InvalidInputException.ofFields(FIX_FIELDS, errors);
        }
    }

    /** "A", "A og B", "A, B og C". */
    static String danishList(List<String> names) {
        if (names.size() <= 1) {
            return String.join("", names);
        }
        return String.join(", ", names.subList(0, names.size() - 1)) + " og " + names.get(names.size() - 1);
    }

    /** Lægger trinene på opskriften i rækkefølge og giver dem, så stepIndexes kan slås op. */
    private static List<RecipeStep> addSteps(Recipe recipe, RecipeRequest request) {
        List<RecipeStep> steps = new ArrayList<>();
        for (StepRequest step : request.steps()) {
            steps.add(recipe.addStep(step.text()));
        }
        return steps;
    }

    /**
     * Lægger ingredienserne på opskriften i rækkefølge. stepIndexes bliver til de tilsvarende trin (samme index to
     * gange giver én kobling) og componentRecipeId til den låste del-opskrift.
     */
    private static void addIngredients(Recipe recipe, RecipeRequest request, Map<Integer, Item> itemsById,
                                       Map<Integer, Recipe> components, List<RecipeStep> steps) {
        for (RecipeIngredientRequest ingredient : request.ingredients()) {
            Item item = ingredient.itemId() == null ? null : itemsById.get(ingredient.itemId());
            Set<RecipeStep> usedIn = new LinkedHashSet<>();
            for (int index : new TreeSet<>(ingredient.stepIndexes())) {
                usedIn.add(steps.get(index));
            }
            Recipe component = ingredient.componentRecipeId() == null ? null
                    : components.get(ingredient.componentRecipeId());
            recipe.addIngredient(ingredient.toData(), item, usedIn, component);
        }
    }

    // ---------- Svar ----------

    /** Ingredienser og trin (med fede ord) for én opskrift, som både retten og dens del-opskrifter vises med. */
    private record Content(List<RecipeIngredientResponse> ingredients, List<RecipeStepResponse> steps) {
    }

    private RecipeDetail detail(Recipe recipe) {
        // Del-opskrifterne hentes først, så navnene på rettens del-opskriftslinjer ikke giver en forespørgsel hver
        List<Recipe> components = components(recipe);
        boolean anyIngredients = !recipe.getIngredients().isEmpty()
                || components.stream().anyMatch(c -> !c.getIngredients().isEmpty());
        Map<Integer, List<String>> catalog = anyIngredients ? ingredientParseService.catalogNames() : Map.of();
        Content own = content(recipe, catalog);
        List<RecipeComponentResponse> componentResponses = new ArrayList<>();
        for (Recipe component : components) {
            Content content = content(component, catalog);
            componentResponses.add(new RecipeComponentResponse(component.getId(), component.getName(),
                    component.getServings(), content.ingredients(), content.steps(), component.getNotes()));
        }
        return new RecipeDetail(recipe.getId(), recipe.getName(), recipe.getServings(), recipe.getSourceUrl(),
                recipe.getNotes(), recipe.isFavorite(), RecipeSummary.imageVersion(recipe), own.ingredients(),
                own.steps(), recipe.unknownCount(), componentResponses);
    }

    /**
     * Rettens del-opskrifter i den rækkefølge, de først nævnes, med ingredienser, varer og trin. To forespørgsler
     * uanset antal (ingredienser og trin hver for sig, fordi to lister ikke kan join-fetches sammen).
     */
    private List<Recipe> components(Recipe recipe) {
        Set<Integer> ids = new LinkedHashSet<>();
        for (RecipeIngredient ingredient : recipe.getIngredients()) {
            if (ingredient.isComponent()) {
                ids.add(ingredient.getComponentRecipeId());
            }
        }
        if (ids.isEmpty()) {
            return List.of();
        }
        Integer householdId = recipe.getHousehold().getId();
        Map<Integer, Recipe> byId = recipes.findAllWithIngredients(ids, householdId).stream()
                .collect(Collectors.toMap(Recipe::getId, Function.identity(), (a, b) -> a));
        recipes.findAllWithSteps(ids, householdId);
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    private static Content content(Recipe recipe, Map<Integer, List<String>> catalog) {
        List<RecipeStep> steps = recipe.getSteps();
        List<RecipeIngredient> ingredients = recipe.getIngredients();
        List<List<Integer>> stepIndexes = new ArrayList<>();
        List<RecipeIngredientResponse> ingredientResponses = new ArrayList<>();
        for (RecipeIngredient ingredient : ingredients) {
            List<Integer> indexes = stepIndexes(ingredient, steps);
            stepIndexes.add(indexes);
            ingredientResponses.add(RecipeIngredientResponse.of(ingredient, indexes));
        }

        // Samme navne som trinkoblingen (regel 11): varens navn og aliasser, og alle kendte navne i kataloget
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
                if (stepIndexes.get(i).contains(s)) {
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
        return new Content(ingredientResponses, stepResponses);
    }

    /**
     * Index på de trin i opskriften, ingrediensen bruges i, stigende. Sammenlignes også på id, fordi en ingrediens
     * hentet fra databasen kan pege på en Hibernate-proxy for trinnet i stedet for selve objektet i listen.
     */
    static List<Integer> stepIndexes(RecipeIngredient ingredient, List<RecipeStep> steps) {
        Set<RecipeStep> linked = ingredient.getSteps();
        if (linked.isEmpty()) {
            return List.of();
        }
        Set<Integer> linkedIds = new HashSet<>();
        for (RecipeStep step : linked) {
            if (step.getId() != null) {
                linkedIds.add(step.getId());
            }
        }
        List<Integer> indexes = new ArrayList<>();
        for (int s = 0; s < steps.size(); s++) {
            RecipeStep candidate = steps.get(s);
            if (linked.contains(candidate) || (candidate.getId() != null && linkedIds.contains(candidate.getId()))) {
                indexes.add(s);
            }
        }
        return indexes;
    }

    /** Opskriften med rækken låst til transaktionen slutter, så samtidige ændringer kommer efter hinanden. */
    private Recipe findForUpdate(Integer id) {
        return recipes.findForUpdate(id, currentHousehold.householdId())
                .orElseThrow(RecipeService::notFound);
    }

    private static NotFoundException notFound() {
        return new NotFoundException(RECIPE_NOT_FOUND);
    }
}
