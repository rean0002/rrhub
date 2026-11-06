package dk.rrhub.madplan.parse;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Regel 10 i docs/plan-v1.md: temperaturer i °F omregnes til °C og rundes til nærmeste 5 ("350°F" bliver
 * "175 °C"). Alle andre tal røres ikke, heller ikke "180 grader" og "180°C".
 *
 * Valg, hvor planen ikke siger noget:
 * <ul>
 *   <li>Med gradtegn, "grader F", "degrees F" eller "fahrenheit" omregnes alle tal fra 0 til 999 (også negative
 *       og intervaller: "350-375°F" bliver "175-190 °C").</li>
 *   <li>Et F alene ("350 F", "350F") er kun en temperatur, når tallet ligger mellem 150 og 550 (ovntemperaturer),
 *       F er stort, og der ikke kommer et bogstav, tal eller en bindestreg efter ("2 F-16" røres ikke).</li>
 *   <li>Står Celsius allerede ved siden af ("350°F (180°C)", "180°C/350°F"), fjernes °F-delen, og Celsius
 *       beholdes som skrevet. Ellers ville der stå to næsten ens temperaturer.</li>
 * </ul>
 *
 * Udtrykkene har kun begrænsede gentagelser ({1,3}, ?) og ingen indlejrede, så der er ingen katastrofal
 * backtracking.
 */
final class FahrenheitConverter {

    private static final int BARE_MIN = 150;
    private static final int BARE_MAX = 550;

    private static final String NUM = "\\d{1,3}(?:[.,]\\d)?";
    /** Ikke midt i et ord eller tal: "B350F" og "1.350°F" røres ikke. */
    private static final String BEFORE = "(?<![\\p{L}\\d.,\\-−–])";
    private static final String DEGREE = "[°º˚]";
    private static final String END = "(?![\\p{L}\\d])";

    private static final String C_TEMP = "[-−]?" + NUM + "(?:\\s?[-–]\\s?" + NUM + ")?\\s?"
            + "(?:" + DEGREE + "\\s?C(?:elsius)?|(?i:grader)(?:\\s?C(?:elsius)?)?|(?i:celsius)|C)" + END;

    private static final Pattern PAIR_F_FIRST = Pattern.compile(BEFORE + fTemp(false)
            + "\\s?(?:\\(\\s?(?<c1>" + C_TEMP + ")\\s?\\)|/\\s?(?<c2>" + C_TEMP + "))");
    private static final Pattern PAIR_C_FIRST = Pattern.compile(BEFORE + "(?<c>" + C_TEMP + ")"
            + "\\s?(?:\\(\\s?" + fTemp(false) + "\\s?\\)|/\\s?" + fTemp(false) + ")");
    private static final Pattern SINGLE = Pattern.compile(BEFORE + fTemp(true));

    private FahrenheitConverter() {
    }

    /** "350 °F", "350°F", "350° F", "350°Fahrenheit", "350 grader F", "350 degrees F", "350 fahrenheit", "350 F". */
    private static String fTemp(boolean named) {
        String neg = named ? "(?<neg>[-−])?" : "[-−]?";
        String from = named ? "(?<from>" + NUM + ")" : NUM;
        String to = named ? "(?<to>" + NUM + ")" : NUM;
        String bare = named ? "(?<bare>F)" : "F";
        return neg + from + "(?:\\s?[-–]\\s?" + to + ")?\\s?"
                + "(?:" + DEGREE + "\\s?[Ff](?:ahrenheit)?"
                + "|(?i:grader|degrees?|deg\\.?)\\s?(?:[Ff]ahrenheit|[Ff])"
                + "|[Ff]ahrenheit"
                + "|" + bare + "(?![-–‐]))" + END;
    }

    /** @return teksten med °F omregnet; null giver null */
    static String toCelsius(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = replacePairs(text, PAIR_F_FIRST);
        result = replacePairs(result, PAIR_C_FIRST);
        return replaceSingles(result);
    }

    private static String replacePairs(String text, Pattern pattern) {
        Matcher m = pattern.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String celsius = pattern == PAIR_C_FIRST ? m.group("c") : firstNonNull(m.group("c1"), m.group("c2"));
            m.appendReplacement(sb, Matcher.quoteReplacement(celsius));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static String replaceSingles(String text) {
        Matcher m = SINGLE.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            double from = number(m.group("from"));
            Double to = m.group("to") == null ? null : number(m.group("to"));
            if (m.group("neg") != null) {
                from = -from;
            }
            String replacement;
            if (m.group("bare") != null && (!isOvenTemperature(from) || (to != null && !isOvenTemperature(to)))) {
                replacement = m.group(); // et F alene uden for ovntemperaturer er nok ikke Fahrenheit
            } else if (to == null) {
                replacement = celsius(from) + " °C";
            } else {
                replacement = celsius(from) + "-" + celsius(to) + " °C";
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static boolean isOvenTemperature(double value) {
        return value >= BARE_MIN && value <= BARE_MAX;
    }

    private static double number(String text) {
        return Double.parseDouble(text.replace(',', '.'));
    }

    /** (F - 32) × 5/9, rundet til nærmeste 5. 350 giver 175, 0 giver -20 og 500 giver 260. */
    static long celsius(double fahrenheit) {
        return Math.round((fahrenheit - 32) * 5 / 9 / 5) * 5;
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
    }
}
