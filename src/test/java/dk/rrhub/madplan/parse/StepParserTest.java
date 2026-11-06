package dk.rrhub.madplan.parse;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regel 8-10 i docs/plan-v1.md ("Parser"). Alle tekster er opdigtede. */
class StepParserTest {

    private final StepParser parser = new StepParser();

    private List<String> steps(String text) {
        return parser.parse(text).steps();
    }

    // ---------- Regel 8: ét trin pr. linje og nummerering ----------

    @Nested
    class Nummerering {

        @ParameterizedTest
        @ValueSource(strings = {
                "1. Bland det hele.", "1.Bland det hele.", "1) Bland det hele.", "1)Bland det hele.",
                "1: Bland det hele.", "1/ Bland det hele.", "1 - Bland det hele.", "1- Bland det hele.", "1 – Bland det hele.",
                "Trin 1: Bland det hele.", "trin 1: Bland det hele.", "TRIN 1. Bland det hele.",
                "Trin 1 - Bland det hele.", "Trin 1 Bland det hele.", "Step 1: Bland det hele.",
                "12. Bland det hele.", "• Bland det hele.", "- Bland det hele.", "* Bland det hele.",
                "👉 Bland det hele.", "✅ 1. Bland det hele.", "1️⃣ Bland det hele.", "🔥🔥 Bland det hele."})
        void nummereringOgPunkttegnFjernes(String line) {
            assertEquals(List.of("Bland det hele."), steps(line));
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "2-3 minutter er nok.", "1.5 dl mælk tilsættes.", "2 - 3 æg piskes.", "350 grader er for meget.",
                "10:30 er tiden.", "1 time i ovnen.", "Trinvis tilsættes mel.", "1/2 dl fløde tilsættes."})
        void talISætningenRøresIkke(String line) {
            assertEquals(List.of(line), steps(line));
        }

        @Test
        void trinOverskriftAleneGiverIntetTrin() {
            assertEquals(List.of("Bland det hele.", "Bag det."), steps("Trin 1\nBland det hele.\nTrin 2:\nBag det."));
        }

        @Test
        void nummereretLinjeStarterAltidEtNytTrin() {
            assertEquals(List.of("Bland mel og sukker", "tilsæt smør."), steps("1. Bland mel og sukker\n2. tilsæt smør."));
        }
    }

    @Test
    void étTrinPrLinje() {
        assertEquals(List.of("Bland mel og sukker.", "Tilsæt smør.", "Bag i 20 min."),
                steps("Bland mel og sukker.\nTilsæt smør.\nBag i 20 min."));
    }

    @Test
    void enLinjeUdenPunktumOgMedStortBogstavErEtNytTrin() {
        assertEquals(List.of("Bland mel og sukker", "Tilsæt smør"), steps("Bland mel og sukker\nTilsæt smør"));
    }

    // ---------- Regel 8: Live Text ----------

    @Nested
    class LiveText {

        @Test
        void linjeMedLilleBogstavSættesSammenMedDenForrige() {
            assertEquals(List.of("Kom kødet i en gryde og lad det simre i en time."),
                    steps("Kom kødet i en gryde og lad\ndet simre i en time."));
        }

        @Test
        void flereBrudteLinjerBliverÉtTrin() {
            assertEquals(List.of("Kom kødet i en gryde og lad det simre i en time, til det er mørt.", "Server."),
                    steps("Kom kødet i en\ngryde og lad det\nsimre i en time,\ntil det er mørt.\nServer."));
        }

        @ParameterizedTest
        @ValueSource(strings = {".", "!", "?", ":", ".)", ".\"", "!»"})
        void ikkeEfterAfsluttendeTegn(String end) {
            assertEquals(List.of("Bland det hele" + end, "derefter bages det."),
                    steps("Bland det hele" + end + "\nderefter bages det."));
        }

        @Test
        void linjeDerStarterMedEtTalSættesSammenMedDenForrige() {
            assertEquals(List.of("Forvarm ovnen til 200 grader."), steps("Forvarm ovnen til\n200 grader."));
            assertEquals(List.of("Lad det simre i ca. 20 min."), steps("Lad det simre i ca.\n20 min."));
        }

        @ParameterizedTest
        @ValueSource(strings = {"ca.", "evt.", "min.", "fx.", "f.eks.", "bl.a.", "inkl.", "kl.", "(ca."})
        void forkortelseSidstPåLinjenErIkkeSætningsslut(String abbreviation) {
            assertEquals(List.of("Kog " + abbreviation + " 5 gange"), steps("Kog " + abbreviation + "\n5 gange"));
        }

        @Test
        void nummereretLinjeEfterÅbenLinjeErStadigEtNytTrin() {
            assertEquals(List.of("Kog pastaen i ca.", "Hak løget."), steps("1. Kog pastaen i ca.\n2. Hak løget."));
            assertEquals(List.of("Kog pastaen", "Hak løget."), steps("Kog pastaen\n1. Hak løget."));
        }

        @Test
        void talEfterSætningsslutErEtNytTrin() {
            assertEquals(List.of("Kog pastaen.", "200 g ost rives."), steps("Kog pastaen.\n200 g ost rives."));
        }

        @Test
        void tomLinjeForhindrerSammensætning() {
            assertEquals(List.of("Bland det hele", "derefter bages det."), steps("Bland det hele\n\nderefter bages det."));
        }

        @Test
        void æøåSomFørsteBogstav() {
            assertEquals(List.of("Rør rundt og øg varmen."), steps("Rør rundt og\nøg varmen."));
        }
    }

    @Test
    void tekstenDelesIkkeVedPunktum() {
        assertEquals(List.of("Kog i ca. 2 min. Hæld vandet fra. Server straks."),
                steps("Kog i ca. 2 min. Hæld vandet fra. Server straks."));
    }

    @Test
    void énLangTekstUdenLinjeskiftErÉtTrin() {
        String text = "Bland mel og sukker, tilsæt smør og æg, ælt dejen godt igennem. ".repeat(20).strip();
        assertEquals(List.of(text), steps(text));
    }

    @Test
    void tommeLinjerIgnoreres() {
        assertEquals(List.of("Bland.", "Bag."), steps("\n\n  Bland.  \n\n\n\t\nBag.\n\n"));
    }

    @Test
    void mellemrumSamles() {
        assertEquals(List.of("Bland mel og sukker."), steps("Bland   mel og\tsukker."));
    }

    // ---------- Regel 9: tips og hashtags ----------

    @Nested
    class Tips {

        @ParameterizedTest
        @ValueSource(strings = {"Tip:", "Tips:", "Note:", "NB:", "tip:", "TIPS:", "nb:", "Tip :", "💡 Tip:", "- Note:"})
        void tipFlyttesTilNotes(String word) {
            ParsedSteps result = parser.parse("Bland det hele.\n" + word + " Saucen kan laves dagen før.");
            assertEquals(List.of("Bland det hele."), result.steps());
            assertEquals("Saucen kan laves dagen før.", result.notes());
        }

        @Test
        void tippetFortsætterTilTomLinje() {
            ParsedSteps result = parser.parse("""
                    Bland det hele.
                    Tips:
                    Saucen kan laves dagen før.
                    Den holder sig en uge
                    i køleskabet.

                    Server med ris.""");
            assertEquals(List.of("Bland det hele.", "Server med ris."), result.steps());
            assertEquals("Saucen kan laves dagen før.\nDen holder sig en uge i køleskabet.", result.notes());
        }

        @Test
        void nummereretLinjeAfslutterTippet() {
            ParsedSteps result = parser.parse("1. Bland.\nTip: Brug gerne rørepind.\n2. Bag.");
            assertEquals(List.of("Bland.", "Bag."), result.steps());
            assertEquals("Brug gerne rørepind.", result.notes());
        }

        @Test
        void flereTipsSamles() {
            ParsedSteps result = parser.parse("Tip: Den første.\n\nBland.\n\nNB: Den anden.");
            assertEquals(List.of("Bland."), result.steps());
            assertEquals("Den første.\nDen anden.", result.notes());
        }

        @Test
        void ordDerLignerTipErIkkeTip() {
            ParsedSteps result = parser.parse("Notér temperaturen.\nTipsy kage bages.\nNoten læses.");
            assertEquals(3, result.steps().size());
            assertNull(result.notes());
        }

        @Test
        void udenTipsErNotesNull() {
            assertNull(parser.parse("Bland.").notes());
        }

        @Test
        void hashtagLinjerFjernes() {
            ParsedSteps result = parser.parse("Bland.\n#aftensmad #nemt\n#mad\nBag.\nTip: Spis varm.\n#hverdag");
            assertEquals(List.of("Bland.", "Bag."), result.steps());
            assertEquals("Spis varm.", result.notes());
        }

        @Test
        void hashtagsSidstPåLinjenFjernes() {
            assertEquals(List.of("Velbekomme!", "Server varm."), steps("Velbekomme! #pasta #nemt\nServer varm. #mad"));
        }

        @Test
        void hashtagIEnSætningBliver() {
            assertEquals(List.of("Brug glas #2 til saucen."), steps("Brug glas #2 til saucen."));
        }
    }

    // ---------- Regel 10 i trin og noter ----------

    @Test
    void fahrenheitOmregnesITrinOgNoter() {
        ParsedSteps result = parser.parse("Bag ved 350°F i 1,5 time.\nTip: Eller 400 °F i en time.");
        assertEquals(List.of("Bag ved 175 °C i 1,5 time."), result.steps());
        assertEquals("Eller 205 °C i en time.", result.notes());
    }

    // ---------- Robusthed ----------

    @Nested
    class Robusthed {

        @ParameterizedTest
        @ValueSource(strings = {"", " ", "   \n\t\n  ", "\n\n\n", "#a #b", "Tip:", "Trin 1", "• ", "👉"})
        void tomtEllerIntetIndholdGiverIngenTrin(String text) {
            assertTrue(parser.parse(text).steps().isEmpty());
        }

        @Test
        void nullGiverIngenTrin() {
            ParsedSteps result = parser.parse(null);
            assertTrue(result.steps().isEmpty());
            assertNull(result.notes());
        }

        @Test
        void forLangtInputAfvises() {
            assertThrows(IllegalArgumentException.class, () -> parser.parse("x".repeat(StepParser.MAX_CHARS + 1)));
            assertDoesNotThrow(() -> parser.parse("x".repeat(StepParser.MAX_CHARS)));
        }

        @ParameterizedTest
        @ValueSource(strings = {"1.", "1)", ")", "Trin", "Trin :", "°F", "350", "-", "– – –", "\u0000", "\uD83D",
                "1️⃣", "#", "Tip", ":::", "...", "1-", "Trin 1 -", "F", "-350°F", "999°F", "1000°F", "(((", "\r\n\r\n"})
        void mærkeligtInputKasterIkke(String text) {
            assertDoesNotThrow(() -> parser.parse(text));
        }

        @Test
        void ingenKatastrofalBacktracking() {
            String digits = "1".repeat(9_000) + "°F";
            String degrees = "350 ".repeat(2_400) + "F";
            String ranges = "1-".repeat(4_900) + "°F";
            String lines = "a\n".repeat(4_999);
            String hashtags = "#a ".repeat(3_300);
            String mixed = "350°F (180°C) ".repeat(700);
            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
                parser.parse(digits);
                parser.parse(degrees);
                parser.parse(ranges);
                parser.parse(lines);
                parser.parse(hashtags);
                parser.parse(mixed);
            });
        }
    }
}
