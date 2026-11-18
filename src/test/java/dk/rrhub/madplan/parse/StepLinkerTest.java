package dk.rrhub.madplan.parse;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regel 11 i docs/plan-v1.md: automatisk kobling af ingredienser til trin. Retten er opdigtet, men har samme
 * struktur som planens eksempel: tre grupper, et navn (soya) i alle tre grupper, et trin der nævner en gruppe,
 * trin der nævner enkelte ingredienser med bøjninger og en ingrediens, der ikke nævnes nogen steder.
 */
class StepLinkerTest {

    private static final CatalogItemMatcher CATALOG = new CatalogItemMatcher(List.of(
            entry("Kyllingelår", 1),
            entry("Sojasauce", 2),
            entry("Honning", 3),
            entry("Hvidløg", 4),
            entry("Ingefær", 5),
            new CatalogItemMatcher.Entry("Vand", 6, "Vand", true),
            entry("Agurk", 7),
            entry("Riseddike", 8),
            entry("Sukker", 9),
            entry("Mayonnaise", 10),
            entry("Sriracha", 11),
            entry("Forårsløg", 12),
            entry("Andelår", 13),
            entry("Brun farin", 14),
            entry("Gochujang", 15),
            new CatalogItemMatcher.Entry("soya", 2, "Sojasauce", false),
            new CatalogItemMatcher.Entry("mayo", 10, "Mayonnaise", false)));

    private static final IngredientParser INGREDIENTS = new IngredientParser(CATALOG);
    private static final StepParser STEPS = new StepParser();

    /** Trinene for én ingrediens: l() er intet trin, l(0, 2) første og tredje trin. */
    private static List<Integer> l(Integer... steps) {
        return List.of(steps);
    }

    private static CatalogItemMatcher.Entry entry(String name, int id) {
        return new CatalogItemMatcher.Entry(name, id, name, false);
    }

    /** Opdigtet ret: glaseret kylling med agurkesalat og sriracha-mayo. */
    private static final String DISH_INGREDIENTS = """
            Kogte ris
            2 stængler forårsløg

            Glaseret kylling:
            3-4 kyllingelår
            1 dl soya
            2 spsk honning
            3 fed hvidløg + 2 skiver ingefær
            Vand til at dække kødet

            Agurkesalat:
            1 agurk
            1 spsk soya
            1 spsk riseddike
            1 tsk sukker

            Sriracha-mayo:
            150 g mayo
            1 spsk sriracha
            1 tsk soya
            1 tsk limesaft
            """;

    private static final String DISH_STEPS = """
            1. Kom kyllingelårene samt øvrige ingredienser til glaseret kylling i en gryde, og lad det
            simre i 1,5 time.
            2. Bland mayo med sriracha og soya.
            3. Skær agurken i tynde skiver, og vend den med riseddike, sukker og soya.
            4. Bag kyllingen ved 350°F i 20 minutter.
            5. Server med risen og forårsløgene.

            Tip: Saucen kan laves dagen før.
            #aftensmad #nemt
            """;

    @Nested
    class OpdigtetRet {

        private final List<ParsedIngredient> ingredients = INGREDIENTS.parse(DISH_INGREDIENTS);
        private final ParsedSteps steps = STEPS.parse(DISH_STEPS);
        private final List<List<Integer>> links = StepLinker.link(ingredients, steps.steps());

        private List<Integer> stepOf(int index, String expectedName) {
            assertEquals(expectedName, ingredients.get(index).name(), "ingrediens " + index);
            return links.get(index);
        }

        @Test
        void trinOgTipsErDeltRigtigt() {
            assertEquals(List.of(
                    "Kom kyllingelårene samt øvrige ingredienser til glaseret kylling i en gryde, og lad det simre i 1,5 time.",
                    "Bland mayo med sriracha og soya.",
                    "Skær agurken i tynde skiver, og vend den med riseddike, sukker og soya.",
                    "Bag kyllingen ved 175 °C i 20 minutter.",
                    "Server med risen og forårsløgene."), steps.steps());
            assertEquals("Saucen kan laves dagen før.", steps.notes());
            assertEquals(16, ingredients.size());
            assertEquals(16, links.size());
        }

        @Test
        void trinDerNævnerGruppenFårHeleGruppen() {
            assertEquals(l(0), stepOf(2, "kyllingelår"));
            assertEquals(l(0), stepOf(3, "soya"));
            assertEquals(l(0), stepOf(4, "honning"));
            assertEquals(l(0), stepOf(5, "hvidløg"));
            assertEquals(l(0), stepOf(6, "ingefær"));
            assertEquals(l(0), stepOf(7, "Vand")); // basisvare kobles som alle andre
        }

        @Test
        void trinDerNævnerEnkelteIngredienserIEnGruppe() {
            assertEquals(l(1), stepOf(12, "mayo"));
            assertEquals(l(1), stepOf(13, "sriracha"));
            assertEquals(l(1), stepOf(14, "soya"));
        }

        @Test
        void sojaVælgesIGruppenMedFlestAndreTræf() {
            // Trin 1 nævner soya, mens både agurkesalatens og mayoens soya er ledige. Mayoen har flest andre træf.
            assertEquals(l(1), stepOf(14, "soya"));
            assertEquals(l(2), stepOf(9, "soya"));
        }

        @Test
        void bøjningerKobles() {
            assertEquals(l(2), stepOf(8, "agurk"));        // agurken
            assertEquals(l(2), stepOf(10, "riseddike"));
            assertEquals(l(2), stepOf(11, "sukker"));
            assertEquals(l(4), stepOf(0, "Kogte ris"));    // risen, ikke riseddike i trin 3
            assertEquals(l(4), stepOf(1, "forårsløg"));    // forårsløgene
        }

        @Test
        void ingrediensDerIkkeNævnesFårIntetTrin() {
            // Gruppens længste ord "sriracha" er også en ingrediens, så gruppen kobles ikke samlet
            assertEquals(l(), stepOf(15, "limesaft"));
        }
    }

    // ---------- Planens testrækker ----------

    @Nested
    class PlanensEksempler {

        private final List<ParsedIngredient> ingredients = INGREDIENTS.parse("""
                Pulled and:
                3-4 andelår
                1 dl soya
                2 spsk brun farin
                Gochujang-mayo:
                150 g mayo
                1 spsk gochujang
                1 tsk soya
                """);

        @Test
        void blandMayoMedGochujangOgSoya() {
            List<List<Integer>> links = StepLinker.link(ingredients, List.of("Bland mayo med gochujang og soya."));
            assertEquals(List.of(l(), l(), l(), l(0), l(0), l(0)), links);
        }

        @Test
        void trinDerNævnerPulledAndFårHeleGruppen() {
            List<List<Integer>> links = StepLinker.link(ingredients,
                    List.of("Kom andelår samt øvrige ingredienser til pulled and i en gryde …"));
            assertEquals(List.of(l(0), l(0), l(0), l(), l(), l()), links);
        }

        @Test
        void hverIngrediensKoblesTilHvertTrinDerNævnerDen() {
            List<List<Integer>> links = StepLinker.link(ingredients, List.of(
                    "Kom andelår samt øvrige ingredienser til pulled and i en gryde …",
                    "Bland mayo med gochujang og soya.",
                    "Pynt med mere soya og mayo."));
            // Trin 3 nævner mayo og soya igen. Begge soya er brugt, så den i gruppen med flest andre træf (mayo) vinder
            assertEquals(List.of(l(0), l(0), l(0), l(1, 2), l(1), l(1, 2)), links);
        }
    }

    // ---------- Enkelte regler ----------

    @Test
    void gruppensLængsteOrdMedBøjning() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("Agurkesalat:\n1 agurk\n1 spsk riseddike\n1 tsk sukker");
        List<List<Integer>> links = StepLinker.link(ingredients, List.of("Bland agurkesalaten og lad den trække."));
        assertEquals(List.of(l(0), l(0), l(0)), links);
    }

    @Test
    void gruppensNavnSkalStåSomHeleOrd() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("Dip:\n1 tsk sukker\n2 spsk mayo");
        assertEquals(List.of(l(), l()), StepLinker.link(ingredients, List.of("Brug en dipskål.")));
        assertEquals(List.of(l(0), l(0)), StepLinker.link(ingredients, List.of("Rør alle ingredienser til dip.")));
    }

    @Test
    void gruppenavnSomAlmindeligtOrdKoblerIkkeGruppen() {
        // "en wok" er køkkengrej, ikke gruppen; kun de nævnte ingredienser kobles
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("Wok:\n1 agurk\n1 spsk sukker\n2 fed hvidløg");
        assertEquals(List.of(l(), l(0), l()), StepLinker.link(ingredients,
                List.of("Varm sukker op i en wok.")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bland dippen.", "Rør alle til dip.", "Kom resten af dip i.", "Tilsæt øvrige dip."})
    void tydeligtGruppesignalKoblerHeleGruppen(String step) {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("Dip:\n1 tsk sukker\n2 spsk mayo");
        assertEquals(List.of(l(0), l(0)), StepLinker.link(ingredients, List.of(step)));
    }

    @Test
    void gruppenKoblesIkkeIgenNårDensIngredienserErBrugt() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("Dip:\n1 tsk sukker\n2 spsk mayo");
        assertEquals(List.of(l(0), l()), StepLinker.link(ingredients,
                List.of("Smag til med sukker.", "Server dippen.")));
    }

    @Test
    void sammeVareKoblesIkkeIgenNårGruppenHarTagetDen() {
        // Gruppen "Agurkesalat" får sit sukker; sukkeret i "Glasur" venter på sit eget trin
        List<ParsedIngredient> ingredients = INGREDIENTS.parse(
                "Glasur:\n1 tsk sukker\nAgurkesalat:\n1 agurk\n1 tsk sukker");
        assertEquals(List.of(l(1), l(0), l(0)), StepLinker.link(ingredients,
                List.of("Bland agurkesalaten med sukker.", "Rør glasuren med sukker.")));
    }

    // ---------- Samme ingrediens ved flere trin ----------

    @Test
    void ingrediensKoblesTilAlleTrinDerNævnerDen() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("1 løg\n2 dl fløde\nsalt");
        assertEquals(List.of(l(0, 1), l(1), l(1, 2)), StepLinker.link(ingredients, List.of(
                "Hak løget fint.", "Steg løget, og tilsæt fløde og salt.", "Smag til med salt.")));
    }

    @Test
    void ingrediensFraEnGruppeKoblesOgsåTilEtSenereTrinDerNævnerDen() {
        // Gruppen kobles samlet til trin 1; trin 2 nævner kun agurken og får kun den
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("Agurkesalat:\n1 agurk\n1 spsk riseddike");
        assertEquals(List.of(l(0, 1), l(0)), StepLinker.link(ingredients,
                List.of("Bland agurkesalaten.", "Pynt med skiver af agurken.")));
    }

    @Test
    void gruppenKoblesKunÉnGangSomGruppe() {
        // "server gryderetten" til sidst trækker ikke hele gruppen med igen
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("Gryderet:\n1 løg\n2 dl fløde");
        assertEquals(List.of(l(0), l(0)), StepLinker.link(ingredients,
                List.of("Kom alle ingredienser til gryderet i en gryde.", "Server gryderetten.")));
    }

    @Test
    void ubrugtSammeVareForetrækkesFørEnBrugt() {
        // Begge trin nævner sukker, og ingen gruppe har andre træf. Ved lighed vinder den ubrugte: glasurens sukker
        // er brugt i trin 1, så trin 2 får dejens
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("Glasur:\n1 tsk sukker\nDej:\n2 spsk sukker");
        assertEquals(List.of(l(0), l(1)), StepLinker.link(ingredients, List.of("Tilsæt sukker.", "Tilsæt sukker.")));
    }

    @Test
    void gruppensTræfVinderOverUbrugtVare() {
        // Trin 2 nævner soya sammen med hvidløg, så det er marinadens soya (igen), ikke saucens ubrugte. Saucen er
        // derfor stadig urørt, når trin 3 nævner den, og hele saucen kobles dér
        List<ParsedIngredient> ingredients = INGREDIENTS.parse(
                "Marinade:\n2 spsk soya\n2 fed hvidløg\nSauce:\n1 spsk soya\n1 tsk sukker");
        assertEquals(List.of(l(0, 1), l(0, 1), l(2), l(2)), StepLinker.link(ingredients, List.of(
                "Hak hvidløget og bland med soya.", "Vend kødet i soya og hvidløg.", "Rør saucen sammen.")));
    }

    @Test
    void sammeVareGårTilDenBedsteGruppeNårAlleErBrugt() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("A:\n1 dl soya\nB:\n1 dl soya\n1 agurk");
        assertEquals(List.of(l(0), l(1, 2), l(2)), StepLinker.link(ingredients,
                List.of("Tilsæt soya.", "Tilsæt soya.", "Vend agurken med soya.")));
    }

    @Test
    void aliasserFraKataloget() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("1 spsk brun farin");
        assertEquals(List.of(l()), StepLinker.link(ingredients, List.of("Smelt rørsukkeret.")));
        assertEquals(List.of(l(0)), StepLinker.link(ingredients, List.of("Smelt rørsukkeret."),
                Map.of(14, List.of("Brun farin", "rørsukker"))));
    }

    @Test
    void langtNavnMatcherIkkeEtAndetKendtNavn() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("1 spsk sukker\n1 agurk");
        assertEquals(List.of(l(1), l(0)), StepLinker.link(ingredients,
                List.of("Skær agurken og sukkerærterne.", "Drys med sukker."), Map.of(99, List.of("Sukkerærter"))));
    }

    @Test
    void madverbumKoblerKunEnIngrediensUdenMængde() {
        // "Smør en springform" bruger formens smør (uden mængde), ikke dejens 200 g. "Rasp skallen" bruger ikke rasp
        List<ParsedIngredient> ingredients = new IngredientParser(new CatalogItemMatcher(List.of(
                new CatalogItemMatcher.Entry("Smør", 1, "Smør", false),
                new CatalogItemMatcher.Entry("Rasp", 2, "Rasp", false))))
                .parse("Dej:\n200 g smør\n2 spsk rasp\nTil formen:\nSmør");
        assertEquals(List.of(l(1), l(2), l(0)), StepLinker.link(ingredients,
                List.of("Smør en springform.", "Pisk smør luftigt.", "Rasp skallen af. Drys med rasp.")));
    }

    @Test
    void varensKatalognavnKobler() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("1 dl soya");
        assertEquals(List.of(l(0)), StepLinker.link(ingredients, List.of("Hæld sojasaucen i.")));
    }

    @Test
    void løgMatcherIkkeHvidløg() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("1 løg\n3 fed hvidløg");
        List<List<Integer>> links = StepLinker.link(ingredients, List.of("Hak hvidløget.", "Steg løget."));
        assertEquals(List.of(l(1), l(0)), links);
    }

    @Test
    void sammeVareIEnGruppeKoblesÉnAdGangen() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("1 tsk sukker\n2 spsk sukker");
        List<List<Integer>> links = StepLinker.link(ingredients, List.of("Tilsæt sukker.", "Drys resten af sukkeret over."));
        assertEquals(List.of(l(0), l(1)), links);
    }

    @Test
    void vedLighedVælgesDenFørste() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("A:\n1 dl soya\nB:\n1 dl soya");
        assertEquals(List.of(l(0), l()), StepLinker.link(ingredients, List.of("Tilsæt soya.")));
    }

    @Test
    void ingrediensUdenNavnKanKunKoblesViaGruppen() {
        List<ParsedIngredient> ingredients = INGREDIENTS.parse("Marinade:\n1 cup\n1 dl soya");
        assertEquals("", ingredients.get(0).name());
        assertEquals(List.of(l(), l(0)), StepLinker.link(ingredients, List.of("Tilsæt soya.")));
        assertEquals(List.of(l(0), l(0)), StepLinker.link(ingredients, List.of("Rør marinaden sammen.")));
    }

    @Test
    void ingenTrinEllerIngenIngredienser() {
        assertEquals(List.of(l()), StepLinker.link(INGREDIENTS.parse("1 dl soya"), List.of()));
        assertTrue(StepLinker.link(List.of(), List.of("Bland.")).isEmpty());
        assertEquals(List.of(l()), StepLinker.link(INGREDIENTS.parse("1 dl soya"), List.of("", "!!!")));
    }

    @Test
    void storeMængderErHurtige() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            text.append("Gruppe ").append(i).append(":\n");
            for (int j = 0; j < 9; j++) {
                text.append("1 dl soya\n");
            }
        }
        List<ParsedIngredient> ingredients = INGREDIENTS.parse(text.toString());
        List<String> steps = new ArrayList<>();
        for (int i = 0; i < 2_000; i++) {
            steps.add("Tilsæt soya og gruppe og mere soya.");
        }
        assertTimeoutPreemptively(Duration.ofSeconds(3), () -> StepLinker.link(ingredients, steps));
    }
}
