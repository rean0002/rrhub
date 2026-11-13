package dk.rrhub.madplan.dto;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Kontroltegn fjernes fra tekst i forespørgslerne, før den valideres og gemmes. Opdigtede data. */
class TextsTest {

    @Test
    void nulOgAndreKontroltegnFjernesFraEnLinje() {
        assertEquals("Testgryde", Texts.singleLine("Test\u0000gry\u0007de\u007F"));
        assertEquals("a b", Texts.singleLine("a\u0085\tb"));
        assertEquals("to linjer", Texts.singleLine(" to\r\nlinjer \u0000"));
    }

    @Test
    void flereLinjerBeholderLinjeskiftOgTab() {
        assertEquals("Tip 1\nTip\t2", Texts.multiLine("\u0000Tip 1\nTip\t2\u001B\n"));
    }

    @Test
    void enligeSurrogaterFjernesMenHeleEmojiBliver() {
        assertEquals("ab", Texts.singleLine("a\uD83Db"));
        assertEquals("ab", Texts.multiLine("a\uDE00b"));
        assertEquals("a🍎b", Texts.singleLine("a\uD83C\uDF4Eb"));
    }

    @Test
    void windowsLinjeskiftBliverTilLf() {
        assertEquals("Tip 1\nTip 2\nTip 3", Texts.multiLine("Tip 1\r\nTip 2\rTip 3\r\n"));
    }

    @Test
    void søgeordRensesOgAfkortesUdenAtDeleEnEmoji() {
        assertNull(Texts.searchQuery(null, 10));
        assertEquals("gryde", Texts.searchQuery("gry\u0000de", 10));
        assertEquals("abc", Texts.searchQuery("abcdef", 3));
        assertEquals("ab", Texts.searchQuery("ab🍎c", 3)); // 🍎 er to tegn i UTF-16 og deles ikke
        assertEquals("ab🍎", Texts.searchQuery("ab🍎c", 4));
    }

    @Test
    void nullOgTomTekst() {
        assertNull(Texts.singleLine(null));
        assertNull(Texts.multiLine(null));
        assertEquals("", Texts.singleLine("\u0000"));
        assertNull(Texts.singleLineOrNull("\u0000 \u0000"));
        assertNull(Texts.multiLineOrNull("\n\u0000\n"));
    }

    @Test
    void usynligeTegnFjernes() {
        assertEquals("Køkkenrulle", Texts.singleLine("Køkken\u200Brulle"));
        assertEquals("Køkkenrulle", Texts.singleLine("\uFEFFKøkken\u2060rulle\u00AD"));
        assertEquals("Opvask", Texts.singleLine("\u202EOp\u200Ev\u200Fask\u2066\u2069\u180E"));
        assertEquals("Tip 1\nTip 2", Texts.multiLine("Tip\u200B 1\n\uFEFFTip 2"));
        assertNull(Texts.singleLineOrNull("\u200B \uFEFF\u2060"));
        assertEquals("Køkkenrulle", new ShoppingListLineRequest("\u200BKøkken\u200Brulle\u200B", null, null).text());
    }

    @Test
    void emojiMedZwjOgVariantvælgereBliver() {
        String technologist = "\uD83D\uDC69\u200D\uD83D\uDCBB"; // 👩‍💻: kvinde + ZWJ + computer
        String family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67"; // 👨‍👩‍👧
        String heart = "\u2764\uFE0F"; // ❤️ med variantvælger 16
        String scotland = "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62\uDB40\uDC73\uDB40\uDC63\uDB40\uDC74\uDB40\uDC7F"; // flag med tag-tegn
        assertEquals("Kok " + technologist, Texts.singleLine("Kok " + technologist));
        assertEquals(family + heart + scotland, Texts.singleLine(family + heart + scotland));
        assertEquals("a\u200Cb", Texts.singleLine("a\u200Cb")); // ZWNJ bruges i nogle sprog
        assertEquals("Kok " + technologist, Texts.singleLine("Kok\u200B " + technologist + "\u200B"));
    }

    @Test
    void danskeBogstaverOgEmojiRøresIkke() {
        assertEquals("Æbleskiver 🍎 ½ dl – »fløde«", Texts.singleLine("Æbleskiver 🍎 ½ dl – »fløde«"));
    }

    @Test
    void opskriftenRensesIDtoerne() {
        RecipeIngredientRequest ingredient = new RecipeIngredientRequest("1 dl\u0000 fløde", "Sau\u0000ce", null,
                BigDecimal.ONE, null, "\u0000", "fløde\u0000", "\u0000", null, null, null);
        assertEquals("1 dl fløde", ingredient.rawText());
        assertEquals("Sauce", ingredient.group());
        assertNull(ingredient.unitLabel());
        assertEquals("fløde", ingredient.name());
        assertNull(ingredient.note());

        RecipeRequest recipe = new RecipeRequest("Test\u0000gryde", 4, "https://example.com/\u0000",
                "Tip\u0000\nNæste tip", List.of(new StepRequest("Rør\u0000 rundt.")), List.of(ingredient));
        assertEquals("Testgryde", recipe.name());
        assertEquals("https://example.com/", recipe.sourceUrl());
        assertEquals("Tip\nNæste tip", recipe.notes());
        assertEquals("Rør rundt.", recipe.steps().get(0).text());

        assertEquals("fløde", new AliasRequest("\u0000fløde").alias());
        ItemRequest item = new ItemRequest("Pisk\u0000efløde", 1, null, null, "\u0000", null);
        assertEquals("Piskefløde", item.name());
        assertNull(item.packageLabel());

        RecipeParseRequest parse = new RecipeParseRequest("Gryde\u0000 | 4", "1 løg\u0000\n2 gulerødder", "Hak\u0000.");
        assertEquals("Gryde | 4", parse.name());
        assertEquals("1 løg\n2 gulerødder", parse.ingredientsText());
        assertEquals("Hak.", parse.stepsText());
    }

    @Test
    void førsteBogstavBliverStort() {
        assertEquals("Guacamole", Texts.capitalized("guacamole"));
        assertEquals("Æblemos", Texts.capitalized("æblemos"));
        assertEquals("", Texts.capitalized(""));
        assertNull(Texts.capitalized(null));
    }
}
