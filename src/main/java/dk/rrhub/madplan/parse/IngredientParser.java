package dk.rrhub.madplan.parse;

import dk.rrhub.madplan.Unit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Tolker ingrediensfeltet linje for linje efter regel 1-7 i docs/plan-v1.md (afsnittet "Parser").
 * Ren Java uden Spring: kataloget kommer ind som en {@link ItemMatcher}.
 *
 * Parseren kaster aldrig en fejl på mærkeligt input (kun på for stort input). Den giver sit bedste bud,
 * og forhåndsvisningen lader brugeren rette resten. Der bruges ingen regulære udtryk ud over at dele ved
 * mellemrum, så der er ingen risiko for katastrofal backtracking.
 *
 * Valg, hvor planen ikke siger noget:
 * <ul>
 *   <li>Navnet beholder sine store og små bogstaver som skrevet ("Kogte ris"). Katalognavnet står i itemName.</li>
 *   <li>En linje, der starter med et tal, er aldrig en gruppeoverskrift, heller ikke når den ender på ":".
 *       "2 dl fløde:" og "2 dl: fløde" er begge 2 dl "fløde".</li>
 *   <li>Live Text sætter kun en linje sammen med den næste, når den består af en mængde (og evt. enhed) uden
 *       navn ("1", "1 dl", "3 fed"), og den næste ikke selv starter med et tal.</li>
 *   <li>Overskrifter sættes aldrig sammen med linjen før (kun en linje, der starter med "+", gør).</li>
 *   <li>"4-3" giver amount 4 uden interval. Mængden 0 giver ingen mængde.</li>
 *   <li>Punktum efterfulgt af præcis 3 cifre er tusindtal ("1.000 g" = 1000 g), undtagen efter 0 ("0.500").</li>
 *   <li>Enheder (g, dl, dåse …) tolkes kun efter en mængde. Kun knivspids, håndfuld og nip giver unitLabel
 *       uden mængde ("knivspids salt"), fordi "fed" uden tal kan være et tillægsord.
 *       "en"/"et" foran en enhed tæller som 1 ("en dåse tomater", "et fed hvidløg").</li>
 *   <li>Noter står i læserækkefølge: "ca."/"evt."/"lidt" og "2 x 400 g" først, så ord efter varens navn,
 *       "eller …", parenteser og til sidst tekst efter komma.</li>
 *   <li>Brøker som ⅓ rundes til 3 decimaler (0,333), som databasens NUMERIC(10,3).</li>
 * </ul>
 */
public final class IngredientParser {

    public static final int MAX_CHARS = 10_000;
    public static final int MAX_LINES = 200;

    private enum Kind {
        /** g, dl, spsk …: giver en Unit. */
        METRIC,
        /** dåse, pose, bundt …: unit PK og ordet i unitLabel. */
        PACKAGE,
        /** fed, skiver, stængler: kun unitLabel, og kun efter en mængde. */
        LABEL,
        /** knivspids, håndfuld, nip: unitLabel, også uden mængde. */
        STANDALONE_LABEL,
        /** cup, oz, lb, fl oz, tbsp, tsp: omregnes, og det skrevne gemmes i convertedFrom. */
        US
    }

    /**
     * @param factor ganges på mængden ved amerikanske enheder; null betyder samme tal (tbsp, tsp)
     * @param label  unitLabel i stedet for ordet som skrevet ("ds" giver "dåse"); null = ordet selv
     */
    private record UnitDef(Kind kind, Unit unit, BigDecimal factor, String label) {
    }

    private static final Map<String, UnitDef> UNITS = new HashMap<>();
    private static final UnitDef FL_OZ = new UnitDef(Kind.US, Unit.ML, new BigDecimal("29.5735"), null);
    private static final Map<Character, BigDecimal> FRACTIONS = Map.of(
            '½', new BigDecimal("0.5"),
            '¼', new BigDecimal("0.25"),
            '¾', new BigDecimal("0.75"),
            '⅓', new BigDecimal("0.333"),
            '⅔', new BigDecimal("0.667"),
            '⅛', new BigDecimal("0.125"));

    /** Ord foran mængden, der bliver note: "ca. 500 g", "evt. 1 chili", "(evt.) 1 chili". */
    private static final Map<String, String> QUALIFIERS = Map.of(
            "ca.", "ca.", "ca", "ca.", "cirka", "ca.", "(ca.)", "ca.",
            "evt.", "evt.", "evt", "evt.", "eventuelt", "evt.", "(evt.)", "evt.", "(evt)", "evt.");

    static {
        metric(Unit.G, "g", "gr", "gram");
        metric(Unit.KG, "kg", "kilo", "kilogram");
        metric(Unit.ML, "ml", "milliliter");
        metric(Unit.DL, "dl", "deciliter");
        metric(Unit.L, "l", "liter", "ltr");
        metric(Unit.SPSK, "spsk", "spiseske", "spiseskeer");
        metric(Unit.TSK, "tsk", "teske", "teskeer");
        metric(Unit.STK, "stk", "styk", "styks");
        words(Kind.PACKAGE, Unit.PK, "dåse", "dåser", "pose", "poser", "bundt", "bundter", "pakke", "pakker",
                "bakke", "bakker", "glas", "ps", "pk");
        UNITS.put("ds", new UnitDef(Kind.PACKAGE, Unit.PK, null, "dåse"));
        words(Kind.LABEL, null, "fed", "skive", "skiver", "stængel", "stængler");
        words(Kind.STANDALONE_LABEL, null, "knivspids", "knivspidser", "håndfuld", "håndfulde", "nip");
        words(Kind.US, Unit.SPSK, "tbsp", "tbs", "tablespoon", "tablespoons");
        words(Kind.US, Unit.TSK, "tsp", "teaspoon", "teaspoons");
        us(Unit.ML, "236.588", "cup", "cups");
        us(Unit.G, "28.3495", "oz", "ounce", "ounces");
        us(Unit.G, "453.592", "lb", "lbs", "pound", "pounds");
        UNITS.put("fl.oz", FL_OZ);
        UNITS.put("floz", FL_OZ);
    }

    private static void metric(Unit unit, String... words) {
        words(Kind.METRIC, unit, words);
    }

    private static void words(Kind kind, Unit unit, String... words) {
        for (String word : words) {
            UNITS.put(word, new UnitDef(kind, unit, null, null));
        }
    }

    private static void us(Unit unit, String factor, String... words) {
        for (String word : words) {
            UNITS.put(word, new UnitDef(Kind.US, unit, new BigDecimal(factor), null));
        }
    }

    private final ItemMatcher matcher;

    public IngredientParser(ItemMatcher matcher) {
        this.matcher = Objects.requireNonNull(matcher);
    }

    /**
     * @param ingredientsText hele ingrediensfeltet; null eller blankt giver en tom liste
     * @throws IllegalArgumentException hvis teksten er over {@value #MAX_CHARS} tegn eller {@value #MAX_LINES} linjer
     */
    public List<ParsedIngredient> parse(String ingredientsText) {
        checkSize(ingredientsText);
        List<ParsedIngredient> result = new ArrayList<>();
        if (ingredientsText == null || ingredientsText.isBlank()) {
            return result;
        }
        for (LogicalLine line : logicalLines(ingredientsText)) {
            String text = line.text.toString();
            List<String> parts = splitOnPlus(text);
            String splitFrom = parts.size() > 1 ? text : null;
            ParsedIngredient previous = null; // forrige del af samme linje
            for (String part : parts) {
                Part parsed = parsePart(part, splitFrom, line.group);
                if (parsed.onlyVague && previous != null) {
                    // "100 g smør + lidt ekstra": "lidt ekstra" er ikke en ny vare, men en note til smørret
                    previous = withExtraNote(previous, part);
                    result.set(result.size() - 1, previous);
                } else if (!isEmpty(parsed.ingredient)) {
                    previous = parsed.ingredient;
                    result.add(previous);
                }
            }
        }
        return result;
    }

    /** En del uden mængde, ord og note (fx "-" eller ", ,") giver ingen ingrediens. */
    private static boolean isEmpty(ParsedIngredient ingredient) {
        return ingredient.amount() == null && ingredient.unitLabel() == null && ingredient.name().isEmpty()
                && ingredient.note() == null;
    }

    private static ParsedIngredient withExtraNote(ParsedIngredient p, String extra) {
        String note = p.note() == null ? extra : p.note() + ", " + extra;
        return new ParsedIngredient(p.rawText(), p.splitFrom(), p.group(), p.amountMin(), p.amount(), p.unit(),
                p.unitLabel(), p.name(), note, p.convertedFrom(), p.itemId(), p.itemName(), p.isStaple());
    }

    /** Kan kaldes før kataloget hentes, så for stort input afvises uden et databaseopslag. */
    public static void checkSize(String ingredientsText) {
        if (ingredientsText == null) {
            return;
        }
        if (ingredientsText.length() > MAX_CHARS) {
            throw new IllegalArgumentException("Ingredienserne er for lange. Der må højst være 10.000 tegn.");
        }
        if (ingredientsText.lines().count() > MAX_LINES) {
            throw new IllegalArgumentException("Der er for mange linjer. Der må højst være 200 ingredienslinjer.");
        }
    }

    // ---------- Regel 1 og 2: gruppeoverskrifter og Live Text ----------

    private static final class LogicalLine {
        final String group;
        final StringBuilder text;

        LogicalLine(String group, String text) {
            this.group = group;
            this.text = new StringBuilder(text);
        }
    }

    private static List<LogicalLine> logicalLines(String ingredientsText) {
        List<LogicalLine> lines = new ArrayList<>();
        String group = null;
        LogicalLine current = null; // seneste ingredienslinje siden sidste overskrift
        for (String raw : ingredientsText.lines().toList()) {
            String line = stripNumbering(stripBullets(normalizeSpaces(raw)));
            if (line.isEmpty()) {
                continue; // tomme linjer ignoreres og nulstiller ikke gruppen
            }
            boolean startsWithPlus = line.charAt(0) == '+';
            boolean header = !startsWithPlus && isHeader(line);
            if (current != null && (startsWithPlus || (!header && endsOpen(current.text, line)))) {
                current.text.append(' ').append(line);
                continue;
            }
            if (header) {
                String name = trimPunctuation(line.substring(0, line.length() - 1));
                if (!name.isEmpty()) {
                    group = name;
                    current = null;
                }
                continue;
            }
            current = new LogicalLine(group, line);
            lines.add(current);
        }
        return lines;
    }

    /** Regel 1: ingen tal i starten og ":" til sidst. */
    private static boolean isHeader(String line) {
        return line.endsWith(":") && !startsWithNumber(line);
    }

    /**
     * Regel 2: den forrige linje ender på "+", eller dens sidste del er en mængde (og evt. enhed) uden navn
     * ("… + 1", "1 dl", "3 fed"), og linjen starter ikke selv med en mængde.
     */
    private static boolean endsOpen(CharSequence previous, String line) {
        String prev = previous.toString();
        if (prev.endsWith("+")) {
            return true;
        }
        if (startsWithNumber(line.substring(skipQualifiers(line, 0, new ArrayList<>())))) {
            return false;
        }
        return isAmountOnly(prev.substring(prev.lastIndexOf('+') + 1).strip());
    }

    private static boolean isAmountOnly(String text) {
        Amount amount = parseAmount(text, 0);
        if (amount == null) {
            return false;
        }
        int pos = skipAbbreviationDot(text, amount.end);
        UnitToken token = readUnit(text, pos);
        if (token != null) {
            pos = token.end;
        }
        return skipSpaces(text, pos) == text.length();
    }

    private static boolean startsWithNumber(String text) {
        return !text.isEmpty() && (isDigit(text.charAt(0)) || FRACTIONS.containsKey(text.charAt(0)));
    }

    /** Alle slags mellemrum (også hårde mellemrum fra Live Text) bliver til ét almindeligt mellemrum. */
    private static String normalizeSpaces(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        boolean pendingSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '​' || c == '﻿') {
                continue;
            }
            if (Character.isWhitespace(c) || Character.isSpaceChar(c)) {
                pendingSpace = true;
                continue;
            }
            if (pendingSpace && !sb.isEmpty()) {
                sb.append(' ');
            }
            pendingSpace = false;
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * Punkttegn fra kopierede lister ("• 2 dl fløde", "- 2 dl fløde") og emoji eller symboler i starten
     * ("✅ 2 fed hvidløg", "👉 2 dl fløde", "▶️ 1 løg").
     */
    private static String stripBullets(String line) {
        String s = line;
        while (!s.isEmpty()) {
            int cp = s.codePointAt(0);
            int type = Character.getType(cp);
            boolean symbol = type == Character.OTHER_SYMBOL
                    || (type == Character.MODIFIER_SYMBOL && cp > 0x7F) // hudfarver på emoji
                    || cp == 0xFE0F || cp == 0x200D || cp == 0x20E3;    // emoji-variant, ZWJ, keycap
            char first = s.charAt(0);
            if (symbol || "•·‣".indexOf(first) >= 0) {
                s = s.substring(Character.charCount(cp)).stripLeading();
            } else if ("-–*".indexOf(first) >= 0 && s.length() > 1 && s.charAt(1) == ' ') {
                s = s.substring(1).stripLeading();
            } else {
                break;
            }
        }
        return s;
    }

    /** Nummererede lister: "1. 2 æg" og "2) 1 dl mælk". Kun når der kommer en mængde efter, så "1. dl" og "1.5 dl" består. */
    private static String stripNumbering(String line) {
        int j = digitsEnd(line, 0);
        if (j == 0 || j > 3 || j + 2 >= line.length()) {
            return line;
        }
        char mark = line.charAt(j);
        char after = line.charAt(j + 2);
        if ((mark == '.' || mark == ')') && line.charAt(j + 1) == ' '
                && (isDigit(after) || FRACTIONS.containsKey(after))) {
            return line.substring(j + 2);
        }
        return line;
    }

    // ---------- Regel 3: del ved "+" ----------

    /** Deler ved "+" uden for parenteser. Tomme dele ("+" alene) springes over. */
    private static List<String> splitOnPlus(String text) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') {
                depth++;
            } else if (c == ')' && depth > 0) {
                depth--;
            }
            if (c == '+' && depth == 0) {
                addPart(parts, current);
                current = new StringBuilder();
            } else {
                current.append(c);
            }
        }
        addPart(parts, current);
        return parts;
    }

    private static void addPart(List<String> parts, StringBuilder part) {
        String text = part.toString().strip();
        if (!text.isEmpty()) {
            parts.add(text);
        }
    }

    // ---------- Én ingrediens ----------

    /** @param onlyVague delen er kun "lidt …"/"en smule …" uden mængde og uden kendt vare */
    private record Part(ParsedIngredient ingredient, boolean onlyVague) {
    }

    private Part parsePart(String part, String splitFrom, String group) {
        List<String> leadNotes = new ArrayList<>();
        int pos = skipQualifiers(part, 0, leadNotes);
        int amountStart = pos;
        Amount amount = parseAmount(part, pos);
        if (amount == null) {
            amount = articleAmount(part, pos);
        }
        BigDecimal amountMin = null;
        BigDecimal value = null;
        Unit unit = null;
        String unitLabel = null;
        String convertedFrom = null;
        boolean vague = false;

        if (amount != null) {
            pos = skipAbbreviationDot(part, amount.end);
            BigDecimal multiplier = null;
            Multiplied multiplied = multiplication(part, pos);
            UnitToken token;
            if (multiplied != null) {
                multiplier = multiplied.factor;
                token = multiplied.unit;
                leadNotes.add(trimPunctuation(part.substring(amountStart, token.end)));
            } else {
                token = readUnit(part, pos);
            }
            if (token != null) {
                pos = token.end;
            }
            if (amount.max.signum() > 0) {
                amountMin = amount.min != null && amount.min.signum() > 0 ? amount.min : null;
                value = amount.max;
                if (multiplier != null) {
                    value = clean(value.multiply(multiplier));
                    amountMin = amountMin == null ? null : clean(amountMin.multiply(multiplier));
                }
                unit = Unit.STK;
                if (token != null) {
                    switch (token.def.kind) {
                        case METRIC -> unit = token.def.unit;
                        case PACKAGE -> {
                            unit = Unit.PK;
                            unitLabel = token.written;
                        }
                        case LABEL, STANDALONE_LABEL -> {
                            unit = null;
                            unitLabel = token.written;
                        }
                        case US -> {
                            unit = token.def.unit;
                            convertedFrom = trimPunctuation(part.substring(amountStart, token.end));
                            amountMin = convertUs(amountMin, token.def.factor);
                            value = convertUs(value, token.def.factor);
                        }
                    }
                }
                if (amountMin != null && amountMin.compareTo(value) >= 0) {
                    amountMin = null; // fx når omregning runder begge tal til det samme
                }
            }
        } else {
            UnitToken token = readUnit(part, pos);
            if (token != null && token.def.kind == Kind.STANDALONE_LABEL) {
                unitLabel = token.written;
                pos = token.end;
            } else {
                int afterVague = skipVague(part, pos, leadNotes);
                vague = afterVague != pos;
                pos = afterVague;
            }
        }

        Named named = nameAndNote(part.substring(pos), leadNotes);
        Optional<ItemMatcher.ItemMatch> match = named.match;
        ParsedIngredient ingredient = new ParsedIngredient(part, splitFrom, group, amountMin, value, unit,
                unitLabel, named.name, named.note, convertedFrom,
                match.map(ItemMatcher.ItemMatch::itemId).orElse(null),
                match.map(ItemMatcher.ItemMatch::itemName).orElse(null),
                match.map(ItemMatcher.ItemMatch::staple).orElse(false));
        return new Part(ingredient, vague && match.isEmpty());
    }

    /**
     * Springer "ca.", "cirka", "evt.", "(evt.)" … over i starten og lægger dem i {@code notes}.
     * Kun når der kommer mere tekst bagefter.
     */
    private static int skipQualifiers(String s, int pos, List<String> notes) {
        int i = skipSpaces(s, pos);
        while (true) {
            int end = s.indexOf(' ', i);
            if (end < 0) {
                return i;
            }
            String note = QUALIFIERS.get(s.substring(i, end).toLowerCase(Locale.ROOT));
            if (note == null) {
                return i;
            }
            notes.add(note);
            i = skipSpaces(s, end);
        }
    }

    /** "lidt salt" og "en smule salt" uden mængde: ordene bliver note ("lidt", "en smule"). */
    private static int skipVague(String s, int pos, List<String> notes) {
        String rest = s.substring(pos).toLowerCase(Locale.ROOT);
        for (String word : List.of("lidt", "en smule")) {
            if (rest.equals(word) || rest.startsWith(word + " ")) {
                notes.add(word);
                return skipSpaces(s, pos + word.length());
            }
        }
        return pos;
    }

    /** Punktum lige efter tallet i "1. dl mælk" ignoreres. */
    private static int skipAbbreviationDot(String s, int pos) {
        if (pos < s.length() && s.charAt(pos) == '.' && (pos + 1 == s.length() || s.charAt(pos + 1) == ' ')) {
            return pos + 1;
        }
        return pos;
    }

    /** Hele gram og ml efter omregning, og mindst 1. */
    private static BigDecimal convertUs(BigDecimal amount, BigDecimal factor) {
        if (amount == null || factor == null) {
            return amount;
        }
        BigDecimal converted = amount.multiply(factor).setScale(0, RoundingMode.HALF_UP);
        return converted.signum() > 0 ? converted : BigDecimal.ONE;
    }

    // ---------- Regel 4: mængde ----------

    /** @param min laveste tal i et interval, ellers null */
    private record Amount(BigDecimal min, BigDecimal max, int end) {
    }

    private record Num(BigDecimal value, int end) {
    }

    /**
     * Mængde eller interval ved position {@code i}: "2", "1,5", "1/2", "1 ½", "1.000", "3-4", "3 – 4",
     * "3 til 4" og "4 eller 5".
     */
    private static Amount parseAmount(String s, int i) {
        Num first = parseNumber(s, i);
        if (first == null) {
            return null;
        }
        int j = skipSpaces(s, first.end);
        if (j < s.length() && "-–—".indexOf(s.charAt(j)) >= 0) {
            Num second = parseNumber(s, skipSpaces(s, j + 1));
            if (second == null) {
                return new Amount(null, clean(first.value), j + 1); // "2-": bindestregen ignoreres
            }
            return interval(first, second);
        }
        if (j > first.end) {
            int wordEnd = s.indexOf(' ', j);
            if (wordEnd > j) {
                String word = s.substring(j, wordEnd).toLowerCase(Locale.ROOT);
                if (word.equals("til") || word.equals("eller")) {
                    Num second = parseNumber(s, skipSpaces(s, wordEnd));
                    if (second != null) {
                        return interval(first, second);
                    }
                }
            }
        }
        return new Amount(null, clean(first.value), first.end);
    }

    private static Amount interval(Num first, Num second) {
        BigDecimal a = clean(first.value);
        BigDecimal b = clean(second.value);
        return a.compareTo(b) < 0 ? new Amount(a, b, second.end) : new Amount(null, a.max(b), second.end);
    }

    private static Num parseNumber(String s, int i) {
        int n = s.length();
        if (i >= n) {
            return null;
        }
        BigDecimal fraction = FRACTIONS.get(s.charAt(i));
        if (fraction != null) {
            return new Num(fraction, i + 1);
        }
        if (!isDigit(s.charAt(i))) {
            return null;
        }
        int j = digitsEnd(s, i);
        BigDecimal whole = new BigDecimal(s.substring(i, j));
        if (j + 1 < n && (s.charAt(j) == ',' || s.charAt(j) == '.') && isDigit(s.charAt(j + 1))) {
            int k = digitsEnd(s, j + 1);
            if (s.charAt(j) == '.' && k - j - 1 == 3 && j - i <= 3 && s.charAt(i) != '0') {
                return thousands(s, i, j);
            }
            return new Num(new BigDecimal(s.substring(i, j) + "." + s.substring(j + 1, k)), k);
        }
        if (j + 1 < n && isSlash(s.charAt(j)) && isDigit(s.charAt(j + 1))) {
            int k = digitsEnd(s, j + 1);
            BigDecimal denominator = new BigDecimal(s.substring(j + 1, k));
            if (denominator.signum() == 0) {
                return new Num(whole, j); // "1/0": kun det hele tal
            }
            return new Num(whole.divide(denominator, 3, RoundingMode.HALF_UP), k);
        }
        if (j < n && FRACTIONS.containsKey(s.charAt(j))) {
            return new Num(whole.add(FRACTIONS.get(s.charAt(j))), j + 1); // "1½"
        }
        if (j + 1 < n && s.charAt(j) == ' ') {
            BigDecimal spaced = FRACTIONS.get(s.charAt(j + 1));
            if (spaced != null) {
                return new Num(whole.add(spaced), j + 2); // "1 ½"
            }
            Num mixed = mixedFraction(s, j + 1);
            if (mixed != null) {
                return new Num(whole.add(mixed.value), mixed.end); // "1 1/2"
            }
        }
        return new Num(whole, j);
    }

    /**
     * Tusindtal med punktum: "1.000", "1.000.000" og "1.000,5". Kaldes, når der står 1-3 cifre og et punktum
     * med præcis 3 cifre efter ({@code dot} er punktummets position).
     */
    private static Num thousands(String s, int start, int dot) {
        StringBuilder digits = new StringBuilder(s.substring(start, dot));
        int e = dot;
        while (e + 3 < s.length() && s.charAt(e) == '.' && digitsEnd(s, e + 1) == e + 4) {
            digits.append(s, e + 1, e + 4);
            e += 4;
        }
        if (e + 1 < s.length() && s.charAt(e) == ',' && isDigit(s.charAt(e + 1))) {
            int k = digitsEnd(s, e + 1);
            digits.append('.').append(s, e + 1, k);
            e = k;
        }
        return new Num(new BigDecimal(digits.toString()), e);
    }

    /** En ægte brøk som "1/2" ved position {@code i}, eller null. */
    private static Num mixedFraction(String s, int i) {
        if (i >= s.length() || !isDigit(s.charAt(i))) {
            return null;
        }
        int k = digitsEnd(s, i);
        if (k + 1 >= s.length() || !isSlash(s.charAt(k)) || !isDigit(s.charAt(k + 1))) {
            return null;
        }
        int m = digitsEnd(s, k + 1);
        BigDecimal numerator = new BigDecimal(s.substring(i, k));
        BigDecimal denominator = new BigDecimal(s.substring(k + 1, m));
        if (denominator.signum() == 0 || numerator.compareTo(denominator) >= 0) {
            return null;
        }
        return new Num(numerator.divide(denominator, 3, RoundingMode.HALF_UP), m);
    }

    /** "en dåse tomater" og "et fed hvidløg" tæller som 1, men kun foran en kendt enhed. */
    private static Amount articleAmount(String part, int pos) {
        int end = part.indexOf(' ', pos);
        if (end < 0) {
            return null;
        }
        String word = part.substring(pos, end).toLowerCase(Locale.ROOT);
        if ((word.equals("en") || word.equals("et")) && readUnit(part, end) != null) {
            return new Amount(null, BigDecimal.ONE, end);
        }
        return null;
    }

    private record Multiplied(BigDecimal factor, UnitToken unit) {
    }

    /** "2 x 400 g", "2x400 g", "2 × 400 g": kun når der står et tal med en metrisk enhed efter x. */
    private static Multiplied multiplication(String s, int pos) {
        int i = skipSpaces(s, pos);
        if (i >= s.length() || "xX×".indexOf(s.charAt(i)) < 0) {
            return null;
        }
        Num factor = parseNumber(s, skipSpaces(s, i + 1));
        if (factor == null || factor.value.signum() <= 0) {
            return null;
        }
        UnitToken unit = readUnit(s, factor.end);
        if (unit == null || unit.def.kind != Kind.METRIC) {
            return null;
        }
        return new Multiplied(factor.value, unit);
    }

    /** Højst 3 decimaler og ingen overflødige nuller (0.500 -> 0.5, 150 forbliver 150). */
    private static BigDecimal clean(BigDecimal value) {
        BigDecimal rounded = value.setScale(Math.min(value.scale(), 3), RoundingMode.HALF_UP).stripTrailingZeros();
        return rounded.scale() < 0 ? rounded.setScale(0) : rounded;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isSlash(char c) {
        return c == '/' || c == '⁄';
    }

    private static int digitsEnd(String s, int i) {
        int j = i;
        while (j < s.length() && isDigit(s.charAt(j))) {
            j++;
        }
        return j;
    }

    private static int skipSpaces(String s, int i) {
        int j = i;
        while (j < s.length() && s.charAt(j) == ' ') {
            j++;
        }
        return j;
    }

    // ---------- Regel 5 og 6: enhed ----------

    /** @param written unitLabel: ordet med små bogstaver og uden punktum ("dåser", "spsk"), eller fast label */
    private record UnitToken(UnitDef def, String written, int end) {
    }

    /** Ordet ved position {@code pos}, hvis det er en enhed. "150g" virker også (ordet starter lige efter tallet). */
    private static UnitToken readUnit(String s, int pos) {
        int start = skipSpaces(s, pos);
        int end = wordEnd(s, start);
        if (end == start) {
            return null;
        }
        String word = stripTrailing(s.substring(start, end).toLowerCase(Locale.ROOT));
        if (word.equals("fl")) { // "fl oz" og "fl. oz"
            int nextStart = skipSpaces(s, end);
            int nextEnd = wordEnd(s, nextStart);
            if (stripTrailing(s.substring(nextStart, nextEnd).toLowerCase(Locale.ROOT)).equals("oz")) {
                return new UnitToken(FL_OZ, "fl oz", nextEnd);
            }
            return null;
        }
        UnitDef def = UNITS.get(word);
        if (def == null) {
            return null;
        }
        return new UnitToken(def, def.label != null ? def.label : word, end);
    }

    private static int wordEnd(String s, int start) {
        int end = start;
        while (end < s.length() && " ,()+;".indexOf(s.charAt(end)) < 0) {
            end++;
        }
        return end;
    }

    /** "spsk." og "dl:" -> "spsk" og "dl". */
    private static String stripTrailing(String word) {
        int end = word.length();
        while (end > 0 && (word.charAt(end - 1) == '.' || word.charAt(end - 1) == ':')) {
            end--;
        }
        return word.substring(0, end);
    }

    // ---------- Regel 7: navn og note ----------

    private record Named(String name, String note, Optional<ItemMatcher.ItemMatch> match) {
    }

    /** @param leadNotes noter fra starten af linjen ("ca.", "lidt", "2 x 400 g"), som står først i noten */
    private Named nameAndNote(String text, List<String> leadNotes) {
        StringBuilder main = new StringBuilder();
        List<String> parenNotes = new ArrayList<>();
        StringBuilder paren = null;
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '(') {
                if (depth++ == 0) {
                    paren = new StringBuilder();
                    continue;
                }
            } else if (c == ')') {
                if (depth == 0) {
                    continue; // en løs ")" ignoreres
                }
                if (--depth == 0) {
                    parenNotes.add(paren.toString());
                    main.append(' ');
                    continue;
                }
            }
            (depth > 0 ? paren : main).append(c);
        }
        if (depth > 0) {
            parenNotes.add(paren.toString()); // parentes uden slutning: resten er note
        }

        String rest = main.toString();
        String commaNote = null;
        int comma = rest.indexOf(',');
        if (comma >= 0) {
            commaNote = rest.substring(comma + 1);
            rest = rest.substring(0, comma);
        }

        List<String> words = words(trimPunctuation(rest));
        String orNote = null;
        for (int i = 1; i < words.size(); i++) {
            if (words.get(i).equalsIgnoreCase("eller")) {
                orNote = String.join(" ", words.subList(i, words.size()));
                words = words.subList(0, i);
                break;
            }
        }

        Optional<ItemMatcher.ItemMatch> match = words.isEmpty() ? Optional.empty() : matcher.longestPrefixMatch(words);
        String restNote = null;
        if (match.isPresent()) {
            int count = Math.clamp(match.get().wordCount(), 1, words.size());
            restNote = String.join(" ", words.subList(count, words.size()));
            words = words.subList(0, count);
        }

        List<String> notes = new ArrayList<>();
        notes.add(restNote);
        notes.add(orNote);
        notes.addAll(parenNotes);
        notes.add(commaNote);
        return new Named(trimPunctuation(String.join(" ", words)), joinNotes(leadNotes, notes), match);
    }

    private static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        for (String word : text.split(" ")) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words;
    }

    /** Noter fra starten bruges som de er ("ca." beholder punktummet); resten renses for løs tegnsætning. */
    private static String joinNotes(List<String> leadNotes, List<String> notes) {
        List<String> kept = new ArrayList<>();
        for (String note : leadNotes) {
            if (!note.isEmpty()) {
                kept.add(note);
            }
        }
        for (String note : notes) {
            String cleaned = note == null ? "" : trimPunctuation(note);
            if (!cleaned.isEmpty()) {
                kept.add(cleaned);
            }
        }
        return kept.isEmpty() ? null : String.join(", ", kept);
    }

    /** Fjerner mellemrum og løs tegnsætning i begge ender: ": fløde." -> "fløde". */
    private static String trimPunctuation(String text) {
        int start = 0;
        int end = text.length();
        while (start < end && " :;,.-–—".indexOf(text.charAt(start)) >= 0) {
            start++;
        }
        while (end > start && " :;,.".indexOf(text.charAt(end - 1)) >= 0) {
            end--;
        }
        return text.substring(start, end);
    }
}
