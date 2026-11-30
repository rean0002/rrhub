/*
 * Opskriften åbnet fra en dag (trin 7f, design/v1b/tilpas-dag-spec.md 5): opskrift.html?id=13&dato=2026-11-16 viser
 * dagens version af retten. Ren logik uden DOM og netværk, så den kan testes med `node --test`
 * (src/test/js/day-recipe.test.mjs). Bruges af opskrift.js; kogetilstanden får samme version derfra.
 *
 * dayRecipe() laver en almindelig opskrift (samme form som GET /api/recipes/{id}) ud fra opskriften og dagen
 * (GET /api/weeks/{uge}/days/{dag}), så opskriften, trinene og kogetilstanden virker som før:
 * - Linjer, der ikke tæller i dag (fjernet, eller ikke valgt i en "vælg selv"-gruppe), er væk, og trinene nævner dem
 *   ikke længere (ordet står som almindelig tekst; teksten skrives ikke om).
 * - En rettet mængde regnes tilbage til opskriftens portioner (mængde × portioner / dagens personer), så
 *   portionsvælgeren skalerer den som de andre. Opskriftens egen mængde står i `original` (til del.was).
 * - Tilføjede linjer står til sidst i gruppen "Tilføjet til mandag" uden trin.
 * - En restedag viser kildedagens version (serveren sender den).
 */
import { DAY_NAMES, joinDays, mondayOf, isoDayOfWeek, parseIsoDate } from "./week-plan.js";

/** ?dato=2026-11-16 som {date, weekStart, dayOfWeek}, eller null for en ugyldig eller manglende dato. */
export function dayFromParam(param) {
    const date = parseIsoDate(param ?? "");
    if (!date) return null;
    return { date, weekStart: mondayOf(date), dayOfWeek: isoDayOfWeek(date) };
}

/** Navnet på dagen, tilpasningen hører til: kildedagen ved rester, ellers dagen selv ("mandag"). */
export function adjustedDayName(day) {
    return DAY_NAMES[(day.leftoversFromDay ?? day.dayOfWeek) - 1];
}

/** "Tilføjet til mandag": gruppen med dagens tilføjede linjer. */
export const addedGroupName = (dayName) => `Tilføjet til ${dayName}`;

/** "a", "a og b", "a, b og c" */
export function joinNames(names) {
    if (names.length <= 1) return names.join("");
    return `${names.slice(0, -1).join(", ")} og ${names.at(-1)}`;
}

const capitalize = (s) => (s ? s[0].toLocaleUpperCase("da") + s.slice(1) : s);

/**
 * Dagens version af opskriften. Returnerer null, hvis dagen ikke har denne ret (fx er retten skiftet), eller dagen
 * mangler personer. Ellers {recipe, groups, dayName, total, leftover}:
 * - recipe: som GET /api/recipes/{id}, med dagens linjer, trin og del-opskrifter. En rettet linje har `original`
 *   ({amountMin, amount, unit, unitLabel}) med opskriftens mængde; en tilføjet har `added: true` og et negativt id.
 * - groups: [{name, choosable, empty}] i opskriftens rækkefølge. En "vælg selv"-gruppe, hvor intet er valgt, står
 *   der med `empty: true`; en almindelig gruppe, hvor alt er fjernet, står der ikke. Tilføjet-gruppen til sidst.
 * - total: personerne, retten laves til i dag (inkl. rester); portionerne starter dér.
 */
export function dayRecipe(recipe, day) {
    if (!recipe || !day?.recipe || day.recipe.id !== recipe.id) return null;
    const total = Number(day.totalPersons);
    const servings = Number(recipe.servings);
    if (!(total > 0) || !(servings > 0)) return null;
    const toServings = (v) => (v == null ? null : (Number(v) * servings) / total);
    const dayName = adjustedDayName(day);

    const lines = new Map();
    for (const line of day.ingredients ?? []) {
        if (line.ingredientId != null) lines.set(line.ingredientId, line);
    }
    const excluded = new Set();
    const ingredients = [];
    for (const i of recipe.ingredients ?? []) {
        const line = lines.get(i.id);
        if (line && !line.counts) {
            excluded.add(i.id);
            continue;
        }
        if (line?.changed) {
            ingredients.push({
                ...i,
                amountMin: toServings(line.amountMin),
                amount: toServings(line.amount),
                original: { amountMin: i.amountMin, amount: i.amount, unit: i.unit, unitLabel: i.unitLabel },
            });
        } else {
            ingredients.push(i);
        }
    }
    const addedGroup = addedGroupName(dayName);
    let n = 0;
    for (const line of day.ingredients ?? []) {
        if (!line.added) continue;
        n++;
        ingredients.push({
            id: -n, group: addedGroup, rawText: line.rawText, name: line.name, note: line.note, itemId: line.itemId,
            amountMin: toServings(line.amountMin), amount: toServings(line.amount), unit: line.unit,
            unitLabel: line.unitLabel, componentRecipeId: null, choosable: false, stepIndexes: [], added: true,
        });
    }

    const steps = (recipe.steps ?? []).map((step) => ({
        ...step,
        mentions: (step.mentions ?? []).filter((m) => !excluded.has(m.ingredientId)),
        ingredientIds: (step.ingredientIds ?? []).filter((id) => !excluded.has(id)),
    }));
    const droppedComponents = new Set((recipe.ingredients ?? [])
        .filter((i) => i.componentRecipeId != null && excluded.has(i.id)).map((i) => i.componentRecipeId));
    const components = (recipe.components ?? []).filter((c) => !droppedComponents.has(c.recipeId));

    // Grupperne i opskriftens rækkefølge (kun rettens egne linjer; del-opskrifterne står for sig selv)
    const order = new Map();
    for (const i of recipe.ingredients ?? []) {
        if (i.componentRecipeId != null) continue;
        const key = i.group ?? "";
        if (!order.has(key)) order.set(key, { name: key, choosable: false, kept: 0 });
        const g = order.get(key);
        if (i.choosable === true) g.choosable = true;
        if (!excluded.has(i.id)) g.kept++;
    }
    const groups = [];
    for (const g of order.values()) {
        if (g.kept > 0) groups.push({ name: g.name, choosable: g.choosable, empty: false });
        else if (g.choosable) groups.push({ name: g.name, choosable: true, empty: true });
    }
    if (n > 0) groups.push({ name: addedGroup, choosable: false, empty: false, added: true });

    return {
        recipe: { ...recipe, ingredients, steps, components },
        groups,
        dayName,
        total,
        leftover: day.leftoversFromDay != null,
    };
}

/** "valgt til mandag" ved en "vælg selv"-gruppe på opskriften fra dagen. */
export const chosenMark = (dayName) => `valgt til ${dayName}`;

/** "Intet fyld valgt til onsdag." for fyld, ellers "Intet valgt fra »Sauce« til onsdag." (gruppen som skrevet). */
export function emptyChoiceText(group, dayName) {
    const g = (group ?? "").trim();
    if (g.toLowerCase() === "fyld") return `Intet fyld valgt til ${dayName}.`;
    return `Intet valgt fra »${g}« til ${dayName}.`;
}

/**
 * Beskeden under forsiden (tilpas-dag-spec.md 5): {title, leftoverTitle, lines}. lines er lister af stykker
 * [{text}, {text, strong: true}] som i trinene: "Fyld: skinke og champignon", "Skinke **400 g**, mozzarella
 * **300 g**", "Uden hvidløg", "Tilføjet: majs og rucola". Kun linjer, der har noget. `amountFor(line)` giver den
 * rettede mængde som tekst til portionerne, der vises nu. Returnerer null, når dagen hverken er tilpasset eller rester.
 */
export function dayNote(day, amountFor) {
    const lines = day.ingredients ?? [];
    const own = lines.filter((l) => !l.added);
    const result = [];

    const chosenByGroup = new Map();
    for (const l of own) {
        if (!l.choosable || l.componentRecipeId != null) continue;
        const key = l.group ?? "";
        if (!chosenByGroup.has(key)) chosenByGroup.set(key, []);
        if (l.chosen && !l.removed) chosenByGroup.get(key).push(l.name);
    }
    for (const [group, names] of chosenByGroup) {
        if (names.length && group) result.push([{ text: `${capitalize(group)}: ${joinNames(names)}` }]);
    }

    const changed = own.filter((l) => l.changed && l.counts);
    if (changed.length) {
        const parts = [];
        changed.forEach((l, i) => {
            const name = i === 0 ? capitalize(l.name) : l.name;
            parts.push({ text: `${i === 0 ? "" : ", "}${name} ` });
            parts.push({ text: amountFor(l), strong: true });
        });
        result.push(parts);
    }
    const removed = own.filter((l) => l.removed).map((l) => l.name);
    if (removed.length) result.push([{ text: `Uden ${joinNames(removed)}` }]);
    const added = lines.filter((l) => l.added).map((l) => l.name);
    if (added.length) result.push([{ text: `Tilføjet: ${joinNames(added)}` }]);

    const leftover = day.leftoversFromDay != null;
    if (!day.adjusted && !leftover) return null;
    const dayName = adjustedDayName(day);
    return {
        leftoverTitle: leftover ? `Rester fra ${dayName}` : null,
        title: day.adjusted && result.length ? `Tilpasset til ${dayName}` : null,
        lines: day.adjusted ? result : [],
    };
}

/**
 * Underlinjen ved portionerne: "2 mandag og 2 rester tirsdag". Uden rester null (siden viser "Opskriften er til 4").
 * På en restedag med flere restedage, hvor kildedagens egne personer ikke kendes: "Mandag og rester tirsdag og onsdag".
 */
export function dayPortionsText(day) {
    const rest = day.leftoverDays ?? [];
    const total = Number(day.totalPersons);
    if (!rest.length || !(total > 0)) return null;
    const cookName = adjustedDayName(day);
    if (day.leftoversFromDay == null) {
        return `${day.persons} ${cookName} og ${total - day.persons} rester ${joinDays(rest)}`;
    }
    if (rest.length === 1) return `${total - day.persons} ${cookName} og ${day.persons} rester ${joinDays(rest)}`;
    return `${capitalize(cookName)} og rester ${joinDays(rest)}`;
}

/** Adressen til opskriften fra en dag (fra ugeplanens ark). */
export function dayRecipeUrl(recipeId, date) {
    return `/opskrift.html?id=${encodeURIComponent(recipeId)}&dato=${encodeURIComponent(date)}`;
}

/** Navnet i den lokale cache (page-cache.js) for opskriften fra en dag: egen nøgle, aldrig opskriftens. */
export const dayCacheName = (recipeId, date) => `dag.${recipeId}-${date}`;
