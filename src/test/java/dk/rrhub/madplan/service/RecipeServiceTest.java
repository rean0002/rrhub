package dk.rrhub.madplan.service;

import dk.rrhub.core.exception.ConflictException;
import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.exception.NotFoundException;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.repository.HouseholdRepository;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.dto.MentionResponse;
import dk.rrhub.madplan.dto.RecipeComponentResponse;
import dk.rrhub.madplan.dto.RecipeDetail;
import dk.rrhub.madplan.dto.RecipeIngredientRequest;
import dk.rrhub.madplan.dto.RecipeRequest;
import dk.rrhub.madplan.dto.RecipeStepResponse;
import dk.rrhub.madplan.dto.RecipeSummary;
import dk.rrhub.madplan.dto.StepRequest;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.Recipe;
import dk.rrhub.madplan.model.RecipeIngredient;
import dk.rrhub.madplan.model.RecipeStep;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.parse.IngredientParseService;
import dk.rrhub.madplan.parse.RecipeParseService;
import dk.rrhub.madplan.repository.ItemRepository;
import dk.rrhub.madplan.repository.PlanMealRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Forretningsreglerne for opskrifter, uden database. Alle opskrifter og varer er opdigtede. */
class RecipeServiceTest {

    private static final int HOUSEHOLD = 1;

    private final RecipeRepository recipes = mock(RecipeRepository.class);
    private final ItemRepository items = mock(ItemRepository.class);
    private final HouseholdRepository households = mock(HouseholdRepository.class);
    private final CurrentHousehold current = mock(CurrentHousehold.class);
    private final RecipeParseService parseService = mock(RecipeParseService.class);
    // Ægte service mod det mockede katalog, så mentions bruger samme katalogopslag som i drift
    private final IngredientParseService ingredientParseService = new IngredientParseService(items, recipes, current);
    private final PlanMealRepository planMeals = mock(PlanMealRepository.class);
    private final RecipeService service = new RecipeService(recipes, items, households, current, parseService,
            ingredientParseService, planMeals);

    private Household household;
    private Item loeg;
    private Item floede;
    private Item salt;

    @BeforeEach
    void setUp() {
        household = withId(new Household("Testhusstand"), HOUSEHOLD);
        Department dept = withId(new Department(household, "Kolonial", (short) 5), 50);
        loeg = withId(new Item(household, "Løg", dept, Unit.KG, null, null, false), 3);
        floede = withId(new Item(household, "Piskefløde", dept, Unit.DL, null, null, false), 4);
        withId(floede.addAlias("fløde"), 40);
        salt = withId(new Item(household, "Salt", dept, Unit.G, null, null, true), 5);
        when(current.householdId()).thenReturn(HOUSEHOLD);
        when(households.getReferenceById(HOUSEHOLD)).thenReturn(household);
        when(items.findAllWithAliases(HOUSEHOLD)).thenReturn(List.of(loeg, floede, salt));
        when(items.findAllByIdInAndHouseholdId(any(), eq(HOUSEHOLD))).thenAnswer(invocation -> {
            java.util.Collection<Integer> ids = invocation.getArgument(0);
            return List.of(loeg, floede, salt).stream().filter(i -> ids.contains(i.getId())).toList();
        });
    }

    private static <T> T withId(T entity, int id) {
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }

    /** En ingrediens ved højst ét trin ({@code stepIndex} null: intet trin). */
    private static RecipeIngredientRequest ingredient(String name, Integer itemId, Integer stepIndex) {
        return ingredientAt(name, itemId, stepIndex == null ? List.of() : List.of(stepIndex));
    }

    private static RecipeIngredientRequest ingredientAt(String name, Integer itemId, List<Integer> stepIndexes) {
        return new RecipeIngredientRequest("1 " + name, null, null, new BigDecimal("1"), Unit.STK, null, name, null,
                itemId, stepIndexes, null);
    }

    private static RecipeRequest request(String name, List<String> steps, List<RecipeIngredientRequest> ingredients) {
        return new RecipeRequest(name, 4, null, null, steps.stream().map(StepRequest::new).toList(), ingredients);
    }

    private Recipe savedRecipe() {
        ArgumentCaptor<Recipe> captor = ArgumentCaptor.forClass(Recipe.class);
        verify(recipes).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    // ---------- Opret ----------

    @Test
    void opretMapperStepIndexTilDeRigtigeTrin() {
        RecipeDetail detail = service.create(request("Testgryde", List.of("Hak løget.", "Kom fløden i.", "Smag til."),
                List.of(ingredient("fløde", 4, 1), ingredient("løg", 3, 0), ingredient("persille", null, null),
                        ingredient("salt", 5, 2))));

        Recipe recipe = savedRecipe();
        assertSame(household, recipe.getHousehold());
        List<RecipeStep> steps = recipe.getSteps();
        assertEquals(3, steps.size());
        assertEquals(List.of(0, 1, 2), steps.stream().map(s -> (int) s.getPosition()).toList());
        List<RecipeIngredient> ingredients = recipe.getIngredients();
        assertEquals(Set.of(steps.get(1)), ingredients.get(0).getSteps());
        assertEquals(Set.of(steps.get(0)), ingredients.get(1).getSteps());
        assertTrue(ingredients.get(2).getSteps().isEmpty());
        assertEquals(Set.of(steps.get(2)), ingredients.get(3).getSteps());
        assertSame(floede, ingredients.get(0).getItem());
        assertEquals(List.of(0, 1, 2, 3), ingredients.stream().map(i -> (int) i.getPosition()).toList());

        assertEquals(List.of(1), detail.ingredients().get(0).stepIndexes());
        assertEquals(List.of(0), detail.ingredients().get(1).stepIndexes());
        assertEquals(List.of(), detail.ingredients().get(2).stepIndexes());
        assertEquals("Piskefløde", detail.ingredients().get(0).itemName());
        assertTrue(detail.ingredients().get(3).isStaple());
        assertEquals(1, detail.unknownCount());
    }

    @Test
    void opretGemmerTrinFørIngredienser() {
        List<Integer> stateAtSave = new ArrayList<>();
        when(recipes.saveAndFlush(any())).thenAnswer(invocation -> {
            Recipe r = invocation.getArgument(0);
            stateAtSave.add(r.getSteps().size());
            stateAtSave.add(r.getIngredients().size());
            return r;
        });
        service.create(request("Testgryde", List.of("Hak løget.", "Smag til."),
                List.of(ingredient("løg", 3, 0), ingredient("salt", 5, 1))));
        // Trinene er på, men ingredienserne kommer først efter, at trinene er gemt
        assertEquals(List.of(2, 0), stateAtSave);
        InOrder order = inOrder(recipes);
        order.verify(recipes).saveAndFlush(any());
        order.verify(recipes).flush();
    }

    @Test
    void feltfejlStårIRækkefølge() {
        List<RecipeIngredientRequest> ingredients = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            ingredients.add(ingredient("x" + i, i == 2 || i == 10 ? 99 : null, null));
        }
        InvalidInputException e = assertThrows(InvalidInputException.class,
                () -> service.create(request("Testret", List.of(), ingredients)));
        assertEquals(List.of("ingredients[2].itemId", "ingredients[10].itemId"), List.copyOf(e.fields().keySet()));
    }

    @Test
    void opretGemmerUkendteLinjerOgPakkeord() {
        RecipeIngredientRequest bundt = new RecipeIngredientRequest("1 bundt persille", "Desuden", null,
                new BigDecimal("1"), Unit.PK, "bundt", "persille", null, null, null, null);
        RecipeIngredientRequest interval = new RecipeIngredientRequest("3-4 gulerødder", "Desuden",
                new BigDecimal("3"), new BigDecimal("4"), Unit.STK, null, "gulerødder", "ca.", null, List.of(0), null);
        RecipeDetail detail = service.create(new RecipeRequest("Testsalat", 2, "https://example.com/salat",
                "Tip: server kold.", List.of(new StepRequest("Skær gulerødderne.")), List.of(bundt, interval)));

        Recipe recipe = savedRecipe();
        assertEquals("https://example.com/salat", recipe.getSourceUrl());
        assertEquals("Tip: server kold.", recipe.getNotes());
        RecipeIngredient saved = recipe.getIngredients().get(1);
        assertEquals("Desuden", saved.getGroupName());
        assertEquals(new BigDecimal("3"), saved.getAmountMin());
        assertEquals("ca.", saved.getNote());
        assertEquals("bundt", detail.ingredients().get(0).unitLabel());
        assertEquals(Unit.PK, detail.ingredients().get(0).unit());
        assertEquals(2, detail.unknownCount());
        assertFalse(detail.isFavorite());
    }

    @Test
    void opretGemmerVælgSelvPåGruppenOgGiverDenTilbage() {
        RecipeIngredientRequest skinke = new RecipeIngredientRequest("500 g skinke", "Fyld", null,
                new BigDecimal("500"), Unit.G, null, "skinke", null, null, List.of(), null, true);
        RecipeIngredientRequest salt = new RecipeIngredientRequest("1 tsk salt", "Dej", null,
                new BigDecimal("1"), Unit.TSK, null, "salt", null, null, List.of(), null, false);
        RecipeDetail detail = service.create(new RecipeRequest("Testpizza", 4, null, null, List.of(),
                List.of(skinke, salt)));

        Recipe recipe = savedRecipe();
        assertTrue(recipe.getIngredients().get(0).isChoosable());
        assertFalse(recipe.getIngredients().get(1).isChoosable());
        assertTrue(detail.ingredients().get(0).choosable());
        assertFalse(detail.ingredients().get(1).choosable());
    }

    @Test
    void vareFraAndenHusstandAfvises() {
        // Vare 99 findes ikke i husstanden (findAllByIdInAndHouseholdId giver den ikke)
        RecipeRequest request = request("Testgryde", List.of("Hak løget."),
                List.of(ingredient("løg", 3, 0), ingredient("fremmed", 99, null)));

        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.create(request));
        assertEquals("Varen findes ikke.", e.fields().get("ingredients[1].itemId"));
        assertFalse(e.fields().containsKey("ingredients[0].itemId"));
        verify(items).findAllByIdInAndHouseholdId(Set.of(3, 99), HOUSEHOLD);
        verify(recipes, never()).saveAndFlush(any());
    }

    @Test
    void stepIndexUdenforTrinneneAfvisesOgsåIServicen() {
        RecipeRequest request = request("Testgryde", List.of("Hak løget."),
                List.of(ingredientAt("løg", 3, List.of(0, 1))));
        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.create(request));
        assertEquals("Trinnet findes ikke.", e.fields().get("ingredients[0].stepIndexes"));
        verify(recipes, never()).saveAndFlush(any());
    }

    @Test
    void sammeIngrediensVedFlereTrinGemmesOgVisesVedAlle() {
        // Samme trin to gange og en anden rækkefølge giver de samme to koblinger, sorteret efter trin
        RecipeDetail detail = service.create(request("Testgryde",
                List.of("Hak løget.", "Kom fløden i.", "Steg løget i fløden."),
                List.of(ingredientAt("løg", 3, List.of(2, 0, 0)), ingredientAt("fløde", 4, List.of(1, 2)))));

        Recipe recipe = savedRecipe();
        List<RecipeStep> steps = recipe.getSteps();
        assertEquals(Set.of(steps.get(0), steps.get(2)), recipe.getIngredients().get(0).getSteps());
        assertEquals(Set.of(steps.get(1), steps.get(2)), recipe.getIngredients().get(1).getSteps());
        assertEquals(List.of(0, 2), detail.ingredients().get(0).stepIndexes());
        assertEquals(List.of(1, 2), detail.ingredients().get(1).stepIndexes());
        // De fede ord findes ved alle trin, ingrediensen er koblet til
        assertEquals(1, detail.steps().get(0).mentions().size());
        assertEquals(1, detail.steps().get(1).mentions().size());
        assertEquals(2, detail.steps().get(2).mentions().size());
    }

    // ---------- Ret ----------

    private Recipe existing() {
        Recipe recipe = withId(new Recipe(household, "Gammel ret", (short) 2, null, "Gamle noter"), 7);
        RecipeStep first = withId(recipe.addStep("Gammelt trin 1."), 70);
        withId(recipe.addStep("Gammelt trin 2."), 71);
        withId(recipe.addStep("Gammelt trin 3."), 72);
        withId(recipe.addIngredient(data("løg"), loeg, first), 700);
        withId(recipe.addIngredient(data("smør"), null, null), 701);
        return recipe;
    }

    private static RecipeIngredient.Data data(String name) {
        return new RecipeIngredient.Data(null, "1 " + name, name, null, new BigDecimal("1"), Unit.STK, null, null);
    }

    @Test
    void putErstatterAltITrinOgIngredienser() {
        Recipe recipe = existing();
        when(recipes.findForUpdate(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));

        RecipeDetail detail = service.update(7, new RecipeRequest("Ny ret", 6, "http://example.com", null,
                List.of(new StepRequest("Kom fløden i.")), List.of(ingredient("fløde", 4, 0))));

        assertEquals("Ny ret", recipe.getName());
        assertEquals(6, recipe.getServings());
        assertEquals("http://example.com", recipe.getSourceUrl());
        assertNull(recipe.getNotes());
        assertEquals(1, recipe.getSteps().size());
        assertEquals("Kom fløden i.", recipe.getSteps().get(0).getText());
        assertEquals(0, recipe.getSteps().get(0).getPosition());
        assertEquals(1, recipe.getIngredients().size());
        assertSame(floede, recipe.getIngredients().get(0).getItem());
        assertEquals(Set.of(recipe.getSteps().get(0)), recipe.getIngredients().get(0).getSteps());
        assertEquals(0, detail.unknownCount());
        assertEquals(List.of("Kom fløden i."), detail.steps().stream().map(RecipeStepResponse::text).toList());
        // Der flushes efter sletningen (UNIQUE recipe_id, position), efter de nye trin og efter ingredienserne
        InOrder order = inOrder(recipes);
        order.verify(recipes).findForUpdate(7, HOUSEHOLD);
        order.verify(recipes, org.mockito.Mockito.times(3)).flush();
    }

    @Test
    void putMedTommeListerFjernerAlt() {
        Recipe recipe = existing();
        when(recipes.findForUpdate(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        RecipeDetail detail = service.update(7, request("Gammel ret", List.of(), List.of()));
        assertTrue(recipe.getSteps().isEmpty());
        assertTrue(recipe.getIngredients().isEmpty());
        assertTrue(detail.steps().isEmpty());
        assertEquals(0, detail.unknownCount());
    }

    @Test
    void putMedFremmedVareÆndrerIngenting() {
        Recipe recipe = existing();
        when(recipes.findForUpdate(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        assertThrows(InvalidInputException.class, () -> service.update(7,
                request("Ny ret", List.of("Trin."), List.of(ingredient("fremmed", 99, null)))));
        assertEquals("Gammel ret", recipe.getName());
        assertEquals(3, recipe.getSteps().size());
        verify(recipes, never()).flush();
    }

    // ---------- Hent ----------

    @Test
    void mentionsVedGetBrugerAliasserOgKunKobledeIngredienser() {
        Recipe recipe = withId(new Recipe(household, "Testgryde", (short) 4, null, null), 7);
        RecipeStep step0 = withId(recipe.addStep("Hak løget fint."), 70);
        RecipeStep step1 = withId(recipe.addStep("Hæld fløden og løget i gryden, og smag til med salt."), 71);
        // "piskefløde" nævnes kun via varens alias "fløde" ("fløden")
        withId(recipe.addIngredient(data("piskefløde"), floede, step1), 700);
        withId(recipe.addIngredient(data("løg"), loeg, step0), 701);
        // Salt er koblet til trin 1, men "løget" i trin 1 tilhører ikke trinnet (løg er koblet til trin 0)
        withId(recipe.addIngredient(data("salt"), salt, step1), 702);
        // Koblet til trin 0, men nævnes ikke: står i ingredientIds uden mention
        withId(recipe.addIngredient(data("persille"), null, step0), 703);
        when(recipes.findWithIngredients(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));

        RecipeDetail detail = service.get(7);

        RecipeStepResponse first = detail.steps().get(0);
        assertEquals(List.of(701, 703), first.ingredientIds());
        assertEquals(List.of(new MentionResponse(701, 4, 9)), first.mentions());

        RecipeStepResponse second = detail.steps().get(1);
        String text = second.text();
        assertEquals(List.of(700, 702), second.ingredientIds());
        assertEquals(List.of(
                new MentionResponse(700, text.indexOf("fløden"), text.indexOf("fløden") + "fløden".length()),
                new MentionResponse(702, text.indexOf("salt"), text.indexOf("salt") + 4)), second.mentions());
        assertEquals(1, detail.unknownCount());
        assertEquals(List.of(1), detail.ingredients().get(0).stepIndexes());
        assertEquals(700, detail.ingredients().get(0).id());
        verify(items).findAllWithAliases(HOUSEHOLD);
    }

    @Test
    void udenAliasBlivesFlødenIkkeFed() {
        // Kontrol: samme trin uden aliasset i kataloget giver ingen mention
        Item udenAlias = withId(new Item(household, "Piskefløde", floede.getDepartment(), Unit.DL, null, null,
                false), 4);
        when(items.findAllWithAliases(HOUSEHOLD)).thenReturn(List.of(udenAlias));
        Recipe recipe = withId(new Recipe(household, "Testgryde", (short) 4, null, null), 7);
        RecipeStep step = withId(recipe.addStep("Hæld fløden i."), 70);
        withId(recipe.addIngredient(data("piskefløde"), udenAlias, step), 700);
        when(recipes.findWithIngredients(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));

        assertTrue(service.get(7).steps().get(0).mentions().isEmpty());
    }

    // ---------- Liste ----------

    @Test
    void listenErSorteretDanskMedUnknownCount() {
        Recipe aa = withId(new Recipe(household, "Ålesuppe", (short) 2, null, null), 1);
        Recipe ae = withId(new Recipe(household, "Æblekage", (short) 8, null, null), 2);
        Recipe b = withId(new Recipe(household, "bønnegryde", (short) 4, null, null), 3);
        Recipe z = withId(new Recipe(household, "Zucchinisuppe", (short) 4, null, null), 4);
        when(recipes.search(HOUSEHOLD, "%%", null)).thenReturn(new ArrayList<>(List.of(aa, ae, b, z)));
        when(recipes.countUnknownByRecipe(HOUSEHOLD)).thenReturn(List.<Object[]>of(new Object[]{3, 2L}));

        List<RecipeSummary> list = service.search(null, null);

        assertEquals(List.of("bønnegryde", "Zucchinisuppe", "Æblekage", "Ålesuppe"),
                list.stream().map(RecipeSummary::name).toList());
        assertEquals(2, list.get(0).unknownCount());
        assertEquals(0, list.get(1).unknownCount());
        assertNull(list.get(0).imageVersion());
    }

    @Test
    void søgningEscaperOgFiltrererPåFavorit() {
        when(recipes.search(HOUSEHOLD, "%50\\%%", true)).thenReturn(List.of());
        when(recipes.countUnknownByRecipe(HOUSEHOLD)).thenReturn(List.of());
        assertTrue(service.search(" 50% ", true).isEmpty());
        verify(recipes).search(HOUSEHOLD, "%50\\%%", true);
    }

    // ---------- Favorit, slet og fremmede id'er ----------

    @Test
    void favoritSættesOgUnknownCountRegnes() {
        Recipe recipe = existing();
        when(recipes.findForUpdate(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        RecipeSummary summary = service.setFavorite(7, true);
        assertTrue(recipe.isFavorite());
        assertTrue(summary.isFavorite());
        assertEquals(1, summary.unknownCount());
    }

    @Test
    void sletterOpskriften() {
        Recipe recipe = existing();
        when(recipes.findForUpdate(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        service.delete(7);
        verify(recipes).delete(recipe);
    }

    @Test
    void sletningTømmerRestedageFraDageMedRettenBagefter() {
        // Retten må slettes, selv om den er brugt i en ugeplan (ON DELETE SET NULL). Restedage fra de dage, der
        // mister retten, tømmes efter sletningen, så de ikke peger på en kilde uden ret
        Recipe recipe = existing();
        when(recipes.findForUpdate(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        service.delete(7);
        InOrder order = inOrder(recipes, planMeals);
        // Låserækkefølge som WeekPlanService: retten, så ugernes dage, og først derefter sletningen
        order.verify(recipes).findForUpdate(7, HOUSEHOLD);
        order.verify(planMeals).lockWeeksUsingRecipe(7);
        order.verify(recipes).delete(recipe);
        order.verify(recipes).flush();
        order.verify(planMeals).clearLeftoversWithoutRecipe(HOUSEHOLD);
    }

    @Test
    void fremmedIdGiverNotFound() {
        when(recipes.findForUpdate(anyInt(), eq(HOUSEHOLD))).thenReturn(Optional.empty());
        when(recipes.findWithIngredients(anyInt(), eq(HOUSEHOLD))).thenReturn(Optional.empty());
        RecipeRequest request = request("Ret", List.of(), List.of());

        assertEquals("Opskriften findes ikke.", assertThrows(NotFoundException.class, () -> service.get(99)).getMessage());
        assertThrows(NotFoundException.class, () -> service.update(99, request));
        assertThrows(NotFoundException.class, () -> service.setFavorite(99, true));
        assertThrows(NotFoundException.class, () -> service.delete(99));
        verify(recipes, never()).delete(any());
        verify(recipes, never()).flush();
        verify(planMeals, never()).clearLeftoversWithoutRecipe(anyInt());
    }

    // ---------- Del-opskrifter (trin 6h) ----------

    private Recipe guacamole;

    /** Guacamole (id 30) til 4 med avocado-lignende linjer og et trin; kan bruges som del-opskrift. */
    private Recipe guacamole() {
        guacamole = withId(new Recipe(household, "Guacamole", (short) 4, null, "Tip: spis den frisk."), 30);
        RecipeStep step = withId(guacamole.addStep("Mos løget med fløden."), 300);
        withId(guacamole.addIngredient(data("løg"), loeg, step), 3000);
        withId(guacamole.addIngredient(data("fløde"), floede, step), 3001);
        return guacamole;
    }

    private static RecipeIngredientRequest componentLine(Integer recipeId, Integer stepIndex) {
        return new RecipeIngredientRequest("1 portion guacamole", null, null, new BigDecimal("1"), null, "portion",
                "guacamole", null, null, stepIndex == null ? List.of() : List.of(stepIndex), recipeId);
    }

    /** findAllForShare giver de af husstandens opskrifter, der er bedt om. */
    private void householdRecipes(Recipe... found) {
        when(recipes.findAllForShare(anyCollection(), eq(HOUSEHOLD))).thenAnswer(invocation -> {
            java.util.Collection<Integer> ids = invocation.getArgument(0);
            return java.util.Arrays.stream(found).filter(r -> ids.contains(r.getId())).toList();
        });
        when(recipes.findAllWithIngredients(anyCollection(), eq(HOUSEHOLD))).thenAnswer(invocation -> {
            java.util.Collection<Integer> ids = invocation.getArgument(0);
            return java.util.Arrays.stream(found).filter(r -> ids.contains(r.getId())).toList();
        });
    }

    @Test
    void opretMedDelOpskriftGemmerKoblingenOgViserDelOpskriften() {
        householdRecipes(guacamole());

        RecipeDetail detail = service.create(request("Testtacos", List.of("Server med guacamole."),
                List.of(ingredient("løg", 3, null), componentLine(30, 0))));

        RecipeIngredient line = savedRecipe().getIngredients().get(1);
        assertSame(guacamole, line.getComponentRecipe());
        assertNull(line.getItem());
        assertEquals("portion", line.getUnitLabel());
        assertEquals(30, detail.ingredients().get(1).componentRecipeId());
        assertEquals("Guacamole", detail.ingredients().get(1).componentRecipeName());
        // Del-opskriften er ikke ukendt
        assertEquals(0, detail.unknownCount());
        // Låst med FOR SHARE og tjekket for egne del-opskrifter
        verify(recipes).findAllForShare(Set.of(30), HOUSEHOLD);
        verify(recipes).findIdsWithComponents(Set.of(30));

        assertEquals(1, detail.components().size());
        RecipeComponentResponse component = detail.components().get(0);
        assertEquals(30, component.recipeId());
        assertEquals("Guacamole", component.name());
        assertEquals(4, component.servings());
        assertEquals("Tip: spis den frisk.", component.notes());
        assertEquals(List.of("løg", "fløde"), component.ingredients().stream().map(i -> i.name()).toList());
        RecipeStepResponse step = component.steps().get(0);
        assertEquals(List.of(3000, 3001), step.ingredientIds());
        assertEquals(2, step.mentions().size());
    }

    @Test
    void getHenterDelOpskrifterneMedToForespørgslerOgViserDemIRækkefølge() {
        Recipe peanut = withId(new Recipe(household, "Peanutsauce", (short) 2, null, null), 31);
        guacamole();
        Recipe recipe = withId(new Recipe(household, "Testbowl", (short) 2, null, null), 7);
        withId(recipe.addIngredient(new RecipeIngredient.Data(null, "½ portion peanutsauce", "peanutsauce", null,
                new BigDecimal("0.5"), null, "portion", null), null, List.of(), peanut), 700);
        withId(recipe.addIngredient(new RecipeIngredient.Data(null, "1 portion guacamole", "guacamole", null,
                BigDecimal.ONE, null, "portion", null), null, List.of(), guacamole), 701);
        when(recipes.findWithIngredients(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        householdRecipes(guacamole, peanut);

        RecipeDetail detail = service.get(7);

        assertEquals(List.of(31, 30), detail.components().stream().map(RecipeComponentResponse::recipeId).toList());
        assertEquals("Peanutsauce", detail.ingredients().get(0).componentRecipeName());
        assertEquals(0, detail.unknownCount());
        java.util.LinkedHashSet<Integer> ids = new java.util.LinkedHashSet<>(List.of(31, 30));
        verify(recipes).findAllWithIngredients(ids, HOUSEHOLD);
        verify(recipes).findAllWithSteps(ids, HOUSEHOLD);
    }

    @Test
    void udenDelOpskrifterIngenEkstraForespørgsler() {
        Recipe recipe = existing();
        when(recipes.findWithIngredients(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        assertTrue(service.get(7).components().isEmpty());
        verify(recipes, never()).findAllWithIngredients(anyCollection(), anyInt());
        verify(recipes, never()).findAllWithSteps(anyCollection(), anyInt());
    }

    @Test
    void fremmedEllerUkendtDelOpskriftGiver400VedFeltet() {
        householdRecipes(); // opskrift 99 er ikke i husstanden
        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.create(
                request("Testtacos", List.of(), List.of(ingredient("løg", 3, null), componentLine(99, null)))));
        assertEquals("Guacamole findes ikke længere. Ret navnet, eller fjern linjen.",
                e.fields().get("ingredients[1].componentRecipeId"));
        verify(recipes, never()).saveAndFlush(any());
    }

    @Test
    void delOpskriftMedEgneDelOpskrifterGiver400() {
        householdRecipes(guacamole());
        when(recipes.findIdsWithComponents(Set.of(30))).thenReturn(List.of(30));
        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.create(
                request("Testtacos", List.of(), List.of(componentLine(30, null)))));
        assertEquals("Guacamole har selv en del-opskrift og kan ikke bruges her. Skriv ingredienserne ind i stedet.",
                e.fields().get("ingredients[0].componentRecipeId"));
    }

    @Test
    void retDerSelvBrugesSomDelOpskriftKanIkkeFåDelOpskrifter() {
        Recipe recipe = existing();
        when(recipes.findForUpdate(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        householdRecipes(guacamole());
        when(recipes.findParentNames(7)).thenReturn(List.of("Testtacos", "Testbowl"));

        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.update(7,
                request("Gammel ret", List.of(), List.of(componentLine(30, null)))));
        assertEquals("Retten bruges selv i Testbowl og Testtacos og kan derfor ikke have en del-opskrift. "
                + "Skriv ingredienserne ind i stedet.", e.fields().get("ingredients[0].componentRecipeId"));
        assertEquals("Gammel ret", recipe.getName());
        verify(recipes, never()).flush();
        // Låserækkefølge: retten (FOR UPDATE), derefter del-opskrifterne (FOR SHARE)
        InOrder order = inOrder(recipes);
        order.verify(recipes).findForUpdate(7, HOUSEHOLD);
        order.verify(recipes).findAllForShare(Set.of(30), HOUSEHOLD);
    }

    @Test
    void enOpskriftKanIkkeBrugeSigSelv() {
        Recipe recipe = existing();
        when(recipes.findForUpdate(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        householdRecipes(recipe);

        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.update(7,
                request("Gammel ret", List.of(), List.of(componentLine(7, null)))));
        assertEquals("En ret kan ikke bruge sig selv. Fjern linjen.", e.fields().get("ingredients[0].componentRecipeId"));
        // Retten selv låses ikke igen med FOR SHARE
        verify(recipes, never()).findAllForShare(anyCollection(), anyInt());
    }

    @Test
    void putMedDelOpskriftGemmerDen() {
        Recipe recipe = existing();
        when(recipes.findForUpdate(7, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        householdRecipes(guacamole());

        RecipeDetail detail = service.update(7, request("Gammel ret", List.of(), List.of(componentLine(30, null))));

        assertSame(guacamole, recipe.getIngredients().get(0).getComponentRecipe());
        assertEquals(1, detail.components().size());
    }

    @Test
    void brugtDelOpskriftKanIkkeSlettes() {
        Recipe recipe = guacamole();
        when(recipes.findForUpdate(30, HOUSEHOLD)).thenReturn(Optional.of(recipe));
        when(recipes.findParentNames(30)).thenReturn(List.of("Testtacos", "Ærtesalat", "Testbowl"));

        ConflictException e = assertThrows(ConflictException.class, () -> service.delete(30));

        assertEquals("Guacamole bruges i Testbowl, Testtacos og Ærtesalat. Fjern den derfra først.", e.getMessage());
        verify(recipes, never()).delete(any());
        verify(planMeals, never()).lockWeeksUsingRecipe(anyInt());
        InOrder order = inOrder(recipes);
        order.verify(recipes).findForUpdate(30, HOUSEHOLD);
        order.verify(recipes).findParentNames(30);
    }

    @Test
    void danskListe() {
        assertEquals("", RecipeService.danishList(List.of()));
        assertEquals("A", RecipeService.danishList(List.of("A")));
        assertEquals("A og B", RecipeService.danishList(List.of("A", "B")));
        assertEquals("A, B og C", RecipeService.danishList(List.of("A", "B", "C")));
    }
}
