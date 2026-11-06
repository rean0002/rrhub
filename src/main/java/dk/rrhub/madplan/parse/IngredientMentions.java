package dk.rrhub.madplan.parse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Finder, hvor en ingrediens nævnes i et trin. Bruges af {@link StepLinker} (regel 11) og til de fede mængder i
 * trinteksten ({@code steps[].mentions} ved {@code GET /api/recipes/{id}}, se "Fede mængder i trinteksten" i
 * docs/plan-v1.md), så kobling og visning altid er enige.
 *
 * <p>En ingrediens kan nævnes med sit navn, varens katalognavn, varens aliasser og navnets sidste ord.
 * Sammenligningen er uden forskel på store og små bogstaver, og ord er sammenhængende bogstaver og tal, så
 * "gochujang-mayo" er to ord. Et ord i trinnet nævner navnet, når det starter med navnet (så "løg" ikke matcher
 * "hvidløg"), og resten af ordet er:
 * <ul>
 *   <li>ingenting eller en bøjningsendelse, evt. med dobbelt konsonant: "løget", "agurken", "andelårene",
 *       "smørret", "æggene";</li>
 *   <li>eller, for navne på mindst 4 bogstaver, et sammensat ord, der ikke starter med et andet kendt navn:
 *       "citron" matcher "citronskal", men "peber" matcher ikke "peberfrugten", når peberfrugt er en ingrediens
 *       eller står i kataloget, og "sukker" ikke "sukkerærterne". Korte navne (højst 3 bogstaver) indgår aldrig
 *       i sammensatte ord ("ris" matcher ikke "rispapir", "mel" ikke "melis").</li>
 * </ul>
 * Navne på mindst 7 bogstaver, der ender på "-er", matcher også stammen med en bøjningsendelse ("tomater"
 * matcher "tomaten", "kartofler" matcher "kartoflen", men ikke "tomatpuréen").
 *
 * <p><b>Madverber:</b> {@value #VERBS_DOC} er også verber ("Smør en springform", "Rasp skallen af citronen").
 * Står et af dem ubøjet som første ord i en sætning, og kommer der hverken komma, "og", "eller" eller "samt"
 * efter, er det et verbum og ikke et fedt ord. {@link StepLinker} kobler kun et verbum til en ingrediens uden
 * mængde ("Til formen: Smør"), fordi "smør formen" bruger lidt smør, mens "Rasp skallen" ikke bruger rasp.
 * "Smør og sukker piskes" er stadig smørret.
 */
public final class IngredientMentions {

    static final String VERBS_DOC = "smør, rasp, salt, mel og olie";
    private static final Set<String> VERBS = Set.of("smør", "rasp", "salt", "mel", "olie");
    private static final Set<String> LIST_WORDS = Set.of("og", "eller", "samt");

    /** Bøjningsendelser: "løget", "løgene", "osten", "risene", "æggets", "kartoflerne". */
    private static final Set<String> SUFFIXES = Set.of(
            "e", "en", "et", "er", "n", "ne", "ene", "erne", "s", "ens", "ets", "enes", "ernes", "es");
    private static final int SHORT = 3;
    private static final int STEM_MIN = 5;

    /** Hvor stærkt et trin nævner en ingrediens. */
    enum Hit {
        NONE,
        /** Kun som madverbum ("Smør en springform"). */
        VERB,
        /** Som ingrediens. */
        WORD
    }

    private IngredientMentions() {
    }

    /**
     * En ingrediens, der er koblet til trinnet.
     *
     * @param ingredientKey hvad svaret skal pege på: index i ingredienslisten ved parse, id ved GET
     * @param name          navnet som skrevet ("soya"), eller null
     * @param itemName      varens katalognavn ("Sojasauce"), eller null
     * @param otherNames    varens øvrige navne fra kataloget (aliasser), aldrig null
     */
    public record Target(int ingredientKey, String name, String itemName, List<String> otherNames) {

        public Target {
            otherNames = otherNames == null ? List.of() : List.copyOf(otherNames);
        }

        public Target(int ingredientKey, String name, String itemName) {
            this(ingredientKey, name, itemName, List.of());
        }
    }

    /**
     * Hvor teksten nævner en ingrediens. Positionerne er UTF-16-index som i Java og JavaScript
     * ({@code text.substring(start, end)}), og {@code end} er efter hele ordet ("agurken", ikke kun "agurk").
     */
    public record Mention(int ingredientKey, int start, int end) {
    }

    /** Som {@link #find(String, List, Collection)} uden ekstra kendte navne fra kataloget. */
    public static List<Mention> find(String stepText, List<Target> targets) {
        return find(stepText, targets, List.of());
    }

    /**
     * Alle steder, hvor teksten nævner en af ingredienserne. Der er aldrig overlap: det længste træf vinder, ved
     * samme længde et træf på hele navnet frem for stammen, så det første i teksten og til sidst den første
     * ingrediens i listen. Madverber ("Smør en springform") bliver ikke fede.
     *
     * @param knownNames alle varenavne og aliasser i kataloget, så "peber" ikke bliver fed i "peberfrugten"
     * @return sorteret efter start; tom for null eller tom tekst
     */
    public static List<Mention> find(String stepText, List<Target> targets, Collection<String> knownNames) {
        if (stepText == null || stepText.isEmpty() || targets == null || targets.isEmpty()) {
            return List.of();
        }
        List<Word> words = words(stepText);
        List<List<List<String>>> termsPerTarget = new ArrayList<>();
        List<Collection<String>> allNames = new ArrayList<>();
        for (Target target : targets) {
            termsPerTarget.add(terms(target.name(), target.itemName(), target.otherNames()));
            allNames.add(target.otherNames());
            allNames.add(Arrays.asList(target.name(), target.itemName()));
        }
        allNames.add(knownNames == null ? List.of() : knownNames);
        Set<String> known = knownWords(allNames);

        record Candidate(Mention mention, boolean stem) {
        }
        List<Candidate> candidates = new ArrayList<>();
        for (int t = 0; t < targets.size(); t++) {
            for (List<String> term : termsPerTarget.get(t)) {
                for (int i = 0; i < words.size(); i++) {
                    Match match = matchAt(words, i, term, known);
                    if (match != null && !match.verb()) {
                        candidates.add(new Candidate(new Mention(targets.get(t).ingredientKey(),
                                words.get(i).start(), words.get(match.last()).end()), match.stem()));
                    }
                }
            }
        }
        // Stabil sortering: ved samme længde, slags og start vinder den første ingrediens i listen
        candidates.sort(Comparator.comparingInt((Candidate c) -> c.mention().end() - c.mention().start()).reversed()
                .thenComparing(Candidate::stem)
                .thenComparingInt(c -> c.mention().start()));
        List<Mention> accepted = new ArrayList<>();
        boolean[] taken = new boolean[stepText.length()];
        for (Candidate candidate : candidates) {
            Mention mention = candidate.mention();
            if (isFree(taken, mention)) {
                accepted.add(mention);
                Arrays.fill(taken, mention.start(), mention.end(), true);
            }
        }
        accepted.sort(Comparator.comparingInt(Mention::start));
        return accepted;
    }

    private static boolean isFree(boolean[] taken, Mention mention) {
        for (int i = mention.start(); i < mention.end(); i++) {
            if (taken[i]) {
                return false;
            }
        }
        return true;
    }

    // ---------- Fælles med StepLinker ----------

    /**
     * Et ord i teksten med små bogstaver og sin plads i den oprindelige tekst.
     *
     * @param sentenceStart første ord i teksten eller efter . ! ? :
     * @param listFollows   der kommer komma, "&", "+", "og", "eller" eller "samt" lige efter ("Smør og sukker")
     */
    record Word(String lower, int start, int end, boolean sentenceStart, boolean listFollows) {
    }

    /** Sammenhængende bogstaver og tal. Alt andet (mellemrum, tegnsætning, bindestreg, emoji) adskiller ord. */
    static List<Word> words(String text) {
        List<int[]> spans = new ArrayList<>();
        if (text == null) {
            return List.of();
        }
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            if (!Character.isLetterOrDigit(cp)) {
                i += Character.charCount(cp);
                continue;
            }
            int start = i;
            while (i < text.length() && Character.isLetterOrDigit(text.codePointAt(i))) {
                i += Character.charCount(text.codePointAt(i));
            }
            spans.add(new int[]{start, i});
        }
        List<Word> words = new ArrayList<>(spans.size());
        for (int w = 0; w < spans.size(); w++) {
            int start = spans.get(w)[0];
            int end = spans.get(w)[1];
            String gapBefore = text.substring(w == 0 ? 0 : spans.get(w - 1)[1], start);
            boolean sentenceStart = w == 0 || containsAny(gapBefore, ".!?:");
            int nextStart = w + 1 < spans.size() ? spans.get(w + 1)[0] : text.length();
            String gapAfter = text.substring(end, nextStart);
            boolean listFollows = containsAny(gapAfter, ",&+")
                    || (w + 1 < spans.size() && !containsAny(gapAfter, ".!?:")
                    && LIST_WORDS.contains(text.substring(nextStart, spans.get(w + 1)[1]).toLowerCase(Locale.ROOT)));
            words.add(new Word(text.substring(start, end).toLowerCase(Locale.ROOT), start, end, sentenceStart,
                    listFollows));
        }
        return words;
    }

    private static boolean containsAny(String s, String chars) {
        for (int i = 0; i < s.length(); i++) {
            if (chars.indexOf(s.charAt(i)) >= 0) {
                return true;
            }
        }
        return false;
    }

    static List<String> tokens(String text) {
        List<String> tokens = new ArrayList<>();
        for (Word word : words(text)) {
            tokens.add(word.lower());
        }
        return tokens;
    }

    /** Alle ord i navnene, til at genkende sammensatte ord med et andet kendt navn ("peberfrugten"). */
    static Set<String> knownWords(Collection<? extends Collection<String>> names) {
        Set<String> known = new HashSet<>();
        for (Collection<String> group : names) {
            for (String name : group) {
                known.addAll(tokens(name));
            }
        }
        return known;
    }

    /**
     * Det, en ingrediens kan nævnes som: hele navnet, varens navn, varens øvrige navne og navnets sidste ord.
     * Ord på ét bogstav bruges ikke som sidste ord.
     */
    static List<List<String>> terms(String name, String itemName, Collection<String> otherNames) {
        Set<List<String>> terms = new LinkedHashSet<>();
        List<String> nameTokens = tokens(name);
        addTerm(terms, nameTokens);
        addTerm(terms, tokens(itemName));
        for (String other : otherNames) {
            addTerm(terms, tokens(other));
        }
        if (nameTokens.size() > 1) {
            addTerm(terms, List.of(nameTokens.get(nameTokens.size() - 1)));
        }
        return new ArrayList<>(terms);
    }

    static List<List<String>> terms(String name, String itemName) {
        return terms(name, itemName, List.of());
    }

    private static void addTerm(Set<List<String>> terms, List<String> tokens) {
        if (!tokens.isEmpty() && tokens.get(tokens.size() - 1).length() > 1) {
            terms.add(List.copyOf(tokens));
        }
    }

    /** Det stærkeste træf for nogen af {@code terms} i teksten: som ingrediens, kun som madverbum, eller intet. */
    static Hit hit(List<Word> words, List<List<String>> terms, Set<String> known) {
        Hit best = Hit.NONE;
        for (List<String> term : terms) {
            for (int i = 0; i < words.size(); i++) {
                Match match = matchAt(words, i, term, known);
                if (match != null) {
                    if (!match.verb()) {
                        return Hit.WORD;
                    }
                    best = Hit.VERB;
                }
            }
        }
        return best;
    }

    /**
     * @param last index på det sidste ord i træffet
     * @param stem træffet er på stammen af et "-er"-navn ("tomaten" for "tomater")
     * @param verb ordet står som madverbum ("Smør en springform")
     */
    record Match(int last, boolean stem, boolean verb) {
    }

    /**
     * Alle ord i {@code term} undtagen det sidste skal stå præcis, og det sidste må være bøjet
     * (se klassens beskrivelse).
     *
     * @return træffet, eller null
     */
    static Match matchAt(List<Word> words, int i, List<String> term, Set<String> known) {
        int last = i + term.size() - 1;
        if (term.isEmpty() || last >= words.size()) {
            return null;
        }
        for (int k = 0; k < term.size() - 1; k++) {
            if (!words.get(i + k).lower().equals(term.get(k))) {
                return null;
            }
        }
        Word word = words.get(last);
        String name = term.get(term.size() - 1);
        if (matchesName(word.lower(), name, known)) {
            boolean verb = term.size() == 1 && VERBS.contains(name) && word.lower().equals(name)
                    && word.sentenceStart() && !word.listFollows();
            return new Match(last, false, verb);
        }
        if (matchesStem(word.lower(), name)) {
            return new Match(last, true, false);
        }
        return null;
    }

    /** Ord-reglen uden kendte navne fra kataloget. */
    static boolean matchesWord(String word, String name) {
        return matchesName(word, name, Set.of()) || matchesStem(word, name);
    }

    /** Navnet selv, bøjet eller (ved lange navne) som første del af et sammensat ord uden et andet kendt navn. */
    static boolean matchesName(String word, String name, Set<String> known) {
        if (name.isEmpty() || !word.startsWith(name)) {
            return false;
        }
        if (isInflection(name, word.substring(name.length()))) {
            return true;
        }
        if (name.length() <= SHORT) {
            return false;
        }
        for (String other : known) {
            if (other.length() > name.length() && other.startsWith(name) && word.startsWith(other)) {
                return false; // "peberfrugten" er peberfrugt, ikke peber
            }
        }
        return true;
    }

    /** "tomater" -> "tomaten", "kartofler" -> "kartoflen": stammen plus en bøjningsendelse. */
    static boolean matchesStem(String word, String name) {
        if (!name.endsWith("er") || name.length() - 2 < STEM_MIN) {
            return false;
        }
        String stem = name.substring(0, name.length() - 2);
        return word.startsWith(stem) && !word.substring(stem.length()).isEmpty()
                && SUFFIXES.contains(word.substring(stem.length()));
    }

    /** Ingen rest, en bøjningsendelse eller dobbelt konsonant plus endelse ("smørret", "ægget", "wokken"). */
    static boolean isInflection(String name, String rest) {
        if (rest.isEmpty() || SUFFIXES.contains(rest)) {
            return true;
        }
        char lastChar = name.charAt(name.length() - 1);
        return rest.length() > 1 && rest.charAt(0) == lastChar && SUFFIXES.contains(rest.substring(1));
    }

    /** Til gruppenavne: ordet er navnet eller en bøjning af det ("saucen", "agurkesalaten", "wokken"). */
    static boolean startsWithName(String word, String name) {
        return !name.isEmpty() && word.startsWith(name) && isInflection(name, word.substring(name.length()));
    }
}
