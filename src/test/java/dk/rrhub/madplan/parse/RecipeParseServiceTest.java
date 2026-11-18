package dk.rrhub.madplan.parse;

import dk.rrhub.core.exception.InvalidInputException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Forhåndsvisningen samler ingredienser, trin, tips og kobling. Kataloget er opdigtet. */
class RecipeParseServiceTest {

    private static final CatalogItemMatcher CATALOG = new CatalogItemMatcher(List.of(
            new CatalogItemMatcher.Entry("Mayonnaise", 1, "Mayonnaise", false),
            new CatalogItemMatcher.Entry("mayo", 1, "Mayonnaise", false),
            new CatalogItemMatcher.Entry("Vand", 2, "Vand", true),
            new CatalogItemMatcher.Entry("Piskefløde", 3, "Piskefløde", false),
            new CatalogItemMatcher.Entry("fløde", 3, "Piskefløde", false)));
    private static final IngredientParser PARSER = new IngredientParser(CATALOG);

    private static IngredientParseService.WithCatalog parsed(String text) {
        return new IngredientParseService.WithCatalog(PARSER.parse(text), CATALOG.namesByItemId());
    }

    private final IngredientParseService ingredientParseService = mock(IngredientParseService.class);
    private final RecipeParseService service = new RecipeParseService(ingredientParseService);

    @Test
    void vælgSelvGruppenKommerMedIForhåndsvisningenOgKoblesSomGruppe() {
        // Trin 7d: gruppenavnet er uden "(vælg)", så "fyldet" i trinnet kobler hele gruppen (regel 11)
        String ingredientsText = "Fyld (vælg):\n150 g mayo\n1 tsk ukendt krydderi\nVand";
        when(ingredientParseService.parseWithCatalog(ingredientsText)).thenReturn(parsed(ingredientsText));

        RecipeParseResult result = service.parse(ingredientsText, "1. Fordel fyldet.");

        for (LinkedIngredient i : result.ingredients()) {
            assertEquals("Fyld", i.group());
            assertTrue(i.choosable(), i::rawText);
            assertEquals(List.of(0), i.stepIndexes());
        }
    }

    @Test
    void enDelOpskriftBeholderVælgSelv() {
        ParsedIngredient line = PARSER.parse("Tilbehør (vælg):\n1 portion guacamole").get(0);
        assertTrue(line.asComponent(5, "Guacamole").choosable());
        assertTrue(line.asComponent(5, "Guacamole", "guacamole", null).choosable());
    }

    @Test
    void samlerIngredienserTrinNotesOgKobling() {
        String ingredientsText = "Dip:\n150 g mayo\n1 tsk ukendt krydderi\nVand";
        when(ingredientParseService.parseWithCatalog(ingredientsText)).thenReturn(parsed(ingredientsText));

        RecipeParseResult result = service.parse(ingredientsText,
                "1. Rør mayoen glat.\n2. Bag ved 400°F i 10 min.\n3. Tilsæt vandet.\nTip: Holder en uge.");

        assertEquals(List.of(new ParsedStep("Rør mayoen glat."), new ParsedStep("Bag ved 205 °C i 10 min."),
                new ParsedStep("Tilsæt vandet.")), result.steps());
        assertEquals("Holder en uge.", result.notes());
        assertEquals(3, result.ingredients().size());

        LinkedIngredient mayo = result.ingredients().get(0);
        assertEquals("mayo", mayo.name());
        assertEquals("Mayonnaise", mayo.itemName());
        assertEquals("Dip", mayo.group());
        assertEquals(List.of(0), mayo.stepIndexes());
        assertEquals(List.of(), result.ingredients().get(1).stepIndexes());
        assertEquals(List.of(2), result.ingredients().get(2).stepIndexes());
        assertTrue(result.ingredients().get(2).isStaple());
        assertEquals(1, result.unknownCount());
    }

    @Test
    void katalogetsAliasserBrugesTilKoblingen() {
        String ingredientsText = "2 dl piskefløde";
        when(ingredientParseService.parseWithCatalog(ingredientsText)).thenReturn(parsed(ingredientsText));
        RecipeParseResult result = service.parse(ingredientsText, "Pisk fløden stiv.");
        assertEquals(List.of(0), result.ingredients().get(0).stepIndexes());
    }

    @Test
    void ingrediensKoblesTilAlleTrinDerNævnerDen() {
        String ingredientsText = "1 løg\n2 dl piskefløde";
        when(ingredientParseService.parseWithCatalog(ingredientsText)).thenReturn(parsed(ingredientsText));
        RecipeParseResult result = service.parse(ingredientsText, "1. Hak løget.\n2. Steg løget.\n3. Tilsæt fløden.");
        assertEquals(List.of(0, 1), result.ingredients().get(0).stepIndexes());
        assertEquals(List.of(2), result.ingredients().get(1).stepIndexes());
    }

    @Test
    void tommeFelterGiverTomtSvar() {
        when(ingredientParseService.parseWithCatalog(any())).thenReturn(parsed(""));
        RecipeParseResult result = service.parse(null, "   ");
        assertTrue(result.ingredients().isEmpty());
        assertTrue(result.steps().isEmpty());
        assertNull(result.notes());
        assertEquals(0, result.unknownCount());
    }

    @Test
    void forLangFremgangsmådeGiver400FørKatalogetHentes() {
        InvalidInputException e = assertThrows(InvalidInputException.class,
                () -> service.parse("1 dl mælk", "x".repeat(StepParser.MAX_CHARS + 1)));
        assertEquals("stepsText", e.field());
        verify(ingredientParseService, never()).parseWithCatalog(any());
    }

    @Test
    void forLangeIngredienserGiver400FraIngrediensservicen() {
        when(ingredientParseService.parseWithCatalog(any())).thenThrow(new InvalidInputException("ingredientsText", "For lang"));
        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.parse("x", "Bland."));
        assertEquals("ingredientsText", e.field());
    }

    @Test
    void splitRørerIkkeKataloget() {
        RecipeTextParts parts = service.split("Du skal bruge:\n2 æg\n1 dl mælk\n\n1. Pisk.\n2. Steg.");
        assertEquals("2 æg\n1 dl mælk", parts.ingredientsText());
        verify(ingredientParseService, never()).parseWithCatalog(any());
    }

    @Test
    void splitForLangTekstGiver400PåFeltetText() {
        InvalidInputException e = assertThrows(InvalidInputException.class, () -> service.split("x".repeat(20_001)));
        assertEquals("text", e.field());
        assertEquals("Teksten er for lang. Der må højst være 20.000 tegn.", e.getMessage());
    }

    @Test
    void delOpskriftTællerIkkeSomUkendtOgKobles() {
        String ingredientsText = "1 portion guacamole\n1 tsk ukendt krydderi";
        List<ParsedIngredient> ingredients = PARSER.parse(ingredientsText);
        ingredients = List.of(ingredients.get(0).asComponent(30, "Guacamole"), ingredients.get(1));
        when(ingredientParseService.parseWithCatalog(ingredientsText))
                .thenReturn(new IngredientParseService.WithCatalog(ingredients, CATALOG.namesByItemId()));

        RecipeParseResult result = service.parse(ingredientsText, "Server med guacamolen.");

        LinkedIngredient component = result.ingredients().get(0);
        assertEquals(30, component.componentRecipeId());
        assertEquals("Guacamole", component.componentRecipeName());
        assertNull(component.itemId());
        assertNull(component.matchedAliasId());
        assertNull(component.matchedAlias());
        // Trinnet nævner del-opskriften, så kogetilstanden (trin 6i) kan sætte dens trin ind efter det
        assertEquals(List.of(0), component.stepIndexes());
        assertEquals(1, result.unknownCount());
    }
}
