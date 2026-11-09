/*
 * Trinene på en opskrift og kogetilstanden (trin 6f): ren logik uden DOM, så den kan testes med `node --test`
 * (src/test/js/recipe-steps.test.mjs). Bruges af opskriften (opskrift.js) og kogetilstanden (cook-mode.js), så
 * de fede mængder og ingredienserne pr. trin er bygget ens begge steder.
 *
 * Kogetilstanden har fire visninger: start ("Find frem"), ét trin ad gangen, tips og "Velbekomme".
 * En plads skrives som {view: "start" | "step" | "tips" | "done", n} (n kun for "step", 1..antal trin).
 */

export const NBSP = " ";

/** Trinene efter position (serveren sender dem sorteret, men vi stoler ikke på rækkefølgen). */
export function sortedSteps(steps) {
    return [...(steps ?? [])].sort((a, b) => a.position - b.position);
}

/** Grupperne i den rækkefølge, de først optræder. En ingrediens uden gruppe har nøglen "". */
export function groupsOf(ingredients) {
    const groups = new Map();
    for (const i of ingredients ?? []) {
        const key = i.group ?? "";
        if (!groups.has(key)) groups.set(key, []);
        groups.get(key).push(i);
    }
    return groups;
}

/**
 * "400 g" + "hakket oksekød" med hårde mellemrum mellem tal, enhed og første ord i navnet ("400 g hakket"),
 * så linjen ikke brydes midt i en mængde. Resten af navnet må brydes.
 */
export function bindAmount(amount, name) {
    return amount.replace(/ /g, NBSP) + NBSP + name;
}

/**
 * Trinteksten delt i stykker: [{text}, {text, strong: true}, ...]. De nævnte ord (steps[].mentions, UTF-16-index
 * ligesom JavaScripts strenge) erstattes af den skalerede mængde + ingrediensens navn fra listen
 * ("800 g hakket oksekød", ikke "800 g oksekødet"). En ingrediens uden mængde ("salt") bliver stående som tekst.
 * Ugyldige eller overlappende mentions springes over. `amountFor(ingredient)` giver mængden som tekst ("" = ingen).
 * Med `bind: true` (kogetilstanden) bindes mængden med hårde mellemrum (se bindAmount).
 * Returnerer også id'erne på de nævnte ingredienser.
 */
export function stepParts(step, ingredientsById, amountFor, { bind = false } = {}) {
    const text = step?.text ?? "";
    const parts = [];
    const mentioned = new Set();
    let cursor = 0;
    const mentions = [...(step?.mentions ?? [])].sort((a, b) => a.start - b.start);
    for (const m of mentions) {
        const ingredient = ingredientsById.get(m.ingredientId);
        if (!ingredient || m.start < cursor || m.end <= m.start || m.end > text.length) continue;
        mentioned.add(m.ingredientId);
        const amount = amountFor(ingredient);
        if (!amount) continue;
        if (m.start > cursor) parts.push({ text: text.slice(cursor, m.start) });
        const name = ingredient.name || text.slice(m.start, m.end);
        parts.push({ text: bind ? bindAmount(amount, name) : `${amount} ${name}`, strong: true });
        cursor = m.end;
    }
    if (cursor < text.length) parts.push({ text: text.slice(cursor) });
    return { parts, mentioned };
}

/** Teksten fra stykkerne samlet (til længden og til skærmlæserens annoncering). */
export const partsText = (parts) => parts.map((p) => p.text).join("");

/**
 * Ingredienserne, der er koblet til trinnet (steps[].ingredientIds), i ingredienslistens rækkefølge.
 * `exclude` er id'er, der ikke skal med (på opskriften: dem, teksten allerede nævner).
 */
export function linkedIngredients(step, ingredients, exclude = new Set()) {
    const ids = new Set(step?.ingredientIds ?? []);
    return (ingredients ?? []).filter((i) => ids.has(i.id) && !exclude.has(i.id));
}

/** Trintekstens størrelse i kogetilstanden efter antal tegn (efter skalering): ≤ 110 "short", > 220 "long". */
export function stepTextSize(length) {
    if (length <= 110) return "short";
    if (length > 220) return "long";
    return "";
}

/** Tips delt i afsnit: hver linje i notes for sig, uden tomme linjer. */
export function tipLines(notes) {
    return (notes ?? "").split("\n").map((l) => l.trim()).filter(Boolean);
}

export const hasTips = (notes) => tipLines(notes).length > 0;

// ---------- Navigation i kogetilstanden ----------

/** Næste plads: trin for trin, så tips (hvis der er nogen), så "Velbekomme". Fra "Velbekomme" er der intet næste (null). */
export function nextPos(pos, total, tips) {
    if (total < 1) return null;
    switch (pos.view) {
        case "start": return { view: "step", n: 1 };
        case "step": return pos.n < total ? { view: "step", n: pos.n + 1 } : (tips ? { view: "tips" } : { view: "done" });
        case "tips": return { view: "done" };
        default: return null;
    }
}

/** Forrige plads: fra trin 1 til start, fra tips til sidste trin. Fra start er der intet forrige (null = ud af kogetilstanden). */
export function prevPos(pos, total, tips) {
    if (total < 1) return null;
    switch (pos.view) {
        case "step": return pos.n > 1 ? { view: "step", n: pos.n - 1 } : { view: "start" };
        case "tips": return { view: "step", n: total };
        case "done": return tips ? { view: "tips" } : { view: "step", n: total };
        default: return null;
    }
}

/** Pladsens nummer i rækken start, trin 1..N, tips, slut (til retningen på skiftet). */
export function order(pos, total) {
    switch (pos.view) {
        case "start": return 0;
        case "step": return pos.n;
        case "tips": return total + 1;
        default: return total + 2;
    }
}

/** Retningen på et skift: det nye glider ind fra højre, når man går frem, og fra venstre, når man går tilbage. */
export function direction(from, to, total) {
    if (!from) return null;
    const a = order(from, total);
    const b = order(to, total);
    if (b > a) return "from-right";
    if (b < a) return "from-left";
    return null;
}

/**
 * Teksterne på Tilbage og Næste. Tilbage hedder "Oversigt" på trin 1. Næste hedder "Til tips" på sidste trin,
 * når der er tips, ellers "Færdig" (uden pil). På tips hedder den "Færdig".
 */
export function navLabels(pos, total, tips) {
    if (pos.view === "tips") return { back: "Tilbage", next: "Færdig", nextArrow: false };
    const back = pos.n === 1 ? "Oversigt" : "Tilbage";
    if (pos.n < total) return { back, next: "Næste", nextArrow: true };
    return tips ? { back, next: "Til tips", nextArrow: true } : { back, next: "Færdig", nextArrow: false };
}

// ---------- Adressen: #koge, #koge-trin-3, #koge-tips, #koge-velbekomme ----------

export function hashFor(pos) {
    switch (pos.view) {
        case "start": return "#koge";
        case "step": return `#koge-trin-${pos.n}`;
        case "tips": return "#koge-tips";
        default: return "#koge-velbekomme";
    }
}

/**
 * Pladsen ud fra adressens hash, eller null, når det ikke er kogetilstand (eller opskriften ikke har trin).
 * Et trinnummer uden for 1..N rettes til nærmeste trin. "#koge-tips" uden tips giver "Velbekomme".
 */
export function parseHash(hash, total, tips) {
    if (total < 1 || typeof hash !== "string") return null;
    if (hash === "#koge") return { view: "start" };
    if (hash === "#koge-tips") return tips ? { view: "tips" } : { view: "done" };
    if (hash === "#koge-velbekomme") return { view: "done" };
    const m = /^#koge-trin-(\d{1,6})$/.exec(hash);
    if (m) return { view: "step", n: Math.min(Math.max(Number(m[1]), 1), total) };
    return null;
}

export const samePos = (a, b) => Boolean(a && b) && a.view === b.view && (a.view !== "step" || a.n === b.n);

// ---------- Swipe og skærmlæser ----------

export const SWIPE_MIN = 60;

/**
 * Et vandret træk på mindst 60 px, der er tydeligt mere vandret end lodret (|dx| > 1,5 × |dy|), så lodret scroll
 * aldrig skifter trin. Mod venstre = "next", mod højre = "back", ellers null.
 */
export function swipeAction(dx, dy) {
    if (Math.abs(dx) < SWIPE_MIN || Math.abs(dx) <= Math.abs(dy) * 1.5) return null;
    return dx < 0 ? "next" : "back";
}

/** Det, skærmlæseren siger ved et skift: "Trin 3 af 5. {trintekst}", "Tips. {tips}" eller "Velbekomme.". */
export function announcement(pos, total, stepText, notes) {
    switch (pos.view) {
        case "step": return `Trin ${pos.n} af ${total}. ${stepText}`.trim();
        case "tips": return `Tips. ${tipLines(notes).join(" ")}`.trim();
        case "done": return "Velbekomme.";
        default: return "";
    }
}
