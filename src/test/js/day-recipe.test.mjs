// Tests for opskriften åbnet fra en dag (trin 7f) i src/main/resources/static/js/day-recipe.js.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    dayFromParam, adjustedDayName, addedGroupName, joinNames, dayRecipe, chosenMark, emptyChoiceText, dayNote,
    dayPortionsText, dayRecipeUrl, dayCacheName,
} from "../../main/resources/static/js/day-recipe.js";
import { withComponents, stepParts, viewAmount } from "../../main/resources/static/js/recipe-steps.js";
import { formatAmount } from "../../main/resources/static/js/amount.js";
import { createPageCache } from "../../main/resources/static/js/page-cache.js";

// Opdigtet Testpizza (id 13) til 4, som fra GET /api/recipes/13
const ing = (id, group, name, amount, unit, extra = {}) => ({
    id, group, name, amount, amountMin: null, unit, unitLabel: null, note: null, itemId: id + 100,
    componentRecipeId: null, choosable: false, stepIndexes: [], ...extra,
});
const RECIPE = {
    id: 13, name: "Testpizza", servings: 4, notes: null,
    ingredients: [
        ing(1, "Dej", "hvedemel", 400, "G", { stepIndexes: [0] }),
        ing(3, "Til toppen", "hvidløg", 2, null, { unitLabel: "fed", stepIndexes: [1] }),
        ing(4, "Til toppen", "revet mozzarella", 250, "G", { stepIndexes: [1] }),
        ing(5, "Fyld", "skinke", 500, "G", { choosable: true, stepIndexes: [1] }),
        ing(6, "Fyld", "champignon", 250, "G", { choosable: true, stepIndexes: [1] }),
        ing(7, "Fyld", "ananas", 1, "PK", { unitLabel: "dåse", choosable: true, stepIndexes: [1] }),
    ],
    steps: [
        { position: 1, text: "Ælt hvedemel til en dej.", mentions: [{ ingredientId: 1, start: 4, end: 12 }], ingredientIds: [1] },
        // "Fordel mozzarella, skinke, champignon og ananas med hvidløg."
        {
            position: 2, text: "Fordel mozzarella, skinke, champignon og ananas med hvidløg.",
            mentions: [
                { ingredientId: 4, start: 7, end: 17 }, { ingredientId: 5, start: 19, end: 25 },
                { ingredientId: 6, start: 27, end: 37 }, { ingredientId: 7, start: 41, end: 47 },
                { ingredientId: 3, start: 52, end: 59 },
            ],
            ingredientIds: [3, 4, 5, 6, 7],
        },
    ],
    components: [],
};

const dayLine = (id, group, name, amount, unit, extra = {}) => ({
    ingredientId: id, group, rawText: name, name, itemId: id == null ? null : id + 100, itemName: name, isStaple: false,
    amountMin: null, amount, unit, unitLabel: null, note: null, componentRecipeId: null, choosable: false,
    counts: true, chosen: false, removed: false, changed: false, added: false, originalAmountMin: null,
    originalAmount: null, ...extra,
});

/** Mandag 2 + rester tirsdag 2 = 4: skinke og champignon valgt, skinke 400 g (fra 500), hvidløg fjernet, majs tilføjet. */
const MONDAY = {
    dayOfWeek: 1, date: "2026-11-16", persons: 2, recipe: { id: 13, name: "Testpizza", servings: 4 },
    leftoversFromDay: null, leftoverDays: [2], totalPersons: 4, adjusted: true, needsChoice: false,
    ingredients: [
        dayLine(1, "Dej", "hvedemel", 400, "G"),
        dayLine(3, "Til toppen", "hvidløg", 2, null, { unitLabel: "fed", removed: true, counts: false }),
        dayLine(4, "Til toppen", "revet mozzarella", 300, "G", { changed: true, originalAmount: 250 }),
        dayLine(5, "Fyld", "skinke", 400, "G", { choosable: true, chosen: true, changed: true, originalAmount: 500 }),
        dayLine(6, "Fyld", "champignon", 250, "G", { choosable: true, chosen: true }),
        dayLine(7, "Fyld", "ananas", 1, "PK", { unitLabel: "dåse", choosable: true, counts: false }),
        dayLine(null, null, "majs", 2, "PK", { unitLabel: "dåse", added: true }),
    ],
    adjustments: [],
};

test("dayFromParam giver uge og ugedag for en gyldig dato", () => {
    assert.deepEqual(dayFromParam("2026-11-17"), { date: "2026-11-17", weekStart: "2026-11-16", dayOfWeek: 2 });
    assert.equal(dayFromParam("2026-02-30"), null);
    assert.equal(dayFromParam(null), null);
    assert.equal(dayFromParam("x"), null);
});

test("dagens navn er kildedagens på en restedag", () => {
    assert.equal(adjustedDayName(MONDAY), "mandag");
    assert.equal(adjustedDayName({ ...MONDAY, dayOfWeek: 2, leftoversFromDay: 1 }), "mandag");
    assert.equal(adjustedDayName({ ...MONDAY, dayOfWeek: 3 }), "onsdag");
    assert.equal(addedGroupName("mandag"), "Tilføjet til mandag");
    assert.equal(joinNames(["a", "b", "c"]), "a, b og c");
});

test("dayRecipe: kun det valgte fyld, uden fjernede linjer, med rettede mængder og tilføjede linjer", () => {
    const v = dayRecipe(RECIPE, MONDAY);
    assert.equal(v.total, 4);
    assert.deepEqual(v.recipe.ingredients.map((i) => i.name), ["hvedemel", "revet mozzarella", "skinke", "champignon", "majs"]);
    const skinke = v.recipe.ingredients.find((i) => i.name === "skinke");
    assert.equal(skinke.amount, 400);
    assert.deepEqual(skinke.original, { amountMin: null, amount: 500, unit: "G", unitLabel: null });
    const majs = v.recipe.ingredients.at(-1);
    assert.equal(majs.group, "Tilføjet til mandag");
    assert.equal(majs.added, true);
    assert.ok(majs.id < 0);
    assert.deepEqual(v.groups, [
        { name: "Dej", choosable: false, empty: false },
        { name: "Til toppen", choosable: false, empty: false },
        { name: "Fyld", choosable: true, empty: false },
        { name: "Tilføjet til mandag", choosable: false, empty: false, added: true },
    ]);
});

test("pizza fra mandag: trinnet har 400 g skinke i fed, og ananas og hvidløg står som almindelig tekst", () => {
    const v = dayRecipe(RECIPE, MONDAY);
    const view = withComponents(v.recipe);
    const amountFor = (i) => viewAmount(i, v.recipe.servings, v.total);
    const { parts } = stepParts(view.steps[1], view.steps[1].ingredientsById, amountFor);
    const strong = parts.filter((p) => p.strong).map((p) => p.text);
    assert.deepEqual(strong, ["300 g revet mozzarella", "400 g skinke", "250 g champignon"]);
    const plain = parts.filter((p) => !p.strong).map((p) => p.text).join("");
    assert.ok(plain.includes("ananas"));
    assert.ok(plain.includes("hvidløg"));
    assert.deepEqual(view.steps[1].ingredientIds, [4, 5, 6]);
});

test("rettede mængder skaleres med portionsvælgeren: 200 g til 2 personer", () => {
    const v = dayRecipe(RECIPE, MONDAY);
    const skinke = v.recipe.ingredients.find((i) => i.name === "skinke");
    assert.equal(viewAmount(skinke, 4, 2), "200 g");
    assert.equal(viewAmount({ ...skinke, ...skinke.original }, 4, 2), "250 g");
    assert.equal(viewAmount(v.recipe.ingredients.at(-1), 4, 2), "1 dåse");
});

test("intet fyld valgt: gruppen står tom, og trinnet nævner intet fyld", () => {
    const day = {
        ...MONDAY, adjusted: false, needsChoice: true, leftoverDays: [], totalPersons: 2, dayOfWeek: 3,
        ingredients: MONDAY.ingredients.filter((l) => !l.added).map((l) => (l.choosable
            ? { ...l, chosen: false, counts: false, changed: false }
            : { ...l, removed: false, counts: true, changed: false, amount: l.originalAmount ?? l.amount })),
    };
    const v = dayRecipe(RECIPE, day);
    assert.deepEqual(v.groups.find((g) => g.name === "Fyld"), { name: "Fyld", choosable: true, empty: true });
    assert.ok(!v.recipe.ingredients.some((i) => i.group === "Fyld"));
    assert.equal(emptyChoiceText("Fyld", "onsdag"), "Intet fyld valgt til onsdag.");
    assert.equal(emptyChoiceText("fyld", "onsdag"), "Intet fyld valgt til onsdag.");
    assert.equal(emptyChoiceText("Sauce", "onsdag"), "Intet valgt fra »Sauce« til onsdag.");
    assert.equal(chosenMark("mandag"), "valgt til mandag");
});

test("en almindelig gruppe, hvor alt er fjernet, vises ikke", () => {
    const day = { ...MONDAY, ingredients: MONDAY.ingredients.map((l) => (l.ingredientId === 1 ? { ...l, removed: true, counts: false } : l)) };
    assert.ok(!dayRecipe(RECIPE, day).groups.some((g) => g.name === "Dej"));
});

test("dayRecipe giver null, når dagen har en anden ret eller ingen personer", () => {
    assert.equal(dayRecipe(RECIPE, { ...MONDAY, recipe: { id: 99 } }), null);
    assert.equal(dayRecipe(RECIPE, { ...MONDAY, totalPersons: null }), null);
    assert.equal(dayRecipe(RECIPE, null), null);
});

test("en fjernet del-opskriftslinje tager del-opskriften med sig", () => {
    const recipe = {
        ...RECIPE,
        ingredients: [...RECIPE.ingredients, ing(8, null, "Guacamole", 1, null, { componentRecipeId: 30 })],
        components: [{ recipeId: 30, name: "Guacamole", servings: 2, ingredients: [], steps: [] }],
    };
    const day = { ...MONDAY, ingredients: [...MONDAY.ingredients, dayLine(8, null, "Guacamole", 1, null, { componentRecipeId: 30, removed: true, counts: false })] };
    assert.equal(dayRecipe(recipe, day).recipe.components.length, 0);
    assert.equal(dayRecipe(recipe, MONDAY).recipe.components.length, 1);
});

test("dayNote lister fyld, rettelser, fjernet og tilføjet", () => {
    const note = dayNote(MONDAY, (l) => formatAmount(l, 4, 4));
    assert.equal(note.title, "Tilpasset til mandag");
    assert.equal(note.leftoverTitle, null);
    const texts = note.lines.map((parts) => parts.map((p) => (p.strong ? `**${p.text}**` : p.text)).join(""));
    assert.deepEqual(texts, [
        "Fyld: skinke og champignon",
        "Revet mozzarella **300 g**, skinke **400 g**",
        "Uden hvidløg",
        "Tilføjet: majs",
    ]);
});

test("dayNote på en restedag har »Rester fra mandag«, og en utilpasset dag har ingen besked", () => {
    const leftover = dayNote({ ...MONDAY, dayOfWeek: 2, leftoversFromDay: 1 }, () => "x");
    assert.equal(leftover.leftoverTitle, "Rester fra mandag");
    assert.equal(leftover.title, "Tilpasset til mandag");
    assert.equal(dayNote({ ...MONDAY, adjusted: false }, () => "x"), null);
    const plainLeftover = dayNote({ ...MONDAY, adjusted: false, dayOfWeek: 2, leftoversFromDay: 1 }, () => "x");
    assert.equal(plainLeftover.title, null);
    assert.deepEqual(plainLeftover.lines, []);
});

test("dayPortionsText: »2 mandag og 2 rester tirsdag«", () => {
    assert.equal(dayPortionsText(MONDAY), "2 mandag og 2 rester tirsdag");
    assert.equal(dayPortionsText({ ...MONDAY, dayOfWeek: 2, leftoversFromDay: 1, persons: 2 }), "2 mandag og 2 rester tirsdag");
    assert.equal(dayPortionsText({ ...MONDAY, dayOfWeek: 2, leftoversFromDay: 1, leftoverDays: [2, 3], totalPersons: 6 }),
        "Mandag og rester tirsdag og onsdag");
    assert.equal(dayPortionsText({ ...MONDAY, leftoverDays: [] }), null);
});

test("adresse og cache-navn for opskriften fra en dag", () => {
    assert.equal(dayRecipeUrl(13, "2026-11-16"), "/opskrift.html?id=13&dato=2026-11-16");
    assert.equal(dayCacheName(13, "2026-11-16"), "dag.13-2026-11-16");
});

test("dayCacheName er et gyldigt navn i page-cache.js (gemmes og læses)", () => {
    const store = new Map([["rrhub.lastUser", "user_test1"]]);
    const storage = {
        getItem: (k) => store.get(k) ?? null, setItem: (k, v) => store.set(k, String(v)), removeItem: (k) => store.delete(k),
        key: (i) => [...store.keys()][i] ?? null, get length() { return store.size; },
    };
    const cache = createPageCache({ storage });
    const name = dayCacheName(13, "2026-11-16");
    assert.ok(cache.write(name, { recipe: { id: 13 }, day: null }));
    assert.deepEqual(cache.read(name).data, { recipe: { id: 13 }, day: null });
    assert.ok(store.has("rrhub.cache.v1.user_test1.dag.13-2026-11-16"));
});
