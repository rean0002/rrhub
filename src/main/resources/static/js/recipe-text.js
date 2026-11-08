/*
 * Opskriftsformularens rene logik (uden DOM), så den kan testes med `node --test` (src/test/js/recipe-text.test.mjs):
 * titelreglen "| 4 personer", tekstfelterne genskabt fra en gemt opskrift, forhåndsvisningens grupper og tekster,
 * forespørgslen til POST/PUT og serverens feltstier ("ingredients[3].name").
 */

export const MIN_SERVINGS = 1;
export const MAX_SERVINGS = 50;

const TITLE_SERVINGS = /^(.*?)\s*\|\s*(\d{1,3})\s*(?:personer|person|pers\.?|portioner|portion)?\s*$/iu;

/**
 * Titelreglen: "Linsedal | 4 personer" giver navnet "Linsedal" og 4 portioner. Uden "| N" (eller med et tal uden for
 * 1-50) er servings null, og navnet er hele teksten.
 */
export function splitTitle(title) {
    const text = (title ?? "").trim();
    const match = TITLE_SERVINGS.exec(text);
    if (match) {
        const name = match[1].replace(/[\s|]+$/u, "").trim(); // "Gryde || 4" giver "Gryde"
        const servings = Number.parseInt(match[2], 10);
        if (name && servings >= MIN_SERVINGS && servings <= MAX_SERVINGS) return { name, servings };
    }
    return { name: text, servings: null };
}

/** Samme navn uden hensyn til store og små bogstaver ("Hvidløg" og "hvidløg"). */
export function sameName(a, b) {
    return (a ?? "").trim().toLocaleLowerCase("da") === (b ?? "").trim().toLocaleLowerCase("da");
}

const nameKey = (name) => (name ?? "").trim().toLocaleLowerCase("da");

// ---------- Rediger: tekstfelterne genskabt fra en gemt opskrift ----------

const VAGUE = /^(lidt|en smule)\b/iu;

/**
 * Ingredienslinjen, som den blev skrevet. "100 g smør + lidt ekstra, til formen" gemmes som rawText "100 g smør"
 * med noten "lidt ekstra, til formen", så noten fra den første »lidt …«/»en smule …«-del og til enden sættes på
 * igen med "+", ellers forsvinder den ved næste tolkning.
 */
export function ingredientLine(ingredient) {
    const line = (ingredient.rawText ?? "").trim();
    const lower = line.toLocaleLowerCase("da");
    const parts = (ingredient.note ?? "").split(", ").map((part) => part.trim());
    const first = parts.findIndex((part) => VAGUE.test(part) && !lower.includes(part.toLocaleLowerCase("da")));
    return first < 0 ? line : `${line} + ${parts.slice(first).join(", ")}`;
}

/**
 * De tre tekstfelter og de andre felter for en gemt opskrift (GET /api/recipes/{id}):
 * grupper som "Navn:" med en tom linje imellem, nummererede trin (så de ikke sættes sammen) og noterne som tips.
 */
export function recipeToFields(recipe) {
    const ingredients = [...(recipe.ingredients ?? [])].sort((a, b) => a.position - b.position);
    const lines = [];
    let group = null;
    for (const ingredient of ingredients) {
        const g = ingredient.group ?? null;
        if (g !== null && g !== group) {
            if (lines.length) lines.push("");
            lines.push(`${g}:`);
        }
        // En linje uden gruppe efter en gruppe kan ikke skrives i tekstfeltet: den kommer med i gruppen over den.
        group = g ?? group;
        lines.push(ingredientLine(ingredient));
    }
    const steps = [...(recipe.steps ?? [])].sort((a, b) => a.position - b.position);
    return {
        title: recipe.name ?? "",
        servings: recipe.servings ?? null,
        sourceUrl: recipe.sourceUrl ?? "",
        ingredientsText: lines.join("\n"),
        stepsText: steps.map((s, i) => `${i + 1}. ${s.text}`).join("\n"),
        tipsText: recipe.notes ?? "",
    };
}

// ---------- Forhåndsvisningen ----------

/**
 * Sætter varer på ukendte ingredienser, der er koblet i denne formular ("Vælg vare" eller "Opret vare"), så
 * koblingen holder, selv om en ny tolkning sker, før serveren kender det nye navn.
 *
 * @param links Map fra navn (små bogstaver) til {itemId, itemName, isStaple}
 */
export function applyLinks(ingredients, links) {
    return ingredients.map((i) => {
        if (i.itemId != null) return i;
        const link = links.get(nameKey(i.name));
        return link ? { ...i, itemId: link.itemId, itemName: link.itemName, isStaple: !!link.isStaple } : i;
    });
}

/**
 * Fjerner koblingen fra linjer, hvis vare serveren afviser (fx slettet imens): alle linjer med samme vare som
 * linjerne i `indexes` bliver ukendte igen, og deres navne fjernes fra `links`, så en ny tolkning ikke kobler
 * dem igen. Returnerer de nye ingredienser; `links` ændres.
 */
export function unlinkItems(ingredients, links, indexes) {
    const itemIds = new Set(indexes.map((i) => ingredients[i]?.itemId).filter((id) => id != null));
    for (const [key, link] of links) {
        if (itemIds.has(link.itemId)) links.delete(key);
    }
    return ingredients.map((i) => (itemIds.has(i.itemId)
        ? { ...i, itemId: null, itemName: null, isStaple: false }
        : i));
}

/** Index på linjer, hvor serveren afviser varen ("ingredients[3].itemId"). */
export function itemErrorIndexes(fields) {
    return Object.keys(fields ?? {}).flatMap((path) => {
        const match = /^ingredients\[(\d+)\]\.itemId$/.exec(path);
        return match ? [Number(match[1])] : [];
    });
}

/**
 * Ingredienserne i grupper (i den rækkefølge, de først står) og inden for gruppen de dele, der kom fra samme
 * "+"-linje: [{group, entries: [{splitFrom, items: [{ingredient, index}]}]}]. index er placeringen i listen,
 * som serverens feltstier bruger.
 */
export function previewGroups(ingredients) {
    const groups = [];
    let current = null;
    ingredients.forEach((ingredient, index) => {
        const g = ingredient.group ?? null;
        if (!current || current.group !== g) {
            current = groups.find((x) => x.group === g) ?? null;
            if (!current) {
                current = { group: g, entries: [] };
                groups.push(current);
            }
        }
        const last = current.entries[current.entries.length - 1];
        const split = ingredient.splitFrom ?? null;
        if (split !== null && last && last.splitFrom === split) {
            last.items.push({ ingredient, index });
        } else {
            current.entries.push({ splitFrom: split, items: [{ ingredient, index }] });
        }
    });
    return groups;
}

/**
 * Den grå linje under navnet: note, omregning, "uden mængde", katalognavnet ("= Sojasauce") og basisvare,
 * adskilt af " · ". Tom for en ukendt vare uden note (den får sin egen advarsel).
 */
export function whyText(ingredient) {
    const parts = [];
    if (ingredient.note) parts.push(ingredient.note);
    if (ingredient.convertedFrom) parts.push(`omregnet fra ${ingredient.convertedFrom}`);
    if (ingredient.amount == null && ingredient.unitLabel == null) parts.push("uden mængde");
    if (ingredient.itemId != null && ingredient.itemName && !sameName(ingredient.itemName, ingredient.name)) {
        parts.push(`= ${ingredient.itemName}`);
    }
    if (ingredient.itemId != null && ingredient.isStaple) parts.push("basisvare, kommer ikke på listen");
    return parts.join(" · ");
}

/** Antal ukendte varer (uden itemId) blandt ingredienser med et navn. */
export function unknownCount(ingredients) {
    return ingredients.filter((i) => i.itemId == null && (i.name ?? "").trim()).length;
}

/** "20 ingredienser læst · 1 skal tjekkes" (eller uden den sidste del, når alt er kendt). */
export function countSummary(ingredients) {
    const n = ingredients.length;
    const read = n === 1 ? "1 ingrediens læst" : `${n} ingredienser læst`;
    const unknown = unknownCount(ingredients);
    return unknown ? `${read} · ${unknown} skal tjekkes` : read;
}

// ---------- Gem ----------

/** Tips fra feltet og tips, som parseren fandt i fremgangsmåden ("Tip: …"), hver på sin linje. Tom giver null. */
export function mergeNotes(tips, parsedNotes) {
    const text = [tips, parsedNotes].map((t) => (t ?? "").trim()).filter(Boolean).join("\n");
    return text || null;
}

/**
 * Forespørgslen til POST /api/recipes og PUT /api/recipes/{id} ud fra formularens felter og forhåndsvisningen.
 * Ingredienserne sendes præcis som forhåndsvisningen viser dem (med koblede varer og trin).
 */
export function buildRecipeRequest({ name, servings, sourceUrl, tips }, parsed) {
    return {
        name: (name ?? "").trim(),
        servings,
        sourceUrl: (sourceUrl ?? "").trim() || null,
        notes: mergeNotes(tips, parsed.notes),
        steps: parsed.steps.map((s) => ({ text: s.text })),
        ingredients: parsed.ingredients.map((i) => ({
            rawText: i.rawText,
            group: i.group ?? null,
            amountMin: i.amountMin ?? null,
            amount: i.amount ?? null,
            unit: i.unit ?? null,
            unitLabel: i.unitLabel ?? null,
            name: i.name,
            note: i.note ?? null,
            itemId: i.itemId ?? null,
            stepIndex: i.stepIndex ?? null,
        })),
    };
}

/** Index på ingredienser uden navn ("1 cup"): serveren afviser dem, så de vises ved linjen før der gemmes. */
export function namelessIndexes(ingredients) {
    return ingredients.flatMap((i, index) => ((i.name ?? "").trim() ? [] : [index]));
}

/** http(s)-link eller tomt felt. Samme regel som serveren (RecipeRequest.sourceUrl). */
export function validSourceUrl(text) {
    const url = (text ?? "").trim();
    return url === "" || /^https?:\/\/\S+$/i.test(url);
}

// ---------- Fejl fra serveren ----------

const FORM_FIELDS = {
    name: "name", servings: "servings", sourceUrl: "sourceUrl", notes: "tips",
    ingredientsText: "ingredients", ingredients: "ingredients",
    stepsText: "steps", steps: "steps",
};

/**
 * Fordeler serverens feltfejl ({"ingredients[3].name": "…"}) på formularen:
 * - ingredients: {index: [beskeder]} til linjerne i forhåndsvisningen
 * - steps: {index: [beskeder]} til trinene i forhåndsvisningen
 * - fields: {felt: besked} til felterne (name, servings, sourceUrl, tips, ingredients, steps)
 * - general: beskeder, der ikke kan placeres (fx "unit" uden linjenummer)
 */
export function mapFieldErrors(fields) {
    const result = { ingredients: {}, steps: {}, fields: {}, general: [] };
    for (const [path, message] of Object.entries(fields ?? {})) {
        const match = /^(ingredients|steps)\[(\d+)\]\.\w+$/.exec(path);
        if (match) {
            const bucket = result[match[1]];
            const index = Number(match[2]);
            (bucket[index] ??= []).push(message);
            continue;
        }
        const field = FORM_FIELDS[path];
        if (field && !result.fields[field]) result.fields[field] = message;
        else result.general.push(message);
    }
    return result;
}
