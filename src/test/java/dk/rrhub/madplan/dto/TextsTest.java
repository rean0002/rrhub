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
    void danskeBogstaverOgEmojiRøresIkke() {
        assertEquals("Æbleskiver 🍎 ½ dl – »fløde«", Texts.singleLine("Æbleskiver 🍎 ½ dl – »fløde«"));
    }

    @Test
    void opskriftenRensesIDtoerne() {
        RecipeIngredientRequest ingredient = new RecipeIngredientRequest("1 dl\u0000 fløde", "Sau\u0000ce", null,
                BigDecimal.ONE, null, "\u0000", "fløde\u0000", "\u0000", null, null);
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
}
