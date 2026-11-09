package dk.rrhub.madplan.parse;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deler fremgangsmåden i trin og tips efter regel 8-10 i docs/plan-v1.md (afsnittet "Parser").
 * Ren Java uden Spring. Kaster aldrig en fejl på mærkeligt input (kun på for stort input).
 *
 * Valg, hvor planen ikke siger noget:
 * <ul>
 *   <li>Nummerering fjernes i formerne "1.", "1)", "1:", "1/", "1 -", "1 –", "1️⃣", "Trin 1:", "Step 1:" og "Trin 1"
 *       (også med punkttegn eller emoji foran). Kun ét til tre cifre, og efter "1." skal der komme et mellemrum
 *       eller et bogstav, så "1.5 dl" og "2-3 minutter" består. En linje med nummerering starter altid et nyt
 *       trin, også når den starter med lille bogstav. En linje, der kun er "Trin 2", giver intet trin.</li>
 *   <li>Live Text sætter kun linjer sammen, der står lige under hinanden. Linjen skal starte med lille bogstav
 *       eller et tal uden nummerering ("simre i" / "20 minutter"). Forkortelser sidst på linjen ("ca.", "evt.",
 *       "min.", "fx.", "bl.a.", "inkl.", "kl." …) tæller ikke som sætningsslut. En tom linje er et afsnitsskift:
 *       den giver ikke et trin, men forhindrer sammensætning og afslutter et tip. Afsluttende ")" og
 *       anførselstegn ses bort fra, når det tjekkes, om linjen ender på . ! ? eller :.</li>
 *   <li>Tips: "Tip:", "Tips:", "Note:", "Notes:", "Noter:" og "NB:" (uanset store og små bogstaver, også med emoji foran) starter et
 *       tip. Ordet og kolonet fjernes ("Tip: Server med ris" giver noten "Server med ris"). Tippet fortsætter
 *       til næste tomme linje eller næste nummererede linje. Det står i planen som et "afsnit", og en
 *       opskrift fortsætter tit med flere trin efter et tip.</li>
 *   <li>Linjer, der kun er hashtags ("#mad #nemt"), fjernes og tæller ikke som tomme linjer. Hashtags sidst på en
 *       linje fjernes også ("Velbekomme! #pasta" giver "Velbekomme!").</li>
 * </ul>
 */
public final class StepParser {

    public static final int MAX_CHARS = 10_000;

    private static final List<String> TIP_WORDS = List.of("tips", "tip", "notes", "noter", "note", "nb");
    private static final List<String> STEP_WORDS = List.of("trin", "step");
    /** Forkortelser, der ikke afslutter en sætning, når de står sidst på en linje. */
    private static final Set<String> ABBREVIATIONS = Set.of(
            "ca.", "evt.", "min.", "fx.", "f.eks.", "bl.a.", "inkl.", "kl.", "ex.", "dvs.", "mht.", "pga.", "max.",
            "maks.", "gr.", "tsk.", "spsk.");

    /**
     * @param stepsText hele feltet med fremgangsmåden; null eller blankt giver ingen trin og ingen noter
     * @throws IllegalArgumentException hvis teksten er over {@value #MAX_CHARS} tegn
     */
    public ParsedSteps parse(String stepsText) {
        checkSize(stepsText);
        if (stepsText == null || stepsText.isBlank()) {
            return new ParsedSteps(List.of(), null);
        }
        List<StringBuilder> steps = new ArrayList<>();
        List<StringBuilder> notes = new ArrayList<>();
        StringBuilder current = null; // linjen, som en Live Text-fortsættelse skal hænge på
        boolean inTip = false;
        for (String raw : stepsText.lines().toList()) {
            String line = IngredientParser.normalizeSpaces(raw);
            if (line.isEmpty()) {
                inTip = false;
                current = null;
                continue;
            }
            line = IngredientParser.stripBullets(line);
            if (line.isEmpty() || isHashtagLine(line)) {
                continue;
            }
            line = stripTrailingHashtags(line);
            String tip = afterTipWord(line);
            if (tip != null) {
                inTip = true;
                current = null;
                if (!tip.isEmpty()) {
                    current = new StringBuilder(tip);
                    notes.add(current);
                }
                continue;
            }
            String unnumbered = stripNumbering(line);
            boolean numbered = unnumbered != null;
            if (numbered) {
                inTip = false;
                line = unnumbered;
                if (line.isEmpty()) {
                    current = null; // "Trin 2" alene: næste linje er et nyt trin
                    continue;
                }
            }
            if (!numbered && current != null && continuesLine(current, line)) {
                current.append(' ').append(line);
            } else {
                current = new StringBuilder(line);
                (inTip ? notes : steps).add(current);
            }
        }
        List<String> stepTexts = new ArrayList<>();
        for (StringBuilder step : steps) {
            stepTexts.add(FahrenheitConverter.toCelsius(step.toString().strip()));
        }
        List<String> noteTexts = new ArrayList<>();
        for (StringBuilder note : notes) {
            noteTexts.add(FahrenheitConverter.toCelsius(note.toString().strip()));
        }
        return new ParsedSteps(stepTexts, noteTexts.isEmpty() ? null : String.join("\n", noteTexts));
    }

    /** Kan kaldes før noget andet, så for stort input afvises med det samme. */
    public static void checkSize(String stepsText) {
        if (stepsText != null && stepsText.length() > MAX_CHARS) {
            throw new IllegalArgumentException("Fremgangsmåden er for lang. Der må højst være 10.000 tegn.");
        }
    }

    // ---------- Regel 8: nummerering og Live Text ----------

    /**
     * Live Text: den forrige linje ender ikke på . ! ? eller : (en forkortelse som "ca." tæller ikke), og linjen
     * starter med lille bogstav eller et tal ("simre i" / "20 minutter"). Nummererede linjer når aldrig hertil.
     */
    static boolean continuesLine(CharSequence previous, String line) {
        int first = line.codePointAt(0);
        if (!Character.isLowerCase(first) && !Character.isDigit(first)) {
            return false;
        }
        String prev = previous.toString();
        int end = prev.length();
        while (end > 0 && ")\"'”»’".indexOf(prev.charAt(end - 1)) >= 0) {
            end--;
        }
        if (end == 0 || ".!?:".indexOf(prev.charAt(end - 1)) < 0) {
            return true;
        }
        return endsWithAbbreviation(prev.substring(0, end));
    }

    /** "… simre i ca." og "… i 10 min.": punktummet er en forkortelse, ikke slutningen på sætningen. */
    private static boolean endsWithAbbreviation(String text) {
        int start = text.lastIndexOf(' ') + 1;
        String lastWord = text.substring(start).toLowerCase(Locale.ROOT);
        while (!lastWord.isEmpty() && "(\"'“«".indexOf(lastWord.charAt(0)) >= 0) {
            lastWord = lastWord.substring(1);
        }
        return ABBREVIATIONS.contains(lastWord);
    }

    /**
     * @return linjen uden nummerering (evt. tom ved "Trin 2" alene), eller null hvis linjen ikke er nummereret
     */
    static String stripNumbering(String line) {
        int start = 0;
        String lower = line.toLowerCase(Locale.ROOT);
        boolean stepWord = false;
        for (String word : STEP_WORDS) {
            if (lower.startsWith(word + " ")) {
                start = word.length() + 1;
                stepWord = true;
                break;
            }
        }
        int digits = digitsEnd(line, start);
        if (digits == start || digits - start > 3) {
            return null;
        }
        int i = digits;
        // Keycap-emoji: "1️⃣"
        if (i < line.length() && (line.charAt(i) == '️' || line.charAt(i) == '⃣')) {
            while (i < line.length() && (line.charAt(i) == '️' || line.charAt(i) == '⃣')) {
                i++;
            }
            return line.substring(i).strip();
        }
        if (i == line.length()) {
            return stepWord ? "" : null; // "Trin 2" alene, men "12" alene er ikke nummerering
        }
        char mark = line.charAt(i);
        if (mark == '/' && i + 1 < line.length() && line.charAt(i + 1) == ' ') {
            return line.substring(i + 1).strip(); // "1/ Hak løget", men ikke "1/2 dl"
        }
        if (mark == '.' || mark == ')' || mark == ':') {
            // "1. Bland", "1)Bland", "1:" – men ikke "1.5 dl" eller "1:2"
            if (i + 1 == line.length() || line.charAt(i + 1) == ' ' || Character.isLetter(line.charAt(i + 1))) {
                return line.substring(i + 1).strip();
            }
            return null;
        }
        int j = i < line.length() && line.charAt(i) == ' ' ? i + 1 : i;
        if (j < line.length() && "-–—".indexOf(line.charAt(j)) >= 0) {
            // "1 - Bland", "1- Bland", "Trin 1 – Bland" – men ikke "2-3 minutter"
            if (j + 1 == line.length()) {
                return stepWord ? "" : null;
            }
            if (line.charAt(j + 1) == ' ' && j + 2 < line.length() && !Character.isDigit(line.charAt(j + 2))) {
                return line.substring(j + 2).strip();
            }
            return null;
        }
        if (stepWord && line.charAt(i) == ' ') {
            return line.substring(i + 1).strip(); // "Trin 2 Bland"
        }
        return null;
    }

    private static int digitsEnd(String s, int i) {
        while (i < s.length() && s.charAt(i) >= '0' && s.charAt(i) <= '9') {
            i++;
        }
        return i;
    }

    // ---------- Regel 9: tips og hashtags ----------

    /** @return teksten efter "Tip:" osv. (evt. tom), eller null hvis linjen ikke starter med et tip-ord */
    static String afterTipWord(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        for (String word : TIP_WORDS) {
            if (!lower.startsWith(word)) {
                continue;
            }
            int i = word.length();
            if (i < lower.length() && lower.charAt(i) == ' ') {
                i++; // "Tip : …"
            }
            if (i < lower.length() && lower.charAt(i) == ':') {
                return line.substring(i + 1).strip();
            }
        }
        return null;
    }

    /** "Velbekomme! #pasta #nemt" -> "Velbekomme!". Hashtags midt i en sætning ("glas #2 til") bliver. */
    static String stripTrailingHashtags(String line) {
        String[] words = line.split(" ");
        int keep = words.length;
        while (keep > 1 && words[keep - 1].length() > 1 && words[keep - 1].charAt(0) == '#') {
            keep--;
        }
        return keep == words.length ? line : String.join(" ", java.util.Arrays.copyOf(words, keep));
    }

    /** "#mad #nemt #aftensmad": alle ord starter med # og har mere end tegnet selv. */
    static boolean isHashtagLine(String line) {
        for (String word : line.split(" ")) {
            if (word.length() < 2 || word.charAt(0) != '#') {
                return false;
            }
        }
        return true;
    }
}
