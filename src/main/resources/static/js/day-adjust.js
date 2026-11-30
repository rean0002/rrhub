/*
 * "Vælg fyld" og "Tilpas til i dag" i ugeplanens ark (trin 7g, design/v1b/tilpas-dag-spec.md 2a-2b): kladden,
 * visningen af mængderne og det, der sendes med Gem. Ren logik uden DOM og netværk, så den kan testes med
 * `node --test` (src/test/js/day-adjust.test.mjs). Bruges af ugeplan.js.
 *
 * Kladden bygges fra GET /api/weeks/{uge}/days/{dag} (`detail`) og ændres kun i browseren, til man trykker Gem. Den
 * peger på opskriftens linjer med gruppe, navn og nummer (som serverens TextKey og occurrence), så den kan lægges
 * oven på dagen igen, når den er hentet på ny (409, overlayDraft).
 *
 * Kladden: {lines: {key: {chosen, removed, change: {amountText, forPersons} | null}}, added: [{id, text, forPersons,
 * itemId, removed, view: {name, note, amountMin, amount, unit, unitLabel, itemId, forPersons}}], droppedStale: [index
 * i detail.adjustments], dead: [{id, text}]}.
 * Mængderne i arket er til dagens personer inkl. rester (`total`), og en rettelse sendes med forPersons = det antal.
 */
import { formatAmount, formatNumber, scale, unitText } from "./amount.js";

// ---------- Nøgler ----------

/**
 * Samme normalisering som TextKey.java: NFKC, trim, ét mellemrum, så store og derefter små bogstaver uden sprog
 * (Locale.ROOT), så fx "Straße" og "STRASSE" giver samme nøgle.
 */
export function textKey(text) {
    if (text == null) return "";
    return String(text).normalize("NFKC").trim().replace(/\s+/g, " ").toUpperCase().toLowerCase();
}

/** Nøglen for hver af opskriftens linjer i `detail.ingredients` (null ved tilføjede): gruppe, navn og nummer. */
export function lineKeys(ingredients) {
    const seen = new Map();
    return (ingredients ?? []).map((line) => {
        if (line.ingredientId == null || line.added) return null;
        const base = `${textKey(line.group)}\u0001${textKey(line.name)}`;
        const n = (seen.get(base) ?? 0) + 1;
        seen.set(base, n);
        return `${base}\u0001${n}`;
    });
}

// ---------- Mængder ----------

const FRACTION = { "½": 0.5, "¼": 0.25, "¾": 0.75 };

/**
 * Ét tal som hele teksten, efter samme regel som IngredientParser.parseNumber (Java, ca. linje 818-880):
 * komma er decimaltegn ("1,25"); punktum efterfulgt af præcis tre cifre efter 1-3 cifre, der ikke starter med 0, er
 * tusindtalsskilletegn ("1.250" = 1250, "1.000.000", "1.250,5"); ellers er punktum decimaltegn ("1.5", "0.250").
 * Brøker: "½", "1½", "1 ½", "1/2" og "1 1/2". Returnerer null, hvis teksten ikke er ét tal.
 */
function parseNumber(text) {
    const t = text.trim();
    if (t in FRACTION) return FRACTION[t];
    let m = /^([1-9]\d{0,2})((?:\.\d{3})+)(?:,(\d+))?$/.exec(t);
    if (m) return Number(m[1] + m[2].replace(/\./g, "") + (m[3] ? `.${m[3]}` : ""));
    m = /^(\d+)(?:[.,](\d+))?$/.exec(t);
    if (m) return Number(m[2] ? `${m[1]}.${m[2]}` : m[1]);
    m = /^(\d+) ?([½¼¾])$/.exec(t);
    if (m) return Number(m[1]) + FRACTION[m[2]];
    m = /^(?:(\d+) )?(\d+)\/(\d+)$/.exec(t);
    if (m) {
        const den = Number(m[3]);
        if (den === 0) return null;
        return Number(m[1] ?? 0) + Math.round((Number(m[2]) / den) * 1000) / 1000;
    }
    return null;
}

/**
 * En mængde som skrevet i arket ("200", "1,5", "1.5", "1.250" = 1250, "½", "1½", "3-4", "3–4") som {amountMin, amount}, eller null,
 * hvis det ikke er et tal over 0 (serveren læser den igen, se AdjustmentRequest.amountText).
 */
export function parseAmountText(text) {
    if (typeof text !== "string") return null;
    const t = text.trim();
    if (!t || t.length > 20) return null;
    const parts = t.split(/\s*[-–]\s*/);
    if (parts.length > 2) return null;
    const values = parts.map(parseNumber);
    if (values.some((v) => v == null || !Number.isFinite(v))) return null;
    if (values.length === 1) return values[0] > 0 ? { amountMin: null, amount: values[0] } : null;
    const [low, high] = values;
    if (!(low > 0) || !(high > low)) return null;
    return { amountMin: low, amount: high };
}

const plainNumber = (v) => String(Math.round(Number(v) * 1000) / 1000).replace(".", ",");

/** {amountMin, amount} som tekst til serveren: "200", "1,5", "3-4". */
export function amountTextOf(amountMin, amount) {
    return amountMin != null ? `${plainNumber(amountMin)}-${plainNumber(amount)}` : plainNumber(amount);
}

/** Mængden i feltet, når en linje rettes: tallet uden enhed ("400", "1½", "3-4") fra `from` til `to` personer. */
export function editValue(amounts, from, to) {
    if (amounts?.amount == null) return "";
    const high = formatNumber(scale(amounts.amount, from, to), amounts.unit);
    if (amounts.amountMin == null) return high;
    const low = formatNumber(scale(amounts.amountMin, from, to), amounts.unit);
    return low === high ? high : `${low}-${high}`;
}

// ---------- Kladden ----------

const isRecipeLine = (line) => line.ingredientId != null && !line.added;

/** Den gemte CHANGE, der hører til linjen (gruppe og navn; ved to ens linjer den med samme mængde). */
function savedChange(detail, line, used) {
    const total = Number(detail.totalPersons);
    const candidates = (detail.adjustments ?? []).map((a, index) => ({ a, index }))
        .filter(({ a, index }) => a.kind === "CHANGE" && !a.stale && !used.has(index)
            && textKey(a.group) === textKey(line.group) && textKey(a.name) === textKey(line.name));
    const same = candidates.find(({ a }) => a.forPersons > 0
        && Math.abs((Number(a.amount) * total) / a.forPersons - Number(line.amount)) < 0.001);
    const found = same ?? candidates[0];
    if (!found) return null;
    used.add(found.index);
    return found.a;
}

/** Kladden, som dagen er gemt. */
export function draftFromDetail(detail) {
    const keys = lineKeys(detail?.ingredients);
    const total = Number(detail?.totalPersons);
    const used = new Set();
    const lines = {};
    (detail?.ingredients ?? []).forEach((line, i) => {
        if (!isRecipeLine(line)) return;
        let change = null;
        if (line.changed) {
            const saved = savedChange(detail, line, used);
            change = saved
                ? { amountText: amountTextOf(saved.amountMin, saved.amount), forPersons: saved.forPersons }
                : { amountText: amountTextOf(line.amountMin, line.amount), forPersons: total };
        }
        lines[keys[i]] = { chosen: line.chosen === true, removed: line.removed === true, change };
    });
    const addedLines = (detail?.ingredients ?? []).filter((l) => l.added);
    const addedSaved = (detail?.adjustments ?? []).filter((a) => a.kind === "ADD" && !a.stale);
    const added = addedLines.map((line, i) => {
        const saved = addedSaved[i];
        return {
            id: `s${i}`,
            text: saved?.text ?? line.rawText ?? line.name,
            forPersons: saved?.forPersons ?? total,
            itemId: saved?.itemId ?? line.itemId ?? null,
            removed: false,
            view: {
                name: line.name, note: line.note, amountMin: line.amountMin, amount: line.amount, unit: line.unit,
                unitLabel: line.unitLabel, itemId: line.itemId, forPersons: total,
            },
        };
    });
    return { lines, added, droppedStale: [], dead: [] };
}

export const cloneDraft = (draft) => JSON.parse(JSON.stringify(draft));

/** Ændringerne til PUT (`adjustments`) ud fra kladden, i opskriftens rækkefølge, med en etiket pr. ændring. */
export function buildAdjustments(detail, draft) {
    const keys = lineKeys(detail?.ingredients);
    const list = [];
    const labels = [];
    (detail?.ingredients ?? []).forEach((line, i) => {
        if (!isRecipeLine(line)) return;
        const s = draft.lines[keys[i]];
        if (!s) return;
        const counts = !line.choosable || s.chosen;
        if (line.choosable && s.chosen) {
            list.push({ kind: "CHOOSE", ingredientId: line.ingredientId });
            labels.push(line.name);
        }
        if (s.removed) {
            list.push({ kind: "REMOVE", ingredientId: line.ingredientId });
            labels.push(line.name);
        } else if (s.change && counts && line.amount != null) {
            list.push({ kind: "CHANGE", ingredientId: line.ingredientId, amountText: s.change.amountText, forPersons: s.change.forPersons });
            labels.push(line.name);
        }
    });
    for (const a of draft.added) {
        if (a.removed) continue;
        const body = { kind: "ADD", text: a.text, forPersons: a.forPersons };
        if (a.itemId != null) body.itemId = a.itemId;
        list.push(body);
        labels.push(a.view?.name ?? a.text);
    }
    return { list, labels };
}

/**
 * `adjustments` til Gem, eller null, når kladden ikke er ændret siden arket blev åbnet (så sendes feltet ikke, og
 * dagens tilpasning er uændret). Fjernes en rettelse under "Findes ikke længere", sendes listen uden den.
 */
export function adjustmentsToSend(detail, draft) {
    const now = buildAdjustments(detail, draft).list;
    const before = buildAdjustments(detail, draftFromDetail(detail)).list;
    if (draft.droppedStale.length === 0 && JSON.stringify(now) === JSON.stringify(before)) return null;
    return now;
}

/** Antal ændringer i "Tilpas til i dag" (fjernet, rettet og tilføjet; valg af fyld tæller ikke her). */
export function changeCount(detail, draft) {
    return buildAdjustments(detail, draft).list.filter((a) => a.kind !== "CHOOSE").length;
}

/** "4 ændringer", "1 ændring" */
export const changeCountText = (n) => (n === 1 ? "1 ændring" : `${n} ændringer`);

/**
 * Det kald, der gemmer arket: dagens ændring (dayChange i week-plan.js) med `adjustments` og `adjustmentsForRecipeId`
 * lagt i, når de er ændret. Er dagen sat til ude (DELETE), sendes ingen tilpasning.
 */
export function withAdjustments(change, adjustments, recipeId) {
    if (adjustments == null || change?.method === "DELETE") return change;
    return { method: "PUT", body: { ...(change?.body ?? {}), adjustments, adjustmentsForRecipeId: recipeId } };
}

// ---------- Visningen ----------

/** Personerne, mængderne vises til: dagens i alt med kladdens personer i stedet for dagens egne. */
export function displayTotal(detail, persons) {
    const total = Number(detail.totalPersons);
    if (persons == null || detail.persons == null) return total;
    return Math.max(1, total - detail.persons + persons);
}

/**
 * Er mængden (fra parseAmountText, til `total` personer) den samme som opskriftens? Tal sammenlignes med en lille
 * tolerance, ikke den formaterede tekst (så "1,02 kg" ikke bliver til "1 kg").
 */
export function sameAsRecipe(detail, line, value, total) {
    const r = recipeAmounts(line);
    if (r.amount == null || value == null) return false;
    const at = (v) => (v == null ? null : (Number(v) * total) / Number(detail.totalPersons));
    const close = (a, b) => (a == null || b == null ? a === b : Math.abs(a - b) <= 1e-6 * Math.max(1, Math.abs(b)));
    return close(value.amount, at(r.amount)) && close(value.amountMin ?? null, at(r.amountMin));
}

/** Opskriftens mængde for linjen ({amountMin, amount, unit, unitLabel}) til dagens personer i `detail`. */
function recipeAmounts(line) {
    if (line.changed) {
        return { amountMin: line.originalAmountMin, amount: line.originalAmount, unit: line.unit, unitLabel: line.unitLabel };
    }
    return { amountMin: line.amountMin, amount: line.amount, unit: line.unit, unitLabel: line.unitLabel };
}

/** "250 g": opskriftens mængde til `total` personer ("Som i opskriften: 250 g"). */
export function recipeAmountText(detail, line, total) {
    return formatAmount(recipeAmounts(line), Number(detail.totalPersons), total);
}

/** Linjens mængde i dag som tekst til `total` personer: kladdens rettelse, ellers opskriftens. */
export function lineAmountText(detail, line, state, total) {
    if (state?.change) {
        const parsed = parseAmountText(state.change.amountText);
        if (parsed) return formatAmount({ ...parsed, unit: line.unit, unitLabel: line.unitLabel }, state.change.forPersons, total);
    }
    return recipeAmountText(detail, line, total);
}

/** En tilføjet linjes mængde til `total` personer ("1 dåse"). */
export function addedAmountText(added, total) {
    return formatAmount(added.view, added.view.forPersons, total);
}

/** Enheden bag feltet, når en mængde rettes ("g", "dåse", "" for stk). Kan ikke ændres. */
export const unitOf = (line) => unitText(line.unit, line.unitLabel);

/** "Vælg fyld" eller "Vælg sauce": overskriften over en "vælg selv"-gruppe. */
export function chooseHeading(group) {
    const g = (group ?? "").trim();
    return g ? `Vælg ${g[0].toLocaleLowerCase("da")}${g.slice(1)}` : "Vælg";
}

/** De "vælg selv"-grupper, arket viser afkrydsning for: [{group, items: [{index, key, line}]}]. */
export function fillGroups(detail) {
    const keys = lineKeys(detail?.ingredients);
    const groups = new Map();
    (detail?.ingredients ?? []).forEach((line, index) => {
        if (!isRecipeLine(line) || !line.choosable) return;
        const g = line.group ?? "";
        if (!groups.has(g)) groups.set(g, []);
        groups.get(g).push({ index, key: keys[index], line });
    });
    return [...groups].map(([group, items]) => ({ group, items }));
}

/**
 * Statuslinjen under "Vælg fyld": {text, warn}. "2 af 3 valgt", eller med intet valgt "Intet valgt. Fyldet kommer
 * ikke på indkøbslisten." (andre grupper: "Intet valgt. Intet fra »Sauce« kommer på indkøbslisten.").
 */
export function fillStatus(group, chosenCount, total) {
    if (chosenCount > 0) return { text: `${chosenCount} af ${total} valgt`, warn: false };
    const rest = textKey(group) === "fyld"
        ? "Fyldet kommer ikke på indkøbslisten."
        : `Intet fra »${(group ?? "").trim()}« kommer på indkøbslisten.`;
    return { text: `Intet valgt. ${rest}`, warn: true };
}

/**
 * Grupperne i "Tilpas til i dag": opskriftens linjer i grupper, "vælg selv"-grupper kun med det valgte. Linjer fra
 * en del-opskrift er med (de kan fjernes, men ikke rettes). [{group, items: [{index, key, line}]}].
 */
export function adjustGroups(detail, draft) {
    const keys = lineKeys(detail?.ingredients);
    const groups = new Map();
    (detail?.ingredients ?? []).forEach((line, index) => {
        if (!isRecipeLine(line)) return;
        const s = draft.lines[keys[index]];
        if (line.choosable && !s?.chosen) return;
        const g = line.group ?? "";
        if (!groups.has(g)) groups.set(g, []);
        groups.get(g).push({ index, key: keys[index], line });
    });
    return [...groups].map(([group, items]) => ({ group, items }));
}

/** "Til 4 portioner: 2 i dag og 2 rester tirsdag." eller "Til 2 portioner." */
export function portionsHint(total, persons, leftoverNames) {
    if (leftoverNames && total > persons) return `Til ${total} portioner: ${persons} i dag og ${total - persons} rester ${leftoverNames}.`;
    return `Til ${total} ${total === 1 ? "portion" : "portioner"}.`;
}

const cap = (s) => (s ? s[0].toLocaleUpperCase("da") + s.slice(1) : s);

/** En gemt rettelse, der ikke passer længere, som tekst: "Oregano rettet til 2 tsk. Bruges ikke." */
export function staleText(a) {
    const name = cap(a.name ?? a.text ?? "");
    if (a.kind === "CHANGE") {
        const amount = formatAmount({ amountMin: a.amountMin, amount: a.amount, unit: a.unit, unitLabel: a.unitLabel }, 1, 1);
        return `${name} rettet til ${amount}. Bruges ikke.`;
    }
    if (a.kind === "REMOVE") return `${name} fjernet. Bruges ikke.`;
    if (a.kind === "CHOOSE") return `${name} valgt. Bruges ikke.`;
    return `${name}. Bruges ikke.`;
}

/** Rettelserne under "Findes ikke længere": serverens (stale, ikke fjernet i kladden) og kladdens egne. */
export function deadEntries(detail, draft) {
    const entries = [];
    (detail?.adjustments ?? []).forEach((a, index) => {
        if (a.stale && !draft.droppedStale.includes(index)) entries.push({ id: `a${index}`, text: staleText(a), name: a.name ?? a.text ?? "" });
    });
    for (const d of draft.dead) entries.push({ id: d.id, text: d.text, name: d.name });
    return entries;
}

/** Fjerner en rettelse under "Findes ikke længere" fra kladden (id fra deadEntries). */
export function dropDead(draft, id) {
    const next = cloneDraft(draft);
    if (id.startsWith("a")) next.droppedStale.push(Number(id.slice(1)));
    else next.dead = next.dead.filter((d) => d.id !== id);
    return next;
}

/**
 * Kladden lagt oven på dagen, som den er nu (efter en 409): det, brugeren havde ændret, gælder stadig, hvor linjen
 * findes med samme enhed; ellers står det under "Findes ikke længere". Tilføjede linjer følger med. Har dagen fået en
 * anden ret, starter kladden forfra.
 */
export function overlayDraft(oldDetail, oldDraft, newDetail) {
    const fresh = draftFromDetail(newDetail);
    if (oldDetail?.recipe?.id !== newDetail?.recipe?.id) return fresh;
    const base = draftFromDetail(oldDetail);
    const oldKeys = lineKeys(oldDetail.ingredients);
    const newKeys = lineKeys(newDetail.ingredients);
    const newLines = new Map();
    newKeys.forEach((k, i) => { if (k) newLines.set(k, newDetail.ingredients[i]); });
    let deadId = 0;
    oldKeys.forEach((key, i) => {
        if (!key) return;
        const mine = oldDraft.lines[key];
        if (!mine || JSON.stringify(mine) === JSON.stringify(base.lines[key])) return;
        const old = oldDetail.ingredients[i];
        const now = newLines.get(key);
        const name = cap(old.name);
        const sameUnit = now && now.unit === old.unit && (now.unitLabel ?? null) === (old.unitLabel ?? null) && now.amount != null;
        if (!now) {
            if (mine.change) {
                const p = parseAmountText(mine.change.amountText);
                const amount = p ? formatAmount({ ...p, unit: old.unit, unitLabel: old.unitLabel }, 1, 1) : mine.change.amountText;
                fresh.dead.push({ id: `d${deadId++}`, name: old.name, text: `${name} rettet til ${amount}. Bruges ikke.` });
            } else if (mine.removed) {
                fresh.dead.push({ id: `d${deadId++}`, name: old.name, text: `${name} fjernet. Bruges ikke.` });
            } else if (mine.chosen) {
                fresh.dead.push({ id: `d${deadId++}`, name: old.name, text: `${name} valgt. Bruges ikke.` });
            }
            return;
        }
        const next = { ...fresh.lines[key] };
        next.removed = mine.removed;
        if (now.choosable) next.chosen = mine.chosen;
        if (mine.change && !sameUnit) {
            fresh.dead.push({ id: `d${deadId++}`, name: old.name, text: `${name} rettet til ${mine.change.amountText} ${unitText(old.unit, old.unitLabel)}`.trim() + ". Bruges ikke." });
            next.change = null;
        } else {
            next.change = mine.change;
        }
        fresh.lines[key] = next;
    });
    // Tilføjede linjer: den nye versions (også den andens), med brugerens Fjern på de gemte, plus kladdens nye
    const oldSaved = draftFromDetail(oldDetail).added;
    const removedSaved = oldDraft.added.filter((a) => a.id.startsWith("s") && a.removed)
        .map((a) => oldSaved.find((o) => o.id === a.id)).filter(Boolean);
    for (const r of removedSaved) {
        const match = fresh.added.find((a) => !a.removed && a.text === r.text && a.forPersons === r.forPersons);
        if (match) match.removed = true;
    }
    fresh.added.push(...cloneDraft({ a: oldDraft.added.filter((a) => a.id.startsWith("n")) }).a);
    return fresh;
}

// ---------- Fejl fra Gem ----------

/**
 * Fejlbeskeden ved en ændring (400 med `adjustments[3].amountText` o.l.): "Skinke: Skriv et tal over 0 …". `labels`
 * er etiketterne fra buildAdjustments i samme rækkefølge som det sendte. Null, hvis ingen af felterne er en ændring.
 */
export function adjustmentError(fields, labels) {
    for (const [field, message] of Object.entries(fields ?? {})) {
        const m = /^adjustments\[(\d+)\]/.exec(field);
        if (m) {
            const label = labels?.[Number(m[1])];
            return label ? `${cap(label)}: ${message}` : message;
        }
        if (field === "adjustments") return message;
    }
    return null;
}

/** Tjek af en ny linje før serveren tolker den: der skal være en mængde og en vare ("1 dåse majs"). */
export function looksLikeLine(text) {
    return /^\s*(\d|[½¼¾])/.test(text ?? "") && /\p{L}/u.test(text ?? "");
}

export const ADD_LINE_ERROR = "Skriv mængde og vare, fx »1 dåse majs«.";
export const AMOUNT_ERROR = "Skriv et tal over 0, eller fjern linjen.";
