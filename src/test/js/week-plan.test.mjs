// Tests for ugeplanens rene logik i src/main/resources/static/js/week-plan.js. Kør med `node --test src/test/js/`.
import { test } from "node:test";
import assert from "node:assert/strict";
import {
    localIsoDate, parseIsoDate, addDays, addWeeks, isoDayOfWeek, mondayOf, weekDates, isoWeek, weekFromParam,
    weekRangeLabel, sheetTitle, longDate, joinDays, leftoverDaysLabel, leftoversFromLabel, leftoverSources,
    leftoverHint, tileModel, choiceOf, draftOf, dayChange, clampPersons, leftoverWarning, pickerGroups,
    saveErrorMessage, dayMark, MARK_TEXT,
} from "../../main/resources/static/js/week-plan.js";

// En opdigtet uge (9.-15. november 2026) som fra GET /api/weeks/2026-11-09:
// mandag Lasagne til 2 (rester tirsdag), tirsdag rester fra mandag til 2, onsdag laks til 4, torsdag tom,
// fredag ude, lørdag curry, søndag ude.
const lasagne = { id: 3, name: "Lasagne", servings: 4, imageVersion: 17 };
const laks = { id: 5, name: "Ovnbagt laks", servings: 2, imageVersion: null };
const curry = { id: 8, name: "Kyllingecurry", servings: 4, imageVersion: null };
const out = (n) => ({ dayOfWeek: n, date: addDays("2026-11-09", n - 1), home: false, persons: null, recipe: null, leftoversFromDay: null, leftoverDays: [], totalPersons: null });
const WEEK = [
    { dayOfWeek: 1, date: "2026-11-09", home: true, persons: 2, recipe: lasagne, leftoversFromDay: null, leftoverDays: [2], totalPersons: 4 },
    { dayOfWeek: 2, date: "2026-11-10", home: true, persons: 2, recipe: null, leftoversFromDay: 1, leftoverDays: [], totalPersons: null },
    { dayOfWeek: 3, date: "2026-11-11", home: true, persons: 4, recipe: laks, leftoversFromDay: null, leftoverDays: [], totalPersons: 4 },
    { dayOfWeek: 4, date: "2026-11-12", home: true, persons: 2, recipe: null, leftoversFromDay: null, leftoverDays: [], totalPersons: null },
    out(5),
    { dayOfWeek: 6, date: "2026-11-14", home: true, persons: 2, recipe: curry, leftoversFromDay: null, leftoverDays: [], totalPersons: 2 },
    out(7),
];

// ---------- Datoer ----------

test("i dag læses i lokal tid, ikke UTC", () => {
    assert.equal(localIsoDate(new Date(2026, 10, 9, 0, 5)), "2026-11-09");
    assert.equal(localIsoDate(new Date(2026, 10, 9, 23, 55)), "2026-11-09");
    assert.equal(localIsoDate(new Date(2027, 0, 1)), "2027-01-01");
});

test("kun gyldige datoer godtages", () => {
    assert.equal(parseIsoDate("2026-11-09"), "2026-11-09");
    assert.equal(parseIsoDate("2028-02-29"), "2028-02-29");
    for (const bad of ["2026-02-30", "2027-02-29", "2026-13-01", "2026-00-10", "2026-11-9", "09-11-2026", "", null, undefined, "1999-12-31", "abc", "2026-11-09T00:00"]) {
        assert.equal(parseIsoDate(bad), null, String(bad));
    }
});

test("dage og uger lægges til hen over måneder, år og sommertid", () => {
    assert.equal(addDays("2026-11-09", 6), "2026-11-15");
    assert.equal(addDays("2026-12-28", 7), "2027-01-04");
    assert.equal(addDays("2026-03-01", -1), "2026-02-28");
    assert.equal(addDays("2028-03-01", -1), "2028-02-29");
    // Sommertid begynder 29. marts 2026 og slutter 25. oktober 2026 (i Danmark); datoerne flytter sig ikke
    assert.equal(addWeeks("2026-03-23", 1), "2026-03-30");
    assert.equal(addWeeks("2026-10-19", 1), "2026-10-26");
    assert.equal(addWeeks("2027-01-04", -1), "2026-12-28");
    assert.equal(addWeeks("2026-11-09", 52), "2027-11-08");
});

test("mandagen i ugen", () => {
    assert.equal(isoDayOfWeek("2026-11-09"), 1);
    assert.equal(isoDayOfWeek("2026-11-15"), 7);
    assert.equal(mondayOf("2026-11-09"), "2026-11-09");
    assert.equal(mondayOf("2026-11-12"), "2026-11-09");
    assert.equal(mondayOf("2026-11-15"), "2026-11-09"); // søndag hører til ugen før
    assert.equal(mondayOf("2027-01-01"), "2026-12-28");
    assert.equal(mondayOf("2026-03-29"), "2026-03-23"); // sommertidens første dag
});

test("ugens 7 datoer", () => {
    assert.deepEqual(weekDates("2026-12-28"), ["2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-01", "2027-01-02", "2027-01-03"]);
});

test("ISO-ugenummer, også omkring nytår", () => {
    assert.deepEqual(isoWeek("2026-11-09"), { week: 46, year: 2026 });
    assert.deepEqual(isoWeek("2025-12-29"), { week: 1, year: 2026 });
    assert.deepEqual(isoWeek("2026-12-28"), { week: 53, year: 2026 }); // 2026 har 53 uger
    assert.deepEqual(isoWeek("2027-01-03"), { week: 53, year: 2026 });
    assert.deepEqual(isoWeek("2027-01-04"), { week: 1, year: 2027 });
    assert.deepEqual(isoWeek("2021-01-03"), { week: 53, year: 2020 });
    assert.deepEqual(isoWeek("2024-12-30"), { week: 1, year: 2025 });
});

test("ugen i adressen: mandagen for en gyldig dato, ellers denne uge", () => {
    assert.equal(weekFromParam("2026-11-09", "2026-11-12"), "2026-11-09");
    assert.equal(weekFromParam("2026-11-11", "2026-11-12"), "2026-11-09");
    assert.equal(weekFromParam("2027-01-01", "2026-11-12"), "2026-12-28");
    assert.equal(weekFromParam(null, "2026-11-12"), "2026-11-09");
    assert.equal(weekFromParam("i-morgen", "2026-11-15"), "2026-11-09");
    assert.equal(weekFromParam("2026-02-31", "2026-11-12"), "2026-11-09");
});

test("datoerne under ugenummeret", () => {
    assert.equal(weekRangeLabel("2026-11-09", 2026), "9.–15. november");
    assert.equal(weekRangeLabel("2026-11-30", 2026), "30. november – 6. december");
    assert.equal(weekRangeLabel("2026-12-28", 2026), "28. december 2026 – 3. januar 2027");
    assert.equal(weekRangeLabel("2027-03-01", 2026), "1.–7. marts 2027");
    assert.equal(weekRangeLabel("2027-03-29", 2026), "29. marts – 4. april 2027");
});

test("arkets overskrift og den lange dato", () => {
    assert.equal(sheetTitle("2026-11-12"), "Torsdag 12. nov.");
    assert.equal(sheetTitle("2026-05-03"), "Søndag 3. maj");
    assert.equal(longDate("2026-11-14"), "lørdag 14. november");
});

// ---------- Rester ----------

test("restedage som tekst", () => {
    assert.equal(joinDays([2]), "tirsdag");
    assert.equal(joinDays([5, 2]), "tirsdag og fredag");
    assert.equal(joinDays([2, 3, 5]), "tirsdag, onsdag og fredag");
    assert.equal(leftoverDaysLabel([2]), "rester tirsdag");
    assert.equal(leftoverDaysLabel([]), "");
    assert.equal(leftoverDaysLabel(undefined), "");
    assert.equal(leftoversFromLabel(1), "Rester fra mandag");
    assert.equal(leftoversFromLabel(6), "Rester fra lørdag");
});

test("kun tidligere dage med en ret, der ikke selv er rester, kan være kilde", () => {
    const ids = (days) => days.map((d) => d.dayOfWeek);
    assert.deepEqual(ids(leftoverSources(WEEK, 1)), []); // mandag kan aldrig være rester
    assert.deepEqual(ids(leftoverSources(WEEK, 2)), [1]);
    assert.deepEqual(ids(leftoverSources(WEEK, 4)), [1, 3]); // ikke tirsdag (rester)
    assert.deepEqual(ids(leftoverSources(WEEK, 5)), [1, 3]); // ikke torsdag (tom)
    assert.deepEqual(ids(leftoverSources(WEEK, 7)), [1, 3, 6]); // ikke fredag (ude) og ikke søndag selv
    assert.deepEqual(ids(leftoverSources(WEEK, 3)), [1]); // ikke onsdag selv eller senere dage
});

test("tekst under en restemulighed: retten laves til flere", () => {
    assert.equal(leftoverHint(WEEK[2], WEEK[3], 2), "Ovnbagt laks laves til 6 i stedet for 4");
    // tirsdag er allerede rester fra mandag (total 4 = 2 + 2): tirsdagens 2 tælles ikke to gange
    assert.equal(leftoverHint(WEEK[0], WEEK[1], 2), "Lasagne laves til 4 i stedet for 2");
    assert.equal(leftoverHint(WEEK[0], WEEK[1], 3), "Lasagne laves til 5 i stedet for 2");
});

// ---------- Feltet ----------

test("feltet for en ret: navn, farve, billede og 'rester tirsdag'", () => {
    const t = tileModel(WEEK[0], WEEK, 2);
    assert.equal(t.kind, "recipe");
    assert.equal(t.title, "Lasagne");
    assert.equal(t.sub, "rester tirsdag");
    assert.equal(t.extra, null); // 2 = standard, så personer vises ikke
    assert.equal(t.toneId, 3);
    assert.equal(t.recipe, lasagne);
    assert.equal(t.label, "mandag 9. november: Lasagne, rester tirsdag");
});

test("personer vises kun, når dagen afviger fra standard", () => {
    assert.equal(tileModel(WEEK[2], WEEK, 2).extra, "4 pers.");
    assert.equal(tileModel(WEEK[2], WEEK, 2).label, "onsdag 11. november: Ovnbagt laks, 4 personer");
    assert.equal(tileModel(WEEK[2], WEEK, 4).extra, null);
    assert.equal(tileModel(WEEK[0], WEEK, 4).extra, "2 pers.");
});

test("feltet for rester får kildedagens farve og rettens navn", () => {
    const t = tileModel(WEEK[1], WEEK, 2);
    assert.equal(t.kind, "leftovers");
    assert.equal(t.title, "Rester fra mandag");
    assert.equal(t.sub, "Lasagne");
    assert.equal(t.toneId, 3);
    assert.equal(t.recipe, WEEK[0].recipe); // kildedagens billede vises også på restedagen
    assert.equal(t.label, "tirsdag 10. november: rester fra mandag, Lasagne");
});

test("tom dag og ude", () => {
    assert.equal(tileModel(WEEK[3], WEEK, 2).kind, "empty");
    assert.equal(tileModel(WEEK[3], WEEK, 2).title, "Vælg ret");
    assert.equal(tileModel(WEEK[3], WEEK, 3).extra, "2 pers.");
    const o = tileModel(WEEK[4], WEEK, 2);
    assert.deepEqual([o.kind, o.title, o.extra, o.toneId], ["out", "Ude", null, null]);
    assert.equal(o.label, "fredag 13. november: ude");
});

// ---------- Kladde og ændringer ----------

test("valget og kladden ud fra dagen", () => {
    assert.deepEqual(choiceOf(WEEK[0]), { type: "recipe", recipeId: 3 });
    assert.deepEqual(choiceOf(WEEK[1]), { type: "leftovers", fromDay: 1 });
    assert.deepEqual(choiceOf(WEEK[3]), { type: "none" });
    assert.deepEqual(choiceOf(WEEK[4]), { type: "none" });
    assert.deepEqual(draftOf(WEEK[2], 2), { home: true, persons: 4, choice: { type: "recipe", recipeId: 5 } });
    // en dag ude åbnes som hjemme med standardantal, klar til at vælge en ret
    assert.deepEqual(draftOf(WEEK[4], 3), { home: true, persons: 3, choice: { type: "none" } });
});

test("intet ændret: intet kald", () => {
    for (const day of WEEK.filter((d) => d.home)) assert.equal(dayChange(day, draftOf(day, 2), 2), null);
    assert.equal(dayChange(WEEK[4], { home: false, persons: 2, choice: { type: "none" } }, 2), null);
});

test("kun de ændrede felter sendes", () => {
    const d = WEEK[0];
    assert.deepEqual(dayChange(d, { ...draftOf(d, 2), persons: 4 }, 2), { method: "PUT", body: { persons: 4 } });
    assert.deepEqual(dayChange(d, { ...draftOf(d, 2), choice: { type: "recipe", recipeId: 8 } }, 2), { method: "PUT", body: { recipeId: 8 } });
    assert.deepEqual(dayChange(d, { home: true, persons: 3, choice: { type: "recipe", recipeId: 8 } }, 2), { method: "PUT", body: { persons: 3, recipeId: 8 } });
    // samme ret igen: intet
    assert.equal(dayChange(d, { ...draftOf(d, 2), choice: { type: "recipe", recipeId: 3 } }, 2), null);
});

test("ret og rester afløser hinanden, og en fjernet ret eller rester sendes som null", () => {
    assert.deepEqual(dayChange(WEEK[3], { ...draftOf(WEEK[3], 2), choice: { type: "leftovers", fromDay: 1 } }, 2), { method: "PUT", body: { leftoversFromDay: 1 } });
    assert.deepEqual(dayChange(WEEK[1], { ...draftOf(WEEK[1], 2), choice: { type: "recipe", recipeId: 5 } }, 2), { method: "PUT", body: { recipeId: 5 } });
    assert.deepEqual(dayChange(WEEK[1], { ...draftOf(WEEK[1], 2), choice: { type: "leftovers", fromDay: 3 } }, 2), { method: "PUT", body: { leftoversFromDay: 3 } });
    assert.deepEqual(dayChange(WEEK[0], { ...draftOf(WEEK[0], 2), choice: { type: "none" } }, 2), { method: "PUT", body: { recipeId: null } });
    assert.deepEqual(dayChange(WEEK[1], { ...draftOf(WEEK[1], 2), choice: { type: "none" } }, 2), { method: "PUT", body: { leftoversFromDay: null } });
    // aldrig både ret og rester med en værdi
    for (const day of WEEK) {
        for (const choice of [{ type: "recipe", recipeId: 8 }, { type: "leftovers", fromDay: 1 }, { type: "none" }]) {
            const change = dayChange(day, { home: true, persons: 2, choice }, 2);
            if (change?.body) assert.ok(!(change.body.recipeId != null && change.body.leftoversFromDay != null));
        }
    }
});

test("ude sendes som DELETE, og en dag ude sættes hjemme med PUT", () => {
    assert.deepEqual(dayChange(WEEK[0], { ...draftOf(WEEK[0], 2), home: false }, 2), { method: "DELETE" });
    assert.deepEqual(dayChange(WEEK[4], draftOf(WEEK[4], 2), 2), { method: "PUT", body: {} });
    assert.deepEqual(dayChange(WEEK[4], { ...draftOf(WEEK[4], 2), persons: 4 }, 2), { method: "PUT", body: { persons: 4 } });
    assert.deepEqual(dayChange(WEEK[4], { ...draftOf(WEEK[4], 2), choice: { type: "recipe", recipeId: 3 } }, 2), { method: "PUT", body: { recipeId: 3 } });
    // standardantal sendes ikke for en ny dag; serveren giver den selv
    assert.deepEqual(dayChange(WEEK[6], { home: true, persons: 3, choice: { type: "none" } }, 3), { method: "PUT", body: {} });
});

test("et tryk på en ret eller rester sender altid valget, også når det er det samme som før", () => {
    const force = { forceChoice: true };
    assert.deepEqual(dayChange(WEEK[0], draftOf(WEEK[0], 2), 2, force), { method: "PUT", body: { recipeId: 3 } });
    assert.deepEqual(dayChange(WEEK[1], draftOf(WEEK[1], 2), 2, force), { method: "PUT", body: { leftoversFromDay: 1 } });
    assert.deepEqual(dayChange(WEEK[0], { ...draftOf(WEEK[0], 2), persons: 3 }, 2, force), { method: "PUT", body: { persons: 3, recipeId: 3 } });
    // intet valgt: forceChoice ændrer ingenting
    assert.equal(dayChange(WEEK[3], draftOf(WEEK[3], 2), 2, force), null);
    assert.deepEqual(dayChange(WEEK[4], draftOf(WEEK[4], 2), 2, force), { method: "PUT", body: {} });
    // Ude vinder stadig
    assert.deepEqual(dayChange(WEEK[0], { ...draftOf(WEEK[0], 2), home: false }, 2, force), { method: "DELETE" });
});

test("personer holdes mellem 1 og 20", () => {
    assert.equal(clampPersons(0), 1);
    assert.equal(clampPersons(21), 20);
    assert.equal(clampPersons(4), 4);
    assert.equal(clampPersons("x"), 1);
});

test("advarsel, når restedage bliver tomme", () => {
    const d = WEEK[0];
    assert.equal(leftoverWarning(d, draftOf(d, 2)), "");
    assert.equal(leftoverWarning(d, { ...draftOf(d, 2), choice: { type: "recipe", recipeId: 8 } }), ""); // ny ret: restedagene spiser af den
    assert.equal(leftoverWarning(d, { ...draftOf(d, 2), home: false }), "Tirsdag spiser rester af Lasagne og bliver tom.");
    assert.equal(leftoverWarning(d, { ...draftOf(d, 2), choice: { type: "none" } }), "Tirsdag spiser rester af Lasagne og bliver tom.");
    assert.equal(leftoverWarning(WEEK[2], { ...draftOf(WEEK[2], 2), home: false }), "");
});

// ---------- Ret-vælgeren ----------

test("favoritter først, begge efter navn, og søgning uden hensyn til store bogstaver", () => {
    const recipes = [
        { id: 1, name: "Æbletærte", isFavorite: false },
        { id: 2, name: "lasagne", isFavorite: true },
        { id: 3, name: "Aspargessuppe", isFavorite: false },
        { id: 4, name: "Boller i karry", isFavorite: true },
        { id: 5, name: "Ølbrød", isFavorite: false },
    ];
    const g = pickerGroups(recipes);
    assert.deepEqual(g.favorites.map((r) => r.id), [4, 2]);
    assert.deepEqual(g.others.map((r) => r.id), [3, 1, 5]); // dansk rækkefølge: Æ før Ø
    assert.deepEqual(pickerGroups(recipes, "  LAS ").favorites.map((r) => r.id), [2]);
    assert.deepEqual(pickerGroups(recipes, "ølb").others.map((r) => r.id), [5]);
    assert.deepEqual(pickerGroups(recipes, "pizza"), { favorites: [], others: [] });
    assert.equal(recipes[0].id, 1, "listen ændres ikke");
});

test("fejlbeskeder ved gem", () => {
    assert.equal(saveErrorMessage(400, { message: "Ugyldige felter.", fields: { leftoversFromDay: "Rester kan kun være fra en tidligere dag med en ret." } }),
        "Rester kan kun være fra en tidligere dag med en ret.");
    assert.equal(saveErrorMessage(400, { message: "x", fields: { recipeId: "Retten findes ikke." } }), "Retten findes ikke.");
    assert.equal(saveErrorMessage(400, { message: "Antal personer skal være mellem 1 og 20.", fields: {} }), "Antal personer skal være mellem 1 og 20.");
    assert.equal(saveErrorMessage(500, { message: "Intern fejl", fields: {} }), "Dagen kunne ikke gemmes. Prøv igen om lidt.");
    assert.equal(saveErrorMessage(502, null), "Dagen kunne ikke gemmes. Prøv igen om lidt.");
});

// ---------- Mærket på dagen (trin 7g) ----------

test("dayMark: Vælg fyld vinder over Tilpasset, og restedage, ude og tomme dage har intet mærke", () => {
    const day = { ...WEEK[0], adjusted: true, needsChoice: true };
    assert.equal(dayMark(day), "todo");
    assert.equal(dayMark({ ...day, needsChoice: false }), "adjusted");
    assert.equal(dayMark({ ...day, needsChoice: false, adjusted: false }), null);
    assert.equal(dayMark({ ...WEEK[1], adjusted: true, needsChoice: true }), null);
    assert.equal(dayMark({ ...WEEK[3], adjusted: true }), null);
    assert.equal(dayMark(WEEK[4]), null);
    assert.equal(MARK_TEXT.todo, "Vælg fyld");
});

test("tileModel har mærket med i skærmlæserens tekst", () => {
    const m = tileModel({ ...WEEK[0], adjusted: true, needsChoice: false }, WEEK, 2);
    assert.equal(m.mark, "adjusted");
    assert.equal(m.label, "mandag 9. november: Lasagne, rester tirsdag, tilpasset");
    const todo = tileModel({ ...WEEK[5], adjusted: true, needsChoice: true }, WEEK, 2);
    assert.equal(todo.label, "lørdag 14. november: Kyllingecurry, vælg fyld");
    assert.equal(tileModel(WEEK[1], WEEK, 2).mark, null);
});
