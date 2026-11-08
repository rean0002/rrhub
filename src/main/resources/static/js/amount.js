/*
 * Mængder i opskrifter: skalering og visning efter designets regler (design/v1b/index.html, "Opskriften").
 * Ren JavaScript uden DOM, så den kan testes med `node --test` (src/test/js/amount.test.mjs)
 * og importeres i browseren med <script type="module">.
 *
 * Regler:
 * - Intervaller med tankestreg: 3–4 skaleret til det dobbelte bliver 6–8.
 * - stk, pk, fed, spsk og tsk (og andre ord uden enhed): ¼ ½ ¾, ellers højst 1 decimal.
 * - g og ml: hele tal, rundet til nærmeste 5 fra 50 og op.
 * - dl, l og kg: højst 1 decimal.
 * - Altid decimalkomma.
 * - En mængde over 0 vises aldrig som 0 (mindst 1 g/ml, ellers 0,1).
 */

const UNIT_TEXT = { G: "g", KG: "kg", ML: "ml", DL: "dl", L: "l", SPSK: "spsk", TSK: "tsk", STK: "", PK: "pk" };
const WHOLE_UNITS = new Set(["G", "ML"]);
const DECIMAL_UNITS = new Set(["DL", "L", "KG"]);
const FRACTIONS = { 25: "¼", 50: "½", 75: "¾" };

/** Mængden til `persons` personer for en opskrift til `servings`. Ganger før der divideres (færre afrundingsfejl). */
export function scale(value, servings, persons) {
    if (value == null) return null;
    const v = Number(value);
    if (!servings || !persons || servings === persons) return v;
    return (v * persons) / servings;
}

/** 1.5 -> "1,5" (højst én decimal). */
function oneDecimal(v) {
    const rounded = Math.round(v * 10) / 10;
    return String(rounded).replace(".", ",");
}

/** Et enkelt tal vist efter reglerne for enheden (unit er fx "G", "STK" eller null). */
export function formatNumber(value, unit) {
    const v = Number(value);
    if (!Number.isFinite(v)) return "";
    if (v <= 0) return "0";

    if (WHOLE_UNITS.has(unit)) {
        const n = v >= 50 ? Math.round(v / 5) * 5 : Math.round(v);
        return String(Math.max(n, 1));
    }
    if (DECIMAL_UNITS.has(unit)) {
        return Math.round(v * 10) === 0 ? "0,1" : oneDecimal(v);
    }

    // stk, pk, spsk, tsk, fed og andre ord: brøker, ellers én decimal
    let whole = Math.floor(v + 1e-9);
    let rest = Math.round((v - whole) * 100);
    if (rest === 100) { whole += 1; rest = 0; }
    if (rest === 0) return String(whole);
    if (FRACTIONS[rest]) return (whole || "") + FRACTIONS[rest];

    const tenths = Math.round(v * 10);
    if (tenths === 0) return "0,1";
    if (tenths % 10 === 0) return String(tenths / 10);
    if (tenths % 10 === 5) return (Math.floor(tenths / 10) || "") + "½";
    return oneDecimal(v);
}

/**
 * Ordet efter tallet: "g", "spsk", "" for stk, "dåse"/"pk" for pakker og "fed" for et ord uden enhed.
 */
export function unitText(unit, unitLabel) {
    if (unit == null || unit === "STK" || unit === "PK") {
        if (unitLabel) return unitLabel;
    }
    if (unit == null) return "";
    return UNIT_TEXT[unit] ?? "";
}

/**
 * Hele mængden for en ingrediens ({amountMin, amount, unit, unitLabel}) til `persons` personer:
 * "6–8", "400 g", "1½ dåse", "2 fed". Tom streng, når ingrediensen ikke har nogen mængde ("salt").
 */
export function formatAmount(ingredient, servings, persons) {
    if (!ingredient || ingredient.amount == null) return "";
    const { unit, unitLabel } = ingredient;
    let text = formatNumber(scale(ingredient.amount, servings, persons), unit);
    if (ingredient.amountMin != null) {
        const low = formatNumber(scale(ingredient.amountMin, servings, persons), unit);
        if (low !== text) text = low + "–" + text;
    }
    const word = unitText(unit, unitLabel);
    return word ? text + " " + word : text;
}
