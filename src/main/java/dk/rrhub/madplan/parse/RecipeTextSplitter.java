package dk.rrhub.madplan.parse;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deler en hel opskriftstekst, som den kopieres fra fx TikTok, i navn, portioner, ingredienser, fremgangsmåde og
 * tips efter regel 12-17 i docs/plan-v1.md (afsnittet "Parser"). Resultatet er tekst til formularens felter, som
 * derefter tolkes af {@link IngredientParser} og {@link StepParser} som altid, så brugeren kan rette opdelingen.
 * Ren Java uden Spring. Kaster aldrig en fejl på mærkeligt input (kun på for stort input).
 *
 * <p>Fremgangsmåden:
 * <ol>
 *   <li>Linjer, der kun er hashtags og @-navne, fjernes, og det samme gør hashtags og @-navne sidst på en linje.</li>
 *   <li>Ingredienserne starter efter en kendt overskrift ("Du skal bruge", "Ingredienser", "Ingredients" …), ellers
 *       ved den første blok af korte linjer, der starter med en mængde eller et "-"/"•"-punkt, og hvor linjen under
 *       også ligner en ingrediens. En gruppeoverskrift med kolon lige over blokken hører med.</li>
 *   <li>Alt før ingredienserne er intro, undtagen navnet og en linje med portioner ("3 personer | 40 minutter").
 *       Navnet er den sidste linje før ingredienserne, hvis den står med STORE BOGSTAVER eller har portioner efter
 *       sig ("RETNAVN – 4 personer"). Portioner findes i alle linjer før ingredienserne.</li>
 *   <li>Ingredienserne slutter ved en overskrift for fremgangsmåden ("Sådan gør du", "Instructions" …), ved et
 *       nummereret trin eller ved en linje, der er en hel sætning. Uden overskrift slutter blokken også ved en tom
 *       linje, hvis det næste ikke ligner en ingrediens.</li>
 *   <li>Er trinene nummererede, bliver teksten efter det sidste nummererede trin til tips. Er de afsnit uden
 *       numre, er alt trin. En overskrift som "Tips:" alene på en linje starter altid tips.</li>
 * </ol>
 */
public final class RecipeTextSplitter {

    public static final int MAX_CHARS = 20_000;

    private static final Set<String> INGREDIENT_HEADINGS = Set.of(
            "du skal bruge", "det skal du bruge", "det du skal bruge", "ingredienser", "ingrediens", "ingrediensliste",
            "ingredients", "ingredient list", "you will need", "you'll need", "what you need");
    private static final Set<String> STEP_HEADINGS = Set.of(
            "sådan gør du", "sådan gør du det", "sådan gør man", "fremgangsmåde", "fremgangsmaade", "tilberedning",
            "sådan laver du den", "sådan laver du det", "sådan laver du dem", "metode",
            "instructions", "instruction", "method", "directions", "steps", "preparation", "how to make it",
            "how to make");
    private static final Set<String> TIP_HEADINGS = Set.of(
            "tips", "tip", "noter", "note", "notes", "nb", "tips og tricks", "tips & tricks", "tips and tricks");
    /** Gruppeoverskrifter, der ikke siger noget: linjerne under dem kommer uden gruppe. */
    private static final Set<String> GENERIC_GROUPS = Set.of(
            "other ingredients", "other", "others", "andet", "andre ingredienser", "øvrige", "øvrige ingredienser",
            "resten", "diverse", "misc", "ingredienser", "ingredients");

    private static final String SERVING_WORDS = "personer|person|pers\\.?|portioner|portion|servings|serving|people";
    /** "4 personer", "til 4 pers.", "(4 portioner)", "4 servings". */
    private static final Pattern SERVINGS = Pattern.compile(
            "(?iu)(?:\\b(?:til|for)\\s+)?(?<!\\d)(\\d{1,2})\\s*(?:" + SERVING_WORDS + ")(?!\\p{L})");
    /** "Serves 4", "Servings: 4", "Portioner: 4". */
    private static final Pattern SERVES = Pattern.compile(
            "(?iu)\\b(?:serves|servings?|portioner|personer)\\s*:?\\s*(\\d{1,2})(?!\\d)");
    /** "40 minutter", "ca. 1 time", "1-2 timer", "30 min". Fjernes kun fra linjerne før ingredienserne. */
    private static final Pattern TIME = Pattern.compile(
            "(?iu)(?:\\b(?:ca\\.?|cirka|about)\\s*)?(?<!\\d)\\d{1,3}(?:[,.]\\d)?(?:\\s*[-–]\\s*\\d{1,3})?\\s*"
                    + "(?:minutter|minut|min\\.?|timer|time|minutes|minute|mins|hours|hour|hrs?)(?!\\p{L})");
    private static final Pattern EMPTY_PARENS = Pattern.compile("\\(\\s*\\)");
    /** "Prep time:", "Tid:" … der står tilbage, når tiden er fjernet ("Serves 2 | Prep time: 10 mins"). */
    private static final Pattern TIME_LABEL = Pattern.compile(
            "(?iu)\\b(?:prep(?:aration)?\\s+time|cook(?:ing)?\\s+time|total\\s+time|time|tid|arbejdstid|tilberedningstid|"
                    + "tilberedning|bagetid|ventetid|forberedelse)\\s*:?\\s*(?=$|[|–—,-])");
    /** Ord, der viser at en linje med STORE BOGSTAVER er en opfordring og ikke et navn ("GEM DEN TIL SENERE"). */
    private static final Set<String> CTA_WORDS = Set.of("gem", "save");
    private static final List<String> CTA_PREFIXES = List.of("følg", "follow", "link", "opskrift", "recipe");
    /** Afslutninger efter det sidste trin, som hverken er trin eller tips. */
    private static final List<String> CLOSINGS = List.of(
            "god fornøjelse", "god appetit", "bon appetit", "bon appétit", "nyd det", "nyd den", "nyd dem", "enjoy it",
            "velbekomme", "enjoy", "voilà", "voila", "nyd", "rigtig", "og så", "og", "and", "så");

    public static final int MAX_NAME = 150;
    public static final String TOO_LONG = "Teksten er for lang. Der må højst være 20.000 tegn.";

    private static final String TEXT_BULLETS = "-–—•*·‣▪";
    private static final String FRACTIONS = "½¼¾⅓⅔⅛";
    private static final Locale DA = Locale.forLanguageTag("da");

    /**
     * @param text hele teksten; null eller blank giver en tom opdeling
     * @throws IllegalArgumentException hvis teksten er over {@value #MAX_CHARS} tegn
     */
    public RecipeTextParts split(String text) {
        checkSize(text);
        List<String> lines = cleanLines(text);
        int n = lines.size();
        if (n == 0) {
            return new RecipeTextParts(null, null, "", "", null, List.of());
        }

        int preEnd;
        int ingStart;
        int ingEnd;
        int heading = indexOf(lines, 0, n, RecipeTextSplitter::isIngredientHeading);
        if (heading >= 0) {
            preEnd = heading;
            ingStart = heading + 1;
            ingEnd = endOfHeadedIngredients(lines, ingStart);
        } else {
            int start = findBlockStart(lines);
            if (start >= 0) {
                int first = start;
                ingEnd = endOfBlock(lines, start);
                if (first > 0 && isGroupHeading(lines.get(first - 1))
                        && (!isCaps(nameRest(lines.get(first - 1))) || hasGroupHeading(lines, start, ingEnd))) {
                    // "Beef Marinade:" lige over den første ingrediens. "MARINADE:" med store bogstaver er kun en
                    // gruppe, når blokken har flere grupper; ellers er det navnet ("DISH NAME:")
                    first--;
                }
                preEnd = first;
                ingStart = first;
            } else {
                // Ingen ingredienser fundet: alt efter en evt. overskrift for fremgangsmåden er trin
                int steps = indexOf(lines, 0, n, RecipeTextSplitter::isStepHeading);
                preEnd = Math.max(steps, 0);
                ingStart = preEnd;
                ingEnd = preEnd;
            }
        }

        Head head = readHead(lines, preEnd, heading);
        String ingredientsText = ingredientsText(lines, ingStart, ingEnd);
        Tail tail = readTail(lines, ingEnd, n);
        return new RecipeTextParts(head.name, head.servings, ingredientsText, tail.steps, tail.notes, head.skipped);
    }

    public static void checkSize(String text) {
        if (isTooLong(text)) {
            throw new IllegalArgumentException(TOO_LONG);
        }
    }

    public static boolean isTooLong(String text) {
        return text != null && text.length() > MAX_CHARS;
    }

    // ---------- Regel 12: rensning ----------

    /** Linjerne med normale mellemrum, tomme linjer som "", uden hashtag-linjer og hashtags til sidst. */
    private static List<String> cleanLines(String text) {
        List<String> lines = new ArrayList<>();
        if (text == null) {
            return lines;
        }
        for (String raw : text.lines().toList()) {
            String line = IngredientParser.normalizeSpaces(raw);
            if (line.isEmpty()) {
                if (!lines.isEmpty() && !lines.get(lines.size() - 1).isEmpty()) {
                    lines.add("");
                }
                continue;
            }
            if (isTagLine(line)) {
                continue;
            }
            line = stripTrailingTags(line);
            if (!line.isEmpty()) {
                lines.add(line);
            }
        }
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    private static boolean isTag(String word) {
        return word.length() > 1 && (word.charAt(0) == '#' || word.charAt(0) == '@');
    }

    /** "#mad #nemt @Brand @Andet Brand": starter med et tag, og mindst halvdelen af ordene er tags. */
    static boolean isTagLine(String line) {
        String[] words = line.split(" ");
        if (!isTag(words[0])) {
            return false;
        }
        int tags = 0;
        for (String word : words) {
            if (isTag(word)) {
                tags++;
            }
        }
        return tags * 2 >= words.length;
    }

    /** "Velbekomme! #pasta @Brand" -> "Velbekomme!". */
    static String stripTrailingTags(String line) {
        String[] words = line.split(" ");
        int keep = words.length;
        while (keep > 1 && isTag(words[keep - 1])) {
            keep--;
        }
        return keep == words.length ? line : String.join(" ", java.util.Arrays.copyOf(words, keep));
    }

    // ---------- Regel 13: navn, portioner og intro ----------

    private record Head(String name, Integer servings, List<String> skipped) {
    }

    private static Head readHead(List<String> lines, int preEnd, int heading) {
        Integer servings = heading >= 0 ? servingsIn(lines.get(heading)) : null;
        String name = null;
        int nameLine = -1;
        boolean last = true; // den sidste linje før ingredienserne, der ikke kun er portioner/tid
        List<Integer> meta = new ArrayList<>();
        for (int i = preEnd - 1; i >= 0; i--) {
            String line = lines.get(i);
            if (line.isEmpty()) {
                continue;
            }
            Integer found = servingsIn(line);
            if (servings == null) {
                servings = found;
            }
            String rest = nameRest(line);
            boolean hadMeta = found != null || TIME.matcher(line).find();
            if (hadMeta && !hasLetter(rest)) {
                meta.add(i); // "3 personer | 40 minutter"
                continue;
            }
            if (last) {
                last = false;
                String candidate = null;
                if (!hasLetter(rest) || isCallToAction(rest)) {
                    candidate = null;
                } else if (isCaps(rest)) {
                    candidate = sentenceCase(rest);
                } else if (found != null) {
                    // "Linsedal | 4 personer", men ikke "Opskriften er til 4 personer."
                    candidate = servingsSeparated(line) && !endsSentence(rest) ? rest : null;
                } else if (heading >= 0 && isPlainTitle(line, rest)) {
                    candidate = rest; // "Cremet linsegryde med kokos" lige over "Ingredienser:"
                }
                if (candidate != null) {
                    name = capName(candidate);
                    nameLine = i;
                }
            }
        }
        List<String> skipped = new ArrayList<>();
        for (int i = 0; i < preEnd; i++) {
            String line = lines.get(i);
            if (!line.isEmpty() && i != nameLine && !meta.contains(i)) {
                skipped.add(line);
            }
        }
        return new Head(name, servings, skipped);
    }

    /**
     * Navn og portioner er adskilt af – - | : eller en parentes: "Linsedal | 4 personer", "Gryde (4 personer)",
     * "4 personer – Linsedal". Ikke "Linsedal til 4 personer" eller en sætning.
     */
    static boolean servingsSeparated(String line) {
        Matcher m = SERVINGS.matcher(line);
        if (!m.find()) {
            m = SERVES.matcher(line);
            if (!m.find()) {
                return false;
            }
        }
        String before = line.substring(0, m.start()).strip();
        String after = line.substring(m.end()).strip();
        if (!hasLetter(before)) {
            return !after.isEmpty() && "–—-|:(".indexOf(after.charAt(0)) >= 0;
        }
        return "–—-|:(".indexOf(before.charAt(before.length() - 1)) >= 0;
    }

    private static boolean endsSentence(String s) {
        String t = s.strip();
        return !t.isEmpty() && ".!?".indexOf(t.charAt(t.length() - 1)) >= 0;
    }

    /** "GEM DEN TIL SENERE 🔥", "Følg for flere opskrifter!": en opfordring, ikke et navn. */
    static boolean isCallToAction(String rest) {
        String t = rest.strip();
        if (t.endsWith("!") || t.endsWith("?") || wordCount(t) > 8) {
            return true;
        }
        for (String word : t.toLowerCase(DA).split(" ")) {
            if (CTA_WORDS.contains(word)) {
                return true;
            }
            for (String prefix : CTA_PREFIXES) {
                if (word.startsWith(prefix)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Et navn i almindelig skrift: 2-6 ord, ingen sætningstegn til sidst og ingen emoji. */
    private static boolean isPlainTitle(String line, String rest) {
        int words = wordCount(rest);
        return words >= 2 && words <= 6 && !endsSentence(rest) && line.codePoints().noneMatch(RecipeTextSplitter::isSymbol);
    }

    /** Højst {@value #MAX_NAME} tegn, afkortet ved et ordskifte. */
    static String capName(String name) {
        if (name.length() <= MAX_NAME) {
            return name;
        }
        int cut = name.lastIndexOf(' ', MAX_NAME);
        String shortened = cut > 0 ? name.substring(0, cut) : name.substring(0, MAX_NAME);
        if (Character.isHighSurrogate(shortened.charAt(shortened.length() - 1))) {
            shortened = shortened.substring(0, shortened.length() - 1);
        }
        return shortened.strip();
    }

    /** Portioner i linjen (1-50), eller null. */
    static Integer servingsIn(String line) {
        for (Pattern pattern : List.of(SERVINGS, SERVES)) {
            Matcher m = pattern.matcher(line);
            while (m.find()) {
                int value = Integer.parseInt(m.group(1));
                if (value >= 1 && value <= 50) {
                    return value;
                }
            }
        }
        return null;
    }

    /**
     * Linjen uden portioner, tid og skilletegn i enderne: "RETNAVN – 4 personer" giver "RETNAVN", "DISH NAME:" giver
     * "DISH NAME", og "3 personer | 40 minutter" giver "".
     */
    static String nameRest(String line) {
        String s = stripTextBullet(line);
        s = SERVINGS.matcher(s).replaceAll(" ");
        s = SERVES.matcher(s).replaceAll(" ");
        s = TIME.matcher(s).replaceAll(" ");
        s = TIME_LABEL.matcher(s).replaceAll(" ");
        s = EMPTY_PARENS.matcher(s).replaceAll(" ");
        List<String> parts = new ArrayList<>();
        for (String part : s.split("\\|")) {
            String trimmed = trimEdges(part);
            if (!trimmed.isEmpty()) {
                parts.add(trimmed);
            }
        }
        return IngredientParser.normalizeSpaces(String.join(" | ", parts));
    }

    /** Fjerner emoji, symboler, mellemrum og skilletegn (: – - | , ·) i begge ender. */
    private static String trimEdges(String s) {
        String t = IngredientParser.stripBullets(s.strip());
        int end = t.length();
        while (end > 0) {
            int cp = t.codePointBefore(end);
            if (isSymbol(cp) || Character.isWhitespace(cp) || ":|–—-·•,;".indexOf(cp) >= 0) {
                end -= Character.charCount(cp);
            } else {
                break;
            }
        }
        t = t.substring(0, end);
        int start = 0;
        while (start < t.length() && ":|–—-·•,; ".indexOf(t.charAt(start)) >= 0) {
            start++;
        }
        return t.substring(start).strip();
    }

    private static boolean isSymbol(int cp) {
        int type = Character.getType(cp);
        return type == Character.OTHER_SYMBOL
                || (type == Character.MODIFIER_SYMBOL && cp > 0x7F)
                || cp == 0xFE0F || cp == 0x200D || cp == 0x20E3;
    }

    private static boolean hasLetter(String s) {
        return s.codePoints().anyMatch(Character::isLetter);
    }

    /** STORE BOGSTAVER: mindst 3 bogstaver, og mindst 90 % af dem er store. */
    static boolean isCaps(String s) {
        int letters = 0;
        int upper = 0;
        for (int cp : s.codePoints().toArray()) {
            if (Character.isLetter(cp)) {
                letters++;
                if (Character.isUpperCase(cp)) {
                    upper++;
                }
            }
        }
        return letters >= 3 && upper * 10 >= letters * 9;
    }

    /** "LINSEGRYDE MED KOKOS" -> "Linsegryde med kokos". */
    static String sentenceCase(String s) {
        String lower = s.toLowerCase(DA);
        int first = 0;
        while (first < lower.length() && !Character.isLetter(lower.codePointAt(first))) {
            first += Character.charCount(lower.codePointAt(first));
        }
        if (first >= lower.length()) {
            return lower;
        }
        int cp = lower.codePointAt(first);
        return lower.substring(0, first) + new String(Character.toChars(Character.toUpperCase(cp)))
                + lower.substring(first + Character.charCount(cp));
    }

    // ---------- Regel 14: ingredienserne ----------

    /** Med overskrift: til fremgangsmådens overskrift, et nummereret trin, tips eller en hel sætning. */
    private static int endOfHeadedIngredients(List<String> lines, int start) {
        for (int j = start; j < lines.size(); j++) {
            String line = lines.get(j);
            if (line.isEmpty()) {
                // Efter en tom linje fortsætter ingredienserne kun med en mængde, et punkt eller en (gruppe)overskrift
                if (j + 1 < lines.size() && continuesAfterBlank(lines.get(j + 1))) {
                    continue;
                }
                return j;
            }
            if (isIngredientHeading(line)) {
                continue;
            }
            if (isStepHeading(line) || isTipHeading(line) || isNumberedStep(line) || isStepLike(lines, j)) {
                return j;
            }
        }
        return lines.size();
    }

    private static boolean continuesAfterBlank(String next) {
        return isIngredientHeading(next) || isGroupHeading(next) || (isStrong(next) && !isAmountSentence(next));
    }

    /**
     * Et trin og ikke en ingrediens: en sætning, der ikke starter med en mængde og ender på . ! ?, også når den er
     * brudt over flere linjer (Live Text: "Pisk æg og mælk" / "sammen."). Eller en lang sætning (regel 15).
     */
    private static boolean isStepLike(List<String> lines, int j) {
        String c = core(lines.get(j));
        if (c.isEmpty()) {
            return false;
        }
        if (isSentence(lines.get(j), 6)) {
            return true;
        }
        if (startsWithAmount(c)) {
            return false;
        }
        int k = j;
        while (k + 1 < lines.size() && !lines.get(k + 1).isEmpty() && !isNumberedStep(lines.get(k + 1))
                && !isStrong(lines.get(k + 1)) && StepParser.continuesLine(core(lines.get(k)), core(lines.get(k + 1)))) {
            k++;
        }
        return endsSentence(trimEdges(core(lines.get(k))));
    }

    /** "200 g smør smeltes i en gryde.": starter med en mængde, men er en sætning på mindst 4 ord. */
    static boolean isAmountSentence(String line) {
        String c = trimEdges(core(line));
        return startsWithAmount(c) && endsSentence(c) && wordCount(c) >= 4;
    }

    private static boolean hasGroupHeading(List<String> lines, int from, int to) {
        for (int i = from; i < to; i++) {
            if (!lines.get(i).isEmpty() && isGroupHeading(lines.get(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Den første linje, der starter med en mængde eller et "-"-punkt, og hvor linjen lige under også ligner en
     * ingrediens. -1 uden en sådan blok.
     */
    private static int findBlockStart(List<String> lines) {
        for (int i = 0; i + 1 < lines.size(); i++) {
            if (isStrong(lines.get(i))) {
                String next = lines.get(i + 1);
                if (!next.isEmpty() && (isStrong(next) || isWeak(next) || isGroupHeading(next))) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** Uden overskrift: blokken fortsætter over en tom linje, hvis det næste er en ingrediens eller en gruppe. */
    private static int endOfBlock(List<String> lines, int start) {
        int j = start;
        while (j < lines.size()) {
            String line = lines.get(j);
            if (line.isEmpty()) {
                int k = j + 1;
                if (k < lines.size() && ((isStrong(lines.get(k)) && !isAmountSentence(lines.get(k)))
                        || isGroupHeading(lines.get(k)))) {
                    j = k;
                    continue;
                }
                return j;
            }
            if (isStepHeading(line) || isTipHeading(line) || isNumberedStep(line)
                    || (isWeak(line) && isStepLike(lines, j))) {
                return j;
            }
            if (!(isStrong(line) || isWeak(line) || isGroupHeading(line) || isIngredientHeading(line))) {
                return j;
            }
            j++;
        }
        return j;
    }

    /** Ingredienslinjerne uden punkttegn, en tom linje før hver gruppe, og generiske grupper uden overskrift. */
    private static String ingredientsText(List<String> lines, int start, int end) {
        List<String> ungrouped = new ArrayList<>();
        List<String> grouped = new ArrayList<>();
        boolean inGroup = false;
        boolean generic = false;
        for (int j = start; j < end; j++) {
            String line = lines.get(j);
            if (line.isEmpty() || isIngredientHeading(line)) {
                continue;
            }
            String text = core(line); // "✔️ 1 agurk" -> "1 agurk"
            if (text.isEmpty()) {
                continue;
            }
            if (isGroupLine(text)) {
                generic = GENERIC_GROUPS.contains(headingKey(text));
                if (!generic) {
                    if (!grouped.isEmpty()) {
                        grouped.add("");
                    }
                    grouped.add(text);
                    inGroup = true;
                }
                continue;
            }
            (inGroup && !generic ? grouped : ungrouped).add(text);
        }
        // Linjer uden gruppe (også fra "Other Ingredients:") skal stå øverst: en linje under en gruppe hører til den
        List<String> all = new ArrayList<>(ungrouped);
        if (!ungrouped.isEmpty() && !grouped.isEmpty()) {
            all.add("");
        }
        all.addAll(grouped);
        return String.join("\n", all);
    }

    // ---------- Regel 15-16: trin og tips ----------

    private record Tail(String steps, String notes) {
    }

    private static Tail readTail(List<String> lines, int start, int n) {
        int tips = indexOf(lines, start, n, RecipeTextSplitter::isTipHeading);
        int stepsEnd = tips >= 0 ? tips : n;
        int numbered = 0;
        int lastNumbered = -1;
        for (int j = start; j < stepsEnd; j++) {
            if (isNumberedStep(lines.get(j))) {
                numbered++;
                lastNumbered = j;
            }
        }
        int tipsStart = tips >= 0 ? tips + 1 : n;
        if (numbered >= 2) {
            // Linjer lige under det sidste trin hører med, hvis de fortsætter sætningen (Live Text)
            int j = lastNumbered + 1;
            while (j < stepsEnd && !lines.get(j).isEmpty()
                    && (StepParser.continuesLine(core(lines.get(j - 1)), core(lines.get(j))) || isShortStep(lines.get(j)))) {
                j++; // også "Server straks." lige under det sidste trin
            }
            if (j < stepsEnd) {
                tipsStart = j;
            }
            stepsEnd = j;
        }

        List<String> steps = new ArrayList<>();
        for (int j = start; j < stepsEnd; j++) {
            String line = lines.get(j);
            if (isStepHeading(line)) {
                continue;
            }
            String text = line.isEmpty() ? "" : core(line);
            if (text.isEmpty() && (steps.isEmpty() || steps.get(steps.size() - 1).isEmpty())) {
                continue;
            }
            steps.add(text);
        }
        // "Velbekomme!" til sidst er hverken et trin eller et tip
        while (!steps.isEmpty() && (steps.get(steps.size() - 1).isEmpty() || isClosing(steps.get(steps.size() - 1)))) {
            steps.remove(steps.size() - 1);
        }

        List<String> notes = new ArrayList<>();
        StringBuilder paragraph = new StringBuilder();
        for (int j = tipsStart; j < n; j++) {
            String line = lines.get(j);
            if (line.isEmpty() || isTipHeading(line)) {
                addParagraph(notes, paragraph);
                continue;
            }
            String text = core(line); // "💡 Tip: …" -> "Tip: …"
            if (isClosing(text)) {
                addParagraph(notes, paragraph);
                continue;
            }
            String afterTip = StepParser.afterTipWord(text);
            if (afterTip != null) {
                addParagraph(notes, paragraph);
                text = afterTip;
            }
            if (!text.isEmpty()) {
                if (!paragraph.isEmpty() && StepParser.continuesLine(paragraph, text)) {
                    paragraph.append(' '); // Live Text: sætningen fortsætter på næste linje
                } else {
                    addParagraph(notes, paragraph);
                }
                paragraph.append(text);
            }
        }
        addParagraph(notes, paragraph);
        return new Tail(String.join("\n", steps), notes.isEmpty() ? null : String.join("\n", notes));
    }

    /** En kort sætning lige under det sidste nummererede trin, fx "Server straks.": højst 5 ord og punktum. */
    private static boolean isShortStep(String line) {
        String c = trimEdges(core(line));
        return !c.isEmpty() && Character.isUpperCase(c.codePointAt(0)) && c.endsWith(".") && wordCount(c) <= 5
                && StepParser.afterTipWord(c) == null && !isClosing(c);
    }

    /**
     * "Velbekomme!", "Enjoy!", "God fornøjelse 💛", "Rigtig god fornøjelse – og velbekomme!": kun afslutningsord,
     * når tegnsætning og emoji er fjernet.
     */
    static boolean isClosing(String line) {
        StringBuilder sb = new StringBuilder();
        for (int cp : core(line).toLowerCase(DA).codePoints().toArray()) {
            sb.appendCodePoint(Character.isLetter(cp) ? cp : ' ');
        }
        String rest = IngredientParser.normalizeSpaces(sb.toString());
        if (rest.isEmpty()) {
            return false;
        }
        boolean found = false;
        outer:
        while (!rest.isEmpty()) {
            for (String phrase : CLOSINGS) {
                if (rest.equals(phrase) || rest.startsWith(phrase + " ")) {
                    found |= !List.of("rigtig", "og så", "og", "and", "så").contains(phrase);
                    rest = rest.substring(phrase.length()).strip();
                    continue outer;
                }
            }
            return false;
        }
        return found;
    }

    private static void addParagraph(List<String> notes, StringBuilder paragraph) {
        if (!paragraph.isEmpty()) {
            notes.add(paragraph.toString().strip());
            paragraph.setLength(0);
        }
    }

    // ---------- Linjetyper ----------

    private interface LineTest {
        boolean test(String line);
    }

    private static int indexOf(List<String> lines, int from, int to, LineTest test) {
        for (int i = from; i < to; i++) {
            if (!lines.get(i).isEmpty() && test.test(lines.get(i))) {
                return i;
            }
        }
        return -1;
    }

    /** "-½ lb", "–2 dl", "• salt" og "* 1 løg" -> uden punktet. Emoji fjernes ikke her (det gør parserne). */
    static String stripTextBullet(String line) {
        String s = line;
        // "--" og "**" er ikke et punkt (fx en skillelinje)
        while (!s.isEmpty() && TEXT_BULLETS.indexOf(s.charAt(0)) >= 0
                && (s.length() == 1 || TEXT_BULLETS.indexOf(s.charAt(1)) < 0)) {
            s = s.substring(1).stripLeading();
        }
        return s;
    }

    private static boolean hasTextBullet(String line) {
        return TEXT_BULLETS.indexOf(line.charAt(0)) >= 0;
    }

    /** Linjen uden punkttegn og emoji i starten. */
    private static String core(String line) {
        return IngredientParser.stripBullets(stripTextBullet(line));
    }

    private static boolean startsWithAmount(String s) {
        return !s.isEmpty() && (Character.isDigit(s.charAt(0)) || FRACTIONS.indexOf(s.charAt(0)) >= 0);
    }

    private static int wordCount(String s) {
        return s.isBlank() ? 0 : s.strip().split(" ").length;
    }

    /** Overskriftens nøgle: små bogstaver uden punkttegn, emoji, kolon og portioner ("Ingredienser (4 pers.):"). */
    static String headingKey(String line) {
        String s = SERVINGS.matcher(core(line)).replaceAll(" ");
        s = SERVES.matcher(s).replaceAll(" ");
        s = EMPTY_PARENS.matcher(s).replaceAll(" ");
        return IngredientParser.normalizeSpaces(trimEdges(s)).toLowerCase(DA);
    }

    private static boolean isHeadingIn(String line, Set<String> headings) {
        return line.length() <= 60 && headings.contains(headingKey(line));
    }

    static boolean isIngredientHeading(String line) {
        if (line.length() > 60) {
            return false;
        }
        String key = headingKey(line);
        return INGREDIENT_HEADINGS.contains(key) || key.startsWith("ingredienser til ")
                || key.startsWith("ingredients for ") || key.startsWith("du skal bruge til ");
    }

    static boolean isStepHeading(String line) {
        return isHeadingIn(line, STEP_HEADINGS);
    }

    static boolean isTipHeading(String line) {
        return isHeadingIn(line, TIP_HEADINGS);
    }

    /**
     * "1. Forvarm ovnen", "Step 2: …" og "1. 2 æg piskes med mælk.", men ikke "1 løg", "1.5 dl" eller "1. 2 æg"
     * (en mængde efter nummeret er kun et trin, når resten er en sætning).
     */
    static boolean isNumberedStep(String line) {
        String rest = StepParser.stripNumbering(core(line));
        if (rest == null || rest.isEmpty()) {
            return false;
        }
        return !startsWithAmount(rest) || (endsSentence(trimEdges(rest)) && wordCount(rest) >= 3)
                || isSentence(rest, 6);
    }

    /** Rule 1 i IngredientParser: uden tal i starten og med kolon til sidst. */
    private static boolean isGroupLine(String text) {
        String c = IngredientParser.stripBullets(text);
        return !startsWithAmount(c) && c.endsWith(":");
    }

    /** En kort gruppeoverskrift: "Sauce:", "Beef Marinade:", "Til servering:". */
    static boolean isGroupHeading(String line) {
        String c = core(line);
        return isGroupLine(c) && c.length() <= 41 && wordCount(c) <= 5
                && !isIngredientHeading(line) && !isStepHeading(line) && !isTipHeading(line);
    }

    /** Starter med en mængde eller et "-"-punkt og er kort: "0,5 blomkål", "-neutral oil". */
    static boolean isStrong(String line) {
        if (line.isEmpty() || isNumberedStep(line)) {
            return false;
        }
        String c = core(line);
        if (c.isEmpty() || c.length() > 80 || hasTwoSentences(c)) {
            return false;
        }
        if (startsWithAmount(c)) {
            // "30 min aftensmad til hele familien" er en tid, og "3 personer | 40 minutter" er portioner
            if (TIME.matcher(c).lookingAt()) {
                return false;
            }
            return !((servingsIn(c) != null || TIME.matcher(c).find()) && !hasLetter(nameRest(c)));
        }
        return hasTextBullet(line);
    }

    /** Et par ord uden mængde og uden sætningstegn: "Salt", "Chiliflager", "Salt og friskkværnet peber". */
    static boolean isWeak(String line) {
        String c = core(line);
        if (c.isEmpty() || startsWithAmount(c) || c.length() > 40 || wordCount(c) > 4) {
            return false;
        }
        char last = c.charAt(c.length() - 1);
        return ".!?:".indexOf(last) < 0 && Character.isLetter(c.codePointAt(0));
    }

    /** En hel sætning: ender på . ! ? med mindst {@code minWords} ord, over 12 ord, eller to sætninger. */
    static boolean isSentence(String line, int minWords) {
        String c = trimEdges(core(line));
        if (c.isEmpty()) {
            return false;
        }
        int words = wordCount(c);
        if (startsWithAmount(c)) {
            return hasTwoSentences(c) && words > 12;
        }
        char last = c.charAt(c.length() - 1);
        return (".!?".indexOf(last) >= 0 && words >= minWords) || words > 12 || hasTwoSentences(c);
    }

    /** ". " efterfulgt af et stort bogstav: "Skær løget. Steg det." */
    private static boolean hasTwoSentences(String s) {
        for (int i = s.indexOf(". "); i >= 0 && i + 2 < s.length(); i = s.indexOf(". ", i + 1)) {
            if (Character.isUpperCase(s.charAt(i + 2))) {
                return true;
            }
        }
        return false;
    }
}
