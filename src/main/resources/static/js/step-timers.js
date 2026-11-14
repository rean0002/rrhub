/*
 * Tider i trinteksten (trin 10b): finder "35 min", "5-6 minutter", "et kvarter", "en halv time", "1½ time",
 * "1 time og 15 min", "1 t. 15 min", "30 sek" og engelske "10 minutes", så kogetilstanden kan gøre dem til en knap,
 * der starter en timer. Ren logik uden DOM, testet med `node --test` (src/test/js/step-timers.test.mjs).
 *
 * Kun et tal (eller et talord) lige foran en tidsenhed tæller. Derfor bliver "225 °C", "200 g", "2 cm", "Trin 2" og
 * "kl. 18.30" aldrig til en tid. "ca." og et punktum efter "min." kommer ikke med i knappen ("ca.20 min" virker).
 * "t"/"t." for time tæller kun lige efter et tal med cifre ("1 t. 15 min"), så "t.eks." og et løst "t" ikke gør.
 * To tider med "til" eller en tankestreg imellem er ét interval: "45 minutter til 1 time", "15 min. – 20 min.".
 *
 * Et interval ("5-6 minutter") starter på den laveste tid: maden kan altid få et minut mere (+1 min på timeren),
 * men den kan ikke koge mindre. Begge ender kommer med (minSeconds, maxSeconds), og knappen viser teksten, som den står.
 *
 * JavaScripts \s dækker også hårde mellemrum (U+00A0) fra de fede mængder.
 */

const FRACTIONS = { "½": 0.5, "¼": 0.25, "¾": 0.75 };

/** Talord foran en enhed. "en halv"/"et halvt" og "halvanden" giver en halv og halvanden. */
const WORDS = {
    en: 1, "én": 1, et: 1, "ét": 1, to: 2, tre: 3, fire: 4, fem: 5, seks: 6, syv: 7, otte: 8, ni: 9, ti: 10,
    elleve: 11, tolv: 12, femten: 15, tyve: 20, tredive: 30, fyrre: 40, halvtreds: 50,
    halvanden: 1.5, halvandet: 1.5,
};

/** Enhederne i sekunder. Genitiv-s er med ("2 timers hævning"). "t" kun efter cifre (se singles). */
const UNITS = [
    { re: "sekunders?|sekund|sek|seconds?|secs?", seconds: 1 },
    { re: "minutters?|minut|minutes?|mins?", seconds: 60 },
    { re: "kvarters?", seconds: 900 },
    { re: "timers?|time|hours?|hrs?|t", seconds: 3600 },
];

const NUM = String.raw`\d+(?:[.,]\d+)?(?:\s?[½¼¾])?|[½¼¾]`;
const WORD = String.raw`(?:en|et)\s+halvt?|${Object.keys(WORDS).sort((a, b) => b.length - a.length).join("|")}`;
const QTY = `(?:${NUM}|${WORD})`;
const SEP = String.raw`\s*(?:-|–|—|til|to)\s*`;
const UNIT = UNITS.map((u) => u.re).join("|");

// Ikke midt i et ord eller tal ("x2 min", "12,5", "1.5"), men gerne lige efter "ca." Enheden skal slutte ordet
// ("2 mine" er ingen tid), og en forkortelse med punktum må ikke fortsætte med et bogstav ("1 t.eks.")
const ONE = new RegExp(
    String.raw`(?<![\p{L}\d,])(?<!\d\.)(${QTY})(?:${SEP}(${QTY}))?\s*(${UNIT})(?![\p{L}\d])(?!\.\p{L})`, "giu");
const DIGITS = /^[\d½¼¾]/;
/** En forkortelse, hvis punktum hører til den og ikke til mellemrummet efter: "min.", "sek.", "t.". */
const ABBR = /(?:^|\s)(?:min|mins|sek|secs?|hrs?|t)$/i;
const RANGE_GAP = /^\.?\s*(?:-|–|—|til|to)\s*$/i;
const SUM_GAP = /^\.?\s+(?:og\s+)?$/i;

/** Højst et døgn: længere er næppe en timer, man vil have i køkkenet. */
export const MAX_SECONDS = 24 * 3600;

/** Tallet i "35", "1,5", "1½", "½", "en", "halvanden", "en halv". null, når det ikke er et tal. */
export function quantityValue(raw) {
    const s = String(raw ?? "").trim().toLowerCase().replace(/\s+/g, " ");
    if (/^(en|et) halvt?$/.test(s)) return 0.5;
    if (s in WORDS) return WORDS[s];
    const m = /^(\d+(?:[.,]\d+)?)?\s?([½¼¾])?$/.exec(s);
    if (!m || (!m[1] && !m[2])) return null;
    return (m[1] ? Number(m[1].replace(",", ".")) : 0) + (m[2] ? FRACTIONS[m[2]] : 0);
}

function unitSeconds(raw) {
    const s = raw.toLowerCase();
    return UNITS.find((u) => new RegExp(`^(?:${u.re})$`).test(s)).seconds;
}

/** De enkelte tider uden sammenlægning ("1 time" og "15 min" hver for sig). */
function singles(text) {
    const found = [];
    for (const m of text.matchAll(ONE)) {
        // "t" kun efter cifre ("1 t", "1½ t"), ikke efter talord ("en t")
        if (m[3].toLowerCase() === "t" && (!DIGITS.test(m[1]) || (m[2] != null && !DIGITS.test(m[2])))) continue;
        const unit = unitSeconds(m[3]);
        const a = quantityValue(m[1]);
        const b = m[2] != null ? quantityValue(m[2]) : a;
        if (a == null || b == null) continue;
        const lo = Math.round(Math.min(a, b) * unit);
        const hi = Math.round(Math.max(a, b) * unit);
        if (lo <= 0) continue;
        found.push({ start: m.index, end: m.index + m[0].length, minSeconds: lo, maxSeconds: hi, unit });
    }
    return found;
}

/**
 * Alle tider i teksten: [{start, end, text, seconds, minSeconds, maxSeconds, range}], sorteret efter start.
 * start/end er UTF-16-index som JavaScripts strenge. seconds er tiden, timeren starter på (den laveste ved et
 * interval). "1 time og 15 min" og "2 timer 30 minutter" er én tid, og "45 minutter til 1 time" er ét interval.
 * Tider over et døgn springes over.
 */
export function findDurations(text) {
    const s = typeof text === "string" ? text : "";
    const merged = [];
    for (const d of singles(s)) {
        const prev = merged[merged.length - 1];
        let gap = prev ? s.slice(prev.end, d.start) : null;
        // Et punktum lige efter "min" eller "t" hører til forkortelsen; ellers er det et punktum, der slutter sætningen
        if (gap?.startsWith(".") && !ABBR.test(s.slice(prev.start, prev.end))) gap = null;
        // To enkelte tider med "til" eller tankestreg imellem, den korteste først: ét interval
        if (gap != null && !prev.joined && prev.minSeconds === prev.maxSeconds && d.minSeconds === d.maxSeconds
            && prev.minSeconds < d.minSeconds && RANGE_GAP.test(gap)) {
            prev.end = d.end;
            prev.maxSeconds = d.maxSeconds;
            prev.joined = true;
            continue;
        }
        // Større enhed efterfulgt af mindre, adskilt af mellemrum og evt. "og": "1 time og et kvarter", "2 min 30 sek",
        // "1 t. 15 min"
        if (gap != null && !prev.joined && prev.unit > d.unit && SUM_GAP.test(gap)) {
            prev.end = d.end;
            prev.minSeconds += d.minSeconds;
            prev.maxSeconds += d.maxSeconds;
            prev.unit = d.unit;
            continue;
        }
        merged.push({ ...d });
    }
    return merged
        .filter((d) => d.maxSeconds <= MAX_SECONDS)
        .map(({ start, end, minSeconds, maxSeconds }) => ({
            start, end, text: s.slice(start, end), seconds: minSeconds, minSeconds, maxSeconds,
            range: minSeconds !== maxSeconds,
        }));
}

/**
 * Teksten delt i stykker: [{text}, {text, duration}, ...], hvor duration er en tid fra findDurations.
 * Bruges på de almindelige tekststykker fra stepParts (de fede mængder røres ikke).
 */
export function splitDurations(text) {
    const s = typeof text === "string" ? text : "";
    const pieces = [];
    let cursor = 0;
    for (const d of findDurations(s)) {
        if (d.start > cursor) pieces.push({ text: s.slice(cursor, d.start) });
        pieces.push({ text: d.text, duration: d });
        cursor = d.end;
    }
    if (cursor < s.length) pieces.push({ text: s.slice(cursor) });
    return pieces;
}

/** Små ord, der ikke siger noget om, hvad timeren er til. */
const FILLER = new Set(["og", "i", "ca", "ca.", "cirka", "omkring", "så", "til", "på", "for", "yderligere", "mere",
    "alt", "endnu", "lige", "and", "about", "for", "then"]);

/** Tal og enheder fra de fede mængder ("400 g pasta" giver "pasta"). */
const AMOUNT_WORD = /^(?:[\d½¼¾][\d½¼¾.,/-]*|g|kg|dl|l|ml|cl|stk\.?|spsk\.?|tsk\.?|fed|dåse|dåser|pk\.?)$/i;

/**
 * Lidt sammenhæng til timerens navn, når et trin har flere tider: højst to ord lige før tiden i samme sætningsled
 * ("Steg løget 5-6 minutter, og kog saucen 2-3 min" giver "Steg løget" og "kog saucen"). Små ord som "og", "i" og
 * "ca." og tal og enheder fra mængderne tælles ikke med. "" når der intet er.
 */
export function contextBefore(textBefore) {
    const clause = String(textBefore ?? "").replace(/(^|\s)ca\.\s*/gi, "$1ca ") // "ca." slutter ikke et led
        .split(/[.,;:!?()]\s/).pop().replace(/[.,;:!?()]+$/, "");
    const words = clause.split(/\s+/).filter((w) => w && !AMOUNT_WORD.test(w));
    while (words.length && FILLER.has(words[words.length - 1].toLowerCase())) words.pop();
    const picked = words.slice(-2);
    while (picked.length && FILLER.has(picked[0].toLowerCase())) picked.shift();
    return picked.join(" ");
}

/** "35 min", "1 t 15 min", "30 sek", "1 t" til skærmlæseren og knappens beskrivelse. */
export function durationText(seconds) {
    const s = Math.max(0, Math.round(seconds));
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    const sec = s % 60;
    const out = [];
    if (h) out.push(`${h} ${h === 1 ? "time" : "timer"}`);
    if (m) out.push(`${m} ${m === 1 ? "minut" : "minutter"}`);
    if (sec || !out.length) out.push(`${sec} ${sec === 1 ? "sekund" : "sekunder"}`);
    return out.join(" og ");
}
