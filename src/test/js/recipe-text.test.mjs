// Tests for src/main/resources/static/js/recipe-text.js (opskriftsformularens logik). Opdigtede data.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    splitTitle, sameName, ingredientLine, recipeToFields, applyLinks, previewGroups, whyText, unknownCount,
    countSummary, mergeNotes, buildRecipeRequest, namelessIndexes, validSourceUrl, mapFieldErrors,
    unlinkItems, itemErrorIndexes, ingredientKeys, stepKeys, applyStepOverrides, setStepLink, overridesFromSaved,
    stepPickerOptions, fieldsHaveText, splitToFields, splitResultText, skippedSummary, stepIndexesOf, firstStepIndex,
    stepNumbersText, savedLinks, linkTo, linkAlias, suggestedItem,
    CHOOSE_MARK, groupHeading, headingParts, setChooseMark, showsChooseSwitch, chooseHelp, CHOOSE_NOT_FOUND,
} from "../../main/resources/static/js/recipe-text.js";

const ing = (name, extra = {}) => ({
    rawText: name, splitFrom: null, group: null, amountMin: null, amount: null, unit: null, unitLabel: null,
    name, note: null, convertedFrom: null, itemId: null, itemName: null, isStaple: false, stepIndexes: [], ...extra,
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

test("koblinger fra formularen gælder alle linjer med samme navn og vinder over parseren", () => {
    const links = new Map([["citrongræs", { itemId: 9, itemName: "Citrongræs", isStaple: false }]]);
    const parsedOther = ing("Citrongræs", { itemId: 3, itemName: "Andet", matchedAliasId: 30, matchedAlias: "citrongræs" });
    const result = applyLinks([ing("citrongræs"), ing("CITRONGRÆS "), ing("lime"), parsedOther], links);
    assert.equal(result[0].itemId, 9);
    assert.equal(result[0].itemName, "Citrongræs");
    assert.equal(result[1].itemId, 9);
    assert.equal(result[2].itemId, null);
    assert.equal(result[3].itemId, 9);
    assert.equal(result[3].matchedAliasId, null); // aliasset peger på den anden vare
    assert.equal(result[3].parserItem.itemId, 3);
});

test("parseren og koblingen er enige: linjen er uændret og beholder parserens alias", () => {
    const parsed = ing("fløde", { itemId: 14, itemName: "Piskefløde", matchedAliasId: 20, matchedAlias: "fløde" });
    const links = new Map([["fløde", { itemId: 14, itemName: "Piskefløde", isStaple: false }]]);
    assert.equal(applyLinks([parsed], links)[0], parsed);
});

test("»Ikke en vare i kataloget« gør linjen ukendt og husker parserens vare som forslag", () => {
    const parsed = ing("fløde", { itemId: 14, itemName: "Piskefløde", matchedAliasId: 20, matchedAlias: "fløde" });
    const links = new Map([["fløde", { itemId: null }]]);
    const [line] = applyLinks([parsed], links);
    assert.equal(line.itemId, null);
    assert.equal(line.itemName, null);
    assert.equal(line.matchedAliasId, null);
    assert.equal(unknownCount([line]), 1);
    assert.deepEqual(suggestedItem(line), {
        itemId: 14, itemName: "Piskefløde", isStaple: false, matchedAliasId: 20, matchedAlias: "fløde",
    });
    // Igen på samme liste (fx efter et klik): forslaget er der stadig
    assert.equal(suggestedItem(applyLinks([line], links)[0]).itemId, 14);
    // En ukendt linje uden parsermatch har intet forslag
    assert.equal(suggestedItem(applyLinks([ing("fløde")], links)[0]), null);
});

test("skift vare to gange: forslaget er stadig parserens vare, og tilbage til den giver dens alias", () => {
    const parsed = ing("fløde", { itemId: 14, itemName: "Piskefløde", matchedAliasId: 20, matchedAlias: "fløde" });
    const links = new Map([["fløde", linkTo({ id: 15, name: "Madlavningsfløde", isStaple: false })]]);
    let [line] = applyLinks([parsed], links);
    assert.equal(line.itemId, 15);
    assert.equal(linkAlias(line), null); // kun i denne opskrift
    links.set("fløde", { itemId: null });
    [line] = applyLinks([line], links);
    assert.equal(suggestedItem(line).itemId, 14);
    links.set("fløde", linkTo({ id: 14, name: "Piskefløde", isStaple: false }));
    [line] = applyLinks([line], links);
    assert.deepEqual(linkAlias(line), { id: 20, alias: "fløde", itemId: 14 });
});

test("en kobling med et nyt alias kan flyttes igen, før teksten tolkes igen", () => {
    const links = new Map([["citrongræs", linkTo({ id: 9, name: "Citrongræs blade", isStaple: true }, { id: 77, alias: "citrongræs" })]]);
    const [line] = applyLinks([ing("citrongræs")], links);
    assert.equal(line.isStaple, true);
    assert.deepEqual(linkAlias(line), { id: 77, alias: "citrongræs", itemId: 9 });
    assert.equal(linkAlias(ing("smør", { itemId: 2, itemName: "Smør" })), null); // varens eget navn
});

test("gemte koblinger: koblede linjer og linjer uden vare, så en fjernet kobling holder ved genåbning", () => {
    const links = savedLinks({
        ingredients: [
            { name: "Fløde", itemId: 14, itemName: "Piskefløde", isStaple: false },
            { name: "smør", itemId: null },
            { name: "", itemId: null },
        ],
    });
    assert.deepEqual([...links.keys()], ["fløde", "smør"]);
    assert.equal(links.get("smør").itemId, null);
    const result = applyLinks([ing("smør", { itemId: 2, itemName: "Smør" }), ing("fløde", { itemId: 16, itemName: "Anden fløde" })], links);
    assert.equal(result[0].itemId, null);
    assert.equal(suggestedItem(result[0]).itemName, "Smør");
    assert.equal(result[1].itemId, 14);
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
        ingredients: [ing("løg", { rawText: "1 løg", amount: 1, unit: "STK", itemId: 3, itemName: "Løg", stepIndexes: [1, 0, 1],
            splitFrom: "1 løg + salt", convertedFrom: null })],
        steps: [{ text: "Hak løget." }, { text: "Steg løget." }],
        notes: "Tip fra trinene",
    };
    assert.deepEqual(buildRecipeRequest({ name: " Testgryde ", servings: 4, sourceUrl: " ", tips: "" }, parsed), {
        name: "Testgryde",
        servings: 4,
        sourceUrl: null,
        notes: "Tip fra trinene",
        steps: [{ text: "Hak løget." }, { text: "Steg løget." }],
        ingredients: [{
            rawText: "1 løg", group: null, amountMin: null, amount: 1, unit: "STK", unitLabel: null, name: "løg",
            note: null, itemId: 3, stepIndexes: [0, 1], componentRecipeId: null, choosable: false,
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
        "ingredients[10].stepIndexes": "Trinnet findes ikke.",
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
    // Et forslag om den afviste vare forsvinder også
    const suggested = { ...ing("citrongræs"), parserItem: { itemId: 9, itemName: "Citrongræs" } };
    assert.equal(suggestedItem(unlinkItems([suggested, list[0]], new Map(), [1])[0]), null);
});

// ---------- Trinkoblinger rettet i hånden (trin 6c), en ingrediens ved flere trin ----------

const steps3 = [{ text: "Brun kødet." }, { text: "Kog saucen." }, { text: "Server med ris." }];
const parsedLinks = () => [
    ing("400 g kød", { name: "kød", stepIndexes: [0] }),
    ing("1 dl fløde", { name: "fløde", group: "Sauce", stepIndexes: [1] }),
    ing("2 dl ris", { name: "ris", stepIndexes: [2] }),
    ing("salt", { name: "salt", stepIndexes: [] }),
];
const linksOf = (list) => list.map((i) => i.stepIndexes);

test("trinkoblinger: nøgler skelner gruppe og ens linjer", () => {
    const keys = ingredientKeys([ing("salt"), ing("salt", { group: "Sauce" }), ing("salt")]);
    assert.equal(new Set(keys).size, 3);
    assert.deepEqual(ingredientKeys([ing(" salt ")]), ingredientKeys([ing("salt")]));
    const sk = stepKeys([{ text: "Rør." }, { text: "Rør." }]);
    assert.notEqual(sk[0], sk[1]);
});

test("trinkoblinger: stepIndexesOf sorterer, fjerner dubletter og tåler manglende felt", () => {
    assert.deepEqual(stepIndexesOf({ stepIndexes: [2, 0, 2] }), [0, 2]);
    assert.deepEqual(stepIndexesOf({ stepIndexes: null }), []);
    assert.deepEqual(stepIndexesOf({}), []);
    assert.deepEqual(stepIndexesOf({ stepIndexes: [1, "2", null, 1.5] }), [1]);
    assert.equal(firstStepIndex({ stepIndexes: [3, 1] }), 1);
    assert.equal(firstStepIndex({ stepIndexes: [] }), null);
});

test("trinkoblinger: tilføj en ingrediens til et trin mere, og fjern den fra ét trin", () => {
    const overrides = new Map();
    let list = setStepLink(parsedLinks(), steps3, overrides, 1, 2, true); // fløde også i "Server med ris."
    assert.deepEqual(list[1].stepIndexes, [1, 2]);
    list = setStepLink(list, steps3, overrides, 1, 1, false);            // fløde fjernet fra "Kog saucen."
    assert.deepEqual(list[1].stepIndexes, [2]);
    list = setStepLink(list, steps3, overrides, 0, 0, false);            // kød fra sit eneste trin
    assert.deepEqual(list[0].stepIndexes, []);
    assert.equal(overrides.size, 3);
    // Ugyldigt trin eller ingen ændring rører intet
    assert.equal(setStepLink(list, steps3, overrides, 2, 9, true), list);
    assert.equal(setStepLink(list, steps3, overrides, 2, 2, true), list);
    assert.equal(overrides.size, 3);
});

test("trinkoblinger: rettelser overlever en ny tolkning, når anden tekst ændres", () => {
    const overrides = new Map();
    let list = setStepLink(parsedLinks(), steps3, overrides, 1, 2, true); // fløde også i trin 3
    list = setStepLink(list, steps3, overrides, 3, 0, true);              // salt til trin 1
    list = setStepLink(list, steps3, overrides, 0, 0, false);             // kød fra trin 1
    // Ny tolkning: et trin er tilføjet foran, og en ny ingrediens er kommet til
    const steps = [{ text: "Tænd ovnen." }, ...steps3];
    const reparsed = [
        ing("1 løg", { name: "løg", stepIndexes: [0] }),
        ...parsedLinks().map((i) => ({ ...i, stepIndexes: i.stepIndexes.map((s) => s + 1) })),
    ];
    const { ingredients, overrides: kept } = applyStepOverrides(reparsed, steps, overrides);
    assert.deepEqual(linksOf(ingredients), [[0], [], [2, 3], [3], [1]]);
    assert.equal(kept.size, 3);
});

test("trinkoblinger: ændret linje eller trintekst dropper rettelsen, og parserens kobling gælder", () => {
    const overrides = new Map();
    let list = setStepLink(parsedLinks(), steps3, overrides, 1, 2, true); // fløde også i "Server med ris."
    list = setStepLink(list, steps3, overrides, 2, 2, false);             // ris fra "Server med ris."
    const changedSteps = [steps3[0], steps3[1], { text: "Server med kogte ris." }];
    const { ingredients, overrides: kept } = applyStepOverrides(parsedLinks(), changedSteps, overrides);
    assert.deepEqual(linksOf(ingredients), [[0], [1], [2], []]);
    assert.equal(kept.size, 0);   // ingen passede denne gang …
    assert.equal(overrides.size, 2); // … men de slettes ikke

    const changedLine = parsedLinks().map((i) => (i.name === "fløde" ? { ...i, rawText: "2 dl fløde" } : i));
    const again = new Map();
    setStepLink(parsedLinks(), steps3, again, 1, 2, true);
    const result = applyStepOverrides(changedLine, steps3, again);
    assert.deepEqual(result.ingredients[1].stepIndexes, [1]);
    assert.equal(result.overrides.size, 0);
});

test("trinkoblinger: en fjernet kobling gælder kun det trin, den blev fjernet fra", () => {
    const overrides = new Map();
    setStepLink(parsedLinks(), steps3, overrides, 0, 0, false); // kød fra trin 1
    const reparsed = parsedLinks().map((i) => (i.name === "kød" ? { ...i, stepIndexes: [0, 2] } : i));
    const { ingredients } = applyStepOverrides(reparsed, steps3, overrides);
    assert.deepEqual(ingredients[0].stepIndexes, [2]);
});

test("trinkoblinger: gemt opskrift genåbnet beholder sine koblinger, ikke parserens", () => {
    const recipe = {
        steps: [{ position: 1, text: "Kog saucen." }, { position: 0, text: "Brun kødet." }, { position: 2, text: "Server med ris." }],
        ingredients: [
            { position: 0, group: null, rawText: "400 g kød", stepIndexes: [] },          // fjernet i hånden
            { position: 3, group: "Sauce", rawText: "1 dl fløde", stepIndexes: [2] },     // flyttet
            { position: 1, group: null, rawText: "2 dl ris", stepIndexes: [2, 0] },       // et trin mere
            { position: 2, group: null, rawText: "salt", stepIndexes: [0] },              // tilføjet
        ],
    };
    const parsed = { steps: steps3, ingredients: parsedLinks() };
    const overrides = overridesFromSaved(recipe, parsed);
    assert.equal(overrides.size, 5); // kød fra 1, fløde fra 2 og til 3, ris til 1, salt til 1
    const { ingredients } = applyStepOverrides(parsed.ingredients, parsed.steps, overrides);
    assert.deepEqual(linksOf(ingredients), [[], [2], [0, 2], [0]]);
    // Og det, der gemmes igen, er det samme
    assert.deepEqual(buildRecipeRequest({ name: "x", servings: 4 }, { ...parsed, ingredients, notes: null })
        .ingredients.map((i) => i.stepIndexes), [[], [2], [0, 2], [0]]);
});

test("trinkoblinger: gemt opskrift, hvor parseren er enig, giver ingen rettelser", () => {
    // Realistisk rækkefølge: linjer uden gruppe før gruppen, sådan som formularen skriver dem
    const [kod, flode, ris, salt] = parsedLinks();
    const ingredients = [kod, ris, salt, { ...flode, stepIndexes: [1, 2] }];
    const recipe = {
        steps: steps3.map((s, position) => ({ ...s, position })),
        ingredients: ingredients.map((i, position) => ({ ...i, position })),
    };
    assert.equal(overridesFromSaved(recipe, { steps: steps3, ingredients }).size, 0);
    // Kontrol: testen kan fejle. Får én gemt linje et trin mere, bliver det til én rettelse
    const more = { ...recipe, ingredients: recipe.ingredients.map((i) => (i === recipe.ingredients[1] ? { ...i, stepIndexes: [0, 2] } : i)) };
    assert.equal(overridesFromSaved(more, { steps: steps3, ingredients }).size, 1);
});

test("trinkoblinger: valgene under »+ Tilføj« er ingredienser uden trin først, så dem fra andre trin", () => {
    const list = [...parsedLinks(), ing("1 cup", { name: null }), ing("vand", { stepIndexes: [0, 1] })];
    const { free, elsewhere } = stepPickerOptions(list, 1);
    assert.deepEqual(free.map((o) => o.ingredient.name), ["salt"]);
    // Fløde står allerede ved trin 2, og vand ved trin 1 og 2; de er ikke valg
    assert.deepEqual(elsewhere.map((o) => o.index), [0, 2]);
    assert.equal(stepNumbersText([1]), "trin 2");
    assert.equal(stepNumbersText([0, 2]), "trin 1 og 3");
    assert.equal(stepNumbersText([0, 1, 3]), "trin 1, 2 og 4");
});

test("trinkoblinger: en rettelse gælder igen, når præcis samme trintekst kommer tilbage", () => {
    const overrides = new Map();
    setStepLink(parsedLinks(), steps3, overrides, 1, 2, true); // fløde også i "Server med ris."
    const changed = [steps3[0], steps3[1], { text: "Server med kogte ris." }];
    assert.deepEqual(applyStepOverrides(parsedLinks(), changed, overrides).ingredients[1].stepIndexes, [1]);
    assert.deepEqual(applyStepOverrides(parsedLinks(), steps3, overrides).ingredients[1].stepIndexes, [1, 2]);
});

test("trinkoblinger: genåbnet linje uden gruppe efter en gruppe beholder sin gemte kobling", () => {
    const recipe = {
        steps: [{ position: 0, text: "Kog kartoflerne." }, { position: 1, text: "Rør sovsen." }, { position: 2, text: "Server." }],
        ingredients: [
            { position: 0, group: "Sovs", rawText: "2 dl fløde", stepIndexes: [1] },
            { position: 1, group: null, rawText: "1 kg kartofler", stepIndexes: [2] },
        ],
    };
    // recipeToFields skriver kartoflerne under "Sovs:", så parseren giver dem gruppen Sovs
    const parsed = {
        steps: recipe.steps.map(({ text }) => ({ text })),
        ingredients: [
            ing("2 dl fløde", { name: "fløde", group: "Sovs", stepIndexes: [1] }),
            ing("1 kg kartofler", { name: "kartofler", group: "Sovs", stepIndexes: [0] }),
        ],
    };
    const overrides = overridesFromSaved(recipe, parsed);
    assert.deepEqual(linksOf(applyStepOverrides(parsed.ingredients, parsed.steps, overrides).ingredients), [[1], [2]]);
});

test("trinkoblinger: et gemt trin, der er væk, springes over, men de andre trin følger det gemte", () => {
    const recipe = {
        steps: [{ position: 0, text: "Brun kødet." }, { position: 1, text: "Et trin, der er væk." }],
        ingredients: [{ position: 0, group: null, rawText: "400 g kød", stepIndexes: [1] }],
    };
    // Kødet var ikke koblet til "Brun kødet." i den gemte opskrift, så parserens kobling dér fjernes
    const parsed = { steps: [{ text: "Brun kødet." }], ingredients: [ing("400 g kød", { stepIndexes: [0] })] };
    const overrides = overridesFromSaved(recipe, parsed);
    assert.equal(overrides.size, 1);
    assert.deepEqual(linksOf(applyStepOverrides(parsed.ingredients, parsed.steps, overrides).ingredients), [[]]);
});

test("trinkoblinger: gemte par holder for trin, der findes; et forsvundet trin rører ikke de andre", () => {
    const recipe = {
        steps: [{ position: 0, text: "Hak løget." }, { position: 1, text: "Steg løget." }, { position: 2, text: "Pynt." }],
        ingredients: [
            { position: 0, group: null, rawText: "1 løg", stepIndexes: [0, 1, 2] },  // også "Pynt." i hånden
            { position: 1, group: null, rawText: "salt", stepIndexes: [] },         // fjernet i hånden
        ],
    };
    // "Pynt." er slettet, og et nyt trin er kommet til; parseren kobler løget til begge løgtrin og det nye trin
    const parsed = {
        steps: qaSteps("Hak løget.", "Steg løget.", "Server løget med salt."),
        ingredients: [ing("1 løg", { stepIndexes: [0, 1, 2] }), ing("salt", { stepIndexes: [1, 2] })],
    };
    const overrides = overridesFromSaved(recipe, parsed);
    const { ingredients } = applyStepOverrides(parsed.ingredients, parsed.steps, overrides);
    // Løget: trin 1 og 2 som gemt, det nye trin som parseren. Salt: fjernet fra "Steg løget." som gemt, nyt trin som parseren
    assert.deepEqual(linksOf(ingredients), [[0, 1, 2], [2]]);
    assert.equal(overrides.size, 1);
});

// ---------- QA 6c: tilfælde fundet med den rigtige parser (opdigtede data) ----------

const qaSteps = (...texts) => texts.map((text) => ({ text }));

test("trinkoblinger (QA): et nyt trin før det koblede flytter rettelsen med trinnets tekst", () => {
    const before = qaSteps("Hak løg.", "Brun kødet.", "Tilsæt tomaterne.");
    const parsedIngredients = [ing("500 g kød", { stepIndexes: [1] }), ing("1 løg", { stepIndexes: [0] })];
    const overrides = new Map();
    let ingredients = setStepLink(parsedIngredients, before, overrides, 0, 2, true); // kød også -> "Tilsæt tomaterne."
    ingredients = setStepLink(ingredients, before, overrides, 1, 0, false);          // løg fjernet fra "Hak løg."
    assert.deepEqual(linksOf(ingredients), [[1, 2], []]);

    const after = qaSteps("Tænd ovnen.", "Hak løg.", "Brun kødet.", "Tilsæt tomaterne.");
    const reparsed = [ing("500 g kød", { stepIndexes: [2] }), ing("1 løg", { stepIndexes: [1] })];
    const applied = applyStepOverrides(reparsed, after, overrides);
    assert.deepEqual(linksOf(applied.ingredients), [[2, 3], []]);
    assert.equal(applied.overrides.size, 2);
});

test("trinkoblinger (QA): ens trintekster skelnes med nummer, og det sidste forsvinder først", () => {
    const steps = qaSteps("Rør rundt.", "Rør rundt.");
    const overrides = new Map();
    const ingredients = setStepLink([ing("1 tsk salt"), ing("1 tsk peber")], steps, overrides, 1, 1, true);
    assert.deepEqual(linksOf(ingredients), [[], [1]]);
    // Det ene "Rør rundt." slettes: nøglen "2. Rør rundt." passer ikke længere, og parserens kobling gælder
    const applied = applyStepOverrides([ing("1 tsk salt"), ing("1 tsk peber")], qaSteps("Rør rundt."), overrides);
    assert.deepEqual(linksOf(applied.ingredients), [[], []]);
    assert.equal(applied.overrides.size, 0);
});

test("trinkoblinger (QA): genåbnet opskrift med ændret trintekst: det ændrede trin følger parseren, resten det gemte", () => {
    const recipe = {
        steps: [{ position: 0, text: "Brun kødet." }, { position: 1, text: "Kog saucen." }],
        ingredients: [{ position: 0, group: null, rawText: "400 g kød", stepIndexes: [1] }],
    };
    const parsed = {
        steps: qaSteps("Brun kødet.", "Kog saucen i 20 min."),
        ingredients: [ing("400 g kød", { stepIndexes: [0, 1] })],
    };
    const overrides = overridesFromSaved(recipe, parsed);
    // "Brun kødet." er uændret, og kødet var ikke koblet dér; "Kog saucen i 20 min." er nyt, så parserens kobling gælder
    assert.equal(overrides.size, 1);
    assert.deepEqual(linksOf(applyStepOverrides(parsed.ingredients, parsed.steps, overrides).ingredients), [[1]]);
});

test("trinkoblinger (QA): setStepLink uden for trinene eller uden ændring rører intet", () => {
    const steps = qaSteps("Brun kødet.");
    const list = [ing("400 g kød", { stepIndexes: [0] }), ing("salt")];
    const overrides = new Map();
    assert.equal(setStepLink(list, steps, overrides, 0, 1, true), list);
    assert.equal(setStepLink(list, steps, overrides, 0, -1, true), list);
    assert.equal(setStepLink(list, steps, overrides, 0, null, false), list);
    assert.equal(setStepLink(list, steps, overrides, 1, 0, false), list); // har intet trin at blive fjernet fra
    assert.equal(setStepLink(list, steps, overrides, 9, 0, true), list);
    assert.equal(overrides.size, 0);
});

test("trinkoblinger (QA): applyStepOverrides ændrer ikke de ingredienser, den får", () => {
    const steps = qaSteps("Brun kødet.", "Server.");
    const list = [ing("400 g kød", { stepIndexes: [0] })];
    const overrides = new Map();
    setStepLink(list, steps, overrides, 0, 1, true);
    const frozen = JSON.stringify(list);
    const { ingredients } = applyStepOverrides(list, steps, overrides);
    assert.deepEqual(ingredients[0].stepIndexes, [0, 1]);
    assert.equal(JSON.stringify(list), frozen);
});

// ---------- Indsæt hele teksten (trin 6g) ----------

test("indsæt: felter med tekst giver en bekræftelse, tomme felter gør ikke", () => {
    assert.equal(fieldsHaveText({ name: " ", ingredientsText: "", stepsText: "\n", tips: null }), false);
    assert.equal(fieldsHaveText({ name: "", ingredientsText: "1 løg", stepsText: "", tips: "" }), true);
    assert.equal(fieldsHaveText({ name: "Testgryde", ingredientsText: "", stepsText: "", tips: "" }), true);
});

test("indsæt: svaret fra split bliver til felterne, og portioner uden for 1-50 ignoreres", () => {
    assert.deepEqual(splitToFields({
        name: "Testgryde", servings: 4, ingredientsText: "1 løg", stepsText: "1. Hak.", notes: "Kan fryses.",
        skippedLines: ["Gem den her"],
    }), { name: "Testgryde", servings: 4, ingredientsText: "1 løg", stepsText: "1. Hak.", tipsText: "Kan fryses." });
    const empty = splitToFields({ name: null, servings: 99, ingredientsText: "", stepsText: "", notes: null });
    assert.deepEqual(empty, { name: "", servings: 4, ingredientsText: "", stepsText: "", tipsText: "" });
    assert.equal(splitToFields({ servings: 2.5 }, 4).servings, 4);
});

test("indsæt: en ny tekst uden portioner nulstiller til standard, ikke til de forrige portioner", () => {
    assert.equal(splitToFields({ servings: null }, 4).servings, 4);
    assert.equal(splitToFields({ servings: 6 }, 4).servings, 6);
});

test("indsæt: beskeden efter opdelingen", () => {
    assert.equal(splitResultText(22, 8), "Teksten er delt op i 22 ingredienser og 8 trin. Tjek felterne og tolkningen.");
    assert.equal(splitResultText(1, 1), "Teksten er delt op i 1 ingrediens og 1 trin. Tjek felterne og tolkningen.");
    assert.match(splitResultText(0, 3), /ingen ingredienser/);
    assert.match(splitResultText(3, 0), /ingen trin/);
    assert.match(splitResultText(0, 0), /kunne ikke finde/);
    assert.equal(skippedSummary(1), "1 linje før opskriften er sprunget over");
    assert.equal(skippedSummary(3), "3 linjer før opskriften er sprunget over");
});

// ---------- Del-opskrifter (trin 6i) ----------

import {
    isComponent, possessive, componentStepNote, isUnmatchedPortion, unmatchedPortionText, isSelfComponent,
} from "../../main/resources/static/js/recipe-text.js";

const comp = (written, id, recipeName, extra = {}) => ing(written, {
    rawText: `1 portion ${written}`, amount: 1, unitLabel: "portion", componentRecipeId: id,
    componentRecipeName: recipeName, ...extra,
});

test("del-opskrift: buildRecipeRequest sender componentRecipeId, men ikke på en linje koblet til en vare", () => {
    const parsed = {
        ingredients: [comp("testsauce", 9, "Testsauce", { stepIndexes: [0] }), ing("løg", { itemId: 3 }),
            comp("testdip", 10, "Testdip", { itemId: 4 })],
        steps: [{ text: "Lav saucen." }],
        notes: null,
    };
    const body = buildRecipeRequest({ name: "Testskål", servings: 4, sourceUrl: "", tips: "" }, parsed);
    assert.equal(body.ingredients[0].componentRecipeId, 9);
    assert.equal(body.ingredients[0].amount, 1);
    assert.equal(body.ingredients[0].unitLabel, "portion");
    assert.deepEqual(body.ingredients[0].stepIndexes, [0]);
    assert.equal(body.ingredients[1].componentRecipeId, null);
    assert.equal(body.ingredients[2].componentRecipeId, null);
    assert.equal(body.ingredients[2].itemId, 4);
});

test("del-opskrift: genåbnet skrives linjen med del-opskriftens navn nu, så den findes igen", () => {
    assert.equal(ingredientLine(comp("testsovs", 9, "Testsauce med chili")), "1 portion Testsauce med chili");
    assert.equal(ingredientLine(comp("testsauce", 9, "Testsauce", { amount: 0.5 })), "½ portion Testsauce");
    assert.equal(ingredientLine(comp("testsauce", 9, "Testsauce", { amount: 2 })), "2 portioner Testsauce");
    assert.equal(ingredientLine(comp("testsauce", 9, "Testsauce", { amount: "1.5", note: "uden chili" })),
        "1½ portioner Testsauce, uden chili");
    const fields = recipeToFields({
        name: "Testskål", servings: 4,
        ingredients: [
            { ...ing("ris", { amount: 250, unit: "G", rawText: "250 g ris" }), position: 0, group: "Til skålene" },
            { ...comp("testsovs", 9, "Testsauce"), position: 1, group: "Til skålene" },
        ],
        steps: [],
    });
    assert.equal(fields.ingredientsText, "Til skålene:\n250 g ris\n1 portion Testsauce");
});

test("del-opskrift: tæller ikke som »skal tjekkes«, undtagen når retten bruger sig selv", () => {
    const list = [comp("testsauce", 9, "Testsauce"), ing("pikantsauce", { unitLabel: "portion", amount: 1 }), ing("løg", { itemId: 3 })];
    assert.equal(unknownCount(list), 1);
    assert.equal(countSummary(list), "3 ingredienser læst · 1 skal tjekkes");
    assert.equal(countSummary(list, 9), "3 ingredienser læst · 2 skal tjekkes");
    assert.equal(countSummary([comp("testsauce", 9, "Testsauce")], 12), "1 ingrediens læst");
    assert.ok(isSelfComponent(comp("testskål", 12, "Testskål"), 12));
    assert.ok(!isSelfComponent(comp("testskål", 12, "Testskål"), null));
});

test("del-opskrift: varekoblinger rører den ikke, og den gemmes ikke som en linje uden vare", () => {
    const links = new Map([["testsauce", { itemId: 5, itemName: "Testsauce på glas", isStaple: false }]]);
    const [line] = applyLinks([comp("testsauce", 9, "Testsauce")], links);
    assert.equal(line.itemId, null);
    assert.equal(line.componentRecipeId, 9);
    const saved = savedLinks({ ingredients: [comp("testsauce", 9, "Testsauce"), ing("løg")] });
    assert.ok(!saved.has("testsauce"));
    assert.deepEqual(saved.get("løg"), { itemId: null });
    assert.ok(isComponent(line));
});

test("del-opskrift: en »portion«-linje uden opskrift får en tekst om navnet", () => {
    assert.ok(isUnmatchedPortion(ing("pikantsauce", { unitLabel: "portion", amount: 1 })));
    assert.ok(!isUnmatchedPortion(comp("testsauce", 9, "Testsauce")));
    assert.ok(!isUnmatchedPortion(ing("pikantsauce", { unitLabel: "portion", amount: 1, itemId: 2 })));
    assert.ok(!isUnmatchedPortion(ing("løg", { unitLabel: "fed" })));
    assert.equal(unmatchedPortionText("pikantsauce"),
        "Ingen opskrift hedder »pikantsauce«. Ret navnet, så det står som på opskriften, eller vælg en vare.");
});

test("del-opskrift: noten om, hvor trinene havner, i ejefald", () => {
    assert.equal(possessive("Testsauce"), "Testsauces");
    assert.equal(possessive("Testtacos"), "Testtacos'");
    assert.equal(componentStepNote("Testdip"), "Testdips trin kommer lige efter dette trin.");
});

test("del-opskrift: den gemte trinkobling holder, når linjen skrives med det nye navn", () => {
    const recipe = {
        ingredients: [{ ...comp("testsovs", 9, "Testsauce", { rawText: "1 portion testsovs" }), position: 0, stepIndexes: [1] }],
        steps: [{ position: 0, text: "Kog risene." }, { position: 1, text: "Server." }],
    };
    // Parseren kobler den nye linje til trin 1, men den var gemt på trin 2
    const parsed = {
        ingredients: [comp("Testsauce", 9, "Testsauce", { rawText: "1 portion Testsauce", stepIndexes: [0] })],
        steps: [{ text: "Kog risene." }, { text: "Server." }],
    };
    const overrides = overridesFromSaved(recipe, parsed);
    assert.deepEqual(applyStepOverrides(parsed.ingredients, parsed.steps, overrides).ingredients[0].stepIndexes, [1]);
});

// ---------- QA trin 6i ----------

import {
    isUnmatchedPortion as qaIsUnmatchedPortion, isIntervalComponent, INTERVAL_COMPONENT_TEXT,
    savedComponents, applySavedComponents,
} from "../../main/resources/static/js/recipe-text.js";

test("del-opskrift (QA): »1–2 portioner peanutsauce« er et interval, ikke et ukendt opskriftsnavn", () => {
    // Parseren finder nu opskriften også med interval (IngredientParseService) og kobler ikke varen
    const line = comp("peanutsauce", 9, "Peanutsauce", { rawText: "1-2 portioner peanutsauce", amountMin: 1, amount: 2 });
    assert.equal(qaIsUnmatchedPortion(line), false);
    assert.ok(isIntervalComponent(line));
    assert.ok(!isIntervalComponent(comp("peanutsauce", 9, "Peanutsauce")));
    assert.equal(INTERVAL_COMPONENT_TEXT, "En del-opskrift kan ikke have et interval. Skriv fx »1 portion«.");
    // Den tæller som »skal tjekkes«, og gem sender intervallet med, så serveren svarer ved linjen
    assert.equal(countSummary([line]), "1 ingrediens læst · 1 skal tjekkes");
    const body = buildRecipeRequest({ name: "Testskål", servings: 4 }, { ingredients: [line], steps: [], notes: null });
    assert.equal(body.ingredients[0].componentRecipeId, 9);
    assert.equal(body.ingredients[0].amountMin, 1);
});

test("del-opskrift (QA B1): en uændret linje mister aldrig sin gemte del-opskrift, selv om parseren ikke finder den", () => {
    const recipe = {
        ingredients: [
            { ...ing("løg", { rawText: "1 løg", itemId: 3 }), position: 0, group: "Til skålene" },
            { ...comp("rødløg", 40, "Rødløg, syltede", { rawText: "1 portion rødløg" }), position: 1, group: "Til skålene" },
        ],
    };
    const map = savedComponents(recipe);
    // Formularen skriver »1 portion Rødløg, syltede«; en parser, der deler ved kommaet, giver »Rødløg« + note
    const parsed = [
        ing("løg", { rawText: "1 løg", group: "Til skålene", itemId: 3 }),
        ing("Rødløg", { rawText: "1 portion Rødløg, syltede", group: "Til skålene", amount: 1, unitLabel: "portion",
            note: "syltede", itemId: 7, itemName: "Rødløg" }),
    ];
    const result = applySavedComponents(parsed, map);
    assert.equal(result[1].componentRecipeId, 40);
    assert.equal(result[1].componentRecipeName, "Rødløg, syltede");
    assert.equal(result[1].itemId, null);
    assert.equal(result[0], parsed[0]);
    assert.equal(buildRecipeRequest({ name: "T", servings: 4 }, { ingredients: result, steps: [], notes: null })
        .ingredients[1].componentRecipeId, 40);
    // En ændret linje følger parseren
    const changed = applySavedComponents([{ ...parsed[1], rawText: "2 portioner Rødløg, syltede" }], map);
    assert.equal(changed[0].componentRecipeId, undefined);
    assert.equal(changed[0].itemId, 7);
});

test("del-opskrift (QA B3): trinkoblingen følger del-opskriften, når antallet rettes", () => {
    const steps = [{ text: "Kog risene." }, { text: "Server." }];
    const one = [ing("ris", { rawText: "250 g ris" }), comp("testsauce", 9, "Testsauce", { stepIndexes: [0] })];
    const overrides = new Map();
    let moved = setStepLink(one, steps, overrides, 1, 1, true);
    moved = setStepLink(moved, steps, overrides, 1, 0, false);
    assert.deepEqual(moved[1].stepIndexes, [1]);
    // Ny tolkning af »2 portioner testsauce«: parseren kobler til trin 1, men rettelsen holder
    const two = [ing("ris", { rawText: "250 g ris" }),
        comp("testsauce", 9, "Testsauce", { rawText: "2 portioner testsauce", amount: 2, stepIndexes: [0] })];
    assert.deepEqual(applyStepOverrides(two, steps, overrides).ingredients[1].stepIndexes, [1]);
    // En anden del-opskrift på samme plads får ikke rettelsen
    const other = [ing("ris", { rawText: "250 g ris" }), comp("testdip", 10, "Testdip", { stepIndexes: [0] })];
    assert.deepEqual(applyStepOverrides(other, steps, overrides).ingredients[1].stepIndexes, [0]);
});

test("del-opskrift (QA B1): en gemt linje, som parseren deler i to (»+« i navnet), bliver én del-opskrift igen", () => {
    const recipe = { ingredients: [{ ...comp("salsa", 41, "Salsa + chili", { rawText: "1 portion salsa" }), position: 0 }] };
    const written = "1 portion Salsa + chili";
    assert.equal(recipeToFields(recipe).ingredientsText, written);
    const parsed = [
        ing("Salsa", { rawText: "1 portion Salsa", splitFrom: written, amount: 1, unitLabel: "portion", stepIndexes: [0] }),
        ing("chili", { rawText: "chili", splitFrom: written, itemId: 8 }),
    ];
    const result = applySavedComponents(parsed, savedComponents(recipe));
    assert.equal(result.length, 1);
    assert.equal(result[0].componentRecipeId, 41);
    assert.equal(result[0].rawText, written);
    assert.equal(result[0].splitFrom, null);
    assert.equal(result[0].name, "Salsa + chili");
    assert.equal(result[0].amount, 1);
    assert.deepEqual(result[0].stepIndexes, [0]);
    assert.equal(result[0].itemId, null);
});

// ---------- "Vælg selv"-grupper (trin 7d) ----------

test("vælg selv: en gemt gruppe genåbnes med »(vælg)« i overskriften", () => {
    const fields = recipeToFields({
        name: "Testpizza", servings: 4,
        ingredients: [
            { position: 0, group: "Dej", rawText: "400 g hvedemel", choosable: false },
            { position: 1, group: "Fyld", rawText: "500 g skinke", choosable: true },
            { position: 2, group: "Fyld", rawText: "250 g champignon", choosable: true },
        ],
        steps: [],
    });
    assert.equal(fields.ingredientsText, "Dej:\n400 g hvedemel\n\nFyld (vælg):\n500 g skinke\n250 g champignon");
});

test("vælg selv: overskriften skrives med og uden mærket", () => {
    assert.equal(CHOOSE_MARK, "(vælg)");
    assert.equal(groupHeading("Fyld", true), "Fyld (vælg):");
    assert.equal(groupHeading("Fyld", false), "Fyld:");
});

test("vælg selv: en overskrift læses som parseren (regel 1)", () => {
    assert.deepEqual(headingParts("Fyld (vælg):"), { name: "Fyld", chosen: true });
    assert.deepEqual(headingParts("• Fyld (VÆLG) :"), { name: "Fyld", chosen: true });
    assert.deepEqual(headingParts("Fyld(vælg):"), { name: "Fyld", chosen: true });
    assert.deepEqual(headingParts("✅ Til  toppen:"), { name: "Til toppen", chosen: false });
    assert.deepEqual(headingParts("-Sauce:"), { name: "Sauce", chosen: false });
    assert.deepEqual(headingParts("Sauce (vælg) til kød:"), { name: "Sauce (vælg) til kød", chosen: false });
    assert.equal(headingParts("2 dl fløde:"), null);
    assert.equal(headingParts("½ Fyld:"), null);
    assert.equal(headingParts("500 g skinke"), null);
    assert.equal(headingParts("(vælg):"), null);
});

test("vælg selv: samme gruppenavn som IngredientParser (paritet med IngredientParserTest)", () => {
    // Samme tre linjer som IngredientParserTest.VælgSelv.sammeOverskriftsreglerSomFormularen
    assert.deepEqual(headingParts("# Fyld:"), { name: "# Fyld", chosen: false });
    assert.deepEqual(headingParts('"Fyld":'), { name: '"Fyld"', chosen: false });
    assert.equal(headingParts("+ Fyld:"), null); // "+" først sætter linjen sammen med den forrige, ingen gruppe
});

test("vælg selv: kontakten skriver mærket ind og ud af gruppens overskrifter og rører ikke resten", () => {
    const text = "Dej:\n400 g hvedemel\n\nFyld:\n500 g skinke\n1 dåse ananas\nFyld:\n1 dl majs";
    const on = setChooseMark(text, "Fyld", true);
    assert.equal(on, "Dej:\n400 g hvedemel\n\nFyld (vælg):\n500 g skinke\n1 dåse ananas\nFyld (vælg):\n1 dl majs");
    assert.equal(setChooseMark(on, "Fyld", false), text);
    assert.equal(setChooseMark(text, "Dej", false), text); // allerede uden mærke
    assert.equal(setChooseMark("• Fyld:\n1 skinke", "Fyld", true), "• Fyld (vælg):\n1 skinke");
    assert.equal(setChooseMark("# Fyld:\n1 skinke", "# Fyld", true), "# Fyld (vælg):\n1 skinke");
    assert.equal(setChooseMark('"Fyld":\n1 skinke', '"Fyld"', true), '"Fyld" (vælg):\n1 skinke');
    assert.equal(setChooseMark("Fyld(VÆLG) :\n1 skinke", "Fyld", false), "Fyld:\n1 skinke");
    assert.equal(setChooseMark(text, "Findes ikke", true), text); // uændret: formularen sætter kontakten tilbage
    assert.equal(setChooseMark("# Fyld:\n1 skinke", "Fyld", true), "# Fyld:\n1 skinke");
});

test("vælg selv: hjælpeteksten nævner gruppen og at kun det valgte kommer på listen (trin 7e)", () => {
    assert.equal(chooseHelp("Fyld"),
        "I vælger fra »Fyld« for hver dag på ugeplanen. Kun det valgte kommer på indkøbslisten.");
    assert.equal(CHOOSE_NOT_FOUND, "Skriv »(vælg)« i overskriften.");
});

test("vælg selv: forhåndsvisningens gruppe ved, om den er valgbar", () => {
    const groups = previewGroups([
        ing("skinke", { group: "Fyld", choosable: true }), ing("ananas", { group: "Fyld", choosable: true }),
        ing("mel", { group: "Dej" }), ing("salt"),
    ]);
    assert.deepEqual(groups.map((g) => [g.group, g.choosable]), [["Fyld", true], ["Dej", false], [null, false]]);
});

test("vælg selv: kontakten vises ved mindst to linjer, eller når gruppen allerede er valgbar", () => {
    const groups = previewGroups([
        ing("skinke", { group: "Fyld" }), ing("ananas", { group: "Fyld" }),
        ing("mel", { group: "Dej" }),
        ing("parmesan", { group: "Topping", choosable: true }),
        ing("salt"), ing("peber"),
    ]);
    assert.deepEqual(groups.map(showsChooseSwitch), [true, false, true, false]);
});

test("vælg selv: forespørgslen sender choosable, men kun på en linje med gruppe", () => {
    const parsed = {
        ingredients: [
            ing("skinke", { group: "Fyld", choosable: true }),
            ing("mel", { group: "Dej", choosable: false }),
            ing("salt", { choosable: true }),
            ing("peber"),
        ],
        steps: [],
        notes: null,
    };
    const request = buildRecipeRequest({ name: "Testpizza", servings: 4, sourceUrl: "", tips: "" }, parsed);
    assert.deepEqual(request.ingredients.map((i) => i.choosable), [true, false, false, false]);
});
