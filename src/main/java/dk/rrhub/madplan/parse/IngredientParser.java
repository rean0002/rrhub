package dk.rrhub.madplan.parse;

import dk.rrhub.madplan.model.Unit;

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
 * Linjer fra TikTok-tekster (trin 6g): "Salt og peber" deles i to, "Saften fra ½ citron" og "Kartofler, 1 kg" skrives
 * om, så mængden står først, ord som "til pensling" og "efter smag" bliver note, og katalogopslaget ser bort fra et
 * tillægsord foran navnet ("1 stort løg" kobles til Løg).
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

    /** unitLabel for "1 portion …" og "2 portioner …". Kun efter en mængde, som "fed". */
    public static final String PORTION = "portion";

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
    /** "4 cloves garlic" giver 4 fed, men "4 cloves" alene er krydderiet nelliker (navnet "cloves"). */
    private static final UnitDef CLOVE = new UnitDef(Kind.LABEL, null, null, "fed");

    /** Tillægsord foran navnet, som katalogopslaget ser bort fra: "1 stort løg" kobles til Løg. Navnet ændres ikke. */
    private static final java.util.Set<String> ADJECTIVES = java.util.Set.of(
            "stor", "stort", "store", "lille", "små", "mellemstor", "mellemstort", "mellemstore", "god", "godt", "gode",
            "tør", "tørt", "tørre", "frisk", "friskt", "friske", "fin", "fint", "fine", "hel", "helt", "hele",
            "large", "small", "medium", "big", "good", "fresh", "dry", "whole");

    /**
     * Ord efter navnet, der fortæller hvad ingrediensen bruges til, og som derfor bliver note:
     * "1 æggeblomme til pensling", "olie til stegning", "1 egg for brushing", "salt efter smag", "pepper to taste".
     * Kun disse ord, så "pasta til lasagne" bliver ved navnet.
     */
    private static final Map<String, java.util.Set<String>> PURPOSES = Map.of(
            "til", java.util.Set.of("pensling", "servering", "pynt", "stegning", "friture", "friturestegning", "drys",
                    "topping", "formen", "panden", "smøring"),
            "for", java.util.Set.of("brushing", "serving", "garnish", "garnishing", "frying", "dusting", "drizzling",
                    "greasing", "topping"),
            "to", java.util.Set.of("taste", "serve", "garnish"),
            "efter", java.util.Set.of("smag", "behov"),
            "as", java.util.Set.of("needed"));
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
        words(Kind.LABEL, null, "fed", "skive", "skiver", "stængel", "stængler", "kvist", "kviste", "rulle", "ruller",
                "plade", "plader");
        // "1 portion guacamole": en del-opskrift (trin 6h), hvis navnet er en af husstandens opskrifter
        // (IngredientParseService). Ellers en almindelig ukendt ingrediens med ordet "portion"
        UNITS.put("portion", new UnitDef(Kind.LABEL, null, null, PORTION));
        UNITS.put("portioner", new UnitDef(Kind.LABEL, null, null, PORTION));
        UNITS.put("clove", CLOVE);
        UNITS.put("cloves", CLOVE);
        words(Kind.STANDALONE_LABEL, null, "knivspids", "knivspidser", "håndfuld", "håndfulde", "nip");
        words(Kind.US, Unit.SPSK, "tbsp", "tbsps", "tbs", "tablespoon", "tablespoons");
        words(Kind.US, Unit.TSK, "tsp", "tsps", "teaspoon", "teaspoons");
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
        java.util.Set<String> choosableGroups = new java.util.HashSet<>();
        for (LogicalLine line : logicalLines(ingredientsText, choosableGroups)) {
            String text = line.text.toString();
            List<String> parts = splitOnPlus(text);
            String splitFrom = parts.size() > 1 ? text : null;
            ParsedIngredient previous = null; // forrige del af samme linje
            List<Piece> pieces = new ArrayList<>();
            for (String part : parts) {
                pieces.addAll(splitOnAnd(part));
            }
            if (splitFrom == null && pieces.size() > parts.size()) {
                splitFrom = text; // "Salt og peber" er delt i to
            }
            for (Piece piece : pieces) {
                String part = piece.raw;
                Part parsed = parsePart(piece, splitFrom, line.group);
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
        // En gruppe er "vælg selv" på alle sine linjer, hvis bare én af dens overskrifter har "(vælg)"
        result.replaceAll(i -> i.withChoosable(i.group() != null && choosableGroups.contains(i.group())));
        return result;
    }

    /** "(vælg)" sidst i en gruppeoverskrift, uanset store og små bogstaver: "Fyld (vælg):". */
    static final String CHOOSE_MARK = "(vælg)";

    /** Navnet uden "(vælg)" til sidst, eller null, når overskriften ikke har det. */
    static String withoutChooseMark(String name) {
        int start = name.length() - CHOOSE_MARK.length();
        if (start < 0 || !name.regionMatches(true, start, CHOOSE_MARK, 0, CHOOSE_MARK.length())) {
            return null;
        }
        return trimPunctuation(name.substring(0, start));
    }

    /** En del uden mængde, ord og note (fx "-" eller ", ,") giver ingen ingrediens. */
    private static boolean isEmpty(ParsedIngredient ingredient) {
        return ingredient.amount() == null && ingredient.unitLabel() == null && ingredient.name().isEmpty()
                && ingredient.note() == null;
    }

    private static ParsedIngredient withExtraNote(ParsedIngredient p, String extra) {
        String note = p.note() == null ? extra : p.note() + ", " + extra;
        return new ParsedIngredient(p.rawText(), p.splitFrom(), p.group(), p.amountMin(), p.amount(), p.unit(),
                p.unitLabel(), p.name(), note, p.convertedFrom(), p.itemId(), p.itemName(), p.isStaple(),
                p.matchedAliasId(), p.matchedAlias(), p.componentRecipeId(), p.componentRecipeName(), p.choosable());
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

    /** @param choosableGroups fyldes med navnene på grupper, hvis overskrift har "(vælg)" (regel 1) */
    private static List<LogicalLine> logicalLines(String ingredientsText, java.util.Set<String> choosableGroups) {
        List<LogicalLine> lines = new ArrayList<>();
        String group = null;
        LogicalLine current = null; // seneste ingredienslinje siden sidste overskrift
        for (String raw : ingredientsText.lines().toList()) {
            String line = stripNumbering(stripTightBullet(stripBullets(normalizeSpaces(raw))));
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
                String chosen = withoutChooseMark(name);
                if (chosen != null) {
                    name = chosen;
                }
                if (!name.isEmpty()) {
                    group = name;
                    current = null;
                    if (chosen != null) {
                        choosableGroups.add(name);
                    }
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
    static String normalizeSpaces(String raw) {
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
    static String stripBullets(String line) {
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

    /** Et punkt uden mellemrum efter, som i engelske tekster: "-½ lb oksekød" og "-neutral oil". */
    private static String stripTightBullet(String line) {
        if (line.length() > 1 && "-–*".indexOf(line.charAt(0)) >= 0) {
            char next = line.charAt(1);
            if (Character.isLetterOrDigit(next) || FRACTIONS.containsKey(next)) {
                return line.substring(1);
            }
        }
        return line;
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

    // ---------- Linjer fra TikTok: "Salt og peber", "Saften fra ½ citron", "Kartofler, 1 kg" ----------

    /**
     * Én ingrediens, før den tolkes.
     *
     * @param raw       teksten, som den gemmes (rawText)
     * @param parseText teksten, der tolkes, evt. skrevet om ("1 kg Kartofler" for "Kartofler, 1 kg")
     * @param leadNotes noter, der står først ("saft" for "Saften fra ½ citron")
     */
    private record Piece(String raw, String parseText, List<String> leadNotes) {
        static Piece of(String text) {
            List<String> notes = new ArrayList<>();
            String parseText = rewrite(text, notes);
            return new Piece(text, parseText, notes);
        }
    }

    private static final java.util.Set<String> AND_WORDS = java.util.Set.of("og", "and", "&");
    /** Ord i starten, der betyder, at linjen ikke er to varer: "lidt salt og peber", "en dåse …", "a pinch …". */
    private static final java.util.Set<String> NO_SPLIT_START = java.util.Set.of(
            "lidt", "en", "et", "a", "an", "some", "evt.", "evt", "ca.", "ca", "cirka", "eventuelt");

    /**
     * "Salt og friskkværnet peber" og "Salt and pepper to taste" er to ingredienser: hver side er 1-3 ord uden tal,
     * bindestreg eller skråstreg, og hele navnet er ikke en vare i kataloget ("mac and cheese" kan være én vare).
     * "efter smag"/"to taste" til sidst kommer med på begge. Andre linjer gives videre uændret.
     */
    private List<Piece> splitOnAnd(String part) {
        List<String> words = words(part);
        if (words.size() < 3 || NO_SPLIT_START.contains(words.get(0).toLowerCase(Locale.ROOT))) {
            return List.of(Piece.of(part));
        }
        for (char c : part.toCharArray()) {
            if (isDigit(c) || FRACTIONS.containsKey(c) || "-/(),:".indexOf(c) >= 0) {
                return List.of(Piece.of(part));
            }
        }
        int and = -1;
        for (int i = 1; i < words.size() - 1; i++) {
            if (AND_WORDS.contains(words.get(i).toLowerCase(Locale.ROOT))) {
                if (and >= 0) {
                    return List.of(Piece.of(part)); // "salt og peber og olie": for usikkert
                }
                and = i;
            }
        }
        if (and < 0) {
            return List.of(Piece.of(part));
        }
        List<String> right = new ArrayList<>(words.subList(and + 1, words.size()));
        String tail = "";
        int purpose = purposeIndex(right);
        if (purpose > 0) {
            tail = " " + String.join(" ", right.subList(purpose, right.size()));
            right = right.subList(0, purpose);
        }
        List<String> left = words.subList(0, and);
        if (left.size() > 3 || right.isEmpty() || right.size() > 3) {
            return List.of(Piece.of(part));
        }
        Optional<ItemMatcher.ItemMatch> whole = matcher.longestPrefixMatch(words);
        if (whole.isPresent() && whole.get().wordCount() > and) {
            return List.of(Piece.of(part)); // hele navnet er en vare
        }
        return List.of(Piece.of(String.join(" ", left) + tail), Piece.of(String.join(" ", right) + tail));
    }

    /** Index på "til"/"for"/"efter" … foran et formålsord ("til pensling", "to taste"), ellers -1. */
    private static int purposeIndex(List<String> words) {
        for (int i = 1; i + 1 < words.size(); i++) {
            java.util.Set<String> next = PURPOSES.get(words.get(i).toLowerCase(Locale.ROOT));
            if (next != null && next.contains(trimPunctuation(words.get(i + 1)).toLowerCase(Locale.ROOT))) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Skriver linjer om, så mængden står først. Kun når linjen ikke allerede starter med en mængde:
     * <ul>
     *   <li>"Saften fra ½ citron", "Skal og saft af 1 citron", "Juice of 1 lemon": mængden fra den indre del, og ordene
     *       foran bliver note ("saft", "skal og saft", "juice"). Højst 4 ord foran "fra"/"af"/"of"/"from".</li>
     *   <li>"Kartofler, 1 kg", "Løg, 2" og "Kartofler 1 kg": mængde (og enhed) til sidst. Uden komma skal der være en
     *       enhed, så "Mel type 00" ikke ændres.</li>
     * </ul>
     *
     * @param leadNotes får noten fra den første form
     */
    private static String rewrite(String text, List<String> leadNotes) {
        List<String> words = words(text);
        if (words.isEmpty() || startsWithNumber(words.get(0))) {
            return text;
        }
        for (int i = 1; i <= 4 && i + 1 < words.size(); i++) {
            String connector = words.get(i).toLowerCase(Locale.ROOT);
            if ((connector.equals("fra") || connector.equals("af") || connector.equals("of") || connector.equals("from"))
                    && startsWithNumber(words.get(i + 1)) && allLetters(words.subList(0, i))) {
                leadNotes.add(juiceNote(words.subList(0, i)));
                return String.join(" ", words.subList(i + 1, words.size()));
            }
        }
        // Mængde og evt. enhed til sidst
        int n = words.size();
        String last = words.get(n - 1);
        boolean lastIsUnit = n >= 3 && readUnit(last, 0) != null && isAmountWord(words.get(n - 2));
        int amountAt = lastIsUnit ? n - 2 : n - 1;
        if (amountAt < 1 || !isAmountWord(words.get(amountAt))) {
            // "500g" som ét ord: tal og enhed sammen
            if (n >= 2 && glued(last)) {
                amountAt = n - 1;
                lastIsUnit = true;
            } else {
                return text;
            }
        }
        String before = String.join(" ", words.subList(0, amountAt));
        boolean comma = before.endsWith(",");
        if (!comma && !lastIsUnit) {
            return text;
        }
        String name = comma ? before.substring(0, before.length() - 1).strip() : before;
        if (name.isEmpty() || !allLetters(words(name))) {
            return text;
        }
        return String.join(" ", words.subList(amountAt, n)) + " " + name;
    }

    /** "saften" -> "saft", "skallen" -> "skal"; resten med små bogstaver. */
    private static String juiceNote(List<String> words) {
        List<String> out = new ArrayList<>();
        for (String word : words) {
            String w = word.toLowerCase(Locale.ROOT);
            out.add(switch (w) {
                case "saften" -> "saft";
                case "skallen" -> "skal";
                default -> w;
            });
        }
        return String.join(" ", out);
    }

    private static boolean allLetters(List<String> words) {
        for (String word : words) {
            String w = word.endsWith(",") ? word.substring(0, word.length() - 1) : word;
            if (w.isEmpty() || !w.codePoints().allMatch(Character::isLetter) && !w.equals("&")) {
                return false;
            }
        }
        return true;
    }

    /** Et tal, en brøk eller et interval ("2", "1,5", "½", "2-3"), hele ordet. */
    private static boolean isAmountWord(String word) {
        Amount amount = parseAmount(word, 0);
        return amount != null && amount.end == word.length();
    }

    /** "500g", "1kg": tal efterfulgt af en enhed i samme ord. */
    private static boolean glued(String word) {
        Amount amount = parseAmount(word, 0);
        if (amount == null || amount.end >= word.length()) {
            return false;
        }
        UnitToken token = readUnit(word, amount.end);
        return token != null && token.end == word.length();
    }

    // ---------- Én ingrediens ----------

    /** @param onlyVague delen er kun "lidt …"/"en smule …" uden mængde og uden kendt vare */
    private record Part(ParsedIngredient ingredient, boolean onlyVague) {
    }

    private Part parsePart(Piece piece, String splitFrom, String group) {
        String part = piece.parseText;
        List<String> leadNotes = new ArrayList<>(piece.leadNotes);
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
                if (token != null && token.def == CLOVE && skipSpaces(part, token.end) == part.length()) {
                    token = null; // "4 cloves" alene er krydderiet
                }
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
        ParsedIngredient ingredient = new ParsedIngredient(piece.raw, splitFrom, group, amountMin, value, unit,
                unitLabel, named.name, named.note, convertedFrom,
                match.map(ItemMatcher.ItemMatch::itemId).orElse(null),
                match.map(ItemMatcher.ItemMatch::itemName).orElse(null),
                match.map(ItemMatcher.ItemMatch::staple).orElse(false),
                match.map(ItemMatcher.ItemMatch::aliasId).orElse(null),
                match.map(ItemMatcher.ItemMatch::alias).orElse(null));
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

    /**
     * En mængde alene, som i regel 4.
     *
     * @param min laveste tal i et interval ("3-4" giver 3), ellers null
     * @param max mængden (ved interval den høje værdi), altid over 0
     */
    public record AmountOnly(BigDecimal min, BigDecimal max) {
    }

    /**
     * Teksten tolket som en mængde alene efter regel 4: "200", "1,5", "1.5", "½", "1 ½", "1/2", "1.000" og intervallet
     * "3-4" (også "3 til 4"). Bruges, når en mængde rettes til i dag (trin 7e), så den læses som i formularen.
     *
     * @return mængden, eller null, hvis teksten er tom, har andet end en mængde, eller mængden ikke er over 0
     */
    public static AmountOnly amountOnly(String text) {
        if (text == null) {
            return null;
        }
        String s = normalizeSpaces(text).strip();
        Amount amount = s.isEmpty() ? null : parseAmount(s, 0);
        if (amount == null || amount.end != s.length() || amount.max.signum() <= 0) {
            return null;
        }
        BigDecimal min = amount.min != null && amount.min.signum() > 0 ? amount.min : null;
        return new AmountOnly(min, amount.max);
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

        String purposeNote = null;
        int purpose = purposeIndex(words);
        if (purpose > 0) {
            purposeNote = String.join(" ", words.subList(purpose, words.size()));
            words = words.subList(0, purpose);
        }

        Optional<ItemMatcher.ItemMatch> match = words.isEmpty() ? Optional.empty() : matcher.longestPrefixMatch(words);
        if (match.isEmpty() && words.size() > 1 && ADJECTIVES.contains(words.get(0).toLowerCase(Locale.ROOT))) {
            // "stort løg" kobles til Løg; navnet beholder tillægsordet
            match = matcher.longestPrefixMatch(words.subList(1, words.size()))
                    .map(m -> m.withWordCount(m.wordCount() + 1));
        }
        String restNote = null;
        if (match.isPresent()) {
            int count = Math.clamp(match.get().wordCount(), 1, words.size());
            restNote = String.join(" ", words.subList(count, words.size()));
            words = words.subList(0, count);
        }

        List<String> notes = new ArrayList<>();
        notes.add(restNote);
        notes.add(orNote);
        notes.add(purposeNote);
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
