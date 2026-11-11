package dk.rrhub.madplan.parse;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Matchning mod kataloget i hukommelsen. Alle varer er opdigtede. */
class CatalogItemMatcherTest {

    private final CatalogItemMatcher matcher = new CatalogItemMatcher(List.of(
            new CatalogItemMatcher.Entry("Brun", 1, "Brun", false),
            new CatalogItemMatcher.Entry("Brun farin", 2, "Brun farin", false),
            new CatalogItemMatcher.Entry("Vand", 3, "Vand", true),
            new CatalogItemMatcher.Entry("soya", 4, "Sojasauce", false),
            new CatalogItemMatcher.Entry("Sojasauce", 4, "Sojasauce", false)));

    private Optional<ItemMatcher.ItemMatch> match(String... words) {
        return matcher.longestPrefixMatch(List.of(words));
    }

    @Test
    void længstePrefixVinder() {
        ItemMatcher.ItemMatch m = match("brun", "farin", "lys").orElseThrow();
        assertEquals(2, m.itemId());
        assertEquals(2, m.wordCount());

        ItemMatcher.ItemMatch shorter = match("brun", "ris").orElseThrow();
        assertEquals(1, shorter.itemId());
        assertEquals(1, shorter.wordCount());
    }

    @Test
    void aliasGiverKatalognavnet() {
        ItemMatcher.ItemMatch m = match("Soya").orElseThrow();
        assertEquals(4, m.itemId());
        assertEquals("Sojasauce", m.itemName());
    }

    @Test
    void aliasMatchFortællerHvilketAlias() {
        CatalogItemMatcher withIds = new CatalogItemMatcher(List.of(
                new CatalogItemMatcher.Entry("Sojasauce", 4, "Sojasauce", false),
                new CatalogItemMatcher.Entry(" Soya ", 4, "Sojasauce", false, 40)));
        ItemMatcher.ItemMatch byAlias = withIds.longestPrefixMatch(List.of("SOYA", "lys")).orElseThrow();
        assertEquals(40, byAlias.aliasId());
        assertEquals("Soya", byAlias.alias());

        ItemMatcher.ItemMatch byName = withIds.longestPrefixMatch(List.of("sojasauce")).orElseThrow();
        assertNull(byName.aliasId());
        assertNull(byName.alias());
    }

    @Test
    void storeOgSmåBogstaverErLigegyldige() {
        assertEquals(2, match("BRUN", "Farin").orElseThrow().itemId());
        assertEquals(3, match("vAND").orElseThrow().itemId());
    }

    @Test
    void basisvareFølgerMed() {
        assertTrue(match("Vand", "til", "kødet").orElseThrow().staple());
    }

    @Test
    void tegnsætningTilSidstIgnoreres() {
        assertEquals(3, match("Vand.").orElseThrow().itemId());
    }

    @Test
    void kunHeleOrdMatcher() {
        assertTrue(match("vandmelon").isEmpty());
        assertTrue(match("farin").isEmpty());
        assertTrue(match("brunfarin").isEmpty());
    }

    @Test
    void førsteForekomstVinderVedSammeOrd() {
        CatalogItemMatcher twice = new CatalogItemMatcher(List.of(
                new CatalogItemMatcher.Entry("Mel", 1, "Mel", false),
                new CatalogItemMatcher.Entry("mel", 2, "Hvedemel", false)));
        assertEquals(1, twice.longestPrefixMatch(List.of("mel")).orElseThrow().itemId());
    }

    @Test
    void tomtKatalogMatcherIngenting() {
        assertTrue(new CatalogItemMatcher(List.of()).longestPrefixMatch(List.of("vand")).isEmpty());
        assertTrue(ItemMatcher.NONE.longestPrefixMatch(List.of("vand")).isEmpty());
    }

    @Test
    void normaliseringSamlerMellemrum() {
        assertEquals("brun farin", CatalogItemMatcher.normalize("  Brun \t farin. "));
    }
}
