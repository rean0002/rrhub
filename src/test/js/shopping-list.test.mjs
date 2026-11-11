// Tests for indkøbslistens rene logik i src/main/resources/static/js/shopping-list.js. Kør med `node --test src/test/js/`.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    POLL_MS, OPEN, HAVE, BOUGHT, SHOP, HOME, parseMode, tapStatus, isDone, listUrl, planUrl, packagesText,
    quantityText, fromText, doneText, isFreeText, isManual, tickLabel, splitList, listState, replaceLine, removeLine,
    createTapTracker, tapErrorMessage, addErrorMessage, withTimeout, TimeoutError, REQUEST_TIMEOUT_MS, SETTLE_MS,
} from "../../main/resources/static/js/shopping-list.js";
import { weekFromParam, addWeeks, weekRangeLabel, isoWeek } from "../../main/resources/static/js/week-plan.js";

// En opdigtet liste som fra GET /api/weeks/2026-11-09/shopping-list
const line = (id, name, extra = {}) => ({
    id, source: "GENERATED", itemId: id, name, amountText: null, packages: null, packageLabel: null,
    recipeNames: "Lasagne", status: OPEN, needsRecheck: false, updatedBy: null, ...extra,
});
const LIST = {
    weekStart: "2026-11-09",
    revision: 7,
    departments: [
        { id: 1, name: "Frugt & grønt", lines: [line(1, "Gulerødder", { amountText: "500 g", packages: 1, packageLabel: "pose" }), line(2, "Løg")] },
        { id: 3, name: "Kød & fisk", lines: [line(3, "Kyllingebryst", { status: BOUGHT, updatedBy: "B" })] },
        { id: 4, name: "Mejeri", lines: [line(4, "Smør", { status: HAVE, updatedBy: "A" }), line(5, "Mælk", { needsRecheck: true })] },
        { id: 7, name: "Husholdning", lines: [line(6, "Køkkenrulle", { source: "MANUAL", itemId: null, recipeNames: null })] },
    ],
};

test("polling hvert 4. sekund", () => {
    assert.equal(POLL_MS, 4000);
});

test("tilstanden: kun 'home' er Derhjemme, alt andet I butikken", () => {
    assert.equal(parseMode("home"), HOME);
    assert.equal(parseMode("shop"), SHOP);
    assert.equal(parseMode(null), SHOP);
    assert.equal(parseMode("noget"), SHOP);
});

test("den runde knap: Købt i butikken, Har vi derhjemme", () => {
    assert.equal(tapStatus(SHOP), BOUGHT);
    assert.equal(tapStatus(HOME), HAVE);
    assert.ok(isDone(HAVE) && isDone(BOUGHT) && !isDone(OPEN));
    assert.equal(tickLabel(SHOP, { name: "Løg" }), "Købt: Løg");
    assert.equal(tickLabel(HOME, { name: "Løg" }), "Har vi: Løg");
});

test("adresserne: denne uge uden ?uge, andre uger med", () => {
    assert.equal(listUrl("2026-11-09", "2026-11-11"), "/indkoebsliste.html");
    assert.equal(listUrl("2026-11-16", "2026-11-11"), "/indkoebsliste.html?uge=2026-11-16");
    assert.equal(planUrl("2026-11-09", "2026-11-15"), "/ugeplan.html");
    assert.equal(planUrl("2026-11-02", "2026-11-15"), "/ugeplan.html?uge=2026-11-02");
});

test("ugens hjælpere deles med Tavlen (week-plan.js)", () => {
    assert.equal(weekFromParam(null, "2026-11-11"), "2026-11-09");
    assert.equal(weekFromParam("2026-11-18", "2026-11-11"), "2026-11-16");
    assert.equal(weekFromParam("2026-02-30", "2026-11-11"), "2026-11-09");
    assert.equal(addWeeks("2026-11-09", 1), "2026-11-16");
    assert.equal(isoWeek("2026-11-09").week, 46);
    assert.equal(weekRangeLabel("2026-11-09", 2026), "9.–15. november");
});

test("pakker: ental, flertal og uden pakkeord", () => {
    assert.equal(packagesText(null, "pose"), null);
    assert.equal(packagesText(1, "pose"), "1 pose");
    assert.equal(packagesText(2, "bakke"), "2 bakker");
    assert.equal(packagesText(3, "dåse"), "3 dåser");
    assert.equal(packagesText(2, "net"), "2 net");
    assert.equal(packagesText(2, "bæger"), "2 bægre");
    assert.equal(packagesText(1, null), "1 pk.");
    assert.equal(packagesText(2, "  "), "2 pk.");
});

test("mængden: tekst og pakker med prik imellem, uden at gentage de samme pakker", () => {
    assert.equal(quantityText({ amountText: "800 g", packages: 2, packageLabel: "bakke" }), "800 g · 2 bakker");
    assert.equal(quantityText({ amountText: "3 fed", packages: null, packageLabel: null }), "3 fed");
    assert.equal(quantityText({ amountText: null, packages: 1, packageLabel: "pose" }), "1 pose");
    assert.equal(quantityText({ amountText: "3 dåse", packages: 3, packageLabel: "dåse" }), "3 dåser");
    assert.equal(quantityText({ amountText: "2 pk", packages: 2, packageLabel: null }), "2 pk.");
    assert.equal(quantityText({ amountText: null, packages: null, packageLabel: null }), null);
    assert.equal(quantityText({ amountText: "  ", packages: null, packageLabel: null }), null);
});

test("teksterne under navnet", () => {
    assert.equal(fromText({ recipeNames: "Lasagne, Linsedal" }), "fra Lasagne, Linsedal");
    assert.equal(fromText({ recipeNames: null }), null);
    assert.equal(doneText({ status: BOUGHT, updatedBy: "B" }), "Købt af B");
    assert.equal(doneText({ status: HAVE, updatedBy: "A" }), "Har vi · markeret af A");
    assert.equal(doneText({ status: BOUGHT, updatedBy: null }), "Købt");
    assert.equal(doneText({ status: HAVE, updatedBy: null }), "Har vi");
    assert.equal(doneText({ status: OPEN, updatedBy: "A" }), "");
    assert.ok(isFreeText({ source: "GENERATED", itemId: null }));
    assert.ok(!isFreeText({ source: "MANUAL", itemId: null }));
    assert.ok(isManual({ source: "MANUAL" }) && !isManual({ source: "GENERATED" }));
});

test("listen deles i åbne afdelinger i serverens rækkefølge og Klaret", () => {
    const split = splitList(LIST, new Map());
    assert.deepEqual(split.open.map((d) => d.name), ["Frugt & grønt", "Mejeri", "Husholdning"]);
    assert.deepEqual(split.open[0].lines.map((l) => l.name), ["Gulerødder", "Løg"]);
    assert.deepEqual(split.open[1].lines.map((l) => l.name), ["Mælk"]);
    assert.deepEqual(split.done.map((l) => [l.name, l.departmentName]), [["Kyllingebryst", "Kød & fisk"], ["Smør", "Mejeri"]]);
    assert.equal(split.total, 6);
    assert.equal(listState(split), "list");
});

test("lokale tryk lægges ovenpå: afkrydset flytter til Klaret, Flyt tilbage flytter tilbage", () => {
    const split = splitList(LIST, new Map([[2, BOUGHT], [4, OPEN]]));
    assert.deepEqual(split.open[0].lines.map((l) => l.name), ["Gulerødder"]);
    assert.deepEqual(split.open[1].lines.map((l) => l.name), ["Smør", "Mælk"]);
    assert.deepEqual(split.done.map((l) => l.name), ["Løg", "Kyllingebryst"]);
    // Linjen fra serveren ændres ikke
    assert.equal(LIST.departments[0].lines[1].status, OPEN);
});

test("et tryk på en 'ændret' linje fjerner markeringen med det samme (som serveren gør)", () => {
    const split = splitList(LIST, new Map([[5, HAVE]]));
    const mælk = split.done.find((l) => l.id === 5);
    assert.equal(mælk.needsRecheck, false);
    assert.equal(mælk.status, HAVE);
});

test("tom liste og alt klaret", () => {
    assert.equal(listState(splitList({ departments: [] })), "empty");
    assert.equal(listState(splitList(null)), "empty");
    const all = new Map([[1, HAVE], [2, HAVE], [5, BOUGHT], [6, BOUGHT]]);
    const split = splitList(LIST, all);
    assert.equal(split.open.length, 0);
    assert.equal(listState(split), "all-done");
});

test("replaceLine skifter én linje ud uden at røre resten", () => {
    const next = replaceLine(LIST, { ...LIST.departments[0].lines[1], status: BOUGHT, updatedBy: "A" });
    assert.equal(next.departments[0].lines[1].status, BOUGHT);
    assert.equal(LIST.departments[0].lines[1].status, OPEN);
    assert.equal(next.departments[1], LIST.departments[1]);
    assert.equal(replaceLine(LIST, { id: 99 }), LIST);
    assert.equal(replaceLine(null, { id: 1 }), null);
});

test("removeLine fjerner en slettet linje", () => {
    const next = removeLine(LIST, 6);
    assert.equal(next.departments[3].lines.length, 0);
    assert.equal(listState(splitList(next)), "list");
    assert.equal(splitList(next).open.some((d) => d.name === "Husholdning"), false);
    assert.equal(LIST.departments[3].lines.length, 1);
    assert.equal(removeLine(LIST, 99), LIST);
});

test("tryk: sendes med det samme og vises, til en senere hentning har bekræftet det", () => {
    const t = createTapTracker();
    assert.equal(t.tap(2, BOUGHT), BOUGHT);
    assert.ok(t.isBusy(2));
    assert.deepEqual([...t.overrides()], [[2, BOUGHT]]);

    // En hentning, der startede, mens PATCH var på vej, ruller ikke trykket tilbage
    const before = t.fetchStarted();
    assert.equal(t.resolved(2, true), null);
    t.fetchFinished(before);
    assert.equal(t.overrides().get(2), BOUGHT);
    assert.equal(splitList(LIST, t.overrides()).done.some((l) => l.id === 2), true);

    // En hentning, der startede efter bekræftelsen, har serverens svar med trykket: så glemmes det
    const after = t.fetchStarted();
    t.fetchFinished(after);
    assert.equal(t.size, 0);
});

test("tryk: mens en PATCH er på vej, sendes kun det seneste tryk bagefter", () => {
    const t = createTapTracker();
    assert.equal(t.tap(1, BOUGHT), BOUGHT);
    assert.equal(t.tap(1, OPEN), null); // Flyt tilbage, før serveren svarede
    assert.equal(t.tap(1, HAVE), null);
    assert.equal(t.overrides().get(1), HAVE);
    assert.equal(t.resolved(1, true), HAVE); // send det seneste
    assert.ok(t.isBusy(1));
    assert.equal(t.resolved(1, true), null);
    assert.ok(!t.isBusy(1));
    t.fetchFinished(t.fetchStarted());
    assert.equal(t.size, 0);
});

test("tryk: tilbage til det, der allerede er sendt, giver ingen ekstra PATCH", () => {
    const t = createTapTracker();
    t.tap(1, BOUGHT);
    t.tap(1, OPEN);
    t.tap(1, BOUGHT);
    assert.equal(t.resolved(1, true), null);
});

test("tryk: en fejl glemmer trykket, så linjen står som i serverens sidste svar", () => {
    const t = createTapTracker();
    t.tap(2, BOUGHT);
    assert.equal(t.resolved(2, false), null);
    assert.equal(t.size, 0);
    assert.equal(splitList(LIST, t.overrides()).done.some((l) => l.id === 2), false);
});

test("tryk: fejler den første PATCH, men der er trykket igen, sendes det seneste alligevel", () => {
    const t = createTapTracker();
    t.tap(2, BOUGHT);
    t.tap(2, OPEN);
    assert.equal(t.resolved(2, false), OPEN);
    assert.equal(t.resolved(2, true), null);
});

test("tryk: et nyt tryk efter bekræftelsen gælder igen, til det selv er bekræftet", () => {
    const t = createTapTracker();
    t.tap(3, OPEN);
    t.resolved(3, true);
    assert.equal(t.tap(3, BOUGHT), BOUGHT);
    t.fetchFinished(t.fetchStarted()); // PATCH er stadig på vej: trykket bliver
    assert.equal(t.overrides().get(3), BOUGHT);
    t.resolved(3, true);
    t.fetchFinished(t.fetchStarted());
    assert.equal(t.size, 0);
});

test("tryk: forget glemmer en linje, der ikke findes længere", () => {
    const t = createTapTracker();
    t.tap(9, BOUGHT);
    t.forget(9);
    assert.equal(t.size, 0);
    assert.equal(t.resolved(9, true), null);
});

test("fejlbeskeder", () => {
    assert.equal(tapErrorMessage(404), "Varen er ikke længere på listen.");
    assert.equal(tapErrorMessage(500), "Afkrydsningen kunne ikke gemmes. Prøv igen.");
    assert.equal(addErrorMessage(400, { fields: { text: "Skriv, hvad der skal på listen." } }), "Skriv, hvad der skal på listen.");
    assert.equal(addErrorMessage(400, { message: "Ugyldig uge.", fields: {} }), "Ugyldig uge.");
    assert.equal(addErrorMessage(500, { message: "Intern fejl", fields: {} }), "Varen kunne ikke tilføjes. Prøv igen om lidt.");
});

test("en linje, der lige er krydset af, bliver stående med den nye status, så den næste ikke glider op", () => {
    assert.ok(SETTLE_MS >= 400 && SETTLE_MS <= 500);
    // Løg (id 2) er trykket Købt, men står endnu i Frugt & grønt med settling
    const split = splitList(LIST, new Map([[2, BOUGHT]]), new Map([[2, OPEN]]));
    const frugt = split.open[0].lines;
    assert.deepEqual(frugt.map((l) => l.name), ["Gulerødder", "Løg"]);
    assert.equal(frugt[1].status, BOUGHT);
    assert.equal(frugt[1].settling, true);
    assert.equal(frugt[0].settling, undefined);
    assert.equal(split.done.some((l) => l.id === 2), false);
    // Når tiden er gået (ingen settling), flytter den til Klaret
    assert.equal(splitList(LIST, new Map([[2, BOUGHT]]), new Map()).done.some((l) => l.id === 2), true);
});

test("Flyt tilbage: linjen bliver stående i Klaret et øjeblik med status OPEN", () => {
    const split = splitList(LIST, new Map([[3, OPEN]]), new Map([[3, BOUGHT]]));
    const kylling = split.done.find((l) => l.id === 3);
    assert.equal(kylling.status, OPEN);
    assert.equal(kylling.settling, true);
    assert.equal(split.open.some((d) => d.name === "Kød & fisk"), false);
});

test("tidsgrænse: et svar i tide går igennem", async () => {
    assert.equal(REQUEST_TIMEOUT_MS, 10000);
    assert.equal(await withTimeout(async () => "svar", 50), "svar");
});

test("tidsgrænse: et kald, der hænger, afvises med TimeoutError og afbrydes", async () => {
    let signal;
    const hanging = (s) => {
        signal = s;
        return new Promise(() => {}); // svarer aldrig og lytter ikke på signalet
    };
    await assert.rejects(withTimeout(hanging, 20), (err) => err instanceof TimeoutError && err.name === "TimeoutError");
    assert.equal(signal.aborted, true);
});

test("tidsgrænse: afbrydes udefra (ugeskift) giver AbortError, ikke TimeoutError", async () => {
    const outer = new AbortController();
    const p = withTimeout(() => new Promise(() => {}), 1000, outer.signal);
    outer.abort();
    await assert.rejects(p, (err) => err.name === "AbortError");
    const already = new AbortController();
    already.abort();
    await assert.rejects(withTimeout(async () => "x", 1000, already.signal), (err) => err.name === "AbortError");
});

test("tidsgrænse: kaldets egen fejl sendes videre", async () => {
    await assert.rejects(withTimeout(async () => { throw new Error("nej"); }, 1000), /nej/);
});
