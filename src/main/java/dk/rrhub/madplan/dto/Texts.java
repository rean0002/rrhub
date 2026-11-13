package dk.rrhub.madplan.dto;

import java.util.regex.Pattern;

/**
 * Rensning af tekst fra API'et, før den valideres. Kontroltegn (fx NUL fra en kopieret tekst) og usynlige tegn som
 * nulbredde-mellemrum fjernes, så de hverken når databasen (PostgreSQL afviser NUL i tekst, og det gav en misvisende
 * 409) eller vises i appen, hvor "Køkken\u200Brulle" ellers ligner "Køkkenrulle" uden at være det.
 * Enlige surrogater (halve emoji, ugyldig UTF-16) fjernes af samme grund. Teksten trimmes bagefter, så
 * længdegrænserne gælder den rensede tekst. Bruges af request-DTO'erne og til søgeordet {@code q}.
 */
public final class Texts {

    /**
     * Alle kontroltegn (C0, DEL og C1) undtagen tabulator og linjeskift, enlige surrogater og usynlige formattegn, der
     * kun skaber forvirring i en tekst: blødt bindestreg (U+00AD), mongolsk vokalskiller (U+180E), nulbredde-mellemrum
     * (U+200B), retningsmærker og -overstyringer (U+200E-200F, U+202A-202E, U+2066-2069), ordsamler og usynlige
     * operatorer (U+2060-2064), forældede formattegn (U+206A-206F), BOM (U+FEFF) og annoteringstegn (U+FFF9-FFFB).
     * Ikke hele kategorien Cf: ZWJ (U+200D), ZWNJ (U+200C), variantvælgere og tag-tegn bruges i emoji (fx 👩‍💻 og
     * flag) og i nogle sprog, så de bliver.
     */
    private static final Pattern CONTROL = Pattern.compile("[[\\p{Cc}\\p{Cs}]&&[^\\t\\n\\r]]"
            + "|[\\u00AD\\u180E\\u200B\\u200E\\u200F\\u202A-\\u202E\\u2060-\\u2064\\u2066-\\u206F\\uFEFF\\uFFF9-\\uFFFB]");
    /** Windows- og gamle Mac-linjeskift i felter med flere linjer. */
    private static final Pattern CR = Pattern.compile("\\r\\n?");
    /** Tabulator og linjeskift i et felt på én linje. */
    private static final Pattern LINE_BREAKS = Pattern.compile("[\\t\\n\\r]+");

    private Texts() {
    }

    /** Et felt på én linje (navn, alias, ingredienslinje): kontroltegn fjernes, linjeskift og tab bliver mellemrum. */
    static String singleLine(String s) {
        if (s == null) {
            return null;
        }
        return LINE_BREAKS.matcher(CONTROL.matcher(s).replaceAll("")).replaceAll(" ").strip();
    }

    /** Et felt med flere linjer (tips, tekstfelterne til parseren): tab beholdes, og linjeskift bliver \n. */
    static String multiLine(String s) {
        if (s == null) {
            return null;
        }
        return CR.matcher(CONTROL.matcher(s).replaceAll("")).replaceAll("\n").strip();
    }

    /**
     * Søgeordet {@code q} til en liste: renset som {@link #singleLine} og afkortet til {@code max} tegn uden at dele
     * et tegnpar (emoji). Null forbliver null.
     */
    public static String searchQuery(String q, int max) {
        String cleaned = singleLine(q);
        if (cleaned == null || cleaned.length() <= max) {
            return cleaned;
        }
        int end = Character.isHighSurrogate(cleaned.charAt(max - 1)) ? max - 1 : max;
        return cleaned.substring(0, end);
    }

    /**
     * Afkorter en tekst, vi selv har lavet (fx indkøbslistens mængdetekst), så den passer i en kolonne på {@code max}
     * tegn. Er den for lang, slutter den med "…", og et tegnpar (emoji) deles aldrig. Null forbliver null.
     */
    public static String shorten(String s, int max) {
        if (s == null || s.length() <= max) {
            return s;
        }
        int end = max - 1;
        if (Character.isHighSurrogate(s.charAt(end - 1))) {
            end--;
        }
        return s.substring(0, end).stripTrailing() + "…";
    }

    /** Som {@link #singleLine}, men en tom tekst bliver null. */
    static String singleLineOrNull(String s) {
        String cleaned = singleLine(s);
        return cleaned == null || cleaned.isEmpty() ? null : cleaned;
    }

    /** Som {@link #multiLine}, men en tom tekst bliver null. */
    static String multiLineOrNull(String s) {
        String cleaned = multiLine(s);
        return cleaned == null || cleaned.isEmpty() ? null : cleaned;
    }

    /** Første bogstav stort ("guacamole" → "Guacamole"), til navne i fejltekster. Null og tom forbliver som de er. */
    public static String capitalized(String s) {
        if (s == null || s.isEmpty()) {
            return s;
        }
        int first = s.codePointAt(0);
        return new StringBuilder().appendCodePoint(Character.toUpperCase(first))
                .append(s, Character.charCount(first), s.length()).toString();
    }
}
