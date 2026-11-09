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
