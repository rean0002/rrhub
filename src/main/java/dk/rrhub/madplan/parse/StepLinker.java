package dk.rrhub.madplan.parse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Regel 11 i docs/plan-v1.md: kobler hver ingrediens til <i>hvert</i> trin, der nævner den ("Hak løget" og "Kom
 * løget i gryden"). Ren Java uden Spring.
 *
 * <p>For hvert trin i rækkefølge:
 * <ol>
 *   <li><b>Gruppen nævnes tydeligt:</b> gruppens navn (eller dens længste ord på mindst 5 bogstaver) står i
 *       trinnet <i>bøjet</i> ("saucen", "dressingen", "agurkesalaten"), eller der står "til", "alle", "øvrige"
 *       eller "resten af" lige foran ("øvrige ingredienser til pulled and"). Så får trinnet hele gruppen, men kun
 *       hvis ingen af gruppens ingredienser er koblet til et tidligere trin. Gruppen kobles altså højst én gang
 *       som gruppe. Et gruppenavn, der bare er et almindeligt ord ("Varm olien op i en wok" for gruppen "Wok",
 *       "server gryderetten" efter at gryderettens ingredienser er brugt), kobler ikke gruppen.</li>
 *   <li><b>Ingrediensen nævnes:</b> ellers kobles en ingrediens, når trinnet nævner den efter reglerne i
 *       {@link IngredientMentions}: navn, varens navn, varens aliasser i kataloget eller navnets sidste ord, med
 *       bøjninger. Et madverbum ("Smør en springform") kobler kun en ingrediens uden mængde. Det gælder også en
 *       ingrediens, der allerede er koblet til et tidligere trin (selv eller via sin gruppe).</li>
 *   <li><b>Samme vare flere steder</b> (fx "soya" i tre grupper): kun én af dem kobles til trinnet, nemlig den i
 *       gruppen med flest andre ingredienser, som trinnet også nævner. Ved lighed en, der endnu ikke er koblet til
 *       noget trin (så "sukker" i dejen og i glasuren fordeles på hver sit trin), og ellers den første. Er varen allerede koblet til trinnet via sin gruppe,
 *       kobles ingen flere. Samme vare betyder samme itemId, eller samme navn for ukendte varer.</li>
 * </ol>
 *
 * <p>Gruppens længste ord bruges ikke, hvis det også er et ord i en af gruppens ingredienser ("gochujang" i
 * gruppen "Gochujang-mayo"). Ingredienser uden navn kan kun kobles via gruppen. Basisvarer kobles som alle andre.
 */
public final class StepLinker {

    private static final int GROUP_WORD_MIN = 5;
    private static final Set<String> GROUP_LEAD_WORDS = Set.of("til", "alle", "øvrige");

    private StepLinker() {
    }

    /** Som {@link #link(List, List, Map)} uden katalogets aliasser. */
    public static List<List<Integer>> link(List<ParsedIngredient> ingredients, List<String> steps) {
        return link(ingredients, steps, Map.of());
    }

    /**
     * @param ingredients   ingredienserne fra {@link IngredientParser} i rækkefølge
     * @param steps         trinenes tekst fra {@link StepParser}
     * @param namesByItemId katalogets navne og aliasser pr. vare ({@link CatalogItemMatcher#namesByItemId()});
     *                      aliasserne bruges som ekstra navne, og alle navnene som kendte ord ("peberfrugt")
     * @return lige så lang som {@code ingredients}: index på de trin, hver ingrediens er koblet til, stigende (tom,
     *         når intet trin nævner den)
     */
    public static List<List<Integer>> link(List<ParsedIngredient> ingredients, List<String> steps,
                                     Map<Integer, ? extends Collection<String>> namesByItemId) {
        int n = ingredients.size();
        List<List<Integer>> linked = new ArrayList<>();
        List<List<List<String>>> terms = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        Map<String, List<Integer>> groups = new LinkedHashMap<>();
        List<Collection<String>> allNames = new ArrayList<>(namesByItemId.values());
        for (int i = 0; i < n; i++) {
            ParsedIngredient ingredient = ingredients.get(i);
            Collection<String> aliases = ingredient.itemId() == null ? null : namesByItemId.get(ingredient.itemId());
            if (aliases == null) {
                aliases = List.of();
            }
            terms.add(IngredientMentions.terms(ingredient.name(), ingredient.itemName(), aliases));
            allNames.add(Arrays.asList(ingredient.name(), ingredient.itemName()));
            keys.add(sameItemKey(ingredient));
            linked.add(new ArrayList<>());
            if (ingredient.group() != null && !ingredient.group().isBlank()) {
                groups.computeIfAbsent(ingredient.group(), g -> new ArrayList<>()).add(i);
            }
        }
        Set<String> known = IngredientMentions.knownWords(allNames);
        Map<String, GroupSignal> signals = new LinkedHashMap<>();
        groups.forEach((group, members) -> signals.put(group, GroupSignal.of(group, members, ingredients)));

        for (int s = 0; s < steps.size(); s++) {
            List<IngredientMentions.Word> words = IngredientMentions.words(steps.get(s));
            if (words.isEmpty()) {
                continue;
            }
            Set<String> keysInStep = new HashSet<>();
            for (Map.Entry<String, List<Integer>> group : groups.entrySet()) {
                List<Integer> members = group.getValue();
                // Kun tidligere trin er gennemgået, så "ikke koblet" betyder "ikke koblet til et tidligere trin"
                boolean untouched = members.stream().allMatch(i -> linked.get(i).isEmpty());
                if (untouched && signals.get(group.getKey()).clearlyMentionedIn(words)) {
                    for (int i : members) {
                        linked.get(i).add(s);
                        keysInStep.add(keys.get(i));
                    }
                }
            }
            boolean[] hit = new boolean[n];
            for (int i = 0; i < n; i++) {
                IngredientMentions.Hit h = IngredientMentions.hit(words, terms.get(i), known);
                hit[i] = h == IngredientMentions.Hit.WORD
                        || (h == IngredientMentions.Hit.VERB && ingredients.get(i).amount() == null);
            }
            Map<String, List<Integer>> candidatesByKey = new LinkedHashMap<>();
            for (int i = 0; i < n; i++) {
                // Er varen kommet på trinnet via en gruppe, er ingrediensen der allerede (samme nøgle)
                if (hit[i] && !keysInStep.contains(keys.get(i))) {
                    candidatesByKey.computeIfAbsent(keys.get(i), k -> new ArrayList<>()).add(i);
                }
            }
            if (candidatesByKey.isEmpty()) {
                continue;
            }
            Scores scores = Scores.of(ingredients, keys, hit);
            for (List<Integer> candidates : candidatesByKey.values()) {
                linked.get(scores.best(candidates, linked)).add(s);
            }
        }
        return linked.stream().map(List::copyOf).toList();
    }

    /**
     * Træf i trinnet pr. gruppe og pr. gruppe og vare, så "andre træf i gruppen" for en kandidat er gruppens træf
     * minus dem med samme vare. Regnes én gang pr. trin.
     */
    private record Scores(List<ParsedIngredient> ingredients, List<String> keys, Map<String, Integer> byGroup,
                          Map<String, Integer> byGroupAndKey) {

        static Scores of(List<ParsedIngredient> ingredients, List<String> keys, boolean[] hit) {
            Map<String, Integer> byGroup = new HashMap<>();
            Map<String, Integer> byGroupAndKey = new HashMap<>();
            for (int j = 0; j < ingredients.size(); j++) {
                if (hit[j]) {
                    String group = groupKey(ingredients.get(j));
                    byGroup.merge(group, 1, Integer::sum);
                    byGroupAndKey.merge(group + "\n" + keys.get(j), 1, Integer::sum);
                }
            }
            return new Scores(ingredients, keys, byGroup, byGroupAndKey);
        }

        /**
         * Den kandidat, hvis gruppe har flest andre træf i trinnet. Ved lighed en, der endnu ikke er koblet til noget
         * trin, og ellers den første.
         */
        int best(List<Integer> candidates, List<List<Integer>> linked) {
            int best = candidates.get(0);
            int bestScore = -1;
            boolean bestUnused = false;
            for (int candidate : candidates) {
                String group = groupKey(ingredients.get(candidate));
                int score = byGroup.getOrDefault(group, 0)
                        - byGroupAndKey.getOrDefault(group + "\n" + keys.get(candidate), 0);
                boolean unused = linked.get(candidate).isEmpty();
                if (score > bestScore || (score == bestScore && unused && !bestUnused)) {
                    best = candidate;
                    bestScore = score;
                    bestUnused = unused;
                }
            }
            return best;
        }

        /** Gruppens navn som skrevet; uden gruppe et tegn, der ikke kan stå i et navn. */
        private static String groupKey(ParsedIngredient ingredient) {
            return ingredient.group() == null ? "\u0000" : ingredient.group();
        }
    }

    /** Samme vare: samme itemId, ellers samme navn (små bogstaver, ét mellemrum). */
    private static String sameItemKey(ParsedIngredient ingredient) {
        if (ingredient.itemId() != null) {
            return "item:" + ingredient.itemId();
        }
        return "name:" + String.join(" ", IngredientMentions.tokens(ingredient.name()));
    }

    /**
     * @param nameTokens  gruppens navn som ord ("pulled", "and")
     * @param longestWord gruppens længste ord på mindst 5 bogstaver, eller null
     */
    private record GroupSignal(List<String> nameTokens, String longestWord) {

        static GroupSignal of(String group, List<Integer> members, List<ParsedIngredient> ingredients) {
            List<String> nameTokens = IngredientMentions.tokens(group);
            String longest = null;
            for (String token : nameTokens) {
                if (token.length() >= GROUP_WORD_MIN && (longest == null || token.length() > longest.length())) {
                    longest = token;
                }
            }
            if (longest != null) {
                Set<String> ingredientWords = new HashSet<>();
                for (int i : members) {
                    ingredientWords.addAll(IngredientMentions.tokens(ingredients.get(i).name()));
                    ingredientWords.addAll(IngredientMentions.tokens(ingredients.get(i).itemName()));
                }
                if (ingredientWords.contains(longest)) {
                    longest = null;
                }
            }
            return new GroupSignal(nameTokens, longest);
        }

        /** Gruppen står bøjet, eller med "til", "alle", "øvrige" eller "resten af" foran. */
        boolean clearlyMentionedIn(List<IngredientMentions.Word> words) {
            for (int i = 0; i < words.size(); i++) {
                int last = wholeNameEnd(words, i);
                if (last >= 0 && isClear(words, i, words.get(last).lower(), nameTokens.get(nameTokens.size() - 1))) {
                    return true;
                }
                if (longestWord != null && IngredientMentions.startsWithName(words.get(i).lower(), longestWord)
                        && isClear(words, i, words.get(i).lower(), longestWord)) {
                    return true;
                }
            }
            return false;
        }

        /** @return index på sidste ord, når hele navnet står fra {@code i} (sidste ord evt. bøjet), ellers -1 */
        private int wholeNameEnd(List<IngredientMentions.Word> words, int i) {
            int last = i + nameTokens.size() - 1;
            if (nameTokens.isEmpty() || last >= words.size()) {
                return -1;
            }
            for (int k = 0; k < nameTokens.size() - 1; k++) {
                if (!words.get(i + k).lower().equals(nameTokens.get(k))) {
                    return -1;
                }
            }
            return IngredientMentions.startsWithName(words.get(last).lower(), nameTokens.get(nameTokens.size() - 1))
                    ? last : -1;
        }

        private static boolean isClear(List<IngredientMentions.Word> words, int first, String written, String name) {
            if (!written.equals(name)) {
                return true; // bøjet: "saucen", "dressingen"
            }
            if (first >= 1 && GROUP_LEAD_WORDS.contains(words.get(first - 1).lower())) {
                return true;
            }
            return first >= 2 && words.get(first - 2).lower().equals("resten") && words.get(first - 1).lower().equals("af");
        }
    }
}
