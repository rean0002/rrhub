/*
 * Trinene på en opskrift og kogetilstanden (trin 6f): ren logik uden DOM, så den kan testes med `node --test`
 * (src/test/js/recipe-steps.test.mjs). Bruges af opskriften (opskrift.js) og kogetilstanden (cook-mode.js), så
 * de fede mængder og ingredienserne pr. trin er bygget ens begge steder.
 *
 * Del-opskrifter (trin 6i, withComponents): opskriften og kogetilstanden bruger samme flade trinliste, hvor
 * del-opskriftens trin er sat ind efter det første af rettens trin, som linjen "1 portion guacamole" er koblet til.
 *
 * Samme ingrediens ved flere trin ("skær løget", "kom løget i gryden"): mængden står kun ved det første trin. Ved de
 * senere trin står kun navnet, og ordet i teksten er fedt uden mængde, så det ikke ligner den dobbelte mængde
 * (step.repeatIds fra withComponents, stepAmountFor).
 *
 * Kogetilstanden har fire visninger: start ("Find frem"), ét trin ad gangen, tips og "Velbekomme".
 * En plads skrives som {view: "start" | "step" | "tips" | "done", n} (n kun for "step", 1..antal trin).
 */

import { formatAmount, formatNumber } from "./amount.js";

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
 * En ingrediens med mængde, der allerede er brugt i et tidligere trin (step.repeatIds), står fed som skrevet
 * ("løget") uden mængde. Returnerer også id'erne på de nævnte ingredienser.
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
        if (!amount) continue; // uden mængde ("salt") står ordet som almindelig tekst, også ved senere trin
        const repeat = step?.repeatIds?.has(m.ingredientId) ?? false;
        if (m.start > cursor) parts.push({ text: text.slice(cursor, m.start) });
        if (repeat) {
            parts.push({ text: text.slice(m.start, m.end), strong: true });
        } else {
            const name = ingredient.name || text.slice(m.start, m.end);
            parts.push({ text: bind ? bindAmount(amount, name) : `${amount} ${name}`, strong: true });
        }
        cursor = m.end;
    }
    if (cursor < text.length) parts.push({ text: text.slice(cursor) });
    return { parts, mentioned };
}

// ---------- Del-opskrifter (trin 6i) ----------

/** Det første trin i `stepIndexes` (GET /api/recipes/{id}) inden for 0..count-1, eller null. */
export function firstStep(stepIndexes, count) {
    const valid = (Array.isArray(stepIndexes) ? stepIndexes : []).filter((s) => Number.isInteger(s) && s >= 0 && s < count);
    return valid.length ? Math.min(...valid) : null;
}

/**
 * Sætter repeatIds på hvert trin: id'erne på trinnets ingredienser (steps[].ingredientIds), som allerede er koblet
 * til et tidligere trin i samme opskrift. Trinene skal stå i rækkefølge. Ændrer ikke de givne trin.
 */
function markRepeats(steps) {
    const seen = new Set();
    return steps.map((step) => {
        const ids = step.ingredientIds ?? [];
        const repeatIds = new Set(ids.filter((id) => seen.has(id)));
        for (const id of ids) seen.add(id);
        return { ...step, repeatIds };
    });
}

/** Mængden ved trinnet: tom for en ingrediens, der allerede er brugt i et tidligere trin (kun navnet vises). */
export function stepAmountFor(step, amountFor) {
    return (ingredient) => (step?.repeatIds?.has(ingredient.id) ? "" : amountFor(ingredient));
}

/**
 * Retten med sine del-opskrifter (GET /api/recipes/{id}, `components`) som én flad trinliste, så opskriften og
 * kogetilstanden viser det samme:
 * - steps: [{position, text, mentions, ingredientIds, repeatIds, component, ingredients, ingredientsById}].
 *   repeatIds er de af trinnets ingredienser, der også står ved et tidligere trin i samme opskrift (kun navnet vises
 *   dér). Del-opskriftens trin står lige efter det første af rettens trin, som linjen "1 portion guacamole" er koblet
 *   til (stepIndexes), ellers før trin 1. To
 *   del-opskrifter på samme trin står i rækkefølgen fra `components`. component er {id, name} på de indsatte trin,
 *   ellers null. ingredients og ingredientsById er trinnets egen opskrifts ingredienser, så et id fra retten og et
 *   fra del-opskriften aldrig blandes sammen.
 * - ingredients: rettens egne ingredienser uden del-opskriftslinjerne (gruppen er linjen).
 * - components: [{id, name, servings, times, stepIndex, ingredients}]. stepIndex er det første af rettens trin, linjen
 *   er koblet til, eller null. times er antal gange fra linjen ("½ portion"
 *   = 0,5), og del-opskriftens ingredienser får componentTimes = times (se viewAmount).
 * - ingredientsById: rettens egne ingredienser og del-opskrifternes (rettens vinder, hvis et id skulle gå igen).
 */
export function withComponents(recipe) {
    const lines = recipe?.ingredients ?? [];
    const own = lines.filter((i) => i.componentRecipeId == null);
    const ownById = new Map(own.map((i) => [i.id, i]));
    const ownSteps = markRepeats(sortedSteps(recipe?.steps));

    const components = (recipe?.components ?? []).map((c) => {
        const line = lines.find((i) => i.componentRecipeId === c.recipeId);
        const times = line?.amount != null && Number(line.amount) > 0 ? Number(line.amount) : 1;
        const ingredients = (c.ingredients ?? []).map((i) => ({ ...i, componentId: c.recipeId, componentTimes: times }));
        return {
            id: c.recipeId,
            name: c.name,
            servings: c.servings,
            times,
            stepIndex: firstStep(line?.stepIndexes, ownSteps.length),
            ingredients,
            byId: new Map(ingredients.map((i) => [i.id, i])),
            steps: markRepeats(sortedSteps(c.steps)),
        };
    });

    const stepsOf = (c) => c.steps.map((step) => ({
        ...step,
        component: { id: c.id, name: c.name },
        ingredients: c.ingredients,
        ingredientsById: c.byId,
    }));
    const steps = [];
    for (const c of components) if (c.stepIndex == null) steps.push(...stepsOf(c));
    ownSteps.forEach((step, index) => {
        steps.push({ ...step, component: null, ingredients: own, ingredientsById: ownById });
        for (const c of components) if (c.stepIndex === index) steps.push(...stepsOf(c));
    });

    const ingredientsById = new Map(ownById);
    for (const c of components) {
        for (const i of c.ingredients) if (!ingredientsById.has(i.id)) ingredientsById.set(i.id, i);
    }
    return {
        steps,
        ingredients: own,
        components: components.map(({ id, name, servings, times, stepIndex, ingredients }) => (
            { id, name, servings, times, stepIndex, ingredients })),
        ingredientsById,
    };
}

/**
 * Mængden for en ingrediens på opskriften: rettens egne skaleres med personer / servings, del-opskriftens med
 * gange × personer / rettens servings (README trin 6h). Del-opskriftens egne portioner bruges ikke.
 */
export function viewAmount(ingredient, servings, persons) {
    return formatAmount(ingredient, servings, persons * (ingredient?.componentTimes ?? 1));
}

/** Del-opskriftens faktor: hvor mange gange hele opskriften laves (gange × personer / rettens servings). */
export function componentFactor(times, servings, persons) {
    if (!servings || !persons) return times;
    return (times * persons) / servings;
}

/** "1 portion", "½ portion", "2 portioner": antallet fra linjen, uskaleret. */
export function portionText(times) {
    return `${formatNumber(times, null)} ${times > 1 ? "portioner" : "portion"}`;
}

/**
 * Faktoren i ord: 1 → "hele opskriften", 2 → "opskriften 2 gange", 1,5 → "opskriften 1½ gang",
 * 0,5 → "halvdelen af opskriften", ¼ og ¾ som brøk i ord, ellers "opskriften {x} gange" med samme brøkregler som
 * mængderne.
 */
export function factorText(factor) {
    const x = formatNumber(factor, null);
    if (x === "1") return "hele opskriften";
    if (x === "½") return "halvdelen af opskriften";
    if (x === "¼") return "en fjerdedel af opskriften";
    if (x === "¾") return "tre fjerdedele af opskriften";
    return `opskriften ${x} ${x === "1½" ? "gang" : "gange"}`;
}

/** "1 portion · hele opskriften" under del-opskriftens navn. */
export function componentMeta(component, servings, persons) {
    return `${portionText(component.times)} · ${factorText(componentFactor(component.times, servings, persons))}`;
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
