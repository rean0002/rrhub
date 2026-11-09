package dk.rrhub.madplan.parse;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Flere opbygninger, som ses på TikTok, ud over de tre i {@link RecipeTextSplitterTest} (regel 12-17). Alle tekster er
 * opdigtede. Teksterne deles og tolkes derefter af parserne, som formularen gør.
 */
class RecipeTextSplitterVariantsTest {

    private final RecipeTextSplitter splitter = new RecipeTextSplitter();
    private final IngredientParser ingredientParser = new IngredientParser(ItemMatcher.NONE);
    private final StepParser stepParser = new StepParser();

    @Test
    void emojiOverskrifterMedStoreBogstaverPrikPunkterOgKeycapTrin() {
        RecipeTextParts parts = splitter.split("""
                Sprøde ovnkartofler til hele familien! 🥔
                ⏱️ 45 min | 👥 4 pers.

                🛒 INGREDIENSER
                • 1 kg kartofler
                • 3 spsk olivenolie
                • Flagesalt

                👩‍🍳 FREMGANGSMÅDE
                1️⃣ Tænd ovnen på 220 grader.
                2️⃣ Skær kartoflerne i både.
                3️⃣ Bag dem i 35 minutter.
                #ovnkartofler @Kartoffelfirma
                """);
        assertNull(parts.name());
        assertEquals(4, parts.servings());
        assertEquals("1 kg kartofler\n3 spsk olivenolie\nFlagesalt", parts.ingredientsText());
        assertEquals(List.of("Sprøde ovnkartofler til hele familien! 🥔"), parts.skippedLines());
        assertEquals(3, stepParser.parse(parts.stepsText()).steps().size());
        assertNull(parts.notes());
    }

    @Test
    void trinMedTrinOrdOgKolon() {
        RecipeTextParts parts = splitter.split("""
                BAGTE GULERØDDER (2 personer)

                Du skal bruge:
                - 500 g gulerødder
                - 1 kvist rosmarin

                Fremgangsmåde:
                Trin 1: Skræl gulerødderne.
                Trin 2: Bag dem ved 200 grader.
                """);
        assertEquals("Bagte gulerødder", parts.name());
        assertEquals(2, parts.servings());
        assertEquals("500 g gulerødder\n1 kvist rosmarin", parts.ingredientsText());
        assertEquals(List.of("Skræl gulerødderne.", "Bag dem ved 200 grader."),
                stepParser.parse(parts.stepsText()).steps());
        assertEquals("kvist", ingredientParser.parse(parts.ingredientsText()).get(1).unitLabel());
    }

    @Test
    void engelskMedIngredientsInstructionsOgStjernePunkter() {
        RecipeTextParts parts = splitter.split("""
                Weeknight pasta 🍋

                Ingredients:
                * 200g spaghetti
                * 2 tbsps butter
                * 3 cloves garlic, minced

                Instructions:
                1. Cook the spaghetti.
                2. Melt the butter and fry the garlic.
                """);
        assertEquals("200g spaghetti\n2 tbsps butter\n3 cloves garlic, minced", parts.ingredientsText());
        List<ParsedIngredient> ingredients = ingredientParser.parse(parts.ingredientsText());
        assertEquals(3, ingredients.size());
        assertEquals("fed", ingredients.get(2).unitLabel());
        assertEquals("garlic", ingredients.get(2).name());
        assertEquals(2, stepParser.parse(parts.stepsText()).steps().size());
    }

    @Test
    void portionerIIngrediensoverskriftenOgTipsOverskriftMedStoreBogstaver() {
        RecipeTextParts parts = splitter.split("""
                Ingredienser til 6 personer:
                800 g hakket oksekød
                2 løg

                Sådan gør du:
                1. Brun kødet.
                2. Tilsæt løg.

                TIPS:
                Kan fryses.
                """);
        assertEquals(6, parts.servings());
        assertEquals("800 g hakket oksekød\n2 løg", parts.ingredientsText());
        assertEquals("Kan fryses.", parts.notes());
    }

    @Test
    void trinOrdAleneOgGrupperUdenIngrediensoverskrift() {
        RecipeTextParts parts = splitter.split("""
                FISKEFRIKADELLER

                Til farsen:
                400 g torsk
                1 æg

                Til servering:
                Rugbrød

                Step 1
                Blend fisken med æg.
                Step 2
                Form frikadeller og steg dem.
                """);
        assertEquals("Fiskefrikadeller", parts.name());
        assertEquals("Til farsen:\n400 g torsk\n1 æg\n\nTil servering:\nRugbrød", parts.ingredientsText());
        assertEquals(List.of("Blend fisken med æg.", "Form frikadeller og steg dem."),
                stepParser.parse(parts.stepsText()).steps());
    }

    @Test
    void introMedTalErIkkeIngredienser() {
        RecipeTextParts parts = splitter.split("""
                Kun 3 ingredienser og 10 minutter!
                100 % værd at prøve

                2 bananer
                2 æg
                1 dl havregryn

                Mos bananerne og pisk æggene i.
                """);
        assertEquals("2 bananer\n2 æg\n1 dl havregryn", parts.ingredientsText());
        assertEquals(2, parts.skippedLines().size());
    }

    @Test
    void windowsLinjeskiftHårdeMellemrumOgUsynligeTegn() {
        RecipeTextParts parts = splitter.split(
                "PASTA MED SPINAT\r\n\r\nDu skal bruge:\r\n200 g pasta\r\n100 g spinat\r\n\r\n1. Kog pasta.\r\n2. Vend spinat i.\r\n");
        assertEquals("Pasta med spinat", parts.name());
        assertEquals("200 g pasta\n100 g spinat", parts.ingredientsText());
        assertEquals(2, stepParser.parse(parts.stepsText()).steps().size());
    }

    @Test
    void enTaglinjeMedEtNavnPåFlereOrdFjernesHelt() {
        RecipeTextParts parts = splitter.split("""
                TESTRET:
                -1 tsp salt
                -2 eggs

                1. Mix it.
                2. Serve it.

                #food #easy @Brand @Firma Land @Andet
                """);
        assertNull(parts.notes());
        assertFalse(parts.stepsText().contains("Land"));
        assertTrue(parts.stepsText().endsWith("2. Serve it."));
    }
}
