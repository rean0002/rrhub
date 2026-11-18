package dk.rrhub.madplan.parse;

import dk.rrhub.madplan.model.Unit;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regel 1-7 i docs/plan-v1.md ("Parser") og testtabellen dér. Kataloget er opdigtet og ligger i hukommelsen.
 */
class IngredientParserTest {

    private static final CatalogItemMatcher CATALOG = new CatalogItemMatcher(List.of(
            entry("Andelår", 1),
            entry("Sojasauce", 2),
            entry("Brun farin", 3),
            entry("Hvidløg", 4),
            entry("Ingefær", 5),
            entry("Kanelstang", 6),
            entry("Stjerneanis", 7),
            new CatalogItemMatcher.Entry("Vand", 8, "Vand", true),
            entry("Agurk", 9),
            entry("Forårsløg", 10),
            entry("Sukker", 11),
            entry("Sesamfrø", 12),
            entry("Mayonnaise", 13),
            entry("Piskefløde", 14),
            entry("Hakkede tomater", 15),
            new CatalogItemMatcher.Entry("Salt", 16, "Salt", true),
            entry("Mel", 17),
            // aliasser
            new CatalogItemMatcher.Entry("soya", 2, "Sojasauce", false),
            new CatalogItemMatcher.Entry("mayo", 13, "Mayonnaise", false),
            new CatalogItemMatcher.Entry("fløde", 14, "Piskefløde", false)));

    private final IngredientParser parser = new IngredientParser(CATALOG);

    private static CatalogItemMatcher.Entry entry(String name, int id) {
        return new CatalogItemMatcher.Entry(name, id, name, false);
    }

    private ParsedIngredient one(String text) {
        List<ParsedIngredient> result = parser.parse(text);
        assertEquals(1, result.size(), () -> "forventede én ingrediens fra »" + text + "«, fik " + result);
        return result.get(0);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        if (expected == null) {
            assertNull(actual);
        } else {
            assertNotNull(actual, "mængde mangler");
            assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "forventede " + expected + ", fik " + actual);
        }
    }

    private static void assertParsed(ParsedIngredient p, String amountMin, String amount, Unit unit, String unitLabel,
                                     String name, String note) {
        assertAmount(amountMin, p.amountMin());
        assertAmount(amount, p.amount());
        assertEquals(unit, p.unit(), "enhed");
        assertEquals(unitLabel, p.unitLabel(), "unitLabel");
        assertEquals(name, p.name(), "navn");
        assertEquals(note, p.note(), "note");
    }

    // ---------- Testtabellen i planen ----------

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
            3-4 andelår                | 3 | 4   | STK  | -        | andelår    | -           | Andelår
            1 dl soya                  | - | 1   | DL   | -        | soya       | -           | Sojasauce
            4 spsk brun farin          | - | 4   | SPSK | -        | brun farin | -           | Brun farin
            1,5 agurk                  | - | 1.5 | STK  | -        | agurk      | -           | Agurk
            2 stængler forårsløg       | - | 2   | -    | stængler | forårsløg  | -           | Forårsløg
            1 spsk sukker eller sirup  | - | 1   | SPSK | -        | sukker     | eller sirup | Sukker
            2 spsk sesamfrø (ristede)  | - | 2   | SPSK | -        | sesamfrø   | ristede     | Sesamfrø
            150 g mayo                 | - | 150 | G    | -        | mayo       | -           | Mayonnaise
            """)
    void linjerFraTesttabellen(String input, String amountMin, String amount, Unit unit, String unitLabel,
                               String name, String note, String itemName) {
        ParsedIngredient p = one(input);
        assertParsed(p, amountMin, amount, unit, unitLabel, name, note);
        assertEquals(itemName, p.itemName());
        assertNotNull(p.itemId());
        assertEquals(input, p.rawText());
        assertNull(p.splitFrom());
        assertNull(p.convertedFrom());
    }

    @Test
    void gruppeoverskriftGiverIngenIngrediens() {
        assertTrue(parser.parse("Pulled and:").isEmpty());
        ParsedIngredient p = one("Pulled and:\n3-4 andelår");
        assertEquals("Pulled and", p.group());
    }

    @Test
    void ingenMængdeGiverUkendtVareUdenEnhed() {
        // Planens tabel skriver "kogte ris" med småt; navnet beholder bogstaverne, som de er skrevet
        ParsedIngredient p = one("Kogte ris");
        assertParsed(p, null, null, null, null, "Kogte ris", null);
        assertNull(p.itemId());
        assertNull(p.itemName());
        assertFalse(p.isStaple());
    }

    @Test
    void amerikanskeEnhederFraTesttabellen() {
        ParsedIngredient cup = one("1 cup");
        assertParsed(cup, null, "237", Unit.ML, null, "", null);
        assertEquals("1 cup", cup.convertedFrom());

        ParsedIngredient oz = one("8 oz");
        assertParsed(oz, null, "227", Unit.G, null, "", null);
        assertEquals("8 oz", oz.convertedFrom());

        ParsedIngredient tbsp = one("1 tbsp");
        assertParsed(tbsp, null, "1", Unit.SPSK, null, "", null);
        assertEquals("1 tbsp", tbsp.convertedFrom());
    }

    @Test
    void liveTextOverTreLinjerGiverFemIngredienser() {
        String text = """
                3 fed hvidløg + 3 skiver ingefær + 1
                kanelstang + 2 stjerneanis
                + Vand til at dække kødet""";
        List<ParsedIngredient> result = parser.parse(text);
        assertEquals(5, result.size(), () -> result.toString());

        String joined = "3 fed hvidløg + 3 skiver ingefær + 1 kanelstang + 2 stjerneanis + Vand til at dække kødet";
        result.forEach(p -> assertEquals(joined, p.splitFrom()));

        assertParsed(result.get(0), null, "3", null, "fed", "hvidløg", null);
        assertEquals("3 fed hvidløg", result.get(0).rawText());
        assertParsed(result.get(1), null, "3", null, "skiver", "ingefær", null);
        assertParsed(result.get(2), null, "1", Unit.STK, null, "kanelstang", null);
        assertEquals("1 kanelstang", result.get(2).rawText());
        assertParsed(result.get(3), null, "2", Unit.STK, null, "stjerneanis", null);

        ParsedIngredient water = result.get(4);
        assertParsed(water, null, null, null, null, "Vand", "til at dække kødet");
        assertEquals(8, water.itemId());
        assertTrue(water.isStaple());
        assertEquals("Vand til at dække kødet", water.rawText());
    }

    // ---------- Regel 1: "vælg selv"-grupper (trin 7d) ----------

    @Nested
    class VælgSelv {

        @Test
        void vælgIOverskriftenGørGruppenValgbarOgFjernesFraNavnet() {
            List<ParsedIngredient> result = parser.parse("""
                    1 tsk salt

                    Fyld (vælg):
                    500 g skinke
                    250 g champignon + 1 dåse ananas

                    Desuden:
                    2 fed hvidløg""");
            assertEquals(5, result.size());
            assertNull(result.get(0).group());
            assertFalse(result.get(0).choosable());
            for (ParsedIngredient p : result.subList(1, 4)) {
                assertEquals("Fyld", p.group());
                assertTrue(p.choosable(), p::rawText);
            }
            assertEquals("Desuden", result.get(4).group());
            assertFalse(result.get(4).choosable());
        }

        @ParameterizedTest
        @ValueSource(strings = {"Fyld (vælg):", "Fyld(vælg):", "Fyld (VÆLG):", "• Fyld (Vælg) :", "Fyld  (vælg):"})
        void stavemåderAfMærket(String heading) {
            ParsedIngredient p = one(heading + "\n500 g skinke");
            assertEquals("Fyld", p.group());
            assertTrue(p.choosable());
        }

        @Test
        void mærketMidtINavnetTællerIkke() {
            ParsedIngredient p = one("Sauce (vælg) til kød:\n1 dl fløde");
            assertEquals("Sauce (vælg) til kød", p.group());
            assertFalse(p.choosable());
        }

        @Test
        void enGruppeErValgbarPåAlleLinjerNårÉnAfDensOverskrifterHarMærket() {
            // Samme gruppe to gange: én markering gælder hele gruppen, så den er ens på alle linjer (validering)
            List<ParsedIngredient> result = parser.parse("""
                    Fyld:
                    500 g skinke
                    Dej:
                    400 g mel
                    Fyld (vælg):
                    1 dåse ananas""");
            assertTrue(result.get(0).choosable());
            assertFalse(result.get(1).choosable());
            assertTrue(result.get(2).choosable());
        }

        @Test
        void sammeOverskriftsreglerSomFormularen() {
            // Paritet med headingParts i recipe-text.js (recipe-text.test.mjs): kontakten skal finde netop disse navne
            assertEquals("# Fyld", one("# Fyld:\n500 g skinke").group());
            assertEquals("\"Fyld\"", one("\"Fyld\":\n500 g skinke").group());
            assertTrue(one("# Fyld (vælg):\n500 g skinke").choosable());
            // "+" først sætter linjen sammen med den forrige: ingen ny gruppe
            List<ParsedIngredient> plus = parser.parse("Sauce:\n1 dl fløde\n+ Fyld:\n500 g skinke");
            assertEquals("Sauce", plus.get(plus.size() - 1).group());
        }

        @Test
        void kunMærketGiverIngenGruppe() {
            ParsedIngredient p = one("Sauce:\n(vælg):\n1 dl fløde");
            assertEquals("Sauce", p.group());
            assertFalse(p.choosable());
        }

        @Test
        void udenMærketErGruppenAlmindelig() {
            assertFalse(one("Fyld:\n500 g skinke").choosable());
            assertFalse(one("500 g skinke").choosable());
        }
    }

    // ---------- Regel 1: grupper ----------

    @Nested
    class Grupper {

        @Test
        void gruppeGælderFlereLinjerOgOverleverTommeLinjer() {
            List<ParsedIngredient> result = parser.parse("""
                    1 agurk

                    Sauce:
                    150 g mayo

                    1 dl soya
                    Desuden:
                    salt""");
            assertEquals(4, result.size());
            assertNull(result.get(0).group());
            assertEquals("Sauce", result.get(1).group());
            assertEquals("Sauce", result.get(2).group());
            assertEquals("Desuden", result.get(3).group());
        }

        @Test
        void linjeDerStarterMedTalErAldrigEnOverskrift() {
            // Valg: "2 dl fløde:" er en ingrediens, og kolonet fjernes
            ParsedIngredient p = one("2 dl fløde:");
            assertParsed(p, null, "2", Unit.DL, null, "fløde", null);
            assertEquals("Piskefløde", p.itemName());
            assertNull(p.group());

            ParsedIngredient q = one("2 dl: fløde");
            assertParsed(q, null, "2", Unit.DL, null, "fløde", null);
        }

        @Test
        void tomOverskriftIgnoreres() {
            ParsedIngredient p = one("Sauce:\n:\n150 g mayo");
            assertEquals("Sauce", p.group());
        }

        @Test
        void overskriftMedBrøkFørstErIkkeEnOverskrift() {
            ParsedIngredient p = one("½ dl fløde:");
            assertParsed(p, null, "0.5", Unit.DL, null, "fløde", null);
        }

        @Test
        void punkttegnFjernesOgseFraOverskrifter() {
            List<ParsedIngredient> result = parser.parse("• Sauce:\n- 150 g mayo\n* 1 dl soya\n– 1 agurk");
            assertEquals(3, result.size());
            result.forEach(p -> assertEquals("Sauce", p.group()));
            assertEquals("mayo", result.get(0).name());
            assertEquals("agurk", result.get(2).name());
        }
    }

    // ---------- Regel 2 og 3: Live Text og "+" ----------

    @Nested
    class LiveTextOgPlus {

        @Test
        void forrigeLinjeEnderPåPlus() {
            List<ParsedIngredient> result = parser.parse("1 agurk +\n2 fed hvidløg");
            assertEquals(2, result.size());
            assertEquals("1 agurk + 2 fed hvidløg", result.get(0).splitFrom());
        }

        @Test
        void linjeMedTalAleneSættesSammenMedNæste() {
            ParsedIngredient p = one("2\nagurk");
            assertParsed(p, null, "2", Unit.STK, null, "agurk", null);
            assertEquals("2 agurk", p.rawText());
        }

        @Test
        void tomLinjeImellemBryderIkkeLiveText() {
            List<ParsedIngredient> result = parser.parse("1 agurk +\n\n2 fed hvidløg");
            assertEquals(2, result.size());
        }

        @Test
        void talTilSidstSætterIkkeSammenNårNæsteLinjeStarterMedTal() {
            List<ParsedIngredient> result = parser.parse("Agurk 2\n1 dl soya");
            assertEquals(2, result.size());
        }

        @Test
        void intervalTilSidstErOgsåEtTalAlene() {
            ParsedIngredient p = one("3-4\nandelår");
            assertParsed(p, "3", "4", Unit.STK, null, "andelår", null);
        }

        @Test
        void overskriftSættesIkkeSammenMedForrigeLinje() {
            List<ParsedIngredient> result = parser.parse("1 agurk +\nSauce:\n150 g mayo");
            assertEquals(2, result.size());
            assertNull(result.get(0).group());
            assertEquals("Sauce", result.get(1).group());
        }

        @Test
        void plusLinjeLigeEfterOverskriftStarterEnNyIngrediens() {
            List<ParsedIngredient> result = parser.parse("1 agurk\nSauce:\n+ 150 g mayo");
            assertEquals(2, result.size());
            assertEquals("Sauce", result.get(1).group());
            assertNull(result.get(1).splitFrom());
            assertEquals("150 g mayo", result.get(1).rawText());
        }

        @Test
        void delteLinjerFårSammeGruppe() {
            List<ParsedIngredient> result = parser.parse("Sauce:\n150 g mayo + 1 dl soya");
            assertEquals(2, result.size());
            result.forEach(p -> assertEquals("Sauce", p.group()));
            assertEquals("150 g mayo", result.get(0).rawText());
            assertEquals("1 dl soya", result.get(1).rawText());
            assertEquals("150 g mayo + 1 dl soya", result.get(1).splitFrom());
        }

        @Test
        void plusIParentesDelerIkke() {
            ParsedIngredient p = one("1 dl soya (+ lidt ekstra)");
            assertEquals("+ lidt ekstra", p.note());
        }

        @ParameterizedTest
        @ValueSource(strings = {"+", "+ + +", " + ", "\n+\n"})
        void plusAleneGiverIngenting(String text) {
            assertTrue(parser.parse(text).isEmpty());
        }
    }

    // ---------- Regel 4: mængder ----------

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
            2 agurk       | -   | 2
            1,5 agurk     | -   | 1.5
            1.5 agurk     | -   | 1.5
            1/2 agurk     | -   | 0.5
            ½ agurk       | -   | 0.5
            ¼ agurk       | -   | 0.25
            ¾ agurk       | -   | 0.75
            ⅓ agurk       | -   | 0.333
            ⅔ agurk       | -   | 0.667
            1 ½ agurk     | -   | 1.5
            1½ agurk      | -   | 1.5
            1 1/2 agurk   | -   | 1.5
            1⁄2 agurk     | -   | 0.5
            3-4 agurk     | 3   | 4
            3–4 agurk     | 3   | 4
            3 - 4 agurk   | 3   | 4
            1,5-2 agurk   | 1.5 | 2
            ½-1 agurk     | 0.5 | 1
            4-3 agurk     | -   | 4
            3-3 agurk     | -   | 3
            2- agurk      | -   | 2
            """)
    void mængdeformater(String input, String amountMin, String amount) {
        ParsedIngredient p = one(input);
        assertAmount(amountMin, p.amountMin());
        assertAmount(amount, p.amount());
        assertEquals(Unit.STK, p.unit());
        assertEquals("agurk", p.name());
        assertEquals("Agurk", p.itemName());
    }

    @Test
    void mængdeLigeFørEnhedUdenMellemrum() {
        assertParsed(one("150g mayo"), null, "150", Unit.G, null, "mayo", null);
        assertParsed(one("1,5kg mel"), null, "1.5", Unit.KG, null, "mel", null);
        assertParsed(one("1½dl fløde"), null, "1.5", Unit.DL, null, "fløde", null);
    }

    @Test
    void nulGiverIngenMængde() {
        ParsedIngredient p = one("0 g salt");
        assertParsed(p, null, null, null, null, "salt", null);
        ParsedIngredient q = one("0-2 agurk");
        assertParsed(q, null, "2", Unit.STK, null, "agurk", null);
    }

    // ---------- Regel 5: enheder ----------

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            2 g mel          | G
            2 gr mel         | G
            2 gr. mel        | G
            2 gram mel       | G
            2 kg mel         | KG
            2 kilo mel       | KG
            2 ml mel         | ML
            2 dl mel         | DL
            2 l mel          | L
            2 liter mel      | L
            2 spsk mel       | SPSK
            2 spsk. mel      | SPSK
            2 Spsk mel       | SPSK
            2 SPSK. mel      | SPSK
            2 spiseske mel   | SPSK
            2 spiseskeer mel | SPSK
            2 tsk mel        | TSK
            2 tsk. mel       | TSK
            2 teske mel      | TSK
            2 teskeer mel    | TSK
            2 stk mel        | STK
            2 stk. mel       | STK
            2 styk mel       | STK
            2 styks mel      | STK
            2 mel            | STK
            """)
    void enhedssynonymer(String input, Unit unit) {
        ParsedIngredient p = one(input);
        assertParsed(p, null, "2", unit, null, "mel", null);
        assertEquals(17, p.itemId());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            1 dåse hakkede tomater   | dåse
            2 dåser hakkede tomater  | dåser
            2 Dåser hakkede tomater  | dåser
            1 pose hakkede tomater   | pose
            2 poser hakkede tomater  | poser
            1 bundt hakkede tomater  | bundt
            2 bundter hakkede tomater| bundter
            1 pakke hakkede tomater  | pakke
            2 pakker hakkede tomater | pakker
            1 bakke hakkede tomater  | bakke
            2 bakker hakkede tomater | bakker
            1 glas hakkede tomater   | glas
            1 ps hakkede tomater     | ps
            1 ps. hakkede tomater    | ps
            en dåse hakkede tomater  | dåse
            """)
    void pakkeordGiverPkOgLabel(String input, String label) {
        ParsedIngredient p = one(input);
        assertEquals(Unit.PK, p.unit());
        assertEquals(label, p.unitLabel());
        assertEquals("hakkede tomater", p.name());
        assertEquals(15, p.itemId());
        assertNotNull(p.amount());
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            3 fed hvidløg          | fed
            1 skive hvidløg        | skive
            3 skiver hvidløg       | skiver
            1 stængel hvidløg      | stængel
            2 stængler hvidløg     | stængler
            1 knivspids hvidløg    | knivspids
            1 håndfuld hvidløg     | håndfuld
            1 nip hvidløg          | nip
            3 Fed hvidløg          | fed
            et fed hvidløg         | fed
            """)
    void ordSomIkkeErEnhederBliverLabel(String input, String label) {
        ParsedIngredient p = one(input);
        assertNull(p.unit());
        assertEquals(label, p.unitLabel());
        assertEquals("hvidløg", p.name());
        assertNotNull(p.amount());
    }

    @Test
    void knivspidsUdenMængde() {
        assertParsed(one("knivspids salt"), null, null, null, "knivspids", "salt", null);
        assertParsed(one("Håndfuld mel"), null, null, null, "håndfuld", "mel", null);
    }

    @Test
    void fedUdenMængdeErEtAlmindeligtOrd() {
        assertParsed(one("Fed ost"), null, null, null, null, "Fed ost", null);
    }

    @Test
    void enhedUdenMængdeTolkesIkke() {
        ParsedIngredient p = one("dl fløde");
        assertParsed(p, null, null, null, null, "dl fløde", null);
        assertNull(p.itemId());
    }

    @Test
    void enOgEtUdenEnhedErIkkeEnMængde() {
        // "en smule" bliver note, og salt matcher basisvaren
        assertParsed(one("En smule salt"), null, null, null, null, "salt", "en smule");
        assertParsed(one("En god idé"), null, null, null, null, "En god idé", null);
    }

    // ---------- Regel 6: amerikanske enheder ----------

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
            1 cup mel          | -   | 237 | ML   | 1 cup
            2 cups mel         | -   | 473 | ML   | 2 cups
            ½ cup mel          | -   | 118 | ML   | ½ cup
            1-2 cups mel       | 237 | 473 | ML   | 1-2 cups
            1 oz mel           | -   | 28  | G    | 1 oz
            8 oz. mel          | -   | 227 | G    | 8 oz
            1 lb mel           | -   | 454 | G    | 1 lb
            2 lbs mel          | -   | 907 | G    | 2 lbs
            1 fl oz mel        | -   | 30  | ML   | 1 fl oz
            1 fl. oz mel       | -   | 30  | ML   | 1 fl. oz
            2 tbsp mel         | -   | 2   | SPSK | 2 tbsp
            1 Tbsp mel         | -   | 1   | SPSK | 1 Tbsp
            ½ tsp mel          | -   | 0.5 | TSK  | ½ tsp
            1 teaspoon mel     | -   | 1   | TSK  | 1 teaspoon
            """)
    void amerikanskeEnhederOmregnes(String input, String amountMin, String amount, Unit unit, String from) {
        ParsedIngredient p = one(input);
        assertParsed(p, amountMin, amount, unit, null, "mel", null);
        assertEquals(from, p.convertedFrom());
        assertEquals(input, p.rawText());
    }

    // ---------- Regel 7: navn og note ----------

    @Test
    void parentesKommaOgEllerISammeLinje() {
        ParsedIngredient p = one("1 spsk sukker (gerne økologisk) eller sirup, efter smag");
        assertParsed(p, null, "1", Unit.SPSK, null, "sukker", "eller sirup, gerne økologisk, efter smag");
        assertEquals(11, p.itemId());
    }

    @Test
    void ordEfterVarenBliverNote() {
        ParsedIngredient p = one("2 dl fløde til servering (kold), pisket");
        assertParsed(p, null, "2", Unit.DL, null, "fløde", "til servering, kold, pisket");
    }

    @Test
    void længstePrefixVinder() {
        ParsedIngredient p = one("4 spsk brun farin, lys");
        assertEquals("brun farin", p.name());
        assertEquals(3, p.itemId());
        assertEquals("lys", p.note());
    }

    @Test
    void aliasGiverKatalognavnet() {
        ParsedIngredient p = one("1 dl SOYA");
        assertEquals("SOYA", p.name());
        assertEquals(2, p.itemId());
        assertEquals("Sojasauce", p.itemName());
    }

    @Test
    void udenMatchErHeleRestenNavnet() {
        ParsedIngredient p = one("2 spsk gochujang fra glas");
        assertParsed(p, null, "2", Unit.SPSK, null, "gochujang fra glas", null);
        assertNull(p.itemId());
        assertNull(p.itemName());
    }

    @Test
    void flereParenteserOgParentesUdenSlutning() {
        assertEquals("hel, ca. 300 g", one("1 agurk (hel) (ca. 300 g)").note());
        assertEquals("skrællet", one("1 agurk (skrællet").note());
        assertEquals("agurk", one("1 agurk)").name());
        assertEquals("i tern (små)", one("1 agurk (i tern (små))").note());
    }

    @Test
    void ellerFørstIDelenDelerIkke() {
        assertEquals("eller sirup", one("eller sirup").name());
    }

    @Test
    void mængdeUdenNavn() {
        assertParsed(one("2 dl"), null, "2", Unit.DL, null, "", null);
        assertParsed(one("3 fed"), null, "3", null, "fed", "", null);
    }

    // ---------- Robusthed ----------

    @Nested
    class Robusthed {

        @ParameterizedTest
        @ValueSource(strings = {"", " ", "   \n\t\n  ", "\n\n\n"})
        void tomtInputGiverTomListe(String text) {
            assertTrue(parser.parse(text).isEmpty());
        }

        @Test
        void nullGiverTomListe() {
            assertTrue(parser.parse(null).isEmpty());
        }

        @Test
        void maksimalStørrelseErTilladt() {
            String line = "1 agurk\n";
            String text = line.repeat(200);
            assertEquals(200, parser.parse(text).size());
            assertDoesNotThrow(() -> parser.parse("a".repeat(IngredientParser.MAX_CHARS)));
        }

        @Test
        void forMangeTegnAfvises() {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> parser.parse("a".repeat(IngredientParser.MAX_CHARS + 1)));
            assertTrue(e.getMessage().contains("10.000 tegn"));
        }

        @Test
        void forMangeLinjerAfvises() {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> parser.parse("1 agurk\n".repeat(201)));
            assertTrue(e.getMessage().contains("200"));
        }

        @Test
        void langLinjeErHurtig() {
            String words = "brun ".repeat(1_999);
            String plusses = "1 + ".repeat(2_000);
            String parens = "(".repeat(5_000) + ")".repeat(4_999);
            String numbers = "1".repeat(9_000) + " g";
            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
                parser.parse(words);
                parser.parse(plusses);
                parser.parse(parens);
                parser.parse(numbers);
                parser.parse("1\n".repeat(200));
            });
        }

        @ParameterizedTest
        @ValueSource(strings = {"🍅🍅", "42", "dl", "g", "+", "2-", "-", ":", "(((", ")))", "1/0 æg", "½", "∞",
                "١٢ g", "fl", "1 fl", "1 fl agurk", "en", "et", "en dåse", "1 1/0 dl", "999999999999999999 g",
                "👩‍🍳 2 dl fløde", "2 dl 🥛", ", , ,", "eller", "2 eller 3 agurker", "1.000 g mel", "3 x 400 g",
                "1,", "1/", "1 /2", "¼¼¼", "--3", "\u00A02\u00A0dl\u00A0fløde", "\uFEFF1 agurk", "a\rb\r\nc"})
        void mærkeligtInputKasterIkke(String text) {
            List<ParsedIngredient> result = assertDoesNotThrow(() -> parser.parse(text));
            for (ParsedIngredient p : result) {
                assertNotNull(p.name());
                assertNotNull(p.rawText());
                assertTrue(p.amount() == null || p.amount().signum() > 0, "mængden skal være positiv");
                assertTrue(p.unit() == null || p.amount() != null, "enhed kræver mængde");
                assertTrue(p.amountMin() == null || p.amountMin().compareTo(p.amount()) < 0, "min < max");
                assertTrue(p.unit() == null || p.unitLabel() == null || p.unit() == Unit.PK, "label kun med PK");
            }
        }

        @Test
        void kunTalGiverStykUdenNavn() {
            assertParsed(one("42"), null, "42", Unit.STK, null, "", null);
        }

        @Test
        void hårdeMellemrumFraLiveText() {
            ParsedIngredient p = one("\u00A02\u00A0dl\u00A0fløde");
            assertParsed(p, null, "2", Unit.DL, null, "fløde", null);
            assertEquals("2 dl fløde", p.rawText());
        }

        @Test
        void emojiForanNavnGiverUkendtVare() {
            ParsedIngredient p = one("2 dl 🥛 fløde");
            assertEquals("🥛 fløde", p.name());
            assertNull(p.itemId());
        }

        @Test
        void tusindtalspunktumLæsesSomTusindtal() {
            // Besluttet: punktum efterfulgt af præcis 3 cifre er tusindtal. "1.5" er stadig en decimal.
            assertAmount("1000", one("1.000 g mel").amount());
            assertAmount("1.5", one("1.5 g mel").amount());
        }
    }
    /** Trin 6g: engelske flertalsformer, "cloves", "kviste" og "-" uden mellemrum fra TikTok-tekster. */
    @Nested
    class IndsatTekst {

        @Test
        void tbspsOgTspsErSpskOgTsk() {
            ParsedIngredient tbsps = one("1.5 tbsps dark soy sauce");
            assertParsed(tbsps, null, "1.5", Unit.SPSK, null, "dark soy sauce", null);
            assertEquals("1.5 tbsps", tbsps.convertedFrom());
            assertParsed(one("2 tsps sugar"), null, "2", Unit.TSK, null, "sugar", null);
        }

        @Test
        void clovesErFed() {
            assertParsed(one("4 cloves minced garlic"), null, "4", null, "fed", "minced garlic", null);
            assertParsed(one("1 clove garlic"), null, "1", null, "fed", "garlic", null);
        }

        @Test
        void kvisteErEtOrdSomFed() {
            ParsedIngredient p = one("2–3 kviste frisk timian");
            assertParsed(p, "2", "3", null, "kviste", "frisk timian", null);
        }

        @Test
        void halvtPundOgPunktUdenMellemrum() {
            ParsedIngredient p = one("-½ lb thinly sliced beef");
            assertParsed(p, null, "227", Unit.G, null, "thinly sliced beef", null);
            assertEquals("½ lb", p.convertedFrom());
            assertEquals("neutral oil", one("-neutral oil").name());
        }
    }

    /** Rettelser efter QA af trin 6g (punkt A13 og B14-B19): linjer, der er almindelige i TikTok-tekster. */
    @Nested
    class TikTokLinjer {

        private final IngredientParser seed = new IngredientParser(new CatalogItemMatcher(List.of(
                entry("Løg", 1), entry("Kyllingefond", 2), entry("Citron", 3),
                new CatalogItemMatcher.Entry("Salt", 4, "Salt", true), entry("Peber", 5),
                entry("Mac and cheese", 6))));

        @Test
        void a13ClovesAleneErKrydderiet() {
            assertParsed(one("4 cloves"), null, "4", Unit.STK, null, "cloves", null);
            assertEquals("fed", one("4 cloves garlic").unitLabel());
        }

        @Test
        void b14SaltOgPeberErToIngredienser() {
            List<ParsedIngredient> result = parser.parse("Salt og friskkværnet peber");
            assertEquals(2, result.size());
            assertEquals("Salt", result.get(0).name());
            assertEquals("friskkværnet peber", result.get(1).name());
            assertEquals("Salt og friskkværnet peber", result.get(1).splitFrom());

            List<ParsedIngredient> english = parser.parse("Salt and pepper to taste");
            assertEquals(2, english.size());
            assertEquals("pepper", english.get(1).name());
            assertEquals("to taste", english.get(1).note());
            assertEquals("to taste", english.get(0).note());
        }

        @Test
        void b14IkkeDeltNårDetIkkeErToVarer() {
            assertEquals(1, parser.parse("salt og peber-mix").size());
            assertEquals(1, parser.parse("lidt salt og peber").size());
            assertEquals(1, parser.parse("1 dl mælk og vand").size());
            assertEquals(1, parser.parse("Salt, peber og olie").size());
            assertEquals(1, seed.parse("Mac and cheese").size()); // hele navnet er en vare
        }

        @ParameterizedTest
        @CsvSource(delimiter = '|', value = {
                "Saften fra ½ citron        | 0.5 | citron | saft",
                "Skal og saft af 1 citron   | 1   | citron | skal og saft",
                "Juice of 1 lemon           | 1   | lemon  | juice",
                "Zest and juice of 1 lemon  | 1   | lemon  | zest and juice",
        })
        void b15MængdenFraDenIndreDel(String line, String amount, String name, String note) {
            ParsedIngredient p = one(line);
            assertAmount(amount, p.amount());
            assertEquals(Unit.STK, p.unit());
            assertEquals(name, p.name());
            assertEquals(note, p.note());
            assertEquals(line, p.rawText());
        }

        @Test
        void b16FormålBliverNote() {
            assertParsed(one("1 æggeblomme til pensling"), null, "1", Unit.STK, null, "æggeblomme", "til pensling");
            assertEquals("for brushing", one("1 egg for brushing").note());
            assertEquals("olie", one("olie til stegning").name());
            assertEquals("pasta til lasagne", one("pasta til lasagne").name()); // ikke et formålsord
            assertEquals("efter smag", one("salt efter smag").note());
        }

        @Test
        void b17MængdeEfterNavnet() {
            ParsedIngredient potatoes = one("Kartofler, 1 kg");
            assertParsed(potatoes, null, "1", Unit.KG, null, "Kartofler", null);
            assertEquals("Kartofler, 1 kg", potatoes.rawText());
            assertParsed(one("Kartofler 1 kg"), null, "1", Unit.KG, null, "Kartofler", null);
            assertParsed(one("Løg, 2"), null, "2", Unit.STK, null, "Løg", null);
            assertParsed(one("Pasta, 500g"), null, "500", Unit.G, null, "Pasta", null);
            assertNull(one("Hvedemel type 00").amount()); // uden komma kræves en enhed
        }

        @Test
        void b18RulleOgPladeErOrdSomFed() {
            assertParsed(one("1 rulle butterdej"), null, "1", null, "rulle", "butterdej", null);
            assertParsed(one("4 plader lasagne"), null, "4", null, "plader", "lasagne", null);
        }

        @Test
        void b19TillægsordForanNavnetKoblesAlligevel() {
            ParsedIngredient onion = seed.parse("1 stort løg").get(0);
            assertEquals("stort løg", onion.name());
            assertEquals(1, onion.itemId());
            ParsedIngredient stock = seed.parse("5 dl god kyllingefond").get(0);
            assertEquals("god kyllingefond", stock.name());
            assertEquals(2, stock.itemId());
            assertNull(seed.parse("1 stort æble").get(0).itemId());
        }
    }

    @Test
    void aliasMatchFølgerMedOgOverleverTillægsordOgNote() {
        IngredientParser withAliases = new IngredientParser(new CatalogItemMatcher(List.of(
                new CatalogItemMatcher.Entry("Løg", 1, "Løg", false),
                new CatalogItemMatcher.Entry("Piskefløde", 2, "Piskefløde", false),
                new CatalogItemMatcher.Entry("fløde", 2, "Piskefløde", false, 20))));
        List<ParsedIngredient> result = withAliases.parse("2 dl frisk fløde + lidt ekstra\n1 stort løg\n1 dl piskefløde");

        assertEquals(20, result.get(0).matchedAliasId());
        assertEquals("fløde", result.get(0).matchedAlias());
        assertEquals("lidt ekstra", result.get(0).note()); // withExtraNote beholder aliasset
        assertNull(result.get(1).matchedAliasId());
        assertNull(result.get(2).matchedAliasId());
        assertEquals(2, result.get(2).itemId());
    }
}
