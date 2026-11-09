package dk.rrhub.madplan.parse;

import dk.rrhub.madplan.model.Unit;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Typiske linjer fra danske opskrifter (TikTok-beskrivelser, madsider og iPhones Live Text), tolket mod et
 * opdigtet katalog. Kun generiske enkeltlinjer, ingen rigtig opskrift.
 *
 * Tests med {@code @Disabled("FEJL: …")} beskriver den ønskede tolkning, som parseren endnu ikke giver. De er
 * fundet ved QA af trin 4a. Fundene i {@code RettedeFund} er rettet efter brugerens beslutninger; resten venter.
 */
class DanskeOpskriftslinjerTest {

    private static final CatalogItemMatcher CATALOG = new CatalogItemMatcher(List.of(
            entry("Løg", 1),
            entry("Rødløg", 2),
            entry("Hvidløg", 3),
            staple("Salt", 4),
            staple("Peber", 5),
            staple("Olie", 6),
            entry("Smør", 7),
            entry("Mælk", 8),
            entry("Æg", 9),
            entry("Kartofler", 10),
            entry("Hakkede tomater", 11),
            entry("Oksekød hakket", 12),
            entry("Koriander", 13),
            entry("Citron", 14),
            staple("Vand", 15),
            entry("Gulerødder", 16),
            entry("Kikærter", 17),
            entry("Mel", 18),
            entry("Chili", 19),
            entry("Bacon", 20),
            entry("Spidskommen", 21),
            // aliasser
            new CatalogItemMatcher.Entry("hakket oksekød", 12, "Oksekød hakket", false)));

    private final IngredientParser parser = new IngredientParser(CATALOG);

    private static CatalogItemMatcher.Entry entry(String name, int id) {
        return new CatalogItemMatcher.Entry(name, id, name, false);
    }

    private static CatalogItemMatcher.Entry staple(String name, int id) {
        return new CatalogItemMatcher.Entry(name, id, name, true);
    }

    private ParsedIngredient one(String text) {
        List<ParsedIngredient> result = parser.parse(text);
        assertEquals(1, result.size(), () -> "forventede én ingrediens fra »" + text + "«, fik " + result);
        return result.get(0);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        if (expected == null) {
            assertNull(actual, "mængde");
        } else {
            assertNotNull(actual, "mængde mangler");
            assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "forventede " + expected + ", fik " + actual);
        }
    }

    /** Tjekker mængde, enhed, label, katalogvare og note. Navnet som skrevet tjekkes kun, hvor det betyder noget. */
    private static void assertLine(ParsedIngredient p, String amountMin, String amount, Unit unit, String unitLabel,
                                   String itemName, String note) {
        assertAmount(amountMin, p.amountMin());
        assertAmount(amount, p.amount());
        assertEquals(unit, p.unit(), "enhed");
        assertEquals(unitLabel, p.unitLabel(), "unitLabel");
        assertEquals(itemName, p.itemName(), "katalogvare");
        assertEquals(note, p.note(), "note");
    }

    // ---------- Det, parseren klarer ----------

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
            1 dåse hakkede tomater (400 g)          | -   | 1    | PK   | dåse      | Hakkede tomater | 400 g
            1 dåse (400 g) hakkede tomater          | -   | 1    | PK   | dåse      | Hakkede tomater | 400 g
            2 dåser kikærter (à 400 g)              | -   | 2    | PK   | dåser     | Kikærter        | à 400 g
            200 g hakket oksekød (8-12 %)           | -   | 200  | G    | -         | Oksekød hakket  | 8-12 %
            400 g hakket oksekød 8-12%              | -   | 400  | G    | -         | Oksekød hakket  | 8-12%
            2 fed hvidløg, presset                  | -   | 2    | -    | fed       | Hvidløg         | presset
            2 fed hvidløg, finthakket eller presset | -   | 2    | -    | fed       | Hvidløg         | finthakket eller presset
            1 rødløg i tynde skiver                 | -   | 1    | STK  | -         | Rødløg          | i tynde skiver
            1 løg, hakket                           | -   | 1    | STK  | -         | Løg             | hakket
            1 løg (hakket)                          | -   | 1    | STK  | -         | Løg             | hakket
            1 l mælk                                | -   | 1    | L    | -         | Mælk            | -
            1 L mælk                                | -   | 1    | L    | -         | Mælk            | -
            1 l. mælk                               | -   | 1    | L    | -         | Mælk            | -
            0,5 l mælk                              | -   | 0.5  | L    | -         | Mælk            | -
            1/2 l mælk                              | -   | 0.5  | L    | -         | Mælk            | -
            1½ l mælk                               | -   | 1.5  | L    | -         | Mælk            | -
            1 1/2 l mælk                            | -   | 1.5  | L    | -         | Mælk            | -
            250 ml mælk                             | -   | 250  | ML   | -         | Mælk            | -
            ½ citron, saft og skal                  | -   | 0.5  | STK  | -         | Citron          | saft og skal
            1 citron (saft)                         | -   | 1    | STK  | -         | Citron          | saft
            2 æg                                    | -   | 2    | STK  | -         | Æg              | -
            2 Æg                                    | -   | 2    | STK  | -         | Æg              | -
            2 æg (str. M)                           | -   | 2    | STK  | -         | Æg              | str. M
            1 knivspids salt                        | -   | 1    | -    | knivspids | Salt            | -
            1 kg kartofler, skrællede og i både     | -   | 1    | KG   | -         | Kartofler       | skrællede og i både
            1,5 kg kartofler                        | -   | 1.5  | KG   | -         | Kartofler       | -
            1 kg. kartofler                         | -   | 1    | KG   | -         | Kartofler       | -
            500 gr. kartofler                       | -   | 500  | G    | -         | Kartofler       | -
            4 skiver bacon                          | -   | 4    | -    | skiver    | Bacon           | -
            1 bundt koriander                       | -   | 1    | PK   | bundt     | Koriander       | -
            1 håndfuld koriander                    | -   | 1    | -    | håndfuld  | Koriander       | -
            en håndfuld koriander                   | -   | 1    | -    | håndfuld  | Koriander       | -
            ½-1 chili                               | 0.5 | 1    | STK  | -         | Chili           | -
            ½ - 1 chili                             | 0.5 | 1    | STK  | -         | Chili           | -
            1 chili (evt.)                          | -   | 1    | STK  | -         | Chili           | evt
            1 stk. chili                            | -   | 1    | STK  | -         | Chili           | -
            2-3 spsk olie                           | 2   | 3    | SPSK | -         | Olie            | -
            2–3 spsk. olie                          | 2   | 3    | SPSK | -         | Olie            | -
            4 - 6 kartofler                         | 4   | 6    | STK  | -         | Kartofler       | -
            1 tsk salt                              | -   | 1    | TSK  | -         | Salt            | -
            1 TSK salt                              | -   | 1    | TSK  | -         | Salt            | -
            1 Tsk. Salt                             | -   | 1    | TSK  | -         | Salt            | -
            1 ½ tsk salt                            | -   | 1.5  | TSK  | -         | Salt            | -
            ½ tsk. salt                             | -   | 0.5  | TSK  | -         | Salt            | -
            ¼ tsk peber                             | -   | 0.25 | TSK  | -         | Peber           | -
            200 g smør, blødt                       | -   | 200  | G    | -         | Smør            | blødt
            1000 g mel                              | -   | 1000 | G    | -         | Mel             | -
            1 dl vand                               | -   | 1    | DL   | -         | Vand            | -
            """)
    void almindeligeLinjer(String input, String amountMin, String amount, Unit unit, String unitLabel,
                           String itemName, String note) {
        assertLine(one(input), amountMin, amount, unit, unitLabel, itemName, note);
    }

    @Test
    void fedtprocentIParentesErIkkeEtInterval() {
        ParsedIngredient p = one("200 g hakket oksekød (8-12 %)");
        assertNull(p.amountMin());
        assertEquals("hakket oksekød", p.name());
        assertEquals(12, p.itemId());
    }

    @Test
    void rødløgMatcherIkkeLøg() {
        assertEquals("Rødløg", one("1 rødløg").itemName());
        assertEquals("Hvidløg", one("1 hvidløg").itemName());
        assertEquals("Løg", one("1 løg").itemName());
    }

    @ParameterizedTest
    @ValueSource(strings = {"olie til stegning", "Olie til stegning"})
    void basisvareUdenMængdeMedNote(String input) {
        ParsedIngredient p = one(input);
        assertLine(p, null, null, null, null, "Olie", "til stegning");
        assertTrue(p.isStaple());
    }

    @Test
    void vandErBasisvare() {
        assertTrue(one("1 dl vand").isStaple());
        assertTrue(one("Vand").isStaple());
        assertFalse(one("2 æg").isStaple());
    }

    @Test
    void storeBogstaverBevaresINavnetMenMatcher() {
        ParsedIngredient p = one("2 DL MÆLK");
        assertLine(p, null, "2", Unit.DL, null, "Mælk", null);
        assertEquals("MÆLK", p.name());
    }

    @ParameterizedTest
    @ValueSource(strings = {"200   g    smør", "200\tg\tsmør", "  200 g smør  ", "200 g smør"})
    void ekstraMellemrumOgTabulatorer(String input) {
        ParsedIngredient p = one(input);
        assertLine(p, null, "200", Unit.G, null, "Smør", null);
        assertEquals("200 g smør", p.rawText());
    }

    @ParameterizedTest
    @ValueSource(strings = {"• 2 æg", "- 2 æg", "* 2 æg", "– 2 æg", "▪ 2 æg", "◦ 2 æg"})
    void punkttegnFjernes(String input) {
        assertLine(one(input), null, "2", Unit.STK, null, "Æg", null);
    }

    @Test
    void gruppeoverskriftMedStoreBogstaver() {
        List<ParsedIngredient> result = parser.parse("DRESSING:\n1 dl mælk\nsalt\n\nTIL SERVERING:\n½ citron");
        assertEquals(3, result.size());
        assertEquals("DRESSING", result.get(0).group());
        assertEquals("DRESSING", result.get(1).group());
        assertEquals("TIL SERVERING", result.get(2).group());
        assertEquals("Citron", result.get(2).itemName());
    }

    @Test
    void gruppeoverskriftMedPunkttegnOgMellemrum() {
        ParsedIngredient p = one("• Til dressingen :\n• 1 dl mælk");
        assertEquals("Til dressingen", p.group());
    }

    @Test
    void plusMedKendtOgUkendtVare() {
        List<ParsedIngredient> result = parser.parse("1 æg + 1 æggeblomme");
        assertEquals(2, result.size());
        assertEquals("Æg", result.get(0).itemName());
        assertNull(result.get(1).itemId());
        assertEquals("æggeblomme", result.get(1).name());
        assertEquals("1 æg + 1 æggeblomme", result.get(1).splitFrom());
    }

    @Test
    void liveTextLinjeDerEnderPåPlus() {
        List<ParsedIngredient> result = parser.parse("1 dl mælk +\n2 æg");
        assertEquals(2, result.size());
        assertEquals("Mælk", result.get(0).itemName());
        assertEquals("Æg", result.get(1).itemName());
    }

    @Test
    void liveTextTalAleneSættesSammenMedNavnet() {
        assertLine(one("1\nløg"), null, "1", Unit.STK, null, "Løg", null);
    }

    @Test
    void linjeUdenMængdeSættesIkkeSammenMedNæste() {
        List<ParsedIngredient> result = parser.parse("Peber\n2 æg");
        assertEquals(2, result.size());
        assertEquals("Peber", result.get(0).itemName());
        assertEquals("Æg", result.get(1).itemName());
    }

    @Test
    void emojiEfterNavnetBliverNote() {
        assertLine(one("2 fed hvidløg 🧄"), null, "2", null, "fed", "Hvidløg", "🧄");
    }

    @Test
    void enLilleIngredienslisteFraEnMadside() {
        String text = """
                Kødsovs:
                • 1 løg, hakket
                • 2 fed hvidløg, presset
                • 500 g hakket oksekød (8-12 %)
                • 1 dåse hakkede tomater (400 g)
                • Salt og peber

                Kartoffelmos:
                • 1 kg kartofler, skrællede og i både
                • 1 dl mælk
                • 50 g smør
                """;
        List<ParsedIngredient> result = parser.parse(text);
        assertEquals(9, result.size()); // "Salt og peber" er to ingredienser (trin 6g)
        assertTrue(result.subList(0, 6).stream().allMatch(p -> "Kødsovs".equals(p.group())));
        assertTrue(result.subList(6, 9).stream().allMatch(p -> "Kartoffelmos".equals(p.group())));
        assertTrue(result.stream().allMatch(p -> p.itemId() != null), () -> "alle bør matche: " + result);
    }

    // ---------- Fund fra QA, rettet efter brugerens beslutninger ----------

    @Nested
    class RettedeFund {

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                1.000 g mel       | 1000 | Mel
                1.500 g kartofler | 1500 | Kartofler
                2.000 ml mælk     | 2000 | Mælk
                """)
        void tusindtalspunktum(String input, String amount, String itemName) {
            ParsedIngredient p = one(input);
            assertAmount(amount, p.amount());
            assertEquals(itemName, p.itemName());
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                ca. 500 g kartofler | 500 | G  | Kartofler
                Ca. 1 kg kartofler  | 1   | KG | Kartofler
                ca 2 dl mælk        | 2   | DL | Mælk
                cirka 2 dl mælk     | 2   | DL | Mælk
                """)
        void caForanMængden(String input, String amount, Unit unit, String itemName) {
            ParsedIngredient p = one(input);
            assertAmount(amount, p.amount());
            assertEquals(unit, p.unit());
            assertEquals(itemName, p.itemName());
            assertEquals("ca.", p.note());
        }

        @ParameterizedTest
        @ValueSource(strings = {"evt. 1 chili", "Evt. 1 chili", "(evt.) 1 chili", "evt 1 chili", "eventuelt 1 chili"})
        void evtForanMængden(String input) {
            ParsedIngredient p = one(input);
            assertAmount("1", p.amount());
            assertEquals(Unit.STK, p.unit());
            assertEquals("Chili", p.itemName());
            assertEquals("evt.", p.note());
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
                1 pk. koriander          | PK | pk   | Koriander
                1 pk koriander           | PK | pk   | Koriander
                1 ds. hakkede tomater    | PK | dåse | Hakkede tomater
                1 ds hakkede tomater     | PK | dåse | Hakkede tomater
                1 ltr mælk               | L  | -    | Mælk
                1 ltr. mælk              | L  | -    | Mælk
                """)
        void danskeForkortelser(String input, Unit unit, String unitLabel, String itemName) {
            ParsedIngredient p = one(input);
            assertAmount("1", p.amount());
            assertEquals(unit, p.unit());
            assertEquals(unitLabel, p.unitLabel());
            assertEquals(itemName, p.itemName());
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                3 til 4 gulerødder | 3 | 4 | Gulerødder
                4 til 6 kartofler  | 4 | 6 | Kartofler
                4 eller 5 kartofler| 4 | 5 | Kartofler
                3 TIL 4 gulerødder | 3 | 4 | Gulerødder
                """)
        void intervalMedOrd(String input, String min, String max, String itemName) {
            ParsedIngredient p = one(input);
            assertAmount(min, p.amountMin());
            assertAmount(max, p.amount());
            assertEquals(itemName, p.itemName());
            assertNull(p.note());
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                2 x 400 g kikærter | 2 x 400 g
                2 x 400g kikærter  | 2 x 400g
                2x400 g kikærter   | 2x400 g
                2 × 400 g kikærter | 2 × 400 g
                2 X 400 g kikærter | 2 X 400 g
                """)
        void gangeTegn(String input, String note) {
            ParsedIngredient p = one(input);
            assertEquals("Kikærter", p.itemName());
            assertAmount("800", p.amount());
            assertEquals(Unit.G, p.unit());
            assertEquals(note, p.note());
            assertNull(p.convertedFrom(), "convertedFrom er kun til amerikanske enheder");
        }

        @ParameterizedTest
        @ValueSource(strings = {"🧄 2 fed hvidløg", "✅ 2 fed hvidløg", "✔️ 2 fed hvidløg", "👉 2 fed hvidløg",
                "▶️ 2 fed hvidløg", "➡️ 2 fed hvidløg", "👉🏽 2 fed hvidløg", "✅✅ 2 fed hvidløg"})
        void emojiSomPunkttegn(String input) {
            ParsedIngredient p = one(input);
            assertAmount("2", p.amount());
            assertEquals("fed", p.unitLabel());
            assertEquals("Hvidløg", p.itemName());
            assertEquals("2 fed hvidløg", p.rawText());
        }

        @Test
        void liveTextBrudtEfterEnhed() {
            assertLine(one("1 dl\nmælk"), null, "1", Unit.DL, null, "Mælk", null);
            assertLine(one("2 fed\nhvidløg"), null, "2", null, "fed", "Hvidløg", null);
            assertLine(one("1 dåse\n\nhakkede tomater"), null, "1", Unit.PK, "dåse", "Hakkede tomater", null);
        }

        @Test
        void liveTextBrudtEfterEnhedSættesIkkeSammenMedTalOverskriftEllerNavn() {
            assertEquals(2, parser.parse("1 dl\n2 æg").size());
            List<ParsedIngredient> header = parser.parse("1 dl\nSauce:\nmælk");
            assertEquals(2, header.size());
            assertEquals("Sauce", header.get(1).group());
            // Den forrige linje har et navn, så "2 dl mælk" og "Peber" er to ingredienser
            assertEquals(2, parser.parse("2 dl mælk\nPeber").size());
            assertEquals(2, parser.parse("Kartofler 2\nPeber").size());
        }

        @Test
        void plusLidtEkstra() {
            ParsedIngredient p = one("100 g smør + lidt ekstra");
            assertEquals("Smør", p.itemName());
            assertEquals("lidt ekstra", p.note());
            assertEquals("100 g smør", p.rawText());
            assertEquals("100 g smør + lidt ekstra", p.splitFrom());
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                100 g smør + lidt                   | lidt
                100 g smør + lidt mere              | lidt mere
                100 g smør + evt. lidt mere         | evt. lidt mere
                100 g smør + en smule ekstra        | en smule ekstra
                100 g smør (blødt) + lidt ekstra    | blødt, lidt ekstra
                """)
        void lidtEfterPlusBliverNotePåForrigeDel(String input, String note) {
            ParsedIngredient p = one(input);
            assertEquals("Smør", p.itemName());
            assertEquals(note, p.note());
        }

        @Test
        void lidtMedKendtVareEfterPlusErEnNyIngrediens() {
            List<ParsedIngredient> result = parser.parse("100 g smør + lidt salt");
            assertEquals(2, result.size());
            assertLine(result.get(1), null, null, null, null, "Salt", "lidt");
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                lidt salt      | lidt
                Lidt salt      | lidt
                en smule salt  | en smule
                En smule salt  | en smule
                """)
        void lidtAleneGiverIngenMængde(String input, String note) {
            ParsedIngredient p = one(input);
            assertLine(p, null, null, null, null, "Salt", note);
            assertEquals("salt", p.name().toLowerCase());
            assertTrue(p.isStaple());
        }

        @Test
        void nummereretListe() {
            assertLine(one("1. 2 æg"), null, "2", Unit.STK, null, "Æg", null);
            assertLine(one("2) 1 dl mælk"), null, "1", Unit.DL, null, "Mælk", null);
            assertLine(one("10. ½ citron"), null, "0.5", Unit.STK, null, "Citron", null);
            List<ParsedIngredient> list = parser.parse("1. 2 æg\n2. 1 dl mælk\n3. 50 g smør");
            assertEquals(3, list.size());
            assertEquals("Smør", list.get(2).itemName());
        }
    }

    // ---------- Kanttilfælde for de nye regler ----------

    @Nested
    class NyeReglerKanttilfælde {

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
                1.000.000 g mel   | 1000000 | G  | Mel
                1.000,5 g mel     | 1000.5  | G  | Mel
                0.5 l mælk        | 0.5     | L  | Mælk
                0.500 l mælk      | 0.5     | L  | Mælk
                1.5 l mælk        | 1.5     | L  | Mælk
                1.25 l mælk       | 1.25    | L  | Mælk
                1,000 l mælk      | 1       | L  | Mælk
                1.0000 l mælk     | 1       | L  | Mælk
                1. dl mælk        | 1       | DL | Mælk
                1.5 dl mælk       | 1.5     | DL | Mælk
                1000.000 g mel    | 1000    | G  | Mel
                """)
        void tusindtalOgDecimaler(String input, String amount, Unit unit, String itemName) {
            ParsedIngredient p = one(input);
            assertAmount(amount, p.amount());
            assertEquals(unit, p.unit());
            assertEquals(itemName, p.itemName());
        }

        @Test
        void gangeUdenEnhedGangerIkke() {
            ParsedIngredient p = one("2 x 3");
            assertAmount("2", p.amount());
            assertEquals(Unit.STK, p.unit());
            assertEquals("x 3", p.name());
            ParsedIngredient q = one("2 x 3 kikærter");
            assertAmount("2", q.amount());
            assertNull(q.itemId());
        }

        @Test
        void gangeMedPakkeordEllerUsEnhedGangerIkke() {
            assertAmount("2", one("2 x 1 dåse kikærter").amount());
            assertAmount("2", one("2 x 1 cup mælk").amount());
        }

        @Test
        void gangeMedInterval() {
            ParsedIngredient p = one("2-3 x 400 g kikærter");
            assertAmount("800", p.amountMin());
            assertAmount("1200", p.amount());
            assertEquals("2-3 x 400 g", p.note());
        }

        @Test
        void xIEtOrdErIkkeGange() {
            ParsedIngredient p = one("2 xl æg");
            assertAmount("2", p.amount());
            assertEquals("xl æg", p.name());
        }

        @Test
        void intervalMedOrdUdenNavn() {
            ParsedIngredient p = one("3 til 4");
            assertAmount("3", p.amountMin());
            assertAmount("4", p.amount());
            assertEquals("", p.name());
        }

        @Test
        void tilEllerEllerUdenTalErIkkeEtInterval() {
            ParsedIngredient p = one("1 til at dække");
            assertAmount("1", p.amount());
            assertNull(p.amountMin());
            assertEquals("til at dække", p.name());
            ParsedIngredient q = one("1 spsk smør eller olie");
            assertNull(q.amountMin());
            assertEquals("Smør", q.itemName());
            assertEquals("eller olie", q.note());
        }

        @Test
        void caUdenMængde() {
            ParsedIngredient p = one("ca. salt");
            assertLine(p, null, null, null, null, "Salt", "ca.");
            // "ca." alene er ikke foran noget, så det bliver navnet (uden punktum)
            assertEquals("ca", one("ca.").name());
        }

        @Test
        void caSammenMedAndreNoter() {
            ParsedIngredient p = one("ca. 500 g kartofler, skrællede");
            assertEquals("ca., skrællede", p.note());
        }

        @Test
        void caSomDelAfEtNavnRøresIkke() {
            assertEquals("Cayennepeber", one("1 tsk Cayennepeber").name());
        }

        @Test
        void emojiMidtINavnetBliverIkkeFjernet() {
            ParsedIngredient p = one("2 dl 🥛 mælk");
            assertEquals("🥛 mælk", p.name());
            assertNull(p.itemId());
            assertEquals("Hvidløg", one("2 fed hvidløg 🧄").itemName());
        }

        @Test
        void emojiAleneGiverIngenting() {
            assertTrue(parser.parse("✅\n👉🏽\n🧄🧄").isEmpty());
        }

        @Test
        void emojiForanOverskrift() {
            assertEquals("Sauce", one("🍋 Sauce:\n1 dl mælk").group());
        }

        @Test
        void danskeForkortelserUdenMængdeTolkesIkke() {
            ParsedIngredient p = one("pk koriander");
            assertNull(p.unit());
            assertNull(p.unitLabel());
            assertEquals("pk koriander", p.name());
        }

        @Test
        void nummereringRørerIkkeAlmindeligeMængder() {
            assertAmount("1", one("1. dl mælk").amount());
            assertAmount("1.5", one("1.5 dl mælk").amount());
            assertAmount("1000", one("1.000 g mel").amount());
            // "1) løg" har ingen mængde efter nummeret, så 1 er mængden
            assertLine(one("1) løg"), null, "1", Unit.STK, null, "Løg", null);
        }

        @Test
        void lidtSomEnesteDelBliverIkkeVæk() {
            ParsedIngredient p = one("lidt ekstra");
            assertEquals("ekstra", p.name());
            assertEquals("lidt", p.note());
            assertNull(p.itemId());
        }
    }

    // ---------- Fund fra QA: ønsket tolkning, som parseren endnu ikke giver ----------

    @Nested
    class KendteFejl {

        @Disabled("HUL I REGEL 7: et tillægsord foran varen (\"store\", \"stort\", \"blødt\", \"stødt\", \"frisk\", "
                + "\"lidt\") forhindrer prefix-match, så varen bliver ukendt. Forventet match og tillægsordet som note.")
        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                2 store kartofler         | Kartofler
                1 stort løg               | Løg
                200 g blødt smør          | Smør
                1 tsk. stødt spidskommen  | Spidskommen
                1 pakke frisk koriander   | Koriander
                lidt salt                 | Salt
                """)
        void tillægsordForanVaren(String input, String itemName) {
            assertEquals(itemName, one(input).itemName());
        }

        @Disabled("FEJL (lille): \"salt og peber\" giver kun Salt; peber står i noten og kan ikke kobles til trin. "
                + "Forventet to ingredienser.")
        @ParameterizedTest
        @ValueSource(strings = {"salt og peber", "Salt og peber", "salt & peber", "Salt, peber"})
        void saltOgPeber(String input) {
            List<ParsedIngredient> result = parser.parse(input);
            assertEquals(2, result.size(), () -> result.toString());
            assertEquals("Salt", result.get(0).itemName());
            assertEquals("Peber", result.get(1).itemName());
        }

        @Disabled("FEJL (lille): mængden står efter \"Saft af\"/\"Skal af\". Linjen bliver ukendt uden mængde. "
                + "Forventet ½ STK Citron med note.")
        @ParameterizedTest
        @ValueSource(strings = {"Saft af ½ citron", "Skal af ½ citron"})
        void saftAfCitron(String input) {
            ParsedIngredient p = one(input);
            assertAmount("0.5", p.amount());
            assertEquals("Citron", p.itemName());
        }
    }
}
