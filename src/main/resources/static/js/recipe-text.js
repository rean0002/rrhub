/*
 * Opskriftsformularens rene logik (uden DOM), så den kan testes med `node --test` (src/test/js/recipe-text.test.mjs):
 * titelreglen "| 4 personer", tekstfelterne genskabt fra en gemt opskrift, forhåndsvisningens grupper og tekster,
 * trinkoblinger rettet i hånden, forespørgslen til POST/PUT, serverens feltstier ("ingredients[3].name") og
 * "Indsæt hele teksten" (POST /api/recipes/split).
 *
 * Del-opskrifter (trin 6i): en linje som "1 portion guacamole", hvis navn er en af husstandens opskrifter, har
 * componentRecipeId og componentRecipeName fra parseren. Den er hverken en vare eller ukendt, og formularens
 * varekoblinger rører den ikke.
 */
import { formatNumber } from "./amount.js";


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
    if (ingredient.componentRecipeId != null) return componentLine(ingredient);
    const line = (ingredient.rawText ?? "").trim();
    const lower = line.toLocaleLowerCase("da");
    const parts = (ingredient.note ?? "").split(", ").map((part) => part.trim());
    const first = parts.findIndex((part) => VAGUE.test(part) && !lower.includes(part.toLocaleLowerCase("da")));
    return first < 0 ? line : `${line} + ${parts.slice(first).join(", ")}`;
}

/** En del-opskrift ved del-opskriftens navn nu ("1 portion Guacamole"), så linjen findes igen, også efter omdøbning. */
function componentLine(ingredient) {
    const name = ingredient.componentRecipeName ?? ingredient.name ?? "";
    const note = ingredient.note ? `, ${ingredient.note}` : "";
    return `${portionAmount(ingredient.amount)} ${name}${note}`;
}

/** "1 portion", "½ portion", "2 portioner" for en del-opskrifts antal gange (uden antal: 1). */
export function portionAmount(amount) {
    const times = amount != null ? Number(amount) : 1;
    return `${formatNumber(times, null)} ${times > 1 ? "portioner" : "portion"}`;
}

/** Om linjen er en del-opskrift ("1 portion guacamole"). */
export const isComponent = (ingredient) => ingredient?.componentRecipeId != null;

/** Ejefald til noten under trinnet: "Guacamoles", "Tacos'" (efter s, x og z kun apostrof). */
export function possessive(name) {
    const n = (name ?? "").trim();
    return /[sxz]$/iu.test(n) ? `${n}'` : `${n}s`;
}

/** "Guacamoles trin kommer lige efter dette trin." under trinnet, del-opskriften er koblet til. */
export const componentStepNote = (name) => `${possessive(name)} trin kommer lige efter dette trin.`;

/** "Ingen opskrift hedder »pikantsauce«. …": en "portion"-linje uden en opskrift med navnet. */
export function isUnmatchedPortion(ingredient) {
    return ingredient.componentRecipeId == null && ingredient.itemId == null
        && (ingredient.unitLabel ?? "").toLocaleLowerCase("da") === "portion" && !!(ingredient.name ?? "").trim();
}

export const unmatchedPortionText = (name) =>
    `Ingen opskrift hedder »${name}«. Ret navnet, så det står som på opskriften, eller vælg en vare.`;

export const SELF_COMPONENT_TEXT = "En ret kan ikke bruge sig selv. Fjern linjen.";

/** Samme tekst som serveren (RecipeRequestValidator), allerede i tolkningen. */
export const INTERVAL_COMPONENT_TEXT = "En del-opskrift kan ikke have et interval. Skriv fx »1 portion«.";

/** Om linjen er en del-opskrift med et interval ("1-2 portioner guacamole"), som afvises ved gem. */
export const isIntervalComponent = (ingredient) => isComponent(ingredient) && ingredient.amountMin != null;

/** Om linjen bruger retten selv som del-opskrift (`recipeId` er opskriften, der rettes; null for en ny). */
export const isSelfComponent = (ingredient, recipeId) =>
    recipeId != null && ingredient.componentRecipeId != null && ingredient.componentRecipeId === recipeId;

// ---------- "Vælg selv"-grupper (trin 7d) ----------

/** Mærket i en gruppeoverskrift, der gør gruppen til "vælg selv": "Fyld (vælg):". Samme regel som IngredientParser. */
export const CHOOSE_MARK = "(vælg)";

/**
 * Hjælpeteksten under en "vælg selv"-gruppe i forhåndsvisningen. Indtil dagens valg (trin 7e) kommer hele gruppen på
 * indkøbslisten; trin 7e ændrer anden sætning til "Kun det valgte kommer på indkøbslisten."
 */
export const chooseHelp = (group) =>
    `I vælger fra »${group}« for hver dag på ugeplanen. Indtil videre kommer hele gruppen på indkøbslisten.`;

/** Beskeden, når kontakten ikke kan finde gruppens overskrift i tekstfeltet. */
export const CHOOSE_NOT_FOUND = "Skriv »(vælg)« i overskriften.";

/** Overskriften for en gruppe, som den skrives i tekstfeltet: "Fyld:" eller "Fyld (vælg):". */
export function groupHeading(group, choosable) {
    return choosable ? `${group} ${CHOOSE_MARK}:` : `${group}:`;
}

// Samme regler som IngredientParser (normalizeSpaces, stripBullets, stripTightBullet, isHeader, trimPunctuation og
// withoutChooseMark), så kontakten finder præcis de overskrifter, parseren har lavet grupper af.
const FRACTION_CHARS = "½¼¾⅓⅔⅛";
const LEAD_PUNCTUATION = " :;,.-–—";
const TRAIL_PUNCTUATION = " :;,.";

function normalizeSpaces(raw) {
    return raw.replace(/[\u200B\uFEFF]/gu, "").replace(/\s+/gu, " ").trim();
}

function stripBullets(line) {
    let s = line;
    while (s) {
        const cp = s.codePointAt(0);
        const ch = String.fromCodePoint(cp);
        const symbol = /\p{So}/u.test(ch) || (/\p{Sk}/u.test(ch) && cp > 0x7f)
            || cp === 0xfe0f || cp === 0x200d || cp === 0x20e3;
        if (symbol || "•·‣".includes(s[0])) s = s.slice(ch.length).trimStart();
        else if ("-–*".includes(s[0]) && s[1] === " ") s = s.slice(1).trimStart();
        else break;
    }
    return s;
}

function stripTightBullet(line) {
    if (line.length > 1 && "-–*".includes(line[0])
        && (/[\p{L}\p{Nd}]/u.test(line[1]) || FRACTION_CHARS.includes(line[1]))) return line.slice(1);
    return line;
}

function trimPunctuation(text) {
    let start = 0;
    let end = text.length;
    while (start < end && LEAD_PUNCTUATION.includes(text[start])) start++;
    while (end > start && TRAIL_PUNCTUATION.includes(text[end - 1])) end--;
    return text.slice(start, end);
}

/**
 * En linje som gruppeoverskrift (regel 1: ikke et tal først, ikke "+" først og kolon til sidst): {name, chosen}, hvor
 * name er gruppens navn, som parseren giver det (uden "(vælg)"), og chosen, om mærket stod der. Ellers null, også når
 * navnet er tomt (overskriften ignoreres af parseren).
 */
export function headingParts(line) {
    const text = stripTightBullet(stripBullets(normalizeSpaces(line ?? "")));
    if (!text.endsWith(":") || text[0] === "+" || /^[0-9]/u.test(text) || FRACTION_CHARS.includes(text[0])) return null;
    let name = trimPunctuation(text.slice(0, -1));
    const chosen = name.toLowerCase().endsWith(CHOOSE_MARK);
    if (chosen) name = trimPunctuation(name.slice(0, name.length - CHOOSE_MARK.length));
    return name ? { name, chosen } : null;
}

/** Linjen med "(vælg)" sat på eller fjernet til sidst; alt foran navnet (punkttegn, emoji …) bliver stående. */
function withMark(line, on) {
    let head = line.replace(/\s+$/u, "").slice(0, -1); // uden kolonet
    head = head.replace(/[ :;,.]+$/u, "");
    if (head.toLowerCase().endsWith(CHOOSE_MARK)) head = head.slice(0, -CHOOSE_MARK.length).replace(/[ :;,.]+$/u, "");
    return on ? `${head} ${CHOOSE_MARK}:` : `${head}:`;
}

/**
 * Ingrediensfeltet med gruppen `group` som "vælg selv" (on) eller ikke: "(vælg)" skrives ind i eller ud af hver
 * overskrift, som parseren læser som gruppen. Resten af teksten røres ikke, så teksten er stadig sandheden. Teksten er
 * uændret, hvis ingen overskrift passer (formularen sætter så kontakten tilbage).
 */
export function setChooseMark(text, group, on) {
    return (text ?? "").split("\n").map((line) => {
        const parts = headingParts(line);
        if (!parts || parts.name !== group || parts.chosen === Boolean(on)) return line;
        return withMark(line, on);
    }).join("\n");
}

/**
 * Om gruppen i forhåndsvisningen får kontakten "Vælg selv": en gruppe med navn og mindst to linjer, eller en gruppe,
 * der allerede er "vælg selv" (så den kan slås fra igen).
 */
export function showsChooseSwitch({ group, entries, choosable }) {
    if (!group) return false;
    const lines = entries.reduce((n, e) => n + e.items.length, 0);
    return choosable || lines >= 2;
}

/**
 * De tre tekstfelter og de andre felter for en gemt opskrift (GET /api/recipes/{id}):
 * grupper som "Navn:" (en "vælg selv"-gruppe som "Navn (vælg):") med en tom linje imellem, nummererede trin (så de ikke sættes sammen) og noterne som tips.
 */
export function recipeToFields(recipe) {
    const ingredients = [...(recipe.ingredients ?? [])].sort((a, b) => a.position - b.position);
    const lines = [];
    let group = null;
    for (const ingredient of ingredients) {
        const g = ingredient.group ?? null;
        if (g !== null && g !== group) {
            if (lines.length) lines.push("");
            lines.push(groupHeading(g, ingredient.choosable === true));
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

// Koblinger rettet i formularen: Map fra navn (små bogstaver) til
//   {itemId, itemName, isStaple, aliasId?, alias?}  (koblet til en vare; aliasId, når navnet er gemt som alias)
//   {itemId: null}                                   ("Ikke en vare i kataloget")
// En kobling vinder over parserens, så den holder ved en ny tolkning, før serveren kender et nyt alias, og når
// en gemt opskrift åbnes igen (savedLinks). parserItem husker parserens eget match, så en fjernet kobling kan
// sættes på igen med ét tryk ("Kobl til …").

const matchOf = (i) => ({
    itemId: i.itemId, itemName: i.itemName ?? null, isStaple: !!i.isStaple,
    matchedAliasId: i.matchedAliasId ?? null, matchedAlias: i.matchedAlias ?? null,
});

/**
 * Lægger formularens koblinger oven på parserens. Linjer uden kobling i `links` er uændrede. Kan køres flere
 * gange på samme liste: parserens match står i parserItem fra første gang.
 *
 * @param links Map fra navn (små bogstaver) til en kobling (se ovenfor)
 */
export function applyLinks(ingredients, links) {
    return ingredients.map((i) => {
        if (isComponent(i)) return i; // en del-opskrift vinder over en vare med samme navn (som i parseren)
        const link = links.get(nameKey(i.name));
        if (!link || i.itemId === (link.itemId ?? null)) return i; // ingen rettelse, eller parseren er enig
        const parserItem = i.parserItem !== undefined ? i.parserItem : (i.itemId != null ? matchOf(i) : null);
        if (link.itemId == null) {
            return {
                ...i, itemId: null, itemName: null, isStaple: false, matchedAliasId: null, matchedAlias: null,
                parserItem,
            };
        }
        const sameAsParser = parserItem?.itemId === link.itemId;
        return {
            ...i, itemId: link.itemId, itemName: link.itemName, isStaple: !!link.isStaple,
            matchedAliasId: sameAsParser ? parserItem.matchedAliasId : (link.aliasId ?? null),
            matchedAlias: sameAsParser ? parserItem.matchedAlias : (link.alias ?? null),
            parserItem,
        };
    });
}

/**
 * Koblingerne i en gemt opskrift (GET /api/recipes/{id}), som de var, da den blev gemt: koblede linjer og linjer
 * uden vare. Gemte koblinger vinder ved genåbning, også over parseren, så en fjernet eller skiftet kobling holder.
 */
export function savedLinks(recipe) {
    const links = new Map();
    for (const i of recipe.ingredients ?? []) {
        if (!(i.name ?? "").trim() || isComponent(i)) continue; // en del-opskrift er ikke en (manglende) vare
        links.set(nameKey(i.name), i.itemId != null
            ? { itemId: i.itemId, itemName: i.itemName ?? null, isStaple: !!i.isStaple }
            : { itemId: null });
    }
    return links;
}

/** Koblingen til `item` ({id, name, isStaple}), evt. med aliasset ({id, alias}) fra POST /api/items/{id}/aliases. */
export function linkTo(item, alias = null) {
    return {
        itemId: item.id, itemName: item.name, isStaple: !!item.isStaple,
        aliasId: alias?.id ?? null, alias: alias?.alias ?? null,
    };
}

/** Aliasset, en koblet linje er fundet via ({id, alias, itemId}), eller null ved varens eget navn. */
export function linkAlias(ingredient) {
    if (ingredient.itemId == null || ingredient.matchedAliasId == null) return null;
    return { id: ingredient.matchedAliasId, alias: ingredient.matchedAlias ?? ingredient.name, itemId: ingredient.itemId };
}

/** Parserens vare for en linje, hvis kobling er fjernet i formularen ("Kobl til …"), ellers null. */
export function suggestedItem(ingredient) {
    return ingredient.itemId == null && ingredient.parserItem?.itemId != null ? ingredient.parserItem : null;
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
    return ingredients.map((i) => (itemIds.has(i.itemId) || itemIds.has(i.parserItem?.itemId)
        ? { ...i, itemId: null, itemName: null, isStaple: false, matchedAliasId: null, matchedAlias: null, parserItem: null }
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
 * "+"-linje: [{group, choosable, entries: [{splitFrom, items: [{ingredient, index}]}]}]. index er placeringen i
 * listen, som serverens feltstier bruger. choosable: gruppen er "vælg selv" (trin 7d).
 */
export function previewGroups(ingredients) {
    const groups = [];
    let current = null;
    ingredients.forEach((ingredient, index) => {
        const g = ingredient.group ?? null;
        if (!current || current.group !== g) {
            current = groups.find((x) => x.group === g) ?? null;
            if (!current) {
                current = { group: g, entries: [], choosable: false };
                groups.push(current);
            }
        }
        if (g !== null && ingredient.choosable === true) current.choosable = true;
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

/**
 * Antal linjer, der skal tjekkes: ukendte varer (uden itemId) blandt ingredienser med et navn. En del-opskrift tæller
 * ikke, undtagen hvis den er retten selv (`recipeId`, opskriften der rettes).
 */
export function unknownCount(ingredients, recipeId = null) {
    return ingredients.filter((i) => (isComponent(i)
        ? isSelfComponent(i, recipeId) || isIntervalComponent(i)
        : i.itemId == null && (i.name ?? "").trim())).length;
}

/** "20 ingredienser læst · 1 skal tjekkes" (eller uden den sidste del, når alt er kendt). */
export function countSummary(ingredients, recipeId = null) {
    const n = ingredients.length;
    const read = n === 1 ? "1 ingrediens læst" : `${n} ingredienser læst`;
    const unknown = unknownCount(ingredients, recipeId);
    return unknown ? `${read} · ${unknown} skal tjekkes` : read;
}

// ---------- Trinkoblinger rettet i hånden (trin 6c) ----------
//
// En rettelse gemmes som en "override" i et Map, så den overlever en ny tolkning, når der rettes i anden tekst:
//   nøgle: ingrediensens gruppe + linje (rawText) + hvilken af ens linjer det er (ingredientKeys)
//   værdi: {to: trinnøgle} (ingrediensen hører til det trin) eller {to: null, from: trinnøgle} (ikke på det trin)
// Trinnøglen er trinnets tekst + hvilket af ens trin det er (stepKeys). Ændres linjen eller trinnets tekst,
// passer nøglen ikke længere: rettelsen droppes, og parserens kobling gælder igen.

const SEP = "\u0001";

/**
 * Nummeret blandt ens tekster gør ens linjer/trin til forskellige nøgler. Kendt grænse: indsættes en ens linje
 * eller et ens trin over, eller slettes det første af to ens, skifter nummeret, og rettelsen kan ramme den anden.
 */
function nthKeys(texts) {
    const seen = new Map();
    return texts.map((text) => {
        const n = seen.get(text) ?? 0;
        seen.set(text, n + 1);
        return `${n}${SEP}${text}`;
    });
}

/**
 * En nøgle pr. ingrediens: gruppe, linje og nummer blandt ens linjer i samme gruppe. En del-opskrift har nøglen
 * gruppe + del-opskriftens id i stedet for linjen, så trinkoblingen holder, når antallet rettes ("1 portion" →
 * "2 portioner"), eller når linjen skrives med det nye navn efter en omdøbning.
 */
export function ingredientKeys(ingredients) {
    return nthKeys(ingredients.map((i) => `${(i.group ?? "").trim()}${SEP}${isComponent(i)
        ? `${SEP}del-opskrift ${i.componentRecipeId}` : (i.rawText ?? "").trim()}`));
}

/** En nøgle pr. linje, som den står (gruppe, tekst og nummer blandt ens linjer), uanset del-opskrift. */
function lineKeys(ingredients) {
    return nthKeys(ingredients.map((i) => `${(i.group ?? "").trim()}${SEP}${(i.rawText ?? "").trim()}`));
}

/** Samme gruppe og linje, som recipeToFields skriver (en linje uden gruppe efter en gruppe hører til gruppen over). */
function asWrittenGroups(savedIngredients) {
    let group = null;
    return savedIngredients.map((i) => {
        group = i.group ?? group;
        return isComponent(i) ? { ...i, group, rawText: componentLine(i) } : { ...i, group };
    });
}

/**
 * De gemte del-opskrifter pr. linje, som recipeToFields skriver dem ("1 portion Guacamole"): Map fra linjens nøgle til
 * {componentRecipeId, componentRecipeName}. Den gemte opskrift er sandheden for en uændret linje, så en del-opskrift
 * aldrig forsvinder stille ved gem, hvis parseren ikke længere finder den (fx efter en omdøbning til et navn, den ikke
 * kan læse). Ændres linjen, passer nøglen ikke, og parserens tolkning gælder.
 */
export function savedComponents(recipe) {
    const saved = [...(recipe.ingredients ?? [])].sort((a, b) => a.position - b.position);
    const written = asWrittenGroups(saved);
    const result = new Map();
    lineKeys(written).forEach((key, i) => {
        if (isComponent(saved[i])) {
            result.set(key, {
                componentRecipeId: saved[i].componentRecipeId,
                componentRecipeName: saved[i].componentRecipeName ?? saved[i].name,
            });
        }
    });
    return result;
}

/**
 * Sætter de gemte del-opskrifter (savedComponents) på uændrede linjer, som parseren ikke fandt som del-opskrift. Har
 * parseren delt linjen i flere dele (fx et navn med "+"), bliver delene til én del-opskrift igen med hele linjen.
 */
export function applySavedComponents(ingredients, components) {
    if (!components?.size) return ingredients;
    // Linjerne, som de står: dele af samme linje (samme splitFrom lige efter hinanden) hører sammen
    const lines = [];
    for (const i of ingredients) {
        const last = lines[lines.length - 1];
        if (i.splitFrom != null && last && last.splitFrom === i.splitFrom && last.group === (i.group ?? null)) {
            last.parts.push(i);
        } else {
            lines.push({ splitFrom: i.splitFrom ?? null, group: i.group ?? null, parts: [i] });
        }
    }
    const keys = nthKeys(lines.map((l) => `${(l.group ?? "").trim()}${SEP}${(l.splitFrom ?? l.parts[0].rawText ?? "").trim()}`));
    return lines.flatMap((line, index) => {
        const saved = components.get(keys[index]);
        if (!saved || line.parts.some(isComponent)) return line.parts;
        const first = line.parts[0];
        const restored = {
            ...first, ...saved, itemId: null, itemName: null, isStaple: false, matchedAliasId: null, matchedAlias: null,
        };
        if (line.parts.length > 1) {
            Object.assign(restored, { rawText: line.splitFrom, splitFrom: null, name: saved.componentRecipeName, note: null });
        }
        return [restored];
    });
}

/** En nøgle pr. trin: teksten og nummer blandt trin med samme tekst. */
export function stepKeys(steps) {
    return nthKeys(steps.map((s) => (s.text ?? "").trim()));
}

/** Trinene, ingrediensen er koblet til (stepIndexes fra serveren), som en sorteret liste uden dubletter. */
export function stepIndexesOf(ingredient) {
    const list = Array.isArray(ingredient?.stepIndexes) ? ingredient.stepIndexes : [];
    return [...new Set(list.filter(Number.isInteger))].sort((a, b) => a - b);
}

/** Det første trin, ingrediensen er koblet til, eller null. Mængden vises kun dér (opskriften og kogetilstanden). */
export function firstStepIndex(ingredient) {
    const list = stepIndexesOf(ingredient);
    return list.length ? list[0] : null;
}

// En rettelse gælder én ingrediens på ét trin: nøglen er begges nøgle, og værdien er true (koblet) eller false
const PAIR = "\u0002";
const pairKey = (ingredientKey, stepKey) => `${ingredientKey}${PAIR}${stepKey}`;

/** Ingrediensen med trinet `stepIndex` tilføjet (linked) eller fjernet; den samme, hvis intet ændres. */
function withStep(ingredient, stepIndex, linked) {
    const list = stepIndexesOf(ingredient);
    if (list.includes(stepIndex) === linked) return ingredient;
    const next = linked ? [...list, stepIndex].sort((a, b) => a - b) : list.filter((s) => s !== stepIndex);
    return { ...ingredient, stepIndexes: next };
}

/**
 * Lægger rettelserne oven på parserens koblinger. En ingrediens kan stå ved flere trin, og hver rettelse gælder én
 * ingrediens på ét trin (tilføjet eller fjernet). Returnerer {ingredients, overrides}, hvor overrides er de
 * rettelser, der passede denne gang (ingrediensens linje og trinnets tekst findes). Det givne Map ændres ikke:
 * nøglerne bygger på indholdet, så en rettelse, der ikke passer nu, gælder igen, hvis præcis den linje og
 * trintekst kommer tilbage.
 */
export function applyStepOverrides(ingredients, steps, overrides) {
    const keys = ingredientKeys(ingredients);
    const sKeys = stepKeys(steps);
    const kept = new Map();
    const result = ingredients.map((ingredient, i) => {
        let next = ingredient;
        sKeys.forEach((sk, s) => {
            const key = pairKey(keys[i], sk);
            if (!overrides.has(key)) return;
            const linked = overrides.get(key);
            kept.set(key, linked);
            next = withStep(next, s, linked);
        });
        return next;
    });
    return { ingredients: result, overrides: kept };
}

/**
 * Kobler ingrediensen på `index` til trinnet `stepIndex` (linked true) eller fjerner den fra trinnet (false) og
 * husker rettelsen i `overrides` (ændres). En ingrediens kan stå ved flere trin, så de andre koblinger røres ikke.
 * Returnerer de nye ingredienser, eller de samme, hvis intet ændres.
 */
export function setStepLink(ingredients, steps, overrides, index, stepIndex, linked) {
    const current = ingredients[index];
    if (!current || !Number.isInteger(stepIndex) || stepIndex < 0 || stepIndex >= steps.length) return ingredients;
    const next = withStep(current, stepIndex, Boolean(linked));
    if (next === current) return ingredients;
    overrides.set(pairKey(ingredientKeys(ingredients)[index], stepKeys(steps)[stepIndex]), Boolean(linked));
    return ingredients.map((ingredient, i) => (i === index ? next : ingredient));
}

/**
 * Rettelserne for en gemt opskrift, der åbnes igen (?id=): de gemte koblinger vinder over parserens, hvor de er
 * forskellige, så længe ingrediensens linje og trinnets tekst er de samme. Det gælder også, hvis parseren eller
 * kataloget siden ville koble anderledes: manuelle koblinger gemmes ikke som sådan på serveren (evt. v2), så alle
 * gemte koblinger behandles som rettelser. Det afgøres for hvert par af ingrediens og trin: et trin, der også fandtes
 * i den gemte opskrift, følger det gemte; et trin, hvis tekst er ny (eller ændret), følger parseren, og en kobling til
 * et trin, der er væk, forsvinder. `recipe` er GET /api/recipes/{id}, `parsed` den første tolkning af de genskabte
 * tekstfelter.
 */
export function overridesFromSaved(recipe, parsed) {
    const savedIngredients = [...(recipe.ingredients ?? [])].sort((a, b) => a.position - b.position);
    const savedSteps = [...(recipe.steps ?? [])].sort((a, b) => a.position - b.position);
    const savedStepKeys = stepKeys(savedSteps);
    const savedKnown = new Set(savedStepKeys);
    const savedTargets = new Map();
    // Samme gruppe og linje, som recipeToFields skriver; en del-opskrift har nøglen ud fra sit id
    const asWritten = asWrittenGroups(savedIngredients);
    ingredientKeys(asWritten).forEach((key, i) => {
        savedTargets.set(key, new Set(stepIndexesOf(savedIngredients[i]).map((s) => savedStepKeys[s])));
    });

    const parsedStepKeys = stepKeys(parsed.steps);
    const overrides = new Map();
    ingredientKeys(parsed.ingredients).forEach((key, i) => {
        const saved = savedTargets.get(key);
        if (!saved) return;
        const now = new Set(stepIndexesOf(parsed.ingredients[i]));
        parsedStepKeys.forEach((sk, s) => {
            if (!savedKnown.has(sk)) return; // nyt eller ændret trin: parserens kobling gælder
            if (saved.has(sk) !== now.has(s)) overrides.set(pairKey(key, sk), saved.has(sk));
        });
    });
    return overrides;
}

/**
 * Valgene under "+ Tilføj" på et trin: ingredienser med navn, der ikke er på trinnet, i listens rækkefølge.
 * free er dem uden trin, elsewhere dem, der allerede står ved et andet trin (de bliver også stående dér).
 * [{ingredient, index}]
 */
export function stepPickerOptions(ingredients, stepIndex) {
    const free = [];
    const elsewhere = [];
    ingredients.forEach((ingredient, index) => {
        const steps = stepIndexesOf(ingredient);
        if (!(ingredient.name ?? "").trim() || steps.includes(stepIndex)) return;
        (steps.length === 0 ? free : elsewhere).push({ ingredient, index });
    });
    return { free, elsewhere };
}

/** "trin 2" eller "trin 1 og 3" eller "trin 1, 2 og 4" (numre fra 1) til vælgeren. */
export function stepNumbersText(stepIndexes) {
    const numbers = stepIndexes.map((s) => String(s + 1));
    if (numbers.length <= 1) return `trin ${numbers.join("")}`;
    return `trin ${numbers.slice(0, -1).join(", ")} og ${numbers[numbers.length - 1]}`;
}

// ---------- Indsæt hele teksten (trin 6g) ----------

/** Om et af felterne, som en indsat tekst udfylder, allerede har indhold (så spørges der først). */
export function fieldsHaveText({ name, ingredientsText, stepsText, tips }) {
    return [name, ingredientsText, stepsText, tips].some((t) => (t ?? "").trim() !== "");
}

/**
 * Felterne fra POST /api/recipes/split: tekst til navn, tre tekstfelter og portioner. En ny tekst starter forfra, så
 * uden portioner i teksten (eller uden for 1-50) bruges `defaultServings`, ikke det, der stod før. Navnet er tomt,
 * når teksten ikke har et.
 */
export function splitToFields(parts, defaultServings = 4) {
    const servings = Number.isInteger(parts?.servings) && parts.servings >= MIN_SERVINGS && parts.servings <= MAX_SERVINGS
        ? parts.servings : defaultServings;
    return {
        name: (parts?.name ?? "").trim(),
        servings,
        ingredientsText: parts?.ingredientsText ?? "",
        stepsText: parts?.stepsText ?? "",
        tipsText: parts?.notes ?? "",
    };
}

/** "Teksten er delt op: 22 ingredienser og 8 trin." Uden ingredienser eller trin siges det tydeligt. */
export function splitResultText(ingredientCount, stepCount) {
    const ingredients = ingredientCount === 1 ? "1 ingrediens" : `${ingredientCount} ingredienser`;
    const steps = stepCount === 1 ? "1 trin" : `${stepCount} trin`;
    if (ingredientCount === 0 && stepCount === 0) {
        return "Vi kunne ikke finde ingredienser eller trin i teksten. Skriv dem i felterne nedenfor.";
    }
    if (ingredientCount === 0) {
        return `Vi fandt ${steps}, men ingen ingredienser. Sæt dem ind i feltet Ingredienser.`;
    }
    if (stepCount === 0) {
        return `Vi fandt ${ingredients}, men ingen trin. Sæt fremgangsmåden ind i feltet nedenfor.`;
    }
    return `Teksten er delt op i ${ingredients} og ${steps}. Tjek felterne og tolkningen.`;
}

/** Overskriften på de linjer, der er sprunget over: "3 linjer før opskriften er sprunget over". */
export function skippedSummary(count) {
    return count === 1 ? "1 linje før opskriften er sprunget over" : `${count} linjer før opskriften er sprunget over`;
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
            stepIndexes: stepIndexesOf(i),
            // En linje koblet til en vare er ikke (længere) en del-opskrift
            componentRecipeId: i.itemId == null ? (i.componentRecipeId ?? null) : null,
            // Skal altid med: serveren afviser en side uden feltet som forældet (trin 7d)
            choosable: (i.group ?? null) !== null && i.choosable === true,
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
