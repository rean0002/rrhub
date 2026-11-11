package dk.rrhub.madplan.parse;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Matcher i hukommelsen mod en liste af varenavne og aliasser. Bygges én gang pr. parse
 * (se {@link IngredientParseService}), så der ikke laves et databaseopslag pr. ord.
 *
 * Findes samme tekst flere gange, vinder den første i listen. Kataloget tillader ikke, at et ord peger på
 * to varer (docs/plan-v1.md, "item_alias"), så det sker kun ved data, der er ældre end reglen.
 */
public final class CatalogItemMatcher implements ItemMatcher {

    /**
     * Et navn eller alias og den vare, det peger på.
     *
     * @param aliasId aliassets id, eller null når teksten er varens eget navn
     */
    public record Entry(String text, int itemId, String itemName, boolean staple, Integer aliasId) {

        /** Varens eget navn. */
        public Entry(String text, int itemId, String itemName, boolean staple) {
            this(text, itemId, itemName, staple, null);
        }
    }

    private final Map<String, Entry> byKey = new HashMap<>();
    private final Map<Integer, List<String>> namesByItemId = new LinkedHashMap<>();
    private final int maxWords;

    public CatalogItemMatcher(Collection<Entry> entries) {
        int max = 0;
        for (Entry entry : entries) {
            String key = normalize(entry.text());
            if (!key.isEmpty() && byKey.putIfAbsent(key, entry) == null) {
                max = Math.max(max, key.split(" ").length);
                namesByItemId.computeIfAbsent(entry.itemId(), id -> new ArrayList<>()).add(entry.text().strip());
            }
        }
        this.maxWords = max;
    }

    @Override
    public Optional<ItemMatch> longestPrefixMatch(List<String> words) {
        // Ingen grund til at prøve prefixer, der er længere end det længste navn i kataloget
        for (int count = Math.min(words.size(), maxWords); count >= 1; count--) {
            Entry entry = byKey.get(normalize(String.join(" ", words.subList(0, count))));
            if (entry != null) {
                return Optional.of(new ItemMatch(entry.itemId(), entry.itemName(), entry.staple(), count,
                        entry.aliasId(), entry.aliasId() == null ? null : entry.text().strip()));
            }
        }
        return Optional.empty();
    }

    /**
     * Alle navne og aliasser pr. vare ("Piskefløde" og "fløde"), så trinkoblingen (regel 11) kan bruge aliasserne
     * uden et nyt databaseopslag.
     */
    public Map<Integer, List<String>> namesByItemId() {
        return Collections.unmodifiableMap(namesByItemId);
    }

    /** Små bogstaver, ét mellemrum mellem ordene og uden afsluttende tegnsætning ("Brun  Farin." -> "brun farin"). */
    static String normalize(String text) {
        String collapsed = String.join(" ", text.strip().split("\\s+")).toLowerCase(Locale.ROOT);
        int end = collapsed.length();
        while (end > 0 && ".,;:!?".indexOf(collapsed.charAt(end - 1)) >= 0) {
            end--;
        }
        return collapsed.substring(0, end).strip();
    }
}
