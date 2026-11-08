// Tests for src/main/resources/static/js/recipe-text.js (opskriftsformularens logik). Opdigtede data.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    splitTitle, sameName, ingredientLine, recipeToFields, applyLinks, previewGroups, whyText, unknownCount,
    countSummary, mergeNotes, buildRecipeRequest, namelessIndexes, validSourceUrl, mapFieldErrors,
    unlinkItems, itemErrorIndexes,
} from "../../main/resources/static/js/recipe-text.js";

const ing = (name, extra = {}) => ({
    rawText: name, splitFrom: null, group: null, amountMin: null, amount: null, unit: null, unitLabel: null,
    name, note: null, convertedFrom: null, itemId: null, itemName: null, isStaple: false, stepIndex: null, ...extra,
});

// ---------- Titelreglen ----------

test("titelreglen: »| 4 personer« giver navn og portioner", () => {
    assert.deepEqual(splitTitle("Testgryde | 4 personer"), { name: "Testgryde", servings: 4 });
    assert.deepEqual(splitTitle("  Testgryde|2  "), { name: "Testgryde", servings: 2 });
    assert.deepEqual(splitTitle("Testgryde | 1 person"), { name: "Testgryde", servings: 1 });
    assert.deepEqual(splitTitle("Testgryde | 6 pers."), { name: "Testgryde", servings: 6 });
    assert.deepEqual(splitTitle("Testgryde | 8 PORTIONER"), { name: "Testgryde", servings: 8 });
});

test("titelreglen: uden gyldigt antal er hele teksten navnet", () => {
    assert.deepEqual(splitTitle("Testgryde"), { name: "Testgryde", servings: null });
    assert.deepEqual(splitTitle("Testgryde | 0 personer"), { name: "Testgryde | 0 personer", servings: null });
    assert.deepEqual(splitTitle("Testgryde | 51 personer"), { name: "Testgryde | 51 personer", servings: null });
    assert.deepEqual(splitTitle("| 4 personer"), { name: "| 4 personer", servings: null });
    assert.deepEqual(splitTitle("Gryde | med ris"), { name: "Gryde | med ris", servings: null });
    assert.deepEqual(splitTitle(null), { name: "", servings: null });
});

test("titelreglen: kun det sidste »| N« tæller", () => {
    assert.deepEqual(splitTitle("Gryde | med ris | 3 personer"), { name: "Gryde | med ris", servings: 3 });
});

test("samme navn uden hensyn til store og små bogstaver", () => {
    assert.ok(sameName("Hvidløg", " hvidløg "));
    assert.ok(!sameName("Løg", "hvidløg"));
});

// ---------- Rediger: felterne genskabt ----------

test("ingredienslinjen får »lidt …«-delen tilbage, som parseren lagde i noten", () => {
    assert.equal(ingredientLine(ing("smør", { rawText: "100 g smør", note: "lidt ekstra" })), "100 g smør + lidt ekstra");
    assert.equal(ingredientLine(ing("smør", { rawText: "100 g smør", note: "kold, lidt ekstra" })),
        "100 g smør + lidt ekstra");
    // Noter, der står i linjen i forvejen, røres ikke
    assert.equal(ingredientLine(ing("salt", { rawText: "lidt salt", note: "lidt" })), "lidt salt");
    assert.equal(ingredientLine(ing("kartofler", { rawText: "ca. 500 g kartofler", note: "ca." })), "ca. 500 g kartofler");
    assert.equal(ingredientLine(ing("sukker", { rawText: "1 spsk sukker eller sirup", note: "eller sirup" })),
        "1 spsk sukker eller sirup");
});

test("en gemt opskrift giver grupper, nummererede trin og tips", () => {
    const recipe = {
        id: 7, name: "Testgryde", servings: 4, sourceUrl: "https://example.com/gryde", notes: "Kan fryses.",
        ingredients: [
            { ...ing("ris", { rawText: "Kogte ris" }), position: 3, group: "Desuden" },
            { ...ing("løg", { rawText: "1 løg" }), position: 0 },
            { ...ing("fløde", { rawText: "1 dl fløde" }), position: 1, group: "Sauce" },
            { ...ing("salt", { rawText: "salt" }), position: 2, group: "Sauce" },
        ],
        steps: [{ position: 1, text: "Kog saucen." }, { position: 0, text: "Hak løget." }],
    };
    assert.deepEqual(recipeToFields(recipe), {
        title: "Testgryde",
        servings: 4,
        sourceUrl: "https://example.com/gryde",
        ingredientsText: "1 løg\n\nSauce:\n1 dl fløde\nsalt\n\nDesuden:\nKogte ris",
        stepsText: "1. Hak løget.\n2. Kog saucen.",
        tipsText: "Kan fryses.",
    });
});

test("en tom opskrift giver tomme felter", () => {
    assert.deepEqual(recipeToFields({ name: "Tom ret", servings: 2, sourceUrl: null, notes: null }), {
        title: "Tom ret", servings: 2, sourceUrl: "", ingredientsText: "", stepsText: "", tipsText: "",
    });
});

// ---------- Forhåndsvisningen ----------

test("koblinger fra formularen sættes kun på ukendte varer med samme navn", () => {
    const links = new Map([["citrongræs", { itemId: 9, itemName: "Citrongræs", isStaple: false }]]);
    const known = ing("Citrongræs", { itemId: 3, itemName: "Andet" });
    const result = applyLinks([ing("citrongræs"), ing("CITRONGRÆS "), ing("lime"), known], links);
    assert.equal(result[0].itemId, 9);
    assert.equal(result[0].itemName, "Citrongræs");
    assert.equal(result[1].itemId, 9);
    assert.equal(result[2].itemId, null);
    assert.equal(result[3], known);
});

test("forhåndsvisningen grupperer og holder »+«-dele samlet med deres index", () => {
    const line = "2 fed hvidløg + 1 citrongræs";
    const list = [
        ing("svineskank", { group: "Kød" }),
        ing("hvidløg", { group: "Kød", splitFrom: line }),
        ing("citrongræs", { group: "Kød", splitFrom: line }),
        ing("kål", { group: "Salat" }),
    ];
    const groups = previewGroups(list);
    assert.equal(groups.length, 2);
    assert.equal(groups[0].group, "Kød");
    assert.equal(groups[0].entries.length, 2);
    assert.equal(groups[0].entries[1].splitFrom, line);
    assert.deepEqual(groups[0].entries[1].items.map((x) => x.index), [1, 2]);
    assert.deepEqual(groups[1].entries[0].items.map((x) => x.index), [3]);
});

test("ingredienser uden gruppe får en gruppe uden navn", () => {
    const groups = previewGroups([ing("salt"), ing("peber")]);
    assert.equal(groups.length, 1);
    assert.equal(groups[0].group, null);
    assert.equal(groups[0].entries.length, 2);
});

test("den grå linje: note, omregning, katalognavn og basisvare", () => {
    assert.equal(whyText(ing("soya", { amount: 1, unit: "DL", itemId: 2, itemName: "Sojasauce" })), "= Sojasauce");
    assert.equal(whyText(ing("hvidløg", { amount: 2, unitLabel: "fed", itemId: 4, itemName: "Hvidløg" })), "");
    assert.equal(whyText(ing("mayo", { amount: 120, unit: "ML", convertedFrom: "½ cup", itemId: 5, itemName: "Mayonnaise" })),
        "omregnet fra ½ cup · = Mayonnaise");
    assert.equal(whyText(ing("Vand", { note: "til at dække kødet", itemId: 1, itemName: "Vand", isStaple: true })),
        "til at dække kødet · uden mængde · basisvare, kommer ikke på listen");
    assert.equal(whyText(ing("Chiliflager")), "uden mængde");
});

test("antal læste og ukendte ingredienser", () => {
    const list = [ing("salt", { itemId: 1 }), ing("citrongræs"), ing("", { rawText: "1 cup" })];
    assert.equal(unknownCount(list), 1);
    assert.equal(countSummary(list), "3 ingredienser læst · 1 skal tjekkes");
    assert.equal(countSummary([ing("salt", { itemId: 1 })]), "1 ingrediens læst");
    assert.deepEqual(namelessIndexes(list), [2]);
});

// ---------- Gem ----------

test("tips fra feltet og fra fremgangsmåden lægges sammen", () => {
    assert.equal(mergeNotes(" Kan fryses. ", "Brug kold fløde."), "Kan fryses.\nBrug kold fløde.");
    assert.equal(mergeNotes("", null), null);
    assert.equal(mergeNotes("  ", "Tip"), "Tip");
});

test("forespørgslen sender det, forhåndsvisningen viser", () => {
    const parsed = {
        ingredients: [ing("løg", { rawText: "1 løg", amount: 1, unit: "STK", itemId: 3, itemName: "Løg", stepIndex: 0,
            splitFrom: "1 løg + salt", convertedFrom: null })],
        steps: [{ text: "Hak løget." }],
        notes: "Tip fra trinene",
    };
    assert.deepEqual(buildRecipeRequest({ name: " Testgryde ", servings: 4, sourceUrl: " ", tips: "" }, parsed), {
        name: "Testgryde",
        servings: 4,
        sourceUrl: null,
        notes: "Tip fra trinene",
        steps: [{ text: "Hak løget." }],
        ingredients: [{
            rawText: "1 løg", group: null, amountMin: null, amount: 1, unit: "STK", unitLabel: null, name: "løg",
            note: null, itemId: 3, stepIndex: 0,
        }],
    });
});

test("kildelinket skal være http(s) eller tomt", () => {
    assert.ok(validSourceUrl(""));
    assert.ok(validSourceUrl(" https://example.com/opskrift "));
    assert.ok(validSourceUrl("http://example.com"));
    assert.ok(!validSourceUrl("example.com/opskrift"));
    assert.ok(!validSourceUrl("javascript:alert(1)"));
    assert.ok(!validSourceUrl("https://example.com/med mellemrum"));
});

// ---------- Fejl fra serveren ----------

test("feltfejl fordeles på linjer, trin, felter og resten", () => {
    const mapped = mapFieldErrors({
        "ingredients[3].name": "Skriv ingrediensens navn.",
        "ingredients[3].rawText": "For lang.",
        "ingredients[10].stepIndex": "Trinnet findes ikke.",
        "steps[1].text": "Et trin må højst være 2.000 tegn.",
        name: "Skriv rettens navn.",
        notes: "For lange noter.",
        sourceUrl: "Linket skal starte med http:// eller https://.",
        ingredients: "Der må højst være 200 ingredienser.",
        ingredientsText: "For mange linjer.",
        unit: "Ugyldig værdi.",
    });
    assert.deepEqual(mapped.ingredients, {
        3: ["Skriv ingrediensens navn.", "For lang."],
        10: ["Trinnet findes ikke."],
    });
    assert.deepEqual(mapped.steps, { 1: ["Et trin må højst være 2.000 tegn."] });
    assert.deepEqual(mapped.fields, {
        name: "Skriv rettens navn.",
        tips: "For lange noter.",
        sourceUrl: "Linket skal starte med http:// eller https://.",
        ingredients: "Der må højst være 200 ingredienser.",
    });
    // Samme felt to gange: den første besked vises, den anden kommer i den generelle besked
    assert.deepEqual(mapped.general, ["For mange linjer.", "Ugyldig værdi."]);
});

test("ingen felter giver ingen fejl", () => {
    assert.deepEqual(mapFieldErrors(undefined), { ingredients: {}, steps: {}, fields: {}, general: [] });
});

// ---------- Kanttilfælde (QA trin 6b) ----------

test("titelreglen: grænser og varianter", () => {
    assert.deepEqual(splitTitle("Testgryde | 50"), { name: "Testgryde", servings: 50 });
    assert.deepEqual(splitTitle("Testgryde | 04"), { name: "Testgryde", servings: 4 });
    assert.deepEqual(splitTitle("Testgryde\t|\t4"), { name: "Testgryde", servings: 4 });
    assert.deepEqual(splitTitle("Testgryde | 4 personer\n"), { name: "Testgryde", servings: 4 });
    // Ikke et helt tal fra 1 til 50 med et kendt ord: hele teksten er navnet
    for (const title of ["Testgryde | 4,5 personer", "Testgryde | 2-4 personer", "Testgryde | 1000",
        "Testgryde | 4 voksne", "Testgryde | fire personer", "Testgryde (4 personer)"]) {
        assert.deepEqual(splitTitle(title), { name: title, servings: null }, title);
    }
});

test("titelreglen er hurtig, også med en lang titel", () => {
    const start = performance.now();
    splitTitle("a" + " ".repeat(300) + "|");
    splitTitle("x".repeat(300) + " | 4");
    assert.ok(performance.now() - start < 100);
});

test("feltstier, der ikke kan placeres ved en linje, kommer i den generelle besked", () => {
    const mapped = mapFieldErrors({
        "ingredients[3]": "En ingrediens mangler.",
        "ingredients[1].item.id": "Ugyldig.",
        "ingredients[x].name": "Ugyldig.",
        "ingredients[12].name": "Navnet må højst være 100 tegn.",
        "ingredients[12].rawText": "Ingrediensens tekst må højst være 200 tegn.",
    });
    assert.deepEqual(mapped.ingredients,
        { 12: ["Navnet må højst være 100 tegn.", "Ingrediensens tekst må højst være 200 tegn."] });
    assert.deepEqual(mapped.general, ["En ingrediens mangler.", "Ugyldig.", "Ugyldig."]);
});

test("en gruppe, der står to gange, vises samlet, men index peger stadig på den rigtige linje", () => {
    const groups = previewGroups([ing("løg", { group: "A" }), ing("fløde", { group: "B" }), ing("salt", { group: "A" })]);
    assert.deepEqual(groups.map((g) => [g.group, g.entries.flatMap((e) => e.items.map((x) => x.index))]),
        [["A", [0, 2]], ["B", [1]]]);
});

test("en ingrediens uden gruppe efter en gruppe kommer med i gruppen over den", () => {
    const fields = recipeToFields({
        ingredients: [
            { ...ing("løg", { rawText: "1 løg" }), position: 0, group: "Sauce" },
            { ...ing("salt", { rawText: "salt" }), position: 1, group: null },
        ],
    });
    assert.equal(fields.ingredientsText, "Sauce:\n1 løg\nsalt");
});

// Fundet af QA: "100 g smør + lidt ekstra, til formen" gemmes med noten "lidt ekstra, til formen". Hele noten
// fra »lidt« og til enden skal med tilbage, ellers forsvinder "til formen", når opskriften rettes og gemmes.
test("»+ lidt …«-delen med komma kommer helt med tilbage", () => {
    assert.equal(ingredientLine(ing("smør", { rawText: "100 g smør", note: "lidt ekstra, til formen" })),
        "100 g smør + lidt ekstra, til formen");
    assert.equal(ingredientLine(ing("smør", { rawText: "100 g smør, kold", note: "kold, en smule mere, til formen" })),
        "100 g smør, kold + en smule mere, til formen");
});

test("titelreglen: ekstra »|« før antallet fjernes fra navnet", () => {
    assert.deepEqual(splitTitle("Gryde || 4"), { name: "Gryde", servings: 4 });
    assert.deepEqual(splitTitle("Gryde | | 4 personer"), { name: "Gryde", servings: 4 });
});

test("en vare, serveren afviser, fjernes fra linjerne og koblingerne", () => {
    const links = new Map([
        ["citrongræs", { itemId: 9, itemName: "Citrongræs", isStaple: false }],
        ["lime", { itemId: 4, itemName: "Lime", isStaple: false }],
    ]);
    const list = [
        ing("citrongræs", { itemId: 9, itemName: "Citrongræs" }),
        ing("lime", { itemId: 4, itemName: "Lime" }),
        ing("Citrongræs", { itemId: 9, itemName: "Citrongræs" }),
    ];
    const indexes = itemErrorIndexes({ "ingredients[0].itemId": "Varen findes ikke.", "ingredients[1].name": "x" });
    assert.deepEqual(indexes, [0]);
    const result = unlinkItems(list, links, indexes);
    assert.equal(result[0].itemId, null);
    assert.equal(result[0].itemName, null);
    assert.equal(result[2].itemId, null);
    assert.equal(result[1].itemId, 4);
    assert.deepEqual([...links.keys()], ["lime"]);
    // En ny tolkning kobler den ikke igen
    assert.equal(applyLinks([ing("citrongræs")], links)[0].itemId, null);
});
