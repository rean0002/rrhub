// Tests for src/main/resources/static/js/recipe-steps.js (trin på opskriften og kogetilstanden). Opdigtede data.
import { test } from "node:test";
import assert from "node:assert/strict";
import { formatAmount } from "../../main/resources/static/js/amount.js";
import {
    NBSP, sortedSteps, groupsOf, bindAmount, stepParts, partsText, linkedIngredients, stepTextSize, tipLines, hasTips,
    nextPos, prevPos, order, direction, navLabels, hashFor, parseHash, samePos, swipeAction, announcement,
} from "../../main/resources/static/js/recipe-steps.js";

const ing = (id, name, amount, unit, extra = {}) => ({
    id, name, amount, unit, amountMin: null, unitLabel: null, note: null, group: null, itemId: null, ...extra,
});

// En opdigtet ret til 4 personer
const ingredients = [
    ing(1, "løg", 1, "STK", { group: "Sauce" }),
    ing(2, "hvidløg", 2, null, { unitLabel: "fed", group: "Sauce" }),
    ing(3, "hakket oksekød", 400, "G", { group: "Sauce" }),
    ing(4, "gulerødder", 3, "STK", { amountMin: 2, group: "Sauce" }),
    ing(5, "pasta", 400, "G", { group: "Desuden" }),
    ing(6, "salt", null, null, { group: "Desuden" }),
];
const byId = new Map(ingredients.map((i) => [i.id, i]));
const amountAt = (persons) => (i) => formatAmount(i, 4, persons);

const text = "Brun oksekødet med løget og salt.";
const step = {
    position: 0, text, ingredientIds: [3, 1, 6, 2],
    mentions: [
        { ingredientId: 1, start: text.indexOf("løget"), end: text.indexOf("løget") + 5 },
        { ingredientId: 3, start: 5, end: 14 }, // "oksekødet"
        { ingredientId: 6, start: text.indexOf("salt"), end: text.indexOf("salt") + 4 },
    ],
};

test("trinene sorteres efter position", () => {
    const steps = sortedSteps([{ position: 2, text: "c" }, { position: 0, text: "a" }, { position: 1, text: "b" }]);
    assert.deepEqual(steps.map((s) => s.text), ["a", "b", "c"]);
    assert.deepEqual(sortedSteps(null), []);
});

test("grupperne står i den rækkefølge, de først optræder; uden gruppe er nøglen tom", () => {
    const groups = groupsOf([...ingredients, ing(9, "vand", 1, "L")]);
    assert.deepEqual([...groups.keys()], ["Sauce", "Desuden", ""]);
    assert.equal(groups.get("Sauce").length, 4);
});

test("de nævnte ord bliver til mængde + ingrediensens navn i fed; uden mængde står ordet som tekst", () => {
    const { parts, mentioned } = stepParts(step, byId, amountAt(4));
    assert.deepEqual(parts, [
        { text: "Brun " },
        { text: "400 g hakket oksekød", strong: true },
        { text: " med " },
        { text: "1 løg", strong: true },
        { text: " og salt." },
    ]);
    assert.deepEqual([...mentioned].sort(), [1, 3, 6]);
    assert.equal(partsText(parts), "Brun 400 g hakket oksekød med 1 løg og salt.");
});

test("mængderne skaleres med antal portioner", () => {
    const { parts } = stepParts(step, byId, amountAt(2));
    assert.equal(parts[1].text, "200 g hakket oksekød");
    assert.equal(parts[3].text, "½ løg");
    assert.equal(partsText(stepParts(step, byId, amountAt(8)).parts), "Brun 800 g hakket oksekød med 2 løg og salt.");
});

test("i kogetilstanden bindes tal, enhed og første ord i navnet med hårde mellemrum", () => {
    const { parts } = stepParts(step, byId, amountAt(4), { bind: true });
    assert.equal(parts[1].text, `400${NBSP}g${NBSP}hakket oksekød`);
    assert.equal(parts[3].text, `1${NBSP}løg`);
    assert.equal(bindAmount("2–3", "gulerødder"), `2–3${NBSP}gulerødder`);
    assert.equal(bindAmount("2 fed", "hvidløg"), `2${NBSP}fed${NBSP}hvidløg`);
});

test("ugyldige, overlappende og ukendte mentions springes over", () => {
    const s = {
        text: "Kog pastaen.",
        mentions: [
            { ingredientId: 5, start: 4, end: 11 },
            { ingredientId: 5, start: 6, end: 9 }, // overlapper
            { ingredientId: 99, start: 0, end: 3 }, // findes ikke
            { ingredientId: 1, start: 8, end: 50 }, // uden for teksten
        ],
    };
    const { parts, mentioned } = stepParts(s, byId, amountAt(4));
    assert.equal(partsText(parts), "Kog 400 g pasta.");
    assert.deepEqual([...mentioned], [5]);
    assert.deepEqual(stepParts({ text: "Server." }, byId, amountAt(4)).parts, [{ text: "Server." }]);
    assert.deepEqual(stepParts({ text: "" }, byId, amountAt(4)).parts, []);
});

test("Til dette trin: alle koblede ingredienser i ingredienslistens rækkefølge, evt. uden de nævnte", () => {
    assert.deepEqual(linkedIngredients(step, ingredients).map((i) => i.id), [1, 2, 3, 6]);
    assert.deepEqual(linkedIngredients(step, ingredients, new Set([1, 3, 6])).map((i) => i.id), [2]);
    assert.deepEqual(linkedIngredients({ ingredientIds: [] }, ingredients), []);
    assert.deepEqual(linkedIngredients({ ingredientIds: [42] }, ingredients), []);
});

test("trintekstens størrelse følger længden: ≤ 110 kort, > 220 lang", () => {
    assert.equal(stepTextSize(20), "short");
    assert.equal(stepTextSize(110), "short");
    assert.equal(stepTextSize(111), "");
    assert.equal(stepTextSize(220), "");
    assert.equal(stepTextSize(221), "long");
});

test("tips deles i afsnit pr. linje uden tomme linjer", () => {
    assert.deepEqual(tipLines("Kan fryses.\n\n  Rester bliver til lasagne. \n"), ["Kan fryses.", "Rester bliver til lasagne."]);
    assert.deepEqual(tipLines(null), []);
    assert.equal(hasTips("  \n "), false);
    assert.equal(hasTips("Godt med brød til."), true);
});

test("Næste: trin for trin, så tips, så Velbekomme; uden tips direkte til Velbekomme", () => {
    assert.deepEqual(nextPos({ view: "start" }, 3, true), { view: "step", n: 1 });
    assert.deepEqual(nextPos({ view: "step", n: 2 }, 3, true), { view: "step", n: 3 });
    assert.deepEqual(nextPos({ view: "step", n: 3 }, 3, true), { view: "tips" });
    assert.deepEqual(nextPos({ view: "step", n: 3 }, 3, false), { view: "done" });
    assert.deepEqual(nextPos({ view: "tips" }, 3, true), { view: "done" });
    assert.equal(nextPos({ view: "done" }, 3, true), null);
    assert.equal(nextPos({ view: "start" }, 0, true), null);
});

test("Tilbage: fra trin 1 til start, fra tips til sidste trin; fra start er der intet forrige", () => {
    assert.deepEqual(prevPos({ view: "step", n: 3 }, 3, true), { view: "step", n: 2 });
    assert.deepEqual(prevPos({ view: "step", n: 1 }, 3, true), { view: "start" });
    assert.deepEqual(prevPos({ view: "tips" }, 3, true), { view: "step", n: 3 });
    assert.deepEqual(prevPos({ view: "done" }, 3, true), { view: "tips" });
    assert.deepEqual(prevPos({ view: "done" }, 3, false), { view: "step", n: 3 });
    assert.equal(prevPos({ view: "start" }, 3, true), null);
});

test("retningen på skiftet følger rækken start, trin, tips, slut", () => {
    assert.equal(order({ view: "start" }, 5), 0);
    assert.equal(order({ view: "step", n: 5 }, 5), 5);
    assert.equal(order({ view: "tips" }, 5), 6);
    assert.equal(order({ view: "done" }, 5), 7);
    assert.equal(direction({ view: "step", n: 1 }, { view: "step", n: 2 }, 5), "from-right");
    assert.equal(direction({ view: "tips" }, { view: "step", n: 5 }, 5), "from-left");
    assert.equal(direction(null, { view: "step", n: 2 }, 5), null);
    assert.equal(direction({ view: "step", n: 2 }, { view: "step", n: 2 }, 5), null);
});

test("knapperne: Oversigt på trin 1, Til tips eller Færdig (uden pil) på sidste trin, Færdig på tips", () => {
    assert.deepEqual(navLabels({ view: "step", n: 1 }, 3, true), { back: "Oversigt", next: "Næste", nextArrow: true });
    assert.deepEqual(navLabels({ view: "step", n: 2 }, 3, true), { back: "Tilbage", next: "Næste", nextArrow: true });
    assert.deepEqual(navLabels({ view: "step", n: 3 }, 3, true), { back: "Tilbage", next: "Til tips", nextArrow: true });
    assert.deepEqual(navLabels({ view: "step", n: 3 }, 3, false), { back: "Tilbage", next: "Færdig", nextArrow: false });
    assert.deepEqual(navLabels({ view: "step", n: 1 }, 1, false), { back: "Oversigt", next: "Færdig", nextArrow: false });
    assert.deepEqual(navLabels({ view: "tips" }, 3, true), { back: "Tilbage", next: "Færdig", nextArrow: false });
});

test("adressen: hver plads har sin hash, og den læses tilbage til samme plads", () => {
    const all = [{ view: "start" }, { view: "step", n: 1 }, { view: "step", n: 4 }, { view: "tips" }, { view: "done" }];
    assert.deepEqual(all.map(hashFor), ["#koge", "#koge-trin-1", "#koge-trin-4", "#koge-tips", "#koge-velbekomme"]);
    for (const pos of all) assert.ok(samePos(parseHash(hashFor(pos), 4, true), pos), hashFor(pos));
});

test("adressen: trinnummer uden for 1..N rettes, ukendt hash og ret uden trin er ikke kogetilstand", () => {
    assert.deepEqual(parseHash("#koge-trin-99", 4, true), { view: "step", n: 4 });
    assert.deepEqual(parseHash("#koge-trin-0", 4, true), { view: "step", n: 1 });
    assert.deepEqual(parseHash("#koge-tips", 4, false), { view: "done" });
    assert.equal(parseHash("#koge-trin-abc", 4, true), null);
    assert.equal(parseHash("#koge-trin-", 4, true), null);
    assert.equal(parseHash("#trin", 4, true), null); // opskriftens egen sektion
    assert.equal(parseHash("", 4, true), null);
    assert.equal(parseHash("#koge", 0, true), null);
    assert.equal(parseHash(undefined, 4, true), null);
});

test("samme plads", () => {
    assert.ok(samePos({ view: "tips" }, { view: "tips" }));
    assert.ok(!samePos({ view: "step", n: 1 }, { view: "step", n: 2 }));
    assert.ok(!samePos(null, { view: "start" }));
});

test("swipe: mindst 60 px vandret og tydeligt mere vandret end lodret", () => {
    assert.equal(swipeAction(-60, 0), "next");
    assert.equal(swipeAction(80, 10), "back");
    assert.equal(swipeAction(-59, 0), null);
    assert.equal(swipeAction(-90, 60), null); // 90 er ikke over 1,5 × 60: lodret scroll
    assert.equal(swipeAction(-91, 60), "next");
    assert.equal(swipeAction(0, -200), null);
});

test("skærmlæseren får trinnummer og tekst, tips eller Velbekomme", () => {
    assert.equal(announcement({ view: "step", n: 3 }, 5, "Kom tomaterne i."), "Trin 3 af 5. Kom tomaterne i.");
    assert.equal(announcement({ view: "tips" }, 5, "", "Kan fryses.\nGod dagen efter."), "Tips. Kan fryses. God dagen efter.");
    assert.equal(announcement({ view: "done" }, 5), "Velbekomme.");
    assert.equal(announcement({ view: "start" }, 5), "");
});

// ---------- Del-opskrifter (trin 6i) ----------

import {
    withComponents, viewAmount, componentFactor, portionText, factorText, componentMeta, firstStep, stepAmountFor,
} from "../../main/resources/static/js/recipe-steps.js";

// En opdigtet skål til 4 med »1 portion testsauce« koblet til trin 2 (index 1)
const bowl = (lineExtra = {}, components) => ({
    id: 16, name: "Testskål", servings: 4,
    ingredients: [
        ing(1, "ris", 250, "G"),
        ing(2, "testsauce", 1, null, { unitLabel: "portion", componentRecipeId: 9, componentRecipeName: "Testsauce", stepIndexes: [1], ...lineExtra }),
        ing(3, "majs", 1, "PK"),
    ],
    steps: [
        { position: 0, text: "Kog risene.", ingredientIds: [1], mentions: [{ ingredientId: 1, start: 4, end: 10 }] },
        { position: 1, text: "Lav saucen.", ingredientIds: [2], mentions: [{ ingredientId: 2, start: 4, end: 10 }] },
        { position: 2, text: "Server med majs.", ingredientIds: [3], mentions: [] },
    ],
    components: components ?? [{
        recipeId: 9, name: "Testsauce", servings: 2, notes: "Holder i en uge.",
        ingredients: [ing(1, "jordnøddesmør", 4, "SPSK"), ing(21, "limesaft", 1, "SPSK")],
        steps: [
            { position: 1, text: "Smag til.", ingredientIds: [21], mentions: [] },
            { position: 0, text: "Rør smørret ud.", ingredientIds: [1], mentions: [{ ingredientId: 1, start: 4, end: 11 }] },
        ],
    }],
});

test("del-opskrift: trinene sættes ind lige efter det koblede trin og nummereres fortløbende", () => {
    const view = withComponents(bowl());
    assert.deepEqual(view.steps.map((s) => s.text),
        ["Kog risene.", "Lav saucen.", "Rør smørret ud.", "Smag til.", "Server med majs."]);
    assert.deepEqual(view.steps.map((s) => s.component?.name ?? null),
        [null, null, "Testsauce", "Testsauce", null]);
    assert.deepEqual(view.steps[2].component, { id: 9, name: "Testsauce" });
    // Selve linjen er ikke en ingrediens på retten; gruppen er linjen
    assert.deepEqual(view.ingredients.map((i) => i.name), ["ris", "majs"]);
    assert.equal(view.components.length, 1);
    assert.equal(view.components[0].times, 1);
});

test("del-opskrift: uden trinkobling kommer trinene før trin 1, og en ugyldig kobling tæller som ingen", () => {
    for (const stepIndexes of [[], [7], undefined, null]) {
        const view = withComponents(bowl({ stepIndexes }));
        assert.deepEqual(view.steps.map((s) => s.text).slice(0, 3), ["Rør smørret ud.", "Smag til.", "Kog risene."]);
    }
});

test("del-opskrift: to del-opskrifter på samme trin i rækkefølgen fra components; uden trin sættes intet ind", () => {
    const recipe = bowl({}, [
        { recipeId: 9, name: "Testsauce", servings: 2, ingredients: [], steps: [{ position: 0, text: "Sauce." }] },
        { recipeId: 10, name: "Testdip", servings: 4, ingredients: [], steps: [] },
        { recipeId: 11, name: "Testpickles", servings: 4, ingredients: [], steps: [{ position: 0, text: "Pickles." }] },
    ]);
    recipe.ingredients.push(ing(4, "testpickles", 1, null, { unitLabel: "portion", componentRecipeId: 11, stepIndexes: [1] }));
    recipe.ingredients.push(ing(5, "testdip", 1, null, { unitLabel: "portion", componentRecipeId: 10, stepIndexes: [1] }));
    const view = withComponents(recipe);
    assert.deepEqual(view.steps.map((s) => s.text),
        ["Kog risene.", "Lav saucen.", "Sauce.", "Pickles.", "Server med majs."]);
    assert.equal(view.components.length, 3);
});

test("del-opskrift: samme id i retten og del-opskriften blandes aldrig sammen", () => {
    // Id 1 er både ris (retten) og jordnøddesmør (sauce) i testdata
    const view = withComponents(bowl());
    const amount = (i) => viewAmount(i, 4, 4);
    const own = stepParts(view.steps[0], view.steps[0].ingredientsById, amount);
    assert.equal(partsText(own.parts), "Kog 250 g ris.");
    const sauce = stepParts(view.steps[2], view.steps[2].ingredientsById, amount);
    assert.equal(partsText(sauce.parts), "Rør 4 spsk jordnøddesmør ud.");
    assert.deepEqual(linkedIngredients(view.steps[2], view.steps[2].ingredients).map((i) => i.name), ["jordnøddesmør"]);
    assert.deepEqual(linkedIngredients(view.steps[0], view.steps[0].ingredients).map((i) => i.name), ["ris"]);
    assert.equal(view.ingredientsById.get(1).name, "ris"); // rettens vinder i det samlede opslag
    assert.equal(view.ingredientsById.get(21).name, "limesaft");
    // Ordet "saucen" i rettens eget trin peger på linjen, som ikke er en ingrediens: ikke fed
    const line = stepParts(view.steps[1], view.steps[1].ingredientsById, amount);
    assert.equal(line.parts.some((p) => p.strong), false);
});

test("del-opskrift: faktor = gange × personer / rettens portioner (½ portion og andre personer)", () => {
    const half = withComponents(bowl({ amount: 0.5 }));
    const sauce = half.components[0];
    assert.equal(sauce.times, 0.5);
    const smør = sauce.ingredients[0];
    assert.equal(viewAmount(smør, 4, 4), "2 spsk"); // ½ × 4 / 4 = ½ af 4 spsk
    assert.equal(viewAmount(smør, 4, 6), "3 spsk"); // ½ × 6 / 4 = ¾
    assert.equal(viewAmount(half.ingredients[0], 4, 6), "375 g"); // rettens egne som før
    assert.equal(componentFactor(0.5, 4, 6), 0.75);
    assert.equal(componentMeta(sauce, 4, 4), "½ portion · halvdelen af opskriften");
    assert.equal(componentMeta(sauce, 4, 6), "½ portion · tre fjerdedele af opskriften");

    const whole = withComponents(bowl()).components[0];
    assert.equal(viewAmount(whole.ingredients[0], 4, 6), "6 spsk");
    assert.equal(componentMeta(whole, 4, 4), "1 portion · hele opskriften");
    assert.equal(componentMeta(whole, 4, 6), "1 portion · opskriften 1½ gang");
    assert.equal(componentMeta(whole, 4, 8), "1 portion · opskriften 2 gange");
    assert.equal(componentMeta(whole, 4, 5), "1 portion · opskriften 1¼ gange");
});

test("del-opskrift: portionerne og faktoren i ord", () => {
    assert.equal(portionText(1), "1 portion");
    assert.equal(portionText(0.5), "½ portion");
    assert.equal(portionText(2), "2 portioner");
    assert.equal(factorText(1), "hele opskriften");
    assert.equal(factorText(2), "opskriften 2 gange");
    assert.equal(factorText(1.5), "opskriften 1½ gang");
    assert.equal(factorText(0.5), "halvdelen af opskriften");
    assert.equal(factorText(3.5), "opskriften 3½ gange");
    assert.equal(factorText(1 / 3), "opskriften 0,3 gange");
});

test("del-opskrift: en ret uden del-opskrifter er uændret", () => {
    const view = withComponents({ servings: 4, ingredients, steps: [step], components: [] });
    assert.equal(view.steps.length, 1);
    assert.equal(view.steps[0].component, null);
    assert.equal(view.ingredients.length, ingredients.length);
    assert.deepEqual(withComponents({}).steps, []);
});

// ---------- QA trin 6i: kanter fundet i browsertesten ----------

test("del-opskrift (QA): en ret uden egne trin får kun del-opskriftens trin, og en kobling kan ikke pege på et trin", () => {
    const recipe = { ...bowl({ stepIndexes: [0] }), steps: [] };
    const view = withComponents(recipe);
    assert.deepEqual(view.steps.map((s) => s.text), ["Rør smørret ud.", "Smag til."]);
    assert.ok(view.steps.every((s) => s.component?.id === 9));
    assert.equal(view.components[0].stepIndex, null);
});

test("del-opskrift (QA): en del-opskrift uden ingredienser og uden trin er stadig en gruppe", () => {
    const view = withComponents(bowl({}, [{ recipeId: 9, name: "Testsauce", servings: 2, ingredients: [], steps: [] }]));
    assert.deepEqual(view.steps.map((s) => s.text), ["Kog risene.", "Lav saucen.", "Server med majs."]);
    assert.equal(view.components.length, 1);
    assert.deepEqual(view.components[0].ingredients, []);
});

test("del-opskrift (QA): faktoren i ord ved skæve tal (1½ portion til 6 af 4, 1 portion til 1 af 4)", () => {
    assert.equal(componentFactor(1.5, 4, 6), 2.25);
    assert.equal(factorText(componentFactor(1, 4, 1)), "en fjerdedel af opskriften");
    assert.equal(factorText(componentFactor(0.5, 4, 6)), "tre fjerdedele af opskriften");
    assert.equal(portionText(1.5), "1½ portioner");
    assert.equal(portionText(0.5), "½ portion");
});

// ---------- Samme ingrediens ved flere trin ----------

// En opdigtet gryde til 4: løget hakkes i trin 1 og steges i trin 2; fløden kommer i trin 2; salt (uden mængde) to gange
const mention = (text, ingredientId, word) => ({ ingredientId, start: text.indexOf(word), end: text.indexOf(word) + word.length });
const potTexts = ["Hak løget, og smag til med salt.", "Steg løget, og hæld fløden i.", "Server med salt."];
const pot = () => ({
    id: 20, name: "Testgryde", servings: 4,
    ingredients: [
        ing(1, "løg", 1, "STK", { stepIndexes: [0, 1] }),
        ing(2, "fløde", 2, "DL", { stepIndexes: [1] }),
        ing(3, "salt", null, null, { stepIndexes: [0, 2] }),
        ing(4, "persille", 1, "PK", { unitLabel: "bundt", stepIndexes: [0, 2] }),
    ],
    steps: [
        { position: 0, text: potTexts[0], ingredientIds: [1, 3, 4],
            mentions: [mention(potTexts[0], 1, "løget"), mention(potTexts[0], 3, "salt")] },
        { position: 1, text: potTexts[1], ingredientIds: [1, 2],
            mentions: [mention(potTexts[1], 1, "løget"), mention(potTexts[1], 2, "fløden")] },
        { position: 2, text: potTexts[2], ingredientIds: [3, 4], mentions: [mention(potTexts[2], 3, "salt")] },
    ],
    components: [],
});

test("flere trin: mængden står kun ved det første trin; senere er ordet fedt uden mængde", () => {
    const view = withComponents(pot());
    const amount = (i) => viewAmount(i, 4, 4);
    const [first, second, third] = view.steps.map((s) => stepParts(s, s.ingredientsById, amount).parts);
    assert.deepEqual(first, [
        { text: "Hak " }, { text: "1 løg", strong: true }, { text: ", og smag til med salt." },
    ]);
    assert.deepEqual(second, [
        { text: "Steg " }, { text: "løget", strong: true }, { text: ", og hæld " },
        { text: "2 dl fløde", strong: true }, { text: " i." },
    ]);
    // Uden mængde står ordet som tekst ved alle trin
    assert.deepEqual(third, [{ text: "Server med salt." }]);
    // Også i kogetilstanden (bind)
    assert.equal(partsText(stepParts(view.steps[1], view.steps[1].ingredientsById, amount, { bind: true }).parts),
        "Steg løget, og hæld 2\u00a0dl\u00a0fløde i.");
});

test("flere trin: listen under trinnet og »Til dette trin« viser kun navnet ved et senere trin", () => {
    const view = withComponents(pot());
    const amount = (i) => viewAmount(i, 4, 8);
    assert.deepEqual([...view.steps[0].repeatIds], []);
    assert.deepEqual([...view.steps[1].repeatIds], [1]);
    assert.deepEqual([...view.steps[2].repeatIds].sort(), [3, 4]);
    const at = (n) => linkedIngredients(view.steps[n], view.steps[n].ingredients)
        .map((i) => [i.name, stepAmountFor(view.steps[n], amount)(i)]);
    assert.deepEqual(at(0), [["løg", "2"], ["salt", ""], ["persille", "2 bundt"]]);
    assert.deepEqual(at(1), [["løg", ""], ["fløde", "4 dl"]]);
    assert.deepEqual(at(2), [["salt", ""], ["persille", ""]]);
    // Indkøb og ingredienslisten øverst bruger stadig hele mængden én gang
    assert.equal(amount(view.ingredients[0]), "2");
});

test("flere trin: en del-opskrift koblet til flere trin sættes ind efter det første", () => {
    const view = withComponents(bowl({ stepIndexes: [2, 0] }));
    assert.deepEqual(view.steps.map((s) => s.text),
        ["Kog risene.", "Rør smørret ud.", "Smag til.", "Lav saucen.", "Server med majs."]);
    assert.equal(view.components[0].stepIndex, 0);
    assert.equal(firstStep([3, 1, 2], 3), 1);
    assert.equal(firstStep([5, -1, 1.5, null], 3), null);
    assert.equal(firstStep(undefined, 3), null);
});

test("flere trin: gentagelser gælder kun inden for samme opskrift, ikke mellem retten og del-opskriften", () => {
    // Id 1 er både ris (retten, trin 1) og jordnøddesmør (saucen); saucens trin har ingen gentagelser
    const view = withComponents(bowl());
    assert.deepEqual(view.steps.map((s) => [...s.repeatIds]), [[], [], [], [], []]);
});
