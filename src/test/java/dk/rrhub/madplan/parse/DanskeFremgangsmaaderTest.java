package dk.rrhub.madplan.parse;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Hele kæden trinparser → kobling → fede ord (regel 8-11) på fem opdigtede, men realistiske danske opskrifter,
 * som de ser ud, når de kopieres fra TikTok, madblogs og iPhones Live Text. Kataloget er opdigtet og har
 * aliasser som et rigtigt husstandskatalog. Ingen rigtig opskrift.
 *
 * <p>Tests med {@code @Disabled("FEJL: …")} beskriver det, kokken forventer, men som koden endnu ikke giver.
 * De er fundet ved QA af trin 4b. Den værste fejl er en ingrediens ved et <b>forkert</b> trin (kokken ser en forkert
 * mængde); en manglende kobling er mindre slem, fordi den kan tilføjes med et tryk (trin 6c).
 */
class DanskeFremgangsmaaderTest {

    // ---------- Opdigtet katalog med aliasser ----------

    private static CatalogItemMatcher.Entry item(String text, int id, String itemName) {
        return new CatalogItemMatcher.Entry(text, id, itemName, false);
    }

    private static CatalogItemMatcher.Entry staple(String text, int id, String itemName) {
        return new CatalogItemMatcher.Entry(text, id, itemName, true);
    }

    private static final CatalogItemMatcher CATALOG = new CatalogItemMatcher(List.of(
            item("Løg", 1, "Løg"), item("Hvidløg", 2, "Hvidløg"), item("Olivenolie", 3, "Olivenolie"),
            item("Hakket oksekød", 4, "Hakket oksekød"), item("oksekød", 4, "Hakket oksekød"),
            item("Hakkede tomater", 5, "Hakkede tomater"), item("flåede tomater", 5, "Hakkede tomater"),
            item("Tomatpuré", 6, "Tomatpuré"), item("Oregano", 7, "Oregano"), item("tørret oregano", 7, "Oregano"),
            staple("Salt", 8, "Salt"), staple("Peber", 9, "Peber"),
            item("Pasta", 10, "Pasta"), item("spaghetti", 10, "Pasta"),
            item("Piskefløde", 11, "Piskefløde"), item("fløde", 11, "Piskefløde"),
            item("Parmesan", 12, "Parmesan"),
            item("Kyllingebryst", 13, "Kyllingebryst"), item("kylling", 13, "Kyllingebryst"),
            item("Gulerødder", 14, "Gulerødder"), item("gulerod", 14, "Gulerødder"),
            item("Peberfrugt", 15, "Peberfrugt"), item("rød peberfrugt", 15, "Peberfrugt"),
            item("Karry", 16, "Karry"), item("Smør", 17, "Smør"), item("Kokosmælk", 18, "Kokosmælk"),
            staple("Vand", 19, "Vand"), item("Bouillonterning", 20, "Bouillonterning"),
            item("hønsebouillonterning", 20, "Bouillonterning"),
            item("Ris", 21, "Ris"), item("Koriander", 22, "Koriander"), item("frisk koriander", 22, "Koriander"),
            item("Torskefilet", 23, "Torskefilet"), item("torskefileter", 23, "Torskefilet"),
            item("Citron", 24, "Citron"), item("Rasp", 25, "Rasp"), item("Kartofler", 26, "Kartofler"),
            item("Rosmarin", 27, "Rosmarin"), item("frisk rosmarin", 27, "Rosmarin"),
            item("Hjertesalat", 28, "Hjertesalat"), item("Agurk", 29, "Agurk"),
            item("Cherrytomater", 30, "Cherrytomater"), item("Citronsaft", 31, "Citronsaft"),
            item("Honning", 32, "Honning"), item("Dijonsennep", 33, "Dijonsennep"),
            item("Sukker", 34, "Sukker"), item("Æg", 35, "Æg"), item("Hvedemel", 36, "Hvedemel"),
            item("mel", 36, "Hvedemel"), item("Bagepulver", 37, "Bagepulver"), item("Mælk", 38, "Mælk"),
            item("Flormelis", 39, "Flormelis"),
            item("Svinekød i strimler", 40, "Svinekød i strimler"), item("Broccoli", 41, "Broccoli"),
            item("Sukkerærter", 42, "Sukkerærter"), item("Forårsløg", 43, "Forårsløg"),
            item("Ingefær", 44, "Ingefær"), staple("Olie", 45, "Olie"), item("neutral olie", 45, "Olie"),
            item("Sojasauce", 46, "Sojasauce"), item("soya", 46, "Sojasauce"),
            item("Østerssauce", 47, "Østerssauce"), item("Majsstivelse", 48, "Majsstivelse"),
            item("Risnudler", 49, "Risnudler"), item("Sesamfrø", 50, "Sesamfrø"),
            item("Chiliflager", 51, "Chiliflager"), item("Oliven", 52, "Oliven")));

    // ---------- Fem opdigtede opskrifter ----------

    /** Pasta med kødsauce. Nummereret "1.", Live Text-brud, hashtags og emoji til sidst. */
    static final String PASTA_INGREDIENSER = """
            Kødsauce:
            1 løg
            2 fed hvidløg
            1 spsk olivenolie
            500 g hakket oksekød
            1 dåse hakkede tomater
            2 spsk tomatpuré
            1 tsk tørret oregano
            Salt
            Peber
            Desuden:
            400 g spaghetti
            1 dl piskefløde
            50 g parmesan
            """;
    static final String PASTA_TRIN = """
            1. Hak løget og hvidløget fint. Svits løget i olien
            ved middel varme, til det er blankt.
            2. Tilsæt kødet og brun det godt. Krydr med salt og peber.
            3. Rør tomatpuréen i og lad den stege med i 1 min.
            4. Tilsæt de hakkede tomater og oreganoen. Lad saucen simre i ca.
            20 min.
            5. Kog pastaen efter anvisning på pakken.
            6. Rør fløden i saucen og smag til med salt og peber.
            7. Server med revet parmesan på toppen 🧀

            #pasta #aftensmad #hverdagsmad
            """;
    static final Map<String, String> PASTA_FORVENTET = expected(
            "kødsauce/løg", "Hak løget",
            "kødsauce/hvidløg", "Hak løget",
            "kødsauce/olivenolie", "Hak løget",
            "kødsauce/hakket oksekød", "Tilsæt kødet",
            "kødsauce/hakkede tomater", "Tilsæt de hakkede",
            "kødsauce/tomatpuré", "Rør tomatpuréen",
            "kødsauce/tørret oregano", "Tilsæt de hakkede",
            "kødsauce/salt", "Tilsæt kødet",
            "kødsauce/peber", "Tilsæt kødet",
            "desuden/spaghetti", "Kog pastaen",
            "desuden/piskefløde", "Rør fløden",
            "desuden/parmesan", "Server med revet");

    /** Kyllingegryde i karry med ris. Madblog-stil: afsnit uden nummerering, tip til sidst. */
    static final String GRYDERET_INGREDIENSER = """
            Gryderet:
            600 g kyllingebryst
            1 løg
            2 gulerødder
            1 rød peberfrugt
            2 fed hvidløg
            1 spsk karry
            2 spsk smør
            4 dl kokosmælk
            1 dl vand
            1 hønsebouillonterning
            Salt og peber
            Til servering:
            4 dl ris
            Frisk koriander
            """;
    static final String GRYDERET_TRIN = """
            Skær kyllingen i mundrette stykker. Hak løget og skær gulerødderne og peberfrugten i tern.

            Smelt smørret i en gryde og brun kyllingen. Tag den op.

            Svits løg, gulerødder og hvidløg i gryden i 3-4 minutter. Drys karry over og rør rundt.

            Tilsæt kokosmælk, vand og bouillonterning. Kom kyllingen tilbage i gryden og lad retten simre i
            20 minutter under låg.

            Imens koges risene efter anvisning på posen.

            Smag til med salt og peber, og server gryderetten med ris og frisk koriander.

            Tip: Retten kan sagtens laves dagen før – den bliver kun bedre!
            """;
    static final Map<String, String> GRYDERET_FORVENTET = expected(
            "gryderet/kyllingebryst", "Skær kyllingen",
            "gryderet/løg", "Skær kyllingen",
            "gryderet/gulerødder", "Skær kyllingen",
            "gryderet/rød peberfrugt", "Skær kyllingen",
            "gryderet/hvidløg", "Svits løg",
            "gryderet/karry", "Svits løg",
            "gryderet/smør", "Smelt smørret",
            "gryderet/kokosmælk", "Tilsæt kokosmælk",
            "gryderet/vand", "Tilsæt kokosmælk",
            "gryderet/hønsebouillonterning", "Tilsæt kokosmælk",
            "gryderet/salt", "Smag til",
            "gryderet/peber", "Smag til", // "Salt og peber" er to ingredienser (trin 6g)
            "til servering/ris", "Imens koges",
            "til servering/frisk koriander", "Smag til");

    /** Bagt torsk med kartofler, salat og dressing. "Trin 1:", °F fra en amerikansk opskrift, NB til sidst. */
    static final String FISK_INGREDIENSER = """
            Fisk:
            4 torskefileter
            1 citron
            2 spsk rasp
            25 g smør
            Salt
            Kartofler:
            1 kg kartofler
            2 spsk olivenolie
            1 tsk salt
            Frisk rosmarin
            Salat:
            1 hjertesalat
            1/2 agurk
            200 g cherrytomater
            Dressing:
            3 spsk olivenolie
            1 spsk citronsaft
            1 tsk honning
            1 tsk dijonsennep
            """;
    static final String FISK_TRIN = """
            Trin 1: Forvarm ovnen til 400°F.
            Trin 2: Skær kartoflerne i både og vend dem med olie, salt og rosmarin. Bag dem i 40 min.
            Trin 3: Rasp skallen af citronen og pres saften.
            Trin 4: Læg fisken i et smurt fad, drys med rasp, citronskal og salt, og kom smørret i små klatter ovenpå.
            Trin 5: Bag fisken de sidste 15 min sammen med kartoflerne.
            Trin 6: Rør dressingen sammen.
            Trin 7: Skyl salaten, skær agurken i skiver og halver tomaterne. Vend salaten med dressingen lige inden servering.
            NB: Fisken er færdig, når den lige akkurat skiller.
            """;
    static final Map<String, String> FISK_FORVENTET = expected(
            "fisk/torskefileter", "Læg fisken",
            "fisk/citron", "Rasp skallen",
            "fisk/rasp", "Læg fisken",
            "fisk/smør", "Læg fisken",
            "fisk/salt", "Læg fisken",
            "kartofler/kartofler", "Skær kartoflerne",
            "kartofler/olivenolie", "Skær kartoflerne",
            "kartofler/salt", "Skær kartoflerne",
            "kartofler/frisk rosmarin", "Skær kartoflerne",
            "salat/hjertesalat", "Skyl salaten",
            "salat/agurk", "Skyl salaten",
            "salat/cherrytomater", "Skyl salaten",
            "dressing/olivenolie", "Rør dressingen",
            "dressing/citronsaft", "Rør dressingen",
            "dressing/honning", "Rør dressingen",
            "dressing/dijonsennep", "Rør dressingen");

    /** Citronkage. Keycap-emoji som numre, °F med Celsius ved siden af, smør i dej og til formen. */
    static final String KAGE_INGREDIENSER = """
            Kage:
            200 g smør
            250 g sukker
            4 æg
            250 g hvedemel
            2 tsk bagepulver
            1 dl mælk
            1 økologisk citron, revet skal
            Glasur:
            200 g flormelis
            2 spsk citronsaft
            Til formen:
            Smør
            Rasp
            """;
    static final String KAGE_TRIN = """
            1️⃣ Forvarm ovnen til 350°F (175°C).
            2️⃣ Smør en springform og drys den med rasp.
            3️⃣ Pisk smør og sukker luftigt. Tilsæt æggene ét ad gangen.
            4️⃣ Bland mel og bagepulver og vend det i dejen skiftevis med mælken. Tilsæt revet citronskal.
            5️⃣ Bag kagen i 45-50 min ved 175 grader. Lad den køle af.
            6️⃣ Rør flormelis med citronsaft til en tyk glasur og fordel den over kagen.
            """;
    static final Map<String, String> KAGE_FORVENTET = expected(
            "kage/smør", "Pisk smør",
            "kage/sukker", "Pisk smør",
            "kage/æg", "Pisk smør",
            "kage/hvedemel", "Bland mel",
            "kage/bagepulver", "Bland mel",
            "kage/mælk", "Bland mel",
            "kage/økologisk citron", "Bland mel",
            "glasur/flormelis", "Rør flormelis",
            "glasur/citronsaft", "Rør flormelis",
            "til formen/smør", "Smør en springform",
            "til formen/rasp", "Smør en springform");

    /** Wok med svinekød. Punkttegn "-", Live Text-brud midt i sætninger, emoji til sidst. */
    static final String WOK_INGREDIENSER = """
            Wok:
            400 g svinekød i strimler
            1 rød peberfrugt
            1 broccoli
            150 g sukkerærter
            3 forårsløg
            2 fed hvidløg
            1 stk ingefær (ca. 3 cm)
            2 spsk neutral olie
            Sauce:
            3 spsk soya
            1 spsk østerssauce
            1 spsk sukker
            1 tsk majsstivelse
            1 dl vand
            Til servering:
            250 g risnudler
            Sesamfrø
            Chiliflager
            """;
    static final String WOK_TRIN = """
            - Rør alle ingredienser til saucen sammen i en
            skål og sæt til side.
            - Varm olien op i en wok ved høj varme. Steg kødet
            i 2-3 min, til det har fået farve. Tag det op.
            - Steg broccoli, peberfrugt og sukkerærter i 2 min. Tilsæt hvidløg, ingefær og
            forårsløg og steg yderligere 1 min.
            - Kom kødet tilbage og hæld saucen over. Lad det
            koge, til saucen tykner.
            - Kog risnudlerne efter anvisning på pakken.
            - Server wokken med nudlerne og drys med sesamfrø og chili 🌶️
            """;
    static final Map<String, String> WOK_FORVENTET = expected(
            "wok/svinekød i strimler", "Varm olien",
            "wok/neutral olie", "Varm olien",
            "wok/rød peberfrugt", "Steg broccoli",
            "wok/broccoli", "Steg broccoli",
            "wok/sukkerærter", "Steg broccoli",
            "wok/forårsløg", "Steg broccoli",
            "wok/hvidløg", "Steg broccoli",
            "wok/ingefær", "Steg broccoli",
            "sauce/soya", "Rør alle",
            "sauce/østerssauce", "Rør alle",
            "sauce/sukker", "Rør alle",
            "sauce/majsstivelse", "Rør alle",
            "sauce/vand", "Rør alle",
            "til servering/risnudler", "Kog risnudlerne",
            "til servering/sesamfrø", "Server wokken",
            "til servering/chiliflager", "Server wokken");

    // ---------- Hjælpere ----------

    /**
     * Resultatet af hele kæden for én opskrift. En ingrediens kan være koblet til flere trin; forventningerne og
     * scoren gælder det første trin, hvor kokken tager den frem (og hvor mængden vises).
     */
    record Run(List<ParsedIngredient> ingredients, ParsedSteps parsed, List<List<Integer>> links) {

        List<String> steps() {
            return parsed.steps();
        }

        int index(String key) {
            for (int i = 0; i < ingredients.size(); i++) {
                if (key(ingredients.get(i)).equals(key)) {
                    return i;
                }
            }
            throw new AssertionError("ingen ingrediens med nøglen " + key + " i " + ingredients);
        }

        /** Det første trin, ingrediensen er koblet til, eller null. */
        Integer firstStep(int index) {
            List<Integer> linked = links.get(index);
            return linked.isEmpty() ? null : linked.get(0);
        }

        /** Teksten på det første trin, ingrediensen er koblet til, eller null. */
        String stepOf(String key) {
            Integer s = firstStep(index(key));
            return s == null ? null : steps().get(s);
        }

        int stepStartingWith(String prefix) {
            for (int s = 0; s < steps().size(); s++) {
                if (steps().get(s).startsWith(prefix)) {
                    return s;
                }
            }
            throw new AssertionError("intet trin starter med »" + prefix + "« i " + steps());
        }

        /** De fede ord i trinnet som "nøgle=ord", kun for ingredienser koblet til trinnet (som ved GET). */
        List<String> mentions(int step) {
            String text = steps().get(step);
            List<IngredientMentions.Target> targets = new ArrayList<>();
            for (int i = 0; i < ingredients.size(); i++) {
                if (links.get(i).contains(step)) {
                    targets.add(new IngredientMentions.Target(i, ingredients.get(i).name(), ingredients.get(i).itemName()));
                }
            }
            List<String> out = new ArrayList<>();
            for (IngredientMentions.Mention m : IngredientMentions.find(text, targets)) {
                out.add(key(ingredients.get(m.ingredientKey())) + "=" + text.substring(m.start(), m.end()));
            }
            return out;
        }

        /** Træf, fejlkoblinger og manglende koblinger mod det, kokken forventer. */
        Score score(Map<String, String> expected) {
            assertEquals(expected.size(), ingredients.size(), "forventningen skal dække alle ingredienser");
            int correct = 0;
            int wrong = 0;
            int missing = 0;
            for (Map.Entry<String, String> e : expected.entrySet()) {
                Integer actual = firstStep(index(e.getKey()));
                Integer want = e.getValue() == null ? null : stepStartingWith(e.getValue());
                if (java.util.Objects.equals(actual, want)) {
                    correct++;
                } else if (actual == null) {
                    missing++;
                } else {
                    wrong++;
                }
            }
            return new Score(ingredients.size(), correct, wrong, missing);
        }
    }

    record Score(int total, int correct, int wrong, int missing) {
    }

    static String key(ParsedIngredient p) {
        String group = p.group() == null ? "" : p.group().toLowerCase(Locale.ROOT) + "/";
        return group + (p.name() == null ? "" : p.name().toLowerCase(Locale.ROOT));
    }

    static Map<String, String> expected(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }

    static Run run(String ingredientsText, String stepsText) {
        List<ParsedIngredient> ingredients = new IngredientParser(CATALOG).parse(ingredientsText);
        ParsedSteps parsed = new StepParser().parse(stepsText);
        return new Run(ingredients, parsed, StepLinker.link(ingredients, parsed.steps(), CATALOG.namesByItemId()));
    }

    static void assertLinked(Run run, String key, String stepPrefix) {
        String actual = run.stepOf(key);
        if (stepPrefix == null) {
            assertNull(actual, key + " burde ikke være koblet");
        } else {
            assertTrue(actual != null && actual.startsWith(stepPrefix),
                    () -> key + ": forventede trinnet »" + stepPrefix + "…«, fik »" + actual + "«");
        }
    }

    // ---------- Samlet kvalitet ----------

    @Nested
    class SamletKvalitet {

        /**
         * Værn mod tilbagefald. Målt ved QA af trin 4b: 52 af 68 rigtige (76 %), 9 forkerte (13 %), 7 mangler (10 %).
         * Efter rettelse af fejl 1-6: 63 af 68 rigtige (93 %), 0 forkerte, 5 mangler ("kødet" for hakket oksekød,
         * "olien" for olivenolie, "fisken" for torskefileter, "kødet" for svinekød i strimler og "chili" for
         * chiliflager). De kan tilføjes med et tryk i forhåndsvisningen.
         */
        @Test
        void træfOgFejlkoblingerPåDeFemOpskrifter() {
            Score[] scores = {
                    run(PASTA_INGREDIENSER, PASTA_TRIN).score(PASTA_FORVENTET),
                    run(GRYDERET_INGREDIENSER, GRYDERET_TRIN).score(GRYDERET_FORVENTET),
                    run(FISK_INGREDIENSER, FISK_TRIN).score(FISK_FORVENTET),
                    run(KAGE_INGREDIENSER, KAGE_TRIN).score(KAGE_FORVENTET),
                    run(WOK_INGREDIENSER, WOK_TRIN).score(WOK_FORVENTET)};
            int total = 0;
            int correct = 0;
            int wrong = 0;
            for (Score s : scores) {
                total += s.total();
                correct += s.correct();
                wrong += s.wrong();
            }
            assertEquals(69, total); // 68 + peber fra "Salt og peber" (trin 6g)
            assertTrue(correct >= 64, "træf faldt: " + correct + " af " + total);
            assertEquals(0, wrong, "fejlkoblinger: " + wrong + " af " + total);
        }

        @Test
        void kagenRammerAlle11UdenFejlkoblinger() {
            Score s = run(KAGE_INGREDIENSER, KAGE_TRIN).score(KAGE_FORVENTET);
            assertEquals(11, s.correct(), s.toString());
            assertEquals(0, s.wrong(), s.toString());
        }

        @Test
        void ingenFejlkoblingerIWokken() {
            assertEquals(0, run(WOK_INGREDIENSER, WOK_TRIN).score(WOK_FORVENTET).wrong());
        }
    }

    // ---------- Pasta ----------

    @Nested
    class Pasta {

        private final Run run = run(PASTA_INGREDIENSER, PASTA_TRIN);

        @Test
        void nummereringLiveTextOgHashtags() {
            assertEquals("Hak løget og hvidløget fint. Svits løget i olien ved middel varme, til det er blankt.",
                    run.steps().get(0));
            assertEquals("Server med revet parmesan på toppen 🧀", run.steps().get(run.steps().size() - 1));
            assertTrue(run.steps().stream().noneMatch(s -> s.contains("#")), run.steps().toString());
            assertNull(run.parsed().notes());
        }

        @Test
        void koblerDeNævnteIngredienser() {
            assertLinked(run, "kødsauce/løg", "Hak løget");
            assertLinked(run, "kødsauce/hvidløg", "Hak løget");
            assertLinked(run, "kødsauce/tomatpuré", "Rør tomatpuréen");
            assertLinked(run, "kødsauce/tørret oregano", "Tilsæt de hakkede");
            assertLinked(run, "kødsauce/salt", "Tilsæt kødet");
            assertLinked(run, "kødsauce/peber", "Tilsæt kødet");
            assertLinked(run, "desuden/parmesan", "Server med revet");
        }

        @Test
        void varensKatalognavnFangerPastaen() {
            // "spaghetti" er et alias for varen "Pasta", og katalognavnet bruges også
            assertLinked(run, "desuden/spaghetti", "Kog pastaen");
            assertEquals(List.of("desuden/spaghetti=pastaen"), run.mentions(run.stepStartingWith("Kog pastaen")));
        }

        @Test
        void fedeOrdIFørsteTrin() {
            assertEquals(List.of("kødsauce/løg=løget", "kødsauce/hvidløg=hvidløget", "kødsauce/løg=løget"),
                    run.mentions(0));
        }

        @Test
        void andreOrdEndIListenKoblesIkke() {
            // "kødet" og "olien" står ikke som navn, katalognavn eller alias: mangler (kan tilføjes i 6c).
            // "fløden" er et alias for Piskefløde og kobles (se aliasFangerFløden)
            assertLinked(run, "kødsauce/hakket oksekød", null);
            assertLinked(run, "kødsauce/olivenolie", null);
        }

        @Test
        void hakkedeTomaterKoblesTilTrinnetMedTomaterne() {
            assertLinked(run, "kødsauce/hakkede tomater", "Tilsæt de hakkede");
        }

        @Test
        void tomatpuréenErIkkeFedSomTomater() {
            assertEquals(List.of("kødsauce/tomatpuré=tomatpuréen"), run.mentions(run.stepStartingWith("Rør tomatpuréen")));
        }

        @Test
        void forkortelseISlutningenAfLinjenDelerIkkeTrinnet() {
            assertEquals(7, run.steps().size(), run.steps().toString());
            assertTrue(run.steps().get(3).endsWith("simre i ca. 20 min."), run.steps().get(3));
        }

        @Test
        void aliasFangerFløden() {
            assertLinked(run, "desuden/piskefløde", "Rør fløden");
        }
    }

    // ---------- Gryderet ----------

    @Nested
    class Gryderet {

        private final Run run = run(GRYDERET_INGREDIENSER, GRYDERET_TRIN);

        @Test
        void afsnitBlivTrinOgTipBlivNote() {
            assertEquals("Retten kan sagtens laves dagen før – den bliver kun bedre!", run.parsed().notes());
            assertEquals("Smelt smørret i en gryde og brun kyllingen. Tag den op.", run.steps().get(1));
        }

        @Test
        void koblerDeNævnteIngredienser() {
            assertLinked(run, "gryderet/løg", "Skær kyllingen");
            assertLinked(run, "gryderet/gulerødder", "Skær kyllingen");
            assertLinked(run, "gryderet/rød peberfrugt", "Skær kyllingen");
            assertLinked(run, "gryderet/smør", "Smelt smørret");
            assertLinked(run, "gryderet/hvidløg", "Svits løg");
            assertLinked(run, "gryderet/karry", "Svits løg");
            assertLinked(run, "gryderet/kokosmælk", "Tilsæt kokosmælk");
            assertLinked(run, "gryderet/vand", "Tilsæt kokosmælk");
            assertLinked(run, "gryderet/hønsebouillonterning", "Tilsæt kokosmælk");
            assertLinked(run, "til servering/ris", "Imens koges");
            assertLinked(run, "til servering/frisk koriander", "Smag til");
        }

        @Test
        void fedeOrdMedÆøåOgToOrdsnavn() {
            assertEquals(List.of("gryderet/smør=smørret"), run.mentions(run.stepStartingWith("Smelt smørret")));
            // Risene koges i et tidligere trin, men "server … med ris" nævner dem igen, så de er også koblet her
            assertEquals(List.of("gryderet/salt=salt", "gryderet/peber=peber", "til servering/ris=ris",
                            "til servering/frisk koriander=frisk koriander"),
                    run.mentions(run.stepStartingWith("Smag til")));
        }

        @Test
        void sammeIngrediensVedAlleTrinDerNævnerDen() {
            List<Integer> kylling = run.links().get(run.index("gryderet/kyllingebryst"));
            assertEquals(List.of(run.stepStartingWith("Skær kyllingen"), run.stepStartingWith("Smelt smørret"),
                    run.stepStartingWith("Tilsæt kokosmælk")), kylling);
            assertEquals(List.of(run.stepStartingWith("Imens koges"), run.stepStartingWith("Smag til")),
                    run.links().get(run.index("til servering/ris")));
        }

        @Test
        void kyllingIkkeVedServeringstrinnet() {
            String step = run.stepOf("gryderet/kyllingebryst");
            assertTrue(step == null || step.startsWith("Skær kyllingen"), step);
        }

        @Test
        void brudForanEtTalSætterLinjerneSammen() {
            assertTrue(run.steps().stream().anyMatch(s -> s.endsWith("lad retten simre i 20 minutter under låg.")),
                    run.steps().toString());
        }
    }

    // ---------- Fisk ----------

    @Nested
    class Fisk {

        private final Run run = run(FISK_INGREDIENSER, FISK_TRIN);

        @Test
        void trinOrdFahrenheitOgNb() {
            assertEquals("Forvarm ovnen til 205 °C.", run.steps().get(0));
            assertEquals(7, run.steps().size());
            assertEquals("Fisken er færdig, når den lige akkurat skiller.", run.parsed().notes());
        }

        @Test
        void sammeVareIToGrupperGårTilGruppenMedFlestTræf() {
            // "salt" står i Fisk og Kartofler. Trin 2 nævner også kartofler og rosmarin, så det er kartoflernes salt
            assertLinked(run, "kartofler/salt", "Skær kartoflerne");
            assertLinked(run, "fisk/salt", "Læg fisken");
            assertLinked(run, "fisk/smør", "Læg fisken");
            assertLinked(run, "fisk/citron", "Rasp skallen");
        }

        @Test
        void gruppenavnIBestemtFormKoblerHeleGruppen() {
            for (String k : List.of("salat/hjertesalat", "salat/agurk", "salat/cherrytomater")) {
                assertLinked(run, k, "Skyl salaten");
            }
            for (String k : List.of("dressing/olivenolie", "dressing/citronsaft", "dressing/honning",
                    "dressing/dijonsennep")) {
                assertLinked(run, k, "Rør dressingen");
            }
            // Ingen af dressingens ord står i teksten, så intet er fedt; de vises i listen under trinnet
            assertEquals(List.of(), run.mentions(run.stepStartingWith("Rør dressingen")));
        }

        @Test
        void verbetRaspErIkkeIngrediensenRasp() {
            assertLinked(run, "fisk/rasp", "Læg fisken");
        }

        @Test
        @Disabled("MANGLER (lille): \"fisken\" kobler ikke torskefileter (olivenolien kommer nu med gruppen Kartofler)")
        void fiskenOgOlien() {
            assertLinked(run, "fisk/torskefileter", "Læg fisken");
            assertLinked(run, "kartofler/olivenolie", "Skær kartoflerne");
        }
    }

    // ---------- Kage ----------

    @Nested
    class Kage {

        private final Run run = run(KAGE_INGREDIENSER, KAGE_TRIN);

        @Test
        void keycapNumreOgCelsiusVedSidenAf() {
            assertEquals("Forvarm ovnen til 175°C.", run.steps().get(0));
            assertEquals("Smør en springform og drys den med rasp.", run.steps().get(1));
            assertEquals("Bag kagen i 45-50 min ved 175 grader. Lad den køle af.", run.steps().get(4));
            assertEquals(6, run.steps().size());
        }

        @Test
        void smørTilFormenOgSmørIDejenKommerHverTilSitTrin() {
            // Trin 2 nævner også rasp, så gruppen "Til formen" vinder smørret
            assertLinked(run, "til formen/smør", "Smør en springform");
            assertLinked(run, "til formen/rasp", "Smør en springform");
            assertLinked(run, "kage/smør", "Pisk smør");
        }

        @Test
        void dejOgGlasur() {
            assertLinked(run, "kage/sukker", "Pisk smør");
            assertLinked(run, "kage/æg", "Pisk smør");
            assertLinked(run, "kage/bagepulver", "Bland mel");
            assertLinked(run, "kage/mælk", "Bland mel");
            assertLinked(run, "kage/økologisk citron", "Bland mel");
            assertLinked(run, "glasur/flormelis", "Rør flormelis");
            assertLinked(run, "glasur/citronsaft", "Rør flormelis");
        }

        @Test
        void fedeOrdIDejtrinnet() {
            assertEquals(List.of("kage/smør=smør", "kage/sukker=sukker", "kage/æg=æggene"),
                    run.mentions(run.stepStartingWith("Pisk smør")));
            assertEquals(List.of("kage/bagepulver=bagepulver", "kage/mælk=mælken", "kage/økologisk citron=citronskal"),
                    run.mentions(run.stepStartingWith("Bland mel")));
        }

        @Test
        void smørFormenUdenRaspGiverIkkeDejensSmør() {
            Run r = run("Kage:\n200 g smør\n250 g sukker\nTil formen:\nSmør\n",
                    "1. Smør en springform.\n2. Pisk smør og sukker luftigt.");
            assertLinked(r, "kage/smør", "Pisk smør");
        }

        @Test
        void aliasFangerMel() {
            assertLinked(run, "kage/hvedemel", "Bland mel");
        }
    }

    // ---------- Wok ----------

    @Nested
    class Wok {

        private final Run run = run(WOK_INGREDIENSER, WOK_TRIN);

        @Test
        void punkttegnOgLiveText() {
            assertEquals("Rør alle ingredienser til saucen sammen i en skål og sæt til side.", run.steps().get(0));
            assertEquals("Steg broccoli, peberfrugt og sukkerærter i 2 min. Tilsæt hvidløg, ingefær og forårsløg "
                    + "og steg yderligere 1 min.", run.steps().get(2));
            assertEquals(6, run.steps().size());
        }

        @Test
        void tilSaucenKoblerHeleSaucegruppen() {
            for (String k : List.of("sauce/soya", "sauce/østerssauce", "sauce/sukker", "sauce/majsstivelse",
                    "sauce/vand")) {
                assertLinked(run, k, "Rør alle");
            }
            assertLinked(run, "til servering/risnudler", "Kog risnudlerne");
            assertLinked(run, "til servering/sesamfrø", "Server wokken");
            assertLinked(run, "wok/neutral olie", "Varm olien");
        }

        @Test
        void grøntsagerneKoblesTilStegeTrinnet() {
            for (String k : List.of("wok/rød peberfrugt", "wok/broccoli", "wok/sukkerærter", "wok/forårsløg",
                    "wok/hvidløg", "wok/ingefær")) {
                assertLinked(run, k, "Steg broccoli");
            }
        }
    }

    // ---------- Falske træf, der giver forkerte trin ----------

    @Nested
    class FalskeTræf {

        @Test
        void kortNavnMatcherIkkeEtAndetOrd() {
            // "ris" må ikke ramme "risnudlerne", "løg" ikke "hvidløget"
            Run r = run("1 dl ris\n1 løg\n", "1. Kog risnudlerne og hak hvidløget.\n2. Kog risen og hak løget.");
            assertLinked(r, "ris", "Kog risen");
            assertLinked(r, "løg", "Kog risen");
        }

        @Test
        void peberErIkkePeberfrugt() {
            Run r = run("1 rød peberfrugt\nPeber\n",
                    "1. Skær peberfrugten i tern.\n2. Krydr med salt og peber.");
            assertLinked(r, "rød peberfrugt", "Skær peberfrugten");
            assertLinked(r, "peber", "Krydr med");
        }

        @Test
        void sukkerErIkkeSukkerærter() {
            Run r = run("100 g sukkerærter\n1 spsk sukker\n",
                    "1. Steg sukkerærterne i 2 min.\n2. Drys med sukker.");
            assertLinked(r, "sukker", "Drys med sukker");
        }

        @Test
        void olieErIkkeOliven() {
            Run r = run("100 g oliven\n2 spsk olie\n", "1. Hak olivenerne.\n2. Varm olien op.");
            assertLinked(r, "olie", "Varm olien");
        }

        @Test
        void sammensatteOrdMedNavnetFørstErRigtigeTræf() {
            // Den anden side af reglen: "smørret", "kartoflerne", "citronskal" og "gulerødderne" skal fanges
            Run r = run("25 g smør\n1 kg kartofler\n1 citron\n2 gulerødder\n",
                    "1. Smelt smørret.\n2. Kog kartoflerne.\n3. Riv citronskal.\n4. Skræl gulerødderne.");
            assertLinked(r, "smør", "Smelt");
            assertLinked(r, "kartofler", "Kog");
            assertLinked(r, "citron", "Riv");
            assertLinked(r, "gulerødder", "Skræl");
        }
    }

    // ---------- Trinparseren på rodet input ----------

    @Nested
    class Trinformer {

        private final StepParser parser = new StepParser();

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                1. Hak løget.            | Hak løget.
                1) Hak løget.            | Hak løget.
                1 - Hak løget.           | Hak løget.
                Trin 1: Hak løget.       | Hak løget.
                Trin 1. Hak løget.       | Hak løget.
                Step 1 - Hak løget.      | Hak løget.
                1️⃣ Hak løget.            | Hak løget.
                • Hak løget.             | Hak løget.
                👉 Hak løget.            | Hak løget.
                🔥 1. Hak løget.         | Hak løget.
                1.5 dl fløde i gryden.   | 1.5 dl fløde i gryden.
                2-3 minutter mere.       | 2-3 minutter mere.
                """)
        void nummereringOgPunkttegnFjernes(String input, String expected) {
            assertEquals(List.of(expected), parser.parse(input).steps());
        }

        @Test
        void trinOrdPåEgenLinjeOgTomLinje() {
            assertEquals(List.of("Hak løget.", "Svits det."),
                    parser.parse("Trin 1\nHak løget.\n\nTrin 2\nSvits det.").steps());
        }

        @Test
        void tipMedEmojiOgFlereTips() {
            ParsedSteps p = parser.parse("1. Bag kagen.\n💡 Tip: Brug gerne smør.\n\nNB: Kan fryses.\n2. Pynt kagen.");
            assertEquals(List.of("Bag kagen.", "Pynt kagen."), p.steps());
            assertEquals("Brug gerne smør.\nKan fryses.", p.notes());
        }

        @Test
        void kunHashtagsFjernes() {
            assertEquals(List.of("Server varm."), parser.parse("Server varm.\n#aftensmad #nemt #fyp").steps());
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', textBlock = """
                Forvarm ovnen til 400°F.          | Forvarm ovnen til 205 °C.
                Forvarm ovnen til 350 F.          | Forvarm ovnen til 175 °C.
                Bag ved 375-400 °F i 20 min.      | Bag ved 190-205 °C i 20 min.
                Bag ved 425 grader F.             | Bag ved 220 °C.
                Bag ved 350°F (180°C) i 1 time.   | Bag ved 180°C i 1 time.
                Bag i 25 min ved 180 grader.      | Bag i 25 min ved 180 grader.
                """)
        void fahrenheitIDanskeTrin(String input, String expected) {
            assertEquals(List.of(expected), parser.parse(input).steps());
        }

        @Test
        void nummereringMedSkråstreg() {
            assertEquals(List.of("Hak løget."), parser.parse("1/ Hak løget.").steps());
        }

        @Test
        void hashtagsISlutningenAfEtTrin() {
            assertEquals(List.of("Velbekomme!"), parser.parse("Velbekomme! #pasta #nemt").steps());
        }
    }

    // ---------- Fede ord ----------

    @Nested
    class FedeOrd {

        @Test
        void emojiFørOrdetFlytterIkkePositionen() {
            String text = "Steg 🧅🔥 løget og Æggene i smørret 🧈.";
            List<IngredientMentions.Mention> m = IngredientMentions.find(text, List.of(
                    new IngredientMentions.Target(0, "løg", "Løg"),
                    new IngredientMentions.Target(1, "æg", "Æg"),
                    new IngredientMentions.Target(2, "smør", "Smør")));
            assertEquals(3, m.size(), m.toString());
            assertEquals("løget", text.substring(m.get(0).start(), m.get(0).end()));
            assertEquals("Æggene", text.substring(m.get(1).start(), m.get(1).end()));
            assertEquals("smørret", text.substring(m.get(2).start(), m.get(2).end()));
        }

        @Test
        void aldrigOverlapIDeFemOpskrifter() {
            List<Run> runs = List.of(run(PASTA_INGREDIENSER, PASTA_TRIN), run(GRYDERET_INGREDIENSER, GRYDERET_TRIN),
                    run(FISK_INGREDIENSER, FISK_TRIN), run(KAGE_INGREDIENSER, KAGE_TRIN),
                    run(WOK_INGREDIENSER, WOK_TRIN));
            for (Run r : runs) {
                for (int s = 0; s < r.steps().size(); s++) {
                    String text = r.steps().get(s);
                    List<IngredientMentions.Target> targets = new ArrayList<>();
                    for (int i = 0; i < r.ingredients().size(); i++) {
                        targets.add(new IngredientMentions.Target(i, r.ingredients().get(i).name(),
                                r.ingredients().get(i).itemName()));
                    }
                    int lastEnd = -1;
                    for (IngredientMentions.Mention m : IngredientMentions.find(text, targets)) {
                        if (m.start() < lastEnd || m.start() >= m.end() || m.end() > text.length()) {
                            fail("overlap eller ugyldig position " + m + " i »" + text + "«");
                        }
                        // Et fedt ord starter og slutter ved en ordgrænse
                        assertTrue(m.start() == 0 || !Character.isLetterOrDigit(text.codePointBefore(m.start())), text);
                        assertTrue(m.end() == text.length() || !Character.isLetterOrDigit(text.codePointAt(m.end())), text);
                        lastEnd = m.end();
                    }
                }
            }
        }

        @Test
        void længsteTræfVinderOgOrdeneDeles() {
            String text = "Tilsæt de hakkede tomater og cherrytomater.";
            List<IngredientMentions.Mention> m = IngredientMentions.find(text, List.of(
                    new IngredientMentions.Target(0, "hakkede tomater", "Hakkede tomater"),
                    new IngredientMentions.Target(1, "cherrytomater", "Cherrytomater")));
            assertEquals(List.of(new IngredientMentions.Mention(0, 10, 25), new IngredientMentions.Mention(1, 29, 42)), m);
        }

        @Test
        void heltNavnSlårStamme() {
            String text = "Tilsæt de hakkede tomater og tomatpuréen.";
            List<IngredientMentions.Mention> m = IngredientMentions.find(text, List.of(
                    new IngredientMentions.Target(0, "hakkede tomater", "Hakkede tomater"),
                    new IngredientMentions.Target(1, "tomatpuré", "Tomatpuré")));
            assertEquals(List.of(new IngredientMentions.Mention(0, 10, 25), new IngredientMentions.Mention(1, 29, 40)), m);
        }
    }
}
