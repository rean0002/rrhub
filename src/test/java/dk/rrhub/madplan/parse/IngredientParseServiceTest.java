package dk.rrhub.madplan.parse;

import dk.rrhub.core.exception.InvalidInputException;
import dk.rrhub.core.model.Department;
import dk.rrhub.core.model.Household;
import dk.rrhub.core.service.CurrentHousehold;
import dk.rrhub.madplan.model.Item;
import dk.rrhub.madplan.model.Unit;
import dk.rrhub.madplan.repository.ItemRepository;
import dk.rrhub.madplan.repository.RecipeRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Kataloget hentes én gang pr. parse og kun for den indloggede husstand. Alle data er opdigtede. */
class IngredientParseServiceTest {

    private static final int HOUSEHOLD = 7;

    private final ItemRepository items = mock(ItemRepository.class);
    private final CurrentHousehold current = mock(CurrentHousehold.class);
    private final RecipeRepository recipes = mock(RecipeRepository.class);
    private final IngredientParseService service = new IngredientParseService(items, recipes, current);

    private static Item item(Household household, Department department, int id, String name, boolean staple) {
        Item item = new Item(household, name, department, Unit.G, null, null, staple);
        ReflectionTestUtils.setField(item, "id", id);
        return item;
    }

    @Test
    void matcherNavneOgAliasserIHusstandensKatalog() {
        Household household = new Household("Testhusstand");
        Department department = new Department(household, "Kolonial", (short) 5);
        Item soy = item(household, department, 10, "Sojasauce", false);
        ReflectionTestUtils.setField(soy.addAlias("soya"), "id", 90);
        Item water = item(household, department, 11, "Vand", true);
        when(current.householdId()).thenReturn(HOUSEHOLD);
        when(items.findAllWithAliases(HOUSEHOLD)).thenReturn(List.of(soy, water));

        List<ParsedIngredient> result = service.parse("1 dl soya\nVand til at dække\n2 spsk ukendt krydderi");

        assertEquals(3, result.size());
        assertEquals(10, result.get(0).itemId());
        assertEquals("Sojasauce", result.get(0).itemName());
        assertEquals(90, result.get(0).matchedAliasId()); // fundet via aliasset
        assertEquals("soya", result.get(0).matchedAlias());
        assertNull(result.get(1).matchedAliasId()); // varens eget navn
        assertEquals(11, result.get(1).itemId());
        assertTrue(result.get(1).isStaple());
        assertEquals("til at dække", result.get(1).note());
        assertNull(result.get(2).itemId());
        verify(items, times(1)).findAllWithAliases(HOUSEHOLD);
    }

    @Test
    void forLangtInputGiver400UdenDatabaseopslag() {
        InvalidInputException e = assertThrows(InvalidInputException.class,
                () -> service.parse("x".repeat(IngredientParser.MAX_CHARS + 1)));
        assertEquals("ingredientsText", e.field());
        verify(items, never()).findAllWithAliases(any());
    }

    // ---------- Del-opskrifter (trin 6h) ----------

    /** Husstandens opskrifter (id, navn) og et katalog, hvor "Guacamole" også er en vare. */
    private void householdWithRecipes() {
        Household household = new Household("Testhusstand");
        Department department = new Department(household, "Frugt & grønt", (short) 1);
        Item guacamoleItem = item(household, department, 12, "Guacamole", false);
        ReflectionTestUtils.setField(guacamoleItem.addAlias("guac"), "id", 91);
        Item rice = item(household, department, 13, "Ris", false);
        when(current.householdId()).thenReturn(HOUSEHOLD);
        when(items.findAllWithAliases(HOUSEHOLD)).thenReturn(List.of(guacamoleItem, rice));
        when(recipes.findIdsAndNames(HOUSEHOLD)).thenReturn(List.of(
                new Object[]{30, "Guacamole"}, new Object[]{31, "Peanut  Sauce"}, new Object[]{32, "guacamole"}));
    }

    @Test
    void enPortionAfEnOpskriftBliverDelOpskriftOgVinderOverVaren() {
        householdWithRecipes();

        List<ParsedIngredient> result = service.parse("1 portion GUACAMOLE (hjemmelavet)");

        ParsedIngredient p = result.get(0);
        assertEquals(new BigDecimal("1"), p.amount());
        assertNull(p.unit());
        assertEquals("portion", p.unitLabel());
        assertEquals("GUACAMOLE", p.name());
        assertEquals("hjemmelavet", p.note());
        // Den ældste opskrift med navnet vinder, og varen med samme navn fjernes
        assertEquals(30, p.componentRecipeId());
        assertEquals("Guacamole", p.componentRecipeName());
        assertNull(p.itemId());
        assertNull(p.itemName());
        assertFalse(p.isStaple());
        assertNull(p.matchedAliasId());
        assertNull(p.matchedAlias());
        verify(recipes, times(1)).findIdsAndNames(HOUSEHOLD);
    }

    @Test
    void halvPortionOgFlereMellemrumIOpskriftensNavn() {
        householdWithRecipes();

        List<ParsedIngredient> result = service.parse("½ portion peanut sauce\n2 portioner Guacamole");

        assertEquals(new BigDecimal("0.5"), result.get(0).amount());
        assertEquals(31, result.get(0).componentRecipeId());
        assertEquals("Peanut  Sauce", result.get(0).componentRecipeName());
        assertEquals(new BigDecimal("2"), result.get(1).amount());
        assertEquals("portion", result.get(1).unitLabel());
        assertEquals(30, result.get(1).componentRecipeId());
    }

    @Test
    void portionUdenMatchErEnAlmindeligIngrediens() {
        householdWithRecipes();

        List<ParsedIngredient> result = service.parse("1 portion ris\n1 portion kartoffelmos");

        // "ris" er ikke en opskrift: varen Ris beholdes, og det er ikke en del-opskrift
        assertEquals("portion", result.get(0).unitLabel());
        assertEquals(13, result.get(0).itemId());
        assertNull(result.get(0).componentRecipeId());
        // Hverken opskrift eller vare: ukendt
        assertNull(result.get(1).itemId());
        assertNull(result.get(1).componentRecipeId());
        assertEquals("kartoffelmos", result.get(1).name());
    }

    @Test
    void intervalFindesSomDelOpskriftMenUdenMængdeOgAndreOrdIkke() {
        householdWithRecipes();

        List<ParsedIngredient> result = service.parse("1-2 portioner guacamole\nportion guacamole\nguacamole");

        // Intervallet findes (og afvises ved gem ved linjen), og den kobles ikke til varen med samme navn
        assertEquals(new BigDecimal("1"), result.get(0).amountMin());
        assertEquals(30, result.get(0).componentRecipeId());
        assertNull(result.get(0).itemId());
        // Uden mængde er "portion" ikke et ord for antal, og "guacamole" alene er varen
        assertNull(result.get(1).unitLabel());
        assertNull(result.get(1).componentRecipeId());
        assertNull(result.get(2).componentRecipeId());
        assertEquals(12, result.get(2).itemId());
    }

    @Test
    void navnMedKommaEllerParentesFindesSomHeleLinjen() {
        householdWithRecipes();
        when(recipes.findIdsAndNames(HOUSEHOLD)).thenReturn(List.of(
                new Object[]{40, "Rødløg, syltede"}, new Object[]{41, "Salsa (mild)"}, new Object[]{42, "Rødløg"}));

        List<ParsedIngredient> result = service.parse(
                "1 portion Rødløg, syltede\n½ portion salsa  (MILD)\n1 portion rødløg, hakket\nevt. 1 portion rødløg");

        // Hele resten vinder over navnet uden note, og noten fjernes
        assertEquals(40, result.get(0).componentRecipeId());
        assertEquals("Rødløg, syltede", result.get(0).name());
        assertNull(result.get(0).note());
        assertEquals(41, result.get(1).componentRecipeId());
        assertEquals("salsa (MILD)", result.get(1).name()); // mellemrummene samles af parseren
        // Ellers navnet uden note, som før, med noten bevaret
        assertEquals(42, result.get(2).componentRecipeId());
        assertEquals("hakket", result.get(2).note());
        assertEquals(42, result.get(3).componentRecipeId());
        assertEquals("evt.", result.get(3).note());
    }

    @Test
    void omdøbtDelOpskriftFindesIgenFraDenGenskabteLinje() {
        // Formularen skriver "1 portion <navnet nu>" ved genåbning (recipe-text.js); omdøbt med komma skal det virke
        householdWithRecipes();
        when(recipes.findIdsAndNames(HOUSEHOLD)).thenReturn(List.<Object[]>of(new Object[]{40, "Rødløg, syltede"}));

        ParsedIngredient p = service.parse("1 portion Rødløg, syltede").get(0);

        assertEquals(40, p.componentRecipeId());
        assertEquals("Rødløg, syltede", p.componentRecipeName());
    }

    @Test
    void tekstenEfterPortion() {
        assertEquals("Rødløg, syltede", IngredientParseService.textAfterPortion(" 1 portion Rødløg, syltede "));
        assertEquals("guacamole", IngredientParseService.textAfterPortion("1-2 PORTIONER guacamole"));
        assertNull(IngredientParseService.textAfterPortion("1 portion"));
        assertNull(IngredientParseService.textAfterPortion("1 portionsanretning"));
        assertNull(IngredientParseService.textAfterPortion(null));
    }

    @Test
    void opskrifterneHentesKunVedPortion() {
        householdWithRecipes();

        service.parse("2 dl fløde\n1 guacamole");

        verify(recipes, never()).findIdsAndNames(anyInt());
    }
}
