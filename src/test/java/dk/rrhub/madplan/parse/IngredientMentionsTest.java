package dk.rrhub.madplan.parse;

import dk.rrhub.madplan.parse.IngredientMentions.Mention;
import dk.rrhub.madplan.parse.IngredientMentions.Target;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fede mængder i trinteksten ({@code steps[].mentions}) og ord-reglen fra regel 11. Opdigtede data. */
class IngredientMentionsTest {

    private static List<String> mentioned(String text, List<Mention> mentions) {
        return mentions.stream().map(m -> m.ingredientKey() + ":" + text.substring(m.start(), m.end())).toList();
    }

    @Test
    void positionerneErRigtige() {
        String text = "Bland mayo med gochujang og soya.";
        List<Mention> mentions = IngredientMentions.find(text, List.of(
                new Target(0, "mayo", "Mayonnaise"),
                new Target(1, "gochujang", null),
                new Target(2, "soya", "Sojasauce")));
        assertEquals(List.of(new Mention(0, 6, 10), new Mention(1, 15, 24), new Mention(2, 28, 32)), mentions);
    }

    @Test
    void bøjningerFårHeleOrdet() {
        String text = "Skær agurken, andelårene og løgene. Kom risen og æggene i.";
        List<Mention> mentions = IngredientMentions.find(text, List.of(
                new Target(10, "agurk", null),
                new Target(11, "andelår", null),
                new Target(12, "løg", null),
                new Target(13, "Kogte ris", null),
                new Target(14, "æg", null)));
        assertEquals(List.of("10:agurken", "11:andelårene", "12:løgene", "13:risen", "14:æggene"),
                mentioned(text, mentions));
    }

    @Test
    void storeOgSmåBogstaverOgÆøå() {
        String text = "ØLLET hældes over FORÅRSLØGENE og Ålen.";
        List<Mention> mentions = IngredientMentions.find(text, List.of(
                new Target(1, "øl", null), new Target(2, "Forårsløg", null), new Target(3, "ål", null)));
        assertEquals(List.of("1:ØLLET", "2:FORÅRSLØGENE", "3:Ålen"), mentioned(text, mentions));
    }

    @Test
    void varensNavnOgNavnetsSidsteOrd() {
        String text = "Dryp sojasaucen over, og drys farinen på.";
        List<Mention> mentions = IngredientMentions.find(text, List.of(
                new Target(0, "soya", "Sojasauce"), new Target(1, "brun farin", "Brun farin")));
        assertEquals(List.of("0:sojasaucen", "1:farinen"), mentioned(text, mentions));
    }

    @Test
    void længsteTræfVinderOgDerErIngenOverlap() {
        String text = "Smelt brun farin og farin.";
        List<Mention> mentions = IngredientMentions.find(text, List.of(
                new Target(0, "farin", null), new Target(1, "brun farin", null)));
        assertEquals(List.of("1:brun farin", "0:farin"), mentioned(text, mentions));
        for (int i = 1; i < mentions.size(); i++) {
            assertTrue(mentions.get(i - 1).end() <= mentions.get(i).start(), "overlap");
        }
    }

    @Test
    void vedSammeLængdeVinderDenFørsteIngrediens() {
        List<Mention> mentions = IngredientMentions.find("Tilsæt soya.", List.of(
                new Target(5, "soya", null), new Target(6, "soya", null)));
        assertEquals(List.of(new Mention(5, 7, 11)), mentions);
    }

    @Test
    void sammeIngrediensFlereGange() {
        String text = "Kom halvdelen af soyaen i, og resten af soyaen til sidst.";
        assertEquals(List.of("0:soyaen", "0:soyaen"), mentioned(text, IngredientMentions.find(text,
                List.of(new Target(0, "soya", null)))));
    }

    @Test
    void bindestregDelerOrd() {
        String text = "Server med chili-mayoen.";
        assertEquals(List.of("0:mayoen"), mentioned(text, IngredientMentions.find(text,
                List.of(new Target(0, "mayo", null)))));
    }

    @Test
    void ingenTargetsEllerTomTekst() {
        assertTrue(IngredientMentions.find("Bland.", List.of()).isEmpty());
        assertTrue(IngredientMentions.find("", List.of(new Target(0, "mel", null))).isEmpty());
        assertTrue(IngredientMentions.find(null, List.of(new Target(0, "mel", null))).isEmpty());
        assertTrue(IngredientMentions.find("Bland.", List.of(new Target(0, null, null), new Target(1, "", ""))).isEmpty());
    }

    @Test
    void emojiFørOrdetGiverRigtigePositioner() {
        String text = "🔥 Steg løget.";
        List<Mention> mentions = IngredientMentions.find(text, List.of(new Target(0, "løg", null)));
        assertEquals(List.of("0:løget"), mentioned(text, mentions));
    }

    @Test
    void madverbumBliverIkkeFedtMenNavnetGør() {
        String text = "Smør en form. Pisk smør og sukker. Smør og mel blandes. Rasp skallen, og drys med rasp.";
        List<Mention> mentions = IngredientMentions.find(text, List.of(
                new Target(0, "smør", null), new Target(1, "rasp", null)));
        assertEquals(List.of("0:smør", "0:Smør", "1:rasp"), mentioned(text, mentions));
    }

    @Test
    void bøjetMadverbumErIngrediensen() {
        String text = "Smørret smeltes.";
        assertEquals(List.of("0:Smørret"), mentioned(text, IngredientMentions.find(text,
                List.of(new Target(0, "smør", null)))));
    }

    @Test
    void aliasserBliverFede() {
        String text = "Pisk fløden stiv.";
        assertEquals(List.of("0:fløden"), mentioned(text, IngredientMentions.find(text,
                List.of(new Target(0, "piskefløde", "Piskefløde", List.of("Piskefløde", "fløde"))))));
    }

    @Test
    void kendtLængereNavnSlårKortNavn() {
        String text = "Skær peberfrugten og drys med peber.";
        assertEquals(List.of("0:peber"), mentioned(text, IngredientMentions.find(text,
                List.of(new Target(0, "peber", "Peber")), List.of("Peberfrugt"))));
        // Uden kataloget kendes peberfrugt ikke, og så er det et sammensat ord med peber først
        assertEquals(2, IngredientMentions.find(text, List.of(new Target(0, "peber", "Peber"))).size());
    }

    @Test
    void heltNavnSlårStammeVedSammeLængde() {
        // "tomaten" er både stammen af "tomater" og hele navnet "tomat"; hele navnet vinder, selv om det står sidst
        String text = "Skær tomaten.";
        assertEquals(List.of("1:tomaten"), mentioned(text, IngredientMentions.find(text, List.of(
                new Target(0, "tomater", null), new Target(1, "tomat", null)))));
    }

    // ---------- Ord-reglen ----------

    @ParameterizedTest
    @CsvSource({
            "agurken, agurk, true",
            "andelårene, andelår, true",
            "løgene, løg, true",
            "løget, løg, true",
            "løg, løg, true",
            "hvidløg, løg, false",
            "løgsuppe, løg, false",
            "risen, ris, true",
            "rispapir, ris, false",
            "melet, mel, true",
            "melis, mel, false",
            "æggene, æg, true",
            "ægget, æg, true",
            "ægte, æg, false",
            "tomaten, tomater, true",
            "tomaterne, tomater, true",
            "tomatpuréen, tomater, false",
            "peberfrugten, peber, true",
            "citronskal, citron, true",
            "smørret, smør, true",
            "wokken, wok, true",
            "kartoflen, kartofler, true",
            "sukkeret, sukker, true",
            "agurkesalat, agurk, true",
            "agurk, agurken, false",
            "vandet, vand, true",
            "olie, olie, true"})
    void ordReglen(String word, String name, boolean expected) {
        assertEquals(expected, IngredientMentions.matchesWord(word, name));
    }

    @Test
    void ingenKatastrofalBacktracking() {
        String text = "soya ".repeat(2_000);
        List<Target> targets = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            targets.add(new Target(i, "soya sauce nummer " + i, "Soya"));
        }
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> IngredientMentions.find(text, targets));
    }
}
