// Tests for arkets "Vælg fyld" og "Tilpas til i dag" (trin 7g) i src/main/resources/static/js/day-adjust.js.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    textKey, lineKeys, parseAmountText, amountTextOf, editValue, draftFromDetail, cloneDraft, buildAdjustments,
    adjustmentsToSend, changeCount, changeCountText, withAdjustments, displayTotal, recipeAmountText, lineAmountText,
    addedAmountText, unitOf, chooseHeading, fillGroups, fillStatus, adjustGroups, portionsHint, staleText,
    deadEntries, dropDead, overlayDraft, adjustmentError, looksLikeLine, sameAsRecipe,
} from "../../main/resources/static/js/day-adjust.js";

// Opdigtet: Testpizza (id 13) til 4. Mandag 2 personer + rester tirsdag 2 = 4. Mængderne er til 4 (= servings).
const line = (id, group, name, amount, unit, extra = {}) => ({
    ingredientId: id, group, rawText: `${amount} ${name}`, name, itemId: id + 100, itemName: name, isStaple: false,
    amountMin: null, amount, unit, unitLabel: null, note: null, componentRecipeId: null, choosable: false,
    counts: true, chosen: false, removed: false, changed: false, added: false, originalAmountMin: null,
    originalAmount: null, ...extra,
});
const fill = (id, name, amount, unit, extra = {}) => line(id, "Fyld", name, amount, unit, { choosable: true, counts: false, ...extra });

function pizza(overrides = {}) {
    return {
        dayOfWeek: 1, date: "2026-11-16", persons: 2, recipe: { id: 13, name: "Testpizza", servings: 4 },
        leftoversFromDay: null, leftoverDays: [2], totalPersons: 4, adjusted: false, needsChoice: true,
        ingredients: [
            line(1, "Dej", "hvedemel", 400, "G"),
            line(2, "Dej", "salt", 1, "TSK", { isStaple: true }),
            line(3, "Til toppen", "hvidløg", 2, null, { unitLabel: "fed" }),
            line(4, "Til toppen", "revet mozzarella", 250, "G"),
            fill(5, "skinke", 500, "G"),
            fill(6, "champignon", 250, "G"),
            fill(7, "ananas", 1, "PK", { unitLabel: "dåse" }),
        ],
        adjustments: [],
        ...overrides,
    };
}

/** Mandag gemt: skinke og champignon valgt, skinke rettet til 200 g til 2 (400 g til 4), hvidløg fjernet, majs tilføjet. */
function savedPizza() {
    const d = pizza({ adjusted: true, needsChoice: false });
    d.ingredients[2] = { ...d.ingredients[2], removed: true, counts: false };
    d.ingredients[4] = { ...d.ingredients[4], chosen: true, counts: true, changed: true, amount: 400, originalAmount: 500 };
    d.ingredients[5] = { ...d.ingredients[5], chosen: true, counts: true };
    d.ingredients.push({ ...line(null, null, "majs", 2, "PK", { unitLabel: "dåse" }), added: true, itemId: 77 });
    d.adjustments = [
        { kind: "CHOOSE", group: "Fyld", name: "skinke", stale: false },
        { kind: "CHOOSE", group: "Fyld", name: "champignon", stale: false },
        { kind: "REMOVE", group: "Til toppen", name: "hvidløg", stale: false },
        { kind: "CHANGE", group: "Fyld", name: "skinke", amountMin: null, amount: 200, unit: "G", unitLabel: null, forPersons: 2, stale: false },
        { kind: "ADD", group: null, name: "majs", text: "1 dåse majs", itemId: 77, forPersons: 2, stale: false },
        { kind: "CHANGE", group: "Dej", name: "oregano", amountMin: null, amount: 2, unit: "TSK", unitLabel: null, forPersons: 4, stale: true },
    ];
    return d;
}

// ---------- Nøgler og mængder ----------

test("textKey normaliserer som TextKey.java", () => {
    assert.equal(textKey("  Revet   Mozzarella "), "revet mozzarella");
    assert.equal(textKey(null), "");
    assert.equal(textKey("Straße"), "strasse", "store og så små bogstaver som Locale.ROOT i Java");
    assert.equal(textKey("STRASSE"), textKey("straße"));
});

test("lineKeys skiller to ens linjer i samme gruppe ad med nummeret og springer tilføjede over", () => {
    const keys = lineKeys([line(1, "Dej", "hvidløg", 1, null), line(2, "Dej", "Hvidløg", 2, null), { ...line(null, null, "majs", 1, null), added: true }]);
    assert.equal(keys[0], "dej\u0001hvidløg\u00011");
    assert.equal(keys[1], "dej\u0001hvidløg\u00012");
    assert.equal(keys[2], null);
});

test("parseAmountText læser tal som parseren og afviser 0, tekst og omvendte intervaller", () => {
    assert.deepEqual(parseAmountText("200"), { amountMin: null, amount: 200 });
    assert.deepEqual(parseAmountText("1,5"), { amountMin: null, amount: 1.5 });
    assert.deepEqual(parseAmountText("1.5"), { amountMin: null, amount: 1.5 });
    assert.deepEqual(parseAmountText("½"), { amountMin: null, amount: 0.5 });
    assert.deepEqual(parseAmountText("1½"), { amountMin: null, amount: 1.5 });
    assert.deepEqual(parseAmountText("3-4"), { amountMin: 3, amount: 4 });
    assert.deepEqual(parseAmountText(" 3 – 4 "), { amountMin: 3, amount: 4 });
    for (const bad of ["", "0", "abc", "4-3", "3-3", "-2", "1-2-3", "2 g", null, "1".repeat(21)]) {
        assert.equal(parseAmountText(bad), null, String(bad));
    }
});

test("amountTextOf og editValue giver tallet uden enhed", () => {
    assert.equal(amountTextOf(null, 1.5), "1,5");
    assert.equal(amountTextOf(3, 4), "3-4");
    assert.equal(editValue({ amount: 500, unit: "G" }, 4, 4), "500");
    assert.equal(editValue({ amount: 1, unit: "PK", unitLabel: "dåse" }, 4, 6), "1½");
    assert.equal(editValue({ amountMin: 3, amount: 4, unit: null }, 4, 8), "6-8");
    assert.equal(editValue({ amount: null }, 4, 4), "");
});

// ---------- Kladden og det, der sendes ----------

test("en uændret kladde sender ingen adjustments", () => {
    const d = savedPizza();
    assert.equal(adjustmentsToSend(d, draftFromDetail(d)), null);
    assert.equal(adjustmentsToSend(pizza(), draftFromDetail(pizza())), null);
});

test("den gemte kladde bygges med den gemte rettelse (200 til 2), ikke den skalerede", () => {
    const d = savedPizza();
    const draft = draftFromDetail(d);
    const keys = lineKeys(d.ingredients);
    assert.deepEqual(draft.lines[keys[4]], { chosen: true, removed: false, change: { amountText: "200", forPersons: 2 } });
    assert.deepEqual(draft.lines[keys[2]], { chosen: false, removed: true, change: null });
    assert.equal(draft.added.length, 1);
    assert.equal(draft.added[0].text, "1 dåse majs");
    assert.equal(draft.added[0].forPersons, 2);
});

test("vælg fyld og ret en mængde: CHOOSE, CHANGE med forPersons = dagens i alt", () => {
    const d = pizza();
    const draft = draftFromDetail(d);
    const keys = lineKeys(d.ingredients);
    draft.lines[keys[4]].chosen = true;
    draft.lines[keys[5]].chosen = true;
    draft.lines[keys[4]].change = { amountText: "400", forPersons: displayTotal(d, 2) };
    assert.deepEqual(adjustmentsToSend(d, draft), [
        { kind: "CHOOSE", ingredientId: 5 },
        { kind: "CHANGE", ingredientId: 5, amountText: "400", forPersons: 4 },
        { kind: "CHOOSE", ingredientId: 6 },
    ]);
});

test("en rettelse på et fravalgt fyld og et fjernet fyld sendes ikke som CHANGE", () => {
    const d = pizza();
    const draft = draftFromDetail(d);
    const keys = lineKeys(d.ingredients);
    draft.lines[keys[6]].change = { amountText: "2", forPersons: 4 };
    draft.lines[keys[0]].removed = true;
    draft.lines[keys[0]].change = { amountText: "300", forPersons: 4 };
    assert.deepEqual(adjustmentsToSend(d, draft), [{ kind: "REMOVE", ingredientId: 1 }]);
});

test("tilføjede linjer sendes til sidst; en fjernet tilføjet linje sendes ikke", () => {
    const d = savedPizza();
    const draft = draftFromDetail(d);
    draft.added.push({ id: "n1", text: "1 pose rucola", forPersons: 4, itemId: null, removed: false, view: { name: "rucola" } });
    const { list, labels } = buildAdjustments(d, draft);
    assert.deepEqual(list.at(-2), { kind: "ADD", text: "1 dåse majs", forPersons: 2, itemId: 77 });
    assert.deepEqual(list.at(-1), { kind: "ADD", text: "1 pose rucola", forPersons: 4 });
    assert.equal(labels.at(-1), "rucola");
    draft.added[0].removed = true;
    assert.ok(!adjustmentsToSend(d, draft).some((a) => a.text === "1 dåse majs"));
});

test("fjernes en rettelse under »Findes ikke længere«, sendes listen uden den", () => {
    const d = savedPizza();
    const draft = draftFromDetail(d);
    const dead = deadEntries(d, draft);
    assert.deepEqual(dead.map((e) => e.text), ["Oregano rettet til 2 tsk. Bruges ikke."]);
    const next = dropDead(draft, dead[0].id);
    assert.equal(deadEntries(d, next).length, 0);
    const sent = adjustmentsToSend(d, next);
    assert.ok(sent);
    assert.equal(sent.length, 5);
    assert.equal(draft.droppedStale.length, 0, "dropDead ændrer ikke den gamle kladde");
});

test("changeCount tæller fjernet, rettet og tilføjet, ikke valg af fyld", () => {
    const d = savedPizza();
    assert.equal(changeCount(d, draftFromDetail(d)), 3);
    assert.equal(changeCountText(1), "1 ændring");
    assert.equal(changeCountText(3), "3 ændringer");
});

test("withAdjustments lægger ændringerne i dagens PUT og rører ikke DELETE", () => {
    assert.equal(withAdjustments(null, null, 13), null);
    assert.deepEqual(withAdjustments(null, [], 13), { method: "PUT", body: { adjustments: [], adjustmentsForRecipeId: 13 } });
    assert.deepEqual(withAdjustments({ method: "PUT", body: { persons: 3 } }, [{ kind: "CHOOSE", ingredientId: 5 }], 13),
        { method: "PUT", body: { persons: 3, adjustments: [{ kind: "CHOOSE", ingredientId: 5 }], adjustmentsForRecipeId: 13 } });
    assert.deepEqual(withAdjustments({ method: "DELETE" }, [], 13), { method: "DELETE" });
});

// ---------- Visningen ----------

test("mængderne vises til dagens i alt og følger kladdens personer", () => {
    const d = savedPizza();
    const draft = draftFromDetail(d);
    const keys = lineKeys(d.ingredients);
    assert.equal(displayTotal(d, 2), 4);
    assert.equal(displayTotal(d, 4), 6);
    assert.equal(lineAmountText(d, d.ingredients[4], draft.lines[keys[4]], 4), "400 g");
    assert.equal(recipeAmountText(d, d.ingredients[4], 4), "500 g");
    assert.equal(lineAmountText(d, d.ingredients[4], draft.lines[keys[4]], 6), "600 g");
    assert.equal(lineAmountText(d, d.ingredients[3], draft.lines[keys[3]], 4), "250 g");
    assert.equal(addedAmountText(draft.added[0], 4), "2 dåse");
    assert.equal(unitOf(d.ingredients[6]), "dåse");
    assert.equal(unitOf(d.ingredients[1]), "tsk");
});

test("fillGroups og fillStatus: »2 af 3 valgt«, og intet valgt advarer", () => {
    const groups = fillGroups(pizza());
    assert.equal(groups.length, 1);
    assert.equal(groups[0].group, "Fyld");
    assert.deepEqual(groups[0].items.map((i) => i.line.name), ["skinke", "champignon", "ananas"]);
    assert.deepEqual(fillStatus("Fyld", 2, 3), { text: "2 af 3 valgt", warn: false });
    assert.deepEqual(fillStatus("Fyld", 0, 3), { text: "Intet valgt. Fyldet kommer ikke på indkøbslisten.", warn: true });
    assert.equal(fillStatus("Sauce", 0, 2).text, "Intet valgt. Intet fra »Sauce« kommer på indkøbslisten.");
    assert.equal(chooseHeading("Fyld"), "Vælg fyld");
    assert.equal(chooseHeading("Sauce"), "Vælg sauce");
});

test("adjustGroups viser kun det valgte fra en vælg-selv-gruppe", () => {
    const d = savedPizza();
    const groups = adjustGroups(d, draftFromDetail(d));
    assert.deepEqual(groups.map((g) => g.group), ["Dej", "Til toppen", "Fyld"]);
    assert.deepEqual(groups[2].items.map((i) => i.line.name), ["skinke", "champignon"]);
});

test("portionsHint", () => {
    assert.equal(portionsHint(4, 2, "tirsdag"), "Til 4 portioner: 2 i dag og 2 rester tirsdag.");
    assert.equal(portionsHint(2, 2, ""), "Til 2 portioner.");
    assert.equal(portionsHint(1, 1, null), "Til 1 portion.");
});

test("staleText", () => {
    assert.equal(staleText({ kind: "REMOVE", name: "hvidløg" }), "Hvidløg fjernet. Bruges ikke.");
    assert.equal(staleText({ kind: "CHOOSE", name: "ananas" }), "Ananas valgt. Bruges ikke.");
});

// ---------- 409: kladden lagt ovenpå ----------

test("overlayDraft beholder brugerens ændringer, hvor linjen stadig findes, og resten står som findes ikke længere", () => {
    const old = pizza();
    const draft = draftFromDetail(old);
    const keys = lineKeys(old.ingredients);
    draft.lines[keys[4]].chosen = true; // skinke
    draft.lines[keys[3]].change = { amountText: "300", forPersons: 4 }; // mozzarella
    draft.lines[keys[2]].removed = true; // hvidløg
    draft.added.push({ id: "n1", text: "1 dåse majs", forPersons: 4, itemId: null, removed: false, view: { name: "majs" } });
    // Opskriften er rettet imens: hvidløg er væk, og mozzarella er nu i stk
    const now = pizza();
    now.ingredients = now.ingredients.filter((l) => l.name !== "hvidløg").map((l) => (l.ingredientId == null ? l : { ...l, ingredientId: l.ingredientId + 20 }));
    now.ingredients[2] = { ...now.ingredients[2], unit: "STK", amount: 2 };
    const merged = overlayDraft(old, draft, now);
    const newKeys = lineKeys(now.ingredients);
    assert.equal(merged.lines[newKeys[3]].chosen, true, "skinke er stadig valgt");
    assert.equal(merged.lines[newKeys[2]].change, null);
    assert.deepEqual(merged.dead.map((d) => d.text), ["Hvidløg fjernet. Bruges ikke.", "Revet mozzarella rettet til 300 g. Bruges ikke."]);
    assert.equal(merged.added.length, 1);
    assert.deepEqual(adjustmentsToSend(now, merged), [
        { kind: "CHOOSE", ingredientId: 25 },
        { kind: "ADD", text: "1 dåse majs", forPersons: 4 },
    ]);
});

test("overlayDraft starter forfra, når dagen har fået en anden ret", () => {
    const old = pizza();
    const draft = cloneDraft(draftFromDetail(old));
    draft.added.push({ id: "n1", text: "1 dåse majs", forPersons: 4, removed: false, view: { name: "majs" } });
    const other = pizza({ recipe: { id: 14, name: "Anden", servings: 4 } });
    assert.equal(overlayDraft(old, draft, other).added.length, 0);
});

// ---------- Fejl ----------

test("adjustmentError viser linjens navn ved serverens felt", () => {
    const labels = ["skinke", "skinke", "majs"];
    assert.equal(adjustmentError({ "adjustments[1].amountText": "Skriv et tal over 0, eller fjern linjen." }, labels),
        "Skinke: Skriv et tal over 0, eller fjern linjen.");
    assert.equal(adjustmentError({ adjustments: "Der er for mange ændringer på dagen." }, labels), "Der er for mange ændringer på dagen.");
    assert.equal(adjustmentError({ persons: "x" }, labels), null);
    assert.equal(adjustmentError(undefined, labels), null);
});

test("looksLikeLine kræver mængde og vare", () => {
    assert.ok(looksLikeLine("1 dåse majs"));
    assert.ok(looksLikeLine("½ citron"));
    assert.ok(!looksLikeLine("majs"));
    assert.ok(!looksLikeLine("2"));
    assert.ok(!looksLikeLine(""));
});

// ---------- Efter code review ----------

// Samme regel som IngredientParser.parseNumber (Java, ca. linje 818-880): punktum + præcis tre cifre efter 1-3 cifre,
// der ikke starter med 0, er tusindtal; komma er decimaltegn; ellers er punktum decimaltegn.
test("»1.250« og »1.000« er tusinder som i serverens parser, og mængden sendes normaliseret", () => {
    const a = parseAmountText("1.250");
    assert.deepEqual(a, { amountMin: null, amount: 1250 });
    assert.equal(amountTextOf(a.amountMin, a.amount), "1250");
    const b = parseAmountText("1.000");
    assert.deepEqual(b, { amountMin: null, amount: 1000 });
    assert.equal(amountTextOf(b.amountMin, b.amount), "1000");
    assert.deepEqual(parseAmountText("1,25"), { amountMin: null, amount: 1.25 });
    assert.equal(amountTextOf(null, 1.25), "1,25");
    assert.equal(parseAmountText("1.5").amount, 1.5, "punktum uden tre cifre er decimaltegn");
    assert.equal(parseAmountText("0.250").amount, 0.25, "starter med 0: decimaltegn");
    assert.equal(parseAmountText("1234.567").amount, 1234.567, "fire cifre før punktum: decimaltegn");
    assert.equal(parseAmountText("1.000.000").amount, 1000000);
    assert.equal(parseAmountText("1.250,5").amount, 1250.5);
    assert.deepEqual(parseAmountText("1.000-1.250"), { amountMin: 1000, amount: 1250 });
    assert.equal(parseAmountText("1 ½").amount, 1.5);
    assert.equal(parseAmountText("1/2").amount, 0.5);
    assert.equal(parseAmountText("1 1/2").amount, 1.5);
    assert.equal(parseAmountText("1/0"), null);
    assert.equal(amountTextOf(1.5, 2), "1,5-2");
});

test("sameAsRecipe sammenligner tal, ikke den afrundede tekst", () => {
    const d = pizza();
    const skinke = d.ingredients[4]; // 500 g til 4
    assert.ok(sameAsRecipe(d, skinke, { amountMin: null, amount: 500 }, 4));
    assert.ok(sameAsRecipe(d, skinke, { amountMin: null, amount: 750 }, 6));
    assert.ok(!sameAsRecipe(d, skinke, { amountMin: null, amount: 502 }, 4), "502 g vises som 500 g, men er en rettelse");
    assert.ok(!sameAsRecipe(d, skinke, { amountMin: 400, amount: 500 }, 4));
    const saved = savedPizza();
    assert.ok(sameAsRecipe(saved, saved.ingredients[4], { amountMin: null, amount: 500 }, 4), "opskriftens mængde, ikke den rettede");
});

test("adjustmentsToSend er null, når kun personerne ændres", () => {
    const d = savedPizza();
    const draft = draftFromDetail(d);
    assert.equal(displayTotal(d, 3), 5);
    assert.equal(adjustmentsToSend(d, draft), null);
    assert.deepEqual(withAdjustments({ method: "PUT", body: { persons: 3 } }, adjustmentsToSend(d, draft), 13),
        { method: "PUT", body: { persons: 3 } });
});

test("overlayDraft: den andens tilføjede linjer og fjernelser bliver, kladdens nye kommer oveni", () => {
    const old = savedPizza(); // majs tilføjet
    const draft = draftFromDetail(old);
    draft.added.push({ id: "n1", text: "1 pose rucola", forPersons: 4, itemId: null, removed: false, view: { name: "rucola" } });
    // Den anden har imens tilføjet oliven og fjernet salt
    const now = savedPizza();
    now.ingredients[1] = { ...now.ingredients[1], removed: true, counts: false };
    now.ingredients.push({ ...now.ingredients.at(-1), name: "oliven", rawText: "1 glas oliven", itemId: null });
    now.adjustments.splice(4, 0, { kind: "REMOVE", group: "Dej", name: "salt", stale: false });
    now.adjustments.push({ kind: "ADD", group: null, name: "oliven", text: "1 glas oliven", itemId: null, forPersons: 4, stale: false });
    const merged = overlayDraft(old, draft, now);
    assert.deepEqual(merged.added.map((a) => a.text), ["1 dåse majs", "1 glas oliven", "1 pose rucola"]);
    const sent = adjustmentsToSend(now, merged);
    assert.ok(sent.some((a) => a.kind === "REMOVE" && a.ingredientId === 2), "saltet, den anden fjernede, er stadig fjernet");
    assert.ok(sent.some((a) => a.text === "1 glas oliven"));
    assert.ok(sent.some((a) => a.text === "1 pose rucola"));
});

test("overlayDraft: brugerens Fjern på en gemt tilføjet linje gælder også i den nye version", () => {
    const old = savedPizza();
    const draft = draftFromDetail(old);
    draft.added[0].removed = true; // majs
    const merged = overlayDraft(old, draft, savedPizza());
    assert.equal(merged.added.length, 1);
    assert.equal(merged.added[0].removed, true);
    assert.ok(!adjustmentsToSend(savedPizza(), merged).some((a) => a.kind === "ADD"));
});

test("overlayDraft: en linje, kladden ikke har rørt, følger den nye version", () => {
    const old = pizza();
    const draft = draftFromDetail(old);
    const keys = lineKeys(old.ingredients);
    draft.lines[keys[4]].chosen = true;
    const now = pizza();
    now.ingredients[0] = { ...now.ingredients[0], removed: true, counts: false }; // den anden fjernede hvedemel
    const merged = overlayDraft(old, draft, now);
    assert.equal(merged.lines[keys[0]].removed, true);
    assert.equal(merged.lines[keys[4]].chosen, true);
});
