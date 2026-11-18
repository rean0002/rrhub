package dk.rrhub.madplan.parse;

import dk.rrhub.madplan.model.Unit;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regel 12-17 i docs/plan-v1.md ("Parser"): en hel indsat tekst delt i navn, portioner, ingredienser, trin og tips.
 * De tre tekster er opdigtede, men har samme opbygning som rigtige TikTok-tekster: (A) dansk med overskrifter og
 * nummererede trin, (B) dansk uden overskrifter med trin som afsnit, (C) engelsk med grupper, "-"-punkter og hashtags.
 */
class RecipeTextSplitterTest {

    /** A: intro med emoji, navn med STORE BOGSTAVER og "– 4 personer", overskrifter, 22 ingredienser, 8 trin, tips. */
    static final String TEXT_A = """
            Gem den her til en travl hverdag 📌
            En saftig ovnret med citron, hvidløg og masser af urter.
            Ægte comfort food, som hele familien elsker 🥰

            CITRONKYLLING I FAD – 4 personer

            Du skal bruge:
            700–800 g kyllingeoverlår/bryst
            1 kg små kartofler
            2 rødløg
            1 hel hvidløg
            ½ citron
            2–3 kviste frisk timian
            2 spsk olivenolie
            1 tsk røget paprika
            1 tsk tørret oregano
            2 dl hønsebouillon
            1 dl madlavningsfløde
            1 spsk dijonsennep
            1 håndfuld parmesan
            200 g cherrytomater
            1 squash
            100 g spinat
            1 tsk honning
            1 knivspids chiliflager
            Olivenolie
            Salt og friskkværnet peber
            Frisk persille
            Flagesalt

            Sådan gør du
            1. Tænd ovnen på 200 °C varmluft.
            2. Skær kartoflerne i halve og rødløgene i både.
            3. Vend kartofler, løg og hvidløg med olie, paprika, oregano, salt og peber i et stort fad.
            4. Læg kyllingen ovenpå og pres citronen ud over.
            5. Bag i 25 minutter.
            6. Rør bouillon, fløde, sennep og honning sammen, og hæld det i fadet med tomater og squash.
            7. Bag videre i 12–15 minutter, til kyllingen er gennemstegt.
            8. Vend spinaten i, og drys med parmesan, persille og flagesalt.

            Lad den lige stå 5–10 minutter, før du serverer, så saucen sætter sig.

            Rigtig god fornøjelse – og velbekomme! 💛
            """;

    /** B: én intro-linje, "3 personer | 40 minutter" uden navn, en blok korte linjer og 6 afsnit uden numre. */
    static final String TEXT_B = """
            Den her pasta laver jeg hele efteråret 🍂

            3 personer | 40 minutter

            0,5 blomkål
            1 stort løg
            2-3 fed hvidløg
            2 spsk olivenolie
            Salt
            150 gram bacon
            300 g penne
            1-2 dl kogevand
            50 g parmesan
            Persille

            Skær blomkålen i små buketter, vend dem med olie og salt, og bag dem ved 200 grader i 25 minutter.

            Hak løget og hvidløget fint.

            Steg baconen sprød i en stor pande, og tag den op.

            Steg løg og hvidløg blødt i fedtet, og tilsæt blomkålen.

            Kog pastaen, og vend den i panden med kogevand og parmesan, til det bliver cremet.

            Server i skåle med bacon og persille på toppen.
            """;

    /** C: engelsk, navn med kolon, grupper med kolon, "-" uden mellemrum, 6 nummererede trin og hashtags til sidst. */
    static final String TEXT_C = """
            The easiest weeknight stir fry you will ever make 🔥🥢
            GARLIC BEEF STIR FRY:
            Beef Marinade:
            -½ lb thinly sliced beef
            -1 tsp soy sauce
            -1 tsp cornstarch
            -1 tbsp oil
            Sauce:
            -2 tbsps soy sauce
            -1.5 tbsps dark soy sauce
            -1 tbsp oyster sauce
            -1 tsp sugar
            -3 tbsps water
            Other Ingredients:
            -4 cloves minced garlic
            -1 onion, sliced
            -2 green onions
            -neutral oil
            1. Mix the beef with the marinade and let it rest for 15 minutes.
            2. Stir the sauce together in a small bowl.
            3. Heat neutral oil in a wok over high heat and sear the beef until browned. Set aside.
            4. Fry the garlic and onion for 1 minute.
            5. Add the beef back with the sauce and toss for 30 seconds.
            6. Top with green onions and serve with rice. Enjoy!
            #stirfry #asianfood @SomeBrand @Another Brand
            """;

    private final RecipeTextSplitter splitter = new RecipeTextSplitter();
    private final IngredientParser ingredientParser = new IngredientParser(ItemMatcher.NONE);
    private final StepParser stepParser = new StepParser();

    private static List<String> lines(String text) {
        return text.isEmpty() ? List.of() : text.lines().toList();
    }

    private static void assertNoTags(RecipeTextParts parts) {
        for (String text : new String[]{parts.ingredientsText(), parts.stepsText(), parts.notes(), parts.name()}) {
            if (text != null) {
                assertFalse(text.contains("#") || text.contains("@"), () -> "hashtag eller @-navn i »" + text + "«");
            }
        }
    }

    private static void assertNoIntro(RecipeTextParts parts) {
        for (String skipped : parts.skippedLines()) {
            assertFalse(parts.ingredientsText().contains(skipped), () -> "intro i ingredienserne: " + skipped);
            assertFalse(parts.stepsText().contains(skipped), () -> "intro i trinene: " + skipped);
        }
    }

    private static BigDecimal bd(String s) {
        return new BigDecimal(s);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, bd(expected).compareTo(actual), () -> "forventede " + expected + ", fik " + actual);
    }

    @Nested
    class TekstA {

        private final RecipeTextParts parts = splitter.split(TEXT_A);

        @Test
        void navnOgPortionerFraLinjenMedStoreBogstaver() {
            assertEquals("Citronkylling i fad", parts.name());
            assertEquals(4, parts.servings());
        }

        @Test
        void introErSprungetOver() {
            assertEquals(List.of(
                    "Gem den her til en travl hverdag 📌",
                    "En saftig ovnret med citron, hvidløg og masser af urter.",
                    "Ægte comfort food, som hele familien elsker 🥰"), parts.skippedLines());
            assertNoIntro(parts);
        }

        @Test
        void ingredienserneEfterOverskriften() {
            List<String> ingredients = lines(parts.ingredientsText());
            assertEquals(22, ingredients.size());
            assertEquals("700–800 g kyllingeoverlår/bryst", ingredients.get(0));
            assertEquals("Flagesalt", ingredients.get(21));
            assertFalse(parts.ingredientsText().contains("Du skal bruge"));
        }

        @Test
        void otteTrinUdenOverskriften() {
            List<String> steps = lines(parts.stepsText());
            assertEquals(8, steps.size());
            assertTrue(steps.get(0).startsWith("1. Tænd ovnen"));
            assertFalse(parts.stepsText().contains("Sådan gør du"));
        }

        @Test
        void tekstenEfterSidsteNummereredeTrinErTipsOgAfslutningenFjernes() {
            assertEquals("Lad den lige stå 5–10 minutter, før du serverer, så saucen sætter sig.", parts.notes());
            assertFalse(parts.stepsText().contains("Lad den"));
        }

        @Test
        void tolketAfParserne() {
            List<ParsedIngredient> ingredients = ingredientParser.parse(parts.ingredientsText());
            assertEquals(23, ingredients.size()); // "Salt og friskkværnet peber" er to
            ParsedIngredient chicken = ingredients.get(0);
            assertAmount("700", chicken.amountMin());
            assertAmount("800", chicken.amount());
            assertEquals(Unit.G, chicken.unit());
            ParsedIngredient lemon = ingredients.get(4);
            assertAmount("0.5", lemon.amount());
            assertEquals("citron", lemon.name());
            ParsedIngredient thyme = ingredients.get(5);
            assertAmount("2", thyme.amountMin());
            assertAmount("3", thyme.amount());
            assertEquals("kviste", thyme.unitLabel());
            assertEquals("frisk timian", thyme.name());
            ParsedIngredient parmesan = ingredients.get(12);
            assertEquals("håndfuld", parmesan.unitLabel());
            assertEquals("parmesan", parmesan.name());
            ParsedIngredient oil = ingredients.get(18);
            assertNull(oil.amount());
            assertEquals("Olivenolie", oil.name());

            ParsedSteps steps = stepParser.parse(parts.stepsText());
            assertEquals(8, steps.steps().size());
            assertEquals("Tænd ovnen på 200 °C varmluft.", steps.steps().get(0));
            assertEquals("Bag videre i 12–15 minutter, til kyllingen er gennemstegt.", steps.steps().get(6));
            assertNull(steps.notes());
        }
    }

    @Nested
    class TekstB {

        private final RecipeTextParts parts = splitter.split(TEXT_B);

        @Test
        void ingenNavnMenPortionerUdenTiden() {
            assertNull(parts.name());
            assertEquals(3, parts.servings());
            for (String text : new String[]{parts.ingredientsText(), parts.stepsText()}) {
                assertFalse(text.contains("40 minutter"));
                assertFalse(text.contains("|"));
            }
            assertFalse(String.join("\n", parts.skippedLines()).contains("40 minutter"));
        }

        @Test
        void introErSprungetOver() {
            assertEquals(List.of("Den her pasta laver jeg hele efteråret 🍂"), parts.skippedLines());
            assertNoIntro(parts);
        }

        @Test
        void blokkenAfKorteLinjerErIngredienserne() {
            List<String> ingredients = lines(parts.ingredientsText());
            assertEquals(10, ingredients.size());
            assertEquals("0,5 blomkål", ingredients.get(0));
            assertEquals("Persille", ingredients.get(9));
        }

        @Test
        void afsnitteneErTrinOgDetSidsteErOgsåEtTrin() {
            ParsedSteps steps = stepParser.parse(parts.stepsText());
            assertEquals(6, steps.steps().size());
            assertTrue(steps.steps().get(5).startsWith("Server i skåle"));
            assertNull(parts.notes());
        }

        @Test
        void tolketAfIngrediensparseren() {
            List<ParsedIngredient> ingredients = ingredientParser.parse(parts.ingredientsText());
            assertEquals(10, ingredients.size());
            assertAmount("0.5", ingredients.get(0).amount());
            assertEquals(Unit.STK, ingredients.get(0).unit());
            assertAmount("2", ingredients.get(2).amountMin());
            assertEquals("fed", ingredients.get(2).unitLabel());
            assertEquals(Unit.G, ingredients.get(5).unit());
            assertAmount("150", ingredients.get(5).amount());
            assertAmount("1", ingredients.get(7).amountMin());
            assertEquals(Unit.DL, ingredients.get(7).unit());
            assertNull(ingredients.get(4).amount()); // Salt
        }
    }

    @Nested
    class TekstC {

        private final RecipeTextParts parts = splitter.split(TEXT_C);

        @Test
        void navnetMedKolonIStoreBogstaverBliverAlmindeligSkrift() {
            assertEquals("Garlic beef stir fry", parts.name());
            assertNull(parts.servings());
            assertEquals(List.of("The easiest weeknight stir fry you will ever make 🔥🥢"), parts.skippedLines());
        }

        @Test
        void grupperneBeholdesOgDenGeneriskeGruppeStårØverstUdenOverskrift() {
            assertEquals("""
                    4 cloves minced garlic
                    1 onion, sliced
                    2 green onions
                    neutral oil

                    Beef Marinade:
                    ½ lb thinly sliced beef
                    1 tsp soy sauce
                    1 tsp cornstarch
                    1 tbsp oil

                    Sauce:
                    2 tbsps soy sauce
                    1.5 tbsps dark soy sauce
                    1 tbsp oyster sauce
                    1 tsp sugar
                    3 tbsps water""", parts.ingredientsText());
        }

        @Test
        void sekstrinOgIngenHashtags() {
            ParsedSteps steps = stepParser.parse(parts.stepsText());
            assertEquals(6, steps.steps().size());
            assertTrue(steps.steps().get(5).endsWith("Enjoy!"));
            assertNull(parts.notes());
            assertNoTags(parts);
            assertNoIntro(parts);
        }

        @Test
        void tolketAfIngrediensparseren() {
            List<ParsedIngredient> ingredients = ingredientParser.parse(parts.ingredientsText());
            assertEquals(13, ingredients.size());
            ParsedIngredient garlic = ingredients.get(0);
            assertNull(garlic.group());
            assertAmount("4", garlic.amount());
            assertEquals("fed", garlic.unitLabel());
            assertEquals("minced garlic", garlic.name());
            assertNull(ingredients.get(3).amount()); // neutral oil
            assertEquals("neutral oil", ingredients.get(3).name());

            ParsedIngredient beef = ingredients.get(4);
            assertEquals("Beef Marinade", beef.group());
            assertEquals(Unit.G, beef.unit());
            assertAmount("227", beef.amount());
            assertEquals("½ lb", beef.convertedFrom());

            ParsedIngredient soy = ingredients.get(8);
            assertEquals("Sauce", soy.group());
            assertAmount("2", soy.amount());
            assertEquals(Unit.SPSK, soy.unit());
            ParsedIngredient darkSoy = ingredients.get(9);
            assertAmount("1.5", darkSoy.amount());
            assertEquals(Unit.SPSK, darkSoy.unit());
            assertEquals("dark soy sauce", darkSoy.name());
        }
    }

    @Nested
    class Portioner {

        @ParameterizedTest
        @CsvSource(delimiter = ';', value = {
                "Linsedal | 4 personer; 4",
                "LINSEDAL – 6 pers.; 6",
                "Linsedal til 2 personer; 2",
                "Serves 4; 4",
                "Servings: 5; 5",
                "8 servings; 8",
                "Linsedal (4 portioner); 4",
                "3 personer | 40 minutter; 3",
                "Linsedal; ",
                "99 personer; ",
        })
        void findesILinjen(String line, Integer expected) {
            assertEquals(expected, RecipeTextSplitter.servingsIn(line));
        }

        @ParameterizedTest
        @CsvSource(delimiter = ';', value = {
                "RETNAVN – 4 personer; RETNAVN",
                "DISH NAME:; DISH NAME",
                "Linsedal | 4 personer | 40 minutter; Linsedal",
                "3 personer | 40 minutter; ''",
                "🍝 PASTA MED SVAMPE 🍄; PASTA MED SVAMPE",
                "Gryde (4 personer); Gryde",
        })
        void navnetUdenPortionerOgTid(String line, String expected) {
            assertEquals(expected, RecipeTextSplitter.nameRest(line));
        }

        @Test
        void navnMedAlmindeligSkriftOgPortionerBeholderSkriften() {
            RecipeTextParts parts = splitter.split("Linsedal med kokos | 4 personer\nIngredienser:\n2 dl linser\n1 løg");
            assertEquals("Linsedal med kokos", parts.name());
            assertEquals(4, parts.servings());
        }

        @Test
        void vælgSelvGruppenBeholderMærket() {
            // Trin 7d: "(vælg)" står stadig i overskriften, så IngredientParser kan se det
            RecipeTextParts parts = splitter.split("""
                    Testpizza | 4 personer
                    Ingredienser:
                    Dej:
                    400 g hvedemel
                    1 tsk salt

                    Fyld (vælg):
                    500 g skinke
                    250 g champignon

                    1. Rul dejen ud.
                    2. Kom fyldet på.""");
            assertEquals("Dej:\n400 g hvedemel\n1 tsk salt\n\nFyld (vælg):\n500 g skinke\n250 g champignon",
                    parts.ingredientsText());
        }

        @Test
        void portionerIOverskriften() {
            RecipeTextParts parts = splitter.split("Ingredienser (4 personer):\n2 dl linser\n1 løg\n\n1. Kog linserne.\n2. Hak løget.");
            assertEquals(4, parts.servings());
            assertEquals("2 dl linser\n1 løg", parts.ingredientsText());
            assertNull(parts.name());
        }

        @Test
        void engelskeServes() {
            RecipeTextParts parts = splitter.split("SHEET PAN GNOCCHI\nServes 2\n\nIngredients\n1 lb gnocchi\n1 cup tomatoes");
            assertEquals("Sheet pan gnocchi", parts.name());
            assertEquals(2, parts.servings());
        }
    }

    @Nested
    class Navn {

        @ParameterizedTest
        @CsvSource({
                "LINSEGRYDE MED KOKOS, Linsegryde med kokos",
                "ØKOLOGISK ÆBLEKAGE, Økologisk æblekage",
                "🍝 PASTA, 🍝 Pasta",
        })
        void storeBogstaverBliverAlmindeligSkrift(String caps, String expected) {
            assertEquals(expected, RecipeTextSplitter.sentenceCase(caps));
        }

        @Test
        void enIntroMedAlmindeligSkriftErIkkeEtNavn() {
            RecipeTextParts parts = splitter.split("Så nemt kan det være 😍\nDu skal bruge:\n2 æg\n1 dl mælk");
            assertNull(parts.name());
            assertEquals(List.of("Så nemt kan det være 😍"), parts.skippedLines());
        }

        @Test
        void kunDenSidsteLinjeFørIngredienserneKanVæreNavnet() {
            RecipeTextParts parts = splitter.split("GEM DEN HER!\nEn nem ret til hverdag.\n\nDu skal bruge:\n2 æg\n1 dl mælk");
            assertNull(parts.name());
            assertEquals(2, parts.skippedLines().size());
        }
    }

    @Nested
    class Ingredienser {

        @Test
        void punkttegnFjernes() {
            RecipeTextParts parts = splitter.split("Ingredienser:\n• 2 dl fløde\n- 1 løg\n* 3 fed hvidløg\n–½ citron");
            assertEquals("2 dl fløde\n1 løg\n3 fed hvidløg\n½ citron", parts.ingredientsText());
        }

        @Test
        void enEnkeltLinjeMedEtTalErIkkeEnBlok() {
            RecipeTextParts parts = splitter.split("10 minutter og så er den klar 😍\nSkær løget.\nSteg det.");
            assertEquals("", parts.ingredientsText());
        }

        @Test
        void blokkenFortsætterOverTommeLinjerTilEnNyGruppe() {
            RecipeTextParts parts = splitter.split(
                    "2 dl ris\n1 løg\n\nDressing:\n1 dl yoghurt\n1 fed hvidløg\n\nKog risene, og hak løget.");
            assertEquals("2 dl ris\n1 løg\n\nDressing:\n1 dl yoghurt\n1 fed hvidløg", parts.ingredientsText());
            assertEquals("Kog risene, og hak løget.", parts.stepsText());
        }

        @Test
        void enGeneriskGruppeAleneGiverIngenGruppe() {
            RecipeTextParts parts = splitter.split("Ingredienser:\nAndet:\n2 æg\nSalt\n\nSådan gør du:\nPisk æggene.");
            assertEquals("2 æg\nSalt", parts.ingredientsText());
        }

        @Test
        void overskriftsmodeSlutterVedEnHelSætningUdenOverskriftForTrinene() {
            RecipeTextParts parts = splitter.split(
                    "Du skal bruge:\n2 æg\nSalt og peber\n\nPisk æggene sammen med salt og peber i en skål.");
            assertEquals("2 æg\nSalt og peber", parts.ingredientsText());
            assertEquals("Pisk æggene sammen med salt og peber i en skål.", parts.stepsText());
        }
    }

    @Nested
    class TrinOgTips {

        @Test
        void tipsOverskriftIAfsnitsmode() {
            RecipeTextParts parts = splitter.split(
                    "2 æg\n1 dl mælk\n\nPisk det sammen.\n\nSteg pandekagerne.\n\nTips:\nKan fryses.\nServer med syltetøj.");
            assertEquals("Pisk det sammen.\n\nSteg pandekagerne.", parts.stepsText());
            assertEquals("Kan fryses.\nServer med syltetøj.", parts.notes());
        }

        @Test
        void enLinjeLigeUnderSidsteTrinDerFortsætterSætningenHørerTilTrinnet() {
            RecipeTextParts parts = splitter.split(
                    "2 æg\n1 dl mælk\n\n1. Pisk æg og mælk.\n2. Steg i en pande i\nca. 2 minutter på hver side.\nVelbekomme!");
            List<String> steps = stepParser.parse(parts.stepsText()).steps();
            assertEquals(2, steps.size());
            assertEquals("Steg i en pande i ca. 2 minutter på hver side.", steps.get(1));
            assertNull(parts.notes()); // "Velbekomme!" er hverken trin eller tip
        }

        @Test
        void tipOrdetFjernesFraTips() {
            RecipeTextParts parts = splitter.split("2 æg\n1 dl mælk\n\n1. Pisk.\n2. Steg.\n\nTip: Brug en slip-let-pande.");
            assertEquals("Brug en slip-let-pande.", parts.notes());
        }

        @Test
        void hashtagsSidstILinjenFjernes() {
            RecipeTextParts parts = splitter.split("2 æg\n1 dl mælk\n\n1. Pisk.\n2. Steg. Velbekomme! #pandekager @nogen");
            assertTrue(parts.stepsText().endsWith("2. Steg. Velbekomme!"));
            assertNoTags(parts);
        }

        @Test
        void udenIngredienserErAltEfterTrinoverskriftenTrin() {
            RecipeTextParts parts = splitter.split("Hej 👋\nFremgangsmåde:\nSkær løget.\nSteg det.");
            assertEquals("", parts.ingredientsText());
            assertEquals("Skær løget.\nSteg det.", parts.stepsText());
            assertEquals(List.of("Hej 👋"), parts.skippedLines());
        }
    }

    @Nested
    class Kanttilfælde {

        @Test
        void tomTekst() {
            RecipeTextParts parts = splitter.split("  \n\n ");
            assertNull(parts.name());
            assertEquals("", parts.ingredientsText());
            assertEquals("", parts.stepsText());
            assertTrue(parts.skippedLines().isEmpty());
            assertEquals("", splitter.split(null).ingredientsText());
        }

        @Test
        void kunHashtags() {
            RecipeTextParts parts = splitter.split("#mad #nemt\n@brand");
            assertEquals("", parts.stepsText());
        }

        @Test
        void forLangTekstAfvises() {
            assertThrows(IllegalArgumentException.class, () -> splitter.split("x".repeat(20_001)));
        }

        @Test
        void mærkeligtInputKasterIkkeOgErHurtigt() {
            String noise = ("1 " + "-".repeat(50) + " ½½½ #a @b :: 4 personer | | 40 min\n"
                    + "AAAA:\n\n" + "9".repeat(60) + " personer\n").repeat(150);
            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> splitter.split(noise.substring(0, 20_000)));
            for (String s : new String[]{"-", "•", "1.", ":", "|", "#", "@", "– 4 personer", "4 personer", "½", "\n-\n"}) {
                splitter.split(s);
            }
        }
    }

    /** Rettelser efter review og QA af trin 6g (punkt A1-A10). Opdigtede tekster. */
    @Nested
    class Rettelser {

        @Test
        void a1KorteTrinEfterEnTomLinjeErIkkeIngredienser() {
            RecipeTextParts parts = splitter.split("Ingredienser:\n2 æg\n1 dl mælk\n\nPisk æg og mælk sammen.\nSteg pandekagerne.");
            assertEquals("2 æg\n1 dl mælk", parts.ingredientsText());
            assertEquals(2, stepParser.parse(parts.stepsText()).steps().size());
        }

        @Test
        void a1TrinBrudtOverToLinjerUdenTomLinje() {
            RecipeTextParts parts = splitter.split("Ingredienser:\n2 æg\nSalt\nPisk æggene med\nlidt salt.\nSteg dem.");
            assertEquals("2 æg\nSalt", parts.ingredientsText());
            assertEquals(List.of("Pisk æggene med lidt salt.", "Steg dem."), stepParser.parse(parts.stepsText()).steps());
        }

        @Test
        void a1EfterEnTomLinjeFortsætterIngredienserneMedMængdeEllerGruppe() {
            RecipeTextParts parts = splitter.split("Ingredienser:\n2 æg\n\n1 dl mælk\n\nTopping:\nSukker\n\nPisk det sammen.");
            assertEquals("2 æg\n1 dl mælk\n\nTopping:\nSukker", parts.ingredientsText());
            assertEquals("Pisk det sammen.", parts.stepsText());
        }

        @Test
        void a2EtAfsnitDerStarterMedEnMængdeErEtTrin() {
            RecipeTextParts parts = splitter.split("200 g smør\n100 g sukker\n\n200 g smør smeltes i en gryde.\n\nRør sukkeret i.");
            assertEquals("200 g smør\n100 g sukker", parts.ingredientsText());
            assertEquals(2, stepParser.parse(parts.stepsText()).steps().size());
        }

        @Test
        void a3IntroDerStarterMedEnTidErIkkeIngredienser() {
            RecipeTextParts parts = splitter.split("30 min aftensmad til hele familien\nNemt og billigt\n\n2 løg\n1 dåse tomater\n\nSteg løgene.");
            assertEquals("2 løg\n1 dåse tomater", parts.ingredientsText());
            assertEquals(List.of("30 min aftensmad til hele familien", "Nemt og billigt"), parts.skippedLines());
            assertFalse(RecipeTextSplitter.isStrong("30 min aftensmad til hele familien"));
        }

        @Test
        void a4NummereretLinjeMedMængdeOgSætningErEtTrin() {
            assertTrue(RecipeTextSplitter.isNumberedStep("1. 2 æg piskes med mælk."));
            assertFalse(RecipeTextSplitter.isNumberedStep("1. 2 æg"));
            RecipeTextParts parts = splitter.split("Du skal bruge:\n2 æg\n1 dl mælk\n1. 2 æg piskes med mælk.\n2. Steg dem.");
            assertEquals("2 æg\n1 dl mælk", parts.ingredientsText());
            assertEquals(List.of("2 æg piskes med mælk.", "Steg dem."), stepParser.parse(parts.stepsText()).steps());
        }

        @Test
        void a5GruppeMedStoreBogstaverOverDenFørsteIngrediensNårDerErFlereGrupper() {
            RecipeTextParts parts = splitter.split("MARINADE:\n-2 tbsp soy sauce\n-1 tsp sugar\nSAUCE:\n-1 tbsp oyster sauce\n\n1. Mix.\n2. Cook.");
            assertNull(parts.name());
            assertEquals("MARINADE:\n2 tbsp soy sauce\n1 tsp sugar\n\nSAUCE:\n1 tbsp oyster sauce", parts.ingredientsText());
            // Navnet med kolon over en gruppe er stadig navnet (som tekst C)
            assertEquals("Garlic beef stir fry", splitter.split(TEXT_C).name());
        }

        @Test
        void a6NavnOgPortionerKunMedSkilletegnOgUdenTidsetiket() {
            RecipeTextParts english = splitter.split("Lemon pasta\nServes 2 | Prep time: 10 mins\n\nIngredients:\n200g spaghetti\n1 lemon");
            assertEquals("Lemon pasta", english.name());
            assertEquals(2, english.servings());
            assertEquals(List.of(), english.skippedLines());

            RecipeTextParts sentence = splitter.split("Opskriften er til 4 personer.\n\nIngredienser:\n4 kyllingelår\n2 dl ris");
            assertNull(sentence.name());
            assertEquals(4, sentence.servings());
            assertTrue(RecipeTextSplitter.servingsSeparated("Linsedal – 4 personer"));
            assertTrue(RecipeTextSplitter.servingsSeparated("Gryde (4 personer)"));
            assertFalse(RecipeTextSplitter.servingsSeparated("Linsedal til 4 personer"));
            assertEquals("", RecipeTextSplitter.nameRest("Tid: 30 min | 4 pers."));
        }

        @Test
        void a7OpfordringMedStoreBogstaverErIkkeEtNavn() {
            RecipeTextParts parts = splitter.split("Lækker pasta på 15 minutter\nGEM DEN TIL SENERE 🔥\n\n200 g pasta\n1 dl fløde\n\nKog pastaen.");
            assertNull(parts.name());
            assertTrue(RecipeTextSplitter.isCallToAction("FØLG FOR FLERE OPSKRIFTER"));
            assertTrue(RecipeTextSplitter.isCallToAction("SÅ LÆKKERT!"));
            assertFalse(RecipeTextSplitter.isCallToAction("LINSEGRYDE MED KOKOS"));
        }

        @Test
        void a8NavnIAlmindeligSkriftLigeOverIngrediensoverskriften() {
            RecipeTextParts parts = splitter.split("Den nemmeste aftensmad i ugen 🙌\n\nCremet linsegryde med kokos\n\nIngredienser:\n2 dl røde linser\n1 løg");
            assertEquals("Cremet linsegryde med kokos", parts.name());
            assertEquals(List.of("Den nemmeste aftensmad i ugen 🙌"), parts.skippedLines());
            // En sætning eller en enkelt linje uden overskrift er ikke et navn
            assertNull(splitter.split("Det her er så godt.\nIngredienser:\n2 æg\n1 dl mælk").name());
            assertNull(splitter.split("Cremet linsegryde\n2 dl linser\n1 løg").name());
        }

        @Test
        void a9AfslutningFjernesOgEtKortTrinLigeUnderErEtTrin() {
            RecipeTextParts parts = splitter.split("Ingredienser:\n4 kyllingelår\n2 dl ris\n\n1. Steg kyllingelårene.\n2. Kog risene.\nServer straks.\n\nVelbekomme! 😋");
            assertEquals(List.of("Steg kyllingelårene.", "Kog risene.", "Server straks."),
                    stepParser.parse(parts.stepsText()).steps());
            assertNull(parts.notes());
            assertTrue(RecipeTextSplitter.isClosing("Enjoy!"));
            assertTrue(RecipeTextSplitter.isClosing("God fornøjelse 💛"));
            assertFalse(RecipeTextSplitter.isClosing("Nyd den med ris"));
            assertFalse(RecipeTextSplitter.isClosing("Og så er det bare at spise"));
        }

        @Test
        void a9AfslutningSomSidsteAfsnitIAfsnitsmode() {
            RecipeTextParts parts = splitter.split("2 æg\n1 dl mælk\n\nPisk det sammen.\n\nSteg pandekager.\n\nVelbekomme!");
            assertEquals("Pisk det sammen.\n\nSteg pandekager.", parts.stepsText());
        }

        @Test
        void a9EmojiForanTipOgEmojiPunkterFjernes() {
            RecipeTextParts parts = splitter.split("SOMMERSALAT – 2 personer\n✔️ 1 agurk\n🔸 1 håndfuld mynte\n▪️ 2 spsk olivenolie\n"
                    + "Skær agurken i tern.\nVend det hele sammen.\n\n💡 Tip: Brug kold olie.");
            assertEquals("1 agurk\n1 håndfuld mynte\n2 spsk olivenolie", parts.ingredientsText());
            // Trin som afsnit: tippet står i fremgangsmåden uden emoji, og StepParser flytter det til noterne
            assertEquals("Brug kold olie.", stepParser.parse(parts.stepsText()).notes());
            assertEquals(2, stepParser.parse(parts.stepsText()).steps().size());
            RecipeTextParts notes = splitter.split("Ingredients:\n1 egg\n2 tbsp milk\n\n1. Whisk.\n2. Fry.\n\n📝 Notes: Serve warm.");
            assertEquals("Serve warm.", notes.notes());
        }

        @Test
        void a10NavnetAfkortesVedEtOrdskifte() {
            String longName = "KYLLINGEFRIKASSÉMEDASPARGESOGRØDVIN ".repeat(6).strip(); // 6 ord, 215 tegn
            RecipeTextParts parts = splitter.split(longName + "\nDu skal bruge:\n2 æg\n1 dl mælk");
            assertTrue(parts.name().length() <= 150, parts.name());
            assertTrue(parts.name().endsWith("rødvin"), parts.name());
            assertEquals("Ret", RecipeTextSplitter.capName("Ret"));
        }
    }
}
