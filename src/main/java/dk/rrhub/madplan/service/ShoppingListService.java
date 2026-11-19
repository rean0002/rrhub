package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.model.AppUser;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.repository.DepartmentRepository;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.ShoppingListDepartmentResponse;
import dk.rrhub.madplan.dto.ShoppingListLineRequest;
import dk.rrhub.madplan.dto.ShoppingListLineResponse;
import dk.rrhub.madplan.dto.ShoppingListResponse;
import dk.rrhub.madplan.dto.WeekPath;
import dk.rrhub.madplan.model.CalculatedLine;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.LineStatus;
import dk.rrhub.madplan.model.PlanMeal;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeAdjustment;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.ShoppingList;
import dk.rrhub.madplan.model.ShoppingListLine;
import dk.rrhub.madplan.model.WeekPlan;
import dk.rrhub.madplan.repository.ItemRepository;
import dk.rrhub.madplan.repository.PlanMealRepository;
import dk.rrhub.madplan.repository.RecipeAdjustmentRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import dk.rrhub.madplan.repository.ShoppingListLineRepository;
import dk.rrhub.madplan.repository.ShoppingListRepository;
import dk.rrhub.madplan.repository.WeekPlanRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Ugens indkøbsliste (trin 9): fletning med planen, revision, afkrydsning og manuelle linjer.
 *
 * <p><b>Genberegning.</b> Ved hver planændring (WeekPlanService) og ved "Opdater liste" ({@link #regenerate}) beregnes
 * listen igen ({@link ShoppingListCalculator}) og flettes ind i de gemte linjer ({@link ShoppingListMerger}).
 * Ændringer i opskrifter og katalog slår først igennem her; de genberegner ikke selv listerne.
 *
 * <p><b>Låse.</b> Rækkefølgen er altid uge, liste, linjer. Genberegning låser ugen (kalderen eller
 * {@link #regenerate}) og derefter listen. Afkrydsning og sletning af en linje låser kun listen og derefter linjen.
 * Tilføjelse af en linje låser ugen og listen, fordi den kan oprette begge. Alt, der ændrer linjerne, har altså listens
 * lås, så de kommer efter hinanden: to afkrydsninger af forskellige linjer gemmes begge, samme linje får det seneste
 * tryk, og revisionen tælles op præcis én gang pr. ændring.
 *
 * <p><b>Revision</b> tælles op i samme transaktion, når en linje tilføjes, ændres eller slettes. En genberegning, der
 * ikke ændrer nogen linje, tæller ikke op, så klienter, der poller, ikke henter samme liste igen.
 *
 * <p><b>Dovne rækker.</b> {@code GET} opretter aldrig noget: en uge uden liste giver en tom liste med revision 0. En
 * liste oprettes første gang en genberegning giver linjer, eller når en linje tilføjes i hånden.
 */
@Service
public class ShoppingListService {

    /** Afdelingen for ukendte ingredienser og manuelle linjer uden afdeling (plan-v1, regel 2). */
    static final String UNKNOWN_DEPARTMENT = "Kolonial";
    /** Gruppen for linjer uden afdeling, hvis husstanden ikke har en Kolonial-afdeling. */
    static final String OTHER_GROUP = "Andet";

    private static final String LINE_NOT_FOUND = "Linjen findes ikke.";

    private final WeekPlanRepository weeks;
    private final PlanMealRepository meals;
    private final ShoppingListRepository lists;
    private final ShoppingListLineRepository lines;
    private final ItemRepository items;
    private final DepartmentRepository departments;
    private final ShoppingListCalculator calculator;
    private final CurrentHousehold currentHousehold;
    private final RecipeRepository recipes;
    private final RecipeAdjustmentRepository adjustments;

    public ShoppingListService(WeekPlanRepository weeks, PlanMealRepository meals, ShoppingListRepository lists,
                               ShoppingListLineRepository lines, ItemRepository items,
                               DepartmentRepository departments, ShoppingListCalculator calculator,
                               CurrentHousehold currentHousehold, RecipeRepository recipes,
                               RecipeAdjustmentRepository adjustments) {
        this.weeks = weeks;
        this.meals = meals;
        this.lists = lists;
        this.lines = lines;
        this.items = items;
        this.departments = departments;
        this.calculator = calculator;
        this.currentHousehold = currentHousehold;
        this.recipes = recipes;
        this.adjustments = adjustments;
    }

    /**
     * Ugens liste, eller tom, hvis den har revisionen {@code sinceRevision} (så svarer controlleren 204).
     *
     * @throws InvalidInputException (400) hvis weekStart ikke er en mandag
     */
    @Transactional(readOnly = true)
    public Optional<ShoppingListResponse> get(LocalDate weekStart, Long sinceRevision) {
        WeekPath.weekStart(weekStart);
        Integer householdId = currentHousehold.householdId();
        ShoppingList list = weeks.findByHouseholdIdAndWeekStart(householdId, weekStart)
                .flatMap(week -> lists.findByWeekPlanId(week.getId()))
                .orElse(null);
        long revision = list == null ? 0 : list.getRevision();
        if (sinceRevision != null && sinceRevision == revision) {
            return Optional.empty();
        }
        return Optional.of(response(weekStart, householdId, list));
    }

    /**
     * "Opdater liste": genberegner ugens liste ud fra planen og de nuværende opskrifter og varer. En uge, der ikke er
     * planlagt, giver en tom liste, uden at noget oprettes.
     *
     * @throws InvalidInputException (400) hvis weekStart ikke er en mandag
     */
    @Transactional
    public ShoppingListResponse regenerate(LocalDate weekStart) {
        WeekPath.weekStart(weekStart);
        Integer householdId = currentHousehold.householdId();
        ShoppingList list = weeks.findForUpdate(householdId, weekStart).map(this::recalculate).orElse(null);
        return response(weekStart, householdId, list);
    }

    /**
     * Beregner ugens liste og fletter den ind i de gemte linjer. Kaldes med ugen allerede låst (WeekPlanService efter
     * hver planændring, eller {@link #regenerate}) og i kalderens transaktion. Låser listen.
     *
     * <p>{@code MANDATORY}: kaldes den uden en transaktion, fejler den med det samme, fordi ugens lås så ikke kan
     * være taget.
     *
     * @return listen, eller null, hvis ugen ingen liste har og beregningen ikke giver linjer
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public ShoppingList recalculate(WeekPlan week) {
        Integer householdId = week.getHousehold().getId();
        Integer unknownDepartmentId = departments.findByHouseholdIdAndName(householdId, UNKNOWN_DEPARTMENT)
                .map(Department::getId).orElse(null);
        List<PlanMeal> weekMeals = meals.findForShoppingList(week.getId());
        List<CalculatedLine> calculated = calculator.calculate(weekMeals, components(weekMeals, householdId),
                adjustmentsByMeal(week), unknownDepartmentId);
        if (!calculated.isEmpty()) {
            lists.insertIfMissing(week.getId());
        }
        ShoppingList list = lists.findForUpdateByWeekPlanId(week.getId()).orElse(null);
        if (list == null) {
            return null;
        }
        OffsetDateTime now = OffsetDateTime.now();
        ShoppingListMerger.Result result = ShoppingListMerger.merge(list, lines.findByListWithItems(list.getId()),
                calculated, items::getReferenceById, departments::getReferenceById, now);
        lines.deleteAll(result.removed());
        lines.saveAll(result.added());
        list.markGenerated(now);
        if (result.changed()) {
            list.bumpRevision();
        }
        return list;
    }

    /**
     * Ugens tilpasninger (trin 7e) pr. dag (plan_meal-id) i én forespørgsel. Ugens dage er låst af kalderen, og alle,
     * der ændrer en tilpasning, låser dem også (WeekPlanService), så listen altid regnes med den gemte tilpasning.
     */
    private Map<Integer, List<RecipeAdjustment>> adjustmentsByMeal(WeekPlan week) {
        Map<Integer, List<RecipeAdjustment>> byMeal = new HashMap<>();
        for (RecipeAdjustment adjustment : adjustments.findForWeek(week.getId())) {
            byMeal.computeIfAbsent(adjustment.getPlanMeal().getId(), k -> new ArrayList<>()).add(adjustment);
        }
        return byMeal;
    }

    /**
     * Del-opskrifterne, som ugens retter bruger ("1 portion guacamole", trin 6h), med ingredienser, varer og
     * afdelinger i én forespørgsel. Ingen forespørgsel, når ingen ret har del-opskrifter. Låses ikke: ændringer i
     * opskrifter slår igennem ved næste planændring eller "Opdater liste" (plan-v1, regel 1).
     */
    private Map<Integer, Recipe> components(List<PlanMeal> weekMeals, Integer householdId) {
        Set<Integer> ids = new HashSet<>();
        for (PlanMeal meal : weekMeals) {
            if (meal.getRecipe() != null) {
                for (RecipeIngredient ingredient : meal.getRecipe().getIngredients()) {
                    if (ingredient.isComponent()) {
                        ids.add(ingredient.getComponentRecipeId());
                    }
                }
            }
        }
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<Integer, Recipe> byId = new HashMap<>();
        for (Recipe recipe : recipes.findAllWithIngredients(ids, householdId)) {
            byId.put(recipe.getId(), recipe);
        }
        return byId;
    }

    /**
     * Tilføjer en linje i hånden. Opretter ugen og listen, hvis de ikke findes. Afdelingen er den valgte, ellers
     * varens, ellers Kolonial.
     *
     * @throws InvalidInputException (400) ved en ugyldig uge, hverken tekst eller vare, eller en vare eller afdeling,
     *                               der ikke hører til husstanden
     */
    @Transactional
    public ShoppingListLineResponse addLine(LocalDate weekStart, ShoppingListLineRequest request) {
        WeekPath.weekStart(weekStart);
        Integer householdId = currentHousehold.householdId();
        if (request.text() == null && request.itemId() == null) {
            throw new InvalidInputException("text", "Skriv, hvad der skal på listen.");
        }
        Item item = request.itemId() == null ? null : items.findByIdAndHouseholdId(request.itemId(), householdId)
                .orElseThrow(() -> new InvalidInputException("itemId", "Varen findes ikke."));
        Department department;
        if (request.departmentId() != null) {
            department = departments.findByIdAndHouseholdId(request.departmentId(), householdId)
                    .orElseThrow(() -> new InvalidInputException("departmentId", "Afdelingen findes ikke."));
        } else if (item != null) {
            department = item.getDepartment();
        } else {
            department = departments.findByHouseholdIdAndName(householdId, UNKNOWN_DEPARTMENT).orElse(null);
        }

        // Låserækkefølge som ved genberegning: ugen, derefter listen
        weeks.insertIfMissing(householdId, weekStart);
        WeekPlan week = weeks.findForUpdate(householdId, weekStart)
                .orElseThrow(() -> new IllegalStateException("Ugen blev ikke oprettet"));
        lists.insertIfMissing(week.getId());
        ShoppingList list = lists.findForUpdateByWeekPlanId(week.getId())
                .orElseThrow(() -> new IllegalStateException("Listen blev ikke oprettet"));

        ShoppingListLine line = ShoppingListLine.manual(list, item, request.text(), department, OffsetDateTime.now());
        lines.save(line);
        list.bumpRevision();
        return ShoppingListLineResponse.of(line);
    }

    /**
     * Krydser en linje af (eller tilbage til OPEN). Seneste tryk vinder; der er ingen version og ingen 409. Fjerner
     * "ændret".
     *
     * @throws NotFoundException (404) hvis linjen ikke findes, er slettet, eller hører til en anden husstand
     */
    @Transactional
    public ShoppingListLineResponse changeStatus(Integer lineId, LineStatus status) {
        AppUser user = currentHousehold.currentUser();
        LockedLine locked = lockLine(lineId, user.getHousehold().getId());
        locked.line.changeStatus(status, user, OffsetDateTime.now());
        locked.list.bumpRevision();
        return ShoppingListLineResponse.of(locked.line);
    }

    /**
     * Sletter en manuel linje. Genererede linjer kommer fra planen og forsvinder kun, når planen ikke længere skal
     * bruge varen.
     *
     * @throws NotFoundException (404) som ved {@link #changeStatus}
     * @throws ConflictException (409) hvis linjen er genereret
     */
    @Transactional
    public void deleteLine(Integer lineId) {
        LockedLine locked = lockLine(lineId, currentHousehold.householdId());
        if (locked.line.isGenerated()) {
            throw new ConflictException(null,
                    "Varen kommer fra ugeplanen og kan ikke slettes. Ret ugeplanen, eller kryds den af.");
        }
        lines.delete(locked.line);
        locked.list.bumpRevision();
    }

    // ---------- Hjælpere ----------

    private record LockedLine(ShoppingList list, ShoppingListLine line) {
    }

    /**
     * Låser linjens liste og henter derefter linjen. Linjen hentes først efter låsen, så en genberegning, der lige har
     * slettet den, giver 404 i stedet for en forældet række.
     */
    private LockedLine lockLine(Integer lineId, Integer householdId) {
        Integer listId = lines.findListId(lineId, householdId)
                .orElseThrow(() -> new NotFoundException(LINE_NOT_FOUND));
        ShoppingList list = lists.findForUpdate(listId).orElseThrow(() -> new NotFoundException(LINE_NOT_FOUND));
        ShoppingListLine line = lines.findInList(lineId, listId)
                .orElseThrow(() -> new NotFoundException(LINE_NOT_FOUND));
        return new LockedLine(list, line);
    }

    /** Listen grupperet pr. afdeling i husstandens rækkefølge. Linjer uden afdeling står under Kolonial. */
    private ShoppingListResponse response(LocalDate weekStart, Integer householdId, ShoppingList list) {
        if (list == null) {
            return new ShoppingListResponse(weekStart, 0, List.of());
        }
        List<Department> ordered = departments.findByHouseholdIdOrderBySortOrderAscIdAsc(householdId);
        return new ShoppingListResponse(weekStart, list.getRevision(),
                group(ordered, lines.findByListWithItems(list.getId())));
    }

    /**
     * Linjerne pr. afdeling i {@code ordered}s rækkefølge, kun afdelinger med linjer. Inden for en afdeling sorteres
     * efter navn (dansk alfabet, så æ, ø og å kommer sidst) og derefter id, så rækkefølgen ikke hopper ved polling.
     * Linjer uden afdeling lægges under Kolonial, eller sidst under "Andet", hvis den ikke findes.
     */
    static List<ShoppingListDepartmentResponse> group(List<Department> ordered, List<ShoppingListLine> found) {
        Integer fallbackId = ordered.stream().filter(d -> UNKNOWN_DEPARTMENT.equals(d.getName()))
                .map(Department::getId).findFirst().orElse(null);
        Map<Integer, String> names = new LinkedHashMap<>();
        ordered.forEach(d -> names.put(d.getId(), d.getName()));
        Map<Integer, List<ShoppingListLine>> byDepartment = new HashMap<>();
        for (ShoppingListLine line : found) {
            Integer id = line.getDepartment() == null ? null : line.getDepartment().getId();
            if (id == null || !names.containsKey(id)) {
                id = fallbackId;
            }
            byDepartment.computeIfAbsent(id, k -> new ArrayList<>()).add(line);
        }
        Collator collator = Collator.getInstance(Locale.forLanguageTag("da-DK"));
        Comparator<ShoppingListLine> byName = Comparator
                .comparing((ShoppingListLine l) -> l.displayName(), collator)
                .thenComparing(ShoppingListLine::getId, Comparator.nullsLast(Comparator.naturalOrder()));
        List<ShoppingListDepartmentResponse> result = new ArrayList<>();
        names.forEach((id, name) -> addGroup(result, id, name, byDepartment.get(id), byName));
        addGroup(result, null, OTHER_GROUP, byDepartment.get(null), byName);
        return List.copyOf(result);
    }

    private static void addGroup(List<ShoppingListDepartmentResponse> result, Integer id, String name,
                                 List<ShoppingListLine> group, Comparator<ShoppingListLine> order) {
        if (group == null || group.isEmpty()) {
            return;
        }
        group.sort(order);
        result.add(new ShoppingListDepartmentResponse(id, name,
                group.stream().map(ShoppingListLineResponse::of).toList()));
    }
}
