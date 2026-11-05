package dk.rrhub.madplan.parse;

import java.util.List;
import java.util.Optional;

/**
 * Finder den vare i kataloget, som en ingrediens begynder med. Adskilt fra parseren, så parseren kan
 * testes uden database (se {@link CatalogItemMatcher}).
 */
@FunctionalInterface
public interface ItemMatcher {

    /** Matcher aldrig noget: alle ingredienser bliver ukendte. */
    ItemMatcher NONE = words -> Optional.empty();

    /**
     * Det længste ord-prefix af {@code words}, der er en vares navn eller et alias (uanset store og små
     * bogstaver). "brun farin ristet" giver "brun farin" frem for "brun", hvis begge findes.
     *
     * @param words ingrediensens ord som skrevet, mindst ét
     * @return varen og hvor mange af de første ord, der udgør navnet; tom uden match
     */
    Optional<ItemMatch> longestPrefixMatch(List<String> words);

    /**
     * @param wordCount hvor mange af de første ord, der matchede (mindst 1)
     */
    record ItemMatch(int itemId, String itemName, boolean staple, int wordCount) {
    }
}
